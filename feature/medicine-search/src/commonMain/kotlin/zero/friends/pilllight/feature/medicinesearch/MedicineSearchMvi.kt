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
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import kotlin.concurrent.Volatile
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import zero.friends.pilllight.core.designsystem.PillThumbnail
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
import zero.friends.pilllight.domain.repository.DrugCatalogRepository
import zero.friends.pilllight.domain.repository.MedicationRepository
import zero.friends.pilllight.domain.usecase.SearchDrugsByChoseongUseCase

enum class MedicineSearchFilter {
    ALL,
    MEDICINE,
    SUPPLEMENT,
}

data class MedicineSearchUiState(
    val query: String = "",
    val results: List<DrugSummary> = emptyList(),
    val alarmEnabled: Boolean = true,
    val targetFolderId: String? = null,
    val isSearching: Boolean = false,
    val filter: MedicineSearchFilter = MedicineSearchFilter.ALL,
    val addingItemSeq: String? = null,
    val isReplaceMode: Boolean = false,
) : UiState {
    val filteredResults: List<DrugSummary>
        get() = when (filter) {
            MedicineSearchFilter.ALL -> results
            MedicineSearchFilter.SUPPLEMENT -> results.filter {
                it.itemSeq.startsWith("HTFS_") || it.efficacyGroup == "영양제"
            }
            MedicineSearchFilter.MEDICINE -> results.filterNot {
                it.itemSeq.startsWith("HTFS_") || it.efficacyGroup == "영양제"
            }
        }
}

sealed interface MedicineSearchIntent : UiIntent {
    data class SetTargetFolder(val folderId: String?) : MedicineSearchIntent
    data class SetReplaceMode(val enabled: Boolean, val initialQuery: String = "") : MedicineSearchIntent
    data class QueryChanged(val query: String) : MedicineSearchIntent
    data class SelectFilter(val filter: MedicineSearchFilter) : MedicineSearchIntent
    data class SelectAlarmMode(val enabled: Boolean) : MedicineSearchIntent
    data class AddDrug(val drug: DrugSummary) : MedicineSearchIntent
    data object Close : MedicineSearchIntent
}

sealed interface MedicineSearchEffect : UiEffect {
    data class DrugAdded(val drugName: String) : MedicineSearchEffect
    data class DrugSelectedForReplace(val drug: DrugSummary) : MedicineSearchEffect
    data object Dismiss : MedicineSearchEffect
}

