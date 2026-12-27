package zero.friends.pilllight.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zero.friends.pilllight.shared.bridge.NativeAdPlacement

class AndroidBannerAdSlotProviderTest {
    @Test
    fun resolvesAdUnitIdPerPlacement() {
        val provider = AndroidBannerAdSlotProvider(
            adUnitIdProvider = { placement ->
                when (placement) {
                    NativeAdPlacement.HOME -> "unit-home"
                    NativeAdPlacement.MY_BAGS -> "unit-my-bags"
                    NativeAdPlacement.MONTHLY_CALENDAR -> "unit-calendar"
                }
            },
        )

        assertEquals("unit-home", provider.resolveAdUnitId(NativeAdPlacement.HOME))
        assertEquals("unit-my-bags", provider.resolveAdUnitId(NativeAdPlacement.MY_BAGS))
        assertEquals("unit-calendar", provider.resolveAdUnitId(NativeAdPlacement.MONTHLY_CALENDAR))
    }

    @Test
    fun checksCacheExpirationBoundaryAtTtl() {
        val ttlMs = 50L * 60L * 1_000L
        val provider = AndroidBannerAdSlotProvider(cacheTtlMs = ttlMs)

        assertTrue(provider.isCacheExpired(loadedAtMs = 0L, nowMs = 1_000L))
        assertFalse(provider.isCacheExpired(loadedAtMs = 1_000L, nowMs = 1_000L + ttlMs - 1L))
        assertTrue(provider.isCacheExpired(loadedAtMs = 1_000L, nowMs = 1_000L + ttlMs))
    }
}
