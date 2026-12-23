package zero.friends.pilllight.feature.durresult

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import zero.friends.pilllight.core.designsystem.YakColors
import zero.friends.pilllight.core.designsystem.YakTestTags
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.DoseAlarmPlan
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

data class DurResultUiState(
    val isRouletteSpinning: Boolean = true,
    val prescription: ScannedPrescription? = null,
    val durResult: DurCheckResult = DurCheckResult(DurSignal.SAFE, emptyList()),
    val recommendation: FirstDoseRecommendation? = null,
    val selectedSlot: FirstDoseSlot = FirstDoseSlot.IMMEDIATE_CURRENT_MEAL,
    val alarmPlan: DoseAlarmPlan? = null,
) : UiState

sealed interface DurResultIntent : UiIntent {
    data object StartAnalysis : DurResultIntent
    data object OnRouletteAnimationFinished : DurResultIntent
    data class SelectFirstDoseSlot(val slot: FirstDoseSlot) : DurResultIntent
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
            DurResultIntent.ConfirmRegisterAlarms -> registerAlarms()
        }
    }

    private fun analyzeCapturedBag() {
        updateState { copy(isRouletteSpinning = true) }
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
        updateState { copy(selectedSlot = slot, alarmPlan = updatedPlan) }
    }

    private var isRegistering = false
    private var nextRxSeq = 0L

    private fun registerAlarms() {
        val prescription = currentState.prescription ?: return
        val plan = currentState.alarmPlan ?: return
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

@Composable
fun DurResultScreen(
    state: DurResultUiState,
    onIntent: (DurResultIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(YakColors.CanvasBg)
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = if (state.isRouletteSpinning) Arrangement.Center else Arrangement.SpaceBetween,
    ) {
        // Horizontal Traffic Light Hero (centered while roulette spins, top slot once settled)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                modifier = Modifier
                    .background(YakColors.TrafficHousing, RoundedCornerShape(999.dp))
                    .padding(horizontal = 24.dp, vertical = 16.dp)
                    .clickable {
                        if (state.isRouletteSpinning) onIntent(DurResultIntent.OnRouletteAnimationFinished)
                    }
                    .testTag(YakTestTags.DUR_ROULETTE_STAGE),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val active = state.durResult.overallSignal
                Box(
                    Modifier.size(44.dp).background(
                        if (!state.isRouletteSpinning && active == DurSignal.DANGER) YakColors.DangerRed else YakColors.SocketDim,
                        CircleShape,
                    ),
                )
                Box(
                    Modifier.size(44.dp).background(
                        if (state.isRouletteSpinning || active == DurSignal.WARN) YakColors.WarnYellow else YakColors.SocketDim,
                        CircleShape,
                    ),
                )
                Box(
                    Modifier.size(44.dp).background(
                        if (!state.isRouletteSpinning && active == DurSignal.SAFE) YakColors.SafeGreenBright else YakColors.SocketDim,
                        CircleShape,
                    ),
                )
            }

            Spacer(Modifier.height(16.dp))

            if (state.isRouletteSpinning) {
                Text("신호등을 돌려 확인하고 있어요", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = YakColors.TextPrimary)
                Spacer(Modifier.height(6.dp))
                Text("식약처 DUR 실시간 검사 중", fontSize = 13.sp, color = YakColors.SafeGreen)
            } else {
                val headline = when (state.durResult.overallSignal) {
                    DurSignal.SAFE -> "안심하고 함께 드셔도 돼요"
                    DurSignal.WARN -> "잠깐! 겹치는 성분이 있어요"
                    DurSignal.DANGER -> "함께 드시면 안 되는 약이 있어요"
                }
                Text(
                    text = headline,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = YakColors.TextPrimary,
                    modifier = Modifier.testTag(YakTestTags.DUR_SIGNAL_HEADLINE),
                )
            }
        }

        if (!state.isRouletteSpinning) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(YakColors.CardWhite, RoundedCornerShape(20.dp))
                    .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("첫 복용을 언제 시작할까요?", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = YakColors.TextPrimary)

                val rec = state.recommendation
                if (rec != null && rec.showProximityTooltip && rec.tooltipMessage != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(YakColors.TrafficHousing, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag(YakTestTags.DUR_TOOLTIP_BUBBLE),
                    ) {
                        Text("💡 ${rec.tooltipMessage}", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Medium)
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (rec?.options ?: emptyList()).forEach { opt ->
                        val selected = opt.slot == state.selectedSlot
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .background(
                                    if (selected) YakColors.SafeGreenTint else Color(0xFFF3F4F6),
                                    RoundedCornerShape(14.dp),
                                )
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) YakColors.SafeGreen else YakColors.BorderSubtle,
                                    shape = RoundedCornerShape(14.dp),
                                )
                                .clickable { onIntent(DurResultIntent.SelectFirstDoseSlot(opt.slot)) }
                                .padding(vertical = 10.dp, horizontal = 6.dp)
                                .testTag("${YakTestTags.DUR_SLOT_CHIP_PREFIX}${opt.slot.name}"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(opt.title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = YakColors.TextPrimary)
                            Text(opt.subtitle, fontSize = 11.sp, color = YakColors.TextSecondary)
                        }
                    }
                }

                state.alarmPlan?.let { plan ->
                    Text(
                        text = "첫 복용: ${plan.firstDoseLabel} → 완주: ${plan.completionLabel}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = YakColors.SafeGreen,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "식약처 공공데이터 기반 참고 정보이며, 정확한 복약 지도는 의사·약사와 상담하세요.",
                    fontSize = 11.sp,
                    color = YakColors.TextMuted,
                )
                Button(
                    onClick = { onIntent(DurResultIntent.ConfirmRegisterAlarms) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag(YakTestTags.DUR_REGISTER_ALARMS_BTN),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(backgroundColor = YakColors.SafeGreen, contentColor = Color.White),
                ) {
                    Text("이대로 알람 한 번에 켜기", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
