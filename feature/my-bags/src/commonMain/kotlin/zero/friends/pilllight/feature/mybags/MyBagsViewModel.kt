package zero.friends.pilllight.feature.mybags

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.BagFolder
import zero.friends.pilllight.core.model.DurSignal
import zero.friends.pilllight.core.mvi.ClockProvider
import zero.friends.pilllight.core.mvi.MviViewModel
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.MedicationRepository
import zero.friends.pilllight.domain.usecase.DoseScheduleCalculator
import zero.friends.pilllight.domain.usecase.EvaluateDurSignalUseCase

class MyBagsViewModel(
    private val medicationRepository: MedicationRepository,
    private val evaluateDurSignalUseCase: EvaluateDurSignalUseCase,
    private val clockProvider: ClockProvider,
    private val alarmScheduler: AlarmScheduler? = null,
    private val durDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : MviViewModel<MyBagsUiState, MyBagsIntent, MyBagsEffect>(MyBagsUiState()) {

    private var blockedMergePairs: Set<Pair<String, String>> = emptySet()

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
                updateState { copy(selectedFilter = intent.filter, dragState = DragState()) }
            }

            MyBagsIntent.DismissDragHint -> updateState { copy(dragHintDismissed = true) }
            MyBagsIntent.DismissFeedbackBanner -> updateState { copy(feedbackBanner = null) }

            MyBagsIntent.OpenCreateFolderSheet -> {
                val existingNames = currentState.folders.map { it.name }.toSet()
                val recommended = CreateFolderSheetState.DEFAULT_RECOMMENDED_FOLDER_NAMES
                    .filterNot { it in existingNames }
                    .ifEmpty { CreateFolderSheetState.DEFAULT_RECOMMENDED_FOLDER_NAMES }
                updateState {
                    copy(
                        createFolderSheet = CreateFolderSheetState(
                            isVisible = true,
                            name = "",
                            selectedCardGroupIds = emptySet(),
                            recommendedNames = recommended,
                        ),
                    )
                }
            }

            MyBagsIntent.CloseCreateFolderSheet -> {
                updateState { copy(createFolderSheet = CreateFolderSheetState(isVisible = false)) }
            }

            is MyBagsIntent.UpdateFolderName -> {
                val clipped = intent.name.take(CreateFolderSheetState.MAX_NAME_LENGTH)
                updateState { copy(createFolderSheet = createFolderSheet.copy(name = clipped)) }
            }

            is MyBagsIntent.SelectRecommendedFolderName -> {
                val clipped = intent.name.take(CreateFolderSheetState.MAX_NAME_LENGTH)
                updateState { copy(createFolderSheet = createFolderSheet.copy(name = clipped)) }
            }

            MyBagsIntent.ClearFolderName -> {
                updateState { copy(createFolderSheet = createFolderSheet.copy(name = "")) }
            }

            is MyBagsIntent.ToggleFolderCardSelection -> {
                updateState {
                    val current = createFolderSheet.selectedCardGroupIds
                    val next = if (intent.cardGroupId in current) {
                        current - intent.cardGroupId
                    } else {
                        current + intent.cardGroupId
                    }
                    copy(createFolderSheet = createFolderSheet.copy(selectedCardGroupIds = next))
                }
            }

            MyBagsIntent.SubmitCreateFolder -> submitCreateFolder()

            is MyBagsIntent.OpenFolderManageSheet -> {
                updateState {
                    copy(
                        folderManageSheet = FolderManageSheetState(
                            folder = intent.folder,
                            renameInput = intent.folder.name,
                        ),
                    )
                }
            }

            MyBagsIntent.CloseFolderManageSheet -> {
                updateState { copy(folderManageSheet = FolderManageSheetState()) }
            }

            is MyBagsIntent.UpdateManageFolderRename -> {
                updateState {
                    copy(
                        folderManageSheet = folderManageSheet.copy(
                            renameInput = intent.name.take(CreateFolderSheetState.MAX_NAME_LENGTH),
                        ),
                    )
                }
            }

            MyBagsIntent.SubmitRenameFolder -> {
                val folder = currentState.folderManageSheet.folder ?: return
                val trimmed = currentState.folderManageSheet.renameInput.trim()
                if (trimmed.isEmpty()) return
                viewModelScope.launch {
                    medicationRepository.renameFolder(folder.id, trimmed)
                    updateState {
                        val updatedFilter = when (val f = selectedFilter) {
                            is BagFilterTab.Folder -> if (f.folderId == folder.id) f.copy(name = trimmed) else f
                            else -> f
                        }
                        copy(
                            selectedFilter = updatedFilter,
                            folderManageSheet = FolderManageSheetState(),
                            feedbackBanner = "'$trimmed' 폴더로 이름을 바꿨어요",
                        )
                    }
                }
            }

            is MyBagsIntent.DeleteFolder -> {
                viewModelScope.launch {
                    medicationRepository.deleteFolder(intent.folderId)
                    updateState {
                        val resetFilter = if (selectedFilter is BagFilterTab.Folder &&
                            selectedFilter.folderId == intent.folderId
                        ) {
                            BagFilterTab.AllActive
                        } else {
                            selectedFilter
                        }
                        copy(
                            selectedFilter = resetFilter,
                            folderManageSheet = FolderManageSheetState(),
                            feedbackBanner = "폴더를 삭제했어요. 안에 있던 약은 '전체'에 그대로 있어요",
                        )
                    }
                }
            }

            is MyBagsIntent.StartDrag -> {
                if (currentState.isCompletedTab) return
                updateState {
                    copy(
                        dragState = DragState(draggedCardGroupId = intent.cardGroupId),
                        feedbackBanner = null,
                    )
                }
            }

            is MyBagsIntent.UpdateDragTarget -> {
                val drag = currentState.dragState
                val draggedId = drag.draggedCardGroupId ?: return
                when (val target = intent.target) {
                    DragDropTarget.None -> {
                        if (drag.hoverMergeTargetId == null &&
                            !drag.isHoverMergeBlockedByDur &&
                            drag.reorderInsertIndex == null
                        ) return
                        updateState {
                            copy(dragState = dragState.copy(hoverMergeTargetId = null, isHoverMergeBlockedByDur = false, reorderInsertIndex = null))
                        }
                    }

                    is DragDropTarget.Merge -> {
                        val isBlocked = isPairMergeBlocked(draggedId, target.targetCardGroupId) ||
                            isMixedAlarmPair(draggedId, target.targetCardGroupId)
                        if (drag.hoverMergeTargetId == target.targetCardGroupId &&
                            drag.isHoverMergeBlockedByDur == isBlocked &&
                            drag.reorderInsertIndex == null
                        ) return
                        updateState {
                            copy(
                                dragState = dragState.copy(
                                    hoverMergeTargetId = target.targetCardGroupId,
                                    isHoverMergeBlockedByDur = isBlocked,
                                    reorderInsertIndex = null,
                                ),
                            )
                        }
                    }

                    is DragDropTarget.Reorder -> {
                        if (drag.hoverMergeTargetId == null &&
                            !drag.isHoverMergeBlockedByDur &&
                            drag.reorderInsertIndex == target.targetIndex
                        ) return
                        updateState {
                            copy(
                                dragState = dragState.copy(
                                    hoverMergeTargetId = null,
                                    isHoverMergeBlockedByDur = false,
                                    reorderInsertIndex = target.targetIndex,
                                ),
                            )
                        }
                    }
                }
            }

            MyBagsIntent.EndDragAndCommit -> commitDragDrop()
            MyBagsIntent.CancelDrag -> updateState { copy(dragState = DragState()) }

            is MyBagsIntent.OpenCardActionSheet -> {
                val card = (currentState.activeCards + currentState.completedCards)
                    .firstOrNull { it.cardGroupId == intent.cardGroupId } ?: return
                updateState { copy(cardActionSheet = CardActionSheetState(card = card)) }
            }

            MyBagsIntent.CloseCardActionSheet -> updateState { copy(cardActionSheet = CardActionSheetState()) }

            is MyBagsIntent.UnmergeCardGroup -> {
                viewModelScope.launch {
                    medicationRepository.unmergeCardGroup(intent.cardGroupId)
                    updateState {
                        copy(
                            cardActionSheet = CardActionSheetState(),
                            feedbackBanner = "개별 카드로 분리하고 원래 폴더로 되돌렸어요",
                        )
                    }
                }
            }

            is MyBagsIntent.AssignCardToFolder -> {
                viewModelScope.launch {
                    medicationRepository.assignCardGroupFolder(intent.cardGroupId, intent.folderId)
                    val targetName = currentState.folders.firstOrNull { it.id == intent.folderId }?.name
                    val msg = if (targetName != null) "'$targetName' 폴더로 옮겼어요" else "폴더에서 빼서 '전체'로 옮겼어요"
                    updateState {
                        copy(
                            cardActionSheet = CardActionSheetState(),
                            feedbackBanner = msg,
                        )
                    }
                }
            }

            is MyBagsIntent.CompleteCardGroup -> {
                viewModelScope.launch {
                    val nowMin = clockProvider.nowEpochMinutes()
                    medicationRepository.completeCardGroup(
                        cardGroupId = intent.cardGroupId,
                        completedAtEpochMinute = nowMin,
                    )
                    syncUpcomingAlarms(nowMin)
                    updateState {
                        copy(
                            cardActionSheet = CardActionSheetState(),
                            feedbackBanner = "복용 완료 보관함으로 옮겼어요",
                        )
                    }
                }
            }

            is MyBagsIntent.TakePrnDose -> {
                viewModelScope.launch {
                    medicationRepository.recordPrnDoseTaken(
                        prescriptionId = intent.prescriptionId,
                        takenAtEpochMinute = clockProvider.nowEpochMinutes(),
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

    private fun submitCreateFolder() {
        val sheet = currentState.createFolderSheet
        val trimmed = sheet.name.trim()
        if (trimmed.isEmpty()) return
        val selectedIds = sheet.selectedCardGroupIds.toList()
        viewModelScope.launch {
            val created = medicationRepository.createFolder(
                name = trimmed,
                assignCardGroupIds = selectedIds,
                nowEpochMinute = clockProvider.nowEpochMinutes(),
            )
            updateState {
                copy(
                    createFolderSheet = CreateFolderSheetState(isVisible = false),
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
        val drag = currentState.dragState
        val draggedId = drag.draggedCardGroupId ?: run {
            updateState { copy(dragState = DragState()) }
            return
        }
        val hoverTargetId = drag.hoverMergeTargetId
        val insertIndex = drag.reorderInsertIndex

        if (hoverTargetId != null) {
            if (isMixedAlarmPair(draggedId, hoverTargetId)) {
                val msg = "알람 약과 무알람 상비약은 한 카드로 합칠 수 없어요"
                updateState { copy(dragState = DragState(), feedbackBanner = msg) }
                sendEffect(MyBagsEffect.ShowToast(msg))
                return
            }
            if (drag.isHoverMergeBlockedByDur) {
                val msg = "병용금기 약끼리는 한 알람으로 합칠 수 없어요"
                updateState { copy(dragState = DragState(), feedbackBanner = msg) }
                sendEffect(MyBagsEffect.ShowToast(msg))
                return
            }
            val sourceCard = currentState.activeCards.firstOrNull { it.cardGroupId == draggedId }
            val targetCard = currentState.activeCards.firstOrNull { it.cardGroupId == hoverTargetId }
            updateState { copy(dragState = DragState(), dragHintDismissed = true) }
            viewModelScope.launch {
                val nowMin = clockProvider.nowEpochMinutes()
                val localOffset = DoseScheduleCalculator.computeLocalUtcOffsetMinutes(
                    nowEpochMinute = nowMin,
                    localHourMinute = clockProvider.currentHourMinute(),
                )
                medicationRepository.mergeCardGroups(
                    sourceGroupId = draggedId,
                    targetGroupId = hoverTargetId,
                    localUtcOffsetMinutes = localOffset,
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
            return
        }

        if (insertIndex != null) {
            val visibleIds = currentState.visibleCards.map { it.cardGroupId }.toMutableList()
            val fromIdx = visibleIds.indexOf(draggedId)
            if (fromIdx >= 0) {
                visibleIds.removeAt(fromIdx)
                val safeIdx = insertIndex.coerceIn(0, visibleIds.size)
                visibleIds.add(safeIdx, draggedId)
                // Preserve relative ordering of non-visible cards after visible ones
                val remainingActiveIds = currentState.activeCards
                    .map { it.cardGroupId }
                    .filterNot { it in visibleIds }
                val finalOrder = visibleIds + remainingActiveIds
                updateState { copy(dragState = DragState()) }
                viewModelScope.launch {
                    medicationRepository.reorderCardGroups(finalOrder)
                }
                return
            }
        }

        updateState { copy(dragState = DragState()) }
    }

    private fun isPairMergeBlocked(idA: String, idB: String): Boolean =
        (idA to idB) in blockedMergePairs || (idB to idA) in blockedMergePairs

    private fun isMixedAlarmPair(idA: String, idB: String): Boolean {
        val cardA = currentState.activeCards.firstOrNull { it.cardGroupId == idA } ?: return false
        val cardB = currentState.activeCards.firstOrNull { it.cardGroupId == idB } ?: return false
        return cardA.alarmEnabled != cardB.alarmEnabled
    }

    private suspend fun syncUpcomingAlarms(nowMin: Long) {
        val scheduler = alarmScheduler ?: return
        val upcomingSlots = medicationRepository.getUpcomingPendingAlarmMinutes(nowMin)
        scheduler.syncUnifiedSlotAlarms(upcomingSlots)
    }

    private suspend fun rebuildState(
        medications: List<ActiveMedication>,
        folders: List<BagFolder>,
    ) {
        val folderNameById = folders.associate { it.id to it.name }
        val nowMin = clockProvider.nowEpochMinutes()
        val localHm = clockProvider.currentHourMinute()

        val activeMeds = medications.filter { !it.isCompleted }
        val completedMeds = medications.filter { it.isCompleted }

        val activeGrouped = activeMeds
            .groupBy { it.effectiveCardGroupId }
            .values
            .sortedWith(
                compareBy(
                    { group -> group.minOf { it.sortOrder } },
                    { group -> group.minOf { it.nextAlarmEpochMinute } },
                ),
            )

        val rawActiveCards = activeGrouped.map { group ->
            buildCardUi(
                group = group,
                isCompleted = false,
                folderNameById = folderNameById,
                nowMin = nowMin,
                localHm = localHm,
            )
        }

        // Pre-compute pairwise cross-card DUR safety & per-card caution badges off the main thread
        val (blocked, cautionByCardId) = withContext(durDispatcher) {
            val blockedPairs = mutableSetOf<Pair<String, String>>()
            val cautions = mutableMapOf<String, String>()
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
                        if (a.cardGroupId !in cautions) {
                            cautions[a.cardGroupId] = "${bLabel}와 함께 복용 주의"
                        }
                        if (b.cardGroupId !in cautions) {
                            cautions[b.cardGroupId] = "${aLabel}와 함께 복용 주의"
                        }
                    } else {
                        val warnAlert = crossAlerts.firstOrNull { it.severity == DurSignal.WARN }
                        if (warnAlert != null) {
                            if (a.cardGroupId !in cautions) {
                                cautions[a.cardGroupId] = "${warnAlert.conflictingDrugName}와 성분 중복 주의"
                            }
                            if (b.cardGroupId !in cautions) {
                                cautions[b.cardGroupId] = "${warnAlert.newDrugName}와 성분 중복 주의"
                            }
                        }
                    }
                }
            }
            blockedPairs to cautions
        }
        blockedMergePairs = blocked

        val activeCards = rawActiveCards.map { card ->
            card.copy(cautionBadgeText = cautionByCardId[card.cardGroupId])
        }

        val completedCards = completedMeds
            .groupBy { it.effectivePrescriptionId }
            .values
            .sortedByDescending { group -> group.maxOf { it.completedAtEpochMinute ?: it.lastTakenAtEpochMinute ?: 0L } }
            .map { group ->
                buildCardUi(
                    group = group,
                    isCompleted = true,
                    folderNameById = folderNameById,
                    nowMin = nowMin,
                    localHm = localHm,
                )
            }

        updateState {
            val validFilter = when (val f = selectedFilter) {
                is BagFilterTab.Folder -> {
                    val latest = folders.firstOrNull { it.id == f.folderId }
                    if (latest != null) BagFilterTab.Folder(latest.id, latest.name) else BagFilterTab.AllActive
                }

                else -> f
            }
            copy(
                selectedFilter = validFilter,
                folders = folders,
                activeCards = activeCards,
                completedCards = completedCards,
            )
        }
    }

    private fun buildCardUi(
        group: List<ActiveMedication>,
        isCompleted: Boolean,
        folderNameById: Map<String, String>,
        nowMin: Long,
        localHm: Pair<Int, Int>,
    ): MyBagCardUi {
        val byRx = group.groupBy { it.effectivePrescriptionId }
        val isMerged = !isCompleted && byRx.size > 1
        val sample = group.first()
        val anyAlarmEnabled = group.any { it.alarmEnabled }
        val maxDaily = group.filter { it.alarmEnabled }.maxOfOrNull { it.dailyCount } ?: 0
        val mealRelation = group.firstOrNull { it.mealRelation.isNotBlank() }?.mealRelation ?: "식후 30분"

        val subGroups = byRx.entries.map { (rxId, rxMeds) ->
            val firstMed = rxMeds.first()
            val rxDrugs = rxMeds.map { it.drug }
            val baseLabel = when {
                rxDrugs.size == 1 -> rxDrugs.first().name
                else -> "${rxDrugs.first().name} 외 ${rxDrugs.size - 1}종"
            }
            val slotSuffix = if (isMerged && firstMed.alarmEnabled && firstMed.dailyCount < maxDaily && firstMed.dailyCount == 1) {
                " (아침만)"
            } else {
                ""
            }
            val unit = if (firstMed.drug.efficacyGroup == "영양제") "회" else "포"
            val remainingLabel = if (!firstMed.alarmEnabled) {
                "필요시 복용"
            } else {
                "${firstMed.remainingDoses}/${firstMed.totalDoses}${unit} 남음"
            }
            MyBagSubGroupUi(
                prescriptionId = rxId,
                label = "$baseLabel$slotSuffix",
                thumbnailUrl = rxDrugs.firstNotNullOfOrNull { it.pillImageUrl },
                remainingLabel = remainingLabel,
            )
        }

        val title = if (isMerged) {
            byRx.values.joinToString(" + ") { rxMeds -> resolveBagTitle(rxMeds) }
        } else {
            resolveBagTitle(group)
        }

        val alarmChipText = if (!anyAlarmEnabled || isCompleted) {
            null
        } else {
            formatDailyScheduleChip(maxDaily, sample.nextAlarmEpochMinute, nowMin, localHm)
        }

        val primaryDrug = group.first().drug
        val unit = if (primaryDrug.efficacyGroup == "영양제") "회" else "포"
        val singleDrugLabel = if (group.size == 1) {
            primaryDrug.name
        } else {
            "${primaryDrug.name} 외 ${group.size - 1}종"
        }
        val singleSummaryText = if (!anyAlarmEnabled) {
            singleDrugLabel
        } else if (isCompleted) {
            "$singleDrugLabel · 총 ${sample.totalDoses}${unit} 복용 완료"
        } else {
            "$singleDrugLabel · ${sample.remainingDoses}/${sample.totalDoses}${unit} 남음"
        }

        val lastTakenEpoch = group.mapNotNull { it.lastTakenAtEpochMinute ?: it.completedAtEpochMinute }.maxOrNull()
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
            cardGroupId = if (isCompleted) sample.effectivePrescriptionId else sample.effectiveCardGroupId,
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
        )
    }

    private fun resolveBagTitle(rxMeds: List<ActiveMedication>): String {
        val explicit = rxMeds.firstOrNull { it.bagTitle.isNotBlank() }?.bagTitle
        if (explicit != null) return explicit
        val first = rxMeds.first()
        return when {
            !first.alarmEnabled -> "${first.drug.efficacyGroup.ifBlank { "상비" }} 상비약"
            first.drug.efficacyGroup == "영양제" -> "매일 영양제"
            rxMeds.size == 1 -> first.drug.name
            first.drug.efficacyGroup.isNotBlank() -> "${first.drug.efficacyGroup} 처방약"
            else -> "${first.drug.name} 외 ${rxMeds.size - 1}종"
        }
    }

    private fun formatDailyScheduleChip(
        dailyCount: Int,
        nextAlarmEpochMinute: Long,
        nowMin: Long,
        localHm: Pair<Int, Int>,
    ): String = when {
        dailyCount >= 3 -> "하루 3번 (08:00 · 12:30 · 18:30)"
        dailyCount == 2 -> "하루 2번 (08:00 · 18:30)"
        else -> {
            val todayStart = nowMin - (localHm.first * 60L + localHm.second)
            val minuteOfDay = (((nextAlarmEpochMinute - todayStart) % (24 * 60L)) + 24 * 60L) % (24 * 60L)
            val h = (minuteOfDay / 60L).toInt()
            val m = (minuteOfDay % 60L).toInt()
            val period = if (h < 12) "오전" else "오후"
            val h12 = when {
                h == 0 -> 12
                h > 12 -> h - 12
                else -> h
            }
            val mm = m.toString().padStart(2, '0')
            "하루 1번 ($period $h12:$mm)"
        }
    }
}
