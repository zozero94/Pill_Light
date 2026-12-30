package zero.pilllight.feature.medicinesearch

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.material.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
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
import zero.pilllight.core.designsystem.PillThumbnail
import zero.pilllight.core.designsystem.YakCloseIconButton
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakInputClearButton
import zero.pilllight.core.designsystem.YakLoadingDialog
import zero.pilllight.core.designsystem.YakLoadingDialogState
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.designsystem.yakTopSystemBarInsets
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.AddDrugToBagOutcome
import zero.pilllight.core.model.BagDrugRef
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.DosageSchedule
import zero.pilllight.core.model.DrugOrigin
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.FolderId
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.clockTime
import zero.pilllight.core.mvi.ClockProvider
import zero.pilllight.core.mvi.MviViewModel
import zero.pilllight.core.mvi.UiEffect
import zero.pilllight.core.mvi.UiIntent
import zero.pilllight.core.mvi.UiState
import zero.pilllight.domain.repository.AlarmScheduler
import zero.pilllight.domain.repository.DrugCatalogRepository
import zero.pilllight.domain.repository.MedicationRepository
import zero.pilllight.domain.usecase.ChoseongMatcher
import zero.pilllight.domain.usecase.SearchDrugsByChoseongUseCase
import zero.pilllight.domain.usecase.isDuplicateDrugFields
import zero.pilllight.domain.usecase.isDuplicateDrugInBag

private const val MAX_DISPLAY_RESULTS = 20

private val NoticeCardShape = RoundedCornerShape(12.dp)
private val ResultCardShape = RoundedCornerShape(14.dp)
private val ResultChipShape = RoundedCornerShape(999.dp)

private val ReplaceLoadingDialogState = YakLoadingDialogState.Visible(
    title = "바꿀 약 정보를 확인하고 있어요",
    subtitle = "성분과 안전 정보를 불러오는 중",
)
private val AddToBagLoadingDialogState = YakLoadingDialogState.Visible(
    title = "약봉투에 담고 있어요",
    subtitle = "성분과 안전 정보를 확인하는 중",
)
private val AddMedicationLoadingDialogState = YakLoadingDialogState.Visible(
    title = "약 정보를 확인하고 있어요",
    subtitle = "성분과 안전 정보를 불러오는 중",
)

sealed interface SearchPurpose {
    data class AddMedication(
        val targetFolderId: FolderId? = null,
        val useDailyMorningAlarm: Boolean = true,
    ) : SearchPurpose

    data class AddToBag(
        val cardGroupId: CardGroupId,
    ) : SearchPurpose

    data class AddToScannedBag(
        val existingDrugs: List<BagDrugRef> = emptyList(),
    ) : SearchPurpose

    data class ReplaceScannedDrug(
        val targetItemSeq: ItemSeq,
        val initialQuery: String = "",
        val existingDrugs: List<BagDrugRef> = emptyList(),
    ) : SearchPurpose
}

sealed interface DrugSelectionResult {
    data class Added(val drugName: String) : DrugSelectionResult
    data class SelectedForScannedBag(val drug: DrugSummary) : DrugSelectionResult
    data class Replaced(val targetItemSeq: ItemSeq, val drug: DrugSummary) : DrugSelectionResult
}

sealed interface DrugSelectionState {
    data object Idle : DrugSelectionState
    data class CheckingLocal(val itemSeq: ItemSeq) : DrugSelectionState
    data class Submitting(val itemSeq: ItemSeq) : DrugSelectionState
    data class Completed(val itemSeq: ItemSeq, val result: DrugSelectionResult) : DrugSelectionState
}

sealed interface MedicineSearchContentState {
    val currentItems: List<DrugSummary>
        get() = when (this) {
            is Results -> items
            is Searching -> previousItems
            EmptyQuery,
            QueryTooShort,
            NoResults,
            -> emptyList()
        }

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

    val manualAddName: String
        get() = ChoseongMatcher.normalizeManualDrugName(query)

    val canManualAdd: Boolean
        get() = ChoseongMatcher.isValidManualDrugName(manualAddName) &&
            (contentState is MedicineSearchContentState.NoResults ||
                contentState is MedicineSearchContentState.Results)

    val isInteractionLocked: Boolean
        get() = selectionState !is DrugSelectionState.Idle

    val shouldShowLoadingDialog: Boolean
        get() = selectionState is DrugSelectionState.Submitting ||
            selectionState is DrugSelectionState.Completed
}

