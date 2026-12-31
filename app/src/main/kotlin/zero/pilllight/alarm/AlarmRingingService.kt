package zero.pilllight.alarm

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber
import zero.pilllight.core.model.AlarmMode
import zero.pilllight.core.model.AlarmPreferences
import zero.pilllight.core.model.AlarmRingBehavior
import zero.pilllight.core.model.AlarmSound
import zero.pilllight.core.model.DEFAULT_ALARM_SNOOZE_MINUTES
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.shared.bridge.AnalyticsRegistry

class AlarmRingingService : Service() {
    private lateinit var audioController: AlarmAudioController
    private var currentScheduledMinute: EpochMinute? = null
    private var currentNotifId: Int? = null
    private var currentIsSnooze: Boolean = false
    private var currentSummaryText: String = ""
    private var currentDrugCount: Int = 1
    private var currentMealRelation: String = "복약 시간"
    private var currentPreferences: AlarmPreferences = AlarmPreferences()
    private var serviceGeneration: Long = 0L

    override fun onCreate() {
        super.onCreate()
        audioController = AlarmAudioController(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == AlarmConstants.ACTION_STOP_RINGING) {
            val targetId = intent.getIntExtra(AlarmConstants.EXTRA_TARGET_NOTIFICATION_ID, -1)
            if (targetId < 0 || targetId == currentNotifId || targetId == _activeNotificationId.value) {
                stopAndClear(removeNotification = true)
            }
            return START_NOT_STICKY
        }

        AlarmChannelInitializer.ensureChannels(this)

        val scheduledValue = intent?.getLongExtra(AlarmConstants.EXTRA_SCHEDULED_MINUTE, Long.MIN_VALUE)
            ?: Long.MIN_VALUE
        if (scheduledValue == Long.MIN_VALUE) {
            promoteMinimalForegroundAndStop(startId)
            return START_NOT_STICKY
        }

        val scheduledAt = EpochMinute(scheduledValue)
        val isSnooze = intent?.getBooleanExtra(AlarmConstants.EXTRA_IS_SNOOZE, false) == true
        val summaryText = intent?.getStringExtra(AlarmConstants.EXTRA_SUMMARY_TEXT).orEmpty()
        val drugCount = intent?.getIntExtra(AlarmConstants.EXTRA_DRUG_COUNT, 1) ?: 1
        val mealRelation = intent?.getStringExtra(AlarmConstants.EXTRA_MEAL_RELATION).orEmpty()
            .ifBlank { "복약 시간" }
        val prefs = readPreferencesFromIntent(intent)

        val targetChannelId = AlarmChannelInitializer.channelIdForStrong(prefs.mode == AlarmMode.STRONG)
        val canPostAlarm = AlarmChannelInitializer.isNotificationChannelEnabled(this, targetChannelId)
        if (!canPostAlarm) {
            // Avoid ringing invisibly for 60s when the user has no way to see or dismiss the notification.
            // Still promote briefly to satisfy startForegroundService() contract on targetSdk 36.
            promoteMinimalForegroundAndStop(startId)
            return START_NOT_STICKY
        }

        val runGen = ++serviceGeneration
        val notifId = AlarmConstants.notificationId(scheduledAt)
        currentScheduledMinute = scheduledAt
        currentNotifId = notifId
        currentIsSnooze = isSnooze
        currentSummaryText = summaryText
        currentDrugCount = drugCount
        currentMealRelation = mealRelation
        currentPreferences = prefs
        _activeNotificationId.value = notifId

        // Build the FIRST foreground notification with the real preferences so STRONG fullScreenIntent is never suppressed.
        val notification = AlarmNotificationFactory.buildDoseNotification(
            context = this,
            scheduledAt = scheduledAt,
            isSnoozeTrigger = isSnooze,
            preferences = prefs,
            drugSummaryText = summaryText,
            drugCount = drugCount,
            mealRelation = mealRelation,
            isRinging = true,
        )
        val startedForeground = runCatching {
            ServiceCompat.startForeground(
                this,
                notifId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
            true
        }.getOrElse { error ->
            Timber.e(error, "Failed to start foreground AlarmRingingService")
            AnalyticsRegistry.current().recordNonFatal(
                tag = "alarm_fgs_start_error",
                message = error::class.simpleName ?: "Throwable",
                throwable = error,
            )
            val fallbackNotif = AlarmNotificationFactory.buildDoseNotification(
                context = this,
                scheduledAt = scheduledAt,
                isSnoozeTrigger = isSnooze,
                preferences = prefs,
                drugSummaryText = summaryText,
                drugCount = drugCount,
                mealRelation = mealRelation,
                isRinging = false,
                channelIdOverride = AlarmConstants.CHANNEL_FALLBACK_SOUND_ID,
            )
            runCatching { NotificationManagerCompat.from(this).notify(notifId, fallbackNotif) }
            false
        }

        if (!startedForeground) {
            _activeNotificationId.value = null
            stopSelf(startId)
            return START_NOT_STICKY
        }

        audioController.start(
            preferences = prefs,
            onFinished = {
                if (runGen == serviceGeneration) {
                    downgradeToSilentNotification()
                }
            },
        )

        return START_NOT_STICKY
    }

    private fun downgradeToSilentNotification() {
        val scheduledAt = currentScheduledMinute
        val notifId = currentNotifId
        if (scheduledAt != null && notifId != null && _activeNotificationId.value == notifId) {
            val lingeringNotification = AlarmNotificationFactory.buildDoseNotification(
                context = this,
                scheduledAt = scheduledAt,
                isSnoozeTrigger = currentIsSnooze,
                preferences = currentPreferences,
                drugSummaryText = currentSummaryText,
                drugCount = currentDrugCount,
                mealRelation = currentMealRelation,
                isRinging = false,
            )
            runCatching {
                NotificationManagerCompat.from(this).notify(notifId, lingeringNotification)
            }
        }
        stopAndClear(removeNotification = false)
    }

    private fun promoteMinimalForegroundAndStop(startId: Int) {
        runCatching {
            ServiceCompat.startForeground(
                this,
                AlarmConstants.SILENT_STOP_NOTIFICATION_ID,
                AlarmNotificationFactory.buildMinimalSilentForegroundNotification(this),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        }.onFailure { error ->
            Timber.e(error, "Failed minimal foreground promotion before stop")
            AnalyticsRegistry.current().recordNonFatal(
                tag = "alarm_fgs_minimal_stop_error",
                message = error::class.simpleName ?: "Throwable",
                throwable = error,
            )
        }
        stopAndClear(removeNotification = true, startId = startId)
    }

    private fun stopAndClear(removeNotification: Boolean, startId: Int? = null) {
        serviceGeneration += 1L
        audioController.stop()
        currentNotifId = null
        _activeNotificationId.value = null
        val stopMode = if (removeNotification) {
            ServiceCompat.STOP_FOREGROUND_REMOVE
        } else {
            ServiceCompat.STOP_FOREGROUND_DETACH
        }
        ServiceCompat.stopForeground(this, stopMode)
        if (startId != null) {
            stopSelf(startId)
        } else {
            stopSelf()
        }
    }

    override fun onDestroy() {
        serviceGeneration += 1L
        audioController.stop()
        currentNotifId = null
        _activeNotificationId.value = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun readPreferencesFromIntent(intent: Intent?): AlarmPreferences {
        if (intent == null) return AlarmPreferences()
        return AlarmPreferences(
            mode = AlarmMode.fromRaw(intent.getStringExtra(AlarmConstants.EXTRA_ALARM_MODE)),
            ringBehavior = AlarmRingBehavior.fromRaw(intent.getStringExtra(AlarmConstants.EXTRA_ALARM_RING_BEHAVIOR)),
            sound = AlarmSound.fromStorage(
                type = intent.getStringExtra(AlarmConstants.EXTRA_ALARM_SOUND_TYPE),
                value = intent.getStringExtra(AlarmConstants.EXTRA_ALARM_SOUND_VALUE),
                title = intent.getStringExtra(AlarmConstants.EXTRA_ALARM_SOUND_TITLE),
            ),
            snoozeMinutes = intent.getIntExtra(AlarmConstants.EXTRA_ALARM_SNOOZE_MINUTES, DEFAULT_ALARM_SNOOZE_MINUTES),
            vibrateEnabled = intent.getBooleanExtra(AlarmConstants.EXTRA_ALARM_VIBRATE, true),
            strongBypassSilentMode = intent.getBooleanExtra(AlarmConstants.EXTRA_ALARM_BYPASS_SILENT, true),
            showDrugNamesOnLockScreen = intent.getBooleanExtra(AlarmConstants.EXTRA_ALARM_SHOW_DRUGS_LOCKSCREEN, false),
        ).normalized()
    }

    companion object {
        private val _activeNotificationId = MutableStateFlow<Int?>(null)
        val activeNotificationIdFlow: StateFlow<Int?> = _activeNotificationId.asStateFlow()

        fun startIntent(
            context: Context,
            scheduledAt: EpochMinute,
            isSnooze: Boolean,
            preferences: AlarmPreferences,
            summaryText: String,
            drugCount: Int,
            mealRelation: String,
        ): Intent = Intent(context, AlarmRingingService::class.java).apply {
            val safePrefs = preferences.normalized()
            putExtra(AlarmConstants.EXTRA_SCHEDULED_MINUTE, scheduledAt.value)
            putExtra(AlarmConstants.EXTRA_IS_SNOOZE, isSnooze)
            putExtra(AlarmConstants.EXTRA_SUMMARY_TEXT, summaryText)
            putExtra(AlarmConstants.EXTRA_DRUG_COUNT, drugCount)
            putExtra(AlarmConstants.EXTRA_MEAL_RELATION, mealRelation)
            putExtra(AlarmConstants.EXTRA_ALARM_MODE, safePrefs.mode.name)
            putExtra(AlarmConstants.EXTRA_ALARM_RING_BEHAVIOR, safePrefs.ringBehavior.name)
            putExtra(AlarmConstants.EXTRA_ALARM_SOUND_TYPE, safePrefs.sound.storageType)
            putExtra(AlarmConstants.EXTRA_ALARM_SOUND_VALUE, safePrefs.sound.storageValue)
            putExtra(AlarmConstants.EXTRA_ALARM_SOUND_TITLE, safePrefs.sound.storageTitle)
            putExtra(AlarmConstants.EXTRA_ALARM_SNOOZE_MINUTES, safePrefs.snoozeMinutes)
            putExtra(AlarmConstants.EXTRA_ALARM_VIBRATE, safePrefs.vibrateEnabled)
            putExtra(AlarmConstants.EXTRA_ALARM_BYPASS_SILENT, safePrefs.strongBypassSilentMode)
            putExtra(AlarmConstants.EXTRA_ALARM_SHOW_DRUGS_LOCKSCREEN, safePrefs.showDrugNamesOnLockScreen)
        }

        fun stopIfMatching(context: Context, notifId: Int) {
            if (_activeNotificationId.value == notifId) {
                runCatching { context.stopService(Intent(context, AlarmRingingService::class.java)) }
            }
        }

        fun stopAny(context: Context) {
            if (_activeNotificationId.value != null) {
                runCatching { context.stopService(Intent(context, AlarmRingingService::class.java)) }
            }
        }
    }
}
