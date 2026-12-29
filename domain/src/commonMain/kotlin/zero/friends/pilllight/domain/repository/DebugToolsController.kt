package zero.friends.pilllight.domain.repository

import zero.friends.pilllight.core.model.DebugAlarmFireOverride
import zero.friends.pilllight.core.model.DebugDurPreviewScenario
import zero.friends.pilllight.core.model.DebugEnvironmentInfo
import zero.friends.pilllight.core.model.DebugScheduledAlarmsSnapshot
import zero.friends.pilllight.core.model.EpochMinute

interface DebugToolsController {
    suspend fun fireAlarmNow(
        scheduledAt: EpochMinute,
        override: DebugAlarmFireOverride,
    ): Boolean

    suspend fun scheduleDelayedAlarm(
        scheduledAt: EpochMinute,
        delaySeconds: Int,
        override: DebugAlarmFireOverride,
    ): Boolean

    fun openAlarmAlertPreview(
        scheduledAt: EpochMinute,
        isSnoozeTrigger: Boolean,
        forceLockedPreview: Boolean,
    ): Boolean

    suspend fun loadScheduledAlarmsSnapshot(): DebugScheduledAlarmsSnapshot

    fun stopActiveAlarmRinging()

    fun getEnvironmentInfo(): DebugEnvironmentInfo

    fun stageDurScanPreview(scenario: DebugDurPreviewScenario)

    fun sendTestNonFatalLog(): Boolean

    fun triggerTestCrash()
}
