package zero.friends.pilllight.feature.medicinesearch

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.material.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import kotlin.concurrent.Volatile
import kotlin.random.Random
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import zero.friends.pilllight.core.designsystem.YakCloseIconButton
import zero.friends.pilllight.core.designsystem.YakColors
import zero.friends.pilllight.core.designsystem.YakTestTags
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.mvi.ClockProvider
import zero.friends.pilllight.core.mvi.MviViewModel
import zero.friends.pilllight.core.mvi.UiEffect
import zero.friends.pilllight.core.mvi.UiIntent
import zero.friends.pilllight.core.mvi.UiState
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.MedicationRepository
import zero.friends.pilllight.domain.usecase.SearchDrugsByChoseongUseCase

data class MedicineSearchUiState(
    val query: String = "",
    val results: List<DrugSummary> = emptyList(),
    val alarmEnabled: Boolean = true,
    val targetFolderId: String? = null,
    val isSearching: Boolean = false,
) : UiState

sealed interface MedicineSearchIntent : UiIntent {
    data class SetTargetFolder(val folderId: String?) : MedicineSearchIntent
    data class QueryChanged(val query: String) : MedicineSearchIntent
    data class SelectAlarmMode(val enabled: Boolean) : MedicineSearchIntent
    data class AddDrug(val drug: DrugSummary) : MedicineSearchIntent
    data object Close : MedicineSearchIntent
}

sealed interface MedicineSearchEffect : UiEffect {
    data class DrugAdded(val drugName: String) : MedicineSearchEffect
    data object Dismiss : MedicineSearchEffect
}

class MedicineSearchViewModel(
    private val searchDrugsUseCase: SearchDrugsByChoseongUseCase,
    private val medicationRepository: MedicationRepository,
    private val clockProvider: ClockProvider,
    private val alarmScheduler: AlarmScheduler? = null,
) : MviViewModel<MedicineSearchUiState, MedicineSearchIntent, MedicineSearchEffect>(MedicineSearchUiState()) {

    private var searchJob: Job? = null

    init {
        onIntent(MedicineSearchIntent.QueryChanged(""))
    }

    override fun onIntent(intent: MedicineSearchIntent) {
        when (intent) {
            is MedicineSearchIntent.SetTargetFolder -> {
                updateState { copy(targetFolderId = intent.folderId) }
            }

            is MedicineSearchIntent.QueryChanged -> {
                val query = intent.query
                updateState { copy(query = query, isSearching = query.trim().length >= 2) }
                searchJob?.cancel()
                searchJob = viewModelScope.launch {
                    if (query.trim().length >= 2) {
                        delay(SEARCH_DEBOUNCE_MS)
                    }
                    val matched = searchDrugsUseCase(query)
                    updateState { copy(results = matched, isSearching = false) }
                }
            }

            is MedicineSearchIntent.SelectAlarmMode -> {
                updateState { copy(alarmEnabled = intent.enabled) }
            }

            is MedicineSearchIntent.AddDrug -> {
                val useAlarm = currentState.alarmEnabled
                val folderId = currentState.targetFolderId
                viewModelScope.launch {
                    val seq = ++processAddSeq
                    val suffix = Random.nextInt(1000, 10000)
                    val nowMin = clockProvider.nowEpochMinutes()
                    val (localHour, localMinute) = clockProvider.currentHourMinute()
                    val minutesPerDay = 24 * 60L
                    val todayLocalStart = nowMin - (localHour * 60L + localMinute)
                    val tomorrowMorning = todayLocalStart + minutesPerDay + 8 * 60L
                    val rxId = "home-${intent.drug.itemSeq}-$nowMin-$seq-$suffix"
                    if (useAlarm) {
                        val alarms = (0 until 30).map { day -> tomorrowMorning + day * minutesPerDay }
                        medicationRepository.registerPrescriptionSchedule(
                            medications = listOf(
                                ActiveMedication(
                                    id = rxId,
                                    prescriptionId = rxId,
                                    drug = intent.drug,
                                    remainingDoses = 30,
                                    totalDoses = 30,
                                    dailyCount = 1,
                                    nextAlarmEpochMinute = tomorrowMorning,
                                    mealRelation = "식후 30분",
                                    bagTitle = if (intent.drug.efficacyGroup == "영양제") {
                                        "매일 아침 영양제"
                                    } else {
                                        intent.drug.name
                                    },
                                    alarmEnabled = true,
                                    folderId = folderId,
                                ),
                            ),
                            alarmEpochMinutes = alarms,
                            mealRelation = "식후 30분",
                        )
                        alarmScheduler?.syncUnifiedSlotAlarms(
                            medicationRepository.getUpcomingPendingAlarmMinutes(nowMin),
                        )
                    } else {
                        medicationRepository.registerPrnMedication(
                            ActiveMedication(
                                id = rxId,
                                prescriptionId = rxId,
                                drug = intent.drug,
                                remainingDoses = 0,
                                totalDoses = 0,
                                dailyCount = 0,
                                nextAlarmEpochMinute = Long.MAX_VALUE,
                                mealRelation = "필요시 복용",
                                bagTitle = "${intent.drug.efficacyGroup.ifBlank { "상비" }} 상비약",
                                alarmEnabled = false,
                                folderId = folderId,
                            ),
                        )
                    }
                    sendEffect(MedicineSearchEffect.DrugAdded(intent.drug.name))
                }
            }

            MedicineSearchIntent.Close -> sendEffect(MedicineSearchEffect.Dismiss)
        }
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 250L

        @Volatile
        var processAddSeq: Long = 0L
    }
}

