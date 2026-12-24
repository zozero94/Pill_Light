package zero.friends.pilllight.shared.bridge

import zero.friends.pilllight.core.model.DoseAlarmPlan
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
        override suspend fun schedulePlan(prescriptionId: String, plan: DoseAlarmPlan) =
            current().schedulePlan(prescriptionId, plan)

        override suspend fun rescheduleNextAlarm(prescriptionId: String, newEpochMinute: Long) =
            current().rescheduleNextAlarm(prescriptionId, newEpochMinute)

        override suspend fun syncUnifiedSlotAlarms(slotEpochMinutes: List<Long>) =
            current().syncUnifiedSlotAlarms(slotEpochMinutes)
    }
}
