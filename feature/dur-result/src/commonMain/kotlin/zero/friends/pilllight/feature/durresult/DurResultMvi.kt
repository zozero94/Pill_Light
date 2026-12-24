package zero.friends.pilllight.feature.durresult

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import zero.friends.pilllight.core.designsystem.DurRouletteLottie
import zero.friends.pilllight.core.designsystem.DurRoulettePhase
import zero.friends.pilllight.core.designsystem.PillThumbnail
import zero.friends.pilllight.core.designsystem.YakColors
import zero.friends.pilllight.core.designsystem.YakTestTags
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.DoseAlarmPlan
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.DurCheckResult
import zero.friends.pilllight.core.model.DurSignal
import zero.friends.pilllight.core.model.FirstDoseRecommendation
import zero.friends.pilllight.core.model.FirstDoseSlot
import zero.friends.pilllight.core.model.ScannedPrescription
import zero.friends.pilllight.core.mvi.ClockProvider
import zero.friends.pilllight.core.mvi.MviViewModel
import zero.friends.pilllight.core.mvi.UiEffect
import zero.friends.pilllight.core.mvi.UiIntent
import zero.friends.pilllight.core.mvi.UiState
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.BagScannerRepository
import zero.friends.pilllight.domain.repository.MedicationRepository
import zero.friends.pilllight.domain.usecase.DoseScheduleCalculator
import zero.friends.pilllight.domain.usecase.EvaluateDurSignalUseCase

private val DurBadgeBg = Color(0xFF7FFC97)
private val DurBadgeText = Color(0xFF005320)
private const val LOTTIE_ASPECT_RATIO = 480f / 220f

data class DurResultUiState(
    val isRouletteSpinning: Boolean = true,
    val prescription: ScannedPrescription? = null,
    val durResult: DurCheckResult = DurCheckResult(DurSignal.SAFE, emptyList()),
    val recommendation: FirstDoseRecommendation? = null,
    val selectedSlot: FirstDoseSlot = FirstDoseSlot.IMMEDIATE_CURRENT_MEAL,
    val alarmPlan: DoseAlarmPlan? = null,
    val isTooltipVisible: Boolean = false,
) : UiState

sealed interface DurResultIntent : UiIntent {
    data object StartAnalysis : DurResultIntent
    data object OnRouletteAnimationFinished : DurResultIntent
    data class SelectFirstDoseSlot(val slot: FirstDoseSlot) : DurResultIntent
    data object DismissTooltip : DurResultIntent
    data object ConfirmRegisterAlarms : DurResultIntent
}

sealed interface DurResultEffect : UiEffect {
    data class AlarmsRegistered(val totalDoses: Int) : DurResultEffect
}

