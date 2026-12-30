package zero.pilllight.alarm

import android.app.AlarmManager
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

class AlarmResyncReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in ALLOWED_ACTIONS) return
        val pendingResult = goAsync()

        val app = context.applicationContext as? PillLightApplication ?: run {
            pendingResult.finish()
            return
        }

        // Never start a foreground service from BOOT_COMPLETED on Android 14+ (targetSdk 36).
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                withTimeoutOrNull(AlarmConstants.RECEIVER_TIMEOUT_MS) {
                    AlarmChannelInitializer.ensureChannels(context)
                    val currentMin = EpochMinute(System.currentTimeMillis() / 60_000L)
                    val nowMin = EpochMinute(currentMin.value + 1L)
                    runCatching {
                        app.appComponent.resyncUpcomingAlarmsUseCase(
                            now = nowMin,
                            localHourMinute = app.appComponent.clockProvider.currentHourMinute(),
                            refillNow = currentMin,
                        )
                    }
                }
            } catch (error: Throwable) {
                Timber.e(error, "AlarmResyncReceiver failed")
                AnalyticsRegistry.current().recordNonFatal(
                    tag = "alarm_resync_error",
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
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
        )
    }
}
