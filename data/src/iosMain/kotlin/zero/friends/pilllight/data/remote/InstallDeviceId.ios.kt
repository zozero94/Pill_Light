package zero.friends.pilllight.data.remote

import platform.Foundation.NSUserDefaults

private const val KEY_INSTALL_DEVICE_ID = "pill_light_install_device_id"

actual fun getOrCreateInstallDeviceId(): String {
    val defaults = NSUserDefaults.standardUserDefaults
    val existing = defaults.stringForKey(KEY_INSTALL_DEVICE_ID)?.trim()
    if (!existing.isNullOrBlank()) return existing
    val created = generateRandomDeviceId()
    defaults.setObject(created, forKey = KEY_INSTALL_DEVICE_ID)
    return created
}
