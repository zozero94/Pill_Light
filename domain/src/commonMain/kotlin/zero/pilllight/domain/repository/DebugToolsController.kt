package zero.pilllight.domain.repository

import zero.pilllight.core.model.DebugAlarmFireOverride
import zero.pilllight.core.model.DebugDurPreviewScenario
import zero.pilllight.core.model.DebugEnvironmentInfo
import zero.pilllight.core.model.DebugScheduledAlarmsSnapshot
import zero.pilllight.core.model.EpochMinute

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
