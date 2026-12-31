package zero.pilllight.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import zero.pilllight.BuildConfig
import zero.pilllight.PillLightApplication
import zero.pilllight.core.model.AlarmMode
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.shared.bridge.AnalyticsRegistry

class AlarmTriggerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AlarmConstants.ACTION_TRIGGER_SLOT) return
        val scheduledValue = intent.getLongExtra(AlarmConstants.EXTRA_SCHEDULED_MINUTE, Long.MIN_VALUE)
        if (scheduledValue == Long.MIN_VALUE) return
        val isSnooze = intent.getBooleanExtra(AlarmConstants.EXTRA_IS_SNOOZE, false)
        val scheduledAt = EpochMinute(scheduledValue)
        val pendingResult = goAsync()

        val app = context.applicationContext as? PillLightApplication ?: run {
            pendingResult.finish()
            return
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                withTimeoutOrNull(AlarmConstants.RECEIVER_TIMEOUT_MS) {
                    AlarmChannelInitializer.ensureChannels(context)
                    val payload = app.appComponent.loadAlarmTriggerPayloadUseCase(scheduledAt)
                    if (payload != null) {
                        val effectivePreferences = if (BuildConfig.DEBUG) {
                            val overrideRaw = intent.getStringExtra(AlarmConstants.EXTRA_DEBUG_MODE_OVERRIDE)
                            val overrideMode = AlarmMode.entries.firstOrNull { it.name == overrideRaw }
                            if (overrideMode != null) {
                                payload.preferences.copy(mode = overrideMode)
                            } else {
                                payload.preferences
                            }
                        } else {
                            payload.preferences
                        }
                        val targetChannelId = AlarmChannelInitializer.channelIdForStrong(
                            effectivePreferences.mode == AlarmMode.STRONG,
                        )
                        val canPostAlarm = AlarmChannelInitializer.isNotificationChannelEnabled(
                            context = context,
                            channelId = targetChannelId,
                        )
                        if (!canPostAlarm) {
                            Timber.i("Skipping alarm firing: notifications or channel disabled (%s)", targetChannelId)
                            AnalyticsRegistry.current().logEvent(
                                name = "alarm_skipped_notifications_disabled",
                                params = mapOf("channel" to targetChannelId),
                            )
                        } else {
                            val serviceIntent = AlarmRingingService.startIntent(
                                context = context,
                                scheduledAt = scheduledAt,
                                isSnooze = isSnooze,
                                preferences = effectivePreferences,
                                summaryText = payload.drugSummaryText,
                                drugCount = payload.drugCount,
                                mealRelation = payload.mealRelation,
                            )
                            val startedService = runCatching {
                                ContextCompat.startForegroundService(context, serviceIntent)
                                true
                            }.getOrElse { error ->
                                Timber.e(error, "Failed to start AlarmRingingService; posting fallback notification")
                                AnalyticsRegistry.current().recordNonFatal(
                                    tag = "alarm_trigger_fgs_fallback",
                                    message = error::class.simpleName ?: "Throwable",
                                    throwable = error,
                                )
                                false
                            }
                            if (!startedService) {
                                val notifId = AlarmConstants.notificationId(scheduledAt)
                                val fallbackNotification = AlarmNotificationFactory.buildDoseNotification(
                                    context = context,
                                    scheduledAt = scheduledAt,
                                    isSnoozeTrigger = isSnooze,
                                    preferences = effectivePreferences,
                                    drugSummaryText = payload.drugSummaryText,
                                    drugCount = payload.drugCount,
                                    mealRelation = payload.mealRelation,
                                    isRinging = false,
                                    channelIdOverride = AlarmConstants.CHANNEL_FALLBACK_SOUND_ID,
                                )
                                runCatching {
                                    NotificationManagerCompat.from(context).notify(notifId, fallbackNotification)
                                }
                            }
                        }
                    }

                    // Advance past the current slot (+1 min) so the just-triggered PENDING slot never loops at now+1s.
                    val nowMin = System.currentTimeMillis() / 60_000L
                    val nextFrom = EpochMinute(maxOf(nowMin, scheduledAt.value) + 1L)
                    runCatching {
                        app.appComponent.resyncUpcomingAlarmsUseCase(
                            now = nextFrom,
                            localHourMinute = app.appComponent.clockProvider.currentHourMinute(),
                            refillNow = EpochMinute(nowMin),
                        )
                    }
                }
            } catch (error: Throwable) {
                Timber.e(error, "AlarmTriggerReceiver failed")
                AnalyticsRegistry.current().recordNonFatal(
                    tag = "alarm_trigger_error",
                    message = error::class.simpleName ?: "Throwable",
                    throwable = error,
                )
            } finally {
                scope.cancel()
                pendingResult.finish()
            }
        }
    }
}
