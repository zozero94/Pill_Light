package zero.friends.pilllight.feature.medicinesearch

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.material.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import kotlin.concurrent.Volatile
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import zero.friends.pilllight.core.designsystem.PillThumbnail
import zero.friends.pilllight.core.designsystem.YakCloseIconButton
import zero.friends.pilllight.core.designsystem.YakColors
import zero.friends.pilllight.core.designsystem.YakInputClearButton
import zero.friends.pilllight.core.designsystem.YakLoadingDialog
import zero.friends.pilllight.core.designsystem.YakLoadingDialogState
import zero.friends.pilllight.core.designsystem.YakTestTags
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.AddDrugToBagOutcome
import zero.friends.pilllight.core.model.CardGroupId
import zero.friends.pilllight.core.model.DosageSchedule
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.FolderId
import zero.friends.pilllight.core.model.ItemSeq
import zero.friends.pilllight.core.model.MedicationId
import zero.friends.pilllight.core.model.PrescriptionId
import zero.friends.pilllight.core.model.clockTime
import zero.friends.pilllight.core.mvi.ClockProvider
import zero.friends.pilllight.core.mvi.MviViewModel
import zero.friends.pilllight.core.mvi.UiEffect
import zero.friends.pilllight.core.mvi.UiIntent
import zero.friends.pilllight.core.mvi.UiState
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.DrugCatalogRepository
import zero.friends.pilllight.domain.repository.MedicationRepository
import zero.friends.pilllight.domain.usecase.SearchDrugsByChoseongUseCase
import zero.friends.pilllight.domain.usecase.isDuplicateDrugInBag

sealed interface SearchPurpose {
    data class AddMedication(
        val targetFolderId: FolderId? = null,
        val useDailyMorningAlarm: Boolean = true,
    ) : SearchPurpose

    data class AddToBag(
        val cardGroupId: CardGroupId,
    ) : SearchPurpose

    data class ReplaceScannedDrug(
        val targetItemSeq: ItemSeq,
        val initialQuery: String = "",
    ) : SearchPurpose
}

sealed interface DrugSelectionState {
    data object Idle : DrugSelectionState
    data class Submitting(val itemSeq: ItemSeq) : DrugSelectionState
    data class Completed(val itemSeq: ItemSeq) : DrugSelectionState
}

sealed interface MedicineSearchContentState {
    data object EmptyQuery : MedicineSearchContentState
    data object QueryTooShort : MedicineSearchContentState
    data class Searching(val previousItems: List<DrugSummary> = emptyList()) : MedicineSearchContentState
    data object NoResults : MedicineSearchContentState
    data class Results(val items: List<DrugSummary>) : MedicineSearchContentState
}

sealed interface MedicineSearchNotice {
    data object None : MedicineSearchNotice
    data class AlreadyInBag(val drugName: String) : MedicineSearchNotice
    data object BagNotFound : MedicineSearchNotice
    data object SaveFailed : MedicineSearchNotice
}

data class MedicineSearchUiState(
    val sessionId: Int = 0,
    val purpose: SearchPurpose = SearchPurpose.AddMedication(),
    val query: String = "",
    val contentState: MedicineSearchContentState = MedicineSearchContentState.EmptyQuery,
    val selectionState: DrugSelectionState = DrugSelectionState.Idle,
    val notice: MedicineSearchNotice = MedicineSearchNotice.None,
) : UiState {
    val isReplaceMode: Boolean
        get() = purpose is SearchPurpose.ReplaceScannedDrug

    val isInteractionLocked: Boolean
        get() = selectionState !is DrugSelectionState.Idle

    val loadingDialogState: YakLoadingDialogState
        get() = when (selectionState) {
            DrugSelectionState.Idle -> YakLoadingDialogState.Hidden
            is DrugSelectionState.Submitting,
            is DrugSelectionState.Completed,
            -> when (purpose) {
                is SearchPurpose.ReplaceScannedDrug -> YakLoadingDialogState.Visible(
                    title = "바꿀 약 정보를 확인하고 있어요",
                    subtitle = "성분과 안전 정보를 불러오는 중",
                )
                is SearchPurpose.AddToBag -> YakLoadingDialogState.Visible(
                    title = "약봉투에 담고 있어요",
                    subtitle = "성분과 안전 정보를 확인하는 중",
                )
                is SearchPurpose.AddMedication -> YakLoadingDialogState.Visible(
                    title = "약 정보를 확인하고 있어요",
                    subtitle = "성분과 안전 정보를 불러오는 중",
                )
            }
        }
}

