package zero.friends.pilllight.shared

import androidx.compose.animation.Crossfade
import androidx.compose.material.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.request.crossfade
import zero.friends.pilllight.core.designsystem.YakSplashScreen
import zero.friends.pilllight.feature.home.HomeScreen
import zero.friends.pilllight.feature.home.HomeViewModel
import zero.friends.pilllight.feature.onboarding.AppSettingsTarget
import zero.friends.pilllight.feature.onboarding.OnboardingEffect
import zero.friends.pilllight.feature.onboarding.OnboardingIntent
import zero.friends.pilllight.feature.onboarding.OnboardingScreen
import zero.friends.pilllight.feature.onboarding.OnboardingViewModel
import zero.friends.pilllight.shared.bridge.BannerAdSlotRegistry
import zero.friends.pilllight.shared.di.AppComponent

private enum class AppRootRoute {
    SPLASH,
    ONBOARDING,
    HOME,
}

@Composable
fun PillLightApp(
    appComponent: AppComponent,
    initialCameraGranted: Boolean = false,
    initialNotificationGranted: Boolean = false,
    permissionResultSeq: Int = 0,
    onRequestPermissions: (() -> Unit)? = null,
    onOpenAppSettings: ((openNotificationSettings: Boolean) -> Unit)? = null,
) {
    setSingletonImageLoaderFactory { context ->
        ImageLoader.Builder(context)
            .crossfade(true)
            .build()
    }

    val onboardingVm: OnboardingViewModel = viewModel { appComponent.onboardingViewModelFactory() }
    val onboardingState by onboardingVm.state.collectAsState()
    val currentOnRequestPermissions by rememberUpdatedState(onRequestPermissions)
    val currentOnOpenAppSettings by rememberUpdatedState(onOpenAppSettings)

    LaunchedEffect(initialCameraGranted, initialNotificationGranted) {
        onboardingVm.onIntent(
            OnboardingIntent.SyncInitialPermissions(
                cameraGranted = initialCameraGranted,
                notificationGranted = initialNotificationGranted,
            ),
        )
    }

    LaunchedEffect(permissionResultSeq) {
        if (permissionResultSeq > 0) {
            onboardingVm.onIntent(
                OnboardingIntent.OnPermissionsResult(
                    cameraGranted = initialCameraGranted,
                    notificationGranted = initialNotificationGranted,
                ),
            )
        }
    }

    LaunchedEffect(onboardingVm) {
        onboardingVm.effect.collect { eff ->
            when (eff) {
                OnboardingEffect.RequestSystemPermissions -> {
                    val requester = currentOnRequestPermissions
                    if (requester != null) {
                        requester()
                    } else {
                        onboardingVm.onIntent(
                            OnboardingIntent.OnPermissionsResult(
                                cameraGranted = true,
                                notificationGranted = true,
                            ),
                        )
                    }
                }

                is OnboardingEffect.OpenAppSettings -> {
                    currentOnOpenAppSettings?.invoke(
                        eff.target == AppSettingsTarget.NOTIFICATION_SETTINGS,
                    )
                }

                OnboardingEffect.ContinueToHome -> {
                    // Navigation is driven directly by SSOT: allRequiredGranted || skippedPermissions
                }
            }
        }
    }

    // Single source of truth: live OS permission state or explicit Skip intent
    val currentRoute = when {
        !onboardingState.splashCompleted -> AppRootRoute.SPLASH
        onboardingState.allRequiredGranted || onboardingState.skippedPermissions -> AppRootRoute.HOME
        else -> AppRootRoute.ONBOARDING
    }

    MaterialTheme {
        Crossfade(targetState = currentRoute, label = "root_route_crossfade") { route ->
            when (route) {
                AppRootRoute.SPLASH -> {
                    YakSplashScreen(
                        onSplashFinished = { onboardingVm.onIntent(OnboardingIntent.CompleteSplash) },
                    )
                }

                AppRootRoute.ONBOARDING -> {
                    OnboardingScreen(
                        state = onboardingState,
                        onIntent = onboardingVm::onIntent,
                    )
                }

                AppRootRoute.HOME -> {
                    val homeVm: HomeViewModel = viewModel { appComponent.homeViewModelFactory() }
                    val homeState by homeVm.state.collectAsState()
                    HomeScreen(
                        state = homeState,
                        onIntent = homeVm::onIntent,
                        bannerSlot = { adModifier ->
                            BannerAdSlotRegistry.current().HomeBannerSlot(adModifier)
                        },
                    )
                }
            }
        }
    }
}
