package zero.pilllight.core.model

const val DEFAULT_APP_VERSION_NAME = "1.0.0"

enum class AppThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    ;

    companion object {
        fun fromRaw(raw: String?): AppThemeMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: SYSTEM
    }
}

sealed interface BatteryOptimizationStatus {
    data object NotApplicable : BatteryOptimizationStatus
    data object Unrestricted : BatteryOptimizationStatus
    data object Restricted : BatteryOptimizationStatus
}

sealed interface NotificationPermissionStatus {
    data object NotDetermined : NotificationPermissionStatus
    data object Granted : NotificationPermissionStatus
    data object Denied : NotificationPermissionStatus
}

sealed interface CameraPermissionStatus {
    data object NotApplicable : CameraPermissionStatus
    data object NotDetermined : CameraPermissionStatus
    data object Granted : CameraPermissionStatus
    data object Denied : CameraPermissionStatus
}

sealed interface ExactAlarmPermissionStatus {
    data object NotApplicable : ExactAlarmPermissionStatus
    data object Granted : ExactAlarmPermissionStatus
    data object Denied : ExactAlarmPermissionStatus
}

sealed interface FullScreenIntentPermissionStatus {
    data object NotApplicable : FullScreenIntentPermissionStatus
    data object Granted : FullScreenIntentPermissionStatus
    data object Denied : FullScreenIntentPermissionStatus
}

data class DeviceSettingsPermissions(
    val notificationGranted: Boolean = false,
    val notificationPermission: NotificationPermissionStatus =
        if (notificationGranted) NotificationPermissionStatus.Granted else NotificationPermissionStatus.Denied,
    val cameraPermission: CameraPermissionStatus = CameraPermissionStatus.NotApplicable,
    val batteryOptimization: BatteryOptimizationStatus = BatteryOptimizationStatus.NotApplicable,
    val exactAlarm: ExactAlarmPermissionStatus = ExactAlarmPermissionStatus.NotApplicable,
    val fullScreenIntent: FullScreenIntentPermissionStatus = FullScreenIntentPermissionStatus.NotApplicable,
    val supportsSystemRingtonePicker: Boolean = false,
    val supportsFullScreenAlarm: Boolean = true,
    val supportsSilentModeBypass: Boolean = true,
    val supportsVibrateToggle: Boolean = true,
    val supportsLockScreenDrugPrivacyToggle: Boolean = true,
)

enum class SystemSettingsDestination {
    NOTIFICATION_SETTINGS,
    APP_DETAILS_SETTINGS,
    EXACT_ALARM_SETTINGS,
    FULL_SCREEN_INTENT_SETTINGS,
}

fun isSafeExternalWebUrl(rawUrl: String): Boolean {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F }) {
        return false
    }
    val lower = trimmed.lowercase()
    val withoutScheme = when {
        lower.startsWith("https://") -> trimmed.substring(8)
        else -> return false
    }
    val authorityEnd = withoutScheme.indexOfAny(charArrayOf('/', '?', '#', '\\')).let {
        if (it == -1) withoutScheme.length else it
    }
    if (authorityEnd <= 0) return false
    if (authorityEnd < withoutScheme.length && withoutScheme[authorityEnd] == '\\') return false
    val authority = withoutScheme.substring(0, authorityEnd)
    if (authority.contains('@') || authority.contains('[') || authority.contains(']')) return false

    val colonIndex = authority.indexOf(':')
    val host: String
    if (colonIndex >= 0) {
        if (authority.indexOf(':', colonIndex + 1) >= 0) return false
        host = authority.substring(0, colonIndex)
        val portText = authority.substring(colonIndex + 1)
        if (portText.isEmpty() || !portText.all { it in '0'..'9' }) return false
        val port = portText.toIntOrNull() ?: return false
        if (port !in 1..65535) return false
    } else {
        host = authority
    }

    if (host.isEmpty() || host.length > 253 || host.startsWith('.') || host.endsWith('.')) return false
    val labels = host.split('.')
    return labels.all { label ->
        label.isNotEmpty() &&
            label.length <= 63 &&
            !label.startsWith('-') &&
            !label.endsWith('-') &&
            label.all { ch -> ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '-' }
    }
}
