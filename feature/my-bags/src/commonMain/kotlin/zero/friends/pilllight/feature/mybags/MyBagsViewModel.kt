package zero.friends.pilllight.feature.mybags

import androidx.lifecycle.viewModelScope
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.BagFolder
import zero.friends.pilllight.core.model.CardGroupId
import zero.friends.pilllight.core.model.DurSignal
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.FolderId
import zero.friends.pilllight.core.model.PrescriptionId
import zero.friends.pilllight.core.model.clockTime
import zero.friends.pilllight.core.mvi.ClockProvider
import zero.friends.pilllight.core.mvi.MviViewModel
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.MedicationRepository
import zero.friends.pilllight.domain.usecase.DoseScheduleCalculator
import zero.friends.pilllight.domain.usecase.EvaluateDurSignalUseCase
import zero.friends.pilllight.domain.usecase.resolveDefaultBagTitle

class MyBagsViewModel(
    private val medicationRepository: MedicationRepository,
    private val evaluateDurSignalUseCase: EvaluateDurSignalUseCase,
    private val clockProvider: ClockProvider,
    private val alarmScheduler: AlarmScheduler? = null,
    private val durDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : MviViewModel<MyBagsUiState, MyBagsIntent, MyBagsEffect>(MyBagsUiState()) {

    private var blockedMergePairs: Set<Pair<CardGroupId, CardGroupId>> = emptySet()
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
                val clipped = intent.name.take(MyBagsSheetState.CreateFolder.MAX_NAME_LENGTH)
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
                val clipped = intent.name.take(MyBagsSheetState.CreateFolder.MAX_NAME_LENGTH)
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
                        val isBlocked = isPairMergeBlocked(dragging.draggedCardGroupId, target.targetCardGroupId) ||
                            isMixedAlarmPair(dragging.draggedCardGroupId, target.targetCardGroupId)
                        DragHoverState.MergeTarget(
                            targetCardGroupId = target.targetCardGroupId,
                            isBlocked = isBlocked,
                        )
                    }

                    is DragDropTarget.Reorder -> DragHoverState.ReorderAt(insertIndex = target.targetIndex)
                }
                if (dragging.hover == nextHover) return
                updateState { copy(dragState = dragging.copy(hover = nextHover)) }
            }

            MyBagsIntent.EndDragAndCommit -> commitDragDrop()
            MyBagsIntent.CancelDrag -> updateState { copy(dragState = CardDragState.Idle) }

            is MyBagsIntent.OpenCardActionSheet -> {
                val primaryPool = if (currentState.isCompletedTab) currentState.completedCards else currentState.activeCards
                val fallbackPool = if (currentState.isCompletedTab) currentState.activeCards else currentState.completedCards
                val card = primaryPool.firstOrNull { it.cardGroupId == intent.cardGroupId }
                    ?: fallbackPool.firstOrNull { it.cardGroupId == intent.cardGroupId }
                    ?: return
                sendEffect(MyBagsEffect.OpenBagDetail(card.bagDetailTarget))
            }

            MyBagsIntent.CloseCardActionSheet -> {
                if (currentState.sheetState is MyBagsSheetState.CardQuickAction) {
                    updateState { copy(sheetState = MyBagsSheetState.Hidden) }
                }
            }

            is MyBagsIntent.UnmergeCardGroup -> {
                launchMutation {
                    medicationRepository.unmergeCardGroup(intent.cardGroupId)
                    updateState {
                        copy(
                            sheetState = MyBagsSheetState.Hidden,
                            feedbackBanner = "개별 카드로 분리하고 원래 폴더로 되돌렸어요",
                        )
                    }
                }
            }

            is MyBagsIntent.AssignCardToFolder -> {
                launchMutation {
                    medicationRepository.assignCardGroupFolder(intent.cardGroupId, intent.folderId)
                    val targetName = currentState.folders.firstOrNull { it.id == intent.folderId }?.name
                    val msg = if (targetName != null) "'$targetName' 폴더로 옮겼어요" else "폴더에서 빼서 '전체'로 옮겼어요"
                    updateState {
                        copy(
                            sheetState = MyBagsSheetState.Hidden,
                            feedbackBanner = msg,
                        )
                    }
                }
            }

            is MyBagsIntent.CompleteCardGroup -> {
                launchMutation {
                    val nowMin = clockProvider.nowEpochMinutes()
                    medicationRepository.completeCardGroup(
                        cardGroupId = intent.cardGroupId,
                        completedAt = nowMin,
                    )
                    syncUpcomingAlarms(nowMin)
                    updateState {
                        copy(
                            sheetState = MyBagsSheetState.Hidden,
                            feedbackBanner = "복용 완료 보관함으로 옮겼어요",
                        )
                    }
                }
            }

            is MyBagsIntent.TakePrnDose -> {
                launchMutation {
                    medicationRepository.recordPrnDoseTaken(
                        prescriptionId = intent.prescriptionId,
                        takenAt = clockProvider.nowEpochMinutes(),
                    )
                    val msg = "방금 1회 복용 기록을 남겼어요 ✓"
                    updateState { copy(feedbackBanner = msg) }
                    sendEffect(MyBagsEffect.ShowToast(msg))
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
                if (isMixedAlarmPair(draggedId, hoverTargetId)) {
                    val msg = "알람 약과 무알람 상비약은 한 카드로 합칠 수 없어요"
                    updateState { copy(dragState = CardDragState.Idle, feedbackBanner = msg) }
                    sendEffect(MyBagsEffect.ShowToast(msg))
                    return
                }
                if (hover.isBlocked) {
                    val msg = "병용금기 약끼리는 한 알람으로 합칠 수 없어요"
                    updateState { copy(dragState = CardDragState.Idle, feedbackBanner = msg) }
                    sendEffect(MyBagsEffect.ShowToast(msg))
                    return
                }
                val sourceCard = currentState.activeCards.firstOrNull { it.cardGroupId == draggedId }
                val targetCard = currentState.activeCards.firstOrNull { it.cardGroupId == hoverTargetId }
                updateState { copy(dragState = CardDragState.Idle, dragHintDismissed = true) }
                viewModelScope.launch {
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
                    viewModelScope.launch {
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
        val upcomingSlots = medicationRepository.getUpcomingPendingAlarmMinutes(nowMin)
        scheduler.syncUnifiedSlotAlarms(upcomingSlots)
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

        // Pre-compute intra-bag and pairwise cross-card DUR safety & per-card caution badges off the main thread
        val (blocked, cautionByCardId) = withContext(durDispatcher) {
            val blockedPairs = mutableSetOf<Pair<CardGroupId, CardGroupId>>()
            val cautions = mutableMapOf<CardGroupId, Pair<DurSignal, String>>()

            fun recordCaution(cardGroupId: CardGroupId, severity: DurSignal, message: String) {
                val existing = cautions[cardGroupId]
                val severityRank = { s: DurSignal ->
                    when (s) {
                        DurSignal.DANGER -> 0
                        DurSignal.WARN -> 1
                        DurSignal.SAFE -> 2
                    }
                }
                if (existing == null || severityRank(severity) < severityRank(existing.first)) {
                    cautions[cardGroupId] = severity to message
                }
            }

            // Evaluate within each card (e.g., drugs added via BagDetail or merged groups)
            for (card in rawActiveCards) {
                if (card.allDrugs.size < 2) continue
                val intraDur = evaluateDurSignalUseCase(card.allDrugs, emptyList())
                val intraDanger = intraDur.alerts.firstOrNull { it.severity == DurSignal.DANGER }
                if (intraDanger != null) {
                    recordCaution(card.cardGroupId, DurSignal.DANGER, "약봉투 내 병용금기 주의")
                } else {
                    val intraWarn = intraDur.alerts.firstOrNull { it.severity == DurSignal.WARN }
                    if (intraWarn != null) {
                        recordCaution(card.cardGroupId, DurSignal.WARN, "약봉투 내 성분 중복 주의")
                    }
                }
            }

            for (i in rawActiveCards.indices) {
                for (j in i + 1 until rawActiveCards.size) {
                    val a = rawActiveCards[i]
                    val b = rawActiveCards[j]
                    val dur = evaluateDurSignalUseCase(a.allDrugs, b.allDrugs)
                    val crossAlerts = dur.alerts.filterNot { it.isIntraPrescription }
                    val dangerAlert = crossAlerts.firstOrNull { it.severity == DurSignal.DANGER }
                    if (dangerAlert != null) {
                        blockedPairs += (a.cardGroupId to b.cardGroupId)
                        val bLabel = b.allDrugs.firstOrNull()?.efficacyGroup?.takeIf { it.isNotBlank() }
                            ?: dangerAlert.conflictingDrugName
                        val aLabel = a.allDrugs.firstOrNull()?.efficacyGroup?.takeIf { it.isNotBlank() }
                            ?: dangerAlert.newDrugName
                        recordCaution(a.cardGroupId, DurSignal.DANGER, "${bLabel}와 함께 복용 주의")
                        recordCaution(b.cardGroupId, DurSignal.DANGER, "${aLabel}와 함께 복용 주의")
                    } else {
                        val warnAlert = crossAlerts.firstOrNull { it.severity == DurSignal.WARN }
                        if (warnAlert != null) {
                            recordCaution(a.cardGroupId, DurSignal.WARN, "${warnAlert.conflictingDrugName}와 성분 중복 주의")
                            recordCaution(b.cardGroupId, DurSignal.WARN, "${warnAlert.newDrugName}와 성분 중복 주의")
                        }
                    }
                }
            }
            blockedPairs to cautions.mapValues { it.value.second }
        }
        blockedMergePairs = blocked

        val activeCards = rawActiveCards.map { card ->
            card.copy(cautionBadgeText = cautionByCardId[card.cardGroupId])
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
        val allCards = activeCards + completedCards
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
            val nextSheetState = when (val s = sheetState) {
                is MyBagsSheetState.CardQuickAction -> {
                    val refreshed = allCards.firstOrNull { it.bagDetailTarget == s.card.bagDetailTarget }
                    if (refreshed != null) MyBagsSheetState.CardQuickAction(refreshed) else MyBagsSheetState.Hidden
                }
                else -> s
            }
            copy(
                selectedFilter = validFilter,
                folders = folders,
                activeCards = activeCards,
                completedCards = completedCards,
                sheetState = nextSheetState,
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
            val slotSuffix = if (isMerged && firstScheduled != null && firstScheduled.dailyCount < maxDaily && firstScheduled.dailyCount == 1) {
                " (아침만)"
            } else {
                ""
            }
            val unit = if (firstMed.drug.efficacyGroup == "영양제") "회" else "포"
            val remainingLabel = if (firstScheduled == null) {
                "필요시 복용"
            } else {
                "${firstScheduled.remainingDoses}/${firstScheduled.totalDoses}${unit} 남음"
            }
            MyBagSubGroupUi(
                prescriptionId = rxId,
                label = "$baseLabel$slotSuffix",
                thumbnailUrl = rxDrugs.firstNotNullOfOrNull { it.pillImageUrl },
                remainingLabel = remainingLabel,
            )
        }

        val title = if (isMerged) {
            byRx.values.map { rxMeds -> resolveBagTitle(rxMeds) }.distinct().joinToString(" + ")
        } else {
            resolveBagTitle(group)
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
        val unit = if (primaryDrug.efficacyGroup == "영양제") "회" else "포"
        val singleDrugLabel = if (group.size == 1) {
            primaryDrug.name
        } else {
            "${primaryDrug.name} 외 ${group.size - 1}종"
        }
        val doseProgressText = if (!anyAlarmEnabled || sampleScheduled == null) {
            null
        } else if (isCompleted) {
            "총 ${sampleScheduled.totalDoses}${unit} 복용 완료"
        } else {
            "${sampleScheduled.remainingDoses}/${sampleScheduled.totalDoses}${unit} 남음"
        }
        val singleSummaryText = if (doseProgressText == null) {
            singleDrugLabel
        } else {
            "$singleDrugLabel · $doseProgressText"
        }

        val lastTakenEpoch = group.mapNotNull { it.lastTakenAt ?: it.completedAt }.maxOrNull()
        val lastTakenLabel = when {
            lastTakenEpoch == null && !anyAlarmEnabled -> "아직 복용 기록 없음"
            lastTakenEpoch != null -> {
                val formatted = DoseScheduleCalculator.formatTakenTimeLabel(lastTakenEpoch, nowMin, localHm)
                    .removeSuffix(" 복용 완료")
                if (isCompleted) "완료: $formatted" else "마지막 복용: $formatted"
            }

            else -> null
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
            cautionBadgeText = null,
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

    private fun resolveBagTitle(rxMeds: List<ActiveMedication>): String =
        resolveDefaultBagTitle(rxMeds)

    private fun formatDailyScheduleChip(
        dailyCount: Int,
        nextAlarmAt: EpochMinute,
        nowMin: EpochMinute,
        localHm: Pair<Int, Int>,
    ): String {
        val safeDaily = dailyCount.coerceIn(1, zero.friends.pilllight.core.model.CustomScheduleSpec.MAX_DAILY_COUNT)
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