sealed interface MedicineSearchIntent : UiIntent {
    data class ResetSession(val sessionId: Int, val purpose: SearchPurpose) : MedicineSearchIntent
    data class QueryChanged(val query: String) : MedicineSearchIntent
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
                if (currentState.selectionState !is DrugSelectionState.Idle) return
                val query = intent.query.replace('\n', ' ').replace('\r', ' ').take(MAX_QUERY_LENGTH)
                val trimmed = query.trim()
                searchJob?.cancel()
                if (trimmed.isEmpty()) {
                    searchJob = null
                    updateState {
                        copy(
                            query = query,
                            contentState = MedicineSearchContentState.EmptyQuery,
                            notice = MedicineSearchNotice.None,
                        )
                    }
                    return
                }
                if (trimmed.length < 2) {
                    searchJob = null
                    updateState {
                        copy(
                            query = query,
                            contentState = MedicineSearchContentState.QueryTooShort,
                            notice = MedicineSearchNotice.None,
                        )
                    }
                    return
                }
                val previousItems = when (val content = currentState.contentState) {
                    is MedicineSearchContentState.Results -> content.items
                    is MedicineSearchContentState.Searching -> content.previousItems
                    MedicineSearchContentState.EmptyQuery,
                    MedicineSearchContentState.QueryTooShort,
                    MedicineSearchContentState.NoResults,
                    -> emptyList()
                }
                updateState {
                    copy(
                        query = query,
                        contentState = MedicineSearchContentState.Searching(previousItems),
                        notice = MedicineSearchNotice.None,
                    )
                }
                searchJob = viewModelScope.launch {
                    delay(SEARCH_DEBOUNCE)
                    val matched = searchDrugsUseCase(query)
                    updateState {
                        if (this.query != query) {
                            this
                        } else {
                            copy(
                                contentState = if (matched.isEmpty()) {
                                    MedicineSearchContentState.NoResults
                                } else {
                                    MedicineSearchContentState.Results(matched)
                                },
                            )
                        }
                    }
                }
            }

            is MedicineSearchIntent.AddDrug -> {
                if (currentState.selectionState !is DrugSelectionState.Idle) return
                val capturedSessionId = currentState.sessionId
                val purpose = currentState.purpose
                val originalDrug = intent.drug
                updateState {
                    copy(
                        selectionState = DrugSelectionState.Submitting(originalDrug.itemSeq),
                        notice = MedicineSearchNotice.None,
                    )
                }
                addJob = viewModelScope.launch {
                    try {
                        if (purpose is SearchPurpose.AddToBag) {
                            val groupMeds = medicationRepository.getActiveMedications()
                                .filter { !it.isCompleted && it.effectiveCardGroupId == purpose.cardGroupId }
                            if (currentState.sessionId != capturedSessionId) return@launch
                            if (groupMeds.isEmpty()) {
                                updateState { copy(notice = MedicineSearchNotice.BagNotFound) }
                                return@launch
                            }
                            if (isDuplicateDrugInBag(groupMeds.map { it.drug }, originalDrug)) {
                                updateState {
                                    copy(notice = MedicineSearchNotice.AlreadyInBag(originalDrug.name))
                                }
                                return@launch
                            }
                        }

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
                                updateState {
                                    copy(selectionState = DrugSelectionState.Completed(originalDrug.itemSeq))
                                }
                                sendEffect(
                                    MedicineSearchEffect.DrugSelectedForReplace(
                                        sessionId = capturedSessionId,
                                        targetItemSeq = purpose.targetItemSeq,
                                        drug = resolvedDrug,
                                    ),
                                )
                                return@launch
                            }

                            is SearchPurpose.AddToBag -> {
                                when (
                                    medicationRepository.addDrugToCardGroup(
                                        cardGroupId = purpose.cardGroupId,
                                        drug = resolvedDrug,
                                    )
                                ) {
                                    AddDrugToBagOutcome.Added -> {
                                        if (currentState.sessionId == capturedSessionId) {
                                            updateState {
                                                copy(selectionState = DrugSelectionState.Completed(originalDrug.itemSeq))
                                            }
                                            sendEffect(
                                                MedicineSearchEffect.DrugAdded(capturedSessionId, resolvedDrug.name),
                                            )
                                        }
                                    }

                                    AddDrugToBagOutcome.AlreadyExists -> {
                                        if (currentState.sessionId == capturedSessionId) {
                                            updateState {
                                                copy(notice = MedicineSearchNotice.AlreadyInBag(resolvedDrug.name))
                                            }
                                        }
                                    }

                                    AddDrugToBagOutcome.BagNotFound -> {
                                        if (currentState.sessionId == capturedSessionId) {
                                            updateState {
                                                copy(notice = MedicineSearchNotice.BagNotFound)
                                            }
                                        }
                                    }
                                }
                                return@launch
                            }

                            is SearchPurpose.AddMedication -> {
                                val seq = ++processAddSeq
                                val suffix = Random.nextInt(1000, 10000)
                                val nowMin = clockProvider.nowEpochMinutes()
                                val (localHour, localMinute) = clockProvider.currentHourMinute()
                                val todayLocalStart = nowMin - clockTime(localHour, localMinute)
                                val tomorrowMorning = todayLocalStart + 1.days + 8.hours
                                val rxId = PrescriptionId("home-${resolvedDrug.itemSeq}-$nowMin-$seq-$suffix")
                                if (purpose.useDailyMorningAlarm) {
                                    val alarms = (0 until 30).map { day -> tomorrowMorning + day.days }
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
                                    updateState {
                                        copy(selectionState = DrugSelectionState.Completed(originalDrug.itemSeq))
                                    }
                                    sendEffect(MedicineSearchEffect.DrugAdded(capturedSessionId, resolvedDrug.name))
                                }
                            }
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        if (currentState.sessionId == capturedSessionId) {
                            updateState { copy(notice = MedicineSearchNotice.SaveFailed) }
                        }
                    } finally {
                        if (
                            currentState.sessionId == capturedSessionId &&
                            currentState.selectionState is DrugSelectionState.Submitting
                        ) {
                            updateState { copy(selectionState = DrugSelectionState.Idle) }
                        }
                    }
                }
            }

            MedicineSearchIntent.Close -> {
                if (currentState.selectionState is DrugSelectionState.Submitting) return
                val capturedSessionId = currentState.sessionId
                addJob?.cancel()
                addJob = null
                updateState { copy(selectionState = DrugSelectionState.Idle) }
                sendEffect(MedicineSearchEffect.Dismiss(capturedSessionId))
            }
        }
    }

    private companion object {
        val SEARCH_DEBOUNCE: Duration = 400.milliseconds
        const val MAX_QUERY_LENGTH = 40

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
    val focusManager = LocalFocusManager.current
    LaunchedEffect(state.isInteractionLocked) {
        if (state.isInteractionLocked) {
            focusManager.clearFocus()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(YakColors.CardWhite)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .imePadding()
                .padding(20.dp)
                .then(
                    if (state.isInteractionLocked) {
                        Modifier.clearAndSetSemantics { hideFromAccessibility() }
                    } else {
                        Modifier
                    },
                ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when (state.purpose) {
                        is SearchPurpose.ReplaceScannedDrug -> "약 이름 찾아 바꾸기"
                        is SearchPurpose.AddToBag -> "이 약봉투에 약 추가"
                        is SearchPurpose.AddMedication -> "약·영양제 추가"
                    },
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.TextPrimary,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                YakCloseIconButton(
                    onClick = { onIntent(MedicineSearchIntent.Close) },
                    enabled = !state.isInteractionLocked,
                    tint = YakColors.TextPrimary,
                    modifier = Modifier.testTag(YakTestTags.SEARCH_CLOSE_BTN),
                )
            }

            OutlinedTextField(
                value = state.query,
                onValueChange = { onIntent(MedicineSearchIntent.QueryChanged(it)) },
                enabled = !state.isInteractionLocked,
                placeholder = {
                    Text(
                        text = "제품명·성분명·초성 검색 (예: 타이레놀, ㅌㅇㄹㄴ)",
                        color = YakColors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                trailingIcon = if (state.query.isNotEmpty()) {
                    {
                        YakInputClearButton(
                            onClick = { onIntent(MedicineSearchIntent.QueryChanged("")) },
                            enabled = !state.isInteractionLocked,
                            contentDescription = "검색어 지우기",
                            modifier = Modifier.testTag(YakTestTags.SEARCH_CLEAR_BTN),
                        )
                    }
                } else {
                    null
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

        val noticeText = when (val notice = state.notice) {
            MedicineSearchNotice.None -> null
            is MedicineSearchNotice.AlreadyInBag -> "'${notice.drugName}'은(는) 이미 이 약봉투에 들어 있어요"
            MedicineSearchNotice.BagNotFound -> "약봉투를 찾을 수 없어요"
            MedicineSearchNotice.SaveFailed -> "저장 중 문제가 생겼어요. 잠시 후 다시 시도해 주세요"
        }
        noticeText?.let { message ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(YakColors.WarnYellowTint)
                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                    .testTag(YakTestTags.SEARCH_DUPLICATE_NOTICE)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(
                    text = message,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.OnWarnYellowTint,
                )
            }
        }

        if (state.contentState is MedicineSearchContentState.Searching) {
            Text(
                text = "식약처 의약품·건강기능식품 검색 중...",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextSecondary,
            )
        }

        val displayResults = when (val content = state.contentState) {
            is MedicineSearchContentState.Results -> content.items
            is MedicineSearchContentState.Searching -> content.previousItems
            MedicineSearchContentState.EmptyQuery,
            MedicineSearchContentState.QueryTooShort,
            MedicineSearchContentState.NoResults,
            -> emptyList()
        }
        val emptyMessage: Pair<String, String>? = when (state.contentState) {
            MedicineSearchContentState.EmptyQuery -> when (state.purpose) {
                is SearchPurpose.ReplaceScannedDrug ->
                    "바꿀 약 이름을 입력해 보세요" to "약봉투에 적힌 제품명 2글자 이상을 입력해 주세요"
                is SearchPurpose.AddToBag,
                is SearchPurpose.AddMedication,
                -> "약 이름이나 성분을 입력해 보세요" to "식약처 의약품·영양제를 2글자 이상으로 찾을 수 있어요"
            }
            MedicineSearchContentState.QueryTooShort ->
                "한 글자만 더 입력해 주세요" to "2글자 이상 입력하면 식약처 사전에서 바로 찾아요"
            MedicineSearchContentState.NoResults ->
                "일치하는 의약품·영양제를 찾지 못했어요." to "제품명 2글자 이상으로 다시 검색해 보세요."
            is MedicineSearchContentState.Searching,
            is MedicineSearchContentState.Results,
            -> null
        }
        if (emptyMessage != null) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp),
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
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
            displayResults.take(20).forEach { drug ->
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
                        modifier = Modifier
                            .size(44.dp)
                            .clearAndSetSemantics {},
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
                                enabled = !state.isInteractionLocked,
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
                                text = if (state.isReplaceMode) "선택" else "+ 추가",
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

        YakLoadingDialog(
            state = state.loadingDialogState,
            testTag = YakTestTags.SEARCH_ADDING_OVERLAY,
        )
    }
}

