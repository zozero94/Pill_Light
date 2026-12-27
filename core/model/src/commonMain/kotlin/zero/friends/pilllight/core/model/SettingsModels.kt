package zero.friends.pilllight.core.model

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

data class DeviceSettingsPermissions(
    val notificationGranted: Boolean = false,
    val cameraGranted: Boolean = false,
    val batteryOptimization: BatteryOptimizationStatus = BatteryOptimizationStatus.NotApplicable,
)

enum class SystemSettingsDestination {
    NOTIFICATION_SETTINGS,
    APP_DETAILS_SETTINGS,
}
