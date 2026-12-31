package zero.pilllight.feature.durresult

import zero.pilllight.core.model.BagDrugRef
import zero.pilllight.core.model.BagScanStage
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.DoseAlarmPlan
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.DurAlert
import zero.pilllight.core.model.DurAlertType
import zero.pilllight.core.model.DurCheckResult
import zero.pilllight.core.model.DurSignal
import zero.pilllight.core.model.FirstDoseRecommendation
import zero.pilllight.core.model.FirstDoseSlot
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.ScannedPrescription
import zero.pilllight.core.mvi.UiEffect
import zero.pilllight.core.mvi.UiIntent
import zero.pilllight.core.mvi.UiState

private val EMPTY_DUR_RESULT = DurCheckResult(DurSignal.SAFE, emptyList())

sealed interface DurScheduleSelection {
    data class Preset(val slot: FirstDoseSlot) : DurScheduleSelection
    data class Custom(val spec: CustomScheduleSpec) : DurScheduleSelection
}

sealed interface DurSheetState {
    data object Hidden : DurSheetState
    data object CustomSchedule : DurSheetState
    data object MixedDosageGuideDialog : DurSheetState
    data object CapturedBagPreview : DurSheetState
    data object ConfirmIncludeConflictDialog : DurSheetState
}

private fun DurAlert.isRegistrationBlocking(): Boolean =
    type != DurAlertType.EFFICACY_DUPLICATE &&
        !(isIntraPrescription && type == DurAlertType.INGREDIENT_DUPLICATE)

data class DurEvaluatedContent(
    val prescription: ScannedPrescription,
    val durResult: DurCheckResult,
    val recommendation: FirstDoseRecommendation,
    val selectedSlot: FirstDoseSlot,
    val alarmPlan: DoseAlarmPlan,
    val isTooltipVisible: Boolean,
    val scheduleSelection: DurScheduleSelection = DurScheduleSelection.Preset(selectedSlot),
) {
    val hasConflicts: Boolean = durResult.alerts.isNotEmpty()
    val hasDanger: Boolean = durResult.alerts.any { it.severity == DurSignal.DANGER }
    val hasWarn: Boolean = durResult.alerts.any { it.severity == DurSignal.WARN }
    val hasBlockingConflicts: Boolean = durResult.alerts.any { it.isRegistrationBlocking() }
    val isEfficacyOnlyWarn: Boolean = hasConflicts && !hasBlockingConflicts
    val unverifiedDrugCount: Int = prescription.drugs.count { !it.isCatalogVerified }

    val safeDrugs: List<DrugSummary> = if (!hasBlockingConflicts) {
        prescription.drugs
    } else {
        val blocked = buildSet {
            for (alert in durResult.alerts) {
                if (!alert.isRegistrationBlocking()) continue
                if (alert.newDrugItemSeq.isNotBlank()) add("seq:${alert.newDrugItemSeq}")
                add("name:${alert.newDrugName}")
                if (alert.isIntraPrescription) {
                    if (alert.conflictingDrugItemSeq.isNotBlank()) add("seq:${alert.conflictingDrugItemSeq}")
                    add("name:${alert.conflictingDrugName}")
                }
            }
        }
        prescription.drugs.filterNot { drug ->
            ("seq:${drug.itemSeq}" in blocked) || ("name:${drug.name}" in blocked)
        }
    }

    val conflictingDrugCount: Int = if (!hasConflicts) {
        0
    } else {
        val allAlertKeys = buildSet {
            for (alert in durResult.alerts) {
                if (alert.newDrugItemSeq.isNotBlank()) add("seq:${alert.newDrugItemSeq}")
                add("name:${alert.newDrugName}")
                if (alert.isIntraPrescription) {
                    if (alert.conflictingDrugItemSeq.isNotBlank()) add("seq:${alert.conflictingDrugItemSeq}")
                    add("name:${alert.conflictingDrugName}")
                }
            }
        }
        val matched = prescription.drugs.count { drug ->
            ("seq:${drug.itemSeq}" in allAlertKeys) || ("name:${drug.name}" in allAlertKeys)
        }
        if (matched > 0) matched else durResult.alerts.size
    }

    val registrationTargetDrugs: List<DrugSummary> =
        if (hasBlockingConflicts && safeDrugs.isNotEmpty()) safeDrugs else prescription.drugs

    private val effectiveSchedule: Pair<Int, Int> =
        prescription.representativeScheduleFor(registrationTargetDrugs)
    val effectiveDailyCount: Int = effectiveSchedule.first
    val effectiveTotalDays: Int = effectiveSchedule.second
    val effectiveTotalDoses: Int = (effectiveDailyCount * effectiveTotalDays).coerceAtLeast(1)

    val hasMixedDrugDosages: Boolean = prescription.hasMixedDrugDosages(
        targetDrugs = registrationTargetDrugs,
    )
}