class DurResultViewModel(
    private val bagScannerRepository: BagScannerRepository,
    private val medicationRepository: MedicationRepository,
    private val evaluateDurSignalUseCase: EvaluateDurSignalUseCase,
    private val alarmScheduler: AlarmScheduler,
    private val clockProvider: ClockProvider,
) : MviViewModel<DurResultUiState, DurResultIntent, DurResultEffect>(DurResultUiState()) {

    override fun onIntent(intent: DurResultIntent) {
        when (intent) {
            DurResultIntent.StartAnalysis -> analyzeCapturedBag()
            DurResultIntent.OnRouletteAnimationFinished -> updateState { copy(isRouletteSpinning = false) }
            is DurResultIntent.SelectFirstDoseSlot -> selectSlot(intent.slot)
            DurResultIntent.DismissTooltip -> {
                if (currentState.isTooltipVisible) {
                    updateState { copy(isTooltipVisible = false) }
                }
            }

            DurResultIntent.ConfirmRegisterAlarms -> registerAlarms()
        }
    }

    private fun analyzeCapturedBag() {
        updateState { copy(isRouletteSpinning = true, isTooltipVisible = false) }
        viewModelScope.launch {
            val scanned = bagScannerRepository.scanLatestCapturedBag()
            val existing = medicationRepository.getActiveMedications().map { it.drug }
            val dur = evaluateDurSignalUseCase(scanned.drugs, existing)
            val (hour, minute) = clockProvider.currentHourMinute()
            val recommendation = DoseScheduleCalculator.recommendFirstDose(hour, minute)
            val plan = DoseScheduleCalculator.buildAlarmPlan(
                firstSlot = recommendation.recommendedSlot,
                nowEpochMinute = clockProvider.nowEpochMinutes(),
                dailyCount = scanned.dailyCount,
                totalDoses = scanned.totalDoses,
            )
            updateState {
                copy(
                    prescription = scanned,
                    durResult = dur,
                    recommendation = recommendation,
                    selectedSlot = recommendation.recommendedSlot,
                    alarmPlan = plan,
                    isTooltipVisible = recommendation.showProximityTooltip && !recommendation.tooltipMessage.isNullOrBlank(),
                )
            }
        }
    }

    private fun selectSlot(slot: FirstDoseSlot) {
        val prescription = currentState.prescription ?: return
        val updatedPlan = DoseScheduleCalculator.buildAlarmPlan(
            firstSlot = slot,
            nowEpochMinute = clockProvider.nowEpochMinutes(),
            dailyCount = prescription.dailyCount,
            totalDoses = prescription.totalDoses,
        )
        updateState { copy(selectedSlot = slot, alarmPlan = updatedPlan, isTooltipVisible = false) }
    }

    private var isRegistering = false
    private var nextRxSeq = 0L

    private fun registerAlarms() {
        val prescription = currentState.prescription ?: return
        val plan = currentState.alarmPlan ?: return
        if (currentState.isTooltipVisible) {
            updateState { copy(isTooltipVisible = false) }
        }
        if (isRegistering) return
        isRegistering = true
        viewModelScope.launch {
            try {
                nextRxSeq += 1
                val prescriptionId = "rx-${clockProvider.nowEpochMinutes()}-$nextRxSeq"
                val firstAlarm = plan.alarmEpochMinutes.firstOrNull() ?: clockProvider.nowEpochMinutes()
                val newMedications = prescription.drugs.mapIndexed { idx, drug ->
                    ActiveMedication(
                        id = "$prescriptionId-$idx",
                        drug = drug,
                        remainingDoses = plan.totalDoses,
                        totalDoses = plan.totalDoses,
                        dailyCount = plan.dailyCount,
                        nextAlarmEpochMinute = firstAlarm,
                    )
                }
                medicationRepository.addMedications(newMedications)
                alarmScheduler.schedulePlan(prescriptionId, plan)
                sendEffect(DurResultEffect.AlarmsRegistered(totalDoses = plan.totalDoses))
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                isRegistering = false
            }
        }
    }
}

/**
 * DUR Roulette Analyzing (Stitch 02b) -> Smooth Slide-Up -> Fade-In Result List (Stitch 03/04).
 * Strictly NO banner ad on the DUR result screen.
 */
