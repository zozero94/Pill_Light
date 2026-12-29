package zero.friends.pilllight.feature.alarmalert

import zero.friends.pilllight.core.model.DEFAULT_ALARM_SNOOZE_MINUTES
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.mvi.UiEffect
import zero.friends.pilllight.core.mvi.UiIntent
import zero.friends.pilllight.core.mvi.UiState

sealed interface AlarmAlertPhase {
    data object Loading : AlarmAlertPhase

    data class Ringing(
        val drugs: List<DrugSummary>,
        val mealRelation: String,
        val remainingDoseLabel: String,
        val showDrugNames: Boolean,
    ) : AlarmAlertPhase

    data class Submitting(
        val drugs: List<DrugSummary>,
        val mealRelation: String,
        val remainingDoseLabel: String,
        val showDrugNames: Boolean,
    ) : AlarmAlertPhase

    data class Completed(
        val shiftedAlarm: Boolean,
    ) : AlarmAlertPhase

    data class Snoozed(
        val minutes: Int,
    ) : AlarmAlertPhase

    data object AlreadyTaken : AlarmAlertPhase

    data class Error(
        val message: String,
    ) : AlarmAlertPhase
}

data class AlarmAlertUiState(
    val scheduledAt: EpochMinute,
    val formattedTime: String = "",
    val isSnoozeTrigger: Boolean = false,
    val isLockedDevice: Boolean = false,
    val defaultSnoozeMinutes: Int = DEFAULT_ALARM_SNOOZE_MINUTES,
    val snoozeChoices: List<Int> = listOf(5, 10, 30),
    val phase: AlarmAlertPhase = AlarmAlertPhase.Loading,
) : UiState {
    val isBusy: Boolean get() = phase is AlarmAlertPhase.Submitting
}

sealed interface AlarmAlertIntent : UiIntent {
    data object ClickTakeNow : AlarmAlertIntent
    data class ClickSnooze(val overrideMinutes: Int? = null) : AlarmAlertIntent
    data object ClickDismiss : AlarmAlertIntent
    data object ClickToggleDrugVisibility : AlarmAlertIntent
    data object OnDeviceUnlockedForReveal : AlarmAlertIntent
}

sealed interface AlarmAlertEffect : UiEffect {
    data object StopRinging : AlarmAlertEffect
    data object RequestUnlockToRevealDrugs : AlarmAlertEffect
    data object CloseScreen : AlarmAlertEffect
}
