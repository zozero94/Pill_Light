package zero.friends.pilllight.shared

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.request.crossfade
import kotlin.time.TimeSource
import zero.friends.pilllight.core.designsystem.YakColors
import zero.friends.pilllight.core.designsystem.YakSplashScreen
import zero.friends.pilllight.core.designsystem.YakTheme
import zero.friends.pilllight.core.model.AppThemeMode
import zero.friends.pilllight.core.model.BagDetailTarget
import zero.friends.pilllight.core.model.BagDrugRef
import zero.friends.pilllight.core.model.BatteryOptimizationStatus
import zero.friends.pilllight.core.model.CardGroupId
import zero.friends.pilllight.core.model.DEFAULT_APP_VERSION_NAME
import zero.friends.pilllight.core.model.DeviceSettingsPermissions
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.EpochDay
import zero.friends.pilllight.core.model.FolderId
import zero.friends.pilllight.core.model.ItemSeq
import zero.friends.pilllight.core.model.MonthlyCalendarLaunch
import zero.friends.pilllight.core.model.PrescriptionId
import zero.friends.pilllight.core.model.SystemSettingsDestination
import zero.friends.pilllight.feature.camera.CameraEffect
import zero.friends.pilllight.feature.camera.CameraIntent
import zero.friends.pilllight.feature.camera.CameraScannerMode
import zero.friends.pilllight.feature.camera.CameraScreen
import zero.friends.pilllight.feature.camera.CameraViewModel
import zero.friends.pilllight.feature.durresult.DurResultEffect
import zero.friends.pilllight.feature.durresult.DurResultIntent
import zero.friends.pilllight.feature.durresult.DurResultScreen
import zero.friends.pilllight.feature.durresult.DurResultViewModel
import zero.friends.pilllight.feature.durresult.DurSheetState
import zero.friends.pilllight.feature.home.HomeEffect
import zero.friends.pilllight.feature.home.HomeScreen
import zero.friends.pilllight.feature.home.HomeViewModel
import zero.friends.pilllight.feature.home.MonthlyCalendarEffect
import zero.friends.pilllight.feature.home.MonthlyCalendarScreen
import zero.friends.pilllight.feature.home.MonthlyCalendarViewModel
import zero.friends.pilllight.feature.medicinesearch.DrugSelectionResult
import zero.friends.pilllight.feature.medicinesearch.DrugSelectionState
import zero.friends.pilllight.feature.medicinesearch.MedicineSearchEffect
import zero.friends.pilllight.feature.medicinesearch.MedicineSearchIntent
import zero.friends.pilllight.feature.medicinesearch.MedicineSearchScreen
import zero.friends.pilllight.feature.medicinesearch.MedicineSearchViewModel
import zero.friends.pilllight.feature.medicinesearch.SearchPurpose
import zero.friends.pilllight.feature.mybags.BagDetailEffect
import zero.friends.pilllight.feature.mybags.BagDetailIntent
import zero.friends.pilllight.feature.mybags.BagDetailScreen
import zero.friends.pilllight.feature.mybags.BagDetailSheetState
import zero.friends.pilllight.feature.mybags.BagDetailViewModel
import zero.friends.pilllight.feature.mybags.MyBagsEffect
import zero.friends.pilllight.feature.mybags.MyBagsIntent
import zero.friends.pilllight.feature.mybags.MyBagsScreen
import zero.friends.pilllight.feature.mybags.MyBagsSheetState
import zero.friends.pilllight.feature.mybags.MyBagsViewModel
import zero.friends.pilllight.feature.onboarding.AppSettingsTarget
import zero.friends.pilllight.feature.onboarding.OnboardingEffect
import zero.friends.pilllight.feature.onboarding.OnboardingIntent
import zero.friends.pilllight.feature.onboarding.OnboardingScreen
import zero.friends.pilllight.feature.onboarding.OnboardingViewModel
import zero.friends.pilllight.feature.settings.SettingsDialogState
import zero.friends.pilllight.feature.settings.SettingsEffect
import zero.friends.pilllight.feature.settings.SettingsIntent
import zero.friends.pilllight.feature.settings.SettingsScreen
import zero.friends.pilllight.feature.settings.SettingsSheetState
import zero.friends.pilllight.feature.settings.SettingsViewModel
import zero.friends.pilllight.shared.bridge.AnalyticsRegistry
import zero.friends.pilllight.shared.bridge.BannerAdSlotRegistry
import zero.friends.pilllight.shared.bridge.NativeAdPlacement
import zero.friends.pilllight.shared.bridge.CameraPreviewRegistry
import zero.friends.pilllight.shared.di.AppComponent

private enum class AppRootRoute(val analyticsName: String) {
    SPLASH("splash"),
    ONBOARDING("onboarding"),
    HOME("home"),
    MONTHLY_CALENDAR("monthly_calendar"),
    MY_BAGS("my_bags"),
    BAG_DETAIL("bag_detail"),
    CAMERA("camera"),
    DUR_RESULT("dur_result"),
    SETTINGS("settings"),
}

private enum class MainSubRoute {
    HOME,
    MONTHLY_CALENDAR,
    MY_BAGS,
    BAG_DETAIL,
    CAMERA,
    DUR_RESULT,
    SETTINGS,
}

private const val MAX_SAVED_DUR_BAG_DRUGS = 20
private const val MAX_SAVED_ITEM_SEQ_LEN = 64
private const val MAX_SAVED_DRUG_NAME_LEN = 120
private const val ADD_TO_DUR_HEADER_SIZE = 3
private const val ADD_TO_DUR_PAIR_STRIDE = 2

