package zero.pilllight.alarm

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.PendingIntentCompat
import zero.pilllight.R
import zero.pilllight.core.model.AlarmMode
import zero.pilllight.core.model.AlarmPreferences
import zero.pilllight.core.model.EpochMinute

object AlarmNotificationFactory {
    fun buildDoseNotification(
        context: Context,
        scheduledAt: EpochMinute,
        isSnoozeTrigger: Boolean,
        preferences: AlarmPreferences,
        drugSummaryText: String,
        drugCount: Int,
        mealRelation: String,
        isRinging: Boolean,
        channelIdOverride: String? = null,
    ): Notification {
        val isStrong = preferences.mode == AlarmMode.STRONG
        val notifId = AlarmConstants.notificationId(scheduledAt)
        val channelId = channelIdOverride ?: AlarmChannelInitializer.channelIdForStrong(isStrong)

        val alertIntent = Intent(context, AlarmAlertActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(AlarmConstants.EXTRA_SCHEDULED_MINUTE, scheduledAt.value)
            putExtra(AlarmConstants.EXTRA_IS_SNOOZE, isSnoozeTrigger)
        }
        val contentPendingIntent = PendingIntentCompat.getActivity(
            context,
            AlarmConstants.slotRequestCode(scheduledAt),
            alertIntent,
            PendingIntent.FLAG_UPDATE_CURRENT,
            false,
        )

        val takeNowPi = actionPendingIntent(
            context = context,
            action = AlarmConstants.ACTION_TAKE_NOW,
            requestCode = notifId + 1,
            scheduledAt = scheduledAt,
            isSnoozeTrigger = isSnoozeTrigger,
        )
        val snoozePi = actionPendingIntent(
            context = context,
            action = AlarmConstants.ACTION_SNOOZE,
            requestCode = notifId + 2,
            scheduledAt = scheduledAt,
            isSnoozeTrigger = isSnoozeTrigger,
        )
        val dismissPi = actionPendingIntent(
            context = context,
            action = AlarmConstants.ACTION_DISMISS,
            requestCode = notifId + 3,
            scheduledAt = scheduledAt,
            isSnoozeTrigger = isSnoozeTrigger,
        )

        val safeTitle = if (isSnoozeTrigger) "다시 알림 · 복약 시간이에요" else "복약 시간이에요"
        val privateSummary = "복용할 약 ${drugCount.coerceAtLeast(1)}종 (${mealRelation.ifBlank { "복약 시간" }})"
        val bodyText = if (preferences.showDrugNamesOnLockScreen && drugSummaryText.isNotBlank()) {
            drugSummaryText
        } else {
            privateSummary
        }

        val publicNotification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_pilllight)
            .setContentTitle(safeTitle)
            .setContentText(privateSummary)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .build()

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_pilllight)
            .setContentTitle(safeTitle)
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setCategory(if (isStrong) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
            .setPriority(if (isStrong) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
            .setVisibility(
                if (preferences.showDrugNamesOnLockScreen) {
                    NotificationCompat.VISIBILITY_PUBLIC
                } else {
                    NotificationCompat.VISIBILITY_PRIVATE
                },
            )
            .setPublicVersion(publicNotification)
            .setContentIntent(contentPendingIntent)
            .setDeleteIntent(dismissPi)
            .setOngoing(isRinging)
            .setAutoCancel(false)
            .setOnlyAlertOnce(!isRinging)
            .addAction(0, "먹었어요 ✓", takeNowPi)
            .addAction(0, "${preferences.snoozeMinutes}분 뒤 다시", snoozePi)

        if (isRinging) {
            builder.addAction(0, "알람 끄기", dismissPi)
        }

        // 1.1 B안 확장 포인트: 추후 SYSTEM_ALERT_WINDOW 권한 추가 시 화면이 켜져 있는 동안에도
        // 오버레이로 AlarmAlertActivity를 바로 띄우는 분기를 이곳/AlarmRingingService에 연결한다.
        if (isStrong && isRinging && channelIdOverride == null && contentPendingIntent != null) {
            builder.setFullScreenIntent(contentPendingIntent, true)
        }

        return builder.build()
    }

    fun buildMinimalSilentForegroundNotification(context: Context): Notification =
        NotificationCompat.Builder(context, AlarmConstants.CHANNEL_STANDARD_ID)
            .setSmallIcon(R.drawable.ic_stat_pilllight)
            .setContentTitle("복약 알람")
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .build()

    private fun actionPendingIntent(
        context: Context,
        action: String,
        requestCode: Int,
        scheduledAt: EpochMinute,
        isSnoozeTrigger: Boolean,
    ): PendingIntent? {
        val intent = Intent(context, AlarmActionReceiver::class.java).apply {
            this.action = action
            putExtra(AlarmConstants.EXTRA_SCHEDULED_MINUTE, scheduledAt.value)
            putExtra(AlarmConstants.EXTRA_IS_SNOOZE, isSnoozeTrigger)
        }
        return PendingIntentCompat.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT,
            false,
        )
    }
}
