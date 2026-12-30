package zero.pilllight.feature.mybags

import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.BagFolder
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.FolderId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.mvi.UiEffect
import zero.pilllight.core.mvi.UiIntent
import zero.pilllight.core.mvi.UiState
import zero.pilllight.domain.usecase.DEFAULT_COLLAPSED_DRUG_LIMIT
import zero.pilllight.domain.usecase.hiddenCollapsedItemCount
import zero.pilllight.domain.usecase.visibleCollapsedItems

sealed interface BagFilterTab {
    data object AllActive : BagFilterTab
    data class Folder(val folderId: FolderId, val name: String) : BagFilterTab
    data object Completed : BagFilterTab
}

data class MyBagSubGroupUi(
    val prescriptionId: PrescriptionId,
    val label: String,
    val thumbnailUrl: String?,
    val remainingLabel: String,
    val frequencyNote: String? = null,
)

data class MyBagCardUi(
    val cardGroupId: CardGroupId,
    val primaryPrescriptionId: PrescriptionId,
    val title: String,
    val isMerged: Boolean,
    val mergedBagCount: Int,
    val alarmEnabled: Boolean,
    val isCompleted: Boolean,
    val alarmChipText: String?,
    val mealRelation: String,
    val cautionBadgeText: String?,
    val folderId: FolderId?,
    val folderName: String?,
    val subGroups: List<MyBagSubGroupUi>,
    val primaryDrugName: String,
    val primaryThumbnailUrl: String?,
    val singleSummaryText: String,
    val lastTakenLabel: String?,
    val allDrugs: List<DrugSummary>,
    val sortOrder: Int = 0,
    val doseProgressText: String? = null,
) {
    val bagDetailTarget: BagDetailTarget
        get() = if (isCompleted) {
            BagDetailTarget.CompletedBag(primaryPrescriptionId)
        } else {
            BagDetailTarget.ActiveGroup(cardGroupId)
        }
}

internal const val MY_BAGS_COLLAPSED_DRUG_LIMIT = DEFAULT_COLLAPSED_DRUG_LIMIT

internal fun hiddenItemCountForMyBagCard(totalCount: Int): Int =
    hiddenCollapsedItemCount(totalCount, MY_BAGS_COLLAPSED_DRUG_LIMIT)

internal fun <T> visibleItemsForMyBagCard(
    items: List<T>,
    expanded: Boolean,
): List<T> = visibleCollapsedItems(items, expanded, MY_BAGS_COLLAPSED_DRUG_LIMIT)

sealed interface MyBagsSheetState {
    data object Hidden : MyBagsSheetState

    data class CreateFolder(
        val name: String = "",
        val selectedCardGroupIds: Set<CardGroupId> = emptySet(),
        val recommendedNames: List<String> = DEFAULT_RECOMMENDED_FOLDER_NAMES,
    ) : MyBagsSheetState {
        val canSubmit: Boolean get() = name.trim().isNotEmpty()
        val submitButtonLabel: String
            get() = if (selectedCardGroupIds.isNotEmpty()) {
                "${selectedCardGroupIds.size}개 담고 폴더 만들기"
            } else {
                "폴더 만들기"
            }

        companion object {
            const val MAX_NAME_LENGTH = 8
            val DEFAULT_RECOMMENDED_FOLDER_NAMES = listOf("영양제", "상비약", "처방약", "아침약", "가족약")
        }
    }

    data class CardQuickAction(val card: MyBagCardUi) : MyBagsSheetState

    data class FolderManage(
        val folder: BagFolder,
        val renameInput: String = folder.name,
    ) : MyBagsSheetState
}

data class CardVerticalBounds(
    val cardGroupId: CardGroupId,
    val topPx: Float,
    val bottomPx: Float,
) {
    val heightPx: Float get() = (bottomPx - topPx).coerceAtLeast(1f)
    val centerY: Float get() = (topPx + bottomPx) * 0.5f
}

sealed interface DragDropTarget {
    data object None : DragDropTarget
    data class Merge(val targetCardGroupId: CardGroupId, val overlapRatio: Float) : DragDropTarget
    data class Reorder(val targetIndex: Int) : DragDropTarget
}

/**
 * Pure geometry resolver for vertical drag-and-drop:
 * - When dragged card covers >= 1/3 of another card's height AND its center is inside that card's inner merge band
 *   (avoiding ambiguous gap straddling), resolves to [DragDropTarget.Merge].
 * - Otherwise resolves to [DragDropTarget.Reorder] at the insertion index between cards.
 */
