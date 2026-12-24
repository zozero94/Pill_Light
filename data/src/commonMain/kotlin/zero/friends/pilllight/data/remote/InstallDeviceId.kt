package zero.friends.pilllight.data.remote

import kotlin.random.Random

expect fun getOrCreateInstallDeviceId(): String

internal fun generateRandomDeviceId(): String {
    val hex = "0123456789abcdef"
    return buildString(24) {
        repeat(24) { append(hex[Random.nextInt(hex.length)]) }
    }
}