internal sealed interface QuickSearchModalState {
    data object Hidden : QuickSearchModalState
    data class AddMedication(val sessionId: Int, val targetFolderId: FolderId?) : QuickSearchModalState
    data class AddToBag(val sessionId: Int, val cardGroupId: CardGroupId) : QuickSearchModalState
    data class AddToDurBag(
        val sessionId: Int,
        val existingDrugs: List<BagDrugRef>,
    ) : QuickSearchModalState
    data class ReplaceDurDrug(val sessionId: Int, val targetItemSeq: ItemSeq) : QuickSearchModalState
}

private val QuickSearchModalState.isDurScoped: Boolean
    get() = this is QuickSearchModalState.ReplaceDurDrug || this is QuickSearchModalState.AddToDurBag

internal val QuickSearchModalStateSaver: Saver<QuickSearchModalState, Any> = listSaver(
    save = { state ->
        when (state) {
            QuickSearchModalState.Hidden -> listOf("hidden")
            is QuickSearchModalState.AddMedication -> listOf("add", state.sessionId, state.targetFolderId?.value)
            is QuickSearchModalState.AddToBag -> listOf("add_to_bag", state.sessionId, state.cardGroupId.value)
            is QuickSearchModalState.AddToDurBag -> {
                val capped = state.existingDrugs.take(MAX_SAVED_DUR_BAG_DRUGS)
                buildList {
                    add("add_to_dur")
                    add(state.sessionId)
                    add(capped.size)
                    for (drug in capped) {
                        add(drug.itemSeq.value.take(MAX_SAVED_ITEM_SEQ_LEN))
                        add(drug.name.take(MAX_SAVED_DRUG_NAME_LEN))
                    }
                }
            }
            is QuickSearchModalState.ReplaceDurDrug -> listOf("replace", state.sessionId, state.targetItemSeq.value)
        }
    },
    restore = { saved ->
        when (saved.firstOrNull()) {
            "add" -> QuickSearchModalState.AddMedication(
                sessionId = saved.getOrNull(1) as? Int ?: 0,
                targetFolderId = (saved.getOrNull(2) as? String)?.takeIf { it.isNotBlank() }?.let(::FolderId),
            )
            "add_to_bag" -> {
                val groupId = (saved.getOrNull(2) as? String)?.takeIf { it.isNotBlank() }
                if (groupId != null) {
                    QuickSearchModalState.AddToBag(
                        sessionId = saved.getOrNull(1) as? Int ?: 0,
                        cardGroupId = CardGroupId(groupId),
                    )
                } else {
                    QuickSearchModalState.Hidden
                }
            }
            "add_to_dur" -> {
                val sessionId = saved.getOrNull(1) as? Int
                val pairCount = saved.getOrNull(2) as? Int
                val expectedSize = if (pairCount != null && pairCount in 0..MAX_SAVED_DUR_BAG_DRUGS) {
                    ADD_TO_DUR_HEADER_SIZE + pairCount * ADD_TO_DUR_PAIR_STRIDE
                } else {
                    -1
                }
                if (sessionId == null || pairCount == null || saved.size != expectedSize) {
                    QuickSearchModalState.Hidden
                } else {
                    val drugs = ArrayList<BagDrugRef>(pairCount)
                    var valid = true
                    for (i in 0 until pairCount) {
                        val base = ADD_TO_DUR_HEADER_SIZE + i * ADD_TO_DUR_PAIR_STRIDE
                        val seq = saved.getOrNull(base) as? String
                        val name = saved.getOrNull(base + 1) as? String
                        if (seq == null || name == null) {
                            valid = false
                            break
                        }
                        drugs.add(
                            BagDrugRef(
                                itemSeq = ItemSeq(seq.take(MAX_SAVED_ITEM_SEQ_LEN)),
                                name = name.take(MAX_SAVED_DRUG_NAME_LEN),
                            ),
                        )
                    }
                    if (valid) {
                        QuickSearchModalState.AddToDurBag(sessionId = sessionId, existingDrugs = drugs)
                    } else {
                        QuickSearchModalState.Hidden
                    }
                }
            }
            "replace" -> {
                val seq = (saved.getOrNull(2) as? String)?.takeIf { it.isNotBlank() }
                if (seq != null) {
                    QuickSearchModalState.ReplaceDurDrug(
                        sessionId = saved.getOrNull(1) as? Int ?: 0,
                        targetItemSeq = ItemSeq(seq),
                    )
                } else {
                    QuickSearchModalState.Hidden
                }
            }
            else -> QuickSearchModalState.Hidden
        }
    },
)

internal class RouteViewModelStoreHolder : ViewModel() {
    private val stores = HashMap<String, ViewModelStore>()

    fun ownerFor(key: String): ViewModelStoreOwner {
        val store = stores.getOrPut(key) { ViewModelStore() }
        return object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = store
        }
    }

    fun clearKey(key: String) {
        stores.remove(key)?.clear()
    }

    fun clearKeysWithPrefix(prefix: String, keepKey: String? = null) {
        val toRemove = stores.keys.filter { it.startsWith(prefix) && it != keepKey }
        toRemove.forEach { key -> stores.remove(key)?.clear() }
    }

    override fun onCleared() {
        stores.values.forEach { it.clear() }
        stores.clear()
    }
}

internal fun encodeBagDetailTarget(target: BagDetailTarget): String = target.storageKey

