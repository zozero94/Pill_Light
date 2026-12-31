package zero.pilllight.feature.medicinesearch

import androidx.lifecycle.viewModelScope
import kotlin.concurrent.Volatile
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.AddDrugToBagOutcome
import zero.pilllight.core.model.BagDrugRef
import zero.pilllight.core.model.DosageSchedule
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.DurAlertType
import zero.pilllight.core.model.DurSignal
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.clockTime
import zero.pilllight.core.mvi.ClockProvider
import zero.pilllight.core.mvi.MviViewModel
import zero.pilllight.domain.repository.AlarmScheduler
import zero.pilllight.domain.repository.DrugCatalogRepository
import zero.pilllight.domain.repository.MedicationRepository
import zero.pilllight.domain.usecase.EvaluateDurSignalUseCase
import zero.pilllight.domain.usecase.SearchDrugsByChoseongUseCase
import zero.pilllight.domain.usecase.isDuplicateDrugFields
import zero.pilllight.domain.usecase.isDuplicateDrugInBag

private const val MAX_DISPLAY_RESULTS = 20
internal const val MAX_QUERY_LENGTH = 40
private const val MAX_BACKGROUND_HEAL_COUNT = 3
class MedicineSearchViewModel(
    private val searchDrugsUseCase: SearchDrugsByChoseongUseCase,
    private val medicationRepository: MedicationRepository,
    private val clockProvider: ClockProvider,
    private val alarmScheduler: AlarmScheduler? = null,
    private val drugCatalogRepository: DrugCatalogRepository? = null,
    purpose: SearchPurpose = SearchPurpose.AddMedication(),
    initialSessionId: Int = 0,
    private val evaluateDurSignalUseCase: EvaluateDurSignalUseCase? = null,
) : MviViewModel<MedicineSearchUiState, MedicineSearchIntent, MedicineSearchEffect>(
    initialState = MedicineSearchUiState(sessionId = initialSessionId, purpose = purpose),
) {

    private var searchJob: Job? = null
    private val failedHealItemSeqs = mutableSetOf<ItemSeq>()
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

            MedicineSearchIntent.OpenManualAddSheet -> {
                if (currentState.isInteractionLocked) return
                updateState {
                    copy(
                        manualAddSheet = ManualAddSheetState.Visible(),
                        notice = MedicineSearchNotice.None,
                    )
                }
            }

            is MedicineSearchIntent.UpdateManualAddInput -> {
                if (currentState.isInteractionLocked) return
                val sanitized = intent.text
                    .replace('\n', ' ')
                    .replace('\r', ' ')
                    .take(MAX_QUERY_LENGTH)
                updateState {
                    val sheet = manualAddSheet as? ManualAddSheetState.Visible ?: return@updateState this
                    copy(
                        manualAddSheet = sheet.copy(input = sanitized, notice = MedicineSearchNotice.None),
                        notice = MedicineSearchNotice.None,
                    )
                }
            }

            MedicineSearchIntent.ClearManualAddInput -> {
                if (currentState.isInteractionLocked) return
                updateState {
                    val sheet = manualAddSheet as? ManualAddSheetState.Visible ?: return@updateState this
                    copy(
                        manualAddSheet = sheet.copy(input = "", notice = MedicineSearchNotice.None),
                        notice = MedicineSearchNotice.None,
                    )
                }
            }

            MedicineSearchIntent.DismissManualAddSheet -> {
                if (currentState.isInteractionLocked) return
                updateState {
                    copy(manualAddSheet = ManualAddSheetState.Hidden)
                }
            }

            MedicineSearchIntent.SubmitManualAddSheet -> {
                if (currentState.isInteractionLocked) return
                val sheet = currentState.manualAddSheet as? ManualAddSheetState.Visible ?: return
                if (!sheet.canSubmit) return
                val token = Random.nextLong(0L, Long.MAX_VALUE).toString(36)
                val customDrug = DrugSummary.manualCustom(name = sheet.normalizedName, token = token)
                submitDrug(customDrug)
            }

            MedicineSearchIntent.Close -> {
                val isInProgress = currentState.selectionState is DrugSelectionState.CheckingLocal ||
                    currentState.selectionState is DrugSelectionState.Submitting
                if (isInProgress) return
                if (currentState.isManualAddSheetOpen) {
                    updateState {
                        copy(manualAddSheet = ManualAddSheetState.Hidden)
                    }
                    return
                }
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
            ).withNotice(MedicineSearchNotice.None)
        }
        addJob = viewModelScope.launch {
            try {
                if (purpose is SearchPurpose.AddToBag) {
                    val groupMeds = medicationRepository.getActiveMedications()
                        .filter { !it.isCompleted && it.effectiveCardGroupId == purpose.cardGroupId }
                    if (currentState.sessionId != capturedSessionId) return@launch
                    if (groupMeds.isEmpty()) {
                        updateState { withNotice(MedicineSearchNotice.BagNotFound) }
                        return@launch
                    }
                    if (isDuplicateDrugInBag(groupMeds.map(ActiveMedication::drug), originalDrug)) {
                        updateState {
                            withNotice(MedicineSearchNotice.AlreadyInBag(originalDrug.name))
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
                                manualAddSheet = ManualAddSheetState.Hidden,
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
                                manualAddSheet = ManualAddSheetState.Hidden,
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
                        val existingActiveMeds = medicationRepository.getActiveMedications()
                            .filter { !it.isCompleted }
                        when (
                            medicationRepository.addDrugToCardGroup(
                                cardGroupId = purpose.cardGroupId,
                                drug = resolvedDrug,
                            )
                        ) {
                            AddDrugToBagOutcome.Added -> {
                                val (durSignal, durAlertSummary) = evaluateDurAndHealForAddedDrug(
                                    resolvedDrug = resolvedDrug,
                                    existingActiveMeds = existingActiveMeds,
                                )
                                if (currentState.sessionId == capturedSessionId) {
                                    updateState {
                                        copy(
                                            manualAddSheet = ManualAddSheetState.Hidden,
                                            selectionState = DrugSelectionState.Completed(
                                                itemSeq = originalDrug.itemSeq,
                                                result = DrugSelectionResult.Added(
                                                    drugName = resolvedDrug.name,
                                                    durSignal = durSignal,
                                                    durAlertSummary = durAlertSummary,
                                                ),
                                            ),
                                        )
                                    }
                                    sendEffect(
                                        MedicineSearchEffect.DrugAdded(
                                            sessionId = capturedSessionId,
                                            drugName = resolvedDrug.name,
                                            durSignal = durSignal,
                                            durAlertSummary = durAlertSummary,
                                        ),
                                    )
                                }
                            }

                            AddDrugToBagOutcome.AlreadyExists -> {
                                if (currentState.sessionId == capturedSessionId) {
                                    updateState {
                                        withNotice(MedicineSearchNotice.AlreadyInBag(resolvedDrug.name))
                                    }
                                }
                            }

                            AddDrugToBagOutcome.BagNotFound -> {
                                if (currentState.sessionId == capturedSessionId) {
                                    updateState {
                                        withNotice(MedicineSearchNotice.BagNotFound)
                                    }
                                }
                            }
                        }
                        return@launch
                    }

                    is SearchPurpose.AddMedication -> {
                        val existingActiveMeds = medicationRepository.getActiveMedications()
                            .filter { !it.isCompleted }
                        val (durSignal, durAlertSummary) = evaluateDurAndHealForAddedDrug(
                            resolvedDrug = resolvedDrug,
                            existingActiveMeds = existingActiveMeds,
                        )
                        if (currentState.sessionId != capturedSessionId) return@launch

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
                                    manualAddSheet = ManualAddSheetState.Hidden,
                                    selectionState = DrugSelectionState.Completed(
                                        itemSeq = originalDrug.itemSeq,
                                        result = DrugSelectionResult.Added(
                                            drugName = resolvedDrug.name,
                                            durSignal = durSignal,
                                            durAlertSummary = durAlertSummary,
                                            scheduledAlarm = purpose.useDailyMorningAlarm,
                                        ),
                                    ),
                                )
                            }
                            sendEffect(
                                MedicineSearchEffect.DrugAdded(
                                    sessionId = capturedSessionId,
                                    drugName = resolvedDrug.name,
                                    durSignal = durSignal,
                                    durAlertSummary = durAlertSummary,
                                    scheduledAlarm = purpose.useDailyMorningAlarm,
                                ),
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                if (currentState.sessionId == capturedSessionId) {
                    updateState { withNotice(MedicineSearchNotice.SaveFailed) }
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

    private suspend fun evaluateDurAndHealForAddedDrug(
        resolvedDrug: DrugSummary,
        existingActiveMeds: List<ActiveMedication>,
    ): Pair<DurSignal, String?> {
        val evaluator = evaluateDurSignalUseCase ?: return DurSignal.SAFE to null
        if (existingActiveMeds.isEmpty()) return DurSignal.SAFE to null

        val healedByItemSeq = HashMap<ItemSeq, DrugSummary>()
        val catalog = drugCatalogRepository
        if (resolvedDrug.isMfdsVerified && catalog != null) {
            val healCandidates = existingActiveMeds
                .filter { med ->
                    med.drug.isMfdsVerified &&
                        med.drug.ingredientCode.value.startsWith("MFDS_") &&
                        med.drug.itemSeq !in failedHealItemSeqs
                }
                .distinctBy { it.drug.itemSeq }
                .take(MAX_BACKGROUND_HEAL_COUNT)

            if (healCandidates.isNotEmpty()) {
                val results = withTimeoutOrNull(3.seconds) {
                    coroutineScope {
                        healCandidates.map { med ->
                            async {
                                val healed = try {
                                    catalog.enrichDrugForRegistration(med.drug)
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (_: Throwable) {
                                    med.drug
                                }
                                med to healed
                            }
                        }.awaitAll()
                    }
                }.orEmpty()

                val attemptedSeqs = healCandidates.map { it.drug.itemSeq }.toSet()
                val succeededSeqs = mutableSetOf<ItemSeq>()
                for ((med, healed) in results) {
                    val stillUnresolved = healed.ingredientCode.value.startsWith("MFDS_")
                    if (!stillUnresolved && healed != med.drug) {
                        succeededSeqs += med.drug.itemSeq
                        healedByItemSeq[med.drug.itemSeq] = healed
                        try {
                            medicationRepository.updateMedication(med.copy(drug = healed))
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            // Best-effort heal must not block registration
                        }
                    } else if (!stillUnresolved) {
                        succeededSeqs += med.drug.itemSeq
                    }
                }
                failedHealItemSeqs.addAll(attemptedSeqs - succeededSeqs)
            }
        }

        val refreshedExistingDrugs = existingActiveMeds.map { med ->
            healedByItemSeq[med.drug.itemSeq] ?: med.drug
        }
        val durCheck = try {
            evaluator(listOf(resolvedDrug), refreshedExistingDrugs)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
        val topAlert = durCheck?.alerts?.firstOrNull()
        val durSignal = durCheck?.overallSignal ?: DurSignal.SAFE
        val durAlertSummary = if (topAlert != null) {
            when {
                topAlert.severity == DurSignal.DANGER ->
                    "주의: '${topAlert.conflictingDrugName}'와(과) 병용금기 조합이에요"
                topAlert.type == DurAlertType.EFFICACY_DUPLICATE ->
                    "주의: '${topAlert.conflictingDrugName}'와(과) 같은 계열 약이에요"
                else ->
                    "주의: '${topAlert.conflictingDrugName}'와(과) 성분이 겹쳐요"
            }
        } else {
            null
        }
        return durSignal to durAlertSummary
    }

    private fun rejectIfAlreadyInScannedBag(
        existingDrugs: List<BagDrugRef>,
        drug: DrugSummary,
    ): Boolean {
        if (!isDuplicateDrugFields(existingDrugs, drug.itemSeq, drug.name)) return false
        updateState { withNotice(MedicineSearchNotice.AlreadyInBag(drug.name)) }
        return true
    }

    private companion object {
        val SEARCH_DEBOUNCE: Duration = 400.milliseconds

        @Volatile
        var processAddSeq: Long = 0L
    }
}
