package zero.pilllight.feature.medicinesearch

import zero.pilllight.core.designsystem.YakLoadingDialogState
import zero.pilllight.core.model.BagDrugRef
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.DurSignal
import zero.pilllight.core.model.FolderId
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.mvi.UiEffect
import zero.pilllight.core.mvi.UiIntent
import zero.pilllight.core.mvi.UiState
import zero.pilllight.domain.usecase.ChoseongMatcher

private val ReplaceLoadingDialogState = YakLoadingDialogState.Visible(
    title = "바꿀 약 정보를 확인하고 있어요",
    subtitle = "성분과 안전 정보를 불러오는 중",
)
private val AddToBagLoadingDialogState = YakLoadingDialogState.Visible(
    title = "약봉투에 담고 있어요",
    subtitle = "성분과 안전 정보를 확인하는 중",
)
private val AddMedicationLoadingDialogState = YakLoadingDialogState.Visible(
    title = "약 정보를 확인하고 있어요",
    subtitle = "성분과 안전 정보를 불러오는 중",
)

sealed interface SearchPurpose {
    data class AddMedication(
        val targetFolderId: FolderId? = null,
        val useDailyMorningAlarm: Boolean = true,
    ) : SearchPurpose

    data class AddToBag(
        val cardGroupId: CardGroupId,
    ) : SearchPurpose

    data class AddToScannedBag(
        val existingDrugs: List<BagDrugRef> = emptyList(),
    ) : SearchPurpose

    data class ReplaceScannedDrug(
        val targetItemSeq: ItemSeq,
        val initialQuery: String = "",
        val existingDrugs: List<BagDrugRef> = emptyList(),
    ) : SearchPurpose
}

sealed interface DrugSelectionResult {
    data class Added(
        val drugName: String,
        val durSignal: DurSignal = DurSignal.SAFE,
        val durAlertSummary: String? = null,
        val scheduledAlarm: Boolean = false,
    ) : DrugSelectionResult
    data class SelectedForScannedBag(val drug: DrugSummary) : DrugSelectionResult
    data class Replaced(val targetItemSeq: ItemSeq, val drug: DrugSummary) : DrugSelectionResult
}

sealed interface DrugSelectionState {
    data object Idle : DrugSelectionState
    data class CheckingLocal(val itemSeq: ItemSeq) : DrugSelectionState
    data class Submitting(val itemSeq: ItemSeq) : DrugSelectionState
    data class Completed(val itemSeq: ItemSeq, val result: DrugSelectionResult) : DrugSelectionState
}

sealed interface MedicineSearchContentState {
    val currentItems: List<DrugSummary>
        get() = when (this) {
            is Results -> items
            is Searching -> previousItems
            EmptyQuery,
            QueryTooShort,
            NoResults,
            -> emptyList()
        }

    data object EmptyQuery : MedicineSearchContentState
    data object QueryTooShort : MedicineSearchContentState
    data class Searching(val previousItems: List<DrugSummary> = emptyList()) : MedicineSearchContentState
    data object NoResults : MedicineSearchContentState
    data class Results(val items: List<DrugSummary>) : MedicineSearchContentState
}

sealed interface MedicineSearchNotice {
    data object None : MedicineSearchNotice
    data class AlreadyInBag(val drugName: String) : MedicineSearchNotice
    data object BagNotFound : MedicineSearchNotice
    data object SaveFailed : MedicineSearchNotice
}

sealed interface ManualNameValidationHint {
    val isWarning: Boolean
        get() = false

    data object Empty : ManualNameValidationHint
    data object TooShort : ManualNameValidationHint
    data object IncompleteJamo : ManualNameValidationHint {
        override val isWarning: Boolean = true
    }
    data object SymbolOnly : ManualNameValidationHint {
        override val isWarning: Boolean = true
    }
    data class Valid(val normalizedName: String) : ManualNameValidationHint
}

internal fun resolveManualNameValidationHint(raw: String): ManualNameValidationHint {
    val normalized = ChoseongMatcher.normalizeManualDrugName(raw)
    return when {
        normalized.isEmpty() -> ManualNameValidationHint.Empty
        normalized.length < 2 -> ManualNameValidationHint.TooShort
        !ChoseongMatcher.isValidManualDrugName(normalized) -> {
            if (ChoseongMatcher.containsIncompleteHangulJamo(normalized)) {
                ManualNameValidationHint.IncompleteJamo
            } else {
                ManualNameValidationHint.SymbolOnly
            }
        }
        else -> ManualNameValidationHint.Valid(normalized)
    }
}

