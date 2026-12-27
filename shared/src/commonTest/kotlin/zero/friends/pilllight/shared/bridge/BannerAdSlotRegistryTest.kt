package zero.friends.pilllight.shared.bridge

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class BannerAdSlotRegistryTest {
    @AfterTest
    fun tearDown() {
        BannerAdSlotRegistry.reset()
    }

    @Test
    fun installsResetsAndExposesAllThreeNativeAdPlacements() {
        assertSame(NoOpBannerAdSlotProvider, BannerAdSlotRegistry.current())
        assertEquals(
            listOf(
                NativeAdPlacement.HOME,
                NativeAdPlacement.MY_BAGS,
                NativeAdPlacement.MONTHLY_CALENDAR,
            ),
            NativeAdPlacement.entries,
        )

        val customProvider = object : BannerAdSlotProvider {
            @Composable
            override fun NativeBannerSlot(placement: NativeAdPlacement, modifier: Modifier) = Unit
        }

        BannerAdSlotRegistry.install(customProvider)
        assertSame(customProvider, BannerAdSlotRegistry.current())

        BannerAdSlotRegistry.reset()
        assertSame(NoOpBannerAdSlotProvider, BannerAdSlotRegistry.current())
    }
}
