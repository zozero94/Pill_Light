package zero.pilllight.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.model.AlarmAlertLaunch
import zero.pilllight.core.model.BagDrugRef
import zero.pilllight.core.model.CameraPermissionStatus
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.PendingAlarmAlert
import zero.pilllight.core.model.SystemSettingsDestination
import zero.pilllight.feature.alarmalert.AlarmAlertEffect
import zero.pilllight.feature.alarmalert.AlarmAlertScreen
import zero.pilllight.feature.alarmalert.AlarmAlertViewModel
import zero.pilllight.feature.camera.CameraEffect
import zero.pilllight.feature.camera.CameraIntent
import zero.pilllight.feature.camera.CameraScreen
import zero.pilllight.feature.camera.CameraViewModel
import zero.pilllight.feature.durresult.DurResultEffect
import zero.pilllight.feature.durresult.DurResultIntent
import zero.pilllight.feature.durresult.DurResultScreen
import zero.pilllight.feature.durresult.DurResultViewModel
import zero.pilllight.feature.durresult.DurSheetState
import zero.pilllight.shared.bridge.AnalyticsRegistry
import zero.pilllight.shared.bridge.CameraPreviewProvider
import zero.pilllight.shared.di.AppComponent

@Composable
internal fun CameraRouteHost(
    appComponent: AppComponent,
    routeStores: RouteViewModelStoreHolder,
    cameraProvider: CameraPreviewProvider,
    sessionAtEntry: Int,
    initialCameraGranted: Boolean,
    cameraSettingsStatus: CameraPermissionStatus,
    cameraPermissionFlow: InAppCameraPermissionFlow,
    fallbackAutoPromptedSessionId: Int,
    isCurrentRouteActive: Boolean,
    consumeFallbackInitialError: () -> String?,
    onSetFallbackAutoPromptedSessionId: (Int) -> Unit,
    onSetCameraPermissionFlow: (InAppCameraPermissionFlow) -> Unit,
    latestCurrentRoute: () -> AppRootRoute,
    latestScanSessionId: () -> Int,
    latestCameraSettingsStatus: () -> CameraPermissionStatus,
    latestCameraPermissionFlow: () -> InAppCameraPermissionFlow,
    requestCameraPermission: () -> (() -> Unit)?,
    openSystemSettings: (SystemSettingsDestination) -> Unit,
    backHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit,
    onNavigateBack: () -> Unit,
    onCapturedBytes: (ByteArray?) -> Unit,
) {
    val cameraStoreKey = "camera:$sessionAtEntry"
    val cameraScopedOwner = remember(routeStores, cameraStoreKey) {
        routeStores.ownerFor(cameraStoreKey)
    }
    DisposableEffect(routeStores, cameraStoreKey, sessionAtEntry) {
        onDispose {
            if (latestCurrentRoute() != AppRootRoute.CAMERA || latestScanSessionId() != sessionAtEntry) {
                routeStores.clearKey(cameraStoreKey)
            }
        }
    }
    CompositionLocalProvider(LocalViewModelStoreOwner provides cameraScopedOwner) {
        val cameraVm: CameraViewModel = viewModel(key = cameraStoreKey) {
            appComponent.cameraViewModelFactory(consumeFallbackInitialError())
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
                onSetFallbackAutoPromptedSessionId(sessionAtEntry)
                if (cameraSettingsStatus == CameraPermissionStatus.Denied ||
                    cameraPermissionFlow == InAppCameraPermissionFlow.DENIED_REQUIRES_SETTINGS
                ) {
                    onSetCameraPermissionFlow(InAppCameraPermissionFlow.DENIED_REQUIRES_SETTINGS)
                } else {
                    val requester = requestCameraPermission()
                    if (requester != null) {
                        onSetCameraPermissionFlow(InAppCameraPermissionFlow.AWAITING_SYSTEM_RESULT)
                        requester()
                    }
                }
            }
        }

        backHandler(isCurrentRouteActive) {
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
                        onNavigateBack()
                    }

                    is CameraEffect.NavigateToDurResult -> {
                        AnalyticsRegistry.current().logEvent("camera_capture_success")
                        onCapturedBytes(eff.capturedImageBytes)
                    }

                    CameraEffect.LaunchGalleryPicker -> {
                        AnalyticsRegistry.current().logEvent("camera_gallery_opened")
                        launchGallery()
                    }

                    CameraEffect.RequestCameraPermission -> {
                        AnalyticsRegistry.current().logEvent("camera_permission_requested")
                        val liveFlow = latestCameraPermissionFlow()
                        if (liveFlow == InAppCameraPermissionFlow.AWAITING_SYSTEM_RESULT) {
                            return@collect
                        }
                        val requester = requestCameraPermission()
                        val shouldOpenSettings =
                            latestCameraSettingsStatus() == CameraPermissionStatus.Denied ||
                                liveFlow == InAppCameraPermissionFlow.DENIED_REQUIRES_SETTINGS ||
                                requester == null
                        if (shouldOpenSettings) {
                            AnalyticsRegistry.current().logEvent(
                                name = "permission_settings_opened",
                                params = mapOf("target" to "camera_settings"),
                            )
                            openSystemSettings(SystemSettingsDestination.APP_DETAILS_SETTINGS)
                        } else {
                            onSetCameraPermissionFlow(InAppCameraPermissionFlow.AWAITING_SYSTEM_RESULT)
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

@Composable
internal fun DurResultRouteHost(
    appComponent: AppComponent,
    routeStores: RouteViewModelStoreHolder,
    sessionAtEntry: Int,
    isCurrentRouteActive: Boolean,
    pendingDurDrugMutation: PendingDurDrugMutation,
    onConsumePendingDurMutation: () -> Unit,
    latestCurrentRoute: () -> AppRootRoute,
    latestScanSessionId: () -> Int,
    latestCameraReturnRoute: () -> MainSubRoute,
    latestStartBagScan: (MainSubRoute, MainSubRoute?) -> Unit,
    backHandler: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit,
    onNavigateHome: () -> Unit,
    onOpenAddDrugSearch: (List<BagDrugRef>) -> Unit,
    onOpenReplaceDrugSearch: (DrugSummary, List<BagDrugRef>) -> Unit,
    onClearDurQuickSearch: () -> Unit,
    onEnsureNotificationPermission: () -> Unit,
    onSwipeBackBlockedChanged: (Boolean) -> Unit = {},
) {
    val durStoreKey = "dur:$sessionAtEntry"
    val durScopedOwner = remember(routeStores, durStoreKey) {
        routeStores.ownerFor(durStoreKey)
    }
    DisposableEffect(routeStores, durStoreKey, sessionAtEntry) {
        onDispose {
            if (latestCurrentRoute() != AppRootRoute.DUR_RESULT || latestScanSessionId() != sessionAtEntry) {
                routeStores.clearKey(durStoreKey)
            }
        }
    }
    CompositionLocalProvider(LocalViewModelStoreOwner provides durScopedOwner) {
        val durVm: DurResultViewModel = viewModel(key = durStoreKey) {
            appComponent.durResultViewModelFactory()
        }
        val durState by durVm.state.collectAsState()
        val blocksSwipe = durState.isRegisteringAlarms || durState.sheetState != DurSheetState.Hidden
        LaunchedEffect(blocksSwipe, isCurrentRouteActive) {
            if (isCurrentRouteActive) {
                onSwipeBackBlockedChanged(blocksSwipe)
            }
        }
        var logStage by remember(durVm) { mutableStateOf(DurResultLogStage.WAITING_FOR_SPIN) }

        backHandler(isCurrentRouteActive) {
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
                    onNavigateHome()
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
                        onNavigateHome()
                        onEnsureNotificationPermission()
                    }

                    is DurResultEffect.NavigateBackToCamera -> {
                        val backgroundRoute = if (eff.leaveCurrentResult) {
                            latestCameraReturnRoute()
                        } else {
                            null
                        }
                        latestStartBagScan(latestCameraReturnRoute(), backgroundRoute)
                    }

                    DurResultEffect.Dismissed -> {
                        AnalyticsRegistry.current().logEvent("dur_dismissed_without_alarm")
                        onNavigateHome()
                    }

                    DurResultEffect.NavigateToQuickAdd -> {
                        AnalyticsRegistry.current().logEvent("dur_quick_add_tapped")
                    }

                    is DurResultEffect.OpenAddDrugSearch -> {
                        onOpenAddDrugSearch(eff.existingDrugs)
                    }

                    is DurResultEffect.OpenReplaceDrugSearch -> {
                        onOpenReplaceDrugSearch(eff.targetDrug, eff.existingDrugs)
                    }

                    is DurResultEffect.ScanFailed -> {
                        onClearDurQuickSearch()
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
            onConsumePendingDurMutation()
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

@Composable
internal fun AlarmAlertOverlayHost(
    appComponent: AppComponent,
    routeStores: RouteViewModelStoreHolder,
    pendingAlarmSlot: PendingAlarmAlert,
    latestPendingAlarmSlot: () -> PendingAlarmAlert?,
    onConsumePendingAlarmSlot: () -> Unit,
) {
    val alertStoreKey = "pending_alarm_${pendingAlarmSlot.scheduledAt.value}_${pendingAlarmSlot.isSnoozeTrigger}"
    val alertScopedOwner = remember(routeStores, alertStoreKey) {
        routeStores.ownerFor(alertStoreKey)
    }
    DisposableEffect(routeStores, alertStoreKey) {
        onDispose {
            val active = latestPendingAlarmSlot()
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
                    AlarmAlertEffect.CloseScreen -> onConsumePendingAlarmSlot()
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
