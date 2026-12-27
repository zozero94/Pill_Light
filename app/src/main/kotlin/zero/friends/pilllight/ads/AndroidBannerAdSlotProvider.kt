package zero.friends.pilllight.ads

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.libraries.ads.mobile.sdk.common.AdChoicesPlacement
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.common.VideoOptions
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoader
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoaderCallback
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdRequest
import timber.log.Timber
import zero.friends.pilllight.BuildConfig
import zero.friends.pilllight.shared.bridge.BannerAdSlotProvider
import zero.friends.pilllight.shared.bridge.NativeAdPlacement

class AndroidBannerAdSlotProvider : BannerAdSlotProvider {
    private val mainHandler = Handler(Looper.getMainLooper())

    @Composable
    override fun HomeBannerSlot(modifier: Modifier) {
        NativeBannerSlot(placement = NativeAdPlacement.HOME, modifier = modifier)
    }

    @Composable
    override fun NativeBannerSlot(placement: NativeAdPlacement, modifier: Modifier) {
        val context = LocalContext.current
        val isSdkInitialized by MobileAdsSdkInitializer.isInitialized.collectAsState()
        val adUnitId = when (placement) {
            NativeAdPlacement.HOME,
            NativeAdPlacement.MY_BAGS,
            NativeAdPlacement.MONTHLY_CALENDAR,
            -> BuildConfig.HOME_NATIVE_AD_UNIT_ID
        }
        val isConfigured = adUnitId.isNotBlank() && !adUnitId.startsWith("REPLACE_")

        var nativeAd by remember(placement) { mutableStateOf<NativeAd?>(null) }
        var isLoading by remember(placement) { mutableStateOf(false) }
        var isDisposed by remember(placement) { mutableStateOf(false) }

        DisposableEffect(placement) {
            onDispose {
                isDisposed = true
                nativeAd?.destroy()
                nativeAd = null
            }
        }

        LaunchedEffect(placement, isSdkInitialized, isConfigured) {
            if (!isConfigured) return@LaunchedEffect
            if (!isSdkInitialized) {
                MobileAdsSdkInitializer.ensureInitialized(context)
                return@LaunchedEffect
            }
            if (nativeAd != null || isLoading) return@LaunchedEffect

            isLoading = true
            val videoOptions = VideoOptions.Builder()
                .setStartMuted(true)
                .build()
            val request = NativeAdRequest.Builder(
                adUnitId,
                listOf(NativeAd.NativeAdType.NATIVE),
            )
                .setAdChoicesPlacement(AdChoicesPlacement.TOP_RIGHT)
                .setVideoOptions(videoOptions)
                .build()

            runCatching {
                NativeAdLoader.load(
                    request,
                    object : NativeAdLoaderCallback {
                        override fun onNativeAdLoaded(ad: NativeAd) {
                            mainHandler.post {
                                val hasValidHeadline = !ad.headline.isNullOrBlank()
                                if (isDisposed || !hasValidHeadline) {
                                    ad.destroy()
                                    isLoading = false
                                    return@post
                                }
                                isLoading = false
                                nativeAd?.destroy()
                                nativeAd = ad
                                Timber.d("Native ad loaded: placement=%s", placement.name)
                            }
                        }

                        override fun onAdFailedToLoad(adError: LoadAdError) {
                            mainHandler.post {
                                isLoading = false
                                Timber.w(
                                    "Native ad failed: placement=%s code=%s message=%s",
                                    placement.name,
                                    adError.code,
                                    adError.message,
                                )
                            }
                        }
                    },
                )
            }.onFailure { error ->
                isLoading = false
                Timber.e(error, "NativeAdLoader.load threw: placement=%s", placement.name)
            }
        }

        val currentAd = nativeAd ?: return
        AndroidView(
            factory = PillLightNativeAdViewFactory::create,
            modifier = modifier.fillMaxWidth(),
            update = { view ->
                PillLightNativeAdViewFactory.bind(view, currentAd)
            },
            onRelease = PillLightNativeAdViewFactory::release,
        )
    }
}
