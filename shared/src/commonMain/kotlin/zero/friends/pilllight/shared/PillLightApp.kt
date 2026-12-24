package zero.friends.pilllight.shared

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.request.crossfade
import kotlin.time.TimeSource
import zero.friends.pilllight.core.designsystem.CapsulePillIcon
import zero.friends.pilllight.core.designsystem.YakBottomNavBar
import zero.friends.pilllight.core.designsystem.YakColors
import zero.friends.pilllight.core.designsystem.YakMainTab
import zero.friends.pilllight.core.designsystem.YakSplashScreen
import zero.friends.pilllight.feature.camera.CameraEffect
import zero.friends.pilllight.feature.camera.CameraIntent
import zero.friends.pilllight.feature.camera.CameraScreen
import zero.friends.pilllight.feature.camera.CameraViewModel
import zero.friends.pilllight.feature.durresult.DurResultEffect
import zero.friends.pilllight.feature.durresult.DurResultIntent
import zero.friends.pilllight.feature.durresult.DurResultScreen
import zero.friends.pilllight.feature.durresult.DurResultViewModel
import zero.friends.pilllight.feature.home.HomeEffect
import zero.friends.pilllight.feature.home.HomeScreen
import zero.friends.pilllight.feature.home.HomeViewModel
import zero.friends.pilllight.feature.onboarding.AppSettingsTarget
import zero.friends.pilllight.feature.onboarding.OnboardingEffect
import zero.friends.pilllight.feature.onboarding.OnboardingIntent
import zero.friends.pilllight.feature.onboarding.OnboardingScreen
import zero.friends.pilllight.feature.onboarding.OnboardingViewModel
import zero.friends.pilllight.shared.bridge.AnalyticsRegistry
import zero.friends.pilllight.shared.bridge.BannerAdSlotRegistry
import zero.friends.pilllight.shared.bridge.CameraPreviewRegistry
import zero.friends.pilllight.shared.di.AppComponent

private enum class AppRootRoute(val analyticsName: String) {
    SPLASH("splash"),
    ONBOARDING("onboarding"),
    HOME("home"),
    MY_BAGS("my_bags"),
    CAMERA("camera"),
    DUR_RESULT("dur_result"),
}

private enum class MainSubRoute {
    HOME,
    MY_BAGS,
    CAMERA,
    DUR_RESULT,
}

