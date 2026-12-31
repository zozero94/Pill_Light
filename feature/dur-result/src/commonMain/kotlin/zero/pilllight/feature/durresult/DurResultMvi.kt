package zero.pilllight.feature.durresult

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import kotlin.concurrent.Volatile
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zero.pilllight.core.designsystem.CapturedBagThumbnail
import zero.pilllight.core.designsystem.CapturedBagZoomDialog
import zero.pilllight.core.designsystem.DurRouletteLottie
import zero.pilllight.core.designsystem.DurRoulettePhase
import zero.pilllight.core.designsystem.PillThumbnail
import zero.pilllight.core.designsystem.YakAddDrugOutlineButton
import zero.pilllight.core.designsystem.YakCollapsingTopBarContainer
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakCustomScheduleScreen
import zero.pilllight.core.designsystem.YakDurSignalIconBadge
import zero.pilllight.core.designsystem.YakDurStatusChip
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.designsystem.YakTrafficLightEmblem
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.BagDrugRef
import zero.pilllight.core.model.BagScanError
import zero.pilllight.core.model.BagScanStage
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.DosageSchedule
import zero.pilllight.core.model.DoseAlarmPlan
import zero.pilllight.core.model.DrugOrigin
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.DurAlert
import zero.pilllight.core.model.DurAlertType
import zero.pilllight.core.model.DurCheckResult
import zero.pilllight.core.model.DurSignal
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.FirstDoseRecommendation
import zero.pilllight.core.model.FirstDoseSlot
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.ScannedPrescription
import zero.pilllight.core.mvi.ClockProvider
import zero.pilllight.core.mvi.MviViewModel
import zero.pilllight.core.mvi.UiEffect
import zero.pilllight.core.mvi.UiIntent
import zero.pilllight.core.mvi.UiState
import zero.pilllight.domain.repository.AlarmScheduler
import zero.pilllight.domain.repository.BagScannerRepository
import zero.pilllight.domain.repository.MedicationRepository
import zero.pilllight.domain.usecase.DoseScheduleCalculator
import zero.pilllight.domain.usecase.EvaluateDurSignalUseCase
import zero.pilllight.domain.usecase.isDuplicateDrugInBag

private val DurBadgeBg = Color(0xFF7FFC97)
private val DurBadgeText = Color(0xFF005320)
private val MixedDosageBannerShape = RoundedCornerShape(12.dp)
internal const val MAX_SCANNED_BAG_DRUGS = 20
private const val LOTTIE_ASPECT_RATIO = 480f / 220f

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
                val rec = latestContent.recommendation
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

/**
 * DUR Roulette Analyzing (Stitch 02b) -> Smooth Slide-Up -> Fade-In Result List (Stitch 03 / 04).
 * Strictly NO banner ad and NO bottom navigation bar on the DUR result screen.
 */
