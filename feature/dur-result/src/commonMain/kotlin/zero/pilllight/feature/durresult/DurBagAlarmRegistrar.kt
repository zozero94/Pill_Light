package zero.pilllight.feature.durresult

import kotlin.concurrent.Volatile
import kotlin.random.Random
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.DosageSchedule
import zero.pilllight.core.model.DoseAlarmPlan
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.domain.repository.AlarmScheduler
import zero.pilllight.domain.repository.MedicationRepository
import zero.pilllight.domain.usecase.DoseScheduleCalculator

internal class DurBagAlarmRegistrar(
    private val medicationRepository: MedicationRepository,
    private val alarmScheduler: AlarmScheduler,
) {
    fun resolveRegistrationPlan(
        content: DurEvaluatedContent,
        targetDrugs: List<DrugSummary>,
        includeConflicting: Boolean,
        nowMin: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): DoseAlarmPlan {
        if (!includeConflicting || content.scheduleSelection !is DurScheduleSelection.Preset) {
            return content.alarmPlan
        }
        val (allDaily, allDays) = content.prescription.representativeScheduleFor(targetDrugs)
        val allTotalDoses = (allDaily * allDays).coerceAtLeast(1)
        if (content.alarmPlan.dailyCount == allDaily && content.alarmPlan.totalDoses == allTotalDoses) {
            return content.alarmPlan
        }
        return DoseScheduleCalculator.buildAlarmPlan(
            firstSlot = content.selectedSlot,
            now = nowMin,
            dailyCount = allDaily,
            totalDoses = allTotalDoses,
            localHourMinute = localHourMinute,
        )
    }

    suspend fun persistAndSchedule(
        content: DurEvaluatedContent,
        targetDrugs: List<DrugSummary>,
        plan: DoseAlarmPlan,
        nowMin: EpochMinute,
    ) {
        val seq = ++processPrescriptionSeq
        val suffix = Random.nextInt(1000, 10000)
        val prescriptionId = PrescriptionId("rx-$nowMin-$seq-$suffix")
        val firstAlarm = plan.alarmEpochMinutes.firstOrNull() ?: nowMin
        val mealRelation = content.prescription.mealRelation.ifBlank { "식후 30분" }
        val customSpec = (content.scheduleSelection as? DurScheduleSelection.Custom)?.spec
        val isUnlimited = customSpec?.isUnlimited == true || plan.totalDoses <= 0
        val autoBagTitle = when {
            targetDrugs.size == 1 -> targetDrugs.first().name
            else -> "${targetDrugs.first().efficacyGroup.ifBlank { "처방" }} 약봉투"
        }
        val newMedications = targetDrugs.mapIndexed { idx, drug ->
            ActiveMedication(
                id = MedicationId("$prescriptionId-$idx"),
                prescriptionId = prescriptionId,
                drug = drug,
                schedule = DosageSchedule.Scheduled(
                    dailyCount = plan.dailyCount,
                    remainingDoses = plan.alarmEpochMinutes.size,
                    totalDoses = if (isUnlimited) 0 else plan.totalDoses,
                    nextAlarmAt = firstAlarm,
                ),
                mealRelation = mealRelation,
                bagTitle = autoBagTitle,
                customScheduleSpec = customSpec,
            )
        }
        medicationRepository.registerPrescriptionSchedule(
            medications = newMedications,
            alarmEpochMinutes = plan.alarmEpochMinutes,
            mealRelation = mealRelation,
        )
        withContext(NonCancellable) {
            val cappedPlan = if (plan.alarmEpochMinutes.size > MAX_SCHEDULE_PLAN_SLOTS) {
                plan.copy(alarmEpochMinutes = plan.alarmEpochMinutes.take(MAX_SCHEDULE_PLAN_SLOTS))
            } else {
                plan
            }
            alarmScheduler.schedulePlan(prescriptionId, cappedPlan)
            val upcomingUnifiedSlots = medicationRepository.getUpcomingPendingAlarmMinutes(
                from = nowMin,
                limit = MAX_SCHEDULE_PLAN_SLOTS,
            )
            alarmScheduler.syncUnifiedSlotAlarms(
                upcomingUnifiedSlots.ifEmpty { cappedPlan.alarmEpochMinutes },
            )
        }
    }

    private companion object {
        const val MAX_SCHEDULE_PLAN_SLOTS = 30

        @Volatile
        var processPrescriptionSeq: Long = 0L
    }
}
