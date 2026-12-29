package zero.friends.pilllight.feature.mybags

import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.BagDetailTarget
import zero.friends.pilllight.core.model.BagFolder
import zero.friends.pilllight.core.model.CardGroupId
import zero.friends.pilllight.core.model.CustomScheduleSpec
import zero.friends.pilllight.core.model.DurAlert
import zero.friends.pilllight.core.model.FolderId
import zero.friends.pilllight.core.model.PrescriptionId
import zero.friends.pilllight.core.mvi.UiEffect
import zero.friends.pilllight.core.mvi.UiIntent
import zero.friends.pilllight.core.mvi.UiState

sealed interface BagDetailSheetState {
    data object Hidden : BagDetailSheetState
    sealed interface ModalSheet : BagDetailSheetState
    data class RenameTitle(val input: String) : ModalSheet
    data object SelectFolder : ModalSheet
    data object EditSchedule : BagDetailSheetState
    data object ConfirmDelete : ModalSheet
}

data class BagDetailUiState(
    val target: BagDetailTarget,
    val title: String = "",
    val medications: List<ActiveMedication> = emptyList(),
    val folders: List<BagFolder> = emptyList(),
    val currentFolderId: FolderId? = null,
    val durAlerts: List<DurAlert> = emptyList(),
    val isCompleted: Boolean = false,
    val isMerged: Boolean = false,
    val alarmEnabled: Boolean = false,
    val dailyCount: Int = 3,
    val remainingDoses: Int = 0,
    val totalDoses: Int = 0,
    val mealRelation: String = "식후 30분",
    val alarmTimesSummary: String = "",
    val savedScheduleSpec: CustomScheduleSpec? = null,
    val todayEpochDay: Long = 0L,
    val currentMinuteOfDay: Int? = null,
    val primaryPrescriptionId: PrescriptionId = PrescriptionId(""),
    val sheetState: BagDetailSheetState = BagDetailSheetState.Hidden,
    val feedbackBanner: String? = null,
    val isMutating: Boolean = false,
    val isLoaded: Boolean = false,
) : UiState {
    val isSheetVisible: Boolean
        get() = sheetState !is BagDetailSheetState.Hidden

    val cardGroupId: CardGroupId
        get() = when (target) {
            is BagDetailTarget.ActiveGroup -> target.cardGroupId
            is BagDetailTarget.CompletedBag -> CardGroupId(target.prescriptionId.value)
        }

    val currentFolderName: String?
        get() = currentFolderId?.let { id -> folders.firstOrNull { it.id == id }?.name }

    val customDailyTimesMinuteOfDay: List<Int>
        get() = savedScheduleSpec?.dailyTimesMinuteOfDay.orEmpty()

    val startDayOffset: Int
        get() = savedScheduleSpec?.startDayOffset ?: 0
}

sealed interface BagDetailIntent : UiIntent {
    data object NavigateBack : BagDetailIntent
    data object DismissFeedbackBanner : BagDetailIntent

    data object OpenRenameSheet : BagDetailIntent
    data class UpdateRenameInput(val text: String) : BagDetailIntent
    data object SubmitRename : BagDetailIntent

    data object OpenFolderSheet : BagDetailIntent
    data class AssignFolder(val folderId: FolderId?) : BagDetailIntent

    data class ToggleAlarm(val enabled: Boolean) : BagDetailIntent
    data object OpenScheduleSheet : BagDetailIntent
    data class ApplySchedule(val spec: CustomScheduleSpec) : BagDetailIntent
    data object OpenAddDrugSearch : BagDetailIntent

    data object UnmergeGroup : BagDetailIntent
    data object CompleteGroup : BagDetailIntent
    data object RestoreCompletedBag : BagDetailIntent
    data object OpenDeleteConfirm : BagDetailIntent
    data object ConfirmDeletePermanently : BagDetailIntent
    data object DismissSheet : BagDetailIntent
}

sealed interface BagDetailEffect : UiEffect {
    data object NavigateBack : BagDetailEffect
    data class OpenAddDrugSearch(val cardGroupId: CardGroupId) : BagDetailEffect
    data class ShowToast(val message: String) : BagDetailEffect
}
