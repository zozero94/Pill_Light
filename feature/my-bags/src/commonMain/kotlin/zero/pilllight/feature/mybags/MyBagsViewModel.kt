package zero.pilllight.feature.mybags

import androidx.lifecycle.viewModelScope
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.BagFolder
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.DurSignal
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.FolderId
import zero.pilllight.core.model.clockTime
import zero.pilllight.core.mvi.ClockProvider
import zero.pilllight.core.mvi.MviViewModel
import zero.pilllight.domain.repository.AlarmScheduler
import zero.pilllight.domain.repository.MedicationRepository
import zero.pilllight.domain.usecase.DoseScheduleCalculator
import zero.pilllight.domain.usecase.EvaluateDurSignalUseCase
import zero.pilllight.domain.usecase.ResyncUpcomingAlarmsUseCase
import zero.pilllight.domain.usecase.resolveDefaultBagTitle

class MyBagsViewModel(
    private val medicationRepository: MedicationRepository,
    private val evaluateDurSignalUseCase: EvaluateDurSignalUseCase,
    private val clockProvider: ClockProvider,
    private val alarmScheduler: AlarmScheduler? = null,
    private val durDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : MviViewModel<MyBagsUiState, MyBagsIntent, MyBagsEffect>(MyBagsUiState()) {

    private var blockedMergePairs: Set<Pair<CardGroupId, CardGroupId>> = emptySet()
    private var lastDurCacheKey: List<String>? = null
    private var lastCautionByCardId: Map<CardGroupId, DurSignal> = emptyMap()
    private var pendingCreatedFolderId: FolderId? = null
    private var isMutating: Boolean = false

    init {
        viewModelScope.launch {
            combine(
                medicationRepository.observeActiveMedications(),
                medicationRepository.observeFolders(),
            ) { medications, folders -> medications to folders }
                .collectLatest { (medications, folders) ->
                    rebuildState(medications, folders)
                }
        }
    }

    override fun onIntent(intent: MyBagsIntent) {
        when (intent) {
            is MyBagsIntent.SelectFilter -> {
                updateState { copy(selectedFilter = intent.filter, dragState = CardDragState.Idle) }
            }

            MyBagsIntent.DismissDragHint -> updateState { copy(dragHintDismissed = true) }
            MyBagsIntent.DismissFeedbackBanner -> updateState { copy(feedbackBanner = null) }

            MyBagsIntent.OpenCreateFolderSheet -> {
                val existingNames = currentState.folders.map { it.name }.toSet()
                val recommended = MyBagsSheetState.CreateFolder.DEFAULT_RECOMMENDED_FOLDER_NAMES
                    .filterNot { it in existingNames }
                    .ifEmpty { MyBagsSheetState.CreateFolder.DEFAULT_RECOMMENDED_FOLDER_NAMES }
                updateState {
                    copy(sheetState = MyBagsSheetState.CreateFolder(recommendedNames = recommended))
                }
            }

            MyBagsIntent.CloseCreateFolderSheet -> {
                if (currentState.sheetState is MyBagsSheetState.CreateFolder) {
                    updateState { copy(sheetState = MyBagsSheetState.Hidden) }
                }
            }

            is MyBagsIntent.UpdateFolderName -> {
                val clipped = intent.name.replace('\n', ' ').replace('\r', ' ').take(MyBagsSheetState.CreateFolder.MAX_NAME_LENGTH)
                updateState {
                    val sheet = sheetState as? MyBagsSheetState.CreateFolder ?: return@updateState this
                    copy(sheetState = sheet.copy(name = clipped))
                }
            }

            is MyBagsIntent.SelectRecommendedFolderName -> {
                val clipped = intent.name.take(MyBagsSheetState.CreateFolder.MAX_NAME_LENGTH)
                updateState {
                    val sheet = sheetState as? MyBagsSheetState.CreateFolder ?: return@updateState this
                    copy(sheetState = sheet.copy(name = clipped))
                }
            }

            MyBagsIntent.ClearFolderName -> {
                updateState {
                    val sheet = sheetState as? MyBagsSheetState.CreateFolder ?: return@updateState this
                    copy(sheetState = sheet.copy(name = ""))
                }
            }

            is MyBagsIntent.ToggleFolderCardSelection -> {
                updateState {
                    val sheet = sheetState as? MyBagsSheetState.CreateFolder ?: return@updateState this
                    val current = sheet.selectedCardGroupIds
                    val next = if (intent.cardGroupId in current) {
                        current - intent.cardGroupId
                    } else {
                        current + intent.cardGroupId
                    }
                    copy(sheetState = sheet.copy(selectedCardGroupIds = next))
                }
            }

            MyBagsIntent.SubmitCreateFolder -> submitCreateFolder()

            is MyBagsIntent.OpenFolderManageSheet -> {
                updateState {
                    copy(sheetState = MyBagsSheetState.FolderManage(folder = intent.folder, renameInput = intent.folder.name))
                }
            }

            MyBagsIntent.CloseFolderManageSheet -> {
                if (currentState.sheetState is MyBagsSheetState.FolderManage) {
                    updateState { copy(sheetState = MyBagsSheetState.Hidden) }
                }
            }

            is MyBagsIntent.UpdateManageFolderRename -> {
                val clipped = intent.name.replace('\n', ' ').replace('\r', ' ').take(MyBagsSheetState.CreateFolder.MAX_NAME_LENGTH)
                updateState {
                    val sheet = sheetState as? MyBagsSheetState.FolderManage ?: return@updateState this
                    copy(sheetState = sheet.copy(renameInput = clipped))
                }
            }

            MyBagsIntent.SubmitRenameFolder -> {
                val sheet = currentState.sheetState as? MyBagsSheetState.FolderManage ?: return
                val trimmed = sheet.renameInput.trim()
                if (trimmed.isEmpty()) return
                val folder = sheet.folder
                launchMutation {
                    medicationRepository.renameFolder(folder.id, trimmed)
                    updateState {
                        val updatedFilter = when (val f = selectedFilter) {
                            is BagFilterTab.Folder -> if (f.folderId == folder.id) f.copy(name = trimmed) else f
                            else -> f
                        }
                        copy(
                            selectedFilter = updatedFilter,
                            sheetState = MyBagsSheetState.Hidden,
                            feedbackBanner = "'$trimmed' 폴더로 이름을 바꿨어요",
                        )
                    }
                }
            }

            is MyBagsIntent.DeleteFolder -> {
                val targetFolderId = intent.folderId
                launchMutation {
                    if (pendingCreatedFolderId == targetFolderId) {
                        pendingCreatedFolderId = null
                    }
                    medicationRepository.deleteFolder(targetFolderId)
                    updateState {
                        val resetFilter = if (selectedFilter is BagFilterTab.Folder &&
                            selectedFilter.folderId == targetFolderId
                        ) {
                            BagFilterTab.AllActive
                        } else {
                            selectedFilter
                        }
                        copy(
                            selectedFilter = resetFilter,
                            sheetState = MyBagsSheetState.Hidden,
                            feedbackBanner = "폴더를 삭제했어요. 안에 있던 약은 '전체'에 그대로 있어요",
                        )
                    }
                }
            }

            is MyBagsIntent.StartDrag -> {
                if (currentState.isCompletedTab) return
                updateState {
                    copy(
                        dragState = CardDragState.Dragging(draggedCardGroupId = intent.cardGroupId),
                        feedbackBanner = null,
                    )
                }
            }

            is MyBagsIntent.UpdateDragTarget -> {
                val dragging = currentState.dragState as? CardDragState.Dragging ?: return
                val nextHover = when (val target = intent.target) {
                    DragDropTarget.None -> DragHoverState.None
                    is DragDropTarget.Merge -> {
                        val blockReason = when {
                            isPairMergeBlocked(dragging.draggedCardGroupId, target.targetCardGroupId) ->
                                MergeBlockReason.CONTRAINDICATED
                            isMixedAlarmPair(dragging.draggedCardGroupId, target.targetCardGroupId) ->
                                MergeBlockReason.MIXED_ALARM
                            else -> null
                        }
                        DragHoverState.MergeTarget(
                            targetCardGroupId = target.targetCardGroupId,
                            blockReason = blockReason,
                        )
                    }

                    is DragDropTarget.Reorder -> DragHoverState.ReorderAt(insertIndex = target.targetIndex)
                }
                if (dragging.hover == nextHover) return
                updateState { copy(dragState = dragging.copy(hover = nextHover)) }
            }

            MyBagsIntent.EndDragAndCommit -> commitDragDrop()
            MyBagsIntent.CancelDrag -> updateState { copy(dragState = CardDragState.Idle) }

            is MyBagsIntent.OpenBagDetail -> {
                val primaryPool = if (currentState.isCompletedTab) currentState.completedCards else currentState.activeCards
                val fallbackPool = if (currentState.isCompletedTab) currentState.activeCards else currentState.completedCards
                val card = primaryPool.firstOrNull { it.cardGroupId == intent.cardGroupId }
                    ?: fallbackPool.firstOrNull { it.cardGroupId == intent.cardGroupId }
                    ?: return
                sendEffect(MyBagsEffect.OpenBagDetail(card.bagDetailTarget))
            }

            is MyBagsIntent.ToggleCardExpanded -> {
                updateState {
                    val next = if (intent.target in expandedCardTargets) {
                        expandedCardTargets - intent.target
                    } else {
                        expandedCardTargets + intent.target
                    }
                    copy(expandedCardTargets = next)
                }
            }

            MyBagsIntent.NavigateHome -> sendEffect(MyBagsEffect.NavigateToHome)
            MyBagsIntent.OpenCamera -> sendEffect(MyBagsEffect.NavigateToCamera)
            MyBagsIntent.OpenQuickAdd -> {
                val selectedFolderId = (currentState.selectedFilter as? BagFilterTab.Folder)?.folderId
                sendEffect(MyBagsEffect.NavigateToQuickAdd(targetFolderId = selectedFolderId))
            }
            MyBagsIntent.OpenSettings -> sendEffect(MyBagsEffect.NavigateToSettings)
        }
    }

    private fun launchMutation(block: suspend () -> Unit) {
        if (isMutating) return
        isMutating = true
        viewModelScope.launch {
            try {
                block()
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                isMutating = false
            }
        }
    }

    private fun submitCreateFolder() {
        val sheet = currentState.sheetState as? MyBagsSheetState.CreateFolder ?: return
        val trimmed = sheet.name.trim()
        if (trimmed.isEmpty()) return
        val selectedIds = sheet.selectedCardGroupIds.toList()
        launchMutation {
            val created = medicationRepository.createFolder(
                name = trimmed,
                assignCardGroupIds = selectedIds,
                now = clockProvider.nowEpochMinutes(),
            )
            pendingCreatedFolderId = created.id
            updateState {
                copy(
                    sheetState = MyBagsSheetState.Hidden,
                    selectedFilter = BagFilterTab.Folder(created.id, created.name),
                    feedbackBanner = if (selectedIds.isNotEmpty()) {
                        "'${created.name}' 폴더에 ${selectedIds.size}개를 담았어요"
                    } else {
                        "'${created.name}' 폴더를 만들었어요"
                    },
                )
            }
        }
    }

    private fun commitDragDrop() {
        val dragging = currentState.dragState as? CardDragState.Dragging ?: run {
            updateState { copy(dragState = CardDragState.Idle) }
            return
        }
        val draggedId = dragging.draggedCardGroupId
        when (val hover = dragging.hover) {
            DragHoverState.None -> {
                updateState { copy(dragState = CardDragState.Idle) }
            }

            is DragHoverState.MergeTarget -> {
                val hoverTargetId = hover.targetCardGroupId
                when (hover.blockReason) {
                    MergeBlockReason.MIXED_ALARM -> {
                        val msg = "알람 약과 무알람 상비약은 한 카드로 합칠 수 없어요"
                        updateState { copy(dragState = CardDragState.Idle, feedbackBanner = msg) }
                        sendEffect(MyBagsEffect.ShowToast(msg))
                        return
                    }

                    MergeBlockReason.CONTRAINDICATED -> {
                        val msg = "병용금기 약끼리는 한 알람으로 합칠 수 없어요"
                        updateState { copy(dragState = CardDragState.Idle, feedbackBanner = msg) }
                        sendEffect(MyBagsEffect.ShowToast(msg))
                        return
                    }

                    null -> Unit
                }
                val sourceCard = currentState.activeCards.firstOrNull { it.cardGroupId == draggedId }
                val targetCard = currentState.activeCards.firstOrNull { it.cardGroupId == hoverTargetId }
                updateState { copy(dragState = CardDragState.Idle, dragHintDismissed = true) }
                launchMutation {
                    val nowMin = clockProvider.nowEpochMinutes()
                    val localOffset = DoseScheduleCalculator.computeLocalUtcOffsetMinutes(
                        now = nowMin,
                        localHourMinute = clockProvider.currentHourMinute(),
                    )
                    medicationRepository.mergeCardGroups(
                        sourceGroupId = draggedId,
                        targetGroupId = hoverTargetId,
                        localUtcOffset = localOffset,
                    )
                    syncUpcomingAlarms(nowMin)
                    val msg = if (targetCard?.folderName != null && sourceCard?.folderId != targetCard.folderId) {
                        "'${targetCard.folderName}' 폴더로 한 알람 묶음이 합쳐졌어요"
                    } else {
                        "두 약 카드가 한 알람으로 합쳐졌어요"
                    }
                    updateState { copy(feedbackBanner = msg) }
                    sendEffect(MyBagsEffect.ShowToast(msg))
                }
            }

            is DragHoverState.ReorderAt -> {
                val visibleIds = currentState.visibleCards.map { it.cardGroupId }.toMutableList()
                val fromIdx = visibleIds.indexOf(draggedId)
                if (fromIdx >= 0) {
                    visibleIds.removeAt(fromIdx)
                    val safeIdx = hover.insertIndex.coerceIn(0, visibleIds.size)
                    visibleIds.add(safeIdx, draggedId)
                    // Preserve relative ordering of non-visible cards after visible ones
                    val remainingActiveIds = currentState.activeCards
                        .map { it.cardGroupId }
                        .filterNot { it in visibleIds }
                    val finalOrder = visibleIds + remainingActiveIds
                    updateState { copy(dragState = CardDragState.Idle) }
                    launchMutation {
                        medicationRepository.reorderCardGroups(finalOrder)
                    }
                } else {
                    updateState { copy(dragState = CardDragState.Idle) }
                }
            }
        }
    }

    private fun isPairMergeBlocked(idA: CardGroupId, idB: CardGroupId): Boolean =
        (idA to idB) in blockedMergePairs || (idB to idA) in blockedMergePairs

    private fun isMixedAlarmPair(idA: CardGroupId, idB: CardGroupId): Boolean {
        val cardA = currentState.activeCards.firstOrNull { it.cardGroupId == idA } ?: return false
        val cardB = currentState.activeCards.firstOrNull { it.cardGroupId == idB } ?: return false
        return cardA.alarmEnabled != cardB.alarmEnabled
    }

    private suspend fun syncUpcomingAlarms(nowMin: EpochMinute) {
        val scheduler = alarmScheduler ?: return
        ResyncUpcomingAlarmsUseCase(medicationRepository, scheduler)(
            now = nowMin,
            localHourMinute = clockProvider.currentHourMinute(),
        )
    }

    private suspend fun rebuildState(
        medications: List<ActiveMedication>,
        folders: List<BagFolder>,
    ) {
        val folderNameById: Map<FolderId, String> = folders.associate { it.id to it.name }
        val nowMin = clockProvider.nowEpochMinutes()
        val localHm = clockProvider.currentHourMinute()

        val activeMeds = medications.filter { !it.isCompleted }
        val completedMeds = medications.filter { it.isCompleted }

        val activeGrouped = activeMeds
            .groupBy { it.effectiveCardGroupId }
            .values
            .map { group ->
                val minSortOrder = group.minOf { it.sortOrder }
                var minNextAlarm: Long? = null
                for (med in group) {
                    val v = med.scheduledOrNull?.nextAlarmAt?.value ?: continue
                    if (minNextAlarm == null || v < minNextAlarm) minNextAlarm = v
                }
                Triple(group, minSortOrder, minNextAlarm)
            }
            .sortedWith(
                compareBy<Triple<List<ActiveMedication>, Int, Long?>> { it.second }
                    .thenBy(nullsLast()) { it.third },
            )
            .map { it.first }

        val rawActiveCards = activeGrouped.map { group ->
            buildCardUi(
                group = group,
                isCompleted = false,
                folderNameById = folderNameById,
                nowMin = nowMin,
                localHm = localHm,
            )
        }

        val durCacheKey = rawActiveCards.flatMap { card ->
            card.allDrugs.map { drug ->
                "${card.cardGroupId.value}|${drug.itemSeq.value}|${drug.ingredientCode.value}|${drug.ingredientName}|${drug.efficacyGroup}"
            }
        }.sorted()

        val (blocked, cautionByCardId) = if (durCacheKey == lastDurCacheKey) {
            blockedMergePairs to lastCautionByCardId
        } else {
            val summary = withContext(durDispatcher) {
                evaluateDurSignalUseCase.evaluateActiveGroups(
                    rawActiveCards.associate { it.cardGroupId to it.allDrugs },
                )
            }
            lastDurCacheKey = durCacheKey
            lastCautionByCardId = summary.cautionByGroupId
            summary.blockedMergePairs to summary.cautionByGroupId
        }
        blockedMergePairs = blocked

        val activeCards = rawActiveCards.map { card ->
            card.copy(cautionSeverity = cautionByCardId[card.cardGroupId])
        }

        val completedCards = completedMeds
            .groupBy { it.effectivePrescriptionId }
            .values
            .sortedByDescending { group ->
                group.maxOf { (it.completedAt ?: it.lastTakenAt)?.value ?: 0L }
            }
            .map { group ->
                buildCardUi(
                    group = group,
                    isCompleted = true,
                    folderNameById = folderNameById,
                    nowMin = nowMin,
                    localHm = localHm,
                )
            }

        if (pendingCreatedFolderId != null && folders.any { it.id == pendingCreatedFolderId }) {
            pendingCreatedFolderId = null
        }
        val validTargets = if (currentState.expandedCardTargets.isNotEmpty()) {
            buildSet(activeCards.size + completedCards.size) {
                activeCards.forEach { add(it.bagDetailTarget) }
                completedCards.forEach { add(it.bagDetailTarget) }
            }
        } else {
            emptySet()
        }
        updateState {
            val validFilter = when (val f = selectedFilter) {
                is BagFilterTab.Folder -> {
                    val latest = folders.firstOrNull { it.id == f.folderId }
                    when {
                        latest != null -> BagFilterTab.Folder(latest.id, latest.name)
                        pendingCreatedFolderId == f.folderId -> f
                        else -> BagFilterTab.AllActive
                    }
                }

                else -> f
            }
            val prunedExpandedTargets = if (expandedCardTargets.isEmpty()) {
                expandedCardTargets
            } else {
                expandedCardTargets.filterTo(LinkedHashSet()) { it in validTargets }
            }
            copy(
                selectedFilter = validFilter,
                folders = folders,
                activeCards = activeCards,
                completedCards = completedCards,
                expandedCardTargets = prunedExpandedTargets,
            )
        }
    }

    private fun buildCardUi(
        group: List<ActiveMedication>,
        isCompleted: Boolean,
        folderNameById: Map<FolderId, String>,
        nowMin: EpochMinute,
        localHm: Pair<Int, Int>,
    ): MyBagCardUi {
        val byRx = group.groupBy { it.effectivePrescriptionId }
        val isMerged = !isCompleted && byRx.size > 1
        val sample = group.first()
        val anyAlarmEnabled = group.any { it.isScheduled }
        val maxDaily = group.mapNotNull { it.scheduledOrNull?.dailyCount }.maxOrNull() ?: 0
        val mealRelation = group.firstOrNull { it.mealRelation.isNotBlank() }?.mealRelation ?: "식후 30분"

        val subGroups = byRx.entries.map { (rxId, rxMeds) ->
            val firstMed = rxMeds.first()
            val rxDrugs = rxMeds.map { it.drug }
            val baseLabel = when {
                rxDrugs.size == 1 -> rxDrugs.first().name
                else -> "${rxDrugs.first().name} 외 ${rxDrugs.size - 1}종"
            }
            val firstScheduled = firstMed.scheduledOrNull
            val onceDailyNote = if (isMerged && firstScheduled != null && firstScheduled.dailyCount == 1 && maxDaily > 1) {
                "하루 1번"
            } else {
                null
            }
            val remainingLabel = when {
                firstScheduled == null -> "필요시 복용"
                firstMed.isUnlimitedSchedule || firstScheduled.totalDoses <= 0 ->
                    if (isCompleted) "복용 완료" else "계속 복용 중"
                else -> "${firstScheduled.remainingDoses}/${firstScheduled.totalDoses}회 남음"
            }
            MyBagSubGroupUi(
                prescriptionId = rxId,
                label = baseLabel,
                thumbnailUrl = rxDrugs.firstNotNullOfOrNull { it.pillImageUrl },
                remainingLabel = remainingLabel,
                frequencyNote = onceDailyNote,
            )
        }

        val title = if (isMerged) {
            byRx.values.map(::resolveDefaultBagTitle).distinct().joinToString(" + ")
        } else {
            resolveDefaultBagTitle(group)
        }

        val sampleNextAlarm = group.mapNotNull { it.scheduledOrNull?.nextAlarmAt }.minOrNull()
        val persistedSpec = if (!isMerged) group.firstNotNullOfOrNull { it.customScheduleSpec } else null
        val alarmChipText = if (!anyAlarmEnabled || isCompleted || sampleNextAlarm == null) {
            null
        } else if (persistedSpec != null) {
            DoseScheduleCalculator.formatSpecWithTimesSummary(persistedSpec)
        } else {
            formatDailyScheduleChip(maxDaily, sampleNextAlarm, nowMin, localHm)
        }

        val primaryDrug = sample.drug
        val sampleScheduled = sample.scheduledOrNull
        val isUnlimited = group.any { it.isUnlimitedSchedule }
        val singleDrugLabel = if (group.size == 1) {
            primaryDrug.name
        } else {
            "${primaryDrug.name} 외 ${group.size - 1}종"
        }
        val doseProgressText = when {
            !anyAlarmEnabled || sampleScheduled == null -> null
            isCompleted && isUnlimited -> "복용 완료"
            isCompleted -> "총 ${sampleScheduled.totalDoses}회 복용 완료"
            isUnlimited -> "계속 복용 중"
            else -> "${sampleScheduled.remainingDoses}/${sampleScheduled.totalDoses}회 남음"
        }
        val singleSummaryText = if (doseProgressText == null) {
            singleDrugLabel
        } else {
            "$singleDrugLabel · $doseProgressText"
        }

        val lastTakenEpoch = group.mapNotNull { it.lastTakenAt ?: it.completedAt }.maxOrNull()
        val lastTakenLabel = if (isCompleted && lastTakenEpoch != null) {
            val formatted = DoseScheduleCalculator.formatTakenTimeLabel(lastTakenEpoch, nowMin, localHm)
                .removeSuffix(" 복용 완료")
            "완료: $formatted"
        } else {
            null
        }

        return MyBagCardUi(
            cardGroupId = if (isCompleted) CardGroupId(sample.effectivePrescriptionId.value) else sample.effectiveCardGroupId,
            primaryPrescriptionId = sample.effectivePrescriptionId,
            title = title,
            isMerged = isMerged,
            mergedBagCount = byRx.size,
            alarmEnabled = anyAlarmEnabled,
            isCompleted = isCompleted,
            alarmChipText = alarmChipText,
            mealRelation = mealRelation,
            folderId = sample.folderId,
            folderName = sample.folderId?.let { folderNameById[it] },
            subGroups = subGroups,
            primaryDrugName = singleDrugLabel,
            primaryThumbnailUrl = group.firstNotNullOfOrNull { it.drug.pillImageUrl },
            singleSummaryText = singleSummaryText,
            lastTakenLabel = lastTakenLabel,
            allDrugs = group.map { it.drug },
            sortOrder = group.minOf { it.sortOrder },
            doseProgressText = doseProgressText,
        )
    }

    private fun formatDailyScheduleChip(
        dailyCount: Int,
        nextAlarmAt: EpochMinute,
        nowMin: EpochMinute,
        localHm: Pair<Int, Int>,
    ): String {
        val safeDaily = dailyCount.coerceIn(1, zero.pilllight.core.model.CustomScheduleSpec.MAX_DAILY_COUNT)
        if (safeDaily == 1) {
            val minutesPerDay = 1.days.inWholeMinutes
            val todayStart = nowMin - clockTime(localHm.first, localHm.second)
            val minuteOfDay = ((((nextAlarmAt - todayStart) % minutesPerDay) + minutesPerDay) % minutesPerDay).toInt()
            return "하루 1번 (${DoseScheduleCalculator.formatMinuteOfDayKorean(minuteOfDay)})"
        }
        val timesText = DoseScheduleCalculator.defaultTimesForDailyCount(safeDaily)
            .joinToString(" · ") { DoseScheduleCalculator.formatMinuteOfDayKorean(it) }
        return "하루 ${safeDaily}번 ($timesText)"
    }
}
