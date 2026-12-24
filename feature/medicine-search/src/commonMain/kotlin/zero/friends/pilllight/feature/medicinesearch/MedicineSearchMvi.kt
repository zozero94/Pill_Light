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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import kotlin.concurrent.Volatile
import kotlin.random.Random
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import zero.friends.pilllight.core.designsystem.YakColors
import zero.friends.pilllight.core.designsystem.YakTestTags
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.mvi.ClockProvider
import zero.friends.pilllight.core.mvi.MviViewModel
import zero.friends.pilllight.core.mvi.UiEffect
import zero.friends.pilllight.core.mvi.UiIntent
import zero.friends.pilllight.core.mvi.UiState
import zero.friends.pilllight.domain.repository.MedicationRepository
import zero.friends.pilllight.domain.usecase.SearchDrugsByChoseongUseCase

data class MedicineSearchUiState(
    val query: String = "",
    val results: List<DrugSummary> = emptyList(),
) : UiState

sealed interface MedicineSearchIntent : UiIntent {
    data class QueryChanged(val query: String) : MedicineSearchIntent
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
) : MviViewModel<MedicineSearchUiState, MedicineSearchIntent, MedicineSearchEffect>(MedicineSearchUiState()) {

    private var searchJob: Job? = null

    init {
        onIntent(MedicineSearchIntent.QueryChanged(""))
    }

    override fun onIntent(intent: MedicineSearchIntent) {
        when (intent) {
            is MedicineSearchIntent.QueryChanged -> {
                updateState { copy(query = intent.query) }
                searchJob?.cancel()
                searchJob = viewModelScope.launch {
                    val matched = searchDrugsUseCase(intent.query)
                    updateState { copy(results = matched) }
                }
            }

            is MedicineSearchIntent.AddDrug -> {
                viewModelScope.launch {
                    val seq = ++processAddSeq
                    val suffix = Random.nextInt(1000, 10000)
                    val nowMin = clockProvider.nowEpochMinutes()
                    val (localHour, localMinute) = clockProvider.currentHourMinute()
                    val minutesPerDay = 24 * 60L
                    val todayLocalStart = nowMin - (localHour * 60L + localMinute)
                    val tomorrowMorning = todayLocalStart + minutesPerDay + 8 * 60L
                    val rxId = "home-${intent.drug.itemSeq}-$nowMin-$seq-$suffix"
                    val alarms = (0 until 10).map { day -> tomorrowMorning + day * minutesPerDay }
                    medicationRepository.registerPrescriptionSchedule(
                        medications = listOf(
                            ActiveMedication(
                                id = rxId,
                                prescriptionId = rxId,
                                drug = intent.drug,
                                remainingDoses = 10,
                                totalDoses = 10,
                                dailyCount = 1,
                                nextAlarmEpochMinute = tomorrowMorning,
                                mealRelation = "식후 30분",
                            ),
                        ),
                        alarmEpochMinutes = alarms,
                        mealRelation = "식후 30분",
                    )
                    sendEffect(MedicineSearchEffect.DrugAdded(intent.drug.name))
                }
            }

            MedicineSearchIntent.Close -> sendEffect(MedicineSearchEffect.Dismiss)
        }
    }

    private companion object {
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
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("집에서 드시는 상비약·영양제 추가", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = YakColors.TextPrimary)
            Text(
                text = "✕",
                fontSize = 18.sp,
                modifier = Modifier
                    .clickable { onIntent(MedicineSearchIntent.Close) }
                    .testTag(YakTestTags.SEARCH_CLOSE_BTN),
            )
        }

        OutlinedTextField(
            value = state.query,
            onValueChange = { onIntent(MedicineSearchIntent.QueryChanged(it)) },
            placeholder = { Text("초성으로 검색 (예: ㅌㅇㄹㄴ)") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(YakTestTags.SEARCH_INPUT),
        )

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            state.results.take(5).forEach { drug ->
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
                            .background(YakColors.SafeGreenTint, RoundedCornerShape(999.dp))
                            .clickable { onIntent(MedicineSearchIntent.AddDrug(drug)) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("${YakTestTags.SEARCH_RESULT_ADD_PREFIX}${drug.itemSeq}"),
                    ) {
                        Text("+ 추가", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = YakColors.SafeGreen)
                    }
                }
            }
        }
    }
}
