package zero.pilllight.data.remote

import android.content.Context
import java.security.SecureRandom
import zero.pilllight.data.source.getInitializedAppContextOrNull

private const val PREF_NAME = "pill_light_device"
private const val KEY_INSTALL_DEVICE_ID = "install_device_id"
private const val DEVICE_ID_BYTE_LENGTH = 16

private val deviceIdLock = Any()
private val secureRandom = SecureRandom()

@Volatile
private var cachedDeviceId: String? = null

private fun generateSecureHexDeviceId(): String {
    val bytes = ByteArray(DEVICE_ID_BYTE_LENGTH)
    secureRandom.nextBytes(bytes)
    val hexChars = "0123456789abcdef"
    return buildString(bytes.size * 2) {
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            append(hexChars[v ushr 4])
            append(hexChars[v and 0x0F])
        }
    }
}

actual fun getOrCreateInstallDeviceId(): String {
    cachedDeviceId?.let { return it }
    synchronized(deviceIdLock) {
        cachedDeviceId?.let { return it }
        val ctx = getInitializedAppContextOrNull()
            ?: return generateSecureHexDeviceId()
        val prefs = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_INSTALL_DEVICE_ID, null)?.trim()
        if (existing != null && isValidInstallDeviceId(existing)) {
            cachedDeviceId = existing
            return existing
        }
        val created = generateSecureHexDeviceId()
        prefs.edit().putString(KEY_INSTALL_DEVICE_ID, created).apply()
        cachedDeviceId = created
        return created
    }
}
