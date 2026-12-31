package zero.pilllight.shared

import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.request.crossfade
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import zero.pilllight.core.designsystem.YakSplashScreen
import zero.pilllight.core.designsystem.YakTheme
import zero.pilllight.core.model.AppThemeMode
import zero.pilllight.core.model.BatteryOptimizationStatus
import zero.pilllight.core.model.CameraPermissionStatus
import zero.pilllight.core.model.DEFAULT_APP_VERSION_NAME
import zero.pilllight.core.model.DeviceSettingsPermissions
import zero.pilllight.core.model.DurSignal
import zero.pilllight.core.model.ExactAlarmPermissionStatus
import zero.pilllight.core.model.FullScreenIntentPermissionStatus
import zero.pilllight.core.model.NotificationPermissionStatus
import zero.pilllight.core.model.PendingAlarmAlert
import zero.pilllight.core.model.SystemSettingsDestination
import zero.pilllight.feature.onboarding.OnboardingEffect
import zero.pilllight.feature.onboarding.OnboardingIntent
import zero.pilllight.feature.onboarding.OnboardingScreen
import zero.pilllight.feature.onboarding.OnboardingViewModel
import zero.pilllight.shared.bridge.AnalyticsRegistry
import zero.pilllight.shared.bridge.CameraPreviewRegistry
import zero.pilllight.shared.di.AppComponent

const val DEFAULT_PRIVACY_POLICY_URL: String = "https://zozero94.github.io/Pill_Light/privacy"