sealed interface DurAnalysisPhase {
    data object Idle : DurAnalysisPhase
    data class Scanning(
        val generation: Int = 0,
        val stage: BagScanStage = BagScanStage.INITIAL,
    ) : DurAnalysisPhase
    data class Reevaluating(val content: DurEvaluatedContent, val generation: Int) : DurAnalysisPhase
    data class SpinningToResult(val content: DurEvaluatedContent, val generation: Int) : DurAnalysisPhase
    data class Settled(
        val content: DurEvaluatedContent,
        val generation: Int,
        val registrationError: String? = null,
    ) : DurAnalysisPhase
    data class RegisteringAlarms(
        val content: DurEvaluatedContent,
        val generation: Int,
        val includeConflicting: Boolean = false,
    ) : DurAnalysisPhase
    data class Failed(val userMessage: String) : DurAnalysisPhase
    data object Exiting : DurAnalysisPhase
}

data class DurResultUiState(
    val phase: DurAnalysisPhase = DurAnalysisPhase.Idle,
    val sheetState: DurSheetState = DurSheetState.Hidden,
    val todayEpochDay: Long = 0L,
    val currentMinuteOfDay: Int? = null,
) : UiState {
    val evaluatedContent: DurEvaluatedContent?
        get() = when (val p = phase) {
            is DurAnalysisPhase.Reevaluating -> p.content
            is DurAnalysisPhase.SpinningToResult -> p.content
            is DurAnalysisPhase.Settled -> p.content
            is DurAnalysisPhase.RegisteringAlarms -> p.content
            DurAnalysisPhase.Idle,
            is DurAnalysisPhase.Scanning,
            is DurAnalysisPhase.Failed,
            DurAnalysisPhase.Exiting,
            -> null
        }

    val isRouletteSpinning: Boolean
        get() = phase is DurAnalysisPhase.Idle ||
            phase is DurAnalysisPhase.Scanning ||
            phase is DurAnalysisPhase.Reevaluating ||
            phase is DurAnalysisPhase.SpinningToResult

    val scanningStage: BagScanStage
        get() = (phase as? DurAnalysisPhase.Scanning)?.stage ?: BagScanStage.INITIAL

    val isReevaluating: Boolean
        get() = phase is DurAnalysisPhase.Reevaluating

    val isRegisteringAlarms: Boolean
        get() = phase is DurAnalysisPhase.RegisteringAlarms

    val isRegisteringSafeOnly: Boolean
        get() = when (val p = phase) {
            is DurAnalysisPhase.RegisteringAlarms -> !p.includeConflicting
            else -> false
        }

    val isRegisteringWithConflicts: Boolean
        get() = when (val p = phase) {
            is DurAnalysisPhase.RegisteringAlarms -> p.includeConflicting
            else -> false
        }

    val durCheckGeneration: Int
        get() = when (val p = phase) {
            is DurAnalysisPhase.Scanning -> p.generation
            is DurAnalysisPhase.Reevaluating -> p.generation
            is DurAnalysisPhase.SpinningToResult -> p.generation
            is DurAnalysisPhase.Settled -> p.generation
            is DurAnalysisPhase.RegisteringAlarms -> p.generation
            DurAnalysisPhase.Idle, is DurAnalysisPhase.Failed, DurAnalysisPhase.Exiting -> 0
        }

    val prescription: ScannedPrescription? get() = evaluatedContent?.prescription
    val durResult: DurCheckResult get() = evaluatedContent?.durResult ?: EMPTY_DUR_RESULT
    val recommendation: FirstDoseRecommendation? get() = evaluatedContent?.recommendation
    val selectedSlot: FirstDoseSlot
        get() = evaluatedContent?.selectedSlot ?: FirstDoseSlot.IMMEDIATE_CURRENT_MEAL
    val alarmPlan: DoseAlarmPlan? get() = evaluatedContent?.alarmPlan
    val scheduleSelection: DurScheduleSelection
        get() = evaluatedContent?.scheduleSelection ?: DurScheduleSelection.Preset(selectedSlot)
    val isTooltipVisible: Boolean get() = evaluatedContent?.isTooltipVisible == true
    val errorMessage: String? get() = (phase as? DurAnalysisPhase.Failed)?.userMessage
    val registrationError: String? get() = (phase as? DurAnalysisPhase.Settled)?.registrationError

    val hasConflicts: Boolean get() = evaluatedContent?.hasConflicts == true
    val hasDanger: Boolean get() = evaluatedContent?.hasDanger == true
    val hasWarn: Boolean get() = evaluatedContent?.hasWarn == true
    val hasBlockingConflicts: Boolean get() = evaluatedContent?.hasBlockingConflicts == true
    val isEfficacyOnlyWarn: Boolean get() = evaluatedContent?.isEfficacyOnlyWarn == true
    val unverifiedDrugCount: Int get() = evaluatedContent?.unverifiedDrugCount ?: 0
    val hasMixedDrugDosages: Boolean get() = evaluatedContent?.hasMixedDrugDosages == true
    val effectiveDailyCount: Int get() = evaluatedContent?.effectiveDailyCount ?: 3
    val effectiveTotalDays: Int get() = evaluatedContent?.effectiveTotalDays ?: 3
    val safeDrugs: List<DrugSummary> get() = evaluatedContent?.safeDrugs.orEmpty()
    val conflictingDrugCount: Int get() = evaluatedContent?.conflictingDrugCount ?: 0
}

