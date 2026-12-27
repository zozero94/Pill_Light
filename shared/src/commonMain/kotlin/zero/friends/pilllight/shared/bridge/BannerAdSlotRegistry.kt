package zero.friends.pilllight.shared.bridge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

enum class NativeAdPlacement {
    HOME,
    MY_BAGS,
    MONTHLY_CALENDAR,
}

interface BannerAdSlotProvider {
    @Composable
    fun HomeBannerSlot(modifier: Modifier)

    @Composable
    fun NativeBannerSlot(placement: NativeAdPlacement, modifier: Modifier) =
        HomeBannerSlot(modifier)
}

object NoOpBannerAdSlotProvider : BannerAdSlotProvider {
    @Composable
    override fun HomeBannerSlot(modifier: Modifier) = Unit

    @Composable
    override fun NativeBannerSlot(placement: NativeAdPlacement, modifier: Modifier) = Unit
}

object BannerAdSlotRegistry {
    private var delegate by mutableStateOf<BannerAdSlotProvider>(NoOpBannerAdSlotProvider)

    fun install(provider: BannerAdSlotProvider) {
        delegate = provider
    }

    fun reset() {
        delegate = NoOpBannerAdSlotProvider
    }

    fun current(): BannerAdSlotProvider = delegate
}
