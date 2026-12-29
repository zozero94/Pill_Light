package zero.friends.pilllight.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.AlarmManagerCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.PendingIntentCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import zero.friends.pilllight.BuildConfig
import zero.friends.pilllight.core.model.AlarmMode
import zero.friends.pilllight.core.model.DebugAlarmFireOverride
import zero.friends.pilllight.core.model.DoseAlarmPlan
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.PrescriptionId
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.MedicationRepository
import zero.friends.pilllight.shared.bridge.AnalyticsRegistry

class AndroidAlarmScheduler(
    private val context: Context,
    private val medicationRepository: MedicationRepository,
    private val clockNowEpochMillis: () -> Long = System::currentTimeMillis,
) : AlarmScheduler {

    private val mutex = Mutex()
    private val prefs by lazy {
        context.getSharedPreferences(AlarmConstants.PREFS_NAME, Context.MODE_PRIVATE)
    }

    override suspend fun schedulePlan(prescriptionId: PrescriptionId, plan: DoseAlarmPlan) {
        // Unified slot alarms are synchronized via syncUnifiedSlotAlarms().
    }

    override suspend fun rescheduleNextAlarm(prescriptionId: PrescriptionId, newAlarmAt: EpochMinute) {
        // Unified slot alarms are synchronized via syncUnifiedSlotAlarms().
    }

    override suspend fun syncUnifiedSlotAlarms(slotMinutes: List<EpochMinute>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val alarmManager = ContextCompat.getSystemService(context, AlarmManager::class.java) ?: return@withLock
            val mode = runCatching { medicationRepository.getAlarmPreferences().mode }.getOrDefault(AlarmMode.STANDARD)
            val nowMs = clockNowEpochMillis()
            val nowMinute = nowMs / 60_000L

            // Only schedule strictly future slots so a just-triggered slot is never pushed to now+1s in a loop.
            val targetMinutes = slotMinutes
                .map(EpochMinute::value)
                .filter { it * 60_000L > nowMs }
                .distinct()
                .sorted()
                .take(MAX_SCHEDULED_SLOTS)
                .toSet()

            val previousMinutes = readStoredMinutes(AlarmConstants.KEY_SCHEDULED_SLOTS)
            for (removed in previousMinutes - targetMinutes) {
                cancelPendingTrigger(alarmManager, AlarmConstants.slotRequestCode(EpochMinute(removed)))
            }

            // Clean up only snoozes older than the retention window; active/stale snoozes are pruned
            // against DB state by ResyncUpcomingAlarmsUseCase / CompleteAlarmSlotUseCase / cancelAll.
            val previousSnoozes = readStoredMinutes(AlarmConstants.KEY_SCHEDULED_SNOOZES)
            val retainedSnoozes = computeRetainedSnoozes(previousSnoozes, nowMinute)
            for (removedSnooze in previousSnoozes - retainedSnoozes) {
                cancelPendingTrigger(alarmManager, AlarmConstants.snoozeRequestCode(EpochMinute(removedSnooze)))
                NotificationManagerCompat.from(context).cancel(AlarmConstants.notificationId(EpochMinute(removedSnooze)))
            }
            if (retainedSnoozes != previousSnoozes) {
                writeStoredMinutes(AlarmConstants.KEY_SCHEDULED_SNOOZES, retainedSnoozes)
            }

            val canExact = AlarmManagerCompat.canScheduleExactAlarms(alarmManager)
            val scheduledSuccessfully = mutableSetOf<Long>()
            for (minute in targetMinutes) {
                val triggerAtMs = minute * 60_000L
                val ok = scheduleSingleTrigger(
                    alarmManager = alarmManager,
                    requestCode = AlarmConstants.slotRequestCode(EpochMinute(minute)),
                    scheduledAt = EpochMinute(minute),
                    triggerAtMs = triggerAtMs,
                    isSnooze = false,
                    mode = mode,
                    canExact = canExact,
                )
                if (ok) scheduledSuccessfully += minute
            }
            writeStoredMinutes(AlarmConstants.KEY_SCHEDULED_SLOTS, scheduledSuccessfully)
        }
    }

    override suspend fun scheduleSnoozeAlarm(scheduledAt: EpochMinute, snoozeUntil: EpochMinute) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val alarmManager = ContextCompat.getSystemService(context, AlarmManager::class.java)
                    ?: return@withLock
                val mode = runCatching { medicationRepository.getAlarmPreferences().mode }
                    .getOrDefault(AlarmMode.STANDARD)
                val canExact = AlarmManagerCompat.canScheduleExactAlarms(alarmManager)
                val triggerAtMs = (snoozeUntil.value * 60_000L).coerceAtLeast(clockNowEpochMillis() + 1_000L)
                val ok = scheduleSingleTrigger(
                    alarmManager = alarmManager,
                    requestCode = AlarmConstants.snoozeRequestCode(scheduledAt),
                    scheduledAt = scheduledAt,
                    triggerAtMs = triggerAtMs,
                    isSnooze = true,
                    mode = mode,
                    canExact = canExact,
                )
                if (ok) {
                    val updated = readStoredMinutes(AlarmConstants.KEY_SCHEDULED_SNOOZES).toMutableSet()
                    updated += scheduledAt.value
                    writeStoredMinutes(AlarmConstants.KEY_SCHEDULED_SNOOZES, updated)
                }
            }
        }

    override suspend fun getScheduledSnoozeSlots(): Set<EpochMinute> = withContext(Dispatchers.IO) {
        mutex.withLock {
            readStoredMinutes(AlarmConstants.KEY_SCHEDULED_SNOOZES)
                .map(::EpochMinute)
                .toSet()
        }
    }

    suspend fun getScheduledSlotMinutes(): Set<EpochMinute> = withContext(Dispatchers.IO) {
        mutex.withLock {
            readStoredMinutes(AlarmConstants.KEY_SCHEDULED_SLOTS)
                .map(::EpochMinute)
                .toSet()
        }
    }

    suspend fun scheduleDebugDelayedAlarm(
        scheduledAt: EpochMinute,
        delaySeconds: Int,
        override: DebugAlarmFireOverride,
    ): Boolean = withContext(Dispatchers.IO) {
        if (!BuildConfig.DEBUG) return@withContext false
        mutex.withLock {
            val alarmManager = ContextCompat.getSystemService(context, AlarmManager::class.java)
                ?: return@withLock false
            val modeOverride = when (override) {
                DebugAlarmFireOverride.STANDARD -> AlarmMode.STANDARD
                DebugAlarmFireOverride.STRONG -> AlarmMode.STRONG
                DebugAlarmFireOverride.CURRENT_PREFERENCES,
                DebugAlarmFireOverride.SNOOZE,
                -> null
            }
            val effectiveMode = modeOverride
                ?: runCatching { medicationRepository.getAlarmPreferences().mode }.getOrDefault(AlarmMode.STANDARD)
            val isSnooze = override == DebugAlarmFireOverride.SNOOZE
            val canExact = AlarmManagerCompat.canScheduleExactAlarms(alarmManager)
            val triggerAtMs = clockNowEpochMillis() + delaySeconds.coerceIn(1, 60) * 1_000L

            scheduleSingleTrigger(
                alarmManager = alarmManager,
                requestCode = AlarmConstants.DEBUG_TRIGGER_REQUEST_CODE,
                scheduledAt = scheduledAt,
                triggerAtMs = triggerAtMs,
                isSnooze = isSnooze,
                mode = effectiveMode,
                canExact = canExact,
                debugModeOverride = modeOverride,
            )
        }
    }

    override suspend fun cancelSlotAlarmAndNotification(scheduledAt: EpochMinute) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val alarmManager = ContextCompat.getSystemService(context, AlarmManager::class.java)
            if (alarmManager != null) {
                cancelPendingTrigger(alarmManager, AlarmConstants.slotRequestCode(scheduledAt))
                cancelPendingTrigger(alarmManager, AlarmConstants.snoozeRequestCode(scheduledAt))
            }
            val slots = readStoredMinutes(AlarmConstants.KEY_SCHEDULED_SLOTS).toMutableSet()
            if (slots.remove(scheduledAt.value)) {
                writeStoredMinutes(AlarmConstants.KEY_SCHEDULED_SLOTS, slots)
            }
            val snoozes = readStoredMinutes(AlarmConstants.KEY_SCHEDULED_SNOOZES).toMutableSet()
            if (snoozes.remove(scheduledAt.value)) {
                writeStoredMinutes(AlarmConstants.KEY_SCHEDULED_SNOOZES, snoozes)
            }

            val notifId = AlarmConstants.notificationId(scheduledAt)
            NotificationManagerCompat.from(context).cancel(notifId)
            AlarmRingingService.stopIfMatching(context, notifId)
        }
    }

    override suspend fun cancelAllAlarmsAndNotifications() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val alarmManager = ContextCompat.getSystemService(context, AlarmManager::class.java)
            if (alarmManager != null) {
                readStoredMinutes(AlarmConstants.KEY_SCHEDULED_SLOTS).forEach { minute ->
                    cancelPendingTrigger(alarmManager, AlarmConstants.slotRequestCode(EpochMinute(minute)))
                }
                readStoredMinutes(AlarmConstants.KEY_SCHEDULED_SNOOZES).forEach { minute ->
                    cancelPendingTrigger(alarmManager, AlarmConstants.snoozeRequestCode(EpochMinute(minute)))
                }
            }
            writeStoredMinutes(AlarmConstants.KEY_SCHEDULED_SLOTS, emptySet())
            writeStoredMinutes(AlarmConstants.KEY_SCHEDULED_SNOOZES, emptySet())
            NotificationManagerCompat.from(context).cancelAll()
            AlarmRingingService.stopAny(context)
        }
    }

    private fun scheduleSingleTrigger(
        alarmManager: AlarmManager,
        requestCode: Int,
        scheduledAt: EpochMinute,
        triggerAtMs: Long,
        isSnooze: Boolean,
        mode: AlarmMode,
        canExact: Boolean,
        debugModeOverride: AlarmMode? = null,
    ): Boolean {
        val triggerIntent = Intent(context, AlarmTriggerReceiver::class.java).apply {
            action = AlarmConstants.ACTION_TRIGGER_SLOT
            putExtra(AlarmConstants.EXTRA_SCHEDULED_MINUTE, scheduledAt.value)
            putExtra(AlarmConstants.EXTRA_IS_SNOOZE, isSnooze)
            if (BuildConfig.DEBUG && debugModeOverride != null) {
                putExtra(AlarmConstants.EXTRA_DEBUG_MODE_OVERRIDE, debugModeOverride.name)
            }
        }
        val operation = PendingIntentCompat.getBroadcast(
            context,
            requestCode,
            triggerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT,
            false,
        ) ?: return false

        return runCatching {
            when {
                mode == AlarmMode.STRONG && canExact -> {
                    val showIntent = Intent(context, AlarmAlertActivity::class.java).apply {
                        putExtra(AlarmConstants.EXTRA_SCHEDULED_MINUTE, scheduledAt.value)
                        putExtra(AlarmConstants.EXTRA_IS_SNOOZE, isSnooze)
                    }
                    val showPi = PendingIntentCompat.getActivity(
                        context,
                        AlarmConstants.showIntentRequestCode(scheduledAt),
                        showIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT,
                        false,
                    ) ?: return false
                    AlarmManagerCompat.setAlarmClock(alarmManager, triggerAtMs, showPi, operation)
                }
                canExact -> {
                    AlarmManagerCompat.setExactAndAllowWhileIdle(
                        alarmManager,
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMs,
                        operation,
                    )
                }
                else -> {
                    AlarmManagerCompat.setAndAllowWhileIdle(
                        alarmManager,
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMs,
                        operation,
                    )
                }
            }
            true
        }.getOrElse { error ->
            Timber.w(error, "Failed to schedule alarm for minute=%d", scheduledAt.value)
            AnalyticsRegistry.current().recordNonFatal(
                tag = "alarm_schedule_error",
                message = error::class.simpleName ?: "Throwable",
                throwable = error,
            )
            false
        }
    }

    private fun cancelPendingTrigger(alarmManager: AlarmManager, requestCode: Int) {
        val intent = Intent(context, AlarmTriggerReceiver::class.java).apply {
            action = AlarmConstants.ACTION_TRIGGER_SLOT
        }
        val existing = PendingIntentCompat.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE,
            false,
        ) ?: return
        alarmManager.cancel(existing)
        existing.cancel()
    }

    private fun readStoredMinutes(key: String): Set<Long> =
        prefs.getStringSet(key, emptySet())
            .orEmpty()
            .mapNotNull(String::toLongOrNull)
            .toSet()

    private fun writeStoredMinutes(key: String, values: Set<Long>) {
        // commit() ensures persistence completes before BroadcastReceiver.pendingResult.finish().
        prefs.edit()
            .putStringSet(key, values.mapTo(HashSet(), Long::toString))
            .commit()
    }

    companion object {
        const val MAX_SCHEDULED_SLOTS = 30
        private const val SNOOZE_RETENTION_WINDOW_MINUTES = 120L

        internal fun computeRetainedSnoozes(
            previousSnoozes: Set<Long>,
            nowMinute: Long,
        ): Set<Long> = previousSnoozes.filterTo(HashSet()) {
            it >= nowMinute - SNOOZE_RETENTION_WINDOW_MINUTES
        }
    }
}
