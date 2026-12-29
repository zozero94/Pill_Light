package zero.friends.pilllight.shared.bridge

import platform.Foundation.NSBundle
import platform.UIKit.UIDevice
import platform.UserNotifications.UNUserNotificationCenter
import zero.friends.pilllight.core.model.AlarmMode
import zero.friends.pilllight.core.model.DEFAULT_APP_VERSION_NAME
import zero.friends.pilllight.core.model.DebugAlarmFireOverride
import zero.friends.pilllight.core.model.DebugDurPreviewScenario
import zero.friends.pilllight.core.model.DebugEnvironmentInfo
import zero.friends.pilllight.core.model.DebugScheduledAlarmsSnapshot
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.PendingAlarmAlert
import zero.friends.pilllight.domain.repository.DebugToolsController
import zero.friends.pilllight.domain.repository.MedicationRepository

class IosDebugToolsController(
    private val iosAlarmScheduler: IosAlarmScheduler,
    private val medicationRepository: MedicationRepository,
    private val onOpenInAppAlertPreview: (PendingAlarmAlert) -> Unit,
) : DebugToolsController {

    override suspend fun fireAlarmNow(
        scheduledAt: EpochMinute,
        override: DebugAlarmFireOverride,
    ): Boolean {
        val prefs = runCatching { medicationRepository.getAlarmPreferences() }.getOrNull()
        val useTimeSensitive = when (override) {
            DebugAlarmFireOverride.STRONG -> true
            DebugAlarmFireOverride.STANDARD -> false
            DebugAlarmFireOverride.CURRENT_PREFERENCES,
            DebugAlarmFireOverride.SNOOZE,
            -> prefs?.mode == AlarmMode.STRONG
        }
        return iosAlarmScheduler.scheduleDebugDelayedNotification(
            scheduledAt = scheduledAt,
            delaySeconds = 1,
            isSnooze = override == DebugAlarmFireOverride.SNOOZE,
            useTimeSensitive = useTimeSensitive,
        )
    }

    override suspend fun scheduleDelayedAlarm(
        scheduledAt: EpochMinute,
        delaySeconds: Int,
        override: DebugAlarmFireOverride,
    ): Boolean {
        val prefs = runCatching { medicationRepository.getAlarmPreferences() }.getOrNull()
        val useTimeSensitive = when (override) {
            DebugAlarmFireOverride.STRONG -> true
            DebugAlarmFireOverride.STANDARD -> false
            DebugAlarmFireOverride.CURRENT_PREFERENCES,
            DebugAlarmFireOverride.SNOOZE,
            -> prefs?.mode == AlarmMode.STRONG
        }
        return iosAlarmScheduler.scheduleDebugDelayedNotification(
            scheduledAt = scheduledAt,
            delaySeconds = delaySeconds,
            isSnooze = override == DebugAlarmFireOverride.SNOOZE,
            useTimeSensitive = useTimeSensitive,
        )
    }

    override fun openAlarmAlertPreview(
        scheduledAt: EpochMinute,
        isSnoozeTrigger: Boolean,
        forceLockedPreview: Boolean,
    ): Boolean {
        onOpenInAppAlertPreview(
            PendingAlarmAlert(
                scheduledAt = scheduledAt,
                isSnoozeTrigger = isSnoozeTrigger,
            ),
        )
        return true
    }

    override suspend fun loadScheduledAlarmsSnapshot(): DebugScheduledAlarmsSnapshot =
        DebugScheduledAlarmsSnapshot(
            scheduledSlots = iosAlarmScheduler.getScheduledSlotMinutes().sorted(),
            snoozedSlots = iosAlarmScheduler.getScheduledSnoozeSlots().sorted(),
            isCurrentlyRinging = false,
        )

    override fun stopActiveAlarmRinging() {
        UNUserNotificationCenter.currentNotificationCenter().removeAllDeliveredNotifications()
    }

    override fun getEnvironmentInfo(): DebugEnvironmentInfo {
        val version = (NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String)
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_APP_VERSION_NAME
        val osVersion = "${UIDevice.currentDevice.systemName} ${UIDevice.currentDevice.systemVersion}"
        return DebugEnvironmentInfo(
            buildType = "debug",
            platformName = "iOS",
            osVersionLabel = osVersion,
            appVersionName = version,
            adUnitId = "(iOS native ad unit)",
            isTestAdUnit = true,
            databaseVersion = 7,
            allowBackupEnabled = false,
            isCrashlyticsEnabled = false,
        )
    }

    override fun stageDurScanPreview(scenario: DebugDurPreviewScenario) {
        DebugDurScanOverrideStore.stage(scenario)
    }

    override fun sendTestNonFatalLog(): Boolean {
        AnalyticsRegistry.current().recordNonFatal("debug_test_non_fatal", "Manual test from iOS DebugScreen")
        return true
    }

    override fun triggerTestCrash() {
        throw RuntimeException("PillLight Debug Test Crash (iOS)")
    }
}
