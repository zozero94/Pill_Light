package zero.friends.pilllight.feature.medicinesearch

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.ui.text.style.TextAlign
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
import zero.friends.pilllight.core.model.DosageSchedule
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.FolderId
import zero.friends.pilllight.core.model.ItemSeq
import zero.friends.pilllight.core.model.MedicationId
import zero.friends.pilllight.core.model.PrescriptionId
import zero.friends.pilllight.core.mvi.ClockProvider
import zero.friends.pilllight.core.mvi.MviViewModel
import zero.friends.pilllight.core.mvi.UiEffect
import zero.friends.pilllight.core.mvi.UiIntent
import zero.friends.pilllight.core.mvi.UiState
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.DrugCatalogRepository
import zero.friends.pilllight.domain.repository.MedicationRepository
import zero.friends.pilllight.domain.usecase.SearchDrugsByChoseongUseCase

sealed interface SearchPurpose {
    data class AddMedication(
        val targetFolderId: FolderId? = null,
        val useDailyMorningAlarm: Boolean = true,
    ) : SearchPurpose

    data class ReplaceScannedDrug(
        val targetItemSeq: ItemSeq,
        val initialQuery: String = "",
    ) : SearchPurpose
}

enum class MedicineSearchFilter {
    ALL,
    MEDICINE,
    SUPPLEMENT,
}

data class MedicineSearchUiState(
    val sessionId: Int = 0,
    val purpose: SearchPurpose = SearchPurpose.AddMedication(),
    val query: String = "",
    val results: List<DrugSummary> = emptyList(),
    val isSearching: Boolean = false,
    val filter: MedicineSearchFilter = MedicineSearchFilter.ALL,
    val addingItemSeq: ItemSeq? = null,
) : UiState {
    val isReplaceMode: Boolean
        get() = purpose is SearchPurpose.ReplaceScannedDrug

    val filteredResults: List<DrugSummary>
        get() = when (filter) {
            MedicineSearchFilter.ALL -> results
            MedicineSearchFilter.SUPPLEMENT -> results.filter { it.isSupplementCategory }
            MedicineSearchFilter.MEDICINE -> results.filterNot { it.isSupplementCategory }
        }
}

sealed interface MedicineSearchIntent : UiIntent {
    data class ResetSession(val sessionId: Int, val purpose: SearchPurpose) : MedicineSearchIntent
    data class QueryChanged(val query: String) : MedicineSearchIntent
    data class SelectFilter(val filter: MedicineSearchFilter) : MedicineSearchIntent
    data class AddDrug(val drug: DrugSummary) : MedicineSearchIntent
    data object Close : MedicineSearchIntent
}

sealed interface MedicineSearchEffect : UiEffect {
    val sessionId: Int
    data class DrugAdded(override val sessionId: Int, val drugName: String) : MedicineSearchEffect
    data class DrugSelectedForReplace(
        override val sessionId: Int,
        val targetItemSeq: ItemSeq,
        val drug: DrugSummary,
    ) : MedicineSearchEffect
    data class Dismiss(override val sessionId: Int) : MedicineSearchEffect
}