@Composable
fun PillLightApp(
    appComponent: AppComponent,
    initialCameraGranted: Boolean = false,
    cameraSettingsStatus: CameraPermissionStatus = CameraPermissionStatus.NotApplicable,
    notificationPermissionStatus: NotificationPermissionStatus = NotificationPermissionStatus.Denied,
    isNotificationPermissionResolved: Boolean = true,
    batteryOptimizationStatus: BatteryOptimizationStatus = BatteryOptimizationStatus.NotApplicable,
    exactAlarmStatus: ExactAlarmPermissionStatus = ExactAlarmPermissionStatus.NotApplicable,
    fullScreenIntentStatus: FullScreenIntentPermissionStatus = FullScreenIntentPermissionStatus.NotApplicable,
    supportsSystemRingtonePicker: Boolean = false,
    supportsFullScreenAlarm: Boolean = true,
    supportsSilentModeBypass: Boolean = true,
    supportsVibrateToggle: Boolean = true,
    supportsLockScreenDrugPrivacyToggle: Boolean = true,
    pendingAlarmSlot: PendingAlarmAlert? = null,
    onConsumePendingAlarmSlot: (() -> Unit)? = null,
    appVersionName: String = DEFAULT_APP_VERSION_NAME,
    privacyPolicyUrl: String = DEFAULT_PRIVACY_POLICY_URL,
    isDebugBuild: Boolean = false,
    notificationPermissionResultSeq: Int = 0,
    cameraPermissionResultSeq: Int = 0,
    onRequestNotificationPermission: (() -> Unit)? = null,
    onRequestCameraPermission: (() -> Unit)? = null,
    onOpenAppSettings: ((openNotificationSettings: Boolean) -> Unit)? = null,
    onOpenSystemSettings: ((SystemSettingsDestination) -> Unit)? = null,
    onLaunchDeviceRingtonePicker: ((currentUri: String?, onPicked: (String, String) -> Unit) -> Unit)? = null,
    onOpenExternalUrl: ((String) -> Unit)? = null,
    backHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit = { _, _ -> },
    onDarkSystemBarsChanged: ((useDarkBarsForDarkBackground: Boolean) -> Unit)? = null,
    onThemeModeChanged: ((AppThemeMode) -> Unit)? = null,
    enableIosInteractiveSwipeBack: Boolean = false,
) {
    setSingletonImageLoaderFactory { context ->
        ImageLoader.Builder(context)
            .crossfade(true)
            .build()
    }

    val routeStores: RouteViewModelStoreHolder = viewModel { RouteViewModelStoreHolder() }
    val onboardingVm: OnboardingViewModel = viewModel { appComponent.onboardingViewModelFactory() }
    val onboardingState by onboardingVm.state.collectAsState()
    val currentOnRequestNotificationPermission by rememberUpdatedState(onRequestNotificationPermission)
    val currentOnRequestCameraPermission by rememberUpdatedState(onRequestCameraPermission)
    val currentOnOpenAppSettings by rememberUpdatedState(onOpenAppSettings)
    val currentOnOpenSystemSettings by rememberUpdatedState(onOpenSystemSettings)
    val currentOnLaunchDeviceRingtonePicker by rememberUpdatedState(onLaunchDeviceRingtonePicker)
    val currentOnConsumePendingAlarmSlot by rememberUpdatedState(onConsumePendingAlarmSlot)
    val currentOnOpenExternalUrl by rememberUpdatedState(onOpenExternalUrl)
    val currentOnDarkSystemBarsChanged by rememberUpdatedState(onDarkSystemBarsChanged)
    val currentOnThemeModeChanged by rememberUpdatedState(onThemeModeChanged)
    val latestPendingAlarmSlot by rememberUpdatedState(pendingAlarmSlot)
    val openSystemSettings: (SystemSettingsDestination) -> Unit = { destination ->
        val handler = currentOnOpenSystemSettings
        if (handler != null) {
            handler(destination)
        } else {
            currentOnOpenAppSettings?.invoke(destination == SystemSettingsDestination.NOTIFICATION_SETTINGS)
        }
    }
    val cameraProvider = CameraPreviewRegistry.current()

    val themeMode by remember(appComponent) {
        appComponent.observeThemeMode()
    }.collectAsState(initial = AppThemeMode.SYSTEM)

    var mainSubRouteName by rememberSaveable { mutableStateOf(MainSubRoute.HOME.name) }
    var settingsReturnRouteName by rememberSaveable { mutableStateOf(MainSubRoute.HOME.name) }
    var cameraReturnRouteName by rememberSaveable { mutableStateOf(MainSubRoute.HOME.name) }
    var scannerCancelRouteName by rememberSaveable { mutableStateOf<String?>(null) }
    var fallbackCameraInitialError by rememberSaveable { mutableStateOf<String?>(null) }
    var fallbackAutoPromptedSessionId by rememberSaveable { mutableIntStateOf(-1) }
    var selectedBagDetailTargetKey by rememberSaveable { mutableStateOf("") }
    var bagDetailReturnRouteName by rememberSaveable { mutableStateOf(MainSubRoute.MY_BAGS.name) }
    var calendarInitialEpochDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var calendarSessionSeq by rememberSaveable { mutableIntStateOf(0) }
    var scanSessionId by rememberSaveable { mutableIntStateOf(0) }
    var quickSearchSessionSeq by rememberSaveable { mutableIntStateOf(0) }
    var quickSearchModal by rememberSaveable(stateSaver = QuickSearchModalStateSaver) {
        mutableStateOf<QuickSearchModalState>(QuickSearchModalState.Hidden)
    }
    var pendingDurDrugMutation by remember {
        mutableStateOf<PendingDurDrugMutation>(PendingDurDrugMutation.None)
    }
    val notificationGranted = notificationPermissionStatus is NotificationPermissionStatus.Granted
    var cameraPermissionFlowName by rememberSaveable { mutableStateOf(InAppCameraPermissionFlow.IDLE.name) }
    var notificationPermissionFlowName by rememberSaveable(stateSaver = NotificationPermissionFlowSaver) {
        mutableStateOf(InAppNotificationPermissionFlow.IDLE.name)
    }
    var previousNotificationGranted by remember { mutableStateOf<Boolean?>(null) }
    var pendingNotificationPermissionAfterToast by remember { mutableStateOf(false) }
    var suppressNextRouteTransition by remember { mutableStateOf(false) }

    val mainSubRoute = MainSubRoute.entries.firstOrNull { it.name == mainSubRouteName } ?: MainSubRoute.HOME
    val safeBagDetailReturnRoute = when (bagDetailReturnRouteName) {
        MainSubRoute.HOME.name -> MainSubRoute.HOME
        MainSubRoute.MONTHLY_CALENDAR.name -> MainSubRoute.MONTHLY_CALENDAR
        else -> MainSubRoute.MY_BAGS
    }
    val safeSettingsReturnRoute = when (settingsReturnRouteName) {
        MainSubRoute.MY_BAGS.name -> MainSubRoute.MY_BAGS
        else -> MainSubRoute.HOME
    }
    val safeCameraReturnRoute = when (cameraReturnRouteName) {
        MainSubRoute.MY_BAGS.name -> MainSubRoute.MY_BAGS
        else -> MainSubRoute.HOME
    }
    val cameraPermissionFlow = InAppCameraPermissionFlow.entries
        .firstOrNull { it.name == cameraPermissionFlowName }
        ?: InAppCameraPermissionFlow.IDLE
    val notificationPermissionFlow = InAppNotificationPermissionFlow.entries
        .firstOrNull { it.name == notificationPermissionFlowName }
        ?: InAppNotificationPermissionFlow.IDLE
    val isQuickSearchOpen = quickSearchModal !is QuickSearchModalState.Hidden
    var activeToast by remember { mutableStateOf<AppToastMessage?>(null) }
    var toastSeq by remember { mutableStateOf(0L) }
    var retainedToast by remember { mutableStateOf<AppToastMessage?>(null) }
    val showAppToast: (String, DurSignal?) -> Unit = { message, severity ->
        val trimmed = message.trim()
        if (trimmed.isNotEmpty()) {
            toastSeq += 1L
            val toast = AppToastMessage(id = toastSeq, message = trimmed, severity = severity)
            retainedToast = toast
            activeToast = toast
        }
    }
    LaunchedEffect(activeToast?.id) {
        val current = activeToast ?: return@LaunchedEffect
        val isAlertToast = current.severity in listOf(DurSignal.DANGER, DurSignal.WARN)
        delay(if (isAlertToast) 4800L else 2600L)
        if (activeToast?.id == current.id) {
            activeToast = null
        }
    }

    val openInAppFallbackCamera: (String?) -> Unit = { initialError ->
        quickSearchModal = QuickSearchModalState.Hidden
        scannerCancelRouteName = null
        fallbackCameraInitialError = initialError
        fallbackAutoPromptedSessionId = -1
        scanSessionId += 1
        mainSubRouteName = MainSubRoute.CAMERA.name
    }

    val launchDocumentScanner = cameraProvider.rememberDocumentScannerLauncher(
        onScanned = { bytes ->
            quickSearchModal = QuickSearchModalState.Hidden
            scannerCancelRouteName = null
            if (bytes.isEmpty()) {
                AnalyticsRegistry.current().recordNonFatal("document_scanner", "empty_scan_bytes")
                openInAppFallbackCamera("스캔한 사진을 불러오지 못했어요. 직접 촬영하거나 앨범에서 선택해 주세요.")
            } else {
                AnalyticsRegistry.current().logEvent("camera_capture_success")
                appComponent.dataComponent.bagScannerRepository.stageCapturedBag(bytes)
                scanSessionId += 1
                mainSubRouteName = MainSubRoute.DUR_RESULT.name
            }
        },
        onCancelled = {
            AnalyticsRegistry.current().logEvent("document_scanner_cancelled")
            val cancelTarget = scannerCancelRouteName
            scannerCancelRouteName = null
            if (cancelTarget != null) {
                mainSubRouteName = cancelTarget
            }
        },
        onUnavailable = { reason ->
            AnalyticsRegistry.current().logEvent(
                name = "document_scanner_fallback_in_app",
                params = mapOf("reason" to reason),
            )
            openInAppFallbackCamera(null)
        },
        onError = { errorCode, msg ->
            AnalyticsRegistry.current().recordNonFatal("document_scanner", errorCode)
            openInAppFallbackCamera(msg)
        },
        onLaunched = {
            AnalyticsRegistry.current().logEvent("document_scanner_launched")
        },
    )

    val startBagScan: (MainSubRoute, MainSubRoute?) -> Unit = { returnRouteOnFallback, backgroundRouteWhileScanning ->
        cameraReturnRouteName = returnRouteOnFallback.name
        scannerCancelRouteName = backgroundRouteWhileScanning?.name
        if (cameraProvider.supportsNativeDocumentScanner) {
            if (backgroundRouteWhileScanning != null) {
                mainSubRouteName = backgroundRouteWhileScanning.name
            }
            launchDocumentScanner()
        } else {
            openInAppFallbackCamera(null)
        }
    }
    val latestStartBagScan by rememberUpdatedState(startBagScan)
    val latestCameraSettingsStatus by rememberUpdatedState(cameraSettingsStatus)
    val latestCameraPermissionFlow by rememberUpdatedState(cameraPermissionFlow)
    val latestNotificationGranted by rememberUpdatedState(notificationGranted)
    val latestNotificationPermissionStatus by rememberUpdatedState(notificationPermissionStatus)
    val latestNotificationPermissionFlow by rememberUpdatedState(notificationPermissionFlow)
    val latestActiveToast by rememberUpdatedState(activeToast)
    val triggerNotificationPermissionRequestOrDialog: () -> Unit = {
        if (!latestNotificationGranted) {
            val requester = currentOnRequestNotificationPermission
            if (latestNotificationPermissionStatus is NotificationPermissionStatus.NotDetermined &&
                requester != null
            ) {
                if (latestNotificationPermissionFlow != InAppNotificationPermissionFlow.AWAITING_SYSTEM_RESULT) {
                    notificationPermissionFlowName = InAppNotificationPermissionFlow.AWAITING_SYSTEM_RESULT.name
                    AnalyticsRegistry.current().logEvent("alarm_notification_permission_requested")
                    requester()
                }
            } else {
                notificationPermissionFlowName = InAppNotificationPermissionFlow.SETTINGS_DIALOG_VISIBLE.name
                AnalyticsRegistry.current().logEvent("alarm_notification_permission_dialog_shown")
            }
        }
    }
    val ensureNotificationPermissionForAlarm: () -> Unit = {
        if (!latestNotificationGranted) {
            if (latestActiveToast != null) {
                pendingNotificationPermissionAfterToast = true
            } else {
                triggerNotificationPermissionRequestOrDialog()
            }
        }
    }

    LaunchedEffect(activeToast, pendingNotificationPermissionAfterToast) {
        if (pendingNotificationPermissionAfterToast && activeToast == null) {
            pendingNotificationPermissionAfterToast = false
            triggerNotificationPermissionRequestOrDialog()
        }
    }

    LaunchedEffect(initialCameraGranted) {
        if (initialCameraGranted) {
            cameraPermissionFlowName = InAppCameraPermissionFlow.IDLE.name
        }
    }

    LaunchedEffect(isNotificationPermissionResolved, notificationGranted) {
        if (!isNotificationPermissionResolved) return@LaunchedEffect
        val wasGranted = previousNotificationGranted
        previousNotificationGranted = notificationGranted
        if (notificationGranted) {
            notificationPermissionFlowName = InAppNotificationPermissionFlow.IDLE.name
            pendingNotificationPermissionAfterToast = false
            if (wasGranted == false) {
                runCatching {
                    appComponent.resyncUpcomingAlarmsUseCase(
                        now = appComponent.clockProvider.nowEpochMinutes(),
                        localHourMinute = appComponent.clockProvider.currentHourMinute(),
                    )
                }.onFailure { error ->
                    AnalyticsRegistry.current().recordNonFatal(
                        tag = "permission_grant_resync_error",
                        message = error::class.simpleName ?: "Throwable",
                        throwable = error,
                    )
                }
            }
        }
        onboardingVm.onIntent(
            OnboardingIntent.SyncInitialPermissions(
                notificationGranted = notificationGranted,
            ),
        )
    }

    LaunchedEffect(notificationPermissionResultSeq) {
        if (notificationPermissionResultSeq > 0) {
            AnalyticsRegistry.current().logEvent(
                name = "permission_result",
                params = mapOf("notification_granted" to notificationGranted),
            )
            if (latestNotificationPermissionFlow == InAppNotificationPermissionFlow.AWAITING_SYSTEM_RESULT) {
                notificationPermissionFlowName = if (notificationGranted) {
                    InAppNotificationPermissionFlow.IDLE.name
                } else {
                    InAppNotificationPermissionFlow.SETTINGS_DIALOG_VISIBLE.name
                }
            }
            val currentOnboarding = onboardingVm.state.value
            if (currentOnboarding.splashCompleted && !currentOnboarding.canEnterMainApp) {
                onboardingVm.onIntent(
                    OnboardingIntent.OnPermissionsResult(
                        notificationGranted = notificationGranted,
                    ),
                )
            }
        }
    }

    LaunchedEffect(cameraPermissionResultSeq) {
        if (cameraPermissionResultSeq > 0) {
            AnalyticsRegistry.current().logEvent(
                name = "camera_permission_result",
                params = mapOf("camera_granted" to initialCameraGranted),
            )
            if (cameraPermissionFlow == InAppCameraPermissionFlow.AWAITING_SYSTEM_RESULT) {
                cameraPermissionFlowName = if (initialCameraGranted) {
                    InAppCameraPermissionFlow.IDLE.name
                } else {
                    InAppCameraPermissionFlow.DENIED_REQUIRES_SETTINGS.name
                }
            }
        }
    }

    LaunchedEffect(onboardingVm) {
        onboardingVm.effect.collect { eff ->
            when (eff) {
                OnboardingEffect.RequestNotificationPermission -> {
                    val requester = currentOnRequestNotificationPermission
                    if (requester != null) {
                        requester()
                    } else {
                        onboardingVm.onIntent(
                            OnboardingIntent.OnPermissionsResult(notificationGranted = true),
                        )
                    }
                }

                OnboardingEffect.OpenNotificationSettings -> {
                    AnalyticsRegistry.current().logEvent(
                        name = "permission_settings_opened",
                        params = mapOf("target" to "notification_settings"),
                    )
                    openSystemSettings(SystemSettingsDestination.NOTIFICATION_SETTINGS)
                }

                OnboardingEffect.ContinueToHome -> {
                    // Navigation is driven directly by SSOT: onboardingState.canEnterMainApp
                }
            }
        }
    }

    // Single source of truth: live OS permission state or explicit Skip intent
    val currentRoute = when {
        !onboardingState.splashCompleted -> AppRootRoute.SPLASH
        !onboardingState.canEnterMainApp -> AppRootRoute.ONBOARDING
        else -> when (mainSubRoute) {
            MainSubRoute.HOME -> AppRootRoute.HOME
            MainSubRoute.MONTHLY_CALENDAR -> AppRootRoute.MONTHLY_CALENDAR
            MainSubRoute.MY_BAGS -> AppRootRoute.MY_BAGS
            MainSubRoute.BAG_DETAIL -> AppRootRoute.BAG_DETAIL
            MainSubRoute.CAMERA -> AppRootRoute.CAMERA
            MainSubRoute.DUR_RESULT -> AppRootRoute.DUR_RESULT
            MainSubRoute.SETTINGS -> AppRootRoute.SETTINGS
            MainSubRoute.DEBUG -> if (isDebugBuild) AppRootRoute.DEBUG else AppRootRoute.HOME
        }
    }

    val systemDarkTheme = isSystemInDarkTheme()
    val isDarkTheme = when (themeMode) {
        AppThemeMode.SYSTEM -> systemDarkTheme
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }
    val platformPermissions = remember(
        notificationPermissionStatus,
        cameraSettingsStatus,
        batteryOptimizationStatus,
        exactAlarmStatus,
        fullScreenIntentStatus,
        supportsSystemRingtonePicker,
        supportsFullScreenAlarm,
        supportsSilentModeBypass,
        supportsVibrateToggle,
        supportsLockScreenDrugPrivacyToggle,
    ) {
        DeviceSettingsPermissions(
            notificationPermission = notificationPermissionStatus,
            cameraPermission = cameraSettingsStatus,
            batteryOptimization = batteryOptimizationStatus,
            exactAlarm = exactAlarmStatus,
            fullScreenIntent = fullScreenIntentStatus,
            supportsSystemRingtonePicker = supportsSystemRingtonePicker,
            supportsFullScreenAlarm = supportsFullScreenAlarm,
            supportsSilentModeBypass = supportsSilentModeBypass,
            supportsVibrateToggle = supportsVibrateToggle,
            supportsLockScreenDrugPrivacyToggle = supportsLockScreenDrugPrivacyToggle,
        )
    }
    val latestCurrentRoute by rememberUpdatedState(currentRoute)
    val latestBagTargetKey by rememberUpdatedState(selectedBagDetailTargetKey)
    val latestScanSessionId by rememberUpdatedState(scanSessionId)
    val latestCalendarSessionSeq by rememberUpdatedState(calendarSessionSeq)
    val latestBagDetailReturnRoute by rememberUpdatedState(safeBagDetailReturnRoute)
    val latestSettingsReturnRoute by rememberUpdatedState(safeSettingsReturnRoute)
    val latestCameraReturnRoute by rememberUpdatedState(safeCameraReturnRoute)
    val latestQuickSearchSessionId by rememberUpdatedState(
        when (val m = quickSearchModal) {
            QuickSearchModalState.Hidden -> null
            is QuickSearchModalState.AddMedication -> m.sessionId
            is QuickSearchModalState.AddToBag -> m.sessionId
            is QuickSearchModalState.AddToDurBag -> m.sessionId
            is QuickSearchModalState.ReplaceDurDrug -> m.sessionId
        },
    )

    LaunchedEffect(currentRoute, safeBagDetailReturnRoute, calendarSessionSeq) {
        suppressNextRouteTransition = false
        val keepMonthlyCalendarKey = if (
            currentRoute == AppRootRoute.MONTHLY_CALENDAR ||
            (currentRoute == AppRootRoute.BAG_DETAIL && safeBagDetailReturnRoute == MainSubRoute.MONTHLY_CALENDAR)
        ) {
            "monthly_calendar:$calendarSessionSeq"
        } else {
            null
        }
        routeStores.clearKeysWithPrefix("monthly_calendar:", keepKey = keepMonthlyCalendarKey)
    }

    LaunchedEffect(currentRoute, quickSearchModal) {
        if ((currentRoute == AppRootRoute.SPLASH || currentRoute == AppRootRoute.ONBOARDING) &&
            quickSearchModal is QuickSearchModalState.AddMedication
        ) {
            quickSearchModal = QuickSearchModalState.Hidden
        }
        if (currentRoute != AppRootRoute.DUR_RESULT && quickSearchModal.isDurScoped) {
            quickSearchModal = QuickSearchModalState.Hidden
        }
        if (currentRoute != AppRootRoute.BAG_DETAIL && quickSearchModal is QuickSearchModalState.AddToBag) {
            quickSearchModal = QuickSearchModalState.Hidden
        }
    }

    val useDarkSystemBars = isDarkTheme || currentRoute == AppRootRoute.CAMERA
    LaunchedEffect(useDarkSystemBars) {
        currentOnDarkSystemBarsChanged?.invoke(useDarkSystemBars)
    }

    LaunchedEffect(themeMode) {
        currentOnThemeModeChanged?.invoke(themeMode)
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

    YakTheme(darkTheme = isDarkTheme) {
        var swipeBlockedByRoute by remember(currentRoute) { mutableStateOf(false) }
        val renderRoute: @Composable (AppRootRoute, Boolean) -> Unit = { route, isUnderlay ->
            when (route) {
                AppRootRoute.SPLASH -> YakSplashScreen(
                    onSplashFinished = { onboardingVm.onIntent(OnboardingIntent.CompleteSplash) },
                )

                AppRootRoute.ONBOARDING -> OnboardingScreen(
                    state = onboardingState,
                    onIntent = { intent ->
                        when (intent) {
                            OnboardingIntent.ClickAllowAll ->
                                AnalyticsRegistry.current().logEvent("permission_allow_tapped")
                            OnboardingIntent.ClickSkip ->
                                AnalyticsRegistry.current().logEvent("permission_skipped")
                            OnboardingIntent.DismissSettingsDialog ->
                                AnalyticsRegistry.current().logEvent("permission_settings_dialog_dismissed")
                            else -> Unit
                        }
                        onboardingVm.onIntent(intent)
                    },
                )

                AppRootRoute.HOME -> HomeRouteHost(
                    appComponent = appComponent,
                    isUnderlay = isUnderlay,
                    onStartBagScan = { returnRoute, bgRoute -> latestStartBagScan(returnRoute, bgRoute) },
                    onNavigateToSubRoute = { mainSubRouteName = it.name },
                    onOpenQuickAdd = { folderId ->
                        quickSearchSessionSeq += 1
                        quickSearchModal = QuickSearchModalState.AddMedication(
                            sessionId = quickSearchSessionSeq,
                            targetFolderId = folderId,
                        )
                    },
                    onOpenSettings = { returnRoute ->
                        settingsReturnRouteName = returnRoute.name
                        mainSubRouteName = MainSubRoute.SETTINGS.name
                    },
                    onOpenMonthlyCalendar = { epochDay ->
                        calendarInitialEpochDay = epochDay?.value
                        calendarSessionSeq += 1
                        mainSubRouteName = MainSubRoute.MONTHLY_CALENDAR.name
                    },
                    onOpenBagDetail = { target, returnRoute ->
                        selectedBagDetailTargetKey = encodeBagDetailTarget(target)
                        bagDetailReturnRouteName = returnRoute.name
                        mainSubRouteName = MainSubRoute.BAG_DETAIL.name
                    },
                )

                AppRootRoute.MONTHLY_CALENDAR -> MonthlyCalendarRouteHost(
                    appComponent = appComponent,
                    routeStores = routeStores,
                    sessionAtEntry = calendarSessionSeq,
                    initialEpochDay = calendarInitialEpochDay,
                    isCurrentRouteActive = !isUnderlay && route == currentRoute && !isQuickSearchOpen,
                    isUnderlay = isUnderlay,
                    latestCurrentRoute = { latestCurrentRoute },
                    latestBagDetailReturnRoute = { latestBagDetailReturnRoute },
                    latestCalendarSessionSeq = { latestCalendarSessionSeq },
                    backHandler = backHandler,
                    onNavigateBackToHome = { mainSubRouteName = MainSubRoute.HOME.name },
                    onOpenBagDetail = { target, returnRoute ->
                        selectedBagDetailTargetKey = encodeBagDetailTarget(target)
                        bagDetailReturnRouteName = returnRoute.name
                        mainSubRouteName = MainSubRoute.BAG_DETAIL.name
                    },
                )

                AppRootRoute.MY_BAGS -> MyBagsRouteHost(
                    appComponent = appComponent,
                    isCurrentRouteActive = !isUnderlay && route == currentRoute && !isQuickSearchOpen,
                    isUnderlay = isUnderlay,
                    backHandler = backHandler,
                    onNavigateToSubRoute = { mainSubRouteName = it.name },
                    onStartBagScan = { returnRoute, bgRoute -> latestStartBagScan(returnRoute, bgRoute) },
                    onOpenQuickAdd = { folderId ->
                        quickSearchSessionSeq += 1
                        quickSearchModal = QuickSearchModalState.AddMedication(
                            sessionId = quickSearchSessionSeq,
                            targetFolderId = folderId,
                        )
                    },
                    onOpenSettings = { returnRoute ->
                        settingsReturnRouteName = returnRoute.name
                        mainSubRouteName = MainSubRoute.SETTINGS.name
                    },
                    onOpenBagDetail = { target, returnRoute ->
                        selectedBagDetailTargetKey = encodeBagDetailTarget(target)
                        bagDetailReturnRouteName = returnRoute.name
                        mainSubRouteName = MainSubRoute.BAG_DETAIL.name
                    },
                    onShowToast = showAppToast,
                )

                AppRootRoute.BAG_DETAIL -> BagDetailRouteHost(
                    appComponent = appComponent,
                    routeStores = routeStores,
                    selectedBagDetailTargetKey = selectedBagDetailTargetKey,
                    route = route,
                    currentRoute = currentRoute,
                    isQuickSearchOpen = isQuickSearchOpen,
                    latestCurrentRoute = { latestCurrentRoute },
                    latestBagTargetKey = { latestBagTargetKey },
                    backHandler = backHandler,
                    onNavigateReturn = { mainSubRouteName = latestBagDetailReturnRoute.name },
                    onOpenAddToBagSearch = { cardGroupId ->
                        quickSearchSessionSeq += 1
                        quickSearchModal = QuickSearchModalState.AddToBag(
                            sessionId = quickSearchSessionSeq,
                            cardGroupId = cardGroupId,
                        )
                    },
                    onShowToast = showAppToast,
                    onEnsureNotificationPermission = ensureNotificationPermissionForAlarm,
                    onSwipeBackBlockedChanged = { swipeBlockedByRoute = it },
                )

                AppRootRoute.CAMERA -> CameraRouteHost(
                    appComponent = appComponent,
                    routeStores = routeStores,
                    cameraProvider = cameraProvider,
                    sessionAtEntry = scanSessionId,
                    initialCameraGranted = initialCameraGranted,
                    cameraSettingsStatus = cameraSettingsStatus,
                    cameraPermissionFlow = cameraPermissionFlow,
                    fallbackAutoPromptedSessionId = fallbackAutoPromptedSessionId,
                    isCurrentRouteActive = route == currentRoute,
                    consumeFallbackInitialError = {
                        val initialError = fallbackCameraInitialError
                        fallbackCameraInitialError = null
                        initialError
                    },
                    onSetFallbackAutoPromptedSessionId = { fallbackAutoPromptedSessionId = it },
                    onSetCameraPermissionFlow = { cameraPermissionFlowName = it.name },
                    latestCurrentRoute = { latestCurrentRoute },
                    latestScanSessionId = { latestScanSessionId },
                    latestCameraSettingsStatus = { latestCameraSettingsStatus },
                    latestCameraPermissionFlow = { latestCameraPermissionFlow },
                    requestCameraPermission = { currentOnRequestCameraPermission },
                    openSystemSettings = openSystemSettings,
                    backHandler = backHandler,
                    onNavigateBack = { mainSubRouteName = latestCameraReturnRoute.name },
                    onCapturedBytes = { bytes ->
                        bytes?.let(appComponent.dataComponent.bagScannerRepository::stageCapturedBag)
                        scanSessionId += 1
                        mainSubRouteName = MainSubRoute.DUR_RESULT.name
                    },
                )

                AppRootRoute.DUR_RESULT -> DurResultRouteHost(
                    appComponent = appComponent, routeStores = routeStores, sessionAtEntry = scanSessionId,
                    isCurrentRouteActive = route == currentRoute && !isQuickSearchOpen,
                    pendingDurDrugMutation = pendingDurDrugMutation,
                    onConsumePendingDurMutation = { pendingDurDrugMutation = PendingDurDrugMutation.None },
                    latestCurrentRoute = { latestCurrentRoute }, latestScanSessionId = { latestScanSessionId },
                    latestCameraReturnRoute = { latestCameraReturnRoute },
                    latestStartBagScan = { returnRoute, bgRoute -> latestStartBagScan(returnRoute, bgRoute) },
                    backHandler = backHandler, onNavigateHome = { mainSubRouteName = MainSubRoute.HOME.name },
                    onOpenAddDrugSearch = { existingDrugs ->
                        if (quickSearchModal is QuickSearchModalState.Hidden) {
                            AnalyticsRegistry.current().logEvent("dur_add_drug_tapped")
                            quickSearchSessionSeq += 1
                            quickSearchModal = QuickSearchModalState.AddToDurBag(
                                sessionId = quickSearchSessionSeq,
                                existingDrugs = existingDrugs,
                            )
                        }
                    },
                    onOpenReplaceDrugSearch = { targetDrug, existingDrugs ->
                        if (quickSearchModal is QuickSearchModalState.Hidden) {
                            AnalyticsRegistry.current().logEvent("dur_unverified_edit_tapped")
                            quickSearchSessionSeq += 1
                            quickSearchModal = QuickSearchModalState.ReplaceDurDrug(
                                sessionId = quickSearchSessionSeq,
                                targetItemSeq = targetDrug.itemSeq,
                                existingDrugs = existingDrugs,
                            )
                        }
                    },
                    onClearDurQuickSearch = {
                        if (quickSearchModal.isDurScoped) {
                            quickSearchModal = QuickSearchModalState.Hidden
                        }
                    },
                    onEnsureNotificationPermission = ensureNotificationPermissionForAlarm,
                    onSwipeBackBlockedChanged = { swipeBlockedByRoute = it },
                )

                AppRootRoute.SETTINGS -> SettingsRouteHost(
                    appComponent = appComponent,
                    routeStores = routeStores,
                    permissions = platformPermissions,
                    appVersionName = appVersionName,
                    privacyPolicyUrl = privacyPolicyUrl,
                    isDebugBuild = isDebugBuild,
                    isCurrentRouteActive = !isUnderlay && route == currentRoute && !isQuickSearchOpen,
                    isUnderlay = isUnderlay,
                    latestCurrentRoute = { latestCurrentRoute },
                    openSystemSettings = openSystemSettings,
                    onRequestNotificationPermission = triggerNotificationPermissionRequestOrDialog,
                    onRequestCameraPermission = { currentOnRequestCameraPermission?.invoke() },
                    onLaunchDeviceRingtonePicker = { uri, onPicked ->
                        currentOnLaunchDeviceRingtonePicker?.invoke(uri, onPicked)
                    },
                    onOpenExternalUrl = { url -> currentOnOpenExternalUrl?.invoke(url) },
                    backHandler = backHandler,
                    onNavigateBack = { mainSubRouteName = latestSettingsReturnRoute.name },
                    onOpenDebugScreen = { mainSubRouteName = MainSubRoute.DEBUG.name },
                    onSwipeBackBlockedChanged = { swipeBlockedByRoute = it },
                )

                AppRootRoute.DEBUG -> DebugRouteHost(
                    appComponent = appComponent,
                    routeStores = routeStores,
                    onboardingVm = onboardingVm,
                    permissions = platformPermissions,
                    isDebugBuild = isDebugBuild,
                    isCurrentRouteActive = route == currentRoute && !isQuickSearchOpen,
                    latestCurrentRoute = { latestCurrentRoute },
                    openSystemSettings = openSystemSettings,
                    onRequestCameraPermission = { currentOnRequestCameraPermission?.invoke() },
                    backHandler = backHandler,
                    onNavigateHome = { mainSubRouteName = MainSubRoute.HOME.name },
                    onNavigateToSettings = { mainSubRouteName = MainSubRoute.SETTINGS.name },
                    onNavigateToDurPreview = {
                        quickSearchModal = QuickSearchModalState.Hidden
                        scanSessionId += 1
                        mainSubRouteName = MainSubRoute.DUR_RESULT.name
                    },
                )
            }
        }
        val rootModifier = if (isQuickSearchOpen || pendingAlarmSlot != null) {
            Modifier.clearAndSetSemantics { hideFromAccessibility() }
        } else {
            Modifier
        }
        val isBlockedByOverlayOrSheet = isQuickSearchOpen ||
            pendingAlarmSlot != null ||
            notificationPermissionFlow == InAppNotificationPermissionFlow.SETTINGS_DIALOG_VISIBLE ||
            swipeBlockedByRoute
        PillLightRouteTransitionHost(
            currentRoute = currentRoute,
            enableIosInteractiveSwipeBack = enableIosInteractiveSwipeBack,
            bagDetailReturnRoute = safeBagDetailReturnRoute,
            settingsReturnRoute = safeSettingsReturnRoute,
            isBlockedByOverlayOrSheet = isBlockedByOverlayOrSheet,
            suppressNextRouteTransition = suppressNextRouteTransition,
            modifier = rootModifier,
            onCommitSwipeBack = { returnSubRoute ->
                if (currentRoute == AppRootRoute.DUR_RESULT) {
                    val tracker = AnalyticsRegistry.current()
                    tracker.setCustomKey("scan_stage", "dismissed")
                    tracker.logEvent("dur_dismissed_without_alarm")
                }
                if (mainSubRouteName != returnSubRoute.name) {
                    suppressNextRouteTransition = true
                    mainSubRouteName = returnSubRoute.name
                }
            },
            renderRoute = renderRoute,
        )

        PillLightAppOverlays(
            appComponent = appComponent,
            routeStores = routeStores,
            quickSearchModal = quickSearchModal,
            latestQuickSearchSessionId = { latestQuickSearchSessionId },
            backHandler = backHandler,
            onShowToast = showAppToast,
            onSetPendingDurMutation = { pendingDurDrugMutation = it },
            onEnsureNotificationPermission = ensureNotificationPermissionForAlarm,
            onDismissQuickSearch = { quickSearchModal = QuickSearchModalState.Hidden },
            enableIosInteractiveSwipeBack = enableIosInteractiveSwipeBack,
            showNotificationPermissionDialog =
                notificationPermissionFlow == InAppNotificationPermissionFlow.SETTINGS_DIALOG_VISIBLE &&
                    currentRoute !in listOf(AppRootRoute.SPLASH, AppRootRoute.ONBOARDING) &&
                    pendingAlarmSlot == null,
            onOpenNotificationSettingsFromDialog = {
                notificationPermissionFlowName = InAppNotificationPermissionFlow.IDLE.name
                AnalyticsRegistry.current().logEvent(
                    name = "permission_settings_opened",
                    params = mapOf("target" to "alarm_notification_settings"),
                )
                openSystemSettings(SystemSettingsDestination.NOTIFICATION_SETTINGS)
            },
            onDismissNotificationSettingsDialog = {
                notificationPermissionFlowName = InAppNotificationPermissionFlow.IDLE.name
            },
            activeToast = activeToast,
            retainedToast = retainedToast,
            onDismissToast = { activeToast = null },
            pendingAlarmSlot = pendingAlarmSlot,
            latestPendingAlarmSlot = { latestPendingAlarmSlot },
            onConsumePendingAlarmSlot = { currentOnConsumePendingAlarmSlot?.invoke() },
        )
    }
}