@Composable
fun DurResultScreen(
    state: DurResultUiState,
    onIntent: (DurResultIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val roulettePhase = when {
        state.prescription == null || state.isReevaluating -> DurRoulettePhase.LOOP
        state.durResult.overallSignal == DurSignal.DANGER -> DurRoulettePhase.DANGER
        state.durResult.overallSignal == DurSignal.WARN -> DurRoulettePhase.WARN
        else -> DurRoulettePhase.SAFE
    }

    val lottieWidth by animateDpAsState(
        targetValue = if (state.isRouletteSpinning) 260.dp else 212.dp,
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        label = "dur_lottie_width",
    )
    val scrollState = rememberScrollState()

    LaunchedEffect(state.isRouletteSpinning, state.isTooltipVisible, scrollState.isScrollInProgress) {
        if (!state.isRouletteSpinning && state.isTooltipVisible && scrollState.isScrollInProgress) {
            onIntent(DurResultIntent.DismissTooltip)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(YakColors.CanvasBg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .navigationBarsPadding(),
    ) {
        val centeredTopOffset = ((maxHeight - 280.dp) / 2f).coerceAtLeast(32.dp)
        val heroTopSpacer by animateDpAsState(
            targetValue = if (state.isRouletteSpinning) centeredTopOffset else 8.dp,
            animationSpec = tween(durationMillis = 560, easing = FastOutSlowInEasing),
            label = "dur_hero_slide_up",
        )
        val showTopHeader = !state.isRouletteSpinning && state.errorMessage == null

        Column(modifier = Modifier.fillMaxSize()) {
            YakCollapsingTopBarContainer(
                scrollState = scrollState,
                showTopBar = showTopHeader,
                resetKey = state.isRouletteSpinning,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                topBar = {
                    DurResultTopHeader(
                        onQuickAddClick = { onIntent(DurResultIntent.OpenQuickAdd) },
                    )
                },
            ) { topBarPadding ->
                // Scrollable main content (hero glides smoothly from center to top)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .padding(start = 20.dp, end = 20.dp, top = topBarPadding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                Spacer(modifier = Modifier.height(heroTopSpacer))

                // Shared Traffic Light Hero (glides smoothly from center -> top; hidden on scan error)
                if (state.errorMessage == null) {
                    Box(
                        modifier = Modifier
                            .width(lottieWidth)
                            .aspectRatio(LOTTIE_ASPECT_RATIO)
                            .clickable(enabled = state.isRouletteSpinning && state.prescription != null) {
                                onIntent(DurResultIntent.OnRouletteAnimationFinished)
                            }
                            .testTag(YakTestTags.DUR_ROULETTE_STAGE),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!state.isRouletteSpinning && state.hasDanger && state.hasWarn) {
                            DualConflictTrafficHousing(modifier = Modifier.fillMaxSize())
                        } else {
                            DurRouletteLottie(
                                phase = roulettePhase,
                                isSpinning = state.isRouletteSpinning,
                                onResultAnimationFinished = {
                                    onIntent(DurResultIntent.OnRouletteAnimationFinished)
                                },
                                modifier = Modifier.fillMaxSize(),
                                generation = state.durCheckGeneration,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(if (state.isRouletteSpinning) 28.dp else 14.dp))

                // Phase 1: Analyzing copy (Stitch 02b)
                AnimatedVisibility(
                    visible = state.isRouletteSpinning,
                    enter = fadeIn(tween(220)),
                    exit = fadeOut(tween(140)) + shrinkVertically(tween(200)),
                ) {
                    DurAnalyzingCopy(stage = state.scanningStage)
                }

                // Phase 2 & 3: Error retry card OR Settled Headline + Fade-In Result Cards
                AnimatedVisibility(
                    visible = !state.isRouletteSpinning && state.errorMessage != null,
                    enter = fadeIn(tween(durationMillis = 280)),
                    exit = fadeOut(tween(150)),
                ) {
                    DurScanErrorCard(
                        message = state.errorMessage.orEmpty(),
                        onRetryClick = { onIntent(DurResultIntent.RetryCapture) },
                    )
                }

                AnimatedVisibility(
                    visible = !state.isRouletteSpinning && state.errorMessage == null,
                    enter = fadeIn(tween(durationMillis = 420, delayMillis = 160)) +
                        slideInVertically(
                            animationSpec = tween(durationMillis = 440, delayMillis = 160, easing = FastOutSlowInEasing),
                            initialOffsetY = { it / 10 },
                        ),
                    exit = fadeOut(tween(150)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (state.isTooltipVisible) {
                                    Modifier.pointerInput(Unit) {
                                        detectTapGestures { onIntent(DurResultIntent.DismissTooltip) }
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        DurHeadlineBlock(state = state)

                        if (state.hasConflicts) {
                            state.durResult.alerts.forEachIndexed { index, alert ->
                                DurConflictCard(
                                    alert = alert,
                                    modifier = Modifier.testTag("${YakTestTags.DUR_CONFLICT_CARD_PREFIX}$index"),
                                )
                            }
                        }

                        if (state.prescription?.drugs?.isNotEmpty() == true) {
                            FirstDoseSelectionCard(
                                state = state,
                                isCompactConflictMode = state.hasConflicts,
                                onSelectSlot = { slot -> onIntent(DurResultIntent.SelectFirstDoseSlot(slot)) },
                                onOpenCustomSchedule = { onIntent(DurResultIntent.OpenCustomScheduleSheet) },
                                onOpenMixedDosageGuide = { onIntent(DurResultIntent.OpenMixedDosageGuide) },
                                onDismissTooltip = { onIntent(DurResultIntent.DismissTooltip) },
                            )
                        }

                        val drugs = state.prescription?.drugs.orEmpty()
                        if (drugs.isNotEmpty()) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                val capturedBytes = state.prescription?.capturedBagImage?.bytes?.takeIf { it.isNotEmpty() }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp, start = 4.dp, end = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = if (capturedBytes != null) 12.dp else 0.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = "인식된 약봉투 약품 (${drugs.size}종)",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = YakColors.TextPrimary,
                                        )
                                        Text(
                                            text = "빠진 약은 추가하고 잘못 들어온 약은 제외해 주세요",
                                            fontSize = 12.sp,
                                            color = YakColors.TextMuted,
                                        )
                                    }
                                    if (capturedBytes != null) {
                                        CapturedBagThumbnail(
                                            imageBytes = capturedBytes,
                                            enabled = !state.isRegisteringAlarms,
                                            onClick = { onIntent(DurResultIntent.OpenCapturedBagPreview) },
                                        )
                                    }
                                }
                                drugs.forEach { drug ->
                                    ScannedDrugCard(
                                        drug = drug,
                                        actionsEnabled = !state.isRegisteringAlarms,
                                        editEnabled = !state.isRegisteringAlarms && !state.isReevaluating,
                                        onEditClick = {
                                            onIntent(DurResultIntent.RequestReplaceDrug(drug))
                                        },
                                        onRemoveClick = {
                                            onIntent(DurResultIntent.RemoveRecognizedDrug(drug.itemSeq))
                                        },
                                    )
                                }
                                YakAddDrugOutlineButton(
                                    onClick = { onIntent(DurResultIntent.RequestAddDrug) },
                                    enabled = !state.isRegisteringAlarms && !state.isReevaluating,
                                    testTag = YakTestTags.DUR_ADD_DRUG_BTN,
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }
            }

            // Pinned Bottom CTA (fades in once settled without scan error, strictly inside navigationBarsPadding)
            AnimatedVisibility(
                visible = !state.isRouletteSpinning && state.errorMessage == null,
                enter = fadeIn(tween(durationMillis = 360, delayMillis = 220)) +
                    slideInVertically(
                        animationSpec = tween(durationMillis = 360, delayMillis = 220, easing = FastOutSlowInEasing),
                        initialOffsetY = { it / 3 },
                    ),
                exit = fadeOut(tween(150)),
            ) {
                DurBottomActionBar(
                    state = state,
                    onConfirmRegisterAlarms = { onIntent(DurResultIntent.ConfirmRegisterAlarms) },
                    onRequestRegisterAllWithConflicts = {
                        onIntent(DurResultIntent.RequestRegisterAllWithConflicts)
                    },
                    onDismissWithoutAlarms = { onIntent(DurResultIntent.DismissWithoutAlarms) },
                )
            }
        }

        if (state.sheetState is DurSheetState.CustomSchedule) {
            val existingCustom = (state.scheduleSelection as? DurScheduleSelection.Custom)?.spec
            val defaultDaily = state.effectiveDailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
            val initialSpec = existingCustom ?: CustomScheduleSpec(
                startDayOffset = 0,
                dailyTimesMinuteOfDay = DoseScheduleCalculator.defaultTimesForDailyCount(defaultDaily),
                totalDays = state.effectiveTotalDays.coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS),
            )

            YakCustomScheduleScreen(
                todayEpochDay = state.todayEpochDay,
                initialSpec = initialSpec,
                currentMinuteOfDay = state.currentMinuteOfDay,
                onApply = { spec -> onIntent(DurResultIntent.ApplyCustomSchedule(spec)) },
                onBack = { onIntent(DurResultIntent.DismissCustomScheduleSheet) },
            )
        }

        if (state.sheetState is DurSheetState.MixedDosageGuideDialog) {
            AlertDialog(
                onDismissRequest = { onIntent(DurResultIntent.DismissMixedDosageGuide) },
                modifier = Modifier.testTag(YakTestTags.DUR_MIXED_DOSAGE_DIALOG),
                title = {
                    Text(
                        text = "알람을 약마다 따로 받고 싶다면?",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = YakColors.TextPrimary,
                    )
                },
                text = {
                    Text(
                        text = "한 봉투로 등록하면 선택한 일정 하나로 함께 알림이 울려요.\n\n" +
                            "일정이 다른 약은 아래 목록에서 [제외]를 눌러 먼저 빼고 등록한 뒤, '내 약봉투' 탭 오른쪽 위 [+] 버튼으로 따로 등록하거나 약봉투를 한 번 더 촬영해 등록해 주세요.",
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        color = YakColors.TextSecondary,
                        modifier = Modifier
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = { onIntent(DurResultIntent.DismissMixedDosageGuide) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag(YakTestTags.DUR_MIXED_DOSAGE_DIALOG_CONFIRM_BTN),
                    ) {
                        Text(
                            text = "확인",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.OnSafeGreenTint,
                        )
                    }
                },
                shape = RoundedCornerShape(20.dp),
                backgroundColor = YakColors.CardWhite,
            )
        }

        if (state.sheetState is DurSheetState.CapturedBagPreview) {
            val previewBytes = state.prescription?.capturedBagImage?.bytes?.takeIf { it.isNotEmpty() }
            if (previewBytes != null) {
                CapturedBagZoomDialog(
                    imageBytes = previewBytes,
                    onDismiss = { onIntent(DurResultIntent.DismissCapturedBagPreview) },
                )
            }
        }

        if (state.sheetState is DurSheetState.ConfirmIncludeConflictDialog) {
            val prescription = state.prescription
            val totalDrugCount = prescription?.drugs?.size ?: 0
            val actionsEnabled = !state.isRegisteringAlarms
            val dangerAlerts = state.durResult.alerts.filter { it.severity == DurSignal.DANGER }
            val pairSummary = if (dangerAlerts.isNotEmpty()) {
                val preview = dangerAlerts.take(2)
                    .joinToString("\n") { "• ${it.newDrugName} ↔ ${it.conflictingDrugName}" }
                val extra = if (dangerAlerts.size > 2) "\n외 ${dangerAlerts.size - 2}건" else ""
                "$preview$extra"
            } else {
                ""
            }
            val scheduleChangeNotice = if (
                prescription != null &&
                state.scheduleSelection is DurScheduleSelection.Preset &&
                state.safeDrugs.isNotEmpty()
            ) {
                val (allDaily, allDays) = prescription.representativeScheduleFor(prescription.drugs)
                if (allDaily != state.effectiveDailyCount || allDays != state.effectiveTotalDays) {
                    "전체 약 포함 시 1일 ${allDaily}회 · ${allDays}일 일정으로 알람이 맞춰집니다."
                } else {
                    ""
                }
            } else {
                ""
            }
            val dialogBody = buildString {
                if (pairSummary.isNotEmpty()) {
                    append(pairSummary)
                    append("\n\n")
                }
                append("의사·약사와 확인한 처방이라면 전체 ${totalDrugCount}종을 함께 등록할 수 있어요. 아직 확인하지 않았다면 함께 복용하지 말고 먼저 상담하세요.")
                if (scheduleChangeNotice.isNotEmpty()) {
                    append("\n\n")
                    append(scheduleChangeNotice)
                }
                append("\n\n본 앱은 의료기기가 아니며 알람 등록이 병용 복용의 안전을 보증하지 않아요. 등록 후에도 '내 약봉투'에서 병용금기 경고를 계속 확인할 수 있어요.")
            }
            AlertDialog(
                onDismissRequest = {
                    if (actionsEnabled) {
                        onIntent(DurResultIntent.DismissIncludeConflictDialog)
                    }
                },
                modifier = Modifier.testTag(YakTestTags.DUR_INCLUDE_CONFLICT_DIALOG),
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        YakDurStatusChip(
                            severity = DurSignal.DANGER,
                            label = "병용금기 확인 필요",
                            fontSize = 11.sp,
                        )
                        Text(
                            text = "병용금기 약을 포함해 등록할까요?",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.TextPrimary,
                        )
                    }
                },
                text = {
                    Text(
                        text = dialogBody,
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        color = YakColors.TextSecondary,
                        modifier = Modifier
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = { onIntent(DurResultIntent.ConfirmRegisterAllWithConflicts) },
                        enabled = actionsEnabled,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag(YakTestTags.DUR_INCLUDE_CONFLICT_CONFIRM_BTN),
                    ) {
                        Text(
                            text = "확인하고 전체 켜기",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.OnDangerRedTint,
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { onIntent(DurResultIntent.DismissIncludeConflictDialog) },
                        enabled = actionsEnabled,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag(YakTestTags.DUR_INCLUDE_CONFLICT_CANCEL_BTN),
                    ) {
                        Text(
                            text = "취소",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = YakColors.TextMuted,
                        )
                    }
                },
                shape = RoundedCornerShape(20.dp),
                backgroundColor = YakColors.CardWhite,
            )
        }
    }
}

@Composable
private fun DurResultTopHeader(
    onQuickAddClick: () -> Unit,
    showQuickAdd: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        YakTrafficLightEmblem()

        if (showQuickAdd) {
            val plusColor = YakColors.TextPrimary
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { onQuickAddClick() }
                    .semantics { contentDescription = "약 추가" }
                    .testTag(YakTestTags.DUR_QUICK_ADD_BTN),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.size(16.dp)) {
                    val stroke = 2.dp.toPx()
                    drawLine(
                        color = plusColor,
                        start = Offset(size.width / 2f, 0f),
                        end = Offset(size.width / 2f, size.height),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = plusColor,
                        start = Offset(0f, size.height / 2f),
                        end = Offset(size.width, size.height / 2f),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}

@Composable
private fun DualConflictTrafficHousing(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(YakColors.TrafficHousing, RoundedCornerShape(999.dp))
            .border(1.dp, YakColors.TrafficHousingBorder, RoundedCornerShape(999.dp))
            .semantics { contentDescription = "병용금기 및 주의 신호등" }
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        YakDurSignalIconBadge(
            severity = DurSignal.DANGER,
            size = 54.dp,
            orbFraction = 0.82f,
        )
        YakDurSignalIconBadge(
            severity = DurSignal.WARN,
            size = 54.dp,
            orbFraction = 0.82f,
        )
        Box(
            modifier = Modifier.size(54.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(YakColors.SocketDim, CircleShape),
            )
        }
    }
}

@Composable
private fun DurAnalyzingCopy(
    stage: BagScanStage = BagScanStage.INITIAL,
) {
    val pulseTransition = rememberInfiniteTransition(label = "dur_pulse_dot")
    val dotScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dur_pulse_scale",
    )
    val dotAlpha by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.55f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dur_pulse_alpha",
    )

    AnimatedContent(
        targetState = stage,
        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
        label = "dur_analyzing_copy",
    ) { currentStage ->
        val isDeepScan = currentStage == BagScanStage.DEEP_REANALYSIS
        val headline = if (isDeepScan) {
            "흐린 글씨가 있어\n더 꼼꼼히 다시 읽고 있어요"
        } else {
            "신호등을 돌려 안전한지\n확인하고 있어요"
        }
        val subtitle = if (isDeepScan) {
            "정확한 확인을 위해 조금 더 걸려요"
        } else {
            "먹고 있는 상비약·영양제와 성분 충돌 대조 중..."
        }
        val badgeText = if (isDeepScan) "정밀 재확인 중" else "식약처 DUR 실시간 검사 중"
        val badgeBg = if (isDeepScan) YakColors.WarnYellowTint else DurBadgeBg
        val badgeInk = if (isDeepScan) YakColors.OnWarnYellowTint else DurBadgeText
        val badgeDot = if (isDeepScan) YakColors.OnWarnYellowTint else YakColors.SafeGreenDark

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = headline,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                color = YakColors.TextPrimary,
                lineHeight = 32.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = subtitle,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(24.dp))
            Row(
                modifier = Modifier
                    .background(badgeBg, RoundedCornerShape(999.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .scale(dotScale)
                        .alpha(dotAlpha)
                        .background(badgeDot, CircleShape),
                )
                Text(
                    text = badgeText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = badgeInk,
                )
            }
        }
    }
}

@Composable
private fun DurScanErrorCard(
    message: String,
    onRetryClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(YakColors.CardWhite, RoundedCornerShape(20.dp))
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "약봉투를 다시 확인해 주세요",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = YakColors.TextPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = message,
            fontSize = 14.sp,
            color = YakColors.TextSecondary,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Button(
            onClick = onRetryClick,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .testTag(YakTestTags.DUR_RETRY_CAPTURE_BTN),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                backgroundColor = YakColors.SafeGreen,
                contentColor = Color.White,
            ),
        ) {
            Text("다시 촬영하기", fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun DurHeadlineBlock(state: DurResultUiState) {
    val headline = when {
        state.hasConflicts -> "잠깐! 확인이 필요한 약이 ${state.conflictingDrugCount}개 있어요"
        state.unverifiedDrugCount > 0 -> "등록된 약과 확인된 충돌은 없어요"
        else -> "안심하고 함께 드셔도 돼요"
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = headline,
            fontSize = 22.sp,
            fontWeight = FontWeight.ExtraBold,
            color = YakColors.TextPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag(YakTestTags.DUR_SIGNAL_HEADLINE),
        )
        if (!state.hasConflicts) {
            val subtitle = if (state.unverifiedDrugCount > 0) {
                "식약처 미확인 약품(${state.unverifiedDrugCount}종)은 약봉투 복약안내나 약사에게 한 번 더 확인해 주세요"
            } else {
                "먹고 있는 상비약·영양제와 부딪히는 성분이 없어요"
            }
            Text(
                text = subtitle,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
        } else if (state.isEfficacyOnlyWarn) {
            Text(
                text = "같은 계열 약이 ${state.durResult.alerts.size}건 겹쳐요. 처방받은 약이라면 주의사항만 확인하세요",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun DurConflictCard(
    alert: DurAlert,
    modifier: Modifier = Modifier,
) {
    val isDanger = alert.severity == DurSignal.DANGER
    val headerBg = if (isDanger) YakColors.DangerRedTint else YakColors.WarnYellowTint
    val badgeText = when {
        isDanger -> "병용금기 · 함께 복용 금지"
        alert.type == DurAlertType.EFFICACY_DUPLICATE -> "효능중복 · 주의"
        else -> "성분중복 · 주의"
    }
    val connector = if (isDanger) "↔" else "+"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(YakColors.CardWhite)
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(headerBg)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            YakDurStatusChip(
                severity = alert.severity,
                label = badgeText,
                containerColor = YakColors.CardWhite,
                borderColor = YakColors.BorderSubtle,
                fontSize = 12.sp,
                horizontalPadding = 10.dp,
                verticalPadding = 5.dp,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DurComparisonDrugBox(
                sourceLabel = "새 약봉투",
                isNewBag = true,
                drugName = alert.newDrugName,
                ingredientName = alert.newDrugIngredientName,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(1.dp)
                        .background(YakColors.DividerSubtle),
                )
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(if (isDanger) YakColors.DangerRedTint else YakColors.CardInnerRowBg)
                        .border(
                            width = 1.dp,
                            color = if (isDanger) YakColors.DangerRed.copy(alpha = 0.35f) else YakColors.BorderSubtle,
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = connector,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (isDanger) YakColors.OnDangerRedTint else YakColors.TextSecondary,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(1.dp)
                        .background(YakColors.DividerSubtle),
                )
            }

            DurComparisonDrugBox(
                sourceLabel = if (alert.isIntraPrescription) "새 약봉투" else "복용 중",
                isNewBag = alert.isIntraPrescription,
                drugName = alert.conflictingDrugName,
                ingredientName = alert.conflictingDrugIngredientName,
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(YakColors.DividerSubtle),
            )

            Text(
                text = alert.reason,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextSecondary,
                lineHeight = 20.sp,
            )
        }
    }
}

@Composable
private fun DurComparisonDrugBox(
    sourceLabel: String,
    isNewBag: Boolean,
    drugName: String,
    ingredientName: String,
) {
    val cleanName = drugName.trim()
    val subIngredient = extractDistinctIngredientSubtitle(cleanName, ingredientName)
    val chipBg = if (isNewBag) YakColors.SafeGreenTint else YakColors.SoftSurfaceChip
    val chipText = if (isNewBag) YakColors.OnSafeGreenTint else YakColors.TextSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(YakColors.CardInnerRowBg)
            .border(1.dp, YakColors.DividerSubtle, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .widthIn(min = 68.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(chipBg)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = sourceLabel,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = chipText,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = cleanName,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.TextPrimary,
                lineHeight = 20.sp,
            )
            if (subIngredient != null) {
                Text(
                    text = subIngredient,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = YakColors.TextSecondary,
                    lineHeight = 18.sp,
                )
            }
        }
    }
}

private val INGREDIENT_DEDUPE_REGEX = Regex("[\\s·(),/-]")

internal fun extractDistinctIngredientSubtitle(name: String, ingredientName: String): String? {
    val cleanName = name.trim()
    val cleanIngredient = ingredientName.trim()
    if (cleanIngredient.isBlank()) return null
    val compactName = cleanName.replace(INGREDIENT_DEDUPE_REGEX, "").lowercase()
    val compactIngredient = cleanIngredient.replace(INGREDIENT_DEDUPE_REGEX, "").lowercase()
    return if (compactName.contains(compactIngredient)) null else cleanIngredient
}

@Composable
private fun FirstDoseSelectionCard(
    state: DurResultUiState,
    isCompactConflictMode: Boolean,
    onSelectSlot: (FirstDoseSlot) -> Unit,
    onOpenCustomSchedule: () -> Unit,
    onOpenMixedDosageGuide: () -> Unit,
    onDismissTooltip: () -> Unit,
) {
    val cardTitle = if (isCompactConflictMode) {
        "첫 복용 시간"
    } else {
        "첫 복용을 언제 시작할까요?"
    }
    val customSelection = state.scheduleSelection as? DurScheduleSelection.Custom

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(YakColors.CardWhite, RoundedCornerShape(20.dp))
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = cardTitle,
                fontSize = if (isCompactConflictMode) 15.sp else 16.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !state.isRegisteringAlarms, role = Role.Button) {
                        onOpenCustomSchedule()
                    }
                    .padding(horizontal = 6.dp, vertical = 4.dp)
                    .testTag(YakTestTags.DUR_CUSTOM_SCHEDULE_BTN),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (customSelection != null) "수정 ›" else "직접 설정하기 ›",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = YakColors.OnSafeGreenTint,
                )
            }
        }

        AnimatedVisibility(
            visible = state.hasMixedDrugDosages,
            enter = fadeIn(tween(durationMillis = 220)) +
                expandVertically(animationSpec = tween(durationMillis = 220)),
            exit = fadeOut(tween(durationMillis = 180)) +
                shrinkVertically(animationSpec = tween(durationMillis = 200)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MixedDosageBannerShape)
                    .background(YakColors.WarnYellowTint)
                    .border(1.dp, YakColors.WarnYellow.copy(alpha = 0.45f), MixedDosageBannerShape)
                    .pointerInput(state.isRegisteringAlarms) {
                        if (!state.isRegisteringAlarms) {
                            detectTapGestures { onOpenMixedDosageGuide() }
                        }
                    }
                    .padding(start = 12.dp, end = 2.dp, top = 4.dp, bottom = 4.dp)
                    .testTag(YakTestTags.DUR_MIXED_DOSAGE_BANNER),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val dangerHighlightColor = YakColors.OnDangerRedTint
                Text(
                    text = buildAnnotatedString {
                        withStyle(
                            SpanStyle(
                                color = dangerHighlightColor,
                                fontWeight = FontWeight.Bold,
                            ),
                        ) {
                            append("약마다 복용 일수·횟수가 달라요.")
                        }
                        append(" 알람은 아래 일정 하나로 같이 울려요.")
                    },
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 18.sp,
                    color = YakColors.OnWarnYellowTint,
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 6.dp),
                )
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !state.isRegisteringAlarms, role = Role.Button) {
                            onOpenMixedDosageGuide()
                        }
                        .semantics { contentDescription = "개별 알람 등록 방법 안내" }
                        .testTag(YakTestTags.DUR_MIXED_DOSAGE_INFO_BTN),
                    contentAlignment = Alignment.Center,
                ) {
                    InfoCircleOutlineIcon(
                        tint = YakColors.OnWarnYellowTint,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        if (customSelection != null) {
            val spec = customSelection.spec
            val recurrenceText = DoseScheduleCalculator.formatRecurrenceSummary(spec)
            val timesText = spec.dailyTimesMinuteOfDay
                .joinToString(" · ") { DoseScheduleCalculator.formatMinuteOfDayKorean(it) }
            val startLabel = when (spec.startDayOffset) {
                0 -> "오늘"
                1 -> "내일"
                else -> "${spec.startDayOffset}일 뒤"
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(YakColors.SafeGreenTint)
                    .border(1.dp, YakColors.SafeGreen, RoundedCornerShape(12.dp))
                    .clickable(enabled = !state.isRegisteringAlarms, role = Role.Button) {
                        onOpenCustomSchedule()
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                val durationLabel = if (spec.isUnlimited) "무제한" else "${spec.effectiveFixedDays}일"
                Text(
                    text = "$startLabel 시작 · $recurrenceText ($timesText) · $durationLabel",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.OnSafeGreenTint,
                    lineHeight = 18.sp,
                )
            }
        }

        val rec = state.recommendation
        val options = rec?.options.orEmpty()
        val targetSlot = rec?.recommendedSlot ?: FirstDoseSlot.IMMEDIATE_CURRENT_MEAL
        val tooltipText = rec?.tooltipMessage.orEmpty()

        Column(modifier = Modifier.fillMaxWidth()) {
            AnimatedVisibility(
                visible = !isCompactConflictMode &&
                    state.isTooltipVisible &&
                    rec != null &&
                    rec.showProximityTooltip &&
                    tooltipText.isNotBlank(),
                enter = fadeIn(tween(durationMillis = 220)),
                exit = fadeOut(tween(durationMillis = 220)) +
                    shrinkVertically(
                        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onDismissTooltip() }
                        .testTag(YakTestTags.DUR_TOOLTIP_BUBBLE),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(YakColors.TrafficHousing, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = "💡 $tooltipText",
                            fontSize = 12.sp,
                            color = Color.White,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 18.sp,
                        )
                    }
                    if (options.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            options.forEach { opt ->
                                Box(
                                    modifier = Modifier.weight(1f),
                                    contentAlignment = Alignment.TopCenter,
                                ) {
                                    if (opt.slot == targetSlot) {
                                        TooltipDownArrow(color = YakColors.TrafficHousing)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                options.forEach { opt ->
                    val selected = state.scheduleSelection is DurScheduleSelection.Preset && opt.slot == state.selectedSlot
                    val chipsEnabled = !state.isRegisteringAlarms
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .alpha(if (chipsEnabled) 1f else 0.45f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) YakColors.SafeGreenTint else YakColors.CardInnerRowBg)
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) YakColors.SafeGreen else YakColors.BorderSubtle,
                                shape = RoundedCornerShape(14.dp),
                            )
                            .selectable(
                                selected = selected,
                                enabled = chipsEnabled,
                                role = Role.RadioButton,
                                onClick = { onSelectSlot(opt.slot) },
                            )
                            .padding(vertical = 10.dp, horizontal = 6.dp)
                            .testTag("${YakTestTags.DUR_SLOT_CHIP_PREFIX}${opt.slot.name}"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = opt.title,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) YakColors.TextPrimary else YakColors.TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = opt.subtitle,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) YakColors.OnSafeGreenTint else YakColors.TextMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        if (!isCompactConflictMode) {
            state.alarmPlan?.let { plan ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(YakColors.CanvasBg, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (plan.totalDoses <= 0) {
                            "첫 복용: ${plan.firstDoseLabel} → ${plan.completionLabel}"
                        } else {
                            "첫 복용: ${plan.firstDoseLabel} → 완주: ${plan.completionLabel}"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = YakColors.OnSafeGreenTint,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun DurBottomActionBar(
    state: DurResultUiState,
    onConfirmRegisterAlarms: () -> Unit,
    onRequestRegisterAllWithConflicts: () -> Unit,
    onDismissWithoutAlarms: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(YakColors.CanvasBg)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "본 앱은 의료기기가 아니며 AI 인식 및 식약처 공공데이터 기반 참고 정보입니다. 정확한 복약 지도는 의사·약사와 상담하세요.",
            fontSize = 11.sp,
            color = YakColors.TextMuted,
            textAlign = TextAlign.Center,
        )

        val regError = state.registrationError
        if (!regError.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(YakColors.DangerRedTint)
                    .border(1.dp, YakColors.DangerRed.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                Text(
                    text = regError,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = YakColors.OnDangerRedTint,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        val actionsEnabled = !state.isRegisteringAlarms
        val customSpec = (state.scheduleSelection as? DurScheduleSelection.Custom)?.spec
        val isUnlimited = customSpec?.isUnlimited == true || (state.alarmPlan?.totalDoses ?: 1) <= 0
        val totalDrugCount = state.prescription?.drugs?.size ?: 0
        val includeAllLabel = when {
            state.isRegisteringWithConflicts -> "알람 저장 중..."
            isUnlimited -> "충돌 약 포함 전체 ${totalDrugCount}종 무제한 알람 켜기"
            else -> "충돌 약 포함 전체 ${totalDrugCount}종 알람 켜기"
        }
        when {
            !state.hasConflicts -> {
                val totalDays = customSpec?.effectiveFixedDays ?: state.evaluatedContent?.effectiveTotalDays
                val ctaLabel = when {
                    state.isRegisteringAlarms -> "알람 저장 중..."
                    isUnlimited -> "이대로 무제한 알람 한 번에 켜기"
                    totalDays != null && totalDays > 0 -> "이대로 ${totalDays}일치 알람 한 번에 켜기"
                    else -> "이대로 알람 한 번에 켜기"
                }
                Button(
                    onClick = onConfirmRegisterAlarms,
                    enabled = actionsEnabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .testTag(YakTestTags.DUR_REGISTER_ALARMS_BTN),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = YakColors.SafeGreen,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(ctaLabel, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                }
            }

            state.isEfficacyOnlyWarn -> {
                Button(
                    onClick = onConfirmRegisterAlarms,
                    enabled = actionsEnabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .testTag(YakTestTags.DUR_REGISTER_ALARMS_BTN),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = YakColors.SafeGreen,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(
                        text = when {
                            state.isRegisteringAlarms -> "알람 저장 중..."
                            isUnlimited -> "주의사항 확인하고 무제한 알람 켜기"
                            else -> "주의사항 확인하고 전체 알람 켜기"
                        },
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .alpha(if (actionsEnabled) 1f else 0.45f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = actionsEnabled, role = Role.Button) { onDismissWithoutAlarms() }
                        .testTag(YakTestTags.DUR_DISMISS_WITHOUT_ALARM_BTN),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "알람 켜지 않고 닫기",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = YakColors.TextMuted,
                    )
                }
            }

            state.safeDrugs.isNotEmpty() -> {
                Button(
                    onClick = onConfirmRegisterAlarms,
                    enabled = actionsEnabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag(YakTestTags.DUR_REGISTER_ALARMS_BTN),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = YakColors.SafeGreen,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(
                        text = when {
                            state.isRegisteringSafeOnly -> "알람 저장 중..."
                            isUnlimited -> "안전한 ${state.safeDrugs.size}종만 무제한 알람 켜기"
                            else -> "충돌 약 빼고 안전한 ${state.safeDrugs.size}종만 알람 켜기"
                        },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                }
                DurIncludeConflictActionButton(
                    label = includeAllLabel,
                    hasDanger = state.hasDanger,
                    enabled = actionsEnabled,
                    minHeight = 50.dp,
                    onClick = onRequestRegisterAllWithConflicts,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .alpha(if (actionsEnabled) 1f else 0.45f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = actionsEnabled, role = Role.Button) { onDismissWithoutAlarms() }
                        .testTag(YakTestTags.DUR_DISMISS_WITHOUT_ALARM_BTN),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "알람 켜지 않고 닫기",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = YakColors.TextMuted,
                    )
                }
            }

            else -> {
                DurIncludeConflictActionButton(
                    label = includeAllLabel,
                    hasDanger = state.hasDanger,
                    enabled = actionsEnabled,
                    minHeight = 56.dp,
                    onClick = onRequestRegisterAllWithConflicts,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .alpha(if (actionsEnabled) 1f else 0.45f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = actionsEnabled, role = Role.Button) { onDismissWithoutAlarms() }
                        .testTag(YakTestTags.DUR_DISMISS_WITHOUT_ALARM_BTN),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "알람 켜지 않고 닫기",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = YakColors.TextMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun DurIncludeConflictActionButton(
    label: String,
    hasDanger: Boolean,
    enabled: Boolean,
    minHeight: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
) {
    val bgColor = if (hasDanger) YakColors.CardWhite else YakColors.WarnYellowTint
    val borderColor = if (hasDanger) YakColors.DangerRed else YakColors.WarnYellow
    val textColor = if (hasDanger) YakColors.OnDangerRedTint else YakColors.OnWarnYellowTint
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .background(bgColor)
            .border(width = 1.5.dp, color = borderColor, shape = shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .testTag(YakTestTags.DUR_REGISTER_ALL_WITH_CONFLICTS_BTN)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = textColor,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun TooltipDownArrow(color: Color) {
    Spacer(
        modifier = Modifier
            .size(width = 14.dp, height = 7.dp)
            .drawWithCache {
                val topOverlap = -1.dp.toPx()
                val path = Path().apply {
                    moveTo(0f, topOverlap)
                    lineTo(size.width, topOverlap)
                    lineTo(size.width / 2f, size.height)
                    close()
                }
                onDrawBehind {
                    drawPath(path = path, color = color)
                }
            },
    )
}

@Composable
private fun ScannedDrugCard(
    drug: DrugSummary,
    actionsEnabled: Boolean = true,
    editEnabled: Boolean = actionsEnabled,
    onEditClick: () -> Unit,
    onRemoveClick: () -> Unit,
) {
    val origin = drug.origin
    val isUnverifiedOcr = origin == DrugOrigin.UnverifiedOcr
    val normalizedClass = drug.drugClass.trim()
    val subtitleText = when (origin) {
        DrugOrigin.ManualCustom -> "성분 정보가 없어 성분 충돌 확인은 건너뛰어요"
        DrugOrigin.UnverifiedOcr -> {
            if (drug.oneLineEfficacy.isBlank() || drug.oneLineEfficacy.startsWith("처방약 (약봉투")) {
                "봉투에 적힌 약 이름과 같은지 확인해 주세요"
            } else if (drug.oneLineEfficacy.trim() == normalizedClass) {
                ""
            } else {
                drug.oneLineEfficacy.trim()
            }
        }
        DrugOrigin.MfdsVerified,
        DrugOrigin.HealthFunctionalFood,
        -> if (drug.oneLineEfficacy.trim() == normalizedClass) "" else drug.oneLineEfficacy.trim()
    }
    val neutralBadge: Pair<String, String>? = when (origin) {
        DrugOrigin.UnverifiedOcr -> null
        DrugOrigin.ManualCustom -> "직접 입력" to "${YakTestTags.DUR_MANUAL_BADGE_PREFIX}${drug.itemSeq}"
        DrugOrigin.MfdsVerified,
        DrugOrigin.HealthFunctionalFood,
        -> normalizedClass.takeIf { it.isNotBlank() }?.let {
            it to "${YakTestTags.DUR_DRUG_CLASS_CHIP_PREFIX}${drug.itemSeq}"
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(YakColors.CardWhite, RoundedCornerShape(20.dp))
            .border(
                width = if (isUnverifiedOcr) 1.5.dp else 1.dp,
                color = if (isUnverifiedOcr) YakColors.WarnYellow else YakColors.BorderSubtle,
                shape = RoundedCornerShape(20.dp),
            )
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PillThumbnail(
            imageUrl = drug.pillImageUrl,
            contentDescription = drug.name,
            drugName = drug.name,
            containerColor = when (origin) {
                DrugOrigin.UnverifiedOcr -> YakColors.WarnYellowTint
                DrugOrigin.ManualCustom -> YakColors.CardInnerRowBg
                DrugOrigin.MfdsVerified,
                DrugOrigin.HealthFunctionalFood,
                -> YakColors.SafeGreenTintSoft
            },
            modifier = Modifier
                .size(52.dp)
                .then(
                    if (isUnverifiedOcr) {
                        Modifier.border(1.dp, YakColors.WarnYellow, RoundedCornerShape(14.dp))
                    } else {
                        Modifier
                    },
                ),
            cornerRadius = 14.dp,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (isUnverifiedOcr) {
                YakDurStatusChip(
                    severity = DurSignal.WARN,
                    label = "식약처 미확인",
                    fontSize = 11.sp,
                    modifier = Modifier
                        .padding(bottom = 2.dp)
                        .testTag("${YakTestTags.DUR_UNVERIFIED_BADGE_PREFIX}${drug.itemSeq}"),
                )
            } else if (neutralBadge != null) {
                Box(
                    modifier = Modifier
                        .padding(bottom = 2.dp)
                        .background(YakColors.SoftSurfaceChip, RoundedCornerShape(999.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .testTag(neutralBadge.second),
                ) {
                    Text(
                        text = neutralBadge.first,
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
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitleText.isNotBlank()) {
                Text(
                    text = subtitleText,
                    fontSize = 13.sp,
                    color = YakColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val caution = drug.cautionTag
            if (!caution.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .background(YakColors.WarnYellowTint, RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = caution,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = YakColors.OnWarnYellowTint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (isUnverifiedOcr) {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.End,
            ) {
                Box(
                    modifier = Modifier
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .alpha(if (editEnabled) 1f else 0.45f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(YakColors.SafeGreenTint)
                        .clickable(enabled = editEnabled, role = Role.Button) { onEditClick() }
                        .semantics { contentDescription = "${drug.name} 검색해서 수정" }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("${YakTestTags.DUR_EDIT_DRUG_BTN_PREFIX}${drug.itemSeq}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "수정",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = YakColors.OnSafeGreenTint,
                        maxLines = 1,
                    )
                }
                RemoveRecognizedDrugButton(drug = drug, enabled = actionsEnabled, onRemoveClick = onRemoveClick)
            }
        } else {
            RemoveRecognizedDrugButton(drug = drug, enabled = actionsEnabled, onRemoveClick = onRemoveClick)
        }
    }
}

@Composable
private fun InfoCircleOutlineIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val strokeWidth = 1.7.dp.toPx()
            val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val w = size.width
            val h = size.height
            val center = Offset(w * 0.50f, h * 0.50f)
            val radius = (minOf(w, h) * 0.50f) - strokeWidth * 0.7f
            val dotCenter = Offset(w * 0.50f, h * 0.30f)
            val dotRadius = strokeWidth * 0.65f
            val lineStart = Offset(w * 0.50f, h * 0.45f)
            val lineEnd = Offset(w * 0.50f, h * 0.71f)
            onDrawBehind {
                drawCircle(color = tint, radius = radius, center = center, style = stroke)
                drawCircle(color = tint, radius = dotRadius, center = dotCenter)
                drawLine(color = tint, start = lineStart, end = lineEnd, strokeWidth = strokeWidth, cap = StrokeCap.Round)
            }
        },
    )
}

@Composable
private fun RemoveRecognizedDrugButton(
    drug: DrugSummary,
    enabled: Boolean = true,
    onRemoveClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(10.dp))
            .background(YakColors.CardInnerRowBg)
            .clickable(enabled = enabled, role = Role.Button) { onRemoveClick() }
            .semantics { contentDescription = "${drug.name} 목록에서 제외" }
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("${YakTestTags.DUR_REMOVE_DRUG_BTN_PREFIX}${drug.itemSeq}"),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "제외",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = YakColors.TextSecondary,
            maxLines = 1,
        )
    }
}
