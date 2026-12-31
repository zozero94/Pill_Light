package zero.pilllight.shared

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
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
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakDurSignalIconBadge
import zero.pilllight.core.designsystem.YakSplashScreen
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.designsystem.YakTheme
import zero.pilllight.core.designsystem.yakBottomSystemBarInsets
import zero.pilllight.core.model.AlarmAlertLaunch
import zero.pilllight.core.model.AppThemeMode
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.DurSignal
import zero.pilllight.core.model.BagDrugRef
import zero.pilllight.core.model.BatteryOptimizationStatus
import zero.pilllight.core.model.CameraPermissionStatus
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.DEFAULT_APP_VERSION_NAME
import zero.pilllight.core.model.DeviceSettingsPermissions
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.EpochDay
import zero.pilllight.core.model.ExactAlarmPermissionStatus
import zero.pilllight.core.model.FolderId
import zero.pilllight.core.model.FullScreenIntentPermissionStatus
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.MonthlyCalendarLaunch
import zero.pilllight.core.model.PendingAlarmAlert
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.SystemSettingsDestination
import zero.pilllight.feature.alarmalert.AlarmAlertEffect
import zero.pilllight.feature.alarmalert.AlarmAlertScreen
import zero.pilllight.feature.alarmalert.AlarmAlertViewModel
import zero.pilllight.feature.camera.CameraEffect
import zero.pilllight.feature.camera.CameraIntent
import zero.pilllight.feature.camera.CameraScreen
import zero.pilllight.feature.camera.CameraViewModel
import zero.pilllight.feature.debug.DebugEffect
import zero.pilllight.feature.debug.DebugIntent
import zero.pilllight.feature.debug.DebugScreen
import zero.pilllight.feature.debug.DebugViewModel
import zero.pilllight.feature.durresult.DurResultEffect
import zero.pilllight.feature.durresult.DurResultIntent
import zero.pilllight.feature.durresult.DurResultScreen
import zero.pilllight.feature.durresult.DurResultViewModel
import zero.pilllight.feature.durresult.DurSheetState
import zero.pilllight.feature.home.HomeEffect
import zero.pilllight.feature.home.HomeScreen
import zero.pilllight.feature.home.HomeViewModel
import zero.pilllight.feature.home.MonthlyCalendarEffect
import zero.pilllight.feature.home.MonthlyCalendarScreen
import zero.pilllight.feature.home.MonthlyCalendarViewModel
import zero.pilllight.feature.medicinesearch.DrugSelectionResult
import zero.pilllight.feature.medicinesearch.DrugSelectionState
import zero.pilllight.feature.medicinesearch.MedicineSearchEffect
import zero.pilllight.feature.medicinesearch.MedicineSearchIntent
import zero.pilllight.feature.medicinesearch.MedicineSearchScreen
import zero.pilllight.feature.medicinesearch.MedicineSearchViewModel
import zero.pilllight.feature.medicinesearch.SearchPurpose
import zero.pilllight.feature.mybags.BagDetailEffect
import zero.pilllight.feature.mybags.BagDetailIntent
import zero.pilllight.feature.mybags.BagDetailScreen
import zero.pilllight.feature.mybags.BagDetailSheetState
import zero.pilllight.feature.mybags.BagDetailViewModel
import zero.pilllight.feature.mybags.MyBagsEffect
import zero.pilllight.feature.mybags.MyBagsIntent
import zero.pilllight.feature.mybags.MyBagsScreen
import zero.pilllight.feature.mybags.MyBagsSheetState
import zero.pilllight.feature.mybags.MyBagsViewModel
import zero.pilllight.feature.onboarding.OnboardingEffect
import zero.pilllight.feature.onboarding.OnboardingIntent
import zero.pilllight.feature.onboarding.OnboardingScreen
import zero.pilllight.feature.onboarding.OnboardingViewModel
import zero.pilllight.feature.settings.SettingsDialogState
import zero.pilllight.feature.settings.SettingsEffect
import zero.pilllight.feature.settings.SettingsIntent
import zero.pilllight.feature.settings.SettingsScreen
import zero.pilllight.feature.settings.SettingsSheetState
import zero.pilllight.feature.settings.SettingsViewModel
import zero.pilllight.shared.bridge.AnalyticsRegistry
import zero.pilllight.shared.bridge.BannerAdSlotRegistry
import zero.pilllight.shared.bridge.NativeAdPlacement
import zero.pilllight.shared.bridge.CameraPreviewRegistry
import zero.pilllight.shared.di.AppComponent

