package zero.friends.pilllight.data.source.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import zero.friends.pilllight.core.model.AlarmMode
import zero.friends.pilllight.core.model.AlarmPreferences
import zero.friends.pilllight.core.model.AlarmRingBehavior
import zero.friends.pilllight.core.model.AlarmSound
import zero.friends.pilllight.core.model.DEFAULT_ALARM_SNOOZE_MINUTES

@Entity(tableName = "app_meta")
data class AppMetaEntity(
    @PrimaryKey
    val key: String = SINGLETON_KEY,
    val streakDays: Int = 0,
    val themeMode: String = DEFAULT_THEME_MODE,
    val alarmMode: String = DEFAULT_ALARM_MODE,
    val alarmRingBehavior: String = DEFAULT_ALARM_RING_BEHAVIOR,
    val alarmSoundType: String = DEFAULT_ALARM_SOUND_TYPE,
    val alarmSoundValue: String = "",
    val alarmSoundTitle: String = "",
    val alarmSnoozeMinutes: Int = DEFAULT_ALARM_SNOOZE_MINUTES,
    val alarmVibrateEnabled: Boolean = true,
    val alarmStrongBypassSilent: Boolean = true,
    val alarmShowDrugNamesOnLockScreen: Boolean = false,
) {
    fun toAlarmPreferences(): AlarmPreferences = AlarmPreferences(
        mode = AlarmMode.fromRaw(alarmMode),
        ringBehavior = AlarmRingBehavior.fromRaw(alarmRingBehavior),
        sound = AlarmSound.fromStorage(
            type = alarmSoundType,
            value = alarmSoundValue,
            title = alarmSoundTitle,
        ),
        snoozeMinutes = alarmSnoozeMinutes.coerceIn(1, 120),
        vibrateEnabled = alarmVibrateEnabled,
        strongBypassSilentMode = alarmStrongBypassSilent,
        showDrugNamesOnLockScreen = alarmShowDrugNamesOnLockScreen,
    )

    fun withAlarmPreferences(preferences: AlarmPreferences): AppMetaEntity {
        val safe = preferences.normalized()
        return copy(
            alarmMode = safe.mode.name,
            alarmRingBehavior = safe.ringBehavior.name,
            alarmSoundType = safe.sound.storageType,
            alarmSoundValue = safe.sound.storageValue,
            alarmSoundTitle = safe.sound.storageTitle,
            alarmSnoozeMinutes = safe.snoozeMinutes,
            alarmVibrateEnabled = safe.vibrateEnabled,
            alarmStrongBypassSilent = safe.strongBypassSilentMode,
            alarmShowDrugNamesOnLockScreen = safe.showDrugNamesOnLockScreen,
        )
    }

    companion object {
        const val SINGLETON_KEY = "singleton"
        const val DEFAULT_THEME_MODE = "SYSTEM"
        const val DEFAULT_ALARM_MODE = "STANDARD"
        const val DEFAULT_ALARM_RING_BEHAVIOR = "CONTINUOUS"
        const val DEFAULT_ALARM_SOUND_TYPE = AlarmSound.TYPE_SYSTEM_DEFAULT
    }
}
