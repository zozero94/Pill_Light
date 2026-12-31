package zero.pilllight.alarm

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationManagerCompat

object AlarmChannelInitializer {
    fun ensureChannels(context: Context) {
        val manager = NotificationManagerCompat.from(context)

        // Primary channels stay silent so the user can change sounds instantly via AlarmAudioController.
        val standardChannel = NotificationChannelCompat.Builder(
            AlarmConstants.CHANNEL_STANDARD_ID,
            NotificationManagerCompat.IMPORTANCE_HIGH,
        )
            .setName("복약 알람 (일반)")
            .setDescription("복약 시간 상단 알림을 표시합니다. 알람음은 앱 설정에서 바꿀 수 있어요.")
            .setSound(null, null)
            .setVibrationEnabled(false)
            .setLightsEnabled(true)
            .setShowBadge(true)
            .build()

        val strongChannel = NotificationChannelCompat.Builder(
            AlarmConstants.CHANNEL_STRONG_ID,
            NotificationManagerCompat.IMPORTANCE_MAX,
        )
            .setName("복약 알람 (강화)")
            .setDescription("잠금화면 위에 전면 복약 화면을 띄우는 강화 알람 채널이에요.")
            .setSound(null, null)
            .setVibrationEnabled(false)
            .setLightsEnabled(true)
            .setShowBadge(true)
            .build()

        // Fallback channel used when Android 12+ blocks foreground service launch from inexact alarms.
        val defaultSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val alarmAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val fallbackChannel = NotificationChannelCompat.Builder(
            AlarmConstants.CHANNEL_FALLBACK_SOUND_ID,
            NotificationManagerCompat.IMPORTANCE_HIGH,
        )
            .setName("복약 알람 (기본 폴백)")
            .setDescription("정확한 알람 권한이 꺼져 있거나 절전으로 소리 서비스가 막힐 때 시스템 기본음으로 알려줘요.")
            .setSound(defaultSoundUri, alarmAttrs)
            .setVibrationEnabled(true)
            .setLightsEnabled(true)
            .setShowBadge(true)
            .build()

        manager.createNotificationChannelsCompat(listOf(standardChannel, strongChannel, fallbackChannel))
    }

    fun channelIdForStrong(isStrong: Boolean): String =
        if (isStrong) AlarmConstants.CHANNEL_STRONG_ID else AlarmConstants.CHANNEL_STANDARD_ID

    fun isNotificationChannelEnabled(context: Context, channelId: String): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = manager.getNotificationChannel(channelId)
            if (channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE) {
                return false
            }
        }
        return true
    }
}