internal fun decodeBagDetailTarget(raw: String): BagDetailTarget? = when {
    raw.startsWith("active:") -> raw.removePrefix("active:")
        .takeIf { it.isNotBlank() }
        ?.let { BagDetailTarget.ActiveGroup(CardGroupId(it)) }
    raw.startsWith("completed:") -> raw.removePrefix("completed:")
        .takeIf { it.isNotBlank() }
        ?.let { BagDetailTarget.CompletedBag(PrescriptionId(it)) }
    raw.isNotBlank() -> BagDetailTarget.ActiveGroup(CardGroupId(raw))
    else -> null
}

private sealed interface PendingDurDrugMutation {
    data object None : PendingDurDrugMutation
    data class Replace(val targetItemSeq: ItemSeq, val replacement: DrugSummary) : PendingDurDrugMutation
    data class Add(val drug: DrugSummary) : PendingDurDrugMutation
}

internal sealed interface NativeScannerSessionState {
    data object Idle : NativeScannerSessionState
    data class Launched(val sessionId: Int) : NativeScannerSessionState
    data class Fallback(val sessionId: Int) : NativeScannerSessionState
}

internal val NativeScannerSessionStateSaver: Saver<NativeScannerSessionState, Any> = listSaver(
    save = { state ->
        when (state) {
            NativeScannerSessionState.Idle -> listOf("idle")
            is NativeScannerSessionState.Launched -> listOf("launched", state.sessionId)
            is NativeScannerSessionState.Fallback -> listOf("fallback", state.sessionId)
        }
    },
    restore = { saved ->
        when (saved.firstOrNull()) {
            "launched" -> (saved.getOrNull(1) as? Int)?.let(NativeScannerSessionState::Launched)
                ?: NativeScannerSessionState.Idle
            "fallback" -> (saved.getOrNull(1) as? Int)?.let(NativeScannerSessionState::Fallback)
                ?: NativeScannerSessionState.Idle
            else -> NativeScannerSessionState.Idle
        }
    },
)

private enum class InAppCameraPermissionFlow {
    IDLE,
    AWAITING_SYSTEM_RESULT,
    DENIED_REQUIRES_SETTINGS,
}

private enum class DurResultLogStage {
    WAITING_FOR_SPIN,
    SPINNING_SEEN,
    LOGGED,
}

