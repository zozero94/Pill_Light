package zero.pilllight.feature.durresult

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import zero.pilllight.core.designsystem.CapturedBagThumbnail
import zero.pilllight.core.designsystem.CapturedBagZoomDialog
import zero.pilllight.core.designsystem.DurRouletteLottie
import zero.pilllight.core.designsystem.DurRoulettePhase
import zero.pilllight.core.designsystem.YakAddDrugOutlineButton
import zero.pilllight.core.designsystem.YakCollapsingTopBarContainer
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakCustomScheduleScreen
import zero.pilllight.core.designsystem.YakDurStatusChip
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.DurSignal
import zero.pilllight.domain.usecase.DoseScheduleCalculator

internal val MixedDosageBannerShape = RoundedCornerShape(12.dp)
/**
 * DUR Roulette Analyzing (Stitch 02b) -> Smooth Slide-Up -> Fade-In Result List (Stitch 03 / 04).
 * Strictly NO banner ad and NO bottom navigation bar on the DUR result screen.
 */
@Composable
fun DurResultScreen(
    state: DurResultUiState,
    onIntent: (DurResultIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val roulettePhase = when {
        state.prescription == null || state.isReevaluating -> DurRoulettePhase.LOOP
        state.durResult.overallSignal == DurSignal.DANGER -> DurRoulettePhase.DANGER
        state.durResult.overallSignal == DurSignal.WARN -> DurRoulettePhase.WARN
        else -> DurRoulettePhase.SAFE
    }

    val lottieWidth by animateDpAsState(
        targetValue = if (state.isRouletteSpinning) 260.dp else 212.dp,
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        label = "dur_lottie_width",
    )
    val scrollState = rememberScrollState()

    LaunchedEffect(state.isRouletteSpinning, state.isTooltipVisible, scrollState.isScrollInProgress) {
        if (!state.isRouletteSpinning && state.isTooltipVisible && scrollState.isScrollInProgress) {
            onIntent(DurResultIntent.DismissTooltip)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(YakColors.CanvasBg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .navigationBarsPadding(),
    ) {
        val centeredTopOffset = ((maxHeight - 280.dp) / 2f).coerceAtLeast(32.dp)
        val heroTopSpacer by animateDpAsState(
            targetValue = if (state.isRouletteSpinning) centeredTopOffset else 8.dp,
            animationSpec = tween(durationMillis = 560, easing = FastOutSlowInEasing),
            label = "dur_hero_slide_up",
        )
        val showTopHeader = !state.isRouletteSpinning && state.errorMessage == null

        Column(modifier = Modifier.fillMaxSize()) {
            YakCollapsingTopBarContainer(
                scrollState = scrollState,
                showTopBar = showTopHeader,
                resetKey = state.isRouletteSpinning,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                topBar = {
                    DurResultTopHeader(
                        onQuickAddClick = { onIntent(DurResultIntent.OpenQuickAdd) },
                    )
                },
            ) { topBarPadding ->
                // Scrollable main content (hero glides smoothly from center to top)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .padding(start = 20.dp, end = 20.dp, top = topBarPadding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                Spacer(modifier = Modifier.height(heroTopSpacer))

                // Shared Traffic Light Hero (glides smoothly from center -> top; hidden on scan error)
                if (state.errorMessage == null) {
                    Box(
                        modifier = Modifier
                            .width(lottieWidth)
                            .aspectRatio(LOTTIE_ASPECT_RATIO)
                            .clickable(enabled = state.isRouletteSpinning && state.prescription != null) {
                                onIntent(DurResultIntent.OnRouletteAnimationFinished)
                            }
                            .testTag(YakTestTags.DUR_ROULETTE_STAGE),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!state.isRouletteSpinning && state.hasDanger && state.hasWarn) {
                            DualConflictTrafficHousing(modifier = Modifier.fillMaxSize())
                        } else {
                            DurRouletteLottie(
                                phase = roulettePhase,
                                isSpinning = state.isRouletteSpinning,
                                onResultAnimationFinished = {
                                    onIntent(DurResultIntent.OnRouletteAnimationFinished)
                                },
                                modifier = Modifier.fillMaxSize(),
                                generation = state.durCheckGeneration,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(if (state.isRouletteSpinning) 28.dp else 14.dp))

                // Phase 1: Analyzing copy (Stitch 02b)
                AnimatedVisibility(
                    visible = state.isRouletteSpinning,
                    enter = fadeIn(tween(220)),
                    exit = fadeOut(tween(140)) + shrinkVertically(tween(200)),
                ) {
                    DurAnalyzingCopy(stage = state.scanningStage)
                }

                // Phase 2 & 3: Error retry card OR Settled Headline + Fade-In Result Cards
                AnimatedVisibility(
                    visible = !state.isRouletteSpinning && state.errorMessage != null,
                    enter = fadeIn(tween(durationMillis = 280)),
                    exit = fadeOut(tween(150)),
                ) {
                    DurScanErrorCard(
                        message = state.errorMessage.orEmpty(),
                        onRetryClick = { onIntent(DurResultIntent.RetryCapture) },
                    )
                }

                AnimatedVisibility(
                    visible = !state.isRouletteSpinning && state.errorMessage == null,
                    enter = fadeIn(tween(durationMillis = 420, delayMillis = 160)) +
                        slideInVertically(
                            animationSpec = tween(durationMillis = 440, delayMillis = 160, easing = FastOutSlowInEasing),
                            initialOffsetY = { it / 10 },
                        ),
                    exit = fadeOut(tween(150)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (state.isTooltipVisible) {
                                    Modifier.pointerInput(Unit) {
                                        detectTapGestures { onIntent(DurResultIntent.DismissTooltip) }
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        DurHeadlineBlock(state = state)

                        if (state.hasConflicts) {
                            state.durResult.alerts.forEachIndexed { index, alert ->
                                DurConflictCard(
                                    alert = alert,
                                    modifier = Modifier.testTag("${YakTestTags.DUR_CONFLICT_CARD_PREFIX}$index"),
                                )
                            }
                        }

                        if (state.prescription?.drugs?.isNotEmpty() == true) {
                            FirstDoseSelectionCard(
                                state = state,
                                isCompactConflictMode = state.hasConflicts,
                                onSelectSlot = { slot -> onIntent(DurResultIntent.SelectFirstDoseSlot(slot)) },
                                onOpenCustomSchedule = { onIntent(DurResultIntent.OpenCustomScheduleSheet) },
                                onOpenMixedDosageGuide = { onIntent(DurResultIntent.OpenMixedDosageGuide) },
                                onDismissTooltip = { onIntent(DurResultIntent.DismissTooltip) },
                            )
                        }

                        val drugs = state.prescription?.drugs.orEmpty()
                        if (drugs.isNotEmpty()) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                val capturedBytes = state.prescription?.capturedBagImage?.bytes?.takeIf { it.isNotEmpty() }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp, start = 4.dp, end = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = if (capturedBytes != null) 12.dp else 0.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = "인식된 약봉투 약품 (${drugs.size}종)",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = YakColors.TextPrimary,
                                        )
                                        Text(
                                            text = "빠진 약은 추가하고 잘못 들어온 약은 제외해 주세요",
                                            fontSize = 12.sp,
                                            color = YakColors.TextMuted,
                                        )
                                    }
                                    if (capturedBytes != null) {
                                        CapturedBagThumbnail(
                                            imageBytes = capturedBytes,
                                            enabled = !state.isRegisteringAlarms,
                                            onClick = { onIntent(DurResultIntent.OpenCapturedBagPreview) },
                                        )
                                    }
                                }
                                drugs.forEach { drug ->
                                    ScannedDrugCard(
                                        drug = drug,
                                        actionsEnabled = !state.isRegisteringAlarms,
                                        editEnabled = !state.isRegisteringAlarms && !state.isReevaluating,
                                        onEditClick = {
                                            onIntent(DurResultIntent.RequestReplaceDrug(drug))
                                        },
                                        onRemoveClick = {
                                            onIntent(DurResultIntent.RemoveRecognizedDrug(drug.itemSeq))
                                        },
                                    )
                                }
                                YakAddDrugOutlineButton(
                                    onClick = { onIntent(DurResultIntent.RequestAddDrug) },
                                    enabled = !state.isRegisteringAlarms && !state.isReevaluating,
                                    testTag = YakTestTags.DUR_ADD_DRUG_BTN,
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }
            }

            // Pinned Bottom CTA (fades in once settled without scan error, strictly inside navigationBarsPadding)
            AnimatedVisibility(
                visible = !state.isRouletteSpinning && state.errorMessage == null,
                enter = fadeIn(tween(durationMillis = 360, delayMillis = 220)) +
                    slideInVertically(
                        animationSpec = tween(durationMillis = 360, delayMillis = 220, easing = FastOutSlowInEasing),
                        initialOffsetY = { it / 3 },
                    ),
                exit = fadeOut(tween(150)),
            ) {
                DurBottomActionBar(
                    state = state,
                    onConfirmRegisterAlarms = { onIntent(DurResultIntent.ConfirmRegisterAlarms) },
                    onRequestRegisterAllWithConflicts = {
                        onIntent(DurResultIntent.RequestRegisterAllWithConflicts)
                    },
                    onDismissWithoutAlarms = { onIntent(DurResultIntent.DismissWithoutAlarms) },
                )
            }
        }

        if (state.sheetState is DurSheetState.CustomSchedule) {
            val existingCustom = (state.scheduleSelection as? DurScheduleSelection.Custom)?.spec
            val defaultDaily = state.effectiveDailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
            val initialSpec = existingCustom ?: CustomScheduleSpec(
                startDayOffset = 0,
                dailyTimesMinuteOfDay = DoseScheduleCalculator.defaultTimesForDailyCount(defaultDaily),
                totalDays = state.effectiveTotalDays.coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS),
            )

            YakCustomScheduleScreen(
                todayEpochDay = state.todayEpochDay,
                initialSpec = initialSpec,
                currentMinuteOfDay = state.currentMinuteOfDay,
                onApply = { spec -> onIntent(DurResultIntent.ApplyCustomSchedule(spec)) },
                onBack = { onIntent(DurResultIntent.DismissCustomScheduleSheet) },
            )
        }

        if (state.sheetState is DurSheetState.MixedDosageGuideDialog) {
            AlertDialog(
                onDismissRequest = { onIntent(DurResultIntent.DismissMixedDosageGuide) },
                modifier = Modifier.testTag(YakTestTags.DUR_MIXED_DOSAGE_DIALOG),
                title = {
                    Text(
                        text = "알람을 약마다 따로 받고 싶다면?",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = YakColors.TextPrimary,
                    )
                },
                text = {
                    Text(
                        text = "한 봉투로 등록하면 선택한 일정 하나로 함께 알림이 울려요.\n\n" +
                            "일정이 다른 약은 아래 목록에서 [제외]를 눌러 먼저 빼고 등록한 뒤, '내 약봉투' 탭 오른쪽 위 [+] 버튼으로 따로 등록하거나 약봉투를 한 번 더 촬영해 등록해 주세요.",
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        color = YakColors.TextSecondary,
                        modifier = Modifier
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = { onIntent(DurResultIntent.DismissMixedDosageGuide) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag(YakTestTags.DUR_MIXED_DOSAGE_DIALOG_CONFIRM_BTN),
                    ) {
                        Text(
                            text = "확인",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.OnSafeGreenTint,
                        )
                    }
                },
                shape = RoundedCornerShape(20.dp),
                backgroundColor = YakColors.CardWhite,
            )
        }

        if (state.sheetState is DurSheetState.CapturedBagPreview) {
            val previewBytes = state.prescription?.capturedBagImage?.bytes?.takeIf { it.isNotEmpty() }
            if (previewBytes != null) {
                CapturedBagZoomDialog(
                    imageBytes = previewBytes,
                    onDismiss = { onIntent(DurResultIntent.DismissCapturedBagPreview) },
                )
            }
        }

        if (state.sheetState is DurSheetState.ConfirmIncludeConflictDialog) {
            val prescription = state.prescription
            val totalDrugCount = prescription?.drugs?.size ?: 0
            val actionsEnabled = !state.isRegisteringAlarms
            val dangerAlerts = state.durResult.alerts.filter { it.severity == DurSignal.DANGER }
            val pairSummary = if (dangerAlerts.isNotEmpty()) {
                val preview = dangerAlerts.take(2)
                    .joinToString("\n") { "• ${it.newDrugName} ↔ ${it.conflictingDrugName}" }
                val extra = if (dangerAlerts.size > 2) "\n외 ${dangerAlerts.size - 2}건" else ""
                "$preview$extra"
            } else {
                ""
            }
            val scheduleChangeNotice = if (
                prescription != null &&
                state.scheduleSelection is DurScheduleSelection.Preset &&
                state.safeDrugs.isNotEmpty()
            ) {
                val (allDaily, allDays) = prescription.representativeScheduleFor(prescription.drugs)
                if (allDaily != state.effectiveDailyCount || allDays != state.effectiveTotalDays) {
                    "전체 약 포함 시 1일 ${allDaily}회 · ${allDays}일 일정으로 알람이 맞춰집니다."
                } else {
                    ""
                }
            } else {
                ""
            }
            val dialogBody = buildString {
                if (pairSummary.isNotEmpty()) {
                    append(pairSummary)
                    append("\n\n")
                }
                append("의사·약사와 확인한 처방이라면 전체 ${totalDrugCount}종을 함께 등록할 수 있어요. 아직 확인하지 않았다면 함께 복용하지 말고 먼저 상담하세요.")
                if (scheduleChangeNotice.isNotEmpty()) {
                    append("\n\n")
                    append(scheduleChangeNotice)
                }
                append("\n\n본 앱은 의료기기가 아니며 알람 등록이 병용 복용의 안전을 보증하지 않아요. 등록 후에도 '내 약봉투'에서 병용금기 경고를 계속 확인할 수 있어요.")
            }
            AlertDialog(
                onDismissRequest = {
                    if (actionsEnabled) {
                        onIntent(DurResultIntent.DismissIncludeConflictDialog)
                    }
                },
                modifier = Modifier.testTag(YakTestTags.DUR_INCLUDE_CONFLICT_DIALOG),
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        YakDurStatusChip(
                            severity = DurSignal.DANGER,
                            label = "병용금기 확인 필요",
                            fontSize = 11.sp,
                        )
                        Text(
                            text = "병용금기 약을 포함해 등록할까요?",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.TextPrimary,
                        )
                    }
                },
                text = {
                    Text(
                        text = dialogBody,
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        color = YakColors.TextSecondary,
                        modifier = Modifier
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = { onIntent(DurResultIntent.ConfirmRegisterAllWithConflicts) },
                        enabled = actionsEnabled,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag(YakTestTags.DUR_INCLUDE_CONFLICT_CONFIRM_BTN),
                    ) {
                        Text(
                            text = "확인하고 전체 켜기",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.OnDangerRedTint,
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { onIntent(DurResultIntent.DismissIncludeConflictDialog) },
                        enabled = actionsEnabled,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag(YakTestTags.DUR_INCLUDE_CONFLICT_CANCEL_BTN),
                    ) {
                        Text(
                            text = "취소",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = YakColors.TextMuted,
                        )
                    }
                },
                shape = RoundedCornerShape(20.dp),
                backgroundColor = YakColors.CardWhite,
            )
        }
    }
}
