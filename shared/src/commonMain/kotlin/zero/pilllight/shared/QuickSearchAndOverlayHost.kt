package zero.pilllight.shared

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakDurSignalIconBadge
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.designsystem.yakBottomSystemBarInsets
import zero.pilllight.core.model.DeviceSettingsPermissions
import zero.pilllight.core.model.DurSignal
import zero.pilllight.core.model.PendingAlarmAlert
import zero.pilllight.core.model.SystemSettingsDestination
import zero.pilllight.feature.debug.DebugEffect
import zero.pilllight.feature.debug.DebugIntent
import zero.pilllight.feature.debug.DebugScreen
import zero.pilllight.feature.debug.DebugViewModel
import zero.pilllight.feature.medicinesearch.DrugSelectionResult
import zero.pilllight.feature.medicinesearch.DrugSelectionState
import zero.pilllight.feature.medicinesearch.MedicineSearchEffect
import zero.pilllight.feature.medicinesearch.MedicineSearchIntent
import zero.pilllight.feature.medicinesearch.MedicineSearchScreen
import zero.pilllight.feature.medicinesearch.MedicineSearchViewModel
import zero.pilllight.feature.medicinesearch.SearchPurpose
import zero.pilllight.feature.onboarding.OnboardingIntent
import zero.pilllight.feature.onboarding.OnboardingViewModel
import zero.pilllight.feature.settings.SettingsDialogState
import zero.pilllight.feature.settings.SettingsEffect
import zero.pilllight.feature.settings.SettingsIntent
import zero.pilllight.feature.settings.SettingsScreen
import zero.pilllight.feature.settings.SettingsSection
import zero.pilllight.feature.settings.SettingsSheetState
import zero.pilllight.feature.settings.SettingsViewModel
import zero.pilllight.shared.bridge.AnalyticsRegistry
import zero.pilllight.shared.di.AppComponent

@Composable
internal fun SettingsRouteHost(
    appComponent: AppComponent,
    routeStores: RouteViewModelStoreHolder,
    permissions: DeviceSettingsPermissions,
    appVersionName: String,
    privacyPolicyUrl: String,
    isDebugBuild: Boolean,
    isCurrentRouteActive: Boolean,
    isUnderlay: Boolean = false,
    latestCurrentRoute: () -> AppRootRoute,
    openSystemSettings: (SystemSettingsDestination) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onLaunchDeviceRingtonePicker: (currentUri: String?, onPicked: (String, String) -> Unit) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    backHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit,
    onNavigateBack: () -> Unit,
    onOpenDebugScreen: () -> Unit,
    onSwipeBackBlockedChanged: (Boolean) -> Unit = {},
) {
    val settingsStoreKey = "settings"
    val settingsScopedOwner = remember(routeStores, settingsStoreKey) {
        routeStores.ownerFor(settingsStoreKey)
    }
    DisposableEffect(routeStores, settingsStoreKey) {
        onDispose {
            if (latestCurrentRoute() != AppRootRoute.SETTINGS) {
                routeStores.clearKey(settingsStoreKey)
            }
        }
    }
    CompositionLocalProvider(LocalViewModelStoreOwner provides settingsScopedOwner) {
        val settingsVm: SettingsViewModel = viewModel(key = settingsStoreKey) {
            appComponent.settingsViewModelFactory()
        }
        val settingsState by settingsVm.state.collectAsState()

        LaunchedEffect(settingsVm, permissions, appVersionName, privacyPolicyUrl, isDebugBuild) {
            settingsVm.onIntent(
                SettingsIntent.SyncPlatformEnvironment(
                    permissions = permissions,
                    appVersionName = appVersionName,
                    privacyPolicyUrl = privacyPolicyUrl,
                    isDebugBuild = isDebugBuild,
                ),
            )
        }

        if (!isUnderlay) {
            val isSwipeBlocked = settingsState.currentSection != SettingsSection.Root ||
                settingsState.dialogState !is SettingsDialogState.Hidden ||
                settingsState.sheetState !is SettingsSheetState.Hidden ||
                settingsState.isResetting
            LaunchedEffect(isSwipeBlocked, isCurrentRouteActive) {
                if (isCurrentRouteActive) {
                    onSwipeBackBlockedChanged(isSwipeBlocked)
                }
            }

            backHandler(isCurrentRouteActive) {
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
                            if (latestCurrentRoute() == AppRootRoute.SETTINGS) {
                                onNavigateBack()
                            }
                        }
                        is SettingsEffect.OpenSystemSettings -> {
                            AnalyticsRegistry.current().logEvent(
                                name = "permission_settings_opened",
                                params = mapOf("target" to eff.destination.name.lowercase()),
                            )
                            openSystemSettings(eff.destination)
                        }
                        SettingsEffect.RequestNotificationPermission -> {
                            AnalyticsRegistry.current().logEvent("settings_notification_permission_requested")
                            onRequestNotificationPermission()
                        }
                        SettingsEffect.RequestCameraPermission -> {
                            AnalyticsRegistry.current().logEvent("settings_camera_permission_requested")
                            onRequestCameraPermission()
                        }
                        is SettingsEffect.LaunchDeviceRingtonePicker -> {
                            onLaunchDeviceRingtonePicker(eff.currentUri) { uri, title ->
                                settingsVm.onIntent(
                                    SettingsIntent.OnDeviceRingtonePicked(
                                        uri = uri,
                                        displayName = title,
                                    ),
                                )
                            }
                        }
                        is SettingsEffect.OpenExternalUrl -> {
                            onOpenExternalUrl(eff.url)
                        }
                        SettingsEffect.OpenDebugScreen -> {
                            if (isDebugBuild) {
                                onOpenDebugScreen()
                            }
                        }
                    }
                }
            }
        }

        SettingsScreen(
            state = settingsState,
            onIntent = if (isUnderlay) ({}) else settingsVm::onIntent,
        )
    }
}

