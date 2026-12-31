package zero.pilllight.debug

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import timber.log.Timber
import zero.pilllight.BuildConfig
import zero.pilllight.alarm.AlarmAlertActivity
import zero.pilllight.alarm.AlarmChannelInitializer
import zero.pilllight.alarm.AlarmConstants
import zero.pilllight.alarm.AlarmNotificationFactory
import zero.pilllight.alarm.AlarmRingingService
import zero.pilllight.alarm.AndroidAlarmScheduler
import zero.pilllight.core.model.AlarmMode
import zero.pilllight.core.model.DebugAlarmFireOverride
import zero.pilllight.core.model.DebugDurPreviewScenario
import zero.pilllight.core.model.DebugEnvironmentInfo
import zero.pilllight.core.model.DebugScheduledAlarmsSnapshot
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.domain.repository.DebugToolsController
import zero.pilllight.domain.usecase.LoadAlarmTriggerPayloadUseCase
import zero.pilllight.shared.bridge.AnalyticsRegistry
import zero.pilllight.shared.bridge.DebugDurScanOverrideStore

class AndroidDebugToolsController(
    private val context: Context,
    private val androidAlarmScheduler: AndroidAlarmScheduler,
    private val loadAlarmTriggerPayloadUseCase: LoadAlarmTriggerPayloadUseCase,
) : DebugToolsController {

    override suspend fun fireAlarmNow(
        scheduledAt: EpochMinute,
        override: DebugAlarmFireOverride,
    ): Boolean {
        if (!BuildConfig.DEBUG) return false
        AlarmChannelInitializer.ensureChannels(context)
        val payload = loadAlarmTriggerPayloadUseCase(scheduledAt) ?: return false
        val isSnooze = override == DebugAlarmFireOverride.SNOOZE
        val effectivePrefs = when (override) {
            DebugAlarmFireOverride.STANDARD -> payload.preferences.copy(mode = AlarmMode.STANDARD)
            DebugAlarmFireOverride.STRONG -> payload.preferences.copy(mode = AlarmMode.STRONG)
            DebugAlarmFireOverride.CURRENT_PREFERENCES,
            DebugAlarmFireOverride.SNOOZE,
            -> payload.preferences
        }
        val targetChannelId = AlarmChannelInitializer.channelIdForStrong(effectivePrefs.mode == AlarmMode.STRONG)
        if (!AlarmChannelInitializer.isNotificationChannelEnabled(context, targetChannelId)) {
            return false
        }
        val serviceIntent = AlarmRingingService.startIntent(
            context = context,
            scheduledAt = scheduledAt,
            isSnooze = isSnooze,
            preferences = effectivePrefs,
            summaryText = payload.drugSummaryText,
            drugCount = payload.drugCount,
            mealRelation = payload.mealRelation,
        )
        return runCatching {
            ContextCompat.startForegroundService(context, serviceIntent)
            true
        }.getOrElse { error ->
            Timber.e(error, "Debug fireAlarmNow FGS start failed; posting fallback notification")
            val notifId = AlarmConstants.notificationId(scheduledAt)
            val fallback = AlarmNotificationFactory.buildDoseNotification(
                context = context,
                scheduledAt = scheduledAt,
                isSnoozeTrigger = isSnooze,
                preferences = effectivePrefs,
                drugSummaryText = payload.drugSummaryText,
                drugCount = payload.drugCount,
                mealRelation = payload.mealRelation,
                isRinging = false,
                channelIdOverride = AlarmConstants.CHANNEL_FALLBACK_SOUND_ID,
            )
            runCatching { NotificationManagerCompat.from(context).notify(notifId, fallback) }.isSuccess
        }
    }

    override suspend fun scheduleDelayedAlarm(
        scheduledAt: EpochMinute,
        delaySeconds: Int,
        override: DebugAlarmFireOverride,
    ): Boolean {
        if (!BuildConfig.DEBUG) return false
        return androidAlarmScheduler.scheduleDebugDelayedAlarm(
            scheduledAt = scheduledAt,
            delaySeconds = delaySeconds,
            override = override,
        )
    }

    override fun openAlarmAlertPreview(
        scheduledAt: EpochMinute,
        isSnoozeTrigger: Boolean,
        forceLockedPreview: Boolean,
    ): Boolean {
        if (!BuildConfig.DEBUG) return false
        val intent = Intent(context, AlarmAlertActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(AlarmConstants.EXTRA_SCHEDULED_MINUTE, scheduledAt.value)
            putExtra(AlarmConstants.EXTRA_IS_SNOOZE, isSnoozeTrigger)
            putExtra(AlarmConstants.EXTRA_DEBUG_FORCE_LOCKED, forceLockedPreview)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    override suspend fun loadScheduledAlarmsSnapshot(): DebugScheduledAlarmsSnapshot =
        DebugScheduledAlarmsSnapshot(
            scheduledSlots = androidAlarmScheduler.getScheduledSlotMinutes().sorted(),
            snoozedSlots = androidAlarmScheduler.getScheduledSnoozeSlots().sorted(),
            isCurrentlyRinging = AlarmRingingService.activeNotificationIdFlow.value != null,
        )

    override fun stopActiveAlarmRinging() {
        AlarmRingingService.stopAny(context)
        NotificationManagerCompat.from(context).cancelAll()
    }

    override fun getEnvironmentInfo(): DebugEnvironmentInfo {
        val allowBackup = (context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP) != 0
        return DebugEnvironmentInfo(
            buildType = BuildConfig.BUILD_TYPE,
            platformName = "Android",
            osVersionLabel = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            appVersionName = BuildConfig.VERSION_NAME,
            adUnitId = "",
            isTestAdUnit = false,
            databaseVersion = 1,
            allowBackupEnabled = allowBackup,
            isCrashlyticsEnabled = !BuildConfig.DEBUG,
        )
    }

    override fun stageDurScanPreview(scenario: DebugDurPreviewScenario) {
        if (!BuildConfig.DEBUG) return
        DebugDurScanOverrideStore.stage(scenario)
    }

    override fun sendTestNonFatalLog(): Boolean {
        if (!BuildConfig.DEBUG) return false
        AnalyticsRegistry.current().recordNonFatal(
            tag = "debug_test_non_fatal",
            message = "Manual test from DebugScreen",
        )
        return true
    }

    override fun triggerTestCrash() {
        if (!BuildConfig.DEBUG) return
        Handler(Looper.getMainLooper()).post {
            throw RuntimeException("PillLight Debug Test Crash")
        }
    }
}