internal data class AppToastMessage(
    val id: Long,
    val message: String,
    val severity: DurSignal? = null,
)

internal data class ToastBannerDisplay(
    val message: String,
    val severity: DurSignal?,
    val showAlertIcon: Boolean,
)

internal fun resolveToastBannerDisplay(
    active: AppToastMessage?,
    retained: AppToastMessage?,
): ToastBannerDisplay {
    val displayed = active ?: retained
    val severity = displayed?.severity
    val showAlertIcon = severity in listOf(DurSignal.DANGER, DurSignal.WARN)
    return ToastBannerDisplay(
        message = displayed?.message.orEmpty(),
        severity = severity,
        showAlertIcon = showAlertIcon,
    )
}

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
    DEBUG("debug"),
}

private enum class MainSubRoute {
    HOME,
    MONTHLY_CALENDAR,
    MY_BAGS,
    BAG_DETAIL,
    CAMERA,
    DUR_RESULT,
    SETTINGS,
    DEBUG,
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
    data class ReplaceDurDrug(
        val sessionId: Int,
        val targetItemSeq: ItemSeq,
        val existingDrugs: List<BagDrugRef> = emptyList(),
    ) : QuickSearchModalState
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
            is QuickSearchModalState.ReplaceDurDrug -> {
                val capped = state.existingDrugs.take(MAX_SAVED_DUR_BAG_DRUGS)
                buildList {
                    add("replace")
                    add(state.sessionId)
                    add(state.targetItemSeq.value.take(MAX_SAVED_ITEM_SEQ_LEN))
                    add(capped.size)
                    for (drug in capped) {
                        add(drug.itemSeq.value.take(MAX_SAVED_ITEM_SEQ_LEN))
                        add(drug.name.take(MAX_SAVED_DRUG_NAME_LEN))
                    }
                }
            }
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
                if (seq == null) {
                    QuickSearchModalState.Hidden
                } else if (saved.size == 3) {
                    // Backward compatibility with legacy 3-element payload
                    QuickSearchModalState.ReplaceDurDrug(
                        sessionId = saved.getOrNull(1) as? Int ?: 0,
                        targetItemSeq = ItemSeq(seq.take(MAX_SAVED_ITEM_SEQ_LEN)),
                    )
                } else {
                    val sessionId = saved.getOrNull(1) as? Int
                    val pairCount = saved.getOrNull(3) as? Int
                    val headerSize = 4
                    val expectedSize = if (pairCount != null && pairCount in 0..MAX_SAVED_DUR_BAG_DRUGS) {
                        headerSize + pairCount * ADD_TO_DUR_PAIR_STRIDE
                    } else {
                        -1
                    }
                    if (sessionId == null || pairCount == null || saved.size != expectedSize) {
                        QuickSearchModalState.Hidden
                    } else {
                        val drugs = ArrayList<BagDrugRef>(pairCount)
                        var valid = true
                        for (i in 0 until pairCount) {
                            val base = headerSize + i * ADD_TO_DUR_PAIR_STRIDE
                            val itemSeq = saved.getOrNull(base) as? String
                            val name = saved.getOrNull(base + 1) as? String
                            if (itemSeq == null || name == null) {
                                valid = false
                                break
                            }
                            drugs.add(
                                BagDrugRef(
                                    itemSeq = ItemSeq(itemSeq.take(MAX_SAVED_ITEM_SEQ_LEN)),
                                    name = name.take(MAX_SAVED_DRUG_NAME_LEN),
                                ),
                            )
                        }
                        if (valid) {
                            QuickSearchModalState.ReplaceDurDrug(
                                sessionId = sessionId,
                                targetItemSeq = ItemSeq(seq.take(MAX_SAVED_ITEM_SEQ_LEN)),
                                existingDrugs = drugs,
                            )
                        } else {
                            QuickSearchModalState.Hidden
                        }
                    }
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

const val DEFAULT_PRIVACY_POLICY_URL: String = "https://zozero94.github.io/Pill_Light/privacy"

@Composable
fun PillLightApp(
    appComponent: AppComponent,
    initialCameraGranted: Boolean = false,
    cameraSettingsStatus: CameraPermissionStatus = CameraPermissionStatus.NotApplicable,
    initialNotificationGranted: Boolean = false,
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

    LaunchedEffect(initialCameraGranted) {
        if (initialCameraGranted) {
            cameraPermissionFlowName = InAppCameraPermissionFlow.IDLE.name
        }
    }

    LaunchedEffect(initialNotificationGranted) {
        onboardingVm.onIntent(
            OnboardingIntent.SyncInitialPermissions(
                notificationGranted = initialNotificationGranted,
            ),
        )
    }

    LaunchedEffect(notificationPermissionResultSeq) {
        if (notificationPermissionResultSeq > 0) {
            AnalyticsRegistry.current().logEvent(
                name = "permission_result",
                params = mapOf("notification_granted" to initialNotificationGranted),
            )
            onboardingVm.onIntent(
                OnboardingIntent.OnPermissionsResult(
                    notificationGranted = initialNotificationGranted,
                ),
            )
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
        Crossfade(
            targetState = currentRoute,
            label = "root_route_crossfade",
            modifier = if (isQuickSearchOpen || pendingAlarmSlot != null) {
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
                                    latestStartBagScan(MainSubRoute.HOME, null)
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
                                    latestStartBagScan(MainSubRoute.MY_BAGS, null)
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

                                is MyBagsEffect.ShowToast -> showAppToast(eff.message, null)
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
                                if (detailState.isMutating) return@backHandler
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
                                        is BagDetailEffect.ShowToast -> showAppToast(eff.message, null)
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
                    val cameraVm: CameraViewModel = viewModel(key = cameraStoreKey) {
                        val initialError = fallbackCameraInitialError
                        fallbackCameraInitialError = null
                        appComponent.cameraViewModelFactory(initialError)
                    }
                    val cameraState by cameraVm.state.collectAsState()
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

                    LaunchedEffect(sessionAtEntry) {
                        if (!initialCameraGranted && fallbackAutoPromptedSessionId != sessionAtEntry) {
                            fallbackAutoPromptedSessionId = sessionAtEntry
                            if (cameraSettingsStatus == CameraPermissionStatus.Denied ||
                                cameraPermissionFlow == InAppCameraPermissionFlow.DENIED_REQUIRES_SETTINGS
                            ) {
                                cameraPermissionFlowName = InAppCameraPermissionFlow.DENIED_REQUIRES_SETTINGS.name
                            } else {
                                val requester = currentOnRequestCameraPermission
                                if (requester != null) {
                                    cameraPermissionFlowName = InAppCameraPermissionFlow.AWAITING_SYSTEM_RESULT.name
                                    requester()
                                }
                            }
                        }
                    }

                    backHandler(route == currentRoute) {
                        cameraVm.onIntent(CameraIntent.Close)
                    }

                    LaunchedEffect(initialCameraGranted, cameraPermissionFlow, cameraSettingsStatus) {
                        cameraVm.onIntent(
                            CameraIntent.SyncCameraPermission(
                                granted = initialCameraGranted,
                                requiresSettingsRedirect = cameraSettingsStatus == CameraPermissionStatus.Denied ||
                                    cameraPermissionFlow == InAppCameraPermissionFlow.DENIED_REQUIRES_SETTINGS,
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
                                    scanSessionId += 1
                                    mainSubRouteName = MainSubRoute.DUR_RESULT.name
                                }

                                CameraEffect.LaunchGalleryPicker -> {
                                    AnalyticsRegistry.current().logEvent("camera_gallery_opened")
                                    launchGallery()
                                }

                                CameraEffect.RequestCameraPermission -> {
                                    AnalyticsRegistry.current().logEvent("camera_permission_requested")
                                    val liveFlow = latestCameraPermissionFlow
                                    if (liveFlow == InAppCameraPermissionFlow.AWAITING_SYSTEM_RESULT) {
                                        return@collect
                                    }
                                    val requester = currentOnRequestCameraPermission
                                    val shouldOpenSettings =
                                        latestCameraSettingsStatus == CameraPermissionStatus.Denied ||
                                            liveFlow == InAppCameraPermissionFlow.DENIED_REQUIRES_SETTINGS ||
                                            requester == null
                                    if (shouldOpenSettings) {
                                        AnalyticsRegistry.current().logEvent(
                                            name = "permission_settings_opened",
                                            params = mapOf("target" to "camera_settings"),
                                        )
                                        openSystemSettings(SystemSettingsDestination.APP_DETAILS_SETTINGS)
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
                        if (durState.isRegisteringAlarms) return@backHandler
                        when (durState.sheetState) {
                            DurSheetState.CustomSchedule ->
                                durVm.onIntent(DurResultIntent.DismissCustomScheduleSheet)
                            DurSheetState.MixedDosageGuideDialog ->
                                durVm.onIntent(DurResultIntent.DismissMixedDosageGuide)
                            DurSheetState.CapturedBagPreview ->
                                durVm.onIntent(DurResultIntent.DismissCapturedBagPreview)
                            DurSheetState.ConfirmIncludeConflictDialog ->
                                durVm.onIntent(DurResultIntent.DismissIncludeConflictDialog)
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
                                        params = mapOf(
                                            "total_doses" to eff.totalDoses,
                                            "included_conflicting" to eff.includedConflicting,
                                        ),
                                    )
                                    mainSubRouteName = MainSubRoute.HOME.name
                                }

                                is DurResultEffect.NavigateBackToCamera -> {
                                    val backgroundRoute = if (eff.leaveCurrentResult) {
                                        latestCameraReturnRoute
                                    } else {
                                        null
                                    }
                                    latestStartBagScan(latestCameraReturnRoute, backgroundRoute)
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
                                            existingDrugs = eff.existingDrugs,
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
                            cameraSettingsStatus,
                            batteryOptimizationStatus,
                            exactAlarmStatus,
                            fullScreenIntentStatus,
                            supportsSystemRingtonePicker,
                            supportsFullScreenAlarm,
                            supportsSilentModeBypass,
                            supportsVibrateToggle,
                            supportsLockScreenDrugPrivacyToggle,
                            appVersionName,
                            privacyPolicyUrl,
                        ) {
                            settingsVm.onIntent(
                                SettingsIntent.SyncPlatformEnvironment(
                                    permissions = DeviceSettingsPermissions(
                                        notificationGranted = initialNotificationGranted,
                                        cameraPermission = cameraSettingsStatus,
                                        batteryOptimization = batteryOptimizationStatus,
                                        exactAlarm = exactAlarmStatus,
                                        fullScreenIntent = fullScreenIntentStatus,
                                        supportsSystemRingtonePicker = supportsSystemRingtonePicker,
                                        supportsFullScreenAlarm = supportsFullScreenAlarm,
                                        supportsSilentModeBypass = supportsSilentModeBypass,
                                        supportsVibrateToggle = supportsVibrateToggle,
                                        supportsLockScreenDrugPrivacyToggle = supportsLockScreenDrugPrivacyToggle,
                                    ),
                                    appVersionName = appVersionName,
                                    privacyPolicyUrl = privacyPolicyUrl,
                                    isDebugBuild = isDebugBuild,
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
                                    settingsVm.onIntent(SettingsIntent.NavigateBack)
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
                                        AnalyticsRegistry.current().logEvent(
                                            name = "permission_settings_opened",
                                            params = mapOf("target" to eff.destination.name.lowercase()),
                                        )
                                        openSystemSettings(eff.destination)
                                    }
                                    SettingsEffect.RequestCameraPermission -> {
                                        AnalyticsRegistry.current().logEvent("settings_camera_permission_requested")
                                        currentOnRequestCameraPermission?.invoke()
                                    }
                                    is SettingsEffect.LaunchDeviceRingtonePicker -> {
                                        currentOnLaunchDeviceRingtonePicker?.invoke(eff.currentUri) { uri, title ->
                                            settingsVm.onIntent(
                                                SettingsIntent.OnDeviceRingtonePicked(
                                                    uri = uri,
                                                    displayName = title,
                                                ),
                                            )
                                        }
                                    }
                                    is SettingsEffect.OpenExternalUrl -> {
                                        currentOnOpenExternalUrl?.invoke(eff.url)
                                    }
                                    SettingsEffect.OpenDebugScreen -> {
                                        if (isDebugBuild) {
                                            mainSubRouteName = MainSubRoute.DEBUG.name
                                        }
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

                AppRootRoute.DEBUG -> {
                    if (!isDebugBuild) {
                        LaunchedEffect(Unit) {
                            mainSubRouteName = MainSubRoute.HOME.name
                        }
                    } else {
                        val debugStoreKey = "debug"
                        val debugScopedOwner = remember(routeStores, debugStoreKey) {
                            routeStores.ownerFor(debugStoreKey)
                        }
                        DisposableEffect(routeStores, debugStoreKey) {
                            onDispose {
                                if (latestCurrentRoute != AppRootRoute.DEBUG) {
                                    routeStores.clearKey(debugStoreKey)
                                }
                            }
                        }
                        CompositionLocalProvider(LocalViewModelStoreOwner provides debugScopedOwner) {
                            val debugVm: DebugViewModel = viewModel(key = debugStoreKey) {
                                appComponent.debugViewModelFactory()
                            }
                            val debugState by debugVm.state.collectAsState()

                            LaunchedEffect(
                                debugVm,
                                initialNotificationGranted,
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
                                debugVm.onIntent(
                                    DebugIntent.SyncPlatformPermissions(
                                        permissions = DeviceSettingsPermissions(
                                            notificationGranted = initialNotificationGranted,
                                            cameraPermission = cameraSettingsStatus,
                                            batteryOptimization = batteryOptimizationStatus,
                                            exactAlarm = exactAlarmStatus,
                                            fullScreenIntent = fullScreenIntentStatus,
                                            supportsSystemRingtonePicker = supportsSystemRingtonePicker,
                                            supportsFullScreenAlarm = supportsFullScreenAlarm,
                                            supportsSilentModeBypass = supportsSilentModeBypass,
                                            supportsVibrateToggle = supportsVibrateToggle,
                                            supportsLockScreenDrugPrivacyToggle = supportsLockScreenDrugPrivacyToggle,
                                        ),
                                    ),
                                )
                            }

                            backHandler(route == currentRoute && !isQuickSearchOpen) {
                                if (latestCurrentRoute == AppRootRoute.DEBUG) {
                                    mainSubRouteName = MainSubRoute.SETTINGS.name
                                }
                            }

                            LaunchedEffect(debugVm) {
                                debugVm.effect.collect { eff ->
                                    when (eff) {
                                        DebugEffect.NavigateBack -> {
                                            if (latestCurrentRoute == AppRootRoute.DEBUG) {
                                                mainSubRouteName = MainSubRoute.SETTINGS.name
                                            }
                                        }
                                        DebugEffect.NavigateToDurPreview -> {
                                            quickSearchModal = QuickSearchModalState.Hidden
                                            scanSessionId += 1
                                            mainSubRouteName = MainSubRoute.DUR_RESULT.name
                                        }
                                        DebugEffect.ReplaySplash -> {
                                            onboardingVm.onIntent(OnboardingIntent.DebugReplaySplash)
                                        }
                                        DebugEffect.ReplayOnboarding -> {
                                            onboardingVm.onIntent(OnboardingIntent.DebugReplayOnboarding)
                                        }
                                        is DebugEffect.OpenSystemSettings -> {
                                            openSystemSettings(eff.destination)
                                        }
                                        DebugEffect.RequestCameraPermission -> {
                                            currentOnRequestCameraPermission?.invoke()
                                        }
                                    }
                                }
                            }

                            DebugScreen(
                                state = debugState,
                                onIntent = debugVm::onIntent,
                            )
                        }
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
                        existingDrugs = modal.existingDrugs,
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
                                val durAlertSummary = result.durAlertSummary
                                if (durAlertSummary != null) {
                                    showAppToast(durAlertSummary, result.durSignal)
                                }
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
                                completeModal(
                                    DrugSelectionResult.Added(
                                        drugName = eff.drugName,
                                        durSignal = eff.durSignal,
                                        durAlertSummary = eff.durAlertSummary,
                                    ),
                                )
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

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            AnimatedVisibility(
                visible = activeToast != null,
                enter = fadeIn(animationSpec = tween(180)) + slideInVertically(animationSpec = tween(220)) { it / 2 },
                exit = fadeOut(animationSpec = tween(180)),
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .windowInsetsPadding(yakBottomSystemBarInsets(excludeIme = false))
                    .padding(start = 20.dp, end = 20.dp, bottom = 92.dp),
            ) {
                val display = resolveToastBannerDisplay(
                    active = activeToast,
                    retained = retainedToast,
                )
                val toastSeverity = display.severity
                val toastBg = when (toastSeverity) {
                    DurSignal.DANGER -> YakColors.DangerRedTint
                    DurSignal.WARN -> YakColors.WarnYellowTint
                    else -> YakColors.TrafficHousing
                }
                val toastBorder = when (toastSeverity) {
                    DurSignal.DANGER -> YakColors.OnDangerRedTint.copy(alpha = 0.25f)
                    DurSignal.WARN -> YakColors.OnWarnYellowTint.copy(alpha = 0.25f)
                    else -> YakColors.TrafficHousingBorder
                }
                val toastInk = when (toastSeverity) {
                    DurSignal.DANGER -> YakColors.OnDangerRedTint
                    DurSignal.WARN -> YakColors.OnWarnYellowTint
                    else -> Color.White
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(toastBg)
                        .border(1.dp, toastBorder, RoundedCornerShape(14.dp))
                        .clickable { activeToast = null }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                        .testTag(YakTestTags.APP_TOAST_BANNER),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (toastSeverity != null && display.showAlertIcon) {
                            YakDurSignalIconBadge(
                                severity = toastSeverity,
                                size = 20.dp,
                            )
                        }
                        Text(
                            text = display.message,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = toastInk,
                            textAlign = if (display.showAlertIcon) TextAlign.Start else TextAlign.Center,
                        )
                    }
                }
            }
        }

        if (pendingAlarmSlot != null) {
            val alertStoreKey = "pending_alarm_${pendingAlarmSlot.scheduledAt.value}_${pendingAlarmSlot.isSnoozeTrigger}"
            val alertScopedOwner = remember(routeStores, alertStoreKey) {
                routeStores.ownerFor(alertStoreKey)
            }
            DisposableEffect(routeStores, alertStoreKey) {
                onDispose {
                    val active = latestPendingAlarmSlot
                    val activeKey = if (active != null) {
                        "pending_alarm_${active.scheduledAt.value}_${active.isSnoozeTrigger}"
                    } else {
                        null
                    }
                    if (activeKey != alertStoreKey) {
                        routeStores.clearKey(alertStoreKey)
                    }
                }
            }
            CompositionLocalProvider(LocalViewModelStoreOwner provides alertScopedOwner) {
                val alertVm: AlarmAlertViewModel = viewModel(key = alertStoreKey) {
                    appComponent.alarmAlertViewModelFactory(
                        AlarmAlertLaunch(
                            scheduledAt = pendingAlarmSlot.scheduledAt,
                            isSnoozeTrigger = pendingAlarmSlot.isSnoozeTrigger,
                            isLockedDevice = false,
                        ),
                    )
                }
                val alertState by alertVm.state.collectAsState()
                LaunchedEffect(alertVm) {
                    alertVm.effect.collect { eff ->
                        when (eff) {
                            AlarmAlertEffect.StopRinging,
                            AlarmAlertEffect.RequestUnlockToRevealDrugs,
                            -> Unit
                            AlarmAlertEffect.CloseScreen -> currentOnConsumePendingAlarmSlot?.invoke()
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(YakColors.CanvasBg)
                        .pointerInput(Unit) { detectTapGestures {} },
                ) {
                    AlarmAlertScreen(
                        state = alertState,
                        onIntent = alertVm::onIntent,
                    )
                }
            }
        }
    }
}