sealed interface DurResultIntent : UiIntent {
    data object StartAnalysis : DurResultIntent
    data object OnRouletteAnimationFinished : DurResultIntent
    data class SelectFirstDoseSlot(val slot: FirstDoseSlot) : DurResultIntent
    data object OpenCustomScheduleSheet : DurResultIntent
    data object DismissCustomScheduleSheet : DurResultIntent
    data class ApplyCustomSchedule(val spec: CustomScheduleSpec) : DurResultIntent
    data object OpenMixedDosageGuide : DurResultIntent
    data object DismissMixedDosageGuide : DurResultIntent
    data object OpenCapturedBagPreview : DurResultIntent
    data object DismissCapturedBagPreview : DurResultIntent
    data object DismissTooltip : DurResultIntent
    data class RemoveRecognizedDrug(val itemSeq: ItemSeq) : DurResultIntent
    data object RequestAddDrug : DurResultIntent
    data class AddRecognizedDrug(val drug: DrugSummary) : DurResultIntent
    data class RequestReplaceDrug(val drug: DrugSummary) : DurResultIntent
    data class ReplaceRecognizedDrug(val oldItemSeq: ItemSeq, val replacement: DrugSummary) : DurResultIntent
    data object RetryCapture : DurResultIntent
    data object DismissWithoutAlarms : DurResultIntent
    data object OpenQuickAdd : DurResultIntent
    data object ConfirmRegisterAlarms : DurResultIntent
    data object RequestRegisterAllWithConflicts : DurResultIntent
    data object DismissIncludeConflictDialog : DurResultIntent
    data object ConfirmRegisterAllWithConflicts : DurResultIntent
}

sealed interface DurResultEffect : UiEffect {
    data class AlarmsRegistered(
        val totalDoses: Int,
        val includedConflicting: Boolean = false,
    ) : DurResultEffect
    data class NavigateBackToCamera(val leaveCurrentResult: Boolean = false) : DurResultEffect
    data object Dismissed : DurResultEffect
    data object NavigateToQuickAdd : DurResultEffect
    data class OpenAddDrugSearch(val existingDrugs: List<BagDrugRef>) : DurResultEffect
    data class OpenReplaceDrugSearch(
        val targetDrug: DrugSummary,
        val existingDrugs: List<BagDrugRef> = emptyList(),
    ) : DurResultEffect
    data class ScanFailed(val errorCode: String, val isSystemFailure: Boolean) : DurResultEffect
    data class RegistrationFailed(
        val message: String,
        val errorCode: String = "registration_error",
    ) : DurResultEffect
    data class WrongDrugRemoved(
        val remainingCount: Int,
        val wasMfdsMatched: Boolean,
        val resolvedConflict: Boolean,
    ) : DurResultEffect
}
