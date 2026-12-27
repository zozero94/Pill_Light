package zero.friends.pilllight.ads

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import kotlinx.coroutines.flow.MutableStateFlow
import timber.log.Timber
import zero.friends.pilllight.BuildConfig
import zero.friends.pilllight.shared.bridge.BannerAdSlotProvider
import zero.friends.pilllight.shared.bridge.NativeAdPlacement

class AndroidBannerAdSlotProvider(
    private val adUnitIdProvider: (NativeAdPlacement) -> String = { BuildConfig.HOME_NATIVE_AD_UNIT_ID },
    private val cacheTtlMs: Long = DEFAULT_CACHE_TTL_MS,
    private val clockMs: () -> Long = SystemClock::elapsedRealtime,
) : BannerAdSlotProvider {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val slotCaches = HashMap<NativeAdPlacement, PlacementAdCache>()

    private class PlacementAdCache {
        val adFlow = MutableStateFlow<NativeAd?>(null)
        var loadedAtMs: Long = 0L
        var isLoading: Boolean = false
        var generation: Long = 0L
    }

    internal fun resolveAdUnitId(placement: NativeAdPlacement): String = adUnitIdProvider(placement)

    internal fun isCacheExpired(loadedAtMs: Long, nowMs: Long): Boolean =
        loadedAtMs <= 0L || (nowMs - loadedAtMs) >= cacheTtlMs

    fun clearCache() {
        val releaseBlock = {
            slotCaches.values.forEach { cache ->
                cache.generation += 1L
                cache.isLoading = false
                cache.loadedAtMs = 0L
                cache.adFlow.value?.destroy()
                cache.adFlow.value = null
            }
            slotCaches.clear()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            releaseBlock()
        } else {
            mainHandler.post(releaseBlock)
        }
    }

    private fun cacheFor(placement: NativeAdPlacement): PlacementAdCache =
        slotCaches.getOrPut(placement) { PlacementAdCache() }

    @Composable
    override fun NativeBannerSlot(placement: NativeAdPlacement, modifier: Modifier) {
        NativeBannerSlotContent(placement = placement, modifier = modifier)
    }

    @Composable
    private fun NativeBannerSlotContent(placement: NativeAdPlacement, modifier: Modifier) {
        val context = LocalContext.current
        val isSdkInitialized by MobileAdsSdkInitializer.isInitialized.collectAsState()
        val adUnitId = resolveAdUnitId(placement)
        val isConfigured = adUnitId.isNotBlank() && !adUnitId.startsWith("REPLACE_")
        val cache = remember(placement) { cacheFor(placement) }
        val nativeAd by cache.adFlow.collectAsState()

        LaunchedEffect(placement, isSdkInitialized, isConfigured, adUnitId) {
            if (!isConfigured) return@LaunchedEffect
            if (!isSdkInitialized) {
                MobileAdsSdkInitializer.ensureInitialized(context)
                return@LaunchedEffect
            }
            val nowMs = clockMs()
            val hasFreshAd = cache.adFlow.value != null && !isCacheExpired(cache.loadedAtMs, nowMs)
            if (hasFreshAd || cache.isLoading) return@LaunchedEffect

            cache.isLoading = true
            val requestGeneration = cache.generation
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
                                if (cache.generation != requestGeneration || !hasValidHeadline) {
                                    ad.destroy()
                                    if (cache.generation == requestGeneration) {
                                        cache.isLoading = false
                                    }
                                    return@post
                                }
                                cache.isLoading = false
                                val previous = cache.adFlow.value
                                cache.loadedAtMs = clockMs()
                                cache.adFlow.value = ad
                                if (previous !== ad) {
                                    previous?.destroy()
                                }
                                Timber.d("Native ad loaded: placement=%s", placement.name)
                            }
                        }

                        override fun onAdFailedToLoad(adError: LoadAdError) {
                            mainHandler.post {
                                if (cache.generation == requestGeneration) {
                                    cache.isLoading = false
                                }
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
                if (cache.generation == requestGeneration) {
                    cache.isLoading = false
                }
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

    companion object {
        const val DEFAULT_CACHE_TTL_MS: Long = 50L * 60L * 1_000L
    }
}