internal fun MedicineSearchUiState.toLoadingDialogState(): YakLoadingDialogState =
    if (!shouldShowLoadingDialog) {
        YakLoadingDialogState.Hidden
    } else {
        when (purpose) {
            is SearchPurpose.ReplaceScannedDrug -> ReplaceLoadingDialogState
            is SearchPurpose.AddToBag,
            is SearchPurpose.AddToScannedBag,
            -> AddToBagLoadingDialogState
            is SearchPurpose.AddMedication -> AddMedicationLoadingDialogState
        }
    }

sealed interface MedicineSearchIntent : UiIntent {
    data class ResetSession(val sessionId: Int, val purpose: SearchPurpose) : MedicineSearchIntent
    data class QueryChanged(val query: String) : MedicineSearchIntent
    data class AddDrug(val drug: DrugSummary) : MedicineSearchIntent
    data object AddCustomNamedDrug : MedicineSearchIntent
    data object Close : MedicineSearchIntent
}

sealed interface MedicineSearchEffect : UiEffect {
    val sessionId: Int
    data class DrugAdded(override val sessionId: Int, val drugName: String) : MedicineSearchEffect
    data class DrugSelectedForScannedBag(
        override val sessionId: Int,
        val drug: DrugSummary,
    ) : MedicineSearchEffect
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
                if (currentState.isInteractionLocked) return
                val capturedSessionId = currentState.sessionId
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
                val previousItems = currentState.contentState.currentItems
                updateState {
                    copy(
                        query = query,
                        contentState = MedicineSearchContentState.Searching(previousItems),
                        notice = MedicineSearchNotice.None,
                    )
                }
                searchJob = viewModelScope.launch {
                    delay(SEARCH_DEBOUNCE)
                    val matched = try {
                        searchDrugsUseCase(query).take(MAX_DISPLAY_RESULTS)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        emptyList()
                    }
                    updateState {
                        if (this.sessionId != capturedSessionId || this.query != query) {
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

            is MedicineSearchIntent.AddDrug -> submitDrug(intent.drug)

            MedicineSearchIntent.AddCustomNamedDrug -> {
                if (currentState.isInteractionLocked || !currentState.canManualAdd) return
                val customName = currentState.manualAddName
                val token = Random.nextLong(0L, Long.MAX_VALUE).toString(36)
                val customDrug = DrugSummary.manualCustom(name = customName, token = token)
                submitDrug(customDrug)
            }

            MedicineSearchIntent.Close -> {
                val isInProgress = currentState.selectionState is DrugSelectionState.CheckingLocal ||
                    currentState.selectionState is DrugSelectionState.Submitting
                if (isInProgress) return
                val capturedSessionId = currentState.sessionId
                searchJob?.cancel()
                searchJob = null
                addJob?.cancel()
                addJob = null
                updateState { copy(selectionState = DrugSelectionState.Idle) }
                sendEffect(MedicineSearchEffect.Dismiss(capturedSessionId))
            }
        }
    }

    private fun submitDrug(originalDrug: DrugSummary) {
        if (currentState.isInteractionLocked) return
        searchJob?.cancel()
        searchJob = null
        val capturedSessionId = currentState.sessionId
        val purpose = currentState.purpose
        val settledContent = when (val content = currentState.contentState) {
            is MedicineSearchContentState.Searching ->
                if (content.previousItems.isEmpty()) {
                    MedicineSearchContentState.EmptyQuery
                } else {
                    MedicineSearchContentState.Results(content.previousItems)
                }
            else -> content
        }
        val initialSelectionState = if (
            purpose is SearchPurpose.AddToBag ||
            purpose is SearchPurpose.AddToScannedBag ||
            (purpose is SearchPurpose.ReplaceScannedDrug && purpose.existingDrugs.isNotEmpty())
        ) {
            DrugSelectionState.CheckingLocal(originalDrug.itemSeq)
        } else {
            DrugSelectionState.Submitting(originalDrug.itemSeq)
        }
        updateState {
            copy(
                contentState = settledContent,
                selectionState = initialSelectionState,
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
                    if (isDuplicateDrugInBag(groupMeds.map(ActiveMedication::drug), originalDrug)) {
                        updateState {
                            copy(notice = MedicineSearchNotice.AlreadyInBag(originalDrug.name))
                        }
                        return@launch
                    }
                    updateState {
                        copy(selectionState = DrugSelectionState.Submitting(originalDrug.itemSeq))
                    }
                } else if (purpose is SearchPurpose.AddToScannedBag) {
                    if (rejectIfAlreadyInScannedBag(purpose.existingDrugs, originalDrug)) return@launch
                    updateState {
                        copy(selectionState = DrugSelectionState.Submitting(originalDrug.itemSeq))
                    }
                } else if (purpose is SearchPurpose.ReplaceScannedDrug && purpose.existingDrugs.isNotEmpty()) {
                    if (rejectIfAlreadyInScannedBag(purpose.existingDrugs, originalDrug)) return@launch
                    updateState {
                        copy(selectionState = DrugSelectionState.Submitting(originalDrug.itemSeq))
                    }
                }

                val resolvedDrug = if (originalDrug.isMfdsVerified) {
                    try {
                        drugCatalogRepository?.enrichDrugForRegistration(originalDrug) ?: originalDrug
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        originalDrug
                    }
                } else {
                    originalDrug
                }
                if (currentState.sessionId != capturedSessionId) return@launch
                when (purpose) {
                    is SearchPurpose.AddToScannedBag -> {
                        if (rejectIfAlreadyInScannedBag(purpose.existingDrugs, resolvedDrug)) return@launch
                        val result = DrugSelectionResult.SelectedForScannedBag(drug = resolvedDrug)
                        updateState {
                            copy(
                                selectionState = DrugSelectionState.Completed(
                                    itemSeq = originalDrug.itemSeq,
                                    result = result,
                                ),
                            )
                        }
                        sendEffect(
                            MedicineSearchEffect.DrugSelectedForScannedBag(
                                sessionId = capturedSessionId,
                                drug = resolvedDrug,
                            ),
                        )
                        return@launch
                    }

                    is SearchPurpose.ReplaceScannedDrug -> {
                        if (purpose.existingDrugs.isNotEmpty() &&
                            rejectIfAlreadyInScannedBag(purpose.existingDrugs, resolvedDrug)
                        ) {
                            return@launch
                        }
                        val result = DrugSelectionResult.Replaced(
                            targetItemSeq = purpose.targetItemSeq,
                            drug = resolvedDrug,
                        )
                        updateState {
                            copy(
                                selectionState = DrugSelectionState.Completed(
                                    itemSeq = originalDrug.itemSeq,
                                    result = result,
                                ),
                            )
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
                                        copy(
                                            selectionState = DrugSelectionState.Completed(
                                                itemSeq = originalDrug.itemSeq,
                                                result = DrugSelectionResult.Added(resolvedDrug.name),
                                            ),
                                        )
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
                                    bagTitle = if (resolvedDrug.isManualCustom) {
                                        resolvedDrug.name
                                    } else {
                                        "${resolvedDrug.efficacyGroup.ifBlank { "상비" }} 상비약"
                                    },
                                    folderId = purpose.targetFolderId,
                                ),
                            )
                        }
                        if (currentState.sessionId == capturedSessionId) {
                            updateState {
                                copy(
                                    selectionState = DrugSelectionState.Completed(
                                        itemSeq = originalDrug.itemSeq,
                                        result = DrugSelectionResult.Added(resolvedDrug.name),
                                    ),
                                )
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
                val isInProgress = currentState.selectionState is DrugSelectionState.CheckingLocal ||
                    currentState.selectionState is DrugSelectionState.Submitting
                if (currentState.sessionId == capturedSessionId && isInProgress) {
                    updateState { copy(selectionState = DrugSelectionState.Idle) }
                }
            }
        }
    }

    private fun rejectIfAlreadyInScannedBag(
        existingDrugs: List<BagDrugRef>,
        drug: DrugSummary,
    ): Boolean {
        if (!isDuplicateDrugFields(existingDrugs, drug.itemSeq, drug.name)) return false
        updateState { copy(notice = MedicineSearchNotice.AlreadyInBag(drug.name)) }
        return true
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
    val keyboardController = LocalSoftwareKeyboardController.current

    var queryFieldValue by remember {
        mutableStateOf(
            TextFieldValue(
                text = state.query,
                selection = TextRange(state.query.length),
            ),
        )
    }
    val currentFieldValue = if (queryFieldValue.text != state.query) {
        TextFieldValue(
            text = state.query,
            selection = TextRange(state.query.length),
            composition = null,
        )
    } else {
        queryFieldValue
    }
    SideEffect {
        if (queryFieldValue != currentFieldValue) {
            queryFieldValue = currentFieldValue
        }
    }

    LaunchedEffect(state.shouldShowLoadingDialog) {
        if (state.shouldShowLoadingDialog) {
            focusManager.clearFocus()
            keyboardController?.hide()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(YakColors.CardWhite)
                .windowInsetsPadding(yakTopSystemBarInsets())
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .imePadding()
                .padding(start = 20.dp, end = 20.dp, top = 20.dp)
                .then(
                    if (state.shouldShowLoadingDialog) {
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
                        is SearchPurpose.AddToBag,
                        is SearchPurpose.AddToScannedBag,
                        -> "이 약봉투에 약 추가"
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
                value = currentFieldValue,
                onValueChange = { next ->
                    if (!state.isInteractionLocked) {
                        queryFieldValue = next
                        if (next.text != state.query) {
                            onIntent(MedicineSearchIntent.QueryChanged(next.text))
                        }
                    }
                },
                enabled = !state.isInteractionLocked,
                placeholder = {
                    Text(
                        text = "제품명·성분명·초성 검색 (예: 타이레놀, ㅌㅇㄹㄴ)",
                        color = YakColors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                trailingIcon = if (currentFieldValue.text.isNotEmpty()) {
                    {
                        YakInputClearButton(
                            onClick = {
                                queryFieldValue = TextFieldValue(
                                    text = "",
                                    selection = TextRange.Zero,
                                    composition = null,
                                )
                                onIntent(MedicineSearchIntent.QueryChanged(""))
                            },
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

            val noticeBanner = when (val notice = state.notice) {
                MedicineSearchNotice.None -> null
                is MedicineSearchNotice.AlreadyInBag -> Triple(
                    "'${notice.drugName}'은(는) 이미 이 약봉투에 들어 있어요",
                    YakColors.WarnYellowTint,
                    YakColors.OnWarnYellowTint,
                )
                MedicineSearchNotice.BagNotFound -> Triple(
                    "약봉투를 찾을 수 없어요",
                    YakColors.DangerRedTint,
                    YakColors.OnDangerRedTint,
                )
                MedicineSearchNotice.SaveFailed -> Triple(
                    "저장 중 문제가 생겼어요. 잠시 후 다시 시도해 주세요",
                    YakColors.DangerRedTint,
                    YakColors.OnDangerRedTint,
                )
            }
            noticeBanner?.let { (message, bgColor, textColor) ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(NoticeCardShape)
                        .background(bgColor)
                        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                        .testTag(YakTestTags.SEARCH_DUPLICATE_NOTICE)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = message,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = textColor,
                    )
                }
            }

            if (state.contentState is MedicineSearchContentState.Searching) {
                Text(
                    text = "식약처 의약품·건강기능식품 검색 중...",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = YakColors.TextSecondary,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }

            val displayResults = state.contentState.currentItems
            val emptyMessage: Pair<String, String>? = when (state.contentState) {
                MedicineSearchContentState.EmptyQuery -> when (state.purpose) {
                    is SearchPurpose.ReplaceScannedDrug ->
                        "바꿀 약 이름을 입력해 보세요" to "약봉투에 적힌 제품명 2글자 이상을 입력해 주세요"
                    is SearchPurpose.AddToBag,
                    is SearchPurpose.AddToScannedBag,
                    is SearchPurpose.AddMedication,
                    -> "약 이름이나 성분을 입력해 보세요" to "식약처 의약품·영양제를 2글자 이상으로 찾을 수 있어요"
                }
                MedicineSearchContentState.QueryTooShort ->
                    "한 글자만 더 입력해 주세요" to "2글자 이상 입력하면 식약처 사전에서 바로 찾아요"
                MedicineSearchContentState.NoResults ->
                    "일치하는 의약품·영양제를 찾지 못했어요" to if (state.canManualAdd) {
                        if (state.isReplaceMode) {
                            "아래 버튼으로 입력한 이름으로 바로 바꿀 수 있어요"
                        } else {
                            "아래 버튼으로 입력한 이름으로 바로 추가할 수 있어요"
                        }
                    } else {
                        "제품명 2글자 이상으로 다시 검색해 보세요"
                    }
                is MedicineSearchContentState.Searching,
                is MedicineSearchContentState.Results,
                -> null
            }

            if (emptyMessage != null) {
                val isNoResults = state.contentState is MedicineSearchContentState.NoResults
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Column(
                            modifier = if (isNoResults) {
                                Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                            } else {
                                Modifier
                            },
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
                        if (isNoResults && state.canManualAdd) {
                            ManualAddDrugCard(
                                drugName = state.manualAddName,
                                isReplaceMode = state.isReplaceMode,
                                enabled = !state.isInteractionLocked,
                                onActionClick = { onIntent(MedicineSearchIntent.AddCustomNamedDrug) },
                            )
                        }
                    }
                    BottomSafeInsetSpacer()
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(
                        items = displayResults,
                        key = { it.itemSeq.value },
                    ) { drug ->
                        MedicineSearchResultRow(
                            drug = drug,
                            isReplaceMode = state.isReplaceMode,
                            enabled = !state.isInteractionLocked,
                            onActionClick = { onIntent(MedicineSearchIntent.AddDrug(drug)) },
                        )
                    }
                    if (state.contentState is MedicineSearchContentState.Results && state.canManualAdd) {
                        item(key = "manual_add_footer") {
                            ManualAddDrugCard(
                                drugName = state.manualAddName,
                                isReplaceMode = state.isReplaceMode,
                                enabled = !state.isInteractionLocked,
                                onActionClick = { onIntent(MedicineSearchIntent.AddCustomNamedDrug) },
                            )
                        }
                    }
                    item(key = "bottom_inset_spacer") {
                        BottomSafeInsetSpacer(extraBottomPaddingDp = 10)
                    }
                }
            }
        }

        YakLoadingDialog(
            state = state.toLoadingDialogState(),
            testTag = YakTestTags.SEARCH_LOADING_DIALOG,
        )
    }
}

@Composable
private fun MedicineSearchResultRow(
    drug: DrugSummary,
    isReplaceMode: Boolean,
    enabled: Boolean,
    onActionClick: () -> Unit,
) {
    val normalizedClass = drug.drugClass.trim()
    val detailText = remember(drug.ingredientName, drug.oneLineEfficacy, normalizedClass) {
        val ingredient = drug.ingredientName.trim()
        val efficacy = drug.oneLineEfficacy.trim()
        when {
            efficacy == normalizedClass -> ingredient
            ingredient.isNotEmpty() && efficacy.isNotEmpty() -> "$ingredient · $efficacy"
            ingredient.isNotEmpty() -> ingredient
            else -> efficacy
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, YakColors.BorderSubtle, ResultCardShape)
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
            if (normalizedClass.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .background(YakColors.SoftSurfaceChip, ResultChipShape)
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
        SearchActionPillButton(
            label = if (isReplaceMode) "선택" else "+ 추가",
            onClickLabel = if (isReplaceMode) "${drug.name} 선택" else "${drug.name} 추가",
            enabled = enabled,
            isPrimaryEmphasis = false,
            testTag = "${YakTestTags.SEARCH_RESULT_ADD_PREFIX}${drug.itemSeq}",
            onClick = onActionClick,
        )
    }
}

@Composable
private fun BottomSafeInsetSpacer(extraBottomPaddingDp: Int = 20) {
    val bottomInset = WindowInsets.navigationBars
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Bottom)
        .exclude(WindowInsets.ime)
    Spacer(
        modifier = Modifier
            .windowInsetsPadding(bottomInset)
            .height(extraBottomPaddingDp.dp),
    )
}

@Composable
private fun SearchActionPillButton(
    label: String,
    onClickLabel: String,
    enabled: Boolean,
    isPrimaryEmphasis: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val bgColor = if (isPrimaryEmphasis) YakColors.SafeGreen else YakColors.SafeGreenTint
    val textColor = if (isPrimaryEmphasis) Color.White else YakColors.OnSafeGreenTint

    Box(
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .testTag(testTag)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClickLabel = onClickLabel,
                onClick = onClick,
            )
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(ResultChipShape)
                .background(bgColor)
                .indication(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = textColor,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun ManualAddDrugCard(
    drugName: String,
    isReplaceMode: Boolean,
    enabled: Boolean,
    onActionClick: () -> Unit,
) {
    val actionHeader = if (isReplaceMode) {
        "입력한 이름으로 직접 바꾸기"
    } else {
        "입력한 이름으로 직접 추가"
    }
    val actionLabel = if (isReplaceMode) "선택" else "+ 추가"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ResultCardShape)
            .background(YakColors.CardInnerRowBg)
            .border(1.dp, YakColors.BorderSubtle, ResultCardShape)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = actionHeader,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.OnSafeGreenTint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = drugName,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "성분 정보 없이 이름으로만 등록해요",
                fontSize = 12.sp,
                color = YakColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        SearchActionPillButton(
            label = actionLabel,
            onClickLabel = "$drugName $actionHeader",
            enabled = enabled,
            isPrimaryEmphasis = true,
            testTag = YakTestTags.SEARCH_MANUAL_ADD_BTN,
            onClick = onActionClick,
        )
    }
}