fun resolveMyBagDragTarget(
    draggedCardGroupId: CardGroupId,
    dragTopPx: Float,
    dragBottomPx: Float,
    orderedBounds: List<CardVerticalBounds>,
): DragDropTarget {
    if (orderedBounds.size < 2) return DragDropTarget.None
    val dragCenterY = (dragTopPx + dragBottomPx) * 0.5f

    var bestMergeTarget: DragDropTarget.Merge? = null
    for (target in orderedBounds) {
        if (target.cardGroupId == draggedCardGroupId) continue
        val overlapPx = (minOf(dragBottomPx, target.bottomPx) - maxOf(dragTopPx, target.topPx)).coerceAtLeast(0f)
        val overlapRatio = overlapPx / target.heightPx
        val innerTop = target.topPx + target.heightPx * 0.25f
        val innerBottom = target.bottomPx - target.heightPx * 0.25f
        if (overlapRatio >= (1f / 3f) && dragCenterY in innerTop..innerBottom) {
            if (bestMergeTarget == null || overlapRatio > bestMergeTarget.overlapRatio) {
                bestMergeTarget = DragDropTarget.Merge(
                    targetCardGroupId = target.cardGroupId,
                    overlapRatio = overlapRatio,
                )
            }
        }
    }
    if (bestMergeTarget != null) return bestMergeTarget

    val others = orderedBounds.filter { it.cardGroupId != draggedCardGroupId }
    var insertIdx = others.size
    for (i in others.indices) {
        if (dragCenterY < others[i].centerY) {
            insertIdx = i
            break
        }
    }
    val currentIdx = orderedBounds.indexOfFirst { it.cardGroupId == draggedCardGroupId }
    return if (currentIdx == insertIdx) {
        DragDropTarget.None
    } else {
        DragDropTarget.Reorder(targetIndex = insertIdx)
    }
}

internal fun computeDragAutoScrollDeltaPx(
    cardTopInViewportPx: Float,
    cardBottomInViewportPx: Float,
    viewportHeightPx: Float,
    edgeZonePx: Float,
    maxStepPx: Float,
    canScrollBackward: Boolean,
    canScrollForward: Boolean,
    topInsetPx: Float = 0f,
): Float {
    if (
        !cardTopInViewportPx.isFinite() ||
        !cardBottomInViewportPx.isFinite() ||
        !viewportHeightPx.isFinite() ||
        !edgeZonePx.isFinite() ||
        !maxStepPx.isFinite() ||
        !topInsetPx.isFinite() ||
        viewportHeightPx <= 0f ||
        edgeZonePx <= 0f ||
        maxStepPx <= 0f
    ) {
        return 0f
    }
    val safeTopInset = topInsetPx.coerceAtLeast(0f)
    val usableHeight = (viewportHeightPx - safeTopInset).coerceAtLeast(0f)
    if (usableHeight <= 0f) return 0f
    val effectiveEdge = minOf(edgeZonePx, usableHeight * 0.5f)
    val bottomThreshold = viewportHeightPx - effectiveEdge
    val topThreshold = safeTopInset + effectiveEdge
    val inBottomZone = cardBottomInViewportPx > bottomThreshold && canScrollForward
    val inTopZone = cardTopInViewportPx < topThreshold && canScrollBackward
    return when {
        inBottomZone && inTopZone -> 0f
        inBottomZone -> {
            val ratio = ((cardBottomInViewportPx - bottomThreshold) / effectiveEdge).coerceIn(0.15f, 1f)
            ratio * maxStepPx
        }

        inTopZone -> {
            val ratio = ((topThreshold - cardTopInViewportPx) / effectiveEdge).coerceIn(0.15f, 1f)
            -ratio * maxStepPx
        }

        else -> 0f
    }
}

sealed interface DragHoverState {
    data object None : DragHoverState
    data class MergeTarget(val targetCardGroupId: CardGroupId, val isBlocked: Boolean) : DragHoverState
    data class ReorderAt(val insertIndex: Int) : DragHoverState
}

sealed interface CardDragState {
    data object Idle : CardDragState
    data class Dragging(
        val draggedCardGroupId: CardGroupId,
        val hover: DragHoverState = DragHoverState.None,
    ) : CardDragState
}

