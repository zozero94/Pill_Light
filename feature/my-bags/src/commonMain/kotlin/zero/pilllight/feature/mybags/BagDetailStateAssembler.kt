package zero.pilllight.feature.mybags

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.BagFolder
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.DurAlert
import zero.pilllight.core.model.FolderId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.ScheduleDuration
import zero.pilllight.core.mvi.ClockProvider
import zero.pilllight.domain.repository.MedicationRepository
import zero.pilllight.domain.usecase.DoseScheduleCalculator
import zero.pilllight.domain.usecase.EvaluateDurSignalUseCase
import zero.pilllight.domain.usecase.resolveDefaultBagTitle

internal data class BagDetailLoadedSnapshot(
    val title: String,
    val medications: List<ActiveMedication>,
    val folders: List<BagFolder>,
    val currentFolderId: FolderId?,
    val durAlerts: List<DurAlert>,
    val isCompleted: Boolean,
    val isMerged: Boolean,
    val alarmEnabled: Boolean,
    val dailyCount: Int,
    val remainingDoses: Int,
    val totalDoses: Int,
    val isUnlimited: Boolean,
    val mealRelation: String,
    val alarmTimesSummary: String,
    val savedScheduleSpec: CustomScheduleSpec?,
    val todayEpochDay: Long,
    val currentMinuteOfDay: Int,
    val primaryPrescriptionId: PrescriptionId,
)

