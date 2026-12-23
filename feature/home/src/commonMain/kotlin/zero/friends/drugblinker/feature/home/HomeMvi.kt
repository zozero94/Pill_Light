package zero.friends.drugblinker.feature.home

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
import kotlinx.coroutines.launch
import zero.friends.drugblinker.core.designsystem.YakColors
import zero.friends.drugblinker.core.designsystem.YakTestTags
import zero.friends.drugblinker.core.model.ActiveMedication
import zero.friends.drugblinker.core.mvi.ClockProvider
import zero.friends.drugblinker.core.mvi.MviViewModel
import zero.friends.drugblinker.core.mvi.UiEffect
import zero.friends.drugblinker.core.mvi.UiIntent
import zero.friends.drugblinker.core.mvi.UiState
import zero.friends.drugblinker.domain.repository.AlarmScheduler
import zero.friends.drugblinker.domain.repository.MedicationRepository
import zero.friends.drugblinker.domain.usecase.DoseScheduleCalculator

data class HomeUiState(
    val activeMedications: List<ActiveMedication> = emptyList(),
    val streakDays: Int = 0,
    val lastShiftNotice: String? = null,
) : UiState {
    val primaryMedication: ActiveMedication? get() = activeMedications.firstOrNull()
}

sealed interface HomeIntent : UiIntent {
    data object Load : HomeIntent
    data object TakeDoseNow : HomeIntent
    data object OpenCamera : HomeIntent
    data object OpenQuickAdd : HomeIntent
}

sealed interface HomeEffect : UiEffect {
    data object NavigateToCamera : HomeEffect
    data object NavigateToQuickAdd : HomeEffect
    data class ShowDoseTakenFeedback(val shiftedAlarm: Boolean) : HomeEffect
}

class HomeViewModel(
    private val medicationRepository: MedicationRepository,
    private val alarmScheduler: AlarmScheduler,
    private val clockProvider: ClockProvider,
) : MviViewModel<HomeUiState, HomeIntent, HomeEffect>(HomeUiState()) {

    init {
        viewModelScope.launch {
            medicationRepository.observeActiveMedications().collect { list ->
                val streak = medicationRepository.getStreakDays()
                updateState { copy(activeMedications = list, streakDays = streak) }
            }
        }
    }

    override fun onIntent(intent: HomeIntent) {
        when (intent) {
            HomeIntent.Load -> {
                viewModelScope.launch {
                    val list = medicationRepository.getActiveMedications()
                    val streak = medicationRepository.getStreakDays()
                    updateState { copy(activeMedications = list, streakDays = streak) }
                }
            }

            HomeIntent.TakeDoseNow -> handleTakeDoseNow()
            HomeIntent.OpenCamera -> sendEffect(HomeEffect.NavigateToCamera)
            HomeIntent.OpenQuickAdd -> sendEffect(HomeEffect.NavigateToQuickAdd)
        }
    }

    private fun handleTakeDoseNow() {
        val current = currentState.primaryMedication ?: return
        if (current.remainingDoses <= 0) return

        viewModelScope.launch {
            val nowMin = clockProvider.nowEpochMinutes()
            val adjustedNext = DoseScheduleCalculator.shiftNextAlarmIfTooClose(
                takenAtEpochMinute = nowMin,
                scheduledNextEpochMinute = current.nextAlarmEpochMinute,
                dailyCount = current.dailyCount,
            )
            val shifted = adjustedNext > current.nextAlarmEpochMinute

            val updated = current.copy(
                remainingDoses = (current.remainingDoses - 1).coerceAtLeast(0),
                nextAlarmEpochMinute = adjustedNext,
            )
            medicationRepository.updateMedication(updated)
            if (shifted) {
                alarmScheduler.rescheduleNextAlarm(updated.id, adjustedNext)
            }
            val newStreak = medicationRepository.incrementStreakDays()
            updateState {
                copy(
                    streakDays = newStreak,
                    lastShiftNotice = if (shifted) "최소 복용 간격에 맞춰 다음 알람을 안전하게 뒤로 미뤘어요" else null,
                )
            }
            sendEffect(HomeEffect.ShowDoseTakenFeedback(shiftedAlarm = shifted))
        }
    }
}

@Composable
fun HomeScreen(
    state: HomeUiState,
    onIntent: (HomeIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(YakColors.CanvasBg),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("약신호등", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = YakColors.TextPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .background(YakColors.WarnYellowTint, RoundedCornerShape(999.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = "🔥 ${state.streakDays}일 연속",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.OnYellowDark,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .background(YakColors.CardWhite, RoundedCornerShape(999.dp))
                            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(999.dp))
                            .clickable { onIntent(HomeIntent.OpenQuickAdd) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag(YakTestTags.HOME_ADD_SUPPLEMENT_BTN),
                    ) {
                        Text("+ 상비약 추가", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = YakColors.SafeGreen)
                    }
                }
            }

            val med = state.primaryMedication
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(YakColors.CardWhite, RoundedCornerShape(20.dp))
                    .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("점심 약 드실 시간이에요", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = YakColors.TextPrimary)
                Text(
                    text = if (med != null) {
                        "${med.drug.name} · 남은 약 ${med.remainingDoses}포 / ${med.totalDoses}포"
                    } else {
                        "등록된 처방약이 없어요"
                    },
                    fontSize = 14.sp,
                    color = YakColors.TextSecondary,
                    modifier = Modifier.testTag(YakTestTags.HOME_REMAINING_TEXT),
                )
                Button(
                    onClick = { onIntent(HomeIntent.TakeDoseNow) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag(YakTestTags.HOME_TAKE_NOW_BTN),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(backgroundColor = YakColors.SafeGreen, contentColor = Color.White),
                ) {
                    Text("방금 1포 먹었어요 ✓", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
                state.lastShiftNotice?.let { notice ->
                    Text(notice, fontSize = 12.sp, color = YakColors.SafeGreen)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(YakColors.CardWhite, RoundedCornerShape(20.dp))
                    .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
                    .clickable { onIntent(HomeIntent.OpenCamera) }
                    .padding(20.dp)
                    .testTag(YakTestTags.HOME_SCAN_BTN),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("새로 받아온 약봉투가 있나요?", fontSize = 13.sp, color = YakColors.TextSecondary)
                    Text("약봉투 1초 촬영하기 →", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = YakColors.SafeGreen)
                }
            }
        }

        // Fixed bottom 320x50 banner slot on Reminder Home only (omitted on Camera)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .background(Color(0xFFEDF2EF)),
            contentAlignment = Alignment.Center,
        ) {
            Text("AD · 320×50 배너 영역", fontSize = 12.sp, color = YakColors.TextMuted)
        }

        // Strict 2-tab MVP bottom bar (홈·알리미 / 약봉투 찍기)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(YakColors.CardWhite)
                .border(1.dp, YakColors.BorderSubtle)
                .padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            Text(
                text = "홈·알리미",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.SafeGreen,
                modifier = Modifier.testTag(YakTestTags.NAV_TAB_HOME),
            )
            Text(
                text = "약봉투 찍기",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextSecondary,
                modifier = Modifier
                    .clickable { onIntent(HomeIntent.OpenCamera) }
                    .testTag(YakTestTags.NAV_TAB_CAMERA),
            )
        }
    }
}
