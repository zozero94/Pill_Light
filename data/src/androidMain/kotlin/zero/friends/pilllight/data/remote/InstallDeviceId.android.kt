package zero.friends.pilllight.data.remote

import android.content.Context
import zero.friends.pilllight.data.source.getInitializedAppContextOrNull

private const val PREF_NAME = "pill_light_device"
private const val KEY_INSTALL_DEVICE_ID = "install_device_id"

@Volatile
private var cachedDeviceId: String? = null

actual fun getOrCreateInstallDeviceId(): String {
    cachedDeviceId?.let { return it }
    val ctx = getInitializedAppContextOrNull()
    if (ctx != null) {
        val prefs = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_INSTALL_DEVICE_ID, null)?.trim()
        if (!existing.isNullOrBlank()) {
            cachedDeviceId = existing
            return existing
        }
        val created = generateRandomDeviceId()
        prefs.edit().putString(KEY_INSTALL_DEVICE_ID, created).apply()
        cachedDeviceId = created
        return created
    }
    val fallback = generateRandomDeviceId()
    cachedDeviceId = fallback
    return fallback
}