data class MyBagsUiState(
    val selectedFilter: BagFilterTab = BagFilterTab.AllActive,
    val folders: List<BagFolder> = emptyList(),
    val activeCards: List<MyBagCardUi> = emptyList(),
    val completedCards: List<MyBagCardUi> = emptyList(),
    val dragHintDismissed: Boolean = false,
    val sheetState: MyBagsSheetState = MyBagsSheetState.Hidden,
    val dragState: CardDragState = CardDragState.Idle,
    val feedbackBanner: String? = null,
) : UiState {
    val activeCardCount: Int get() = activeCards.size
    val alarmEnabledCardCount: Int get() = activeCards.count { it.alarmEnabled }
    val summaryText: String get() = "복용 중인 약 ${activeCardCount}개 · 알람 켜짐 ${alarmEnabledCardCount}개"

    val visibleCards: List<MyBagCardUi>
        get() = when (val filter = selectedFilter) {
            BagFilterTab.AllActive -> activeCards
            is BagFilterTab.Folder -> activeCards.filter { it.folderId == filter.folderId }
            BagFilterTab.Completed -> completedCards
        }

    val isCompletedTab: Boolean get() = selectedFilter is BagFilterTab.Completed
    val showEmptyState: Boolean get() = visibleCards.isEmpty()
    val showDragHint: Boolean get() = !isCompletedTab && visibleCards.size >= 2 && !dragHintDismissed
    val isAnySheetOpen: Boolean get() = sheetState !is MyBagsSheetState.Hidden
}

sealed interface MyBagsIntent : UiIntent {
    data class SelectFilter(val filter: BagFilterTab) : MyBagsIntent
    data object DismissDragHint : MyBagsIntent
    data object DismissFeedbackBanner : MyBagsIntent

    // Create Folder BottomSheet
    data object OpenCreateFolderSheet : MyBagsIntent
    data object CloseCreateFolderSheet : MyBagsIntent
    data class UpdateFolderName(val name: String) : MyBagsIntent
    data class SelectRecommendedFolderName(val name: String) : MyBagsIntent
    data object ClearFolderName : MyBagsIntent
    data class ToggleFolderCardSelection(val cardGroupId: CardGroupId) : MyBagsIntent
    data object SubmitCreateFolder : MyBagsIntent

    // Long-press existing folder chip
    data class OpenFolderManageSheet(val folder: BagFolder) : MyBagsIntent
    data object CloseFolderManageSheet : MyBagsIntent
    data class UpdateManageFolderRename(val name: String) : MyBagsIntent
    data object SubmitRenameFolder : MyBagsIntent
    data class DeleteFolder(val folderId: FolderId) : MyBagsIntent

    // Drag-and-drop reorder & >= 1/3 merge
    data class StartDrag(val cardGroupId: CardGroupId) : MyBagsIntent
    data class UpdateDragTarget(val target: DragDropTarget) : MyBagsIntent
    data object EndDragAndCommit : MyBagsIntent
    data object CancelDrag : MyBagsIntent

    // Card tap actions
    data class OpenCardActionSheet(val cardGroupId: CardGroupId) : MyBagsIntent
    data object CloseCardActionSheet : MyBagsIntent
    data class UnmergeCardGroup(val cardGroupId: CardGroupId) : MyBagsIntent
    data class AssignCardToFolder(val cardGroupId: CardGroupId, val folderId: FolderId?) : MyBagsIntent
    data class CompleteCardGroup(val cardGroupId: CardGroupId) : MyBagsIntent

    // Navigation
    data object NavigateHome : MyBagsIntent
    data object OpenCamera : MyBagsIntent
    data object OpenQuickAdd : MyBagsIntent
    data object OpenSettings : MyBagsIntent
}

sealed interface MyBagsEffect : UiEffect {
    data object NavigateToHome : MyBagsEffect
    data object NavigateToCamera : MyBagsEffect
    data class NavigateToQuickAdd(val targetFolderId: FolderId? = null) : MyBagsEffect
    data object NavigateToSettings : MyBagsEffect
    data class OpenBagDetail(val target: BagDetailTarget) : MyBagsEffect {
        constructor(cardGroupId: CardGroupId) : this(BagDetailTarget.ActiveGroup(cardGroupId))

        val cardGroupId: CardGroupId
            get() = when (target) {
                is BagDetailTarget.ActiveGroup -> target.cardGroupId
                is BagDetailTarget.CompletedBag -> CardGroupId(target.prescriptionId.value)
            }
    }
    data class ShowToast(val message: String) : MyBagsEffect
}