class MedicineSearchViewModel(
    private val searchDrugsUseCase: SearchDrugsByChoseongUseCase,
    private val medicationRepository: MedicationRepository,
    private val clockProvider: ClockProvider,
    private val alarmScheduler: AlarmScheduler? = null,
    private val drugCatalogRepository: DrugCatalogRepository? = null,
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

            is MedicineSearchIntent.SetReplaceMode -> {
                updateState { copy(isReplaceMode = intent.enabled) }
                if (intent.initialQuery.isNotBlank()) {
                    onIntent(MedicineSearchIntent.QueryChanged(intent.initialQuery))
                }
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

            is MedicineSearchIntent.SelectFilter -> {
                updateState { copy(filter = intent.filter) }
            }

            is MedicineSearchIntent.SelectAlarmMode -> {
                updateState { copy(alarmEnabled = intent.enabled) }
            }

            is MedicineSearchIntent.AddDrug -> {
                if (currentState.addingItemSeq != null) return
                val useAlarm = currentState.alarmEnabled
                val folderId = currentState.targetFolderId
                val originalDrug = intent.drug
                updateState { copy(addingItemSeq = originalDrug.itemSeq) }
                viewModelScope.launch {
                    try {
                        val resolvedDrug = try {
                            drugCatalogRepository?.enrichDrugForRegistration(originalDrug) ?: originalDrug
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            originalDrug
                        }
                        if (currentState.isReplaceMode) {
                            sendEffect(MedicineSearchEffect.DrugSelectedForReplace(resolvedDrug))
                            return@launch
                        }
                        val seq = ++processAddSeq
                        val suffix = Random.nextInt(1000, 10000)
                        val nowMin = clockProvider.nowEpochMinutes()
                        val (localHour, localMinute) = clockProvider.currentHourMinute()
                        val minutesPerDay = 24 * 60L
                        val todayLocalStart = nowMin - (localHour * 60L + localMinute)
                        val tomorrowMorning = todayLocalStart + minutesPerDay + 8 * 60L
                        val rxId = "home-${resolvedDrug.itemSeq}-$nowMin-$seq-$suffix"
                        if (useAlarm) {
                            val alarms = (0 until 30).map { day -> tomorrowMorning + day * minutesPerDay }
                            medicationRepository.registerPrescriptionSchedule(
                                medications = listOf(
                                    ActiveMedication(
                                        id = rxId,
                                        prescriptionId = rxId,
                                        drug = resolvedDrug,
                                        remainingDoses = 30,
                                        totalDoses = 30,
                                        dailyCount = 1,
                                        nextAlarmEpochMinute = tomorrowMorning,
                                        mealRelation = "식후 30분",
                                        bagTitle = if (resolvedDrug.efficacyGroup == "영양제") {
                                            "매일 아침 영양제"
                                        } else {
                                            resolvedDrug.name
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
                                    drug = resolvedDrug,
                                    remainingDoses = 0,
                                    totalDoses = 0,
                                    dailyCount = 0,
                                    nextAlarmEpochMinute = Long.MAX_VALUE,
                                    mealRelation = "필요시 복용",
                                    bagTitle = "${resolvedDrug.efficacyGroup.ifBlank { "상비" }} 상비약",
                                    alarmEnabled = false,
                                    folderId = folderId,
                                ),
                            )
                        }
                        sendEffect(MedicineSearchEffect.DrugAdded(resolvedDrug.name))
                    } finally {
                        updateState { copy(addingItemSeq = null) }
                    }
                }
            }

            MedicineSearchIntent.Close -> sendEffect(MedicineSearchEffect.Dismiss)
        }
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 400L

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
                text = if (state.isReplaceMode) "약 이름 찾아 바꾸기" else "집에서 드시는 상비약·영양제 추가",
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

        if (!state.isReplaceMode) {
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
        }

        OutlinedTextField(
            value = state.query,
            onValueChange = { onIntent(MedicineSearchIntent.QueryChanged(it)) },
            placeholder = { Text("제품명·성분명·초성 검색 (예: 타이레놀, 비타민C, ㅌㅇㄹㄴ)", color = YakColors.TextMuted) },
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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                Triple(MedicineSearchFilter.ALL, "전체", YakTestTags.SEARCH_FILTER_ALL),
                Triple(MedicineSearchFilter.MEDICINE, "상비약·처방약", YakTestTags.SEARCH_FILTER_MEDICINE),
                Triple(MedicineSearchFilter.SUPPLEMENT, "영양제", YakTestTags.SEARCH_FILTER_SUPPLEMENT),
            ).forEach { (filter, label, tag) ->
                val selected = state.filter == filter
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(
                            role = Role.RadioButton,
                            onClick = { onIntent(MedicineSearchIntent.SelectFilter(filter)) },
                        )
                        .padding(vertical = 6.dp)
                        .testTag(tag),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (selected) YakColors.SafeGreen else YakColors.CanvasBg)
                            .border(
                                width = 1.dp,
                                color = if (selected) YakColors.SafeGreen else YakColors.BorderSubtle,
                                shape = RoundedCornerShape(999.dp),
                            )
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) Color.White else YakColors.TextSecondary,
                        )
                    }
                }
            }
        }

        if (state.isSearching) {
            Text(
                text = "식약처 의약품·건강기능식품 검색 중...",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextSecondary,
            )
        }

        val displayResults = state.filteredResults
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!state.isSearching && displayResults.isEmpty() && state.query.trim().length >= 2) {
                Text(
                    text = "일치하는 의약품·영양제를 찾지 못했어요. 제품명 2글자 이상으로 다시 검색해 보세요.",
                    fontSize = 13.sp,
                    color = YakColors.TextMuted,
                )
            }
            displayResults.take(20).forEach { drug ->
                val isAddingThis = state.addingItemSeq == drug.itemSeq
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PillThumbnail(
                        imageUrl = drug.pillImageUrl,
                        contentDescription = drug.name,
                        containerColor = YakColors.CanvasBg,
                        modifier = Modifier.size(44.dp),
                        drugName = drug.name,
                        cornerRadius = 10.dp,
                        enableZoomOnClick = false,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = drug.name,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${drug.ingredientName} · ${drug.oneLineEfficacy}",
                            fontSize = 12.sp,
                            color = YakColors.TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(
                                enabled = state.addingItemSeq == null,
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
                                text = when {
                                    state.isReplaceMode && isAddingThis -> "선택 중..."
                                    state.isReplaceMode -> "선택"
                                    isAddingThis -> "추가 중..."
                                    else -> "+ 추가"
                                },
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
