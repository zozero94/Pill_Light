package zero.pilllight.domain.usecase

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import zero.pilllight.core.model.AlarmPreferences
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.TakeDoseOutcome
import zero.pilllight.domain.repository.AlarmScheduler
import zero.pilllight.domain.repository.MedicationRepository

data class AlarmTriggerPayload(
    val scheduledAt: EpochMinute,
    val preferences: AlarmPreferences,
    val drugSummaryText: String,
    val drugCount: Int,
    val mealRelation: String,
)

class LoadAlarmTriggerPayloadUseCase(
    private val medicationRepository: MedicationRepository,
) {
    suspend operator fun invoke(scheduledAt: EpochMinute): AlarmTriggerPayload? {
        val slot = medicationRepository.loadTimelineSlotAt(scheduledAt) ?: return null
        if (slot.isAllTaken) return null
        val preferences = medicationRepository.getAlarmPreferences()
        val drugNames = slot.drugs.take(3).joinToString(", ", transform = DrugSummary::name)
        val summary = if (slot.drugs.size > 3) {
            "$drugNames 외 ${slot.drugs.size - 3}종"
        } else {
            drugNames
        }
        val mealRelation = slot.schedules.firstOrNull()?.mealRelation.orEmpty().ifBlank { "복약 시간" }
        return AlarmTriggerPayload(
            scheduledAt = scheduledAt,
            preferences = preferences,
            drugSummaryText = summary,
            drugCount = slot.drugs.size.coerceAtLeast(1),
            mealRelation = mealRelation,
        )
    }
}

class CompleteAlarmSlotUseCase(
    private val medicationRepository: MedicationRepository,
    private val alarmScheduler: AlarmScheduler,
) {
    suspend operator fun invoke(
        scheduledAt: EpochMinute,
        takenAt: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): TakeDoseOutcome = withContext(NonCancellable) {
        val outcome = medicationRepository.takeTimelineSlot(
            scheduledAt = scheduledAt,
            takenAt = takenAt,
        )
        alarmScheduler.cancelSlotAlarmAndNotification(scheduledAt)
        if (outcome.takenScheduleCount > 0) {
            medicationRepository.refillUnlimitedSchedulesIfNeeded(
                now = takenAt,
                localHourMinute = localHourMinute,
            )
            outcome.shiftedAlarms.forEach { (rxId, adjustedMinute) ->
                alarmScheduler.rescheduleNextAlarm(rxId, adjustedMinute)
            }
            val upcomingSlots = medicationRepository.getUpcomingPendingAlarmMinutes(takenAt)
            alarmScheduler.syncUnifiedSlotAlarms(upcomingSlots)
        }
        outcome
    }
}

class SnoozeAlarmSlotUseCase(
    private val medicationRepository: MedicationRepository,
    private val alarmScheduler: AlarmScheduler,
) {
    suspend operator fun invoke(
        scheduledAt: EpochMinute,
        now: EpochMinute,
        overrideMinutes: Int? = null,
    ): EpochMinute = withContext(NonCancellable) {
        val minutes = (overrideMinutes ?: medicationRepository.getAlarmPreferences().snoozeMinutes)
            .coerceIn(1, 120)
        val snoozeUntil = EpochMinute(now.value + minutes.toLong())
        alarmScheduler.cancelSlotAlarmAndNotification(scheduledAt)
        alarmScheduler.scheduleSnoozeAlarm(
            scheduledAt = scheduledAt,
            snoozeUntil = snoozeUntil,
        )
        snoozeUntil
    }
}

class ResyncUpcomingAlarmsUseCase(
    private val medicationRepository: MedicationRepository,
    private val alarmScheduler: AlarmScheduler,
) {
    suspend operator fun invoke(
        now: EpochMinute,
        limit: Int = DEFAULT_UPCOMING_LIMIT,
        localHourMinute: Pair<Int, Int>,
        refillUnlimited: Boolean = true,
        refillNow: EpochMinute = now,
    ): List<EpochMinute> = withContext(NonCancellable) {
        if (refillUnlimited) {
            medicationRepository.refillUnlimitedSchedulesIfNeeded(
                now = refillNow,
                localHourMinute = localHourMinute,
            )
        }
        val snoozedSlots = alarmScheduler.getScheduledSnoozeSlots()
        for (snoozedSlot in snoozedSlots) {
            val slot = medicationRepository.loadTimelineSlotAt(snoozedSlot)
            if (slot == null || slot.isAllTaken) {
                alarmScheduler.cancelSlotAlarmAndNotification(snoozedSlot)
            }
        }
        val upcomingSlots = medicationRepository.getUpcomingPendingAlarmMinutes(
            from = now,
            limit = limit,
        )
        alarmScheduler.syncUnifiedSlotAlarms(upcomingSlots)
        upcomingSlots
    }

    companion object {
        const val DEFAULT_UPCOMING_LIMIT = 30
    }
}