@Composable
fun MedicineSearchScreen(
    state: MedicineSearchUiState,
    onIntent: (MedicineSearchIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(YakColors.CardWhite)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "집에서 드시는 상비약·영양제 추가",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            YakCloseIconButton(
                onClick = { onIntent(MedicineSearchIntent.Close) },
                tint = YakColors.TextPrimary,
                modifier = Modifier.testTag(YakTestTags.SEARCH_CLOSE_BTN),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (state.alarmEnabled) YakColors.SafeGreenTint else YakColors.CanvasBg,
                        RoundedCornerShape(12.dp),
                    )
                    .border(
                        width = if (state.alarmEnabled) 1.5.dp else 1.dp,
                        color = if (state.alarmEnabled) YakColors.SafeGreen else YakColors.BorderSubtle,
                        shape = RoundedCornerShape(12.dp),
                    )
                    .selectable(
                        selected = state.alarmEnabled,
                        role = Role.RadioButton,
                        onClick = { onIntent(MedicineSearchIntent.SelectAlarmMode(true)) },
                    )
                    .padding(horizontal = 10.dp, vertical = 10.dp)
                    .testTag(YakTestTags.SEARCH_ALARM_DAILY_BTN),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "⏰ 매일 아침 알람",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (state.alarmEnabled) YakColors.OnSafeGreenTint else YakColors.TextSecondary,
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (!state.alarmEnabled) YakColors.SafeGreenTint else YakColors.CanvasBg,
                        RoundedCornerShape(12.dp),
                    )
                    .border(
                        width = if (!state.alarmEnabled) 1.5.dp else 1.dp,
                        color = if (!state.alarmEnabled) YakColors.SafeGreen else YakColors.BorderSubtle,
                        shape = RoundedCornerShape(12.dp),
                    )
                    .selectable(
                        selected = !state.alarmEnabled,
                        role = Role.RadioButton,
                        onClick = { onIntent(MedicineSearchIntent.SelectAlarmMode(false)) },
                    )
                    .padding(horizontal = 10.dp, vertical = 10.dp)
                    .testTag(YakTestTags.SEARCH_ALARM_PRN_BTN),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "🔕 알람 없음 (필요시)",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (!state.alarmEnabled) YakColors.OnSafeGreenTint else YakColors.TextSecondary,
                )
            }
        }

        OutlinedTextField(
            value = state.query,
            onValueChange = { onIntent(MedicineSearchIntent.QueryChanged(it)) },
            placeholder = { Text("초성으로 검색 (예: ㅌㅇㄹㄴ)", color = YakColors.TextMuted) },
            singleLine = true,
            colors = TextFieldDefaults.outlinedTextFieldColors(
                textColor = YakColors.TextPrimary,
                cursorColor = YakColors.SafeGreen,
                focusedBorderColor = YakColors.SafeGreen,
                unfocusedBorderColor = YakColors.BorderSubtle,
                placeholderColor = YakColors.TextMuted,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(YakTestTags.SEARCH_INPUT),
        )

        if (state.isSearching) {
            Text(
                text = "식약처 의약품·건강기능식품 검색 중...",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextSecondary,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!state.isSearching && state.results.isEmpty() && state.query.trim().length >= 2) {
                Text(
                    text = "일치하는 의약품·영양제를 찾지 못했어요. 제품명 2글자 이상으로 다시 검색해 보세요.",
                    fontSize = 13.sp,
                    color = YakColors.TextMuted,
                )
            }
            state.results.take(20).forEach { drug ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(drug.name, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = YakColors.TextPrimary)
                        Text("${drug.ingredientName} · ${drug.oneLineEfficacy}", fontSize = 12.sp, color = YakColors.TextSecondary)
                    }
                    Box(
                        modifier = Modifier
                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "${drug.name} 추가",
                            ) { onIntent(MedicineSearchIntent.AddDrug(drug)) }
                            .padding(vertical = 6.dp)
                            .testTag("${YakTestTags.SEARCH_RESULT_ADD_PREFIX}${drug.itemSeq}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(YakColors.SafeGreenTint)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "+ 추가",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.OnSafeGreenTint,
                            )
                        }
                    }
                }
            }
        }
    }
}
