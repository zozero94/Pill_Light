package zero.pilllight.data.remote

expect fun getOrCreateInstallDeviceId(): String

internal val INSTALL_DEVICE_ID_REGEX = Regex("^[a-zA-Z0-9_-]{8,64}$")

internal fun isValidInstallDeviceId(value: String?): Boolean =
    value != null && INSTALL_DEVICE_ID_REGEX.matches(value)
