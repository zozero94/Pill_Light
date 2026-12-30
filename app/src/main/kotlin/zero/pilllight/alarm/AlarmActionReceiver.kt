package zero.pilllight.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import zero.pilllight.PillLightApplication
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.shared.bridge.AnalyticsRegistry

class AlarmActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in ALLOWED_ACTIONS) return
        val scheduledValue = intent.getLongExtra(AlarmConstants.EXTRA_SCHEDULED_MINUTE, Long.MIN_VALUE)
        if (scheduledValue == Long.MIN_VALUE) return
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
                    val nowMin = EpochMinute(System.currentTimeMillis() / 60_000L)
                    when (action) {
                        AlarmConstants.ACTION_TAKE_NOW -> {
                            runCatching {
                                app.appComponent.completeAlarmSlotUseCase(
                                    scheduledAt = scheduledAt,
                                    takenAt = nowMin,
                                    localHourMinute = app.appComponent.clockProvider.currentHourMinute(),
                                )
                            }.onFailure { error ->
                                AnalyticsRegistry.current().recordNonFatal(
                                    tag = "alarm_action_take_error",
                                    message = error::class.simpleName ?: "Throwable",
                                    throwable = error,
                                )
                            }
                        }
                        AlarmConstants.ACTION_SNOOZE -> {
                            runCatching {
                                app.appComponent.snoozeAlarmSlotUseCase(
                                    scheduledAt = scheduledAt,
                                    now = nowMin,
                                )
                            }.onFailure { error ->
                                AnalyticsRegistry.current().recordNonFatal(
                                    tag = "alarm_action_snooze_error",
                                    message = error::class.simpleName ?: "Throwable",
                                    throwable = error,
                                )
                            }
                        }
                        AlarmConstants.ACTION_DISMISS -> {
                            runCatching {
                                app.appComponent.provideAlarmScheduler()
                                    .cancelSlotAlarmAndNotification(scheduledAt)
                            }
                        }
                    }
                }
            } catch (error: Throwable) {
                Timber.e(error, "AlarmActionReceiver failed")
                AnalyticsRegistry.current().recordNonFatal(
                    tag = "alarm_action_error",
                    message = error::class.simpleName ?: "Throwable",
                    throwable = error,
                )
            } finally {
                scope.cancel()
                pendingResult.finish()
            }
        }
    }

    companion object {
        private val ALLOWED_ACTIONS = setOf(
            AlarmConstants.ACTION_TAKE_NOW,
            AlarmConstants.ACTION_SNOOZE,
            AlarmConstants.ACTION_DISMISS,
        )
    }
}