internal class BagDetailStateAssembler(
    private val target: BagDetailTarget,
    private val medicationRepository: MedicationRepository,
    private val evaluateDurSignalUseCase: EvaluateDurSignalUseCase,
    private val clockProvider: ClockProvider,
    private val durDispatcher: CoroutineDispatcher,
) {
    suspend fun loadDetailSnapshot(
        allMeds: List<ActiveMedication>,
        groupMeds: List<ActiveMedication>,
        folders: List<BagFolder>,
        lastKnownScheduleSpec: CustomScheduleSpec?,
    ): Pair<BagDetailLoadedSnapshot, CustomScheduleSpec?> {
        val validFolderIds = folders.map { it.id }.toSet()
        val first = groupMeds.first()
        val byRx = groupMeds.groupBy { it.effectivePrescriptionId }
        val distinctRxIds = byRx.keys.toList()
        val isCompleted = target is BagDetailTarget.CompletedBag || groupMeds.all { it.isCompleted }
        val isMerged = !isCompleted && distinctRxIds.size >= 2
        val scheduledMed = groupMeds.firstOrNull { it.isScheduled }
        val hasUnlimitedMed = groupMeds.any { it.isScheduled && it.isUnlimitedSchedule }
        val persistedSpec = if (isMerged) {
            val perRxSpecs = byRx.values.map { rxMeds -> rxMeds.firstNotNullOfOrNull { it.customScheduleSpec } }
            if (perRxSpecs.all { it != null } && perRxSpecs.distinct().size == 1) perRxSpecs.first() else null
        } else {
            groupMeds.firstNotNullOfOrNull { it.customScheduleSpec }
        }
        val alarmEnabled = !isCompleted && scheduledMed != null
        val dailyCount = scheduledMed?.scheduledOrNull?.dailyCount
            ?: persistedSpec?.dailyCount
            ?: lastKnownScheduleSpec?.dailyCount
            ?: 3
        val remainingDoses = scheduledMed?.scheduledOrNull?.remainingDoses ?: 0
        val totalDoses = scheduledMed?.scheduledOrNull?.totalDoses
            ?: persistedSpec?.totalDoses
            ?: lastKnownScheduleSpec?.totalDoses
            ?: 0
        val mealRelation = scheduledMed?.mealRelation?.ifBlank { "식후 30분" } ?: first.mealRelation
        val nowMin = clockProvider.nowEpochMinutes()
        val localHm = clockProvider.currentHourMinute()
        val todayEpochDay = DoseScheduleCalculator.todayLocalEpochDay(nowMin, localHm)
        val currentMinuteOfDay = localHm.first * 60 + localHm.second

        val resolvedSpec: CustomScheduleSpec? = when {
            persistedSpec != null && alarmEnabled -> {
                val pendingAlarms = medicationRepository.getPendingAlarmMinutesForPrescriptions(distinctRxIds)
                val liveOffset = DoseScheduleCalculator.resolveEffectiveStartDayOffset(
                    pendingAlarms = pendingAlarms,
                    now = nowMin,
                    localHourMinute = localHm,
                )
                persistedSpec.copy(startDayOffset = liveOffset)
            }
            persistedSpec != null -> persistedSpec.copy(startDayOffset = 0)
            alarmEnabled -> {
                val pendingAlarms = medicationRepository.getPendingAlarmMinutesForPrescriptions(distinctRxIds)
                val inferred = DoseScheduleCalculator.inferSpecFromPendingAlarms(
                    pendingAlarms = pendingAlarms,
                    fallbackDailyCount = dailyCount,
                    fallbackTotalDoses = totalDoses,
                    now = nowMin,
                    localHourMinute = localHm,
                )
                if (hasUnlimitedMed) inferred.copy(duration = ScheduleDuration.Unlimited) else inferred
            }
            else -> lastKnownScheduleSpec
        }

        val timesSummary = if (alarmEnabled && resolvedSpec != null) {
            DoseScheduleCalculator.formatSpecWithTimesSummary(resolvedSpec)
        } else {
            ""
        }
        val title = if (isMerged) {
            byRx.values.map(::resolveDefaultBagTitle).distinct().joinToString(" + ")
        } else {
            resolveDefaultBagTitle(groupMeds)
        }

        val durAlerts: List<DurAlert> = if (isCompleted) {
            emptyList()
        } else {
            val activeGroupId = (target as? BagDetailTarget.ActiveGroup)?.cardGroupId ?: first.effectiveCardGroupId
            withContext(durDispatcher) {
                val otherActiveDrugs = allMeds
                    .filter { !it.isCompleted && it.effectiveCardGroupId != activeGroupId }
                    .map { it.drug }
                evaluateDurSignalUseCase(
                    newDrugs = groupMeds.map { it.drug },
                    existingDrugs = otherActiveDrugs,
                ).alerts
            }
        }

        val snapshot = BagDetailLoadedSnapshot(
            title = title,
            medications = groupMeds,
            folders = folders,
            currentFolderId = first.folderId?.takeIf { it in validFolderIds },
            durAlerts = durAlerts,
            isCompleted = isCompleted,
            isMerged = isMerged,
            alarmEnabled = alarmEnabled,
            dailyCount = dailyCount,
            remainingDoses = remainingDoses,
            totalDoses = totalDoses,
            isUnlimited = alarmEnabled && (hasUnlimitedMed || resolvedSpec?.isUnlimited == true),
            mealRelation = mealRelation,
            alarmTimesSummary = timesSummary,
            savedScheduleSpec = resolvedSpec,
            todayEpochDay = todayEpochDay,
            currentMinuteOfDay = currentMinuteOfDay,
            primaryPrescriptionId = first.effectivePrescriptionId,
        )
        return snapshot to (resolvedSpec ?: lastKnownScheduleSpec)
    }

    fun resolveNextSheetState(
        currentSheet: BagDetailSheetState,
        groupMeds: List<ActiveMedication>,
        isCompleted: Boolean,
        alarmEnabled: Boolean,
    ): BagDetailSheetState = when (currentSheet) {
        is BagDetailSheetState.ConfirmRemoveDrug -> {
            val stillPresent = groupMeds.firstOrNull { it.id == currentSheet.medicationId }
            if (stillPresent == null || isCompleted) {
                BagDetailSheetState.Hidden
            } else {
                buildConfirmRemoveDrugSheet(
                    med = stillPresent,
                    groupMeds = groupMeds,
                    hasAlarm = alarmEnabled,
                )
            }
        }
        is BagDetailSheetState.EditSchedule,
        BagDetailSheetState.SelectFolder,
        -> if (isCompleted) BagDetailSheetState.Hidden else currentSheet
        else -> currentSheet
    }

    fun buildConfirmRemoveDrugSheet(
        med: ActiveMedication,
        groupMeds: List<ActiveMedication>,
        hasAlarm: Boolean,
    ): BagDetailSheetState.ConfirmRemoveDrug {
        val isLastDrugInBag = groupMeds.size <= 1
        val distinctRxCount = groupMeds.map { it.effectivePrescriptionId }.distinct().size
        val emptiesSubPrescription = !isLastDrugInBag &&
            groupMeds.count { it.effectivePrescriptionId == med.effectivePrescriptionId } <= 1
        val willUnmergeRemainingBag = emptiesSubPrescription && distinctRxCount == 2
        return BagDetailSheetState.ConfirmRemoveDrug(
            medicationId = med.id,
            drugName = med.drug.name,
            isLastDrugInBag = isLastDrugInBag,
            emptiesSubPrescription = emptiesSubPrescription,
            willUnmergeRemainingBag = willUnmergeRemainingBag,
            hasAlarm = hasAlarm,
        )
    }
}