@Composable
fun PillLightApp(
    appComponent: AppComponent,
    initialCameraGranted: Boolean = false,
    initialNotificationGranted: Boolean = false,
    permissionResultSeq: Int = 0,
    onRequestPermissions: (() -> Unit)? = null,
    onOpenAppSettings: ((openNotificationSettings: Boolean) -> Unit)? = null,
    backHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit = { _, _ -> },
    onDarkSystemBarsChanged: ((useDarkBarsForDarkBackground: Boolean) -> Unit)? = null,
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
    val currentOnDarkSystemBarsChanged by rememberUpdatedState(onDarkSystemBarsChanged)

    var mainSubRouteName by rememberSaveable { mutableStateOf(MainSubRoute.HOME.name) }
    var scanSessionId by rememberSaveable { mutableIntStateOf(0) }
    var awaitingCameraPermissionFromCamera by rememberSaveable { mutableStateOf(false) }
    var cameraPermissionDeniedInCamera by rememberSaveable { mutableStateOf(false) }

    val mainSubRoute = MainSubRoute.entries.firstOrNull { it.name == mainSubRouteName } ?: MainSubRoute.HOME

    LaunchedEffect(initialCameraGranted, initialNotificationGranted) {
        if (initialCameraGranted) {
            awaitingCameraPermissionFromCamera = false
            cameraPermissionDeniedInCamera = false
        }
        onboardingVm.onIntent(
            OnboardingIntent.SyncInitialPermissions(
                cameraGranted = initialCameraGranted,
                notificationGranted = initialNotificationGranted,
            ),
        )
    }

    LaunchedEffect(permissionResultSeq) {
        if (permissionResultSeq > 0) {
            AnalyticsRegistry.current().logEvent(
                name = "permission_result",
                params = mapOf(
                    "camera_granted" to initialCameraGranted,
                    "notification_granted" to initialNotificationGranted,
                ),
            )
            if (awaitingCameraPermissionFromCamera) {
                awaitingCameraPermissionFromCamera = false
                if (!initialCameraGranted) {
                    cameraPermissionDeniedInCamera = true
                    AnalyticsRegistry.current().logEvent(
                        name = "permission_settings_opened",
                        params = mapOf("target" to "camera_settings"),
                    )
                    currentOnOpenAppSettings?.invoke(false)
                }
            }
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
                    AnalyticsRegistry.current().logEvent(
                        name = "permission_settings_opened",
                        params = mapOf("target" to eff.target.name.lowercase()),
                    )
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
        !(onboardingState.allRequiredGranted || onboardingState.skippedPermissions) -> AppRootRoute.ONBOARDING
        else -> when (mainSubRoute) {
            MainSubRoute.HOME -> AppRootRoute.HOME
            MainSubRoute.MY_BAGS -> AppRootRoute.MY_BAGS
            MainSubRoute.CAMERA -> AppRootRoute.CAMERA
            MainSubRoute.DUR_RESULT -> AppRootRoute.DUR_RESULT
        }
    }

    LaunchedEffect(currentRoute) {
        currentOnDarkSystemBarsChanged?.invoke(currentRoute == AppRootRoute.CAMERA)
    }

    // Track screen views, Crashlytics last_screen breadcrumb, and monotonic dwell duration
    DisposableEffect(currentRoute) {
        val tracker = AnalyticsRegistry.current()
        val enteredAt = TimeSource.Monotonic.markNow()
        tracker.logScreenView(currentRoute.analyticsName)
        tracker.logBreadcrumb("enter:${currentRoute.analyticsName}")
        onDispose {
            val dwellSeconds = enteredAt.elapsedNow().inWholeSeconds
            if (dwellSeconds >= 1L) {
                tracker.logScreenDwell(currentRoute.analyticsName, dwellSeconds)
            }
        }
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
                        onIntent = { intent ->
                            when (intent) {
                                OnboardingIntent.ClickAllowAll ->
                                    AnalyticsRegistry.current().logEvent("permission_allow_tapped")

                                OnboardingIntent.ClickSkip ->
                                    AnalyticsRegistry.current().logEvent("permission_skipped")

                                else -> Unit
                            }
                            onboardingVm.onIntent(intent)
                        },
                    )
                }

                AppRootRoute.HOME -> {
                    val homeVm: HomeViewModel = viewModel { appComponent.homeViewModelFactory() }
                    val homeState by homeVm.state.collectAsState()
                    LaunchedEffect(homeVm) {
                        homeVm.effect.collect { eff ->
                            when (eff) {
                                HomeEffect.NavigateToCamera -> {
                                    AnalyticsRegistry.current().logEvent("home_open_camera")
                                    scanSessionId += 1
                                    mainSubRouteName = MainSubRoute.CAMERA.name
                                }

                                HomeEffect.NavigateToMyBags -> {
                                    AnalyticsRegistry.current().logEvent("home_open_my_bags")
                                    mainSubRouteName = MainSubRoute.MY_BAGS.name
                                }

                                is HomeEffect.ShowDoseTakenFeedback -> {
                                    AnalyticsRegistry.current().logEvent(
                                        name = "home_dose_taken",
                                        params = mapOf("shifted_alarm" to eff.shiftedAlarm),
                                    )
                                }

                                HomeEffect.NavigateToQuickAdd -> {
                                    AnalyticsRegistry.current().logEvent("home_quick_add_tapped")
                                }

                                HomeEffect.NavigateToSettings -> {
                                    AnalyticsRegistry.current().logEvent("home_settings_tapped")
                                }
                            }
                        }
                    }
                    HomeScreen(
                        state = homeState,
                        onIntent = homeVm::onIntent,
                        bannerSlot = { adModifier ->
                            BannerAdSlotRegistry.current().HomeBannerSlot(adModifier)
                        },
                    )
                }

                AppRootRoute.MY_BAGS -> {
                    backHandler(route == currentRoute) {
                        mainSubRouteName = MainSubRoute.HOME.name
                    }
                    MyBagsShellScreen(
                        onSelectTab = { tab ->
                            when (tab) {
                                YakMainTab.HOME -> mainSubRouteName = MainSubRoute.HOME.name
                                YakMainTab.CAMERA -> {
                                    AnalyticsRegistry.current().logEvent("my_bags_open_camera")
                                    scanSessionId += 1
                                    mainSubRouteName = MainSubRoute.CAMERA.name
                                }
                                YakMainTab.MY_BAGS -> Unit
                            }
                        },
                    )
                }

                AppRootRoute.CAMERA -> {
                    val cameraVm: CameraViewModel = viewModel(key = "camera_$scanSessionId") {
                        appComponent.cameraViewModelFactory()
                    }
                    val cameraState by cameraVm.state.collectAsState()
                    val cameraProvider = CameraPreviewRegistry.current()
                    val launchGallery = cameraProvider.rememberGalleryLauncher(
                        onPicked = { bytes ->
                            AnalyticsRegistry.current().logEvent("camera_gallery_picked")
                            cameraVm.onIntent(CameraIntent.OnGalleryImagePicked(bytes))
                        },
                        onError = { msg ->
                            AnalyticsRegistry.current().recordNonFatal("camera_gallery", msg)
                            cameraVm.onIntent(CameraIntent.OnCaptureError(msg))
                        },
                    )

                    backHandler(route == currentRoute) {
                        cameraVm.onIntent(CameraIntent.Close)
                    }

                    LaunchedEffect(initialCameraGranted, cameraPermissionDeniedInCamera) {
                        cameraVm.onIntent(
                            CameraIntent.SyncCameraPermission(
                                granted = initialCameraGranted,
                                requiresSettingsRedirect = cameraPermissionDeniedInCamera,
                            ),
                        )
                    }

                    LaunchedEffect(cameraVm) {
                        cameraVm.effect.collect { eff ->
                            when (eff) {
                                CameraEffect.NavigateBack -> {
                                    AnalyticsRegistry.current().logEvent("camera_closed")
                                    mainSubRouteName = MainSubRoute.HOME.name
                                }

                                is CameraEffect.NavigateToDurResult -> {
                                    AnalyticsRegistry.current().logEvent("camera_capture_success")
                                    eff.capturedImageBytes?.let { bytes ->
                                        appComponent.dataComponent.bagScannerRepository.stageCapturedBag(bytes)
                                    }
                                    mainSubRouteName = MainSubRoute.DUR_RESULT.name
                                }

                                CameraEffect.LaunchGalleryPicker -> {
                                    AnalyticsRegistry.current().logEvent("camera_gallery_opened")
                                    launchGallery()
                                }

                                CameraEffect.RequestCameraPermission -> {
                                    AnalyticsRegistry.current().logEvent("camera_permission_requested")
                                    val requester = currentOnRequestPermissions
                                    if (cameraPermissionDeniedInCamera || requester == null) {
                                        AnalyticsRegistry.current().logEvent(
                                            name = "permission_settings_opened",
                                            params = mapOf("target" to "camera_settings"),
                                        )
                                        currentOnOpenAppSettings?.invoke(false)
                                    } else {
                                        awaitingCameraPermissionFromCamera = true
                                        requester()
                                    }
                                }
                            }
                        }
                    }

                    CameraScreen(
                        state = cameraState,
                        onIntent = { intent ->
                            if (intent == CameraIntent.ToggleFlash && cameraState.cameraPermissionGranted) {
                                AnalyticsRegistry.current().logEvent(
                                    name = "camera_flash_toggled",
                                    params = mapOf("enabled" to !cameraState.flashEnabled),
                                )
                            }
                            cameraVm.onIntent(intent)
                        },
                        previewSlot = { flashEnabled, captureTrigger, onCaptured, onError, previewModifier ->
                            cameraProvider.CameraPreview(
                                flashEnabled = flashEnabled,
                                captureTrigger = captureTrigger,
                                onCaptured = onCaptured,
                                onError = { msg ->
                                    AnalyticsRegistry.current().recordNonFatal("camera_capture", msg)
                                    onError(msg)
                                },
                                modifier = previewModifier,
                            )
                        },
                    )
                }

                AppRootRoute.DUR_RESULT -> {
                    val durVm: DurResultViewModel = viewModel(key = "dur_$scanSessionId") {
                        appComponent.durResultViewModelFactory()
                    }
                    val durState by durVm.state.collectAsState()
                    var seenSpinningInCurrentEntry by remember(durVm) { mutableStateOf(false) }
                    var loggedResultShown by remember(durVm) { mutableStateOf(false) }

                    backHandler(route == currentRoute) {
                        mainSubRouteName = MainSubRoute.HOME.name
                    }

                    LaunchedEffect(durVm) {
                        seenSpinningInCurrentEntry = false
                        loggedResultShown = false
                        AnalyticsRegistry.current().setCustomKey("scan_stage", "analyzing")
                        durVm.onIntent(DurResultIntent.StartAnalysis)
                    }

                    LaunchedEffect(durState.isRouletteSpinning, durState.prescription) {
                        if (durState.isRouletteSpinning) {
                            seenSpinningInCurrentEntry = true
                            return@LaunchedEffect
                        }
                        val prescription = durState.prescription
                        if (seenSpinningInCurrentEntry && !loggedResultShown && prescription != null) {
                            loggedResultShown = true
                            val tracker = AnalyticsRegistry.current()
                            tracker.setCustomKey("scan_stage", "result_shown")
                            tracker.logEvent(
                                name = "dur_result_shown",
                                params = mapOf(
                                    "signal" to durState.durResult.overallSignal.name.lowercase(),
                                    "drug_count" to prescription.drugs.size,
                                    "conflict_count" to durState.durResult.alerts.size,
                                ),
                            )
                            val diag = prescription.diagnostics
                            val mfdsMatched = diag?.mfdsMatchedCount
                                ?: prescription.drugs.count { it.isMfdsVerified }
                            val unmatchedFallback = diag?.unmatchedFallbackCount
                                ?: (prescription.drugs.size - mfdsMatched)
                            val pillImageCount = diag?.pillImageCount
                                ?: prescription.drugs.count { !it.pillImageUrl.isNullOrBlank() }
                            val nonPillFormCount = diag?.nonPillFormCount
                                ?: prescription.drugs.count { it.isNonPillDosageForm }
                            val mfdsTimeoutCount = diag?.mfdsTimeoutCount ?: 0
                            tracker.logEvent(
                                name = "bag_scan_classified",
                                params = mapOf(
                                    "total_count" to prescription.drugs.size,
                                    "mfds_matched_count" to mfdsMatched,
                                    "unmatched_fallback_count" to unmatchedFallback,
                                    "pill_image_count" to pillImageCount,
                                    "non_pill_form_count" to nonPillFormCount,
                                    "mfds_timeout_count" to mfdsTimeoutCount,
                                    "extended_release_count" to prescription.drugs.count { it.isExtendedRelease },
                                    "caution_dropped_count" to (diag?.droppedCautionCount ?: 0),
                                    "ungrounded_dropped_count" to (diag?.droppedUngroundedCount ?: 0),
                                    "brand_mismatch_blocked" to (diag?.mfdsBrandMismatchBlockedCount ?: 0),
                                    "model_used" to (diag?.modelUsed?.ifBlank { "local" } ?: "local"),
                                    "latency_ms" to (diag?.latencyMs ?: 0L),
                                ),
                            )
                            val expectedPillCount = (prescription.drugs.size - nonPillFormCount).coerceAtLeast(0)
                            if (mfdsTimeoutCount > 0) {
                                tracker.recordNonFatal(
                                    tag = "mfds_enrichment_timeout",
                                    message = "timeout=$mfdsTimeoutCount/${prescription.drugs.size},matched=$mfdsMatched,images=$pillImageCount",
                                )
                            } else if (expectedPillCount > 0 && (mfdsMatched == 0 || (pillImageCount == 0 && unmatchedFallback > 0))) {
                                tracker.recordNonFatal(
                                    tag = "mfds_pill_unmatched",
                                    message = "total=${prescription.drugs.size},matched=$mfdsMatched,unmatched=$unmatchedFallback,non_pill=$nonPillFormCount,images=$pillImageCount",
                                )
                            }
                        }
                    }

                    LaunchedEffect(durVm) {
                        durVm.effect.collect { eff ->
                            when (eff) {
                                is DurResultEffect.AlarmsRegistered -> {
                                    AnalyticsRegistry.current().setCustomKey("scan_stage", "alarms_registered")
                                    AnalyticsRegistry.current().logEvent(
                                        name = "dur_alarms_registered",
                                        params = mapOf("total_doses" to eff.totalDoses),
                                    )
                                    mainSubRouteName = MainSubRoute.HOME.name
                                }

                                DurResultEffect.NavigateBackToCamera -> {
                                    scanSessionId += 1
                                    mainSubRouteName = MainSubRoute.CAMERA.name
                                }

                                DurResultEffect.Dismissed -> {
                                    AnalyticsRegistry.current().logEvent("dur_dismissed_without_alarm")
                                    mainSubRouteName = MainSubRoute.HOME.name
                                }

                                DurResultEffect.NavigateToQuickAdd -> {
                                    AnalyticsRegistry.current().logEvent("dur_quick_add_tapped")
                                }

                                is DurResultEffect.ScanFailed -> {
                                    val tracker = AnalyticsRegistry.current()
                                    tracker.setCustomKey("scan_stage", "failed")
                                    tracker.setCustomKey("last_scan_error", eff.errorCode)
                                    tracker.logBreadcrumb("scan_fail:${eff.errorCode}")
                                    tracker.logEvent(
                                        name = "bag_scan_failed",
                                        params = mapOf(
                                            "error_code" to eff.errorCode,
                                            "is_system_failure" to eff.isSystemFailure,
                                        ),
                                    )
                                    if (eff.isSystemFailure) {
                                        tracker.recordNonFatal("bag_scan", "scan_failed:${eff.errorCode}")
                                    }
                                }

                                is DurResultEffect.WrongDrugRemoved -> {
                                    AnalyticsRegistry.current().logEvent(
                                        name = "dur_wrong_drug_removed",
                                        params = mapOf(
                                            "remaining_count" to eff.remainingCount,
                                            "was_mfds_matched" to eff.wasMfdsMatched,
                                            "resolved_conflict" to eff.resolvedConflict,
                                        ),
                                    )
                                }
                            }
                        }
                    }

                    DurResultScreen(
                        state = durState,
                        onIntent = { intent ->
                            if (intent is DurResultIntent.SelectFirstDoseSlot) {
                                AnalyticsRegistry.current().logEvent(
                                    name = "dur_first_dose_slot_selected",
                                    params = mapOf("slot" to intent.slot.name.lowercase()),
                                )
                            }
                            durVm.onIntent(intent)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun MyBagsShellScreen(
    onSelectTab: (YakMainTab) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(YakColors.CanvasBg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clearAndSetSemantics { contentDescription = "약신호등" }
                    .background(YakColors.TrafficHousing, RoundedCornerShape(999.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).background(YakColors.DotRed, CircleShape))
                Box(Modifier.size(10.dp).background(YakColors.DotYellow, CircleShape))
                Box(Modifier.size(10.dp).background(YakColors.DotGreen, CircleShape))
            }

            Text(
                text = "내 약봉투",
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
                color = YakColors.TextPrimary,
                modifier = Modifier.semantics { heading() },
            )

            Spacer(Modifier.size(48.dp))
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(YakColors.CardWhite)
                    .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .background(YakColors.SafeGreenTintSoft, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    CapsulePillIcon(tint = YakColors.SafeGreenDark, modifier = Modifier.size(30.dp))
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "내 약봉투",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = YakColors.TextPrimary,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "처방받은 약봉투와 상비약 묶음을\n한곳에서 관리하는 화면을 준비하고 있어요",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 1.5.em,
                        color = YakColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                }

                Button(
                    onClick = { onSelectTab(YakMainTab.CAMERA) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    elevation = ButtonDefaults.elevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = YakColors.SafeGreenDark,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(
                        text = "약봉투 1초 촬영하기",
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        YakBottomNavBar(
            selectedTab = YakMainTab.MY_BAGS,
            onSelectTab = onSelectTab,
        )
    }
}
