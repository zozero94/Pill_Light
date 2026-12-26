package zero.friends.pilllight.feature.mybags

import zero.friends.pilllight.core.model.ActiveMedication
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
    data class RenameTitle(val input: String) : BagDetailSheetState
    data object SelectFolder : BagDetailSheetState
    data object EditSchedule : BagDetailSheetState
    data object ConfirmDelete : BagDetailSheetState
}

data class BagDetailUiState(
    val cardGroupId: CardGroupId,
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
    val customDailyTimesMinuteOfDay: List<Int> = emptyList(),
    val startDayOffset: Int = 0,
    val savedScheduleSpec: CustomScheduleSpec? = null,
    val todayEpochDay: Long = 0L,
    val lastTakenLabel: String? = null,
    val primaryPrescriptionId: PrescriptionId = PrescriptionId(""),
    val sheetState: BagDetailSheetState = BagDetailSheetState.Hidden,
    val feedbackBanner: String? = null,
    val isLoaded: Boolean = false,
) : UiState {
    val currentFolderName: String?
        get() = currentFolderId?.let { id -> folders.firstOrNull { it.id == id }?.name }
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
    data object TakePrnDose : BagDetailIntent

    data object UnmergeGroup : BagDetailIntent
    data object CompleteGroup : BagDetailIntent
    data object OpenDeleteConfirm : BagDetailIntent
    data object ConfirmDeletePermanently : BagDetailIntent
    data object DismissSheet : BagDetailIntent
}

sealed interface BagDetailEffect : UiEffect {
    data object NavigateBack : BagDetailEffect
    data class ShowToast(val message: String) : BagDetailEffect
}
