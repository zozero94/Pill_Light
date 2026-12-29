package zero.friends.pilllight.shared.bridge

import zero.friends.pilllight.core.model.DoseAlarmPlan
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.PrescriptionId
import zero.friends.pilllight.data.NoOpAlarmScheduler
import zero.friends.pilllight.domain.repository.AlarmScheduler
import kotlin.concurrent.Volatile

object AlarmSchedulerRegistry {
    @Volatile
    private var delegate: AlarmScheduler = NoOpAlarmScheduler()

    fun install(scheduler: AlarmScheduler) {
        delegate = scheduler
    }

    fun reset() {
        delegate = NoOpAlarmScheduler()
    }

    fun current(): AlarmScheduler = delegate

    fun delegatingScheduler(): AlarmScheduler = object : AlarmScheduler {
        override suspend fun schedulePlan(prescriptionId: PrescriptionId, plan: DoseAlarmPlan) =
            current().schedulePlan(prescriptionId, plan)

        override suspend fun rescheduleNextAlarm(prescriptionId: PrescriptionId, newAlarmAt: EpochMinute) =
            current().rescheduleNextAlarm(prescriptionId, newAlarmAt)

        override suspend fun syncUnifiedSlotAlarms(slotMinutes: List<EpochMinute>) =
            current().syncUnifiedSlotAlarms(slotMinutes)

        override suspend fun scheduleSnoozeAlarm(scheduledAt: EpochMinute, snoozeUntil: EpochMinute) =
            current().scheduleSnoozeAlarm(scheduledAt, snoozeUntil)

        override suspend fun getScheduledSnoozeSlots(): Set<EpochMinute> =
            current().getScheduledSnoozeSlots()

        override suspend fun cancelSlotAlarmAndNotification(scheduledAt: EpochMinute) =
            current().cancelSlotAlarmAndNotification(scheduledAt)

        override suspend fun cancelAllAlarmsAndNotifications() =
            current().cancelAllAlarmsAndNotifications()

        override suspend fun refreshAlarmsForPreferencesChange(slotMinutes: List<EpochMinute>) =
            current().refreshAlarmsForPreferencesChange(slotMinutes)
    }
}