@Composable
internal fun DebugRouteHost(
    appComponent: AppComponent,
    routeStores: RouteViewModelStoreHolder,
    onboardingVm: OnboardingViewModel,
    permissions: DeviceSettingsPermissions,
    isDebugBuild: Boolean,
    isCurrentRouteActive: Boolean,
    latestCurrentRoute: () -> AppRootRoute,
    openSystemSettings: (SystemSettingsDestination) -> Unit,
    onRequestCameraPermission: () -> Unit,
    backHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit,
    onNavigateHome: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToDurPreview: () -> Unit,
) {
    if (!isDebugBuild) {
        LaunchedEffect(Unit) {
            onNavigateHome()
        }
    } else {
        val debugStoreKey = "debug"
        val debugScopedOwner = remember(routeStores, debugStoreKey) {
            routeStores.ownerFor(debugStoreKey)
        }
        DisposableEffect(routeStores, debugStoreKey) {
            onDispose {
                if (latestCurrentRoute() != AppRootRoute.DEBUG) {
                    routeStores.clearKey(debugStoreKey)
                }
            }
        }
        CompositionLocalProvider(LocalViewModelStoreOwner provides debugScopedOwner) {
            val debugVm: DebugViewModel = viewModel(key = debugStoreKey) {
                appComponent.debugViewModelFactory()
            }
            val debugState by debugVm.state.collectAsState()

            LaunchedEffect(debugVm, permissions) {
                debugVm.onIntent(DebugIntent.SyncPlatformPermissions(permissions = permissions))
            }

            backHandler(isCurrentRouteActive) {
                if (latestCurrentRoute() == AppRootRoute.DEBUG) {
                    onNavigateToSettings()
                }
            }

            LaunchedEffect(debugVm) {
                debugVm.effect.collect { eff ->
                    when (eff) {
                        DebugEffect.NavigateBack -> {
                            if (latestCurrentRoute() == AppRootRoute.DEBUG) {
                                onNavigateToSettings()
                            }
                        }
                        DebugEffect.NavigateToDurPreview -> {
                            onNavigateToDurPreview()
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
                            onRequestCameraPermission()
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

@Composable
internal fun QuickSearchModalHost(
    appComponent: AppComponent,
    routeStores: RouteViewModelStoreHolder,
    modal: QuickSearchModalState,
    latestQuickSearchSessionId: () -> Int?,
    backHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit,
    onShowToast: (String, DurSignal?) -> Unit,
    onSetPendingDurMutation: (PendingDurDrugMutation) -> Unit,
    onEnsureNotificationPermission: () -> Unit,
    onDismiss: () -> Unit,
    enableIosInteractiveSwipeBack: Boolean = false,
) {
    val (sessionId, purpose) = when (modal) {
        QuickSearchModalState.Hidden -> return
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
            if (latestQuickSearchSessionId() != sessionId) {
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
                            onShowToast(durAlertSummary, result.durSignal)
                        }
                        onDismiss()
                        if (result.scheduledAlarm) {
                            onEnsureNotificationPermission()
                        }
                    }

                    is DrugSelectionResult.SelectedForScannedBag -> {
                        if (modal is QuickSearchModalState.AddToDurBag) {
                            AnalyticsRegistry.current().logEvent("dur_drug_added")
                            onSetPendingDurMutation(PendingDurDrugMutation.Add(drug = result.drug))
                        }
                        onDismiss()
                    }

                    is DrugSelectionResult.Replaced -> {
                        if (modal is QuickSearchModalState.ReplaceDurDrug &&
                            result.targetItemSeq == modal.targetItemSeq
                        ) {
                            AnalyticsRegistry.current().logEvent("dur_unverified_drug_replaced")
                            onSetPendingDurMutation(
                                PendingDurDrugMutation.Replace(
                                    targetItemSeq = result.targetItemSeq,
                                    replacement = result.drug,
                                ),
                            )
                        }
                        onDismiss()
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
                                scheduledAlarm = eff.scheduledAlarm,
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
                        onDismiss()
                    }
                }
            }
        }
        val modalContent: @Composable () -> Unit = {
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
        if (enableIosInteractiveSwipeBack) {
            IosSwipeBackOverlayBox(
                sessionKey = sessionId,
                enabled = searchState.selectionState is DrugSelectionState.Idle &&
                    !searchState.isManualAddSheetOpen &&
                    !handledCompletion,
                onCommitDismiss = { searchVm.onIntent(MedicineSearchIntent.Close) },
                content = modalContent,
            )
        } else {
            modalContent()
        }
    }
}

@Composable
internal fun AppToastOverlay(
    activeToast: AppToastMessage?,
    retainedToast: AppToastMessage?,
    onDismiss: () -> Unit,
) {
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
                    .clickable(onClick = onDismiss)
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
}

@Composable
internal fun AlarmNotificationPermissionDialog(
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        backgroundColor = YakColors.CardWhite,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.testTag(YakTestTags.ALARM_NOTIFICATION_PERMISSION_DIALOG),
        title = {
            Text(
                text = "복약 알림 권한이 꺼져 있어요",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.TextPrimary,
            )
        },
        text = {
            Text(
                text = "복약 일정은 저장됐지만 알림 권한이 꺼져 있어 제시간에 알람이 울리지 않아요. 설정에서 알림을 켜면 예약된 복약 알람을 바로 받을 수 있어요.",
                fontSize = 14.sp,
                color = YakColors.TextSecondary,
                lineHeight = 20.sp,
                modifier = Modifier
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            Button(
                onClick = onOpenSettings,
                shape = RoundedCornerShape(16.dp),
                elevation = ButtonDefaults.elevation(0.dp, 0.dp),
                colors = ButtonDefaults.buttonColors(
                    backgroundColor = YakColors.SafeGreen,
                    contentColor = Color.White,
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(YakTestTags.ALARM_NOTIFICATION_PERMISSION_SETTINGS_BTN),
            ) {
                Text("알림 설정 열기", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(YakTestTags.ALARM_NOTIFICATION_PERMISSION_DISMISS_BTN),
            ) {
                Text("나중에", color = YakColors.TextSecondary, fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

@Composable
internal fun PillLightAppOverlays(
    appComponent: AppComponent,
    routeStores: RouteViewModelStoreHolder,
    quickSearchModal: QuickSearchModalState,
    latestQuickSearchSessionId: () -> Int?,
    backHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit,
    onShowToast: (String, DurSignal?) -> Unit,
    onSetPendingDurMutation: (PendingDurDrugMutation) -> Unit,
    onEnsureNotificationPermission: () -> Unit,
    onDismissQuickSearch: () -> Unit,
    enableIosInteractiveSwipeBack: Boolean,
    showNotificationPermissionDialog: Boolean,
    onOpenNotificationSettingsFromDialog: () -> Unit,
    onDismissNotificationSettingsDialog: () -> Unit,
    activeToast: AppToastMessage?,
    retainedToast: AppToastMessage?,
    onDismissToast: () -> Unit,
    pendingAlarmSlot: PendingAlarmAlert?,
    latestPendingAlarmSlot: () -> PendingAlarmAlert?,
    onConsumePendingAlarmSlot: () -> Unit,
) {
    if (quickSearchModal !is QuickSearchModalState.Hidden) {
        QuickSearchModalHost(
            appComponent = appComponent,
            routeStores = routeStores,
            modal = quickSearchModal,
            latestQuickSearchSessionId = latestQuickSearchSessionId,
            backHandler = backHandler,
            onShowToast = onShowToast,
            onSetPendingDurMutation = onSetPendingDurMutation,
            onEnsureNotificationPermission = onEnsureNotificationPermission,
            onDismiss = onDismissQuickSearch,
            enableIosInteractiveSwipeBack = enableIosInteractiveSwipeBack,
        )
    }

    if (showNotificationPermissionDialog) {
        AlarmNotificationPermissionDialog(
            onOpenSettings = onOpenNotificationSettingsFromDialog,
            onDismiss = onDismissNotificationSettingsDialog,
        )
    }

    AppToastOverlay(
        activeToast = activeToast,
        retainedToast = retainedToast,
        onDismiss = onDismissToast,
    )

    if (pendingAlarmSlot != null) {
        AlarmAlertOverlayHost(
            appComponent = appComponent,
            routeStores = routeStores,
            pendingAlarmSlot = pendingAlarmSlot,
            latestPendingAlarmSlot = latestPendingAlarmSlot,
            onConsumePendingAlarmSlot = onConsumePendingAlarmSlot,
        )
    }
}
