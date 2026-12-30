package zero.pilllight.data.remote

import kotlin.concurrent.Volatile
import platform.Foundation.NSLock
import platform.Foundation.NSUUID
import platform.Foundation.NSUserDefaults

private const val KEY_INSTALL_DEVICE_ID = "pill_light_install_device_id"

private val deviceIdLock = NSLock()

@Volatile
private var cachedDeviceId: String? = null

private fun generateUuidHexDeviceId(): String =
    NSUUID().UUIDString.replace("-", "").lowercase()

actual fun getOrCreateInstallDeviceId(): String {
    cachedDeviceId?.let { return it }
    deviceIdLock.lock()
    try {
        cachedDeviceId?.let { return it }
        val defaults = NSUserDefaults.standardUserDefaults
        val existing = defaults.stringForKey(KEY_INSTALL_DEVICE_ID)?.trim()
        if (existing != null && isValidInstallDeviceId(existing)) {
            cachedDeviceId = existing
            return existing
        }
        val created = generateUuidHexDeviceId()
        defaults.setObject(created, forKey = KEY_INSTALL_DEVICE_ID)
        cachedDeviceId = created
        return created
    } finally {
        deviceIdLock.unlock()
    }
}
