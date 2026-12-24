package zero.friends.pilllight.feature.mybags

import zero.friends.pilllight.core.model.BagFolder
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.mvi.UiEffect
import zero.friends.pilllight.core.mvi.UiIntent
import zero.friends.pilllight.core.mvi.UiState

sealed interface BagFilterTab {
    data object AllActive : BagFilterTab
    data class Folder(val folderId: String, val name: String) : BagFilterTab
    data object Completed : BagFilterTab
}

data class MyBagSubGroupUi(
    val prescriptionId: String,
    val label: String,
    val thumbnailUrl: String?,
    val remainingLabel: String,
)

data class MyBagCardUi(
    val cardGroupId: String,
    val primaryPrescriptionId: String,
    val title: String,
    val isMerged: Boolean,
    val mergedBagCount: Int,
    val alarmEnabled: Boolean,
    val isCompleted: Boolean,
    val alarmChipText: String?,
    val mealRelation: String,
    val cautionBadgeText: String?,
    val folderId: String?,
    val folderName: String?,
    val subGroups: List<MyBagSubGroupUi>,
    val primaryDrugName: String,
    val primaryThumbnailUrl: String?,
    val singleSummaryText: String,
    val lastTakenLabel: String?,
    val allDrugs: List<DrugSummary>,
    val sortOrder: Int = 0,
)

data class CreateFolderSheetState(
    val isVisible: Boolean = false,
    val name: String = "",
    val selectedCardGroupIds: Set<String> = emptySet(),
    val recommendedNames: List<String> = DEFAULT_RECOMMENDED_FOLDER_NAMES,
) {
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

data class CardActionSheetState(
    val card: MyBagCardUi? = null,
)

data class FolderManageSheetState(
    val folder: BagFolder? = null,
    val renameInput: String = "",
)

data class CardVerticalBounds(
    val cardGroupId: String,
    val topPx: Float,
    val bottomPx: Float,
) {
    val heightPx: Float get() = (bottomPx - topPx).coerceAtLeast(1f)
    val centerY: Float get() = (topPx + bottomPx) * 0.5f
}

sealed interface DragDropTarget {
    data object None : DragDropTarget
    data class Merge(val targetCardGroupId: String, val overlapRatio: Float) : DragDropTarget
    data class Reorder(val targetIndex: Int) : DragDropTarget
}

/**
 * Pure geometry resolver for vertical drag-and-drop:
 * - When dragged card covers >= 1/3 of another card's height AND its center is inside that card's inner merge band
 *   (avoiding ambiguous gap straddling), resolves to [DragDropTarget.Merge].
 * - Otherwise resolves to [DragDropTarget.Reorder] at the insertion index between cards.
 */
fun resolveMyBagDragTarget(
    draggedCardGroupId: String,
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
): Float {
    if (viewportHeightPx <= 0f || edgeZonePx <= 0f || maxStepPx <= 0f) return 0f
    val bottomThreshold = viewportHeightPx - edgeZonePx
    return when {
        cardBottomInViewportPx > bottomThreshold && canScrollForward -> {
            val ratio = ((cardBottomInViewportPx - bottomThreshold) / edgeZonePx).coerceIn(0.15f, 1f)
            ratio * maxStepPx
        }

        cardTopInViewportPx < edgeZonePx && canScrollBackward -> {
            val ratio = ((edgeZonePx - cardTopInViewportPx) / edgeZonePx).coerceIn(0.15f, 1f)
            -ratio * maxStepPx
        }

        else -> 0f
    }
}

data class DragState(
    val draggedCardGroupId: String? = null,
    val hoverMergeTargetId: String? = null,
    val isHoverMergeBlockedByDur: Boolean = false,
    val reorderInsertIndex: Int? = null,
)

data class MyBagsUiState(
    val selectedFilter: BagFilterTab = BagFilterTab.AllActive,
    val folders: List<BagFolder> = emptyList(),
    val activeCards: List<MyBagCardUi> = emptyList(),
    val completedCards: List<MyBagCardUi> = emptyList(),
    val dragHintDismissed: Boolean = false,
    val createFolderSheet: CreateFolderSheetState = CreateFolderSheetState(),
    val cardActionSheet: CardActionSheetState = CardActionSheetState(),
    val folderManageSheet: FolderManageSheetState = FolderManageSheetState(),
    val dragState: DragState = DragState(),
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
    data class ToggleFolderCardSelection(val cardGroupId: String) : MyBagsIntent
    data object SubmitCreateFolder : MyBagsIntent

    // Long-press existing folder chip
    data class OpenFolderManageSheet(val folder: BagFolder) : MyBagsIntent
    data object CloseFolderManageSheet : MyBagsIntent
    data class UpdateManageFolderRename(val name: String) : MyBagsIntent
    data object SubmitRenameFolder : MyBagsIntent
    data class DeleteFolder(val folderId: String) : MyBagsIntent

    // Drag-and-drop reorder & >= 1/3 merge
    data class StartDrag(val cardGroupId: String) : MyBagsIntent
    data class UpdateDragTarget(val target: DragDropTarget) : MyBagsIntent
    data object EndDragAndCommit : MyBagsIntent
    data object CancelDrag : MyBagsIntent

    // Card tap actions & PRN 1회 먹음
    data class OpenCardActionSheet(val cardGroupId: String) : MyBagsIntent
    data object CloseCardActionSheet : MyBagsIntent
    data class UnmergeCardGroup(val cardGroupId: String) : MyBagsIntent
    data class AssignCardToFolder(val cardGroupId: String, val folderId: String?) : MyBagsIntent
    data class CompleteCardGroup(val cardGroupId: String) : MyBagsIntent
    data class TakePrnDose(val prescriptionId: String) : MyBagsIntent

    // Navigation
    data object NavigateHome : MyBagsIntent
    data object OpenCamera : MyBagsIntent
    data object OpenQuickAdd : MyBagsIntent
    data object OpenSettings : MyBagsIntent
}

sealed interface MyBagsEffect : UiEffect {
    data object NavigateToHome : MyBagsEffect
    data object NavigateToCamera : MyBagsEffect
    data class NavigateToQuickAdd(val targetFolderId: String? = null) : MyBagsEffect
    data object NavigateToSettings : MyBagsEffect
    data class ShowToast(val message: String) : MyBagsEffect
}