@Composable
fun PillLightApp(
    appComponent: AppComponent,
    initialCameraGranted: Boolean = false,
    initialNotificationGranted: Boolean = false,
    batteryOptimizationStatus: BatteryOptimizationStatus = BatteryOptimizationStatus.NotApplicable,
    appVersionName: String = DEFAULT_APP_VERSION_NAME,
    privacyPolicyUrl: String = "",
    permissionResultSeq: Int = 0,
    onRequestPermissions: (() -> Unit)? = null,
    onOpenAppSettings: ((openNotificationSettings: Boolean) -> Unit)? = null,
    onOpenExternalUrl: ((String) -> Unit)? = null,
    backHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit = { _, _ -> },
    onDarkSystemBarsChanged: ((useDarkBarsForDarkBackground: Boolean) -> Unit)? = null,
) {
    setSingletonImageLoaderFactory { context ->
        ImageLoader.Builder(context)
            .crossfade(true)
            .build()
    }

    val routeStores: RouteViewModelStoreHolder = viewModel { RouteViewModelStoreHolder() }
    val onboardingVm: OnboardingViewModel = viewModel { appComponent.onboardingViewModelFactory() }
    val onboardingState by onboardingVm.state.collectAsState()
    val currentOnRequestPermissions by rememberUpdatedState(onRequestPermissions)
    val currentOnOpenAppSettings by rememberUpdatedState(onOpenAppSettings)
    val currentOnOpenExternalUrl by rememberUpdatedState(onOpenExternalUrl)
    val currentOnDarkSystemBarsChanged by rememberUpdatedState(onDarkSystemBarsChanged)

    val themeMode by remember(appComponent) {
        appComponent.observeThemeMode()
    }.collectAsState(initial = AppThemeMode.SYSTEM)

    var mainSubRouteName by rememberSaveable { mutableStateOf(MainSubRoute.HOME.name) }
    var settingsReturnRouteName by rememberSaveable { mutableStateOf(MainSubRoute.HOME.name) }
    var cameraReturnRouteName by rememberSaveable { mutableStateOf(MainSubRoute.HOME.name) }
    var nativeScannerSession by rememberSaveable(stateSaver = NativeScannerSessionStateSaver) {
        mutableStateOf<NativeScannerSessionState>(NativeScannerSessionState.Idle)
    }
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
    var cameraPermissionFlowName by rememberSaveable { mutableStateOf(InAppCameraPermissionFlow.IDLE.name) }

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
    val isQuickSearchOpen = quickSearchModal !is QuickSearchModalState.Hidden

    LaunchedEffect(initialCameraGranted, initialNotificationGranted) {
        if (initialCameraGranted) {
            cameraPermissionFlowName = InAppCameraPermissionFlow.IDLE.name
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
            if (cameraPermissionFlow == InAppCameraPermissionFlow.AWAITING_SYSTEM_RESULT) {
                cameraPermissionFlowName = if (!initialCameraGranted) {
                    AnalyticsRegistry.current().logEvent(
                        name = "permission_settings_opened",
                        params = mapOf("target" to "camera_settings"),
                    )
                    currentOnOpenAppSettings?.invoke(false)
                    InAppCameraPermissionFlow.DENIED_REQUIRES_SETTINGS.name
                } else {
                    InAppCameraPermissionFlow.IDLE.name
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
        }
    }

    val systemDarkTheme = isSystemInDarkTheme()
    val isDarkTheme = when (themeMode) {
        AppThemeMode.SYSTEM -> systemDarkTheme
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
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

    LaunchedEffect(currentRoute, isDarkTheme) {
        currentOnDarkSystemBarsChanged?.invoke(isDarkTheme || currentRoute == AppRootRoute.CAMERA)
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
        Crossfade(
            targetState = currentRoute,
            label = "root_route_crossfade",
            modifier = if (isQuickSearchOpen) {
                Modifier.clearAndSetSemantics { hideFromAccessibility() }
            } else {
                Modifier
            },
        ) { route ->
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

                                OnboardingIntent.DismissSettingsDialog ->
                                    AnalyticsRegistry.current().logEvent("permission_settings_dialog_dismissed")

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
                                    cameraReturnRouteName = MainSubRoute.HOME.name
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

                                HomeEffect.ShowDoseUndoneFeedback -> {
                                    AnalyticsRegistry.current().logEvent("home_dose_undone")
                                }

                                HomeEffect.NavigateToQuickAdd -> {
                                    AnalyticsRegistry.current().logEvent("home_quick_add_tapped")
                                    quickSearchSessionSeq += 1
                                    quickSearchModal = QuickSearchModalState.AddMedication(
                                        sessionId = quickSearchSessionSeq,
                                        targetFolderId = null,
                                    )
                                }

                                HomeEffect.NavigateToSettings -> {
                                    AnalyticsRegistry.current().logEvent("home_settings_tapped")
                                    settingsReturnRouteName = MainSubRoute.HOME.name
                                    mainSubRouteName = MainSubRoute.SETTINGS.name
                                }

                                is HomeEffect.NavigateToMonthlyCalendar -> {
                                    AnalyticsRegistry.current().logEvent("home_open_monthly_calendar")
                                    calendarInitialEpochDay = eff.initialEpochDay?.value
                                    calendarSessionSeq += 1
                                    mainSubRouteName = MainSubRoute.MONTHLY_CALENDAR.name
                                }

                                is HomeEffect.OpenBagDetail -> {
                                    selectedBagDetailTargetKey = encodeBagDetailTarget(eff.target)
                                    bagDetailReturnRouteName = MainSubRoute.HOME.name
                                    mainSubRouteName = MainSubRoute.BAG_DETAIL.name
                                }
                            }
                        }
                    }
                    HomeScreen(
                        state = homeState,
                        onIntent = homeVm::onIntent,
                        bannerSlot = { adModifier ->
                            BannerAdSlotRegistry.current().NativeBannerSlot(NativeAdPlacement.HOME, adModifier)
                        },
                    )
                }

                AppRootRoute.MONTHLY_CALENDAR -> {
                    val sessionAtEntry = calendarSessionSeq
                    val calendarStoreKey = "monthly_calendar:$sessionAtEntry"
                    val calendarScopedOwner = remember(routeStores, calendarStoreKey) {
                        routeStores.ownerFor(calendarStoreKey)
                    }
                    DisposableEffect(routeStores, calendarStoreKey, sessionAtEntry) {
                        onDispose {
                            val keepingForDetail = latestCurrentRoute == AppRootRoute.BAG_DETAIL &&
                                latestBagDetailReturnRoute == MainSubRoute.MONTHLY_CALENDAR &&
                                latestCalendarSessionSeq == sessionAtEntry
                            if (!keepingForDetail &&
                                (latestCurrentRoute != AppRootRoute.MONTHLY_CALENDAR ||
                                    latestCalendarSessionSeq != sessionAtEntry)
                            ) {
                                routeStores.clearKey(calendarStoreKey)
                            }
                        }
                    }
                    CompositionLocalProvider(LocalViewModelStoreOwner provides calendarScopedOwner) {
                        val calendarVm: MonthlyCalendarViewModel = viewModel(key = calendarStoreKey) {
                            appComponent.monthlyCalendarViewModelFactory(
                                MonthlyCalendarLaunch(
                                    initialEpochDay = calendarInitialEpochDay?.let(::EpochDay),
                                ),
                            )
                        }
                        val calendarState by calendarVm.state.collectAsState()

                        backHandler(route == currentRoute && !isQuickSearchOpen) {
                            mainSubRouteName = MainSubRoute.HOME.name
                        }

                        LaunchedEffect(calendarVm) {
                            calendarVm.effect.collect { eff ->
                                when (eff) {
                                    MonthlyCalendarEffect.NavigateBack -> {
                                        mainSubRouteName = MainSubRoute.HOME.name
                                    }
                                    is MonthlyCalendarEffect.OpenBagDetail -> {
                                        selectedBagDetailTargetKey = encodeBagDetailTarget(eff.target)
                                        bagDetailReturnRouteName = MainSubRoute.MONTHLY_CALENDAR.name
                                        mainSubRouteName = MainSubRoute.BAG_DETAIL.name
                                    }
                                }
                            }
                        }

                        MonthlyCalendarScreen(
                            state = calendarState,
                            onIntent = calendarVm::onIntent,
                            bannerSlot = { adModifier ->
                                BannerAdSlotRegistry.current()
                                    .NativeBannerSlot(NativeAdPlacement.MONTHLY_CALENDAR, adModifier)
                            },
                        )
                    }
                }

                AppRootRoute.MY_BAGS -> {
                    val myBagsVm: MyBagsViewModel = viewModel { appComponent.myBagsViewModelFactory() }
                    val myBagsState by myBagsVm.state.collectAsState()

                    backHandler(route == currentRoute && !isQuickSearchOpen) {
                        when (myBagsState.sheetState) {
                            is MyBagsSheetState.CreateFolder -> myBagsVm.onIntent(MyBagsIntent.CloseCreateFolderSheet)
                            is MyBagsSheetState.CardQuickAction -> myBagsVm.onIntent(MyBagsIntent.CloseCardActionSheet)
                            is MyBagsSheetState.FolderManage -> myBagsVm.onIntent(MyBagsIntent.CloseFolderManageSheet)
                            MyBagsSheetState.Hidden -> mainSubRouteName = MainSubRoute.HOME.name
                        }
                    }

                    LaunchedEffect(myBagsVm) {
                        myBagsVm.effect.collect { eff ->
                            when (eff) {
                                MyBagsEffect.NavigateToHome -> {
                                    mainSubRouteName = MainSubRoute.HOME.name
                                }

                                MyBagsEffect.NavigateToCamera -> {
                                    AnalyticsRegistry.current().logEvent("my_bags_open_camera")
                                    cameraReturnRouteName = MainSubRoute.MY_BAGS.name
                                    scanSessionId += 1
                                    mainSubRouteName = MainSubRoute.CAMERA.name
                                }

                                is MyBagsEffect.NavigateToQuickAdd -> {
                                    AnalyticsRegistry.current().logEvent("my_bags_quick_add_tapped")
                                    quickSearchSessionSeq += 1
                                    quickSearchModal = QuickSearchModalState.AddMedication(
                                        sessionId = quickSearchSessionSeq,
                                        targetFolderId = eff.targetFolderId,
                                    )
                                }

                                MyBagsEffect.NavigateToSettings -> {
                                    AnalyticsRegistry.current().logEvent("my_bags_settings_tapped")
                                    settingsReturnRouteName = MainSubRoute.MY_BAGS.name
                                    mainSubRouteName = MainSubRoute.SETTINGS.name
                                }

                                is MyBagsEffect.OpenBagDetail -> {
                                    selectedBagDetailTargetKey = encodeBagDetailTarget(eff.target)
                                    bagDetailReturnRouteName = MainSubRoute.MY_BAGS.name
                                    mainSubRouteName = MainSubRoute.BAG_DETAIL.name
                                }

                                is MyBagsEffect.ShowToast -> Unit
                            }
                        }
                    }

                    MyBagsScreen(
                        state = myBagsState,
                        onIntent = myBagsVm::onIntent,
                        bannerSlot = { adModifier ->
                            BannerAdSlotRegistry.current()
                                .NativeBannerSlot(NativeAdPlacement.MY_BAGS, adModifier)
                        },
                    )
                }

                AppRootRoute.BAG_DETAIL -> {
                    val decodedTarget = decodeBagDetailTarget(selectedBagDetailTargetKey)
                    if (decodedTarget == null) {
                        LaunchedEffect(Unit) {
                            mainSubRouteName = safeBagDetailReturnRoute.name
                        }
                    } else {
                        val storeKey = "bag_detail:${decodedTarget.storageKey}"
                        val scopedOwner = remember(routeStores, storeKey) { routeStores.ownerFor(storeKey) }
                        DisposableEffect(routeStores, storeKey) {
                            onDispose {
                                if (latestCurrentRoute != AppRootRoute.BAG_DETAIL ||
                                    decodeBagDetailTarget(latestBagTargetKey)?.storageKey != decodedTarget.storageKey
                                ) {
                                    routeStores.clearKey(storeKey)
                                }
                            }
                        }
                        CompositionLocalProvider(LocalViewModelStoreOwner provides scopedOwner) {
                            val detailVm: BagDetailViewModel = viewModel(key = storeKey) {
                                appComponent.bagDetailViewModelFactory(decodedTarget)
                            }
                            val detailState by detailVm.state.collectAsState()

                            LaunchedEffect(
                                route,
                                currentRoute,
                                detailState.isLoaded,
                                detailState.isMutating,
                                detailState.medications.isEmpty(),
                            ) {
                                if (route == currentRoute &&
                                    detailState.isLoaded &&
                                    !detailState.isMutating &&
                                    detailState.medications.isEmpty()
                                ) {
                                    mainSubRouteName = safeBagDetailReturnRoute.name
                                }
                            }

                            backHandler(route == currentRoute && !isQuickSearchOpen) {
                                if (detailState.isSheetVisible) {
                                    detailVm.onIntent(BagDetailIntent.DismissSheet)
                                } else {
                                    mainSubRouteName = safeBagDetailReturnRoute.name
                                }
                            }

                            LaunchedEffect(detailVm) {
                                detailVm.effect.collect { eff ->
                                    when (eff) {
                                        BagDetailEffect.NavigateBack -> {
                                            if (latestCurrentRoute == AppRootRoute.BAG_DETAIL) {
                                                mainSubRouteName = safeBagDetailReturnRoute.name
                                            }
                                        }
                                        is BagDetailEffect.OpenAddDrugSearch -> {
                                            AnalyticsRegistry.current().logEvent("bag_detail_add_drug_tapped")
                                            quickSearchSessionSeq += 1
                                            quickSearchModal = QuickSearchModalState.AddToBag(
                                                sessionId = quickSearchSessionSeq,
                                                cardGroupId = eff.cardGroupId,
                                            )
                                        }
                                        is BagDetailEffect.ShowToast -> Unit
                                    }
                                }
                            }

                            BagDetailScreen(
                                state = detailState,
                                onIntent = detailVm::onIntent,
                            )
                        }
                    }
                }

                AppRootRoute.CAMERA -> {
                    val sessionAtEntry = scanSessionId
                    val cameraStoreKey = "camera:$sessionAtEntry"
                    val cameraScopedOwner = remember(routeStores, cameraStoreKey) {
                        routeStores.ownerFor(cameraStoreKey)
                    }
                    DisposableEffect(routeStores, cameraStoreKey, sessionAtEntry) {
                        onDispose {
                            if (latestCurrentRoute != AppRootRoute.CAMERA || latestScanSessionId != sessionAtEntry) {
                                routeStores.clearKey(cameraStoreKey)
                            }
                        }
                    }
                    CompositionLocalProvider(LocalViewModelStoreOwner provides cameraScopedOwner) {
                    val cameraProvider = CameraPreviewRegistry.current()
                    val isSessionFallback =
                        (nativeScannerSession as? NativeScannerSessionState.Fallback)?.sessionId == sessionAtEntry
                    val initialScannerMode = remember(cameraStoreKey, cameraProvider, isSessionFallback) {
                        if (cameraProvider.supportsNativeDocumentScanner && !isSessionFallback) {
                            CameraScannerMode.NativeDocumentScanner
                        } else {
                            CameraScannerMode.InAppFallback
                        }
                    }
                    val cameraVm: CameraViewModel = viewModel(key = cameraStoreKey) {
                        appComponent.cameraViewModelFactory(initialScannerMode)
                    }
                    val cameraState by cameraVm.state.collectAsState()
                    val launchDocumentScanner = cameraProvider.rememberDocumentScannerLauncher(
                        onScanned = { bytes ->
                            AnalyticsRegistry.current().logEvent("document_scanner_captured")
                            cameraVm.onIntent(CameraIntent.OnDocumentScanned(bytes))
                        },
                        onCancelled = {
                            AnalyticsRegistry.current().logEvent("document_scanner_cancelled")
                            cameraVm.onIntent(CameraIntent.Close)
                        },
                        onUnavailable = { reason ->
                            nativeScannerSession = NativeScannerSessionState.Fallback(sessionAtEntry)
                            AnalyticsRegistry.current().logEvent(
                                name = "document_scanner_fallback_in_app",
                                params = mapOf("reason" to reason),
                            )
                            cameraVm.onIntent(CameraIntent.FallbackToInAppCamera)
                        },
                        onError = { errorCode, msg ->
                            nativeScannerSession = NativeScannerSessionState.Fallback(sessionAtEntry)
                            AnalyticsRegistry.current().recordNonFatal("document_scanner", errorCode)
                            cameraVm.onIntent(CameraIntent.OnCaptureError(msg))
                        },
                        onLaunched = {
                            nativeScannerSession = NativeScannerSessionState.Launched(sessionAtEntry)
                            AnalyticsRegistry.current().logEvent("document_scanner_launched")
                        },
                    )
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

                    LaunchedEffect(sessionAtEntry, cameraState.scannerMode, cameraProvider) {
                        when (cameraState.scannerMode) {
                            CameraScannerMode.InAppFallback -> {
                                nativeScannerSession = NativeScannerSessionState.Fallback(sessionAtEntry)
                            }
                            CameraScannerMode.NativeDocumentScanner -> {
                                val alreadyHandled = when (val s = nativeScannerSession) {
                                    NativeScannerSessionState.Idle -> false
                                    is NativeScannerSessionState.Launched -> s.sessionId == sessionAtEntry
                                    is NativeScannerSessionState.Fallback -> s.sessionId == sessionAtEntry
                                }
                                if (!alreadyHandled) {
                                    launchDocumentScanner()
                                }
                            }
                        }
                    }

                    backHandler(route == currentRoute) {
                        cameraVm.onIntent(CameraIntent.Close)
                    }

                    LaunchedEffect(initialCameraGranted, cameraPermissionFlow) {
                        cameraVm.onIntent(
                            CameraIntent.SyncCameraPermission(
                                granted = initialCameraGranted,
                                requiresSettingsRedirect = cameraPermissionFlow ==
                                    InAppCameraPermissionFlow.DENIED_REQUIRES_SETTINGS,
                            ),
                        )
                    }

                    LaunchedEffect(cameraVm) {
                        cameraVm.effect.collect { eff ->
                            when (eff) {
                                CameraEffect.NavigateBack -> {
                                    AnalyticsRegistry.current().logEvent("camera_closed")
                                    mainSubRouteName = latestCameraReturnRoute.name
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
                                    if (cameraPermissionFlow == InAppCameraPermissionFlow.DENIED_REQUIRES_SETTINGS || requester == null) {
                                        AnalyticsRegistry.current().logEvent(
                                            name = "permission_settings_opened",
                                            params = mapOf("target" to "camera_settings"),
                                        )
                                        currentOnOpenAppSettings?.invoke(false)
                                    } else {
                                        cameraPermissionFlowName = InAppCameraPermissionFlow.AWAITING_SYSTEM_RESULT.name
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
                }

                AppRootRoute.DUR_RESULT -> {
                    val sessionAtEntry = scanSessionId
                    val durStoreKey = "dur:$sessionAtEntry"
                    val durScopedOwner = remember(routeStores, durStoreKey) {
                        routeStores.ownerFor(durStoreKey)
                    }
                    DisposableEffect(routeStores, durStoreKey, sessionAtEntry) {
                        onDispose {
                            if (latestCurrentRoute != AppRootRoute.DUR_RESULT || latestScanSessionId != sessionAtEntry) {
                                routeStores.clearKey(durStoreKey)
                            }
                        }
                    }
                    CompositionLocalProvider(LocalViewModelStoreOwner provides durScopedOwner) {
                    val durVm: DurResultViewModel = viewModel(key = durStoreKey) {
                        appComponent.durResultViewModelFactory()
                    }
                    val durState by durVm.state.collectAsState()
                    var logStage by remember(durVm) { mutableStateOf(DurResultLogStage.WAITING_FOR_SPIN) }

                    backHandler(route == currentRoute && !isQuickSearchOpen) {
                        when (durState.sheetState) {
                            DurSheetState.CustomSchedule ->
                                durVm.onIntent(DurResultIntent.DismissCustomScheduleSheet)
                            DurSheetState.MixedDosageGuideDialog ->
                                durVm.onIntent(DurResultIntent.DismissMixedDosageGuide)
                            DurSheetState.Hidden ->
                                mainSubRouteName = MainSubRoute.HOME.name
                        }
                    }

                    LaunchedEffect(durVm) {
                        logStage = DurResultLogStage.WAITING_FOR_SPIN
                        AnalyticsRegistry.current().setCustomKey("scan_stage", "analyzing")
                        durVm.onIntent(DurResultIntent.StartAnalysis)
                    }

                    LaunchedEffect(durState.isRouletteSpinning, durState.prescription) {
                        if (durState.isRouletteSpinning) {
                            if (logStage == DurResultLogStage.WAITING_FOR_SPIN) {
                                logStage = DurResultLogStage.SPINNING_SEEN
                            }
                            return@LaunchedEffect
                        }
                        val prescription = durState.prescription
                        if (logStage == DurResultLogStage.SPINNING_SEEN && prescription != null) {
                            logStage = DurResultLogStage.LOGGED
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
                                ?: prescription.drugs.count { it.isCatalogVerified }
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

                                is DurResultEffect.OpenAddDrugSearch -> {
                                    if (quickSearchModal is QuickSearchModalState.Hidden) {
                                        AnalyticsRegistry.current().logEvent("dur_add_drug_tapped")
                                        quickSearchSessionSeq += 1
                                        quickSearchModal = QuickSearchModalState.AddToDurBag(
                                            sessionId = quickSearchSessionSeq,
                                            existingDrugs = eff.existingDrugs,
                                        )
                                    }
                                }

                                is DurResultEffect.OpenReplaceDrugSearch -> {
                                    if (quickSearchModal is QuickSearchModalState.Hidden) {
                                        AnalyticsRegistry.current().logEvent("dur_unverified_edit_tapped")
                                        quickSearchSessionSeq += 1
                                        quickSearchModal = QuickSearchModalState.ReplaceDurDrug(
                                            sessionId = quickSearchSessionSeq,
                                            targetItemSeq = eff.targetDrug.itemSeq,
                                        )
                                    }
                                }

                                is DurResultEffect.ScanFailed -> {
                                    if (quickSearchModal.isDurScoped) {
                                        quickSearchModal = QuickSearchModalState.Hidden
                                    }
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

                                is DurResultEffect.RegistrationFailed -> {
                                    AnalyticsRegistry.current().recordNonFatal("dur_register", eff.errorCode)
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

                    LaunchedEffect(durVm, pendingDurDrugMutation) {
                        when (val pending = pendingDurDrugMutation) {
                            PendingDurDrugMutation.None -> return@LaunchedEffect
                            is PendingDurDrugMutation.Replace -> durVm.onIntent(
                                DurResultIntent.ReplaceRecognizedDrug(
                                    oldItemSeq = pending.targetItemSeq,
                                    replacement = pending.replacement,
                                ),
                            )
                            is PendingDurDrugMutation.Add -> durVm.onIntent(
                                DurResultIntent.AddRecognizedDrug(drug = pending.drug),
                            )
                        }
                        pendingDurDrugMutation = PendingDurDrugMutation.None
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

                AppRootRoute.SETTINGS -> {
                    val settingsStoreKey = "settings"
                    val settingsScopedOwner = remember(routeStores, settingsStoreKey) {
                        routeStores.ownerFor(settingsStoreKey)
                    }
                    DisposableEffect(routeStores, settingsStoreKey) {
                        onDispose {
                            if (latestCurrentRoute != AppRootRoute.SETTINGS) {
                                routeStores.clearKey(settingsStoreKey)
                            }
                        }
                    }
                    CompositionLocalProvider(LocalViewModelStoreOwner provides settingsScopedOwner) {
                        val settingsVm: SettingsViewModel = viewModel(key = settingsStoreKey) {
                            appComponent.settingsViewModelFactory()
                        }
                        val settingsState by settingsVm.state.collectAsState()

                        LaunchedEffect(
                            settingsVm,
                            initialNotificationGranted,
                            initialCameraGranted,
                            batteryOptimizationStatus,
                            appVersionName,
                            privacyPolicyUrl,
                        ) {
                            settingsVm.onIntent(
                                SettingsIntent.SyncPlatformEnvironment(
                                    permissions = DeviceSettingsPermissions(
                                        notificationGranted = initialNotificationGranted,
                                        cameraGranted = initialCameraGranted,
                                        batteryOptimization = batteryOptimizationStatus,
                                    ),
                                    appVersionName = appVersionName,
                                    privacyPolicyUrl = privacyPolicyUrl,
                                ),
                            )
                        }

                        backHandler(route == currentRoute && !isQuickSearchOpen) {
                            when {
                                settingsState.dialogState !is SettingsDialogState.Hidden ->
                                    settingsVm.onIntent(SettingsIntent.DismissDialog)
                                settingsState.sheetState !is SettingsSheetState.Hidden ->
                                    settingsVm.onIntent(SettingsIntent.DismissSheet)
                                !settingsState.isResetting ->
                                    mainSubRouteName = latestSettingsReturnRoute.name
                            }
                        }

                        LaunchedEffect(settingsVm) {
                            settingsVm.effect.collect { eff ->
                                when (eff) {
                                    SettingsEffect.NavigateBack -> {
                                        if (latestCurrentRoute == AppRootRoute.SETTINGS) {
                                            mainSubRouteName = latestSettingsReturnRoute.name
                                        }
                                    }
                                    is SettingsEffect.OpenSystemSettings -> {
                                        val isNotif = eff.destination == SystemSettingsDestination.NOTIFICATION_SETTINGS
                                        AnalyticsRegistry.current().logEvent(
                                            name = "permission_settings_opened",
                                            params = mapOf("target" to eff.destination.name.lowercase()),
                                        )
                                        currentOnOpenAppSettings?.invoke(isNotif)
                                    }
                                    is SettingsEffect.OpenExternalUrl -> {
                                        currentOnOpenExternalUrl?.invoke(eff.url)
                                    }
                                }
                            }
                        }

                        SettingsScreen(
                            state = settingsState,
                            onIntent = settingsVm::onIntent,
                        )
                    }
                }
            }
        }

        when (val modal = quickSearchModal) {
            QuickSearchModalState.Hidden -> Unit

            is QuickSearchModalState.AddMedication,
            is QuickSearchModalState.AddToBag,
            is QuickSearchModalState.AddToDurBag,
            is QuickSearchModalState.ReplaceDurDrug,
            -> {
                val (sessionId, purpose) = when (modal) {
                    is QuickSearchModalState.AddMedication -> modal.sessionId to SearchPurpose.AddMedication(
                        targetFolderId = modal.targetFolderId,
                    )
                    is QuickSearchModalState.AddToBag -> modal.sessionId to SearchPurpose.AddToBag(
                        cardGroupId = modal.cardGroupId,
                    )
                    is QuickSearchModalState.AddToDurBag -> modal.sessionId to SearchPurpose.AddToScannedBag(
                        existingDrugs = modal.existingDrugs,
                    )
                    is QuickSearchModalState.ReplaceDurDrug -> modal.sessionId to SearchPurpose.ReplaceScannedDrug(
                        targetItemSeq = modal.targetItemSeq,
                    )
                }
                val searchStoreKey = "quick_search:$sessionId"
                val searchScopedOwner = remember(routeStores, searchStoreKey) {
                    routeStores.ownerFor(searchStoreKey)
                }
                DisposableEffect(routeStores, searchStoreKey, sessionId) {
                    onDispose {
                        if (latestQuickSearchSessionId != sessionId) {
                            routeStores.clearKey(searchStoreKey)
                        }
                    }
                }
                CompositionLocalProvider(LocalViewModelStoreOwner provides searchScopedOwner) {
                val searchVm: MedicineSearchViewModel = viewModel(key = searchStoreKey) {
                    appComponent.medicineSearchViewModelFactory(sessionId, purpose)
                }
                val searchState by searchVm.state.collectAsState()
                var handledCompletion by remember(sessionId) { mutableStateOf(false) }
                val completeModal: (DrugSelectionResult) -> Unit = { result ->
                    if (!handledCompletion) {
                        handledCompletion = true
                        when (result) {
                            is DrugSelectionResult.Added -> {
                                AnalyticsRegistry.current().logEvent("quick_add_drug_saved")
                                quickSearchModal = QuickSearchModalState.Hidden
                            }

                            is DrugSelectionResult.SelectedForScannedBag -> {
                                if (modal is QuickSearchModalState.AddToDurBag) {
                                    AnalyticsRegistry.current().logEvent("dur_drug_added")
                                    pendingDurDrugMutation = PendingDurDrugMutation.Add(drug = result.drug)
                                }
                                quickSearchModal = QuickSearchModalState.Hidden
                            }

                            is DrugSelectionResult.Replaced -> {
                                if (modal is QuickSearchModalState.ReplaceDurDrug &&
                                    result.targetItemSeq == modal.targetItemSeq
                                ) {
                                    AnalyticsRegistry.current().logEvent("dur_unverified_drug_replaced")
                                    pendingDurDrugMutation = PendingDurDrugMutation.Replace(
                                        targetItemSeq = result.targetItemSeq,
                                        replacement = result.drug,
                                    )
                                }
                                quickSearchModal = QuickSearchModalState.Hidden
                            }
                        }
                    }
                }
                backHandler(true) {
                    searchVm.onIntent(MedicineSearchIntent.Close)
                }
                LaunchedEffect(searchVm, modal, searchState.sessionId, searchState.selectionState) {
                    val completed = searchState.selectionState as? DrugSelectionState.Completed
                    if (searchState.sessionId == sessionId && completed != null) {
                        completeModal(completed.result)
                    }
                }
                LaunchedEffect(searchVm, modal) {
                    searchVm.effect.collect { eff ->
                        if (eff.sessionId != sessionId) return@collect
                        when (eff) {
                            is MedicineSearchEffect.DrugAdded -> {
                                completeModal(DrugSelectionResult.Added(eff.drugName))
                            }

                            is MedicineSearchEffect.DrugSelectedForScannedBag -> {
                                completeModal(DrugSelectionResult.SelectedForScannedBag(drug = eff.drug))
                            }

                            is MedicineSearchEffect.DrugSelectedForReplace -> {
                                completeModal(
                                    DrugSelectionResult.Replaced(
                                        targetItemSeq = eff.targetItemSeq,
                                        drug = eff.drug,
                                    ),
                                )
                            }

                            is MedicineSearchEffect.Dismiss -> {
                                quickSearchModal = QuickSearchModalState.Hidden
                            }
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(YakColors.CardWhite)
                        .pointerInput(Unit) { detectTapGestures {} },
                ) {
                    if (searchState.sessionId == sessionId) {
                        MedicineSearchScreen(
                            state = searchState,
                            onIntent = searchVm::onIntent,
                        )
                    }
                }
                }
            }
        }
    }
}
