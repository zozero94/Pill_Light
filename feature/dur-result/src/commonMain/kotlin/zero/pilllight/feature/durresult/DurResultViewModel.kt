package zero.pilllight.feature.durresult

import androidx.lifecycle.viewModelScope
import kotlin.concurrent.Volatile
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.BagDrugRef
import zero.pilllight.core.model.BagScanError
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.DosageSchedule
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.FirstDoseSlot
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.mvi.ClockProvider
import zero.pilllight.core.mvi.MviViewModel
import zero.pilllight.domain.repository.AlarmScheduler
import zero.pilllight.domain.repository.BagScannerRepository
import zero.pilllight.domain.repository.MedicationRepository
import zero.pilllight.domain.usecase.DoseScheduleCalculator
import zero.pilllight.domain.usecase.EvaluateDurSignalUseCase
import zero.pilllight.domain.usecase.isDuplicateDrugInBag

internal const val MAX_SCANNED_BAG_DRUGS = 20
class DurResultViewModel(
    private val bagScannerRepository: BagScannerRepository,
    private val medicationRepository: MedicationRepository,
    private val evaluateDurSignalUseCase: EvaluateDurSignalUseCase,
    private val alarmScheduler: AlarmScheduler,
    private val clockProvider: ClockProvider,
) : MviViewModel<DurResultUiState, DurResultIntent, DurResultEffect>(DurResultUiState()) {

    private var analyzeJob: Job? = null
    private var reevaluateJob: Job? = null
    private var reevaluationSeq: Int = 0

    override fun onIntent(intent: DurResultIntent) {
        when (intent) {
            DurResultIntent.StartAnalysis -> analyzeCapturedBag()
            DurResultIntent.OnRouletteAnimationFinished -> {
                val p = currentState.phase
                if (p is DurAnalysisPhase.SpinningToResult) {
                    updateState { copy(phase = DurAnalysisPhase.Settled(p.content, p.generation)) }
                }
            }
            is DurResultIntent.SelectFirstDoseSlot -> selectSlot(intent.slot)
            DurResultIntent.OpenCustomScheduleSheet -> {
                if (currentState.phase is DurAnalysisPhase.RegisteringAlarms || currentState.prescription == null) return
                val hm = clockProvider.currentHourMinute()
                val todayDay = DoseScheduleCalculator.todayLocalEpochDay(
                    clockProvider.nowEpochMinutes(),
                    hm,
                )
                updateState {
                    copy(
                        sheetState = DurSheetState.CustomSchedule,
                        todayEpochDay = todayDay,
                        currentMinuteOfDay = hm.first * 60 + hm.second,
                    )
                }
            }
            DurResultIntent.DismissCustomScheduleSheet -> {
                updateState { copy(sheetState = DurSheetState.Hidden) }
            }
            is DurResultIntent.ApplyCustomSchedule -> applyCustomSchedule(intent.spec)
            DurResultIntent.OpenMixedDosageGuide -> {
                if (currentState.phase is DurAnalysisPhase.RegisteringAlarms || !currentState.hasMixedDrugDosages) return
                updateState { copy(sheetState = DurSheetState.MixedDosageGuideDialog) }
            }
            DurResultIntent.DismissMixedDosageGuide -> {
                if (currentState.sheetState is DurSheetState.MixedDosageGuideDialog) {
                    updateState { copy(sheetState = DurSheetState.Hidden) }
                }
            }
            DurResultIntent.OpenCapturedBagPreview -> {
                if (currentState.phase is DurAnalysisPhase.RegisteringAlarms) return
                val hasImage = currentState.prescription?.capturedBagImage?.bytes?.isNotEmpty() == true
                if (!hasImage) return
                updateState { copy(sheetState = DurSheetState.CapturedBagPreview) }
            }
            DurResultIntent.DismissCapturedBagPreview -> {
                if (currentState.sheetState is DurSheetState.CapturedBagPreview) {
                    updateState { copy(sheetState = DurSheetState.Hidden) }
                }
            }
            DurResultIntent.DismissTooltip -> {
                if (currentState.phase is DurAnalysisPhase.RegisteringAlarms) return
                updateEvaluatedContent { if (isTooltipVisible) copy(isTooltipVisible = false) else this }
            }

            is DurResultIntent.RemoveRecognizedDrug -> removeRecognizedDrug(intent.itemSeq)
            DurResultIntent.RequestAddDrug -> {
                if (currentState.phase is DurAnalysisPhase.RegisteringAlarms || currentState.isReevaluating) return
                val drugs = currentState.prescription?.drugs ?: return
                if (drugs.size >= MAX_SCANNED_BAG_DRUGS) return
                sendEffect(
                    DurResultEffect.OpenAddDrugSearch(
                        existingDrugs = drugs.map { BagDrugRef(itemSeq = it.itemSeq, name = it.name) },
                    ),
                )
            }
            is DurResultIntent.AddRecognizedDrug -> addRecognizedDrug(intent.drug)
            is DurResultIntent.RequestReplaceDrug -> {
                if (currentState.phase is DurAnalysisPhase.RegisteringAlarms || currentState.isReevaluating) return
                val drugs = currentState.prescription?.drugs ?: return
                if (drugs.none { it.itemSeq == intent.drug.itemSeq }) return
                val otherDrugs = drugs
                    .filterNot { it.itemSeq == intent.drug.itemSeq }
                    .map { BagDrugRef(itemSeq = it.itemSeq, name = it.name) }
                sendEffect(DurResultEffect.OpenReplaceDrugSearch(intent.drug, existingDrugs = otherDrugs))
            }
            is DurResultIntent.ReplaceRecognizedDrug -> replaceRecognizedDrug(intent.oldItemSeq, intent.replacement)

            DurResultIntent.RetryCapture -> {
                if (currentState.phase is DurAnalysisPhase.RegisteringAlarms) return
                analyzeJob?.cancel()
                reevaluateJob?.cancel()
                val shouldLeaveCurrent = when (currentState.phase) {
                    DurAnalysisPhase.Idle,
                    is DurAnalysisPhase.Scanning,
                    is DurAnalysisPhase.Reevaluating,
                    is DurAnalysisPhase.Exiting,
                    -> true
                    is DurAnalysisPhase.SpinningToResult,
                    is DurAnalysisPhase.Settled,
                    is DurAnalysisPhase.Failed,
                    is DurAnalysisPhase.RegisteringAlarms,
                    -> false
                }
                if (shouldLeaveCurrent) {
                    updateState { copy(phase = DurAnalysisPhase.Exiting) }
                }
                sendEffect(DurResultEffect.NavigateBackToCamera(leaveCurrentResult = shouldLeaveCurrent))
            }

            DurResultIntent.DismissWithoutAlarms -> {
                if (currentState.phase is DurAnalysisPhase.RegisteringAlarms) return
                updateEvaluatedContent { if (isTooltipVisible) copy(isTooltipVisible = false) else this }
                sendEffect(DurResultEffect.Dismissed)
            }

            DurResultIntent.OpenQuickAdd -> {
                sendEffect(DurResultEffect.NavigateToQuickAdd)
            }

            DurResultIntent.ConfirmRegisterAlarms -> registerAlarms(includeConflicting = false)
            DurResultIntent.RequestRegisterAllWithConflicts -> requestRegisterAllWithConflicts()
            DurResultIntent.DismissIncludeConflictDialog -> {
                if (currentState.sheetState is DurSheetState.ConfirmIncludeConflictDialog) {
                    updateState { copy(sheetState = DurSheetState.Hidden) }
                }
            }
            DurResultIntent.ConfirmRegisterAllWithConflicts -> {
                if (reevaluateJob?.isActive == true) return
                if (currentState.sheetState !is DurSheetState.ConfirmIncludeConflictDialog) return
                if (currentState.phase !is DurAnalysisPhase.SpinningToResult &&
                    currentState.phase !is DurAnalysisPhase.Settled
                ) {
                    return
                }
                updateState { copy(sheetState = DurSheetState.Hidden) }
                registerAlarms(includeConflicting = true)
            }
        }
    }

    private fun updateEvaluatedContent(transform: DurEvaluatedContent.() -> DurEvaluatedContent) {
        updateState {
            val nextPhase = when (val p = phase) {
                is DurAnalysisPhase.Reevaluating -> p.copy(content = p.content.transform())
                is DurAnalysisPhase.SpinningToResult -> p.copy(content = p.content.transform())
                is DurAnalysisPhase.Settled -> p.copy(content = p.content.transform(), registrationError = null)
                is DurAnalysisPhase.RegisteringAlarms -> p
                DurAnalysisPhase.Idle,
                is DurAnalysisPhase.Scanning,
                is DurAnalysisPhase.Failed,
                DurAnalysisPhase.Exiting,
                -> p
            }
            copy(phase = nextPhase)
        }
    }

    private fun analyzeCapturedBag() {
        if (currentState.phase !is DurAnalysisPhase.Idle) return
        val generation = 0
        updateState { copy(phase = DurAnalysisPhase.Scanning(generation = generation)) }
        analyzeJob = viewModelScope.launch {
            try {
                val scanned = bagScannerRepository.scanLatestCapturedBag(
                    onStageChanged = { stage ->
                        updateState {
                            val current = phase
                            if (current is DurAnalysisPhase.Scanning && current.stage != stage) {
                                copy(phase = current.copy(stage = stage))
                            } else {
                                this
                            }
                        }
                    },
                )
                val existing = medicationRepository.getActiveMedications()
                    .filter { !it.isCompleted }
                    .map { it.drug }
                val dur = evaluateDurSignalUseCase(scanned.drugs, existing)
                if (currentState.phase !is DurAnalysisPhase.Scanning) return@launch
                val (hour, minute) = clockProvider.currentHourMinute()
                val nowMin = clockProvider.nowEpochMinutes()
                val todayDay = DoseScheduleCalculator.todayLocalEpochDay(nowMin, hour to minute)
                val recommendation = DoseScheduleCalculator.recommendFirstDose(hour, minute)
                val plan = DoseScheduleCalculator.buildAlarmPlan(
                    firstSlot = recommendation.recommendedSlot,
                    now = nowMin,
                    dailyCount = scanned.dailyCount,
                    totalDoses = scanned.totalDoses,
                    localHourMinute = hour to minute,
                )
                val rawContent = DurEvaluatedContent(
                    prescription = scanned,
                    durResult = dur,
                    recommendation = recommendation,
                    selectedSlot = recommendation.recommendedSlot,
                    alarmPlan = plan,
                    isTooltipVisible = dur.alerts.isEmpty() &&
                        recommendation.showProximityTooltip &&
                        !recommendation.tooltipMessage.isNullOrBlank(),
                )
                val content = rawContent.withSyncedPresetAlarmPlan(nowMin, hour to minute)
                updateState {
                    if (phase is DurAnalysisPhase.Scanning) {
                        copy(
                            phase = DurAnalysisPhase.SpinningToResult(content = content, generation = generation),
                            todayEpochDay = todayDay,
                            currentMinuteOfDay = hour * 60 + minute,
                        )
                    } else {
                        this
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                if (currentState.phase !is DurAnalysisPhase.Scanning) return@launch
                val scanError = t as? BagScanError
                val errorCode = scanError?.errorCode
                    ?: t::class.simpleName?.lowercase()
                    ?: "unknown_error"
                val isSystemFailure = scanError?.isSystemFailure ?: true
                updateState {
                    if (phase is DurAnalysisPhase.Scanning) {
                        copy(
                            phase = DurAnalysisPhase.Failed(
                                userMessage = t.message?.takeIf { it.isNotBlank() }
                                    ?: "약봉투를 분석하지 못했어요. 밝은 곳에서 다시 촬영해 주세요.",
                            ),
                        )
                    } else {
                        this
                    }
                }
                sendEffect(
                    DurResultEffect.ScanFailed(
                        errorCode = errorCode,
                        isSystemFailure = isSystemFailure,
                    ),
                )
            }
        }
    }

    private fun DurEvaluatedContent.withSyncedPresetAlarmPlan(
        nowMin: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): DurEvaluatedContent {
        if (scheduleSelection !is DurScheduleSelection.Preset) return this
        if (alarmPlan.dailyCount == effectiveDailyCount && alarmPlan.totalDoses == effectiveTotalDoses) {
            return this
        }
        val nextPlan = DoseScheduleCalculator.buildAlarmPlan(
            firstSlot = selectedSlot,
            now = nowMin,
            dailyCount = effectiveDailyCount,
            totalDoses = effectiveTotalDoses,
            localHourMinute = localHourMinute,
        )
        return copy(alarmPlan = nextPlan)
    }

    private fun dismissMixedDosageGuideIfResolved() {
        updateState {
            when (sheetState) {
                DurSheetState.MixedDosageGuideDialog -> if (!hasMixedDrugDosages) {
                    copy(sheetState = DurSheetState.Hidden)
                } else {
                    this
                }
                DurSheetState.ConfirmIncludeConflictDialog -> if (!hasDanger) {
                    copy(sheetState = DurSheetState.Hidden)
                } else {
                    this
                }
                else -> this
            }
        }
    }

    private fun launchDurReevaluation(nextGeneration: Int) {
        val seq = ++reevaluationSeq
        reevaluateJob = viewModelScope.launch {
            try {
                val existing = medicationRepository.getActiveMedications()
                    .filter { !it.isCompleted }
                    .map(ActiveMedication::drug)
                val latestContent = currentState.evaluatedContent ?: return@launch
                val updatedDur = evaluateDurSignalUseCase(latestContent.prescription.drugs, existing)
                if (seq != reevaluationSeq) return@launch
                val (hour, minute) = clockProvider.currentHourMinute()
                val nowMin = clockProvider.nowEpochMinutes()
                updateState {
                    val latest = evaluatedContent ?: return@updateState this
                    if (phase !is DurAnalysisPhase.Reevaluating || durCheckGeneration != nextGeneration) {
                        return@updateState this
                    }
                    val nextContent = latest.copy(
                        durResult = updatedDur,
                        isTooltipVisible = false,
                    ).withSyncedPresetAlarmPlan(nowMin, hour to minute)
                    copy(
                        phase = DurAnalysisPhase.SpinningToResult(
                            content = nextContent,
                            generation = nextGeneration,
                        ),
                    )
                }
                dismissMixedDosageGuideIfResolved()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                if (seq != reevaluationSeq) return@launch
                updateState {
                    val latest = evaluatedContent ?: return@updateState this
                    if (phase is DurAnalysisPhase.Reevaluating && durCheckGeneration == nextGeneration) {
                        copy(phase = DurAnalysisPhase.SpinningToResult(latest, nextGeneration))
                    } else {
                        this
                    }
                }
            }
        }
    }

    private fun addRecognizedDrug(drug: DrugSummary) {
        if (currentState.phase is DurAnalysisPhase.RegisteringAlarms) return
        val currentContent = currentState.evaluatedContent ?: return
        val currentPrescription = currentContent.prescription
        if (currentPrescription.drugs.size >= MAX_SCANNED_BAG_DRUGS) return
        if (isDuplicateDrugInBag(currentPrescription.drugs, drug)) return

        val (hour, minute) = clockProvider.currentHourMinute()
        val nowMin = clockProvider.nowEpochMinutes()
        val updatedDrugs = currentPrescription.drugs + drug
        val nextGeneration = currentState.durCheckGeneration + 1
        val updatedContent = currentContent.copy(
            prescription = currentPrescription.withUpdatedDrugs(updatedDrugs),
            isTooltipVisible = false,
        ).withSyncedPresetAlarmPlan(nowMin, hour to minute)
        reevaluateJob?.cancel()
        updateState {
            copy(
                phase = DurAnalysisPhase.Reevaluating(content = updatedContent, generation = nextGeneration),
                sheetState = if (sheetState is DurSheetState.ConfirmIncludeConflictDialog) {
                    DurSheetState.Hidden
                } else {
                    sheetState
                },
            )
        }
        dismissMixedDosageGuideIfResolved()
        launchDurReevaluation(nextGeneration)
    }

    private fun replaceRecognizedDrug(oldItemSeq: ItemSeq, replacement: DrugSummary) {
        if (currentState.phase is DurAnalysisPhase.RegisteringAlarms) return
        val currentContent = currentState.evaluatedContent ?: return
        val currentPrescription = currentContent.prescription
        val originalDrug = currentPrescription.drugs.firstOrNull { it.itemSeq == oldItemSeq } ?: return
        val otherDrugs = currentPrescription.drugs.filterNot { it.itemSeq == oldItemSeq }
        if (replacement.isManualCustom && isDuplicateDrugInBag(otherDrugs, replacement)) return
        if (originalDrug.isUnverifiedOcr &&
            originalDrug.name.trim() != replacement.name.trim() &&
            replacement.isCatalogVerified
        ) {
            viewModelScope.launch {
                runCatching {
                    bagScannerRepository.reportManualCorrection(
                        rawName = originalDrug.name,
                        correctedDrug = replacement,
                    )
                }
            }
        }
        val replaced = if (isDuplicateDrugInBag(otherDrugs, replacement)) {
            otherDrugs
        } else {
            val seen = HashSet<ItemSeq>()
            buildList {
                for (drug in currentPrescription.drugs) {
                    val next = if (drug.itemSeq == oldItemSeq) replacement else drug
                    if (seen.add(next.itemSeq)) add(next)
                }
            }
        }
        val (hour, minute) = clockProvider.currentHourMinute()
        val nowMin = clockProvider.nowEpochMinutes()
        val nextGeneration = currentState.durCheckGeneration + 1
        val updatedPrescription = currentPrescription.withUpdatedDrugs(
            updatedDrugs = replaced,
            replacedSeqPair = oldItemSeq to replacement.itemSeq,
        )
        val updatedContent = currentContent.copy(
            prescription = updatedPrescription,
            isTooltipVisible = false,
        ).withSyncedPresetAlarmPlan(nowMin, hour to minute)
        reevaluateJob?.cancel()
        updateState {
            copy(
                phase = DurAnalysisPhase.Reevaluating(content = updatedContent, generation = nextGeneration),
                sheetState = if (sheetState is DurSheetState.ConfirmIncludeConflictDialog) {
                    DurSheetState.Hidden
                } else {
                    sheetState
                },
            )
        }
        dismissMixedDosageGuideIfResolved()
        launchDurReevaluation(nextGeneration)
    }

    private fun removeRecognizedDrug(itemSeq: ItemSeq) {
        if (currentState.phase is DurAnalysisPhase.RegisteringAlarms) return
        val currentContent = currentState.evaluatedContent ?: return
        val currentPrescription = currentContent.prescription
        val removed = currentPrescription.drugs.firstOrNull { it.itemSeq == itemSeq } ?: return
        val remaining = currentPrescription.drugs.filterNot { it.itemSeq == itemSeq }
        val wasMfdsMatched = removed.isCatalogVerified
        val hadConflictBefore = currentState.hasConflicts
        val wasReevaluating = currentState.phase is DurAnalysisPhase.Reevaluating
        val generation = currentState.durCheckGeneration

        reevaluateJob?.cancel()

        if (remaining.isEmpty()) {
            analyzeJob?.cancel()
            updateState { copy(phase = DurAnalysisPhase.Exiting, sheetState = DurSheetState.Hidden) }
            sendEffect(
                DurResultEffect.WrongDrugRemoved(
                    remainingCount = 0,
                    wasMfdsMatched = wasMfdsMatched,
                    resolvedConflict = hadConflictBefore,
                ),
            )
            sendEffect(DurResultEffect.NavigateBackToCamera(leaveCurrentResult = true))
            return
        }

        // Update prescription synchronously so rapid consecutive taps never resurrect removed drugs
        val (hour, minute) = clockProvider.currentHourMinute()
        val nowMin = clockProvider.nowEpochMinutes()
        updateEvaluatedContent {
            copy(
                prescription = this.prescription.withUpdatedDrugs(remaining),
                isTooltipVisible = false,
            ).withSyncedPresetAlarmPlan(nowMin, hour to minute)
        }
        if (currentState.sheetState is DurSheetState.ConfirmIncludeConflictDialog) {
            updateState { copy(sheetState = DurSheetState.Hidden) }
        }
        dismissMixedDosageGuideIfResolved()

        val seq = ++reevaluationSeq
        reevaluateJob = viewModelScope.launch {
            try {
                val existing = medicationRepository.getActiveMedications()
                    .filter { !it.isCompleted }
                    .map(ActiveMedication::drug)
                val latestDrugs = currentState.prescription?.drugs ?: return@launch
                val updatedDur = evaluateDurSignalUseCase(latestDrugs, existing)
                if (seq != reevaluationSeq) return@launch
                val (evalHour, evalMinute) = clockProvider.currentHourMinute()
                val evalNowMin = clockProvider.nowEpochMinutes()
                updateState {
                    val latest = evaluatedContent ?: return@updateState this
                    val nextContent = latest.copy(durResult = updatedDur)
                        .withSyncedPresetAlarmPlan(evalNowMin, evalHour to evalMinute)
                    val nextPhase = when (val p = phase) {
                        is DurAnalysisPhase.Reevaluating -> {
                            DurAnalysisPhase.SpinningToResult(nextContent, p.generation)
                        }
                        is DurAnalysisPhase.SpinningToResult -> p.copy(content = nextContent)
                        is DurAnalysisPhase.Settled -> p.copy(content = nextContent, registrationError = null)
                        else -> p
                    }
                    copy(phase = nextPhase)
                }
                dismissMixedDosageGuideIfResolved()
                val currentPhase = currentState.phase
                if (currentPhase !is DurAnalysisPhase.Exiting &&
                    currentPhase !is DurAnalysisPhase.RegisteringAlarms
                ) {
                    sendEffect(
                        DurResultEffect.WrongDrugRemoved(
                            remainingCount = latestDrugs.size,
                            wasMfdsMatched = wasMfdsMatched,
                            resolvedConflict = hadConflictBefore && updatedDur.alerts.isEmpty(),
                        ),
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                if (seq != reevaluationSeq) return@launch
                if (wasReevaluating) {
                    updateState {
                        val latest = evaluatedContent ?: return@updateState this
                        if (phase is DurAnalysisPhase.Reevaluating && durCheckGeneration == generation) {
                            copy(phase = DurAnalysisPhase.SpinningToResult(latest, generation))
                        } else {
                            this
                        }
                    }
                }
            }
        }
    }

    private fun selectSlot(slot: FirstDoseSlot) {
        if (currentState.phase is DurAnalysisPhase.RegisteringAlarms) return
        val content = currentState.evaluatedContent ?: return
        val updatedPlan = DoseScheduleCalculator.buildAlarmPlan(
            firstSlot = slot,
            now = clockProvider.nowEpochMinutes(),
            dailyCount = content.effectiveDailyCount,
            totalDoses = content.effectiveTotalDoses,
            localHourMinute = clockProvider.currentHourMinute(),
        )
        updateEvaluatedContent {
            copy(
                selectedSlot = slot,
                alarmPlan = updatedPlan,
                isTooltipVisible = false,
                scheduleSelection = DurScheduleSelection.Preset(slot),
            )
        }
    }

    private fun applyCustomSchedule(spec: CustomScheduleSpec) {
        if (currentState.phase is DurAnalysisPhase.RegisteringAlarms) return
        if (currentState.prescription == null) return
        val updatedPlan = DoseScheduleCalculator.buildCustomAlarmPlan(
            spec = spec,
            now = clockProvider.nowEpochMinutes(),
            localHourMinute = clockProvider.currentHourMinute(),
        )
        updateEvaluatedContent {
            copy(
                selectedSlot = updatedPlan.firstSlot,
                alarmPlan = updatedPlan,
                isTooltipVisible = false,
                scheduleSelection = DurScheduleSelection.Custom(spec),
            )
        }
        updateState { copy(sheetState = DurSheetState.Hidden) }
    }

    private fun restoreSettledIfRegistering(generation: Int, errorMessage: String? = null) {
        updateState {
            val p = phase
            if (p is DurAnalysisPhase.RegisteringAlarms && p.generation == generation) {
                copy(phase = DurAnalysisPhase.Settled(p.content, p.generation, registrationError = errorMessage))
            } else {
                this
            }
        }
    }

    private fun requestRegisterAllWithConflicts() {
        if (reevaluateJob?.isActive == true) return
        val content = when (val p = currentState.phase) {
            is DurAnalysisPhase.SpinningToResult -> p.content
            is DurAnalysisPhase.Settled -> p.content
            else -> return
        }
        if (content.prescription.drugs.isEmpty()) return
        if (content.hasDanger) {
            updateEvaluatedContent { if (isTooltipVisible) copy(isTooltipVisible = false) else this }
            updateState { copy(sheetState = DurSheetState.ConfirmIncludeConflictDialog) }
        } else {
            registerAlarms(includeConflicting = true)
        }
    }

    private fun registerAlarms(includeConflicting: Boolean = false) {
        if (reevaluateJob?.isActive == true) return
        val currentPhase = currentState.phase
        val content = when (currentPhase) {
            is DurAnalysisPhase.SpinningToResult -> currentPhase.content
            is DurAnalysisPhase.Settled -> currentPhase.content
            else -> return
        }
        val targetDrugs = if (includeConflicting) content.prescription.drugs else content.safeDrugs
        if (targetDrugs.isEmpty()) {
            sendEffect(DurResultEffect.Dismissed)
            return
        }
        val generation = currentState.durCheckGeneration
        val nowMin = clockProvider.nowEpochMinutes()
        val localHourMinute = clockProvider.currentHourMinute()
        val plan = if (includeConflicting && content.scheduleSelection is DurScheduleSelection.Preset) {
            val (allDaily, allDays) = content.prescription.representativeScheduleFor(targetDrugs)
            val allTotalDoses = (allDaily * allDays).coerceAtLeast(1)
            if (content.alarmPlan.dailyCount == allDaily && content.alarmPlan.totalDoses == allTotalDoses) {
                content.alarmPlan
            } else {
                DoseScheduleCalculator.buildAlarmPlan(
                    firstSlot = content.selectedSlot,
                    now = nowMin,
                    dailyCount = allDaily,
                    totalDoses = allTotalDoses,
                    localHourMinute = localHourMinute,
                )
            }
        } else {
            content.alarmPlan
        }
        val includedConflicting = includeConflicting && content.hasBlockingConflicts
        updateState {
            copy(
                phase = DurAnalysisPhase.RegisteringAlarms(
                    content = content.copy(isTooltipVisible = false),
                    generation = generation,
                    includeConflicting = includeConflicting,
                ),
                sheetState = DurSheetState.Hidden,
            )
        }
        viewModelScope.launch {
            try {
                val seq = ++processPrescriptionSeq
                val suffix = Random.nextInt(1000, 10000)
                val prescriptionId = PrescriptionId("rx-$nowMin-$seq-$suffix")
                val firstAlarm = plan.alarmEpochMinutes.firstOrNull() ?: nowMin
                val mealRelation = content.prescription.mealRelation.ifBlank { "식후 30분" }
                val customSpec = (content.scheduleSelection as? DurScheduleSelection.Custom)?.spec
                val isUnlimited = customSpec?.isUnlimited == true || plan.totalDoses <= 0
                val autoBagTitle = when {
                    targetDrugs.size == 1 -> targetDrugs.first().name
                    else -> "${targetDrugs.first().efficacyGroup.ifBlank { "처방" }} 약봉투"
                }
                val newMedications = targetDrugs.mapIndexed { idx, drug ->
                    ActiveMedication(
                        id = MedicationId("$prescriptionId-$idx"),
                        prescriptionId = prescriptionId,
                        drug = drug,
                        schedule = DosageSchedule.Scheduled(
                            dailyCount = plan.dailyCount,
                            remainingDoses = plan.alarmEpochMinutes.size,
                            totalDoses = if (isUnlimited) 0 else plan.totalDoses,
                            nextAlarmAt = firstAlarm,
                        ),
                        mealRelation = mealRelation,
                        bagTitle = autoBagTitle,
                        customScheduleSpec = customSpec,
                    )
                }
                medicationRepository.registerPrescriptionSchedule(
                    medications = newMedications,
                    alarmEpochMinutes = plan.alarmEpochMinutes,
                    mealRelation = mealRelation,
                )
                withContext(NonCancellable) {
                    val cappedPlan = if (plan.alarmEpochMinutes.size > MAX_SCHEDULE_PLAN_SLOTS) {
                        plan.copy(alarmEpochMinutes = plan.alarmEpochMinutes.take(MAX_SCHEDULE_PLAN_SLOTS))
                    } else {
                        plan
                    }
                    alarmScheduler.schedulePlan(prescriptionId, cappedPlan)
                    val upcomingUnifiedSlots = medicationRepository.getUpcomingPendingAlarmMinutes(
                        from = nowMin,
                        limit = MAX_SCHEDULE_PLAN_SLOTS,
                    )
                    alarmScheduler.syncUnifiedSlotAlarms(
                        upcomingUnifiedSlots.ifEmpty { cappedPlan.alarmEpochMinutes },
                    )
                }
                updateState { copy(phase = DurAnalysisPhase.Exiting) }
                sendEffect(
                    DurResultEffect.AlarmsRegistered(
                        totalDoses = plan.totalDoses,
                        includedConflicting = includedConflicting,
                    ),
                )
            } catch (ce: CancellationException) {
                restoreSettledIfRegistering(generation)
                throw ce
            } catch (t: Throwable) {
                val errorCode = t::class.simpleName?.lowercase() ?: "registration_error"
                val message = t.message?.takeIf { it.isNotBlank() }
                    ?: "알람을 저장하지 못했어요. 다시 시도해 주세요."
                restoreSettledIfRegistering(generation, errorMessage = message)
                sendEffect(
                    DurResultEffect.RegistrationFailed(
                        message = message,
                        errorCode = errorCode,
                    ),
                )
            }
        }
    }

    private companion object {
        const val MAX_SCHEDULE_PLAN_SLOTS = 30

        @Volatile
        var processPrescriptionSeq: Long = 0L
    }
}
