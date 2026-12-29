package zero.friends.pilllight.alarm

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.core.app.AlarmManagerCompat
import androidx.core.content.ContextCompat
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.ExactAlarmPermissionStatus
import zero.friends.pilllight.core.model.FullScreenIntentPermissionStatus

object AlarmConstants {
    const val CHANNEL_STANDARD_ID = "pilllight_dose_standard_silent_v1"
    const val CHANNEL_STRONG_ID = "pilllight_dose_strong_silent_v1"
    const val CHANNEL_FALLBACK_SOUND_ID = "pilllight_dose_fallback_sound_v1"

    const val ACTION_TRIGGER_SLOT = "zero.friends.pilllight.alarm.ACTION_TRIGGER_SLOT"
    const val ACTION_TAKE_NOW = "zero.friends.pilllight.alarm.ACTION_TAKE_NOW"
    const val ACTION_SNOOZE = "zero.friends.pilllight.alarm.ACTION_SNOOZE"
    const val ACTION_DISMISS = "zero.friends.pilllight.alarm.ACTION_DISMISS"
    const val ACTION_STOP_RINGING = "zero.friends.pilllight.alarm.ACTION_STOP_RINGING"

    const val EXTRA_SCHEDULED_MINUTE = "extra_scheduled_minute"
    const val EXTRA_IS_SNOOZE = "extra_is_snooze"
    const val EXTRA_TARGET_NOTIFICATION_ID = "extra_target_notification_id"
    const val EXTRA_SUMMARY_TEXT = "extra_summary_text"
    const val EXTRA_DRUG_COUNT = "extra_drug_count"
    const val EXTRA_MEAL_RELATION = "extra_meal_relation"

    const val EXTRA_ALARM_MODE = "extra_alarm_mode"
    const val EXTRA_ALARM_RING_BEHAVIOR = "extra_alarm_ring_behavior"
    const val EXTRA_ALARM_SOUND_TYPE = "extra_alarm_sound_type"
    const val EXTRA_ALARM_SOUND_VALUE = "extra_alarm_sound_value"
    const val EXTRA_ALARM_SOUND_TITLE = "extra_alarm_sound_title"
    const val EXTRA_ALARM_SNOOZE_MINUTES = "extra_alarm_snooze_minutes"
    const val EXTRA_ALARM_VIBRATE = "extra_alarm_vibrate"
    const val EXTRA_ALARM_BYPASS_SILENT = "extra_alarm_bypass_silent"
    const val EXTRA_ALARM_SHOW_DRUGS_LOCKSCREEN = "extra_alarm_show_drugs_lockscreen"
    const val EXTRA_DEBUG_MODE_OVERRIDE = "extra_debug_mode_override"
    const val EXTRA_DEBUG_FORCE_LOCKED = "extra_debug_force_locked"

    const val DEBUG_TRIGGER_REQUEST_CODE = 1_999_001

    const val PREFS_NAME = "pilllight_alarm_scheduler"
    const val KEY_SCHEDULED_SLOTS = "scheduled_slot_minutes"
    const val KEY_SCHEDULED_SNOOZES = "scheduled_snooze_minutes"

    const val RINGING_TIMEOUT_MS = 60_000L
    const val PREVIEW_TIMEOUT_MS = 4_000L
    const val RECEIVER_TIMEOUT_MS = 8_000L

    // 500_000_000 minutes (~951 years) prevents PendingIntent requestCode collisions across 30+ rolling slots.
    private const val REQUEST_MOD = 500_000_000
    private const val SLOT_REQUEST_BASE = 10_000
    private const val SNOOZE_REQUEST_BASE = 510_000_000
    private const val SHOW_REQUEST_BASE = 1_010_000_000
    private const val NOTIFICATION_BASE = 1_510_000_000

    fun slotRequestCode(scheduledAt: EpochMinute): Int =
        SLOT_REQUEST_BASE + positiveMod(scheduledAt.value, REQUEST_MOD)

    fun snoozeRequestCode(scheduledAt: EpochMinute): Int =
        SNOOZE_REQUEST_BASE + positiveMod(scheduledAt.value, REQUEST_MOD)

    fun showIntentRequestCode(scheduledAt: EpochMinute): Int =
        SHOW_REQUEST_BASE + positiveMod(scheduledAt.value, REQUEST_MOD)

    fun notificationId(scheduledAt: EpochMinute): Int =
        NOTIFICATION_BASE + positiveMod(scheduledAt.value, REQUEST_MOD)

    private fun positiveMod(value: Long, modulus: Int): Int {
        val mod = (value % modulus).toInt()
        return if (mod < 0) mod + modulus else mod
    }
}

object AlarmUriValidator {
    fun isAllowedRingtoneUri(context: Context, rawUri: String): Boolean {
        val trimmed = rawUri.trim()
        if (trimmed.isEmpty()) return false
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return false
        return isAllowedRingtoneUri(context.packageName, uri)
    }

    internal fun isAllowedRingtoneUri(appPackageName: String, uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != ContentResolver.SCHEME_CONTENT) return false
        val authority = uri.authority?.lowercase().orEmpty()
        if (authority.isBlank()) return false
        val ownPkg = appPackageName.lowercase()
        if (authority == ownPkg || authority.startsWith("$ownPkg.")) return false
        return true
    }
}

object AlarmPermissionCompat {
    fun canScheduleExactAlarms(context: Context): Boolean {
        val alarmManager = ContextCompat.getSystemService(context, AlarmManager::class.java) ?: return false
        return AlarmManagerCompat.canScheduleExactAlarms(alarmManager)
    }

    fun exactAlarmStatus(context: Context): ExactAlarmPermissionStatus =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            ExactAlarmPermissionStatus.NotApplicable
        } else if (canScheduleExactAlarms(context)) {
            ExactAlarmPermissionStatus.Granted
        } else {
            ExactAlarmPermissionStatus.Denied
        }

    fun canUseFullScreenIntent(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        val notificationManager = ContextCompat.getSystemService(context, NotificationManager::class.java)
            ?: return false
        return notificationManager.canUseFullScreenIntent()
    }

    fun fullScreenIntentStatus(context: Context): FullScreenIntentPermissionStatus =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            FullScreenIntentPermissionStatus.NotApplicable
        } else if (canUseFullScreenIntent(context)) {
            FullScreenIntentPermissionStatus.Granted
        } else {
            FullScreenIntentPermissionStatus.Denied
        }
}
