package zero.pilllight.feature.home

import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.CalendarDaySummary
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.DurSignal
import zero.pilllight.core.model.EpochDay
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.civilDateToEpochDay
import zero.pilllight.core.model.dayOfWeekSunday0
import zero.pilllight.core.mvi.UiEffect
import zero.pilllight.core.mvi.UiIntent
import zero.pilllight.core.mvi.UiState

const val TIMELINE_PAGE_SIZE = 20
const val TIMELINE_PREFETCH_THRESHOLD = 3

internal const val DAYS_IN_WEEK = 7L

internal val WEEKLY_PAGER_MIN_DAY: EpochDay = EpochDay(civilDateToEpochDay(CALENDAR_MIN_YEAR, 1, 1))
internal val WEEKLY_PAGER_MAX_DAY: EpochDay = EpochDay(civilDateToEpochDay(CALENDAR_MAX_YEAR, 12, 31))

internal fun sundayOfWeek(epochDay: EpochDay): EpochDay =
    epochDay - dayOfWeekSunday0(epochDay.value).toLong()

private val WEEKLY_PAGER_BASE_SUNDAY: EpochDay = sundayOfWeek(WEEKLY_PAGER_MIN_DAY)
private val WEEKLY_PAGER_LAST_SUNDAY: EpochDay = sundayOfWeek(WEEKLY_PAGER_MAX_DAY)
private val WEEKLY_PAGER_MAX_PAGE: Int =
    ((WEEKLY_PAGER_LAST_SUNDAY - WEEKLY_PAGER_BASE_SUNDAY) / DAYS_IN_WEEK).toInt()
internal val WEEKLY_PAGER_TOTAL_WEEKS: Int = WEEKLY_PAGER_MAX_PAGE + 1

internal fun epochDayToWeekPageIndex(epochDay: EpochDay): Int {
    val sunday = sundayOfWeek(epochDay)
    return ((sunday - WEEKLY_PAGER_BASE_SUNDAY) / DAYS_IN_WEEK).toInt().coerceIn(0, WEEKLY_PAGER_MAX_PAGE)
}

internal fun weekPageIndexToSundayEpochDay(page: Int): EpochDay {
    val clamped = page.coerceIn(0, WEEKLY_PAGER_MAX_PAGE)
    return WEEKLY_PAGER_BASE_SUNDAY + (clamped * DAYS_IN_WEEK)
}

enum class DoseCardStatus {
    PAST,
    ACTIVE,
    UPCOMING,
}

@kotlin.jvm.JvmInline
value class DoseCardId(val value: String) {
    override fun toString(): String = value
}

sealed interface TimelinePageState {
    data object Exhausted : TimelinePageState
    data object ReadyToLoad : TimelinePageState
    data object Loading : TimelinePageState
    data object Failed : TimelinePageState

    val hasMore: Boolean get() = this is ReadyToLoad || this is Loading
    val isLoading: Boolean get() = this is Loading
}

sealed interface DoseSubmissionState {
    data object Idle : DoseSubmissionState
    data class Submitting(val cardId: DoseCardId) : DoseSubmissionState
}

sealed interface DoseActionNotice {
    data object None : DoseActionNotice
    data class ShiftedNextAlarm(
        val message: String = "최소 복용 간격에 맞춰 다음 알람을 안전하게 뒤로 미뤘어요",
    ) : DoseActionNotice
    data class DoseUndone(
        val cardId: DoseCardId,
        val message: String = "복용 완료를 취소했어요",
    ) : DoseActionNotice
}

data class HomeDrugItem(
    val name: String,
    val pillImageUrl: String? = null,
    val bagDetailTarget: BagDetailTarget? = null,
) {
    val cardGroupId: CardGroupId?
        get() = when (val t = bagDetailTarget) {
            is BagDetailTarget.ActiveGroup -> t.cardGroupId
            is BagDetailTarget.CompletedBag -> CardGroupId(t.prescriptionId.value)
            null -> null
        }
}

data class HomeDoseBagGroup(
    val id: String,
    val title: String,
    val drugs: List<HomeDrugItem>,
    val bagDetailTarget: BagDetailTarget?,
) {
    val primaryThumbnailUrl: String?
        get() = drugs.firstNotNullOfOrNull { it.pillImageUrl }

    val summaryLine: String
        get() = when {
            drugs.isEmpty() -> ""
            drugs.size == 1 -> drugs.first().name
            else -> "${drugs.first().name} 외 ${drugs.size - 1}종"
        }
}

