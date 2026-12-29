package zero.friends.pilllight.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val DEFAULT_ALARM_SNOOZE_MINUTES = 10
val ALLOWED_ALARM_SNOOZE_MINUTES: List<Int> = listOf(5, 10, 15, 30)

@Serializable
enum class AlarmMode {
    STANDARD,
    STRONG,
    ;

    val displayName: String
        get() = when (this) {
            STANDARD -> "일반 알람"
            STRONG -> "강화 알람"
        }

    companion object {
        fun fromRaw(raw: String?): AlarmMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: STANDARD
    }
}

@Serializable
enum class AlarmRingBehavior {
    CONTINUOUS,
    ONCE,
    ;

    val displayName: String
        get() = when (this) {
            CONTINUOUS -> "계속 울리기"
            ONCE -> "1번만 울리기"
        }

    companion object {
        fun fromRaw(raw: String?): AlarmRingBehavior =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: CONTINUOUS
    }
}

@Serializable
enum class BuiltInAlarmSound(
    val resourceKey: String,
    val displayName: String,
    val subtitle: String,
) {
    CHIME(
        resourceKey = "alarm_chime",
        displayName = "맑은 차임",
        subtitle = "은은하고 기분 좋은 화음",
    ),
    BELL(
        resourceKey = "alarm_bell",
        displayName = "부드러운 종소리",
        subtitle = "따뜻하고 차분한 종소리",
    ),
    BRIGHT(
        resourceKey = "alarm_bright",
        displayName = "또렷한 벨",
        subtitle = "맑고 선명한 알림음",
    ),
    URGENT(
        resourceKey = "alarm_urgent",
        displayName = "긴급 알람",
        subtitle = "놓치지 않는 강한 신호음",
    ),
    ;

    companion object {
        fun fromKey(raw: String?): BuiltInAlarmSound? {
            val normalized = raw?.trim().orEmpty()
            if (normalized.isEmpty()) return null
            return entries.firstOrNull {
                it.resourceKey.equals(normalized, ignoreCase = true) ||
                    it.name.equals(normalized, ignoreCase = true)
            }
        }
    }
}

@Serializable
sealed interface AlarmSound {
    @Serializable
    @SerialName("system_default")
    data object SystemDefault : AlarmSound

    @Serializable
    @SerialName("built_in")
    data class BuiltIn(val preset: BuiltInAlarmSound) : AlarmSound

    @Serializable
    @SerialName("device_uri")
    data class DeviceUri(
        val uri: String,
        val displayName: String = "",
    ) : AlarmSound

    @Serializable
    @SerialName("vibrate_only")
    data object VibrateOnly : AlarmSound

    fun normalized(): AlarmSound = when (this) {
        is DeviceUri -> {
            val safeUri = uri.trim()
            if (safeUri.isBlank()) {
                SystemDefault
            } else {
                DeviceUri(
                    uri = safeUri,
                    displayName = displayName.trim().take(80),
                )
            }
        }
        SystemDefault, is BuiltIn, VibrateOnly -> this
    }

    val label: String
        get() = when (this) {
            SystemDefault -> "기기 기본음"
            is BuiltIn -> preset.displayName
            is DeviceUri -> displayName.trim().ifBlank { "선택한 사운드" }
            VibrateOnly -> "진동만"
        }

    val storageType: String
        get() = when (this) {
            SystemDefault -> TYPE_SYSTEM_DEFAULT
            is BuiltIn -> TYPE_BUILT_IN
            is DeviceUri -> TYPE_DEVICE_URI
            VibrateOnly -> TYPE_VIBRATE_ONLY
        }

    val storageValue: String
        get() = when (val safe = normalized()) {
            AlarmSound.SystemDefault -> ""
            is AlarmSound.BuiltIn -> safe.preset.resourceKey
            is AlarmSound.DeviceUri -> safe.uri
            AlarmSound.VibrateOnly -> ""
        }

    val storageTitle: String
        get() = when (val safe = normalized()) {
            is AlarmSound.DeviceUri -> safe.displayName
            AlarmSound.SystemDefault, is AlarmSound.BuiltIn, AlarmSound.VibrateOnly -> ""
        }

    companion object {
        const val TYPE_SYSTEM_DEFAULT = "SYSTEM_DEFAULT"
        const val TYPE_BUILT_IN = "BUILT_IN"
        const val TYPE_DEVICE_URI = "DEVICE_URI"
        const val TYPE_VIBRATE_ONLY = "VIBRATE_ONLY"

        fun fromStorage(
            type: String?,
            value: String?,
            title: String?,
        ): AlarmSound = when (type?.trim()?.uppercase()) {
            TYPE_BUILT_IN -> BuiltInAlarmSound.fromKey(value)?.let(::BuiltIn) ?: SystemDefault
            TYPE_DEVICE_URI -> DeviceUri(
                uri = value.orEmpty(),
                displayName = title.orEmpty(),
            ).normalized()
            TYPE_VIBRATE_ONLY -> VibrateOnly
            else -> SystemDefault
        }
    }
}

@Serializable
data class AlarmPreferences(
    val mode: AlarmMode = AlarmMode.STANDARD,
    val ringBehavior: AlarmRingBehavior = AlarmRingBehavior.CONTINUOUS,
    val sound: AlarmSound = AlarmSound.SystemDefault,
    val snoozeMinutes: Int = DEFAULT_ALARM_SNOOZE_MINUTES,
    val vibrateEnabled: Boolean = true,
    val strongBypassSilentMode: Boolean = true,
    val showDrugNamesOnLockScreen: Boolean = false,
) {
    fun normalized(): AlarmPreferences = copy(
        sound = sound.normalized(),
        snoozeMinutes = snoozeMinutes.coerceIn(1, 120),
    )
}

data class PendingAlarmAlert(
    val scheduledAt: EpochMinute,
    val isSnoozeTrigger: Boolean = false,
)

data class AlarmAlertLaunch(
    val scheduledAt: EpochMinute,
    val isSnoozeTrigger: Boolean = false,
    val isLockedDevice: Boolean = false,
)