@Composable
fun DurResultScreen(
    state: DurResultUiState,
    onIntent: (DurResultIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val roulettePhase = when {
        state.prescription == null -> DurRoulettePhase.LOOP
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
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        val centeredTopOffset = ((maxHeight - 280.dp) / 2f).coerceAtLeast(32.dp)
        val heroTopSpacer by animateDpAsState(
            targetValue = if (state.isRouletteSpinning) centeredTopOffset else 16.dp,
            animationSpec = tween(durationMillis = 560, easing = FastOutSlowInEasing),
            label = "dur_hero_slide_up",
        )

        Column(modifier = Modifier.fillMaxSize()) {
            // Scrollable main content (hero glides smoothly from center to top)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(modifier = Modifier.height(heroTopSpacer))

                // Shared Lottie Traffic Light Hero (glides smoothly from center -> top)
                Box(
                    modifier = Modifier
                        .width(lottieWidth)
                        .aspectRatio(LOTTIE_ASPECT_RATIO)
                        .clickable(enabled = state.isRouletteSpinning) {
                            onIntent(DurResultIntent.OnRouletteAnimationFinished)
                        }
                        .testTag(YakTestTags.DUR_ROULETTE_STAGE),
                    contentAlignment = Alignment.Center,
                ) {
                    DurRouletteLottie(
                        phase = roulettePhase,
                        isSpinning = state.isRouletteSpinning,
                        onResultAnimationFinished = {
                            onIntent(DurResultIntent.OnRouletteAnimationFinished)
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                Spacer(modifier = Modifier.height(if (state.isRouletteSpinning) 28.dp else 14.dp))

                // Phase 1: Analyzing copy (Stitch 02b)
                AnimatedVisibility(
                    visible = state.isRouletteSpinning,
                    enter = fadeIn(tween(220)),
                    exit = fadeOut(tween(140)) + shrinkVertically(tween(200)),
                ) {
                    DurAnalyzingCopy()
                }

                // Phase 2 & 3: Settled Headline + Fade-In Result Cards & Drug List
                AnimatedVisibility(
                    visible = !state.isRouletteSpinning,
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
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        DurHeadlineBlock(signal = state.durResult.overallSignal)

                        if (state.durResult.alerts.isNotEmpty()) {
                            DurConflictsBanner(state.durResult)
                        }

                        FirstDoseSelectionCard(
                            state = state,
                            onSelectSlot = { slot -> onIntent(DurResultIntent.SelectFirstDoseSlot(slot)) },
                            onDismissTooltip = { onIntent(DurResultIntent.DismissTooltip) },
                        )

                        val drugs = state.prescription?.drugs.orEmpty()
                        if (drugs.isNotEmpty()) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = "확인된 처방약 (${drugs.size}종)",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = YakColors.TextPrimary,
                                    modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                                )
                                drugs.forEach { drug ->
                                    ScannedDrugCard(drug = drug)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }

            // Pinned Bottom CTA (fades in once settled, strictly inside navigationBarsPadding)
            AnimatedVisibility(
                visible = !state.isRouletteSpinning,
                enter = fadeIn(tween(durationMillis = 360, delayMillis = 220)) +
                    slideInVertically(
                        animationSpec = tween(durationMillis = 360, delayMillis = 220, easing = FastOutSlowInEasing),
                        initialOffsetY = { it / 3 },
                    ),
                exit = fadeOut(tween(150)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(YakColors.CanvasBg)
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "식약처 공공데이터 기반 참고 정보이며, 정확한 복약 지도는 의사·약사와 상담하세요.",
                        fontSize = 11.sp,
                        color = YakColors.TextMuted,
                        textAlign = TextAlign.Center,
                    )
                    val totalDays = state.prescription?.totalDays
                    val ctaLabel = if (totalDays != null && totalDays > 0) {
                        "이대로 ${totalDays}일치 알람 한 번에 켜기"
                    } else {
                        "이대로 알람 한 번에 켜기"
                    }
                    Button(
                        onClick = { onIntent(DurResultIntent.ConfirmRegisterAlarms) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag(YakTestTags.DUR_REGISTER_ALARMS_BTN),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            backgroundColor = YakColors.SafeGreen,
                            contentColor = Color.White,
                        ),
                    ) {
                        Text(ctaLabel, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun DurAnalyzingCopy() {
    val pulseTransition = rememberInfiniteTransition(label = "dur_pulse_dot")
    val dotScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dur_pulse_scale",
    )
    val dotAlpha by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.55f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dur_pulse_alpha",
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = "신호등을 돌려 안전한지\n확인하고 있어요",
            fontSize = 24.sp,
            fontWeight = FontWeight.ExtraBold,
            color = YakColors.TextPrimary,
            lineHeight = 32.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "먹고 있는 상비약·영양제와 성분 충돌 대조 중...",
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = YakColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(24.dp))
        Row(
            modifier = Modifier
                .background(DurBadgeBg, RoundedCornerShape(999.dp))
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .scale(dotScale)
                    .alpha(dotAlpha)
                    .background(YakColors.SafeGreenDark, CircleShape),
            )
            Text(
                text = "식약처 DUR 실시간 검사 중",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = DurBadgeText,
            )
        }
    }
}

@Composable
private fun DurHeadlineBlock(signal: DurSignal) {
    val (headline, subtitle) = when (signal) {
        DurSignal.SAFE -> "안심하고 함께 드셔도 돼요" to "먹고 있는 상비약·영양제와 부딪히는 성분이 없어요"
        DurSignal.WARN -> "잠깐! 겹치는 성분이 있어요" to "중복 성분이나 주의 사항을 꼭 확인해 주세요"
        DurSignal.DANGER -> "함께 드시면 안 되는 약이 있어요" to "병용 금기 성분이 있어요. 의사·약사와 먼저 상담하세요"
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = headline,
            fontSize = 22.sp,
            fontWeight = FontWeight.ExtraBold,
            color = YakColors.TextPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag(YakTestTags.DUR_SIGNAL_HEADLINE),
        )
        Text(
            text = subtitle,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = YakColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun DurConflictsBanner(durResult: DurCheckResult) {
    val isDanger = durResult.overallSignal == DurSignal.DANGER
    val bgColor = if (isDanger) YakColors.DangerRedTint else YakColors.WarnYellowTint
    val titleColor = if (isDanger) YakColors.DangerRed else YakColors.OnYellowDark
    val bodyColor = if (isDanger) YakColors.TextPrimary else YakColors.OnYellowDark

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(bgColor, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        durResult.alerts.forEach { alert ->
            Text(
                text = "• ${alert.newDrugName} ↔ ${alert.conflictingDrugName}",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = titleColor,
            )
            Text(
                text = alert.reason,
                fontSize = 13.sp,
                color = bodyColor,
            )
        }
    }
}

@Composable
private fun FirstDoseSelectionCard(
    state: DurResultUiState,
    onSelectSlot: (FirstDoseSlot) -> Unit,
    onDismissTooltip: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(YakColors.CardWhite, RoundedCornerShape(20.dp))
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "첫 복용을 언제 시작할까요?",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = YakColors.TextPrimary,
        )

        val rec = state.recommendation
        val options = rec?.options.orEmpty()
        val targetSlot = rec?.recommendedSlot ?: FirstDoseSlot.IMMEDIATE_CURRENT_MEAL
        val tooltipText = rec?.tooltipMessage.orEmpty()

        Column(modifier = Modifier.fillMaxWidth()) {
            AnimatedVisibility(
                visible = state.isTooltipVisible &&
                    rec != null &&
                    rec.showProximityTooltip &&
                    tooltipText.isNotBlank(),
                enter = fadeIn(tween(durationMillis = 220)),
                exit = fadeOut(tween(durationMillis = 220)) +
                    shrinkVertically(
                        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onDismissTooltip() }
                        .testTag(YakTestTags.DUR_TOOLTIP_BUBBLE),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(YakColors.TrafficHousing, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = "💡 $tooltipText",
                            fontSize = 12.sp,
                            color = Color.White,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 18.sp,
                        )
                    }
                    if (options.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            options.forEach { opt ->
                                Box(
                                    modifier = Modifier.weight(1f),
                                    contentAlignment = Alignment.TopCenter,
                                ) {
                                    if (opt.slot == targetSlot) {
                                        TooltipDownArrow(color = YakColors.TrafficHousing)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                options.forEach { opt ->
                    val selected = opt.slot == state.selectedSlot
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) YakColors.SafeGreenTint else Color(0xFFF3F4F6))
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) YakColors.SafeGreen else YakColors.BorderSubtle,
                                shape = RoundedCornerShape(14.dp),
                            )
                            .clickable { onSelectSlot(opt.slot) }
                            .padding(vertical = 10.dp, horizontal = 6.dp)
                            .testTag("${YakTestTags.DUR_SLOT_CHIP_PREFIX}${opt.slot.name}"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = opt.title,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = opt.subtitle,
                            fontSize = 11.sp,
                            color = YakColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        state.alarmPlan?.let { plan ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(YakColors.CanvasBg, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "첫 복용: ${plan.firstDoseLabel} → 완주: ${plan.completionLabel}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = YakColors.SafeGreen,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun TooltipDownArrow(color: Color) {
    Spacer(
        modifier = Modifier
            .size(width = 14.dp, height = 7.dp)
            .drawWithCache {
                val topOverlap = -1.dp.toPx()
                val path = Path().apply {
                    moveTo(0f, topOverlap)
                    lineTo(size.width, topOverlap)
                    lineTo(size.width / 2f, size.height)
                    close()
                }
                onDrawBehind {
                    drawPath(path = path, color = color)
                }
            },
    )
}

@Composable
private fun ScannedDrugCard(drug: DrugSummary) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(YakColors.CardWhite, RoundedCornerShape(20.dp))
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PillThumbnail(
            imageUrl = drug.pillImageUrl,
            contentDescription = drug.name,
            tint = YakColors.SafeGreen,
            containerColor = YakColors.SafeGreenTintSoft,
            modifier = Modifier.size(48.dp),
            cornerRadius = 12.dp,
            iconSize = 22.dp,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = drug.name,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (drug.oneLineEfficacy.isNotBlank()) {
                Text(
                    text = drug.oneLineEfficacy,
                    fontSize = 13.sp,
                    color = YakColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val caution = drug.cautionTag
            if (!caution.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .background(YakColors.WarnYellowTint, RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = caution,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = YakColors.OnYellowDark,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