data class HomeDoseCard(
    val id: DoseCardId,
    val status: DoseCardStatus,
    val title: String,
    val subtitle: String,
    val drugs: List<HomeDrugItem>,
    val ctaLabel: String,
    val remainingDoses: Int,
    val totalDoses: Int,
    val scheduledAt: EpochMinute = EpochMinute(0L),
    val bagDetailTarget: BagDetailTarget? = null,
    val bagTitle: String = "",
    val localEpochDay: EpochDay? = null,
    val bagGroups: List<HomeDoseBagGroup> = emptyList(),
) {
    val isMultiBagSlot: Boolean get() = bagGroups.size >= 2
}

data class HomeDurBannerUi(
    val severity: DurSignal,
    val title: String,
    val targetBag: BagDetailTarget,
)

data class HomeUiState(
    val activeMedications: List<ActiveMedication> = emptyList(),
    val doseCards: List<HomeDoseCard> = emptyList(),
    val defaultCardIndex: Int = 0,
    val focusTargetCardId: DoseCardId? = null,
    val focusRequestSeq: Long = 0L,
    val olderPageState: TimelinePageState = TimelinePageState.Exhausted,
    val newerPageState: TimelinePageState = TimelinePageState.Exhausted,
    val submissionState: DoseSubmissionState = DoseSubmissionState.Idle,
    val streakDays: Int = 0,
    val doseActionNotice: DoseActionNotice = DoseActionNotice.None,
    val weeklyDays: List<CalendarDaySummary> = emptyList(),
    val weeklyDaysByPage: Map<Int, List<CalendarDaySummary>> = emptyMap(),
    val todayEpochDay: EpochDay? = null,
    val selectedEpochDay: EpochDay? = null,
    val calendarMonthLabel: String = "",
    val calendarNotice: String? = null,
    val durBanner: HomeDurBannerUi? = null,
    val expandedCardIds: Set<DoseCardId> = emptySet(),
    val expandedBagGroupIdsByCard: Map<DoseCardId, Set<String>> = emptyMap(),
) : UiState {
    val primaryMedication: ActiveMedication? get() = activeMedications.firstOrNull()
    val isEmpty: Boolean get() = doseCards.isEmpty()
    val hasMoreOlder: Boolean get() = olderPageState.hasMore
    val hasMoreNewer: Boolean get() = newerPageState.hasMore
    val isLoadingOlder: Boolean get() = olderPageState.isLoading
    val isLoadingNewer: Boolean get() = newerPageState.isLoading
    val lastShiftNotice: String? get() = (doseActionNotice as? DoseActionNotice.ShiftedNextAlarm)?.message
}

sealed interface HomeIntent : UiIntent {
    data object Load : HomeIntent
    data object TakeDoseNow : HomeIntent
    data class TakeDoseCard(val cardId: DoseCardId) : HomeIntent
    data class UndoDoseCard(val cardId: DoseCardId) : HomeIntent
    data object LoadOlderPage : HomeIntent
    data object LoadNewerPage : HomeIntent
    data class SelectCalendarDay(val epochDay: EpochDay) : HomeIntent
    data class SwipeCalendarWeek(val anchorEpochDay: EpochDay) : HomeIntent
    data class OnPagerCardVisible(val cardId: DoseCardId) : HomeIntent
    data object OpenMonthlyCalendar : HomeIntent
    data object DismissCalendarNotice : HomeIntent
    data object OpenCamera : HomeIntent
    data object OpenMyBags : HomeIntent
    data object OpenQuickAdd : HomeIntent
    data object OpenSettings : HomeIntent
    data class OpenBagDetail(val target: BagDetailTarget) : HomeIntent {
        constructor(cardGroupId: CardGroupId) : this(BagDetailTarget.ActiveGroup(cardGroupId))
    }
    data class ToggleCardDrugsExpanded(val cardId: DoseCardId) : HomeIntent
    data class ToggleBagGroupExpanded(val cardId: DoseCardId, val bagGroupId: String) : HomeIntent
}

sealed interface HomeEffect : UiEffect {
    data object NavigateToCamera : HomeEffect
    data object NavigateToMyBags : HomeEffect
    data object NavigateToQuickAdd : HomeEffect
    data object NavigateToSettings : HomeEffect
    data class NavigateToMonthlyCalendar(val initialEpochDay: EpochDay? = null) : HomeEffect
    data class OpenBagDetail(val target: BagDetailTarget) : HomeEffect {
        val cardGroupId: CardGroupId
            get() = when (target) {
                is BagDetailTarget.ActiveGroup -> target.cardGroupId
                is BagDetailTarget.CompletedBag -> CardGroupId(target.prescriptionId.value)
            }
    }
    data class ShowDoseTakenFeedback(val shiftedAlarm: Boolean) : HomeEffect
    data object ShowDoseUndoneFeedback : HomeEffect
}