class MedicineSearchViewModel(
    private val searchDrugsUseCase: SearchDrugsByChoseongUseCase,
    private val medicationRepository: MedicationRepository,
    private val clockProvider: ClockProvider,
    private val alarmScheduler: AlarmScheduler? = null,
    private val drugCatalogRepository: DrugCatalogRepository? = null,
    purpose: SearchPurpose = SearchPurpose.AddMedication(),
    initialSessionId: Int = 0,
) : MviViewModel<MedicineSearchUiState, MedicineSearchIntent, MedicineSearchEffect>(
    initialState = MedicineSearchUiState(sessionId = initialSessionId, purpose = purpose),
) {

    private var searchJob: Job? = null
    private var addJob: Job? = null

    init {
        val initialQuery = (purpose as? SearchPurpose.ReplaceScannedDrug)?.initialQuery.orEmpty()
        onIntent(MedicineSearchIntent.QueryChanged(initialQuery))
    }

    override fun onIntent(intent: MedicineSearchIntent) {
        when (intent) {
            is MedicineSearchIntent.ResetSession -> {
                if (currentState.sessionId == intent.sessionId) return
                searchJob?.cancel()
                searchJob = null
                addJob?.cancel()
                addJob = null
                val initialQuery = (intent.purpose as? SearchPurpose.ReplaceScannedDrug)?.initialQuery.orEmpty()
                updateState {
                    MedicineSearchUiState(
                        sessionId = intent.sessionId,
                        purpose = intent.purpose,
                        query = initialQuery,
                    )
                }
                onIntent(MedicineSearchIntent.QueryChanged(initialQuery))
            }

            is MedicineSearchIntent.QueryChanged -> {
                val query = intent.query
                val trimmed = query.trim()
                searchJob?.cancel()
                if (trimmed.length < 2) {
                    searchJob = null
                    updateState { copy(query = query, results = emptyList(), isSearching = false) }
                    return
                }
                updateState { copy(query = query, isSearching = true) }
                searchJob = viewModelScope.launch {
                    delay(SEARCH_DEBOUNCE_MS)
                    val matched = searchDrugsUseCase(query)
                    updateState { copy(results = matched, isSearching = false) }
                }
            }

            is MedicineSearchIntent.SelectFilter -> {
                updateState { copy(filter = intent.filter) }
            }

            is MedicineSearchIntent.AddDrug -> {
                if (currentState.addingItemSeq != null) return
                val capturedSessionId = currentState.sessionId
                val purpose = currentState.purpose
                val originalDrug = intent.drug
                updateState { copy(addingItemSeq = originalDrug.itemSeq) }
                addJob = viewModelScope.launch {
                    try {
                        val resolvedDrug = try {
                            drugCatalogRepository?.enrichDrugForRegistration(originalDrug) ?: originalDrug
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            originalDrug
                        }
                        if (currentState.sessionId != capturedSessionId) return@launch
                        when (purpose) {
                            is SearchPurpose.ReplaceScannedDrug -> {
                                sendEffect(
                                    MedicineSearchEffect.DrugSelectedForReplace(
                                        sessionId = capturedSessionId,
                                        targetItemSeq = purpose.targetItemSeq,
                                        drug = resolvedDrug,
                                    ),
                                )
                                return@launch
                            }

                            is SearchPurpose.AddMedication -> {
                                val seq = ++processAddSeq
                                val suffix = Random.nextInt(1000, 10000)
                                val nowMin = clockProvider.nowEpochMinutes()
                                val (localHour, localMinute) = clockProvider.currentHourMinute()
                                val minutesPerDay = 24 * 60L
                                val todayLocalStart = nowMin - (localHour * 60L + localMinute)
                                val tomorrowMorning = todayLocalStart + minutesPerDay + 8 * 60L
                                val rxId = PrescriptionId("home-${resolvedDrug.itemSeq}-$nowMin-$seq-$suffix")
                                if (purpose.useDailyMorningAlarm) {
                                    val alarms = (0 until 30).map { day -> tomorrowMorning + day * minutesPerDay }
                                    medicationRepository.registerPrescriptionSchedule(
                                        medications = listOf(
                                            ActiveMedication(
                                                id = MedicationId(rxId.value),
                                                prescriptionId = rxId,
                                                drug = resolvedDrug,
                                                schedule = DosageSchedule.Scheduled(
                                                    dailyCount = 1,
                                                    remainingDoses = 30,
                                                    totalDoses = 30,
                                                    nextAlarmAt = tomorrowMorning,
                                                ),
                                                mealRelation = "식후 30분",
                                                bagTitle = if (resolvedDrug.efficacyGroup == "영양제") {
                                                    "매일 아침 영양제"
                                                } else {
                                                    resolvedDrug.name
                                                },
                                                folderId = purpose.targetFolderId,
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
                                            id = MedicationId(rxId.value),
                                            prescriptionId = rxId,
                                            drug = resolvedDrug,
                                            schedule = DosageSchedule.AsNeeded,
                                            mealRelation = "필요시 복용",
                                            bagTitle = "${resolvedDrug.efficacyGroup.ifBlank { "상비" }} 상비약",
                                            folderId = purpose.targetFolderId,
                                        ),
                                    )
                                }
                                if (currentState.sessionId == capturedSessionId) {
                                    sendEffect(MedicineSearchEffect.DrugAdded(capturedSessionId, resolvedDrug.name))
                                }
                            }
                        }
                    } finally {
                        if (currentState.sessionId == capturedSessionId) {
                            updateState { copy(addingItemSeq = null) }
                        }
                    }
                }
            }

            MedicineSearchIntent.Close -> {
                val capturedSessionId = currentState.sessionId
                addJob?.cancel()
                addJob = null
                updateState { copy(addingItemSeq = null) }
                sendEffect(MedicineSearchEffect.Dismiss(capturedSessionId))
            }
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
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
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

        OutlinedTextField(
            value = state.query,
            onValueChange = { onIntent(MedicineSearchIntent.QueryChanged(it)) },
            placeholder = {
                Text(
                    text = "제품명·성분명·초성 검색 (예: 타이레놀, ㅌㅇㄹㄴ)",
                    color = YakColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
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
                .horizontalScroll(rememberScrollState())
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
                        .selectable(
                            selected = selected,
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
        val trimmedQuery = state.query.trim()
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val emptyMessage: Pair<String, String>? = when {
                trimmedQuery.isEmpty() && state.isReplaceMode ->
                    "바꿀 약 이름을 입력해 보세요" to "약봉투에 적힌 제품명 2글자 이상을 입력해 주세요"
                trimmedQuery.isEmpty() ->
                    "약 이름이나 성분을 입력해 보세요" to "식약처 의약품·영양제를 2글자 이상으로 찾을 수 있어요"
                trimmedQuery.length == 1 ->
                    "한 글자만 더 입력해 주세요" to "2글자 이상 입력하면 식약처 사전에서 바로 찾아요"
                !state.isSearching && displayResults.isEmpty() ->
                    "일치하는 의약품·영양제를 찾지 못했어요." to "제품명 2글자 이상으로 다시 검색해 보세요."
                else -> null
            }
            if (emptyMessage != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp, horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = emptyMessage.first,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = YakColors.TextPrimary,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = emptyMessage.second,
                        fontSize = 13.sp,
                        color = YakColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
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
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        val normalizedClass = drug.drugClass.trim()
                        if (normalizedClass.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .background(YakColors.SoftSurfaceChip, RoundedCornerShape(999.dp))
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = normalizedClass,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = YakColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Text(
                            text = drug.name,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val detailText = if (drug.oneLineEfficacy.trim() == normalizedClass) {
                            drug.ingredientName
                        } else {
                            listOf(drug.ingredientName, drug.oneLineEfficacy)
                                .map { it.trim() }
                                .filter { it.isNotBlank() }
                                .joinToString(" · ")
                        }
                        if (detailText.isNotBlank()) {
                            Text(
                                text = detailText,
                                fontSize = 12.sp,
                                color = YakColors.TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(
                                enabled = state.addingItemSeq == null,
                                role = Role.Button,
                                onClickLabel = if (state.isReplaceMode) "${drug.name} 선택" else "${drug.name} 추가",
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