sealed interface ManualAddSheetState {
    data object Hidden : ManualAddSheetState
    data class Visible(
        val input: String = "",
        val notice: MedicineSearchNotice = MedicineSearchNotice.None,
    ) : ManualAddSheetState {
        val normalizedName: String
            get() = ChoseongMatcher.normalizeManualDrugName(input)
        val validationHint: ManualNameValidationHint
            get() = resolveManualNameValidationHint(input)
        val canSubmit: Boolean
            get() = validationHint is ManualNameValidationHint.Valid
    }
}

data class MedicineSearchUiState(
    val sessionId: Int = 0,
    val purpose: SearchPurpose = SearchPurpose.AddMedication(),
    val query: String = "",
    val contentState: MedicineSearchContentState = MedicineSearchContentState.EmptyQuery,
    val selectionState: DrugSelectionState = DrugSelectionState.Idle,
    val notice: MedicineSearchNotice = MedicineSearchNotice.None,
    val manualAddSheet: ManualAddSheetState = ManualAddSheetState.Hidden,
) : UiState {
    fun withNotice(nextNotice: MedicineSearchNotice): MedicineSearchUiState =
        when (val sheet = manualAddSheet) {
            is ManualAddSheetState.Visible -> copy(
                manualAddSheet = sheet.copy(notice = nextNotice),
                notice = MedicineSearchNotice.None,
            )
            ManualAddSheetState.Hidden -> copy(notice = nextNotice)
        }
    val isReplaceMode: Boolean
        get() = purpose is SearchPurpose.ReplaceScannedDrug

    val manualAddName: String
        get() = ChoseongMatcher.normalizeManualDrugName(query)

    val canManualAdd: Boolean
        get() = ChoseongMatcher.isValidManualDrugName(manualAddName) &&
            (contentState is MedicineSearchContentState.NoResults ||
                contentState is MedicineSearchContentState.Results)

    val isManualAddSheetOpen: Boolean
        get() = manualAddSheet is ManualAddSheetState.Visible

    val isInteractionLocked: Boolean
        get() = selectionState !is DrugSelectionState.Idle

    val shouldShowLoadingDialog: Boolean
        get() = selectionState is DrugSelectionState.Submitting ||
            selectionState is DrugSelectionState.Completed
}

internal fun MedicineSearchUiState.toLoadingDialogState(): YakLoadingDialogState =
    if (!shouldShowLoadingDialog) {
        YakLoadingDialogState.Hidden
    } else {
        when (purpose) {
            is SearchPurpose.ReplaceScannedDrug -> ReplaceLoadingDialogState
            is SearchPurpose.AddToBag,
            is SearchPurpose.AddToScannedBag,
            -> AddToBagLoadingDialogState
            is SearchPurpose.AddMedication -> AddMedicationLoadingDialogState
        }
    }

sealed interface MedicineSearchIntent : UiIntent {
    data class ResetSession(val sessionId: Int, val purpose: SearchPurpose) : MedicineSearchIntent
    data class QueryChanged(val query: String) : MedicineSearchIntent
    data class AddDrug(val drug: DrugSummary) : MedicineSearchIntent
    data object AddCustomNamedDrug : MedicineSearchIntent
    data object OpenManualAddSheet : MedicineSearchIntent
    data class UpdateManualAddInput(val text: String) : MedicineSearchIntent
    data object ClearManualAddInput : MedicineSearchIntent
    data object SubmitManualAddSheet : MedicineSearchIntent
    data object DismissManualAddSheet : MedicineSearchIntent
    data object Close : MedicineSearchIntent
}

sealed interface MedicineSearchEffect : UiEffect {
    val sessionId: Int
    data class DrugAdded(
        override val sessionId: Int,
        val drugName: String,
        val durSignal: DurSignal = DurSignal.SAFE,
        val durAlertSummary: String? = null,
        val scheduledAlarm: Boolean = false,
    ) : MedicineSearchEffect
    data class DrugSelectedForScannedBag(
        override val sessionId: Int,
        val drug: DrugSummary,
    ) : MedicineSearchEffect
    data class DrugSelectedForReplace(
        override val sessionId: Int,
        val targetItemSeq: ItemSeq,
        val drug: DrugSummary,
    ) : MedicineSearchEffect
    data class Dismiss(override val sessionId: Int) : MedicineSearchEffect
}
