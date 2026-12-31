package zero.pilllight.feature.home

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zero.pilllight.core.designsystem.LocalYakColors
import zero.pilllight.core.designsystem.PillThumbnail
import zero.pilllight.core.designsystem.YakBottomNavBar
import zero.pilllight.core.designsystem.YakCheckBadgeIcon
import zero.pilllight.core.designsystem.YakCollapsingTopBarContainer
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakDurSignalIconBadge
import zero.pilllight.core.designsystem.YakEmptyCardAction
import zero.pilllight.core.designsystem.YakEmptyStateCard
import zero.pilllight.core.designsystem.YakMainTab
import zero.pilllight.core.designsystem.YakMainTopBar
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.CalendarDayStatus
import zero.pilllight.core.model.CalendarDaySummary
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.DoseScheduleStatus
import zero.pilllight.core.model.DoseTimelineSlot
import zero.pilllight.core.model.DurAlertType
import zero.pilllight.core.model.DurSignal
import zero.pilllight.core.model.EpochDay
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.KOREAN_WEEKDAYS
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.civilDateToEpochDay
import zero.pilllight.core.model.dayOfWeekSunday0
import zero.pilllight.core.model.epochDayToCivilDate
import zero.pilllight.core.model.formatMonthDayShortKorean
import zero.pilllight.core.mvi.ClockProvider
import zero.pilllight.core.mvi.MviViewModel
import zero.pilllight.core.mvi.UiEffect
import zero.pilllight.core.mvi.UiIntent
import zero.pilllight.core.mvi.UiState
import zero.pilllight.domain.repository.AlarmScheduler
import zero.pilllight.domain.repository.MedicationRepository
import zero.pilllight.domain.usecase.CalendarStatsCalculator
import zero.pilllight.domain.usecase.CompleteAlarmSlotUseCase
import zero.pilllight.domain.usecase.EvaluateDurSignalUseCase
import zero.pilllight.domain.usecase.ResyncUpcomingAlarmsUseCase
import zero.pilllight.domain.usecase.DEFAULT_COLLAPSED_DRUG_LIMIT
import zero.pilllight.domain.usecase.formatCombinedBagTitle
import zero.pilllight.domain.usecase.DoseScheduleCalculator
import zero.pilllight.domain.usecase.hiddenCollapsedItemCount
import zero.pilllight.domain.usecase.visibleCollapsedItems

const val TIMELINE_PAGE_SIZE = 20
const val TIMELINE_PREFETCH_THRESHOLD = 3

private const val DAYS_IN_WEEK = 7L

private val WEEKLY_PAGER_MIN_DAY: EpochDay = EpochDay(civilDateToEpochDay(CALENDAR_MIN_YEAR, 1, 1))
private val WEEKLY_PAGER_MAX_DAY: EpochDay = EpochDay(civilDateToEpochDay(CALENDAR_MAX_YEAR, 12, 31))

private fun sundayOfWeek(epochDay: EpochDay): EpochDay =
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

class HomeViewModel(
    private val medicationRepository: MedicationRepository,
    private val alarmScheduler: AlarmScheduler,
    private val clockProvider: ClockProvider,
    private val calendarDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val completeAlarmSlotUseCase: CompleteAlarmSlotUseCase =
        CompleteAlarmSlotUseCase(medicationRepository, alarmScheduler),
    private val resyncUpcomingAlarmsUseCase: ResyncUpcomingAlarmsUseCase =
        ResyncUpcomingAlarmsUseCase(medicationRepository, alarmScheduler),
    private val evaluateDurSignalUseCase: EvaluateDurSignalUseCase? = null,
) : MviViewModel<HomeUiState, HomeIntent, HomeEffect>(HomeUiState()) {

    private var loadedSlots: List<DoseTimelineSlot> = emptyList()
    private var globalFirstPendingMinute: EpochMinute? = null
    private var olderPageJob: Job? = null
    private var newerPageJob: Job? = null
    private var calendarSelectJob: Job? = null
    private var weekLoadJob: Job? = null
    private var windowGeneration: Long = 0L
    private var calendarWeekGeneration: Long = 0L
    private var lastStreakCacheKey: Pair<Long, EpochDay>? = null
    private var lastStreakValue: Int = 0
    private var lastDurCacheKey: List<String>? = null
    private var lastDurBannerValue: HomeDurBannerUi? = null
    private var preservedFocusMinute: EpochMinute? = null

    init {
        viewModelScope.launch {
            refillAndResyncUnlimitedIfNeeded()
        }
        viewModelScope.launch {
            combine(
                medicationRepository.observeActiveMedications(),
                medicationRepository.observeTimelineChanges(),
            ) { list, timelineVersion -> list to timelineVersion }.collectLatest { (list, timelineVersion) ->
                reloadInitialWindow(list, timelineVersion)
            }
        }
    }

    private suspend fun refillAndResyncUnlimitedIfNeeded() {
        try {
            val nowMin = clockProvider.nowEpochMinutes()
            val localHm = clockProvider.currentHourMinute()
            val added = medicationRepository.refillUnlimitedSchedulesIfNeeded(
                now = nowMin,
                localHourMinute = localHm,
            )
            if (added > 0) {
                resyncUpcomingAlarmsUseCase(
                    now = nowMin,
                    localHourMinute = localHm,
                    refillUnlimited = false,
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Best-effort rolling refill should never crash Home loading.
        }
    }

    override fun onIntent(intent: HomeIntent) {
        when (intent) {
            HomeIntent.Load -> {
                preservedFocusMinute = null
                viewModelScope.launch {
                    refillAndResyncUnlimitedIfNeeded()
                    val list = medicationRepository.getActiveMedications()
                    reloadInitialWindow(list, timelineVersion = null)
                }
            }

            HomeIntent.TakeDoseNow -> handleTakeDoseNow(targetCardId = null)
            is HomeIntent.TakeDoseCard -> {
                val targetCard = currentState.doseCards.firstOrNull { it.id == intent.cardId }
                if (targetCard?.status == DoseCardStatus.ACTIVE && targetCard.remainingDoses > 0) {
                    handleTakeDoseNow(targetCardId = intent.cardId)
                }
            }
            is HomeIntent.UndoDoseCard -> {
                val targetCard = currentState.doseCards.firstOrNull { it.id == intent.cardId }
                if (targetCard?.status == DoseCardStatus.PAST) {
                    handleUndoDoseCard(pastCard = targetCard)
                }
            }

            HomeIntent.LoadOlderPage -> loadOlderPage()
            HomeIntent.LoadNewerPage -> loadNewerPage()
            is HomeIntent.SelectCalendarDay -> handleSelectCalendarDay(intent.epochDay)
            is HomeIntent.SwipeCalendarWeek -> handleSwipeCalendarWeek(intent.anchorEpochDay)
            is HomeIntent.OnPagerCardVisible -> handlePagerCardVisible(intent.cardId)
            HomeIntent.OpenMonthlyCalendar -> {
                val initialDay = currentState.selectedEpochDay ?: currentState.todayEpochDay
                sendEffect(HomeEffect.NavigateToMonthlyCalendar(initialEpochDay = initialDay))
            }
            HomeIntent.DismissCalendarNotice -> updateState { copy(calendarNotice = null) }
            HomeIntent.OpenCamera -> sendEffect(HomeEffect.NavigateToCamera)
            HomeIntent.OpenMyBags -> sendEffect(HomeEffect.NavigateToMyBags)
            HomeIntent.OpenQuickAdd -> sendEffect(HomeEffect.NavigateToQuickAdd)
            HomeIntent.OpenSettings -> sendEffect(HomeEffect.NavigateToSettings)
            is HomeIntent.OpenBagDetail -> sendEffect(HomeEffect.OpenBagDetail(intent.target))
            is HomeIntent.ToggleCardDrugsExpanded -> {
                updateState {
                    copy(expandedCardIds = expandedCardIds.toggleBounded(intent.cardId))
                }
            }
            is HomeIntent.ToggleBagGroupExpanded -> {
                updateState {
                    val current = expandedBagGroupIdsByCard[intent.cardId].orEmpty()
                    val nextSet = if (intent.bagGroupId in current) {
                        current - intent.bagGroupId
                    } else {
                        current + intent.bagGroupId
                    }
                    val nextMap = if (nextSet.isEmpty()) {
                        expandedBagGroupIdsByCard - intent.cardId
                    } else {
                        putBoundedMapEntry(expandedBagGroupIdsByCard, intent.cardId, nextSet)
                    }
                    copy(expandedBagGroupIdsByCard = nextMap)
                }
            }
        }
    }

    private fun currentDayAnchor(): Pair<EpochDay, EpochMinute> = CalendarStatsCalculator.computeDayAnchor(
        now = clockProvider.nowEpochMinutes(),
        localHourMinute = clockProvider.currentHourMinute(),
    )

    private suspend fun reloadInitialWindow(list: List<ActiveMedication>, timelineVersion: Long?) {
        olderPageJob?.cancel()
        newerPageJob?.cancel()
        calendarSelectJob?.cancel()
        weekLoadJob?.cancel()
        windowGeneration += 1L
        val generation = windowGeneration

        val preserveMinute = preservedFocusMinute
        val window = if (preserveMinute != null) {
            val aroundWindow = medicationRepository.loadTimelineWindowAround(
                pivotMinute = preserveMinute,
                pageSize = TIMELINE_PAGE_SIZE,
            )
            if (generation != windowGeneration) return
            if (aroundWindow.slots.any { it.scheduledAt == preserveMinute }) {
                aroundWindow
            } else {
                // Slot no longer exists in timeline; clear preservation and fall back to default window
                preservedFocusMinute = null
                val fallback = medicationRepository.loadInitialTimelineWindow(pageSize = TIMELINE_PAGE_SIZE)
                if (generation != windowGeneration) return
                fallback
            }
        } else {
            val initial = medicationRepository.loadInitialTimelineWindow(pageSize = TIMELINE_PAGE_SIZE)
            if (generation != windowGeneration) return
            initial
        }
        val firstPending = medicationRepository.getFirstPendingSlotMinute()
            ?: window.slots.firstOrNull { !it.isAllTaken }?.scheduledAt
        globalFirstPendingMinute = firstPending
        val (todayEpochDay, todayStart) = currentDayAnchor()
        loadedSlots = window.slots
        val cards = buildCardsFromSlots(
            slots = loadedSlots,
            activeMedications = list,
            globalFirstPendingMinute = firstPending,
            todayEpochDay = todayEpochDay,
            todayStart = todayStart,
        )
        val preservedIdx = preservedFocusMinute
            ?.let { target -> cards.indexOfFirst { it.scheduledAt == target } }
            ?.takeIf { it >= 0 }
        val defaultIdx = preservedIdx ?: resolveDefaultCardIndex(cards, todayEpochDay)
        val focusId = cards.getOrNull(defaultIdx)?.id
        val selectedDay = if (preservedIdx != null) {
            cards.getOrNull(defaultIdx)?.localEpochDay ?: todayEpochDay
        } else {
            todayEpochDay
        }
        val (weekDays, weekDaysByPage) = loadWeeklyWindowSummaries(selectedDay, todayEpochDay, todayStart)

        val streakDays = if (cards.isEmpty()) {
            lastStreakCacheKey = timelineVersion?.let { it to todayEpochDay }
            lastStreakValue = 0
            0
        } else if (timelineVersion != null && lastStreakCacheKey == (timelineVersion to todayEpochDay)) {
            lastStreakValue
        } else {
            val streakRecords = medicationRepository.getSchedulesInRange(
                startInclusive = CalendarStatsCalculator.localDayStart(
                    epochDay = todayEpochDay - CalendarStatsCalculator.STREAK_LOOKBACK_DAYS,
                    todayEpochDay = todayEpochDay,
                    todayStart = todayStart,
                ),
                endExclusive = CalendarStatsCalculator.localDayStart(
                    epochDay = todayEpochDay + 1L,
                    todayEpochDay = todayEpochDay,
                    todayStart = todayStart,
                ),
            )
            val computed = withContext(calendarDispatcher) {
                CalendarStatsCalculator.computeConsecutivePerfectDays(
                    records = streakRecords,
                    todayEpochDay = todayEpochDay,
                    todayStart = todayStart,
                )
            }
            if (timelineVersion != null) {
                lastStreakCacheKey = timelineVersion to todayEpochDay
                lastStreakValue = computed
            }
            computed
        }
        val durBanner = computeHomeDurBanner(list)
        if (generation != windowGeneration) return
        val selectedDate = epochDayToCivilDate(selectedDay.value)

        updateState {
            copy(
                activeMedications = list,
                doseCards = cards,
                defaultCardIndex = defaultIdx,
                focusTargetCardId = focusId,
                focusRequestSeq = focusRequestSeq + 1L,
                olderPageState = if (window.hasMoreOlder) TimelinePageState.ReadyToLoad else TimelinePageState.Exhausted,
                newerPageState = if (window.hasMoreNewer) TimelinePageState.ReadyToLoad else TimelinePageState.Exhausted,
                streakDays = streakDays,
                weeklyDays = weekDays,
                weeklyDaysByPage = weekDaysByPage,
                todayEpochDay = todayEpochDay,
                selectedEpochDay = selectedDay,
                calendarMonthLabel = "${selectedDate.year}년 ${selectedDate.month}월",
                calendarNotice = null,
                durBanner = durBanner,
                expandedCardIds = if (cards.isEmpty()) emptySet() else expandedCardIds,
                expandedBagGroupIdsByCard = if (cards.isEmpty()) emptyMap() else expandedBagGroupIdsByCard,
            )
        }
    }

    private suspend fun computeHomeDurBanner(medications: List<ActiveMedication>): HomeDurBannerUi? {
        val evaluator = evaluateDurSignalUseCase ?: return null
        val activeMeds = medications.filter { !it.isCompleted }
        if (activeMeds.size < 2) {
            lastDurCacheKey = null
            lastDurBannerValue = null
            return null
        }
        val cacheKey = activeMeds.map { med ->
            "${med.effectiveCardGroupId.value}|${med.drug.itemSeq.value}|${med.drug.ingredientCode.value}|${med.drug.ingredientName}|${med.drug.efficacyGroup}"
        }.sorted()
        if (cacheKey == lastDurCacheKey) return lastDurBannerValue

        val computed = withContext(calendarDispatcher) {
            val grouped = activeMeds
                .groupBy(ActiveMedication::effectiveCardGroupId)
                .mapValues { (_, meds) -> meds.map(ActiveMedication::drug) }
            val summary = evaluator.evaluateActiveGroups(grouped)
            val topGroupId = summary.topAlertGroupId ?: return@withContext null
            val topAlert = summary.topAlert ?: return@withContext null
            val target = BagDetailTarget.ActiveGroup(topGroupId)
            val title = when {
                topAlert.severity == DurSignal.DANGER -> "함께 드시면 안 되는 약이 있어요"
                topAlert.type == DurAlertType.EFFICACY_DUPLICATE -> "같은 계열 약이 겹쳐요"
                else -> "성분이 겹치는 약이 있어요"
            }
            HomeDurBannerUi(
                severity = topAlert.severity,
                title = title,
                targetBag = target,
            )
        }
        lastDurCacheKey = cacheKey
        lastDurBannerValue = computed
        return computed
    }

    private suspend fun loadWeeklyWindowSummaries(
        anchorEpochDay: EpochDay,
        todayEpochDay: EpochDay,
        todayStart: EpochMinute,
    ): Pair<List<CalendarDaySummary>, Map<Int, List<CalendarDaySummary>>> {
        val currentSunday = sundayOfWeek(anchorEpochDay)
        val inPagerRange = listOf(currentSunday - DAYS_IN_WEEK, currentSunday, currentSunday + DAYS_IN_WEEK)
            .filter { sunday ->
                val endDay = sunday + (DAYS_IN_WEEK - 1L)
                endDay >= WEEKLY_PAGER_MIN_DAY && sunday <= WEEKLY_PAGER_MAX_DAY
            }
        val weekSundays = inPagerRange.ifEmpty { listOf(currentSunday) }
        val windowStart = CalendarStatsCalculator.localDayStart(weekSundays.first(), todayEpochDay, todayStart)
        val windowEndExclusive = CalendarStatsCalculator.localDayStart(
            weekSundays.last() + DAYS_IN_WEEK,
            todayEpochDay,
            todayStart,
        )
        val weekRecords = medicationRepository.getSchedulesInRange(windowStart, windowEndExclusive)
        return withContext(calendarDispatcher) {
            // Group once across the 3-week window rather than repeating groupBy per week.
            val recordsByDay = weekRecords.groupBy { rec ->
                CalendarStatsCalculator.epochDayForSlot(rec.scheduledAt, todayEpochDay, todayStart)
            }
            val currentDays = CalendarStatsCalculator.buildDaySummariesFromGrouped(
                dayRange = (0L until DAYS_IN_WEEK).map { currentSunday + it },
                recordsByDay = recordsByDay,
                todayEpochDay = todayEpochDay,
            )
            val byPage = LinkedHashMap<Int, List<CalendarDaySummary>>(inPagerRange.size)
            for (sunday in inPagerRange) {
                val range = (0L until DAYS_IN_WEEK).map { sunday + it }
                byPage[epochDayToWeekPageIndex(sunday)] = CalendarStatsCalculator.buildDaySummariesFromGrouped(
                    dayRange = range,
                    recordsByDay = recordsByDay,
                    todayEpochDay = todayEpochDay,
                )
            }
            currentDays to byPage
        }
    }

    private fun handleSwipeCalendarWeek(anchorEpochDay: EpochDay) {
        val sunday = sundayOfWeek(anchorEpochDay)
        val weekEnd = sunday + (DAYS_IN_WEEK - 1L)
        if (weekEnd < WEEKLY_PAGER_MIN_DAY || sunday > WEEKLY_PAGER_MAX_DAY) return
        val currentSelected = currentState.selectedEpochDay
        if (currentSelected != null && currentSelected in sunday..weekEnd) return

        val (todayEpochDay, todayStart) = currentDayAnchor()
        val nextSelected = if (todayEpochDay in sunday..weekEnd) {
            todayEpochDay
        } else {
            val weekdayOffset = currentSelected?.let { dayOfWeekSunday0(it.value).toLong() } ?: 0L
            (sunday + weekdayOffset).coerceIn(WEEKLY_PAGER_MIN_DAY, WEEKLY_PAGER_MAX_DAY)
        }
        val targetDate = epochDayToCivilDate(nextSelected.value)
        val inWindowCard = currentState.doseCards.firstOrNull {
            it.localEpochDay == nextSelected && it.status == DoseCardStatus.ACTIVE
        } ?: currentState.doseCards.firstOrNull { it.localEpochDay == nextSelected }

        preservedFocusMinute = null
        calendarSelectJob?.cancel()
        calendarSelectJob = null

        updateState {
            copy(
                selectedEpochDay = nextSelected,
                calendarMonthLabel = "${targetDate.year}년 ${targetDate.month}월",
                calendarNotice = null,
                doseActionNotice = if (doseActionNotice is DoseActionNotice.DoseUndone) {
                    DoseActionNotice.None
                } else {
                    doseActionNotice
                },
                focusTargetCardId = inWindowCard?.id ?: focusTargetCardId,
                focusRequestSeq = if (inWindowCard != null) focusRequestSeq + 1L else focusRequestSeq,
            )
        }
        refreshWeekAsync(nextSelected, todayEpochDay, todayStart)
    }

    private fun handleSelectCalendarDay(epochDay: EpochDay) {
        // Cancel any in-flight out-of-window fetch before inspecting in-window cards
        preservedFocusMinute = null
        calendarSelectJob?.cancel()
        calendarSelectJob = null

        val (todayEpochDay, todayStart) = currentDayAnchor()
        val targetDate = epochDayToCivilDate(epochDay.value)
        val existingDaySummary = currentState.weeklyDaysByPage[epochDayToWeekPageIndex(epochDay)]
            ?.firstOrNull { it.epochDay == epochDay }
            ?: currentState.weeklyDays.firstOrNull { it.epochDay == epochDay }
        val isOutsideCurrentWeek = existingDaySummary == null
        val inWindowCard = currentState.doseCards.firstOrNull {
            it.localEpochDay == epochDay && it.status == DoseCardStatus.ACTIVE
        } ?: currentState.doseCards.firstOrNull { it.localEpochDay == epochDay }

        val knownEmptyDay = existingDaySummary?.status is CalendarDayStatus.NoSchedule

        updateState {
            copy(
                selectedEpochDay = epochDay,
                calendarMonthLabel = "${targetDate.year}년 ${targetDate.month}월",
                doseActionNotice = if (doseActionNotice is DoseActionNotice.DoseUndone) {
                    DoseActionNotice.None
                } else {
                    doseActionNotice
                },
                calendarNotice = if (inWindowCard == null && knownEmptyDay) {
                    "${formatMonthDayShortKorean(epochDay.value)}에는 예정된 복용 일정이 없어요"
                } else {
                    null
                },
                focusTargetCardId = inWindowCard?.id ?: focusTargetCardId,
                focusRequestSeq = if (inWindowCard != null) focusRequestSeq + 1L else focusRequestSeq,
            )
        }

        if (isOutsideCurrentWeek) {
            refreshWeekAsync(epochDay, todayEpochDay, todayStart)
        }

        if (inWindowCard != null || knownEmptyDay) return

        olderPageJob?.cancel()
        newerPageJob?.cancel()
        windowGeneration += 1L
        val generation = windowGeneration
        calendarSelectJob = viewModelScope.launch {
            val dayStart = CalendarStatsCalculator.localDayStart(epochDay, todayEpochDay, todayStart)
            val dayEndExclusive = CalendarStatsCalculator.localDayStart(epochDay + 1L, todayEpochDay, todayStart)
            val daySlots = medicationRepository.loadTimelineSlotsInRange(dayStart, dayEndExclusive)
            if (generation != windowGeneration) return@launch
            if (daySlots.isEmpty()) {
                updateState {
                    copy(calendarNotice = "${formatMonthDayShortKorean(epochDay.value)}에는 예정된 복용 일정이 없어요")
                }
                return@launch
            }
            val window = medicationRepository.loadTimelineWindowAround(
                pivotMinute = daySlots.first().scheduledAt,
                pageSize = TIMELINE_PAGE_SIZE,
            )
            if (generation != windowGeneration) return@launch
            val firstPending = medicationRepository.getFirstPendingSlotMinute() ?: globalFirstPendingMinute
            globalFirstPendingMinute = firstPending
            loadedSlots = window.slots
            val cards = buildCardsFromSlots(
                slots = loadedSlots,
                activeMedications = currentState.activeMedications,
                globalFirstPendingMinute = firstPending,
                todayEpochDay = todayEpochDay,
                todayStart = todayStart,
            )
            val targetCard = cards.firstOrNull { it.localEpochDay == epochDay && it.status == DoseCardStatus.ACTIVE }
                ?: cards.firstOrNull { it.localEpochDay == epochDay }
            val defaultIdx = resolveDefaultCardIndex(cards, todayEpochDay)
            updateState {
                copy(
                    doseCards = cards,
                    defaultCardIndex = defaultIdx,
                    focusTargetCardId = targetCard?.id ?: cards.getOrNull(defaultIdx)?.id,
                    focusRequestSeq = focusRequestSeq + 1L,
                    olderPageState = if (window.hasMoreOlder) TimelinePageState.ReadyToLoad else TimelinePageState.Exhausted,
                    newerPageState = if (window.hasMoreNewer) TimelinePageState.ReadyToLoad else TimelinePageState.Exhausted,
                    calendarNotice = null,
                )
            }
        }
    }

    private fun handlePagerCardVisible(cardId: DoseCardId) {
        val card = currentState.doseCards.firstOrNull { it.id == cardId } ?: return
        val movedOffPreserved = preservedFocusMinute != null && card.scheduledAt != preservedFocusMinute
        if (movedOffPreserved) {
            preservedFocusMinute = null
            if (currentState.doseActionNotice is DoseActionNotice.DoseUndone) {
                updateState { copy(doseActionNotice = DoseActionNotice.None) }
            }
        }
        val cardDay = card.localEpochDay ?: return
        if (cardDay == currentState.selectedEpochDay) return
        calendarSelectJob?.cancel()
        calendarSelectJob = null
        val targetDate = epochDayToCivilDate(cardDay.value)
        val isOutsideCurrentWeek = currentState.weeklyDays.none { it.epochDay == cardDay }
        updateState {
            copy(
                selectedEpochDay = cardDay,
                calendarMonthLabel = "${targetDate.year}년 ${targetDate.month}월",
                calendarNotice = null,
            )
        }
        if (isOutsideCurrentWeek) {
            val (todayEpochDay, todayStart) = currentDayAnchor()
            refreshWeekAsync(cardDay, todayEpochDay, todayStart)
        }
    }

    private fun refreshWeekAsync(
        anchorEpochDay: EpochDay,
        todayEpochDay: EpochDay,
        todayStart: EpochMinute,
    ) {
        weekLoadJob?.cancel()
        calendarWeekGeneration += 1L
        val weekGen = calendarWeekGeneration
        weekLoadJob = viewModelScope.launch {
            val (updatedWeek, updatedByPage) = loadWeeklyWindowSummaries(anchorEpochDay, todayEpochDay, todayStart)
            if (weekGen != calendarWeekGeneration) return@launch
            updateState {
                copy(
                    weeklyDays = updatedWeek,
                    weeklyDaysByPage = updatedByPage,
                )
            }
        }
    }

    private fun loadOlderPage() {
        if (currentState.olderPageState !is TimelinePageState.ReadyToLoad) return
        val oldestMinute = loadedSlots.firstOrNull()?.scheduledAt ?: return
        val generation = windowGeneration

        updateState { copy(olderPageState = TimelinePageState.Loading) }
        olderPageJob?.cancel()
        olderPageJob = viewModelScope.launch {
            try {
                val olderWindow = medicationRepository.loadOlderTimelinePage(
                    before = oldestMinute,
                    limit = TIMELINE_PAGE_SIZE,
                )
                if (generation != windowGeneration) return@launch
                val merged = mergeSlotsChronologically(olderWindow.slots, loadedSlots)
                loadedSlots = merged
                val (todayEpochDay, todayStart) = currentDayAnchor()
                val cards = buildCardsFromSlots(
                    slots = merged,
                    activeMedications = currentState.activeMedications,
                    globalFirstPendingMinute = globalFirstPendingMinute,
                    todayEpochDay = todayEpochDay,
                    todayStart = todayStart,
                )
                val defaultIdx = resolveDefaultCardIndex(cards, todayEpochDay)
                updateState {
                    copy(
                        doseCards = cards,
                        defaultCardIndex = defaultIdx,
                        // Preserve focusTargetCardId so prepending older cards never jumps the pager
                        focusTargetCardId = focusTargetCardId ?: cards.getOrNull(defaultIdx)?.id,
                        olderPageState = if (olderWindow.hasMoreOlder) {
                            TimelinePageState.ReadyToLoad
                        } else {
                            TimelinePageState.Exhausted
                        },
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                if (generation == windowGeneration) {
                    updateState { copy(olderPageState = TimelinePageState.Failed) }
                }
            }
        }
    }

    private fun loadNewerPage() {
        if (currentState.newerPageState !is TimelinePageState.ReadyToLoad) return
        val newestMinute = loadedSlots.lastOrNull()?.scheduledAt ?: return
        val generation = windowGeneration

        updateState { copy(newerPageState = TimelinePageState.Loading) }
        newerPageJob?.cancel()
        newerPageJob = viewModelScope.launch {
            try {
                val newerWindow = medicationRepository.loadNewerTimelinePage(
                    after = newestMinute,
                    limit = TIMELINE_PAGE_SIZE,
                )
                if (generation != windowGeneration) return@launch
                val merged = mergeSlotsChronologically(loadedSlots, newerWindow.slots)
                loadedSlots = merged
                val (todayEpochDay, todayStart) = currentDayAnchor()
                val cards = buildCardsFromSlots(
                    slots = merged,
                    activeMedications = currentState.activeMedications,
                    globalFirstPendingMinute = globalFirstPendingMinute,
                    todayEpochDay = todayEpochDay,
                    todayStart = todayStart,
                )
                val defaultIdx = resolveDefaultCardIndex(cards, todayEpochDay)
                updateState {
                    copy(
                        doseCards = cards,
                        defaultCardIndex = defaultIdx,
                        focusTargetCardId = focusTargetCardId ?: cards.getOrNull(defaultIdx)?.id,
                        newerPageState = if (newerWindow.hasMoreNewer) {
                            TimelinePageState.ReadyToLoad
                        } else {
                            TimelinePageState.Exhausted
                        },
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                if (generation == windowGeneration) {
                    updateState { copy(newerPageState = TimelinePageState.Failed) }
                }
            }
        }
    }

    private fun handleTakeDoseNow(targetCardId: DoseCardId?) {
        if (currentState.submissionState !is DoseSubmissionState.Idle) return
        val activeCard = if (targetCardId != null) {
            currentState.doseCards.firstOrNull { it.id == targetCardId && it.status == DoseCardStatus.ACTIVE }
        } else {
            currentState.doseCards.firstOrNull { it.status == DoseCardStatus.ACTIVE }
        } ?: return
        if (activeCard.remainingDoses <= 0) return

        preservedFocusMinute = null
        updateState { copy(submissionState = DoseSubmissionState.Submitting(activeCard.id)) }
        viewModelScope.launch {
            try {
                val nowMin = clockProvider.nowEpochMinutes()
                val outcome = completeAlarmSlotUseCase(
                    scheduledAt = activeCard.scheduledAt,
                    takenAt = nowMin,
                    localHourMinute = clockProvider.currentHourMinute(),
                )
                if (outcome.takenScheduleCount == 0) return@launch
                updateState {
                    copy(
                        doseActionNotice = if (outcome.shiftedAlarm) {
                            DoseActionNotice.ShiftedNextAlarm()
                        } else {
                            DoseActionNotice.None
                        },
                    )
                }
                sendEffect(HomeEffect.ShowDoseTakenFeedback(shiftedAlarm = outcome.shiftedAlarm))
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                updateState { copy(submissionState = DoseSubmissionState.Idle) }
            }
        }
    }

    private fun handleUndoDoseCard(pastCard: HomeDoseCard) {
        if (currentState.submissionState !is DoseSubmissionState.Idle) return
        preservedFocusMinute = pastCard.scheduledAt
        updateState { copy(submissionState = DoseSubmissionState.Submitting(pastCard.id)) }
        viewModelScope.launch {
            try {
                val nowMin = clockProvider.nowEpochMinutes()
                val outcome = withContext(NonCancellable) {
                    val result = medicationRepository.untakeTimelineSlot(
                        scheduledAt = pastCard.scheduledAt,
                        now = nowMin,
                    )
                    if (result.didRevert) {
                        result.restoredNextAlarms.forEach { (rxId, restoredMinute) ->
                            if (restoredMinute >= nowMin) {
                                alarmScheduler.rescheduleNextAlarm(rxId, restoredMinute)
                            }
                        }
                        val upcomingSlots = medicationRepository.getUpcomingPendingAlarmMinutes(nowMin)
                        alarmScheduler.syncUnifiedSlotAlarms(upcomingSlots)
                    }
                    result
                }
                if (!outcome.didRevert) {
                    if (preservedFocusMinute == pastCard.scheduledAt) {
                        preservedFocusMinute = null
                    }
                    return@launch
                }
                updateState {
                    copy(doseActionNotice = DoseActionNotice.DoseUndone(cardId = pastCard.id))
                }
                sendEffect(HomeEffect.ShowDoseUndoneFeedback)
            } catch (ce: CancellationException) {
                if (preservedFocusMinute == pastCard.scheduledAt) {
                    preservedFocusMinute = null
                }
                throw ce
            } finally {
                updateState { copy(submissionState = DoseSubmissionState.Idle) }
            }
        }
    }

    private fun mergeSlotsChronologically(
        first: List<DoseTimelineSlot>,
        second: List<DoseTimelineSlot>,
    ): List<DoseTimelineSlot> {
        val byMinute = LinkedHashMap<EpochMinute, DoseTimelineSlot>(first.size + second.size)
        first.forEach { byMinute[it.scheduledAt] = it }
        second.forEach { byMinute[it.scheduledAt] = it }
        return byMinute.values.sortedBy { it.scheduledAt }
    }

    private fun resolveDefaultCardIndex(cards: List<HomeDoseCard>, todayEpochDay: EpochDay): Int {
        if (cards.isEmpty()) return 0
        val activeTodayIdx = cards.indexOfFirst {
            it.localEpochDay == todayEpochDay && it.status == DoseCardStatus.ACTIVE
        }
        if (activeTodayIdx >= 0) return activeTodayIdx

        val activeIdx = cards.indexOfFirst { it.status == DoseCardStatus.ACTIVE }
        if (activeIdx >= 0) {
            val activeDay = cards[activeIdx].localEpochDay
            if (activeDay != null && activeDay > todayEpochDay) {
                val lastTodayIdx = cards.indexOfLast { it.localEpochDay == todayEpochDay }
                if (lastTodayIdx >= 0) return lastTodayIdx
            }
            return activeIdx
        }

        val lastTodayIdx = cards.indexOfLast { it.localEpochDay == todayEpochDay }
        return if (lastTodayIdx >= 0) lastTodayIdx else cards.lastIndex
    }

    private fun buildCardsFromSlots(
        slots: List<DoseTimelineSlot>,
        activeMedications: List<ActiveMedication>,
        globalFirstPendingMinute: EpochMinute?,
        todayEpochDay: EpochDay,
        todayStart: EpochMinute,
    ): List<HomeDoseCard> {
        if (slots.isEmpty()) return emptyList()
        val nowMin = clockProvider.nowEpochMinutes()
        val localHm = clockProvider.currentHourMinute()
        val medsByRx = activeMedications.groupBy { it.effectivePrescriptionId }
        val sortedActiveMeds = activeMedications.sortedBy { it.isCompleted }
        val effectiveFirstPending = globalFirstPendingMinute
            ?: slots.firstOrNull { !it.isAllTaken }?.scheduledAt

        return slots.mapIndexed { idx, slot ->
            val status = when {
                slot.isAllTaken -> DoseCardStatus.PAST
                effectiveFirstPending != null && slot.scheduledAt == effectiveFirstPending -> DoseCardStatus.ACTIVE
                else -> DoseCardStatus.UPCOMING
            }
            val pendingSchedules = slot.schedules.filter { it.status == DoseScheduleStatus.PENDING }
            val visibleSchedules = if (pendingSchedules.isNotEmpty()) pendingSchedules else slot.schedules
            val primarySchedule = visibleSchedules.first()
            val distinctRxIds = visibleSchedules.map { it.prescriptionId }.distinct()
            val distinctRxCount = distinctRxIds.size
            val isUnlimitedSlot = primarySchedule.totalDoses <= 0
            val totalDoses = if (isUnlimitedSlot) 0 else primarySchedule.totalDoses.coerceAtLeast(1)
            val remainingAtSlot = when {
                slot.isAllTaken -> 0
                isUnlimitedSlot -> 1
                else -> (totalDoses - primarySchedule.doseNumber + 1).coerceAtLeast(1)
            }
            val doseLabel = if (isUnlimitedSlot) {
                "${primarySchedule.doseNumber}회차"
            } else {
                "${primarySchedule.doseNumber}/${totalDoses}회"
            }
            val slotTimeLabel = DoseScheduleCalculator.formatSlotScheduleLabel(
                slotAt = slot.scheduledAt,
                now = nowMin,
                localHourMinute = localHm,
            )
            val mealRelation = primarySchedule.mealRelation.ifBlank { "식후 30분" }

            val title = when (status) {
                DoseCardStatus.PAST -> {
                    if (effectiveFirstPending == null && idx == slots.lastIndex) {
                        "모든 약 복용 완료 ✓"
                    } else {
                        "이전 약 복용 완료 ✓"
                    }
                }
                DoseCardStatus.ACTIVE -> "다음 약 복용 예정"
                DoseCardStatus.UPCOMING -> "다음 예정 약"
            }

            val subtitle = when (status) {
                DoseCardStatus.PAST -> {
                    val takenMin = slot.latestTakenAt ?: slot.scheduledAt
                    val takenLabel = DoseScheduleCalculator.formatTakenTimeLabel(takenMin, nowMin, localHm)
                    if (distinctRxCount > 1) {
                        "$takenLabel · 총 ${slot.drugs.size}종"
                    } else {
                        "$takenLabel · $doseLabel"
                    }
                }
                DoseCardStatus.ACTIVE, DoseCardStatus.UPCOMING -> {
                    if (distinctRxCount > 1) {
                        "$slotTimeLabel · $mealRelation · 총 ${slot.drugs.size}종"
                    } else {
                        "$slotTimeLabel · $mealRelation · $doseLabel"
                    }
                }
            }

            val ctaLabel = when (status) {
                DoseCardStatus.PAST -> "복용 완료 ✓"
                DoseCardStatus.ACTIVE -> if (distinctRxCount > 1) {
                    "이번 약 ${slot.drugs.size}종 모두 먹었어요 ✓"
                } else {
                    "방금 먹었어요 ✓"
                }
                DoseCardStatus.UPCOMING -> "다음 복용 시간에 알림이 울려요"
            }

            val orderedDrugs = orderSlotDrugsAcrossPrescriptions(
                slot = slot,
                prescriptionOrder = distinctRxIds,
                activeMedications = sortedActiveMeds,
                medsByRx = medsByRx,
            )
            val cardDetailTarget = orderedDrugs.firstNotNullOfOrNull { it.bagDetailTarget }
                ?: distinctRxIds.firstNotNullOfOrNull { rxId ->
                    medsByRx[rxId]?.firstOrNull()?.let(::resolveMedicationDetailTarget)
                }
            val formattedBagTitle = formatCombinedBagTitle(
                prescriptionIds = distinctRxIds,
                medsByPrescription = medsByRx,
            )
            val bagGroups = buildDoseBagGroups(
                slot = slot,
                prescriptionOrder = distinctRxIds,
                medsByRx = medsByRx,
            )

            HomeDoseCard(
                id = DoseCardId("slot-${slot.scheduledAt}"),
                status = status,
                title = title,
                subtitle = subtitle,
                drugs = orderedDrugs,
                ctaLabel = ctaLabel,
                remainingDoses = remainingAtSlot,
                totalDoses = totalDoses,
                scheduledAt = slot.scheduledAt,
                bagDetailTarget = cardDetailTarget,
                bagTitle = formattedBagTitle,
                localEpochDay = CalendarStatsCalculator.epochDayForSlot(
                    slotAt = slot.scheduledAt,
                    todayEpochDay = todayEpochDay,
                    todayStart = todayStart,
                ),
                bagGroups = bagGroups,
            )
        }
    }
}

internal fun resolveMedicationDetailTarget(med: ActiveMedication): BagDetailTarget =
    if (med.isCompleted) {
        BagDetailTarget.CompletedBag(med.effectivePrescriptionId)
    } else {
        BagDetailTarget.ActiveGroup(med.effectiveCardGroupId)
    }

internal fun buildDoseBagGroups(
    slot: DoseTimelineSlot,
    prescriptionOrder: List<PrescriptionId>,
    medsByRx: Map<PrescriptionId, List<ActiveMedication>>,
): List<HomeDoseBagGroup> {
    val rxByTarget = LinkedHashMap<BagDetailTarget, MutableList<PrescriptionId>>()
    for (rxId in prescriptionOrder) {
        val rxMeds = medsByRx[rxId].orEmpty()
        if (rxMeds.isEmpty()) continue
        val target = resolveMedicationDetailTarget(rxMeds.first())
        rxByTarget.getOrPut(target) { mutableListOf() }.add(rxId)
    }
    return rxByTarget.map { (target, groupRxIds) ->
        val title = formatCombinedBagTitle(
            prescriptionIds = groupRxIds,
            medsByPrescription = medsByRx,
        )
        val groupItemSeqs = groupRxIds
            .flatMap { medsByRx[it].orEmpty() }
            .map { it.drug.itemSeq }
            .toSet()
        val matchedDrugs = slot.drugs
            .filter { it.itemSeq in groupItemSeqs }
            .distinctBy { it.itemSeq }
            .map {
                HomeDrugItem(
                    name = it.name,
                    pillImageUrl = it.pillImageUrl,
                    bagDetailTarget = target,
                )
            }
        val drugs = matchedDrugs.ifEmpty {
            groupRxIds
                .flatMap { medsByRx[it].orEmpty() }
                .distinctBy { it.drug.itemSeq }
                .map {
                    HomeDrugItem(
                        name = it.drug.name,
                        pillImageUrl = it.drug.pillImageUrl,
                        bagDetailTarget = target,
                    )
                }
        }
        HomeDoseBagGroup(
            id = target.storageKey,
            title = title.ifBlank { drugs.firstOrNull()?.name.orEmpty() },
            drugs = drugs,
            bagDetailTarget = target,
        )
    }
}

internal fun orderSlotDrugsAcrossPrescriptions(
    slot: DoseTimelineSlot,
    prescriptionOrder: List<PrescriptionId>,
    activeMedications: List<ActiveMedication>,
    medsByRx: Map<PrescriptionId, List<ActiveMedication>> = activeMedications.groupBy { it.effectivePrescriptionId },
): List<HomeDrugItem> {
    val slotScopedMeds = prescriptionOrder.flatMap { rxId -> medsByRx[rxId].orEmpty() }
    val targetByItemSeq = LinkedHashMap<ItemSeq, BagDetailTarget>()
    // Prefer medications belonging to this slot's prescriptions first, then active (!isCompleted) medications
    for (med in slotScopedMeds) {
        if (med.drug.itemSeq !in targetByItemSeq) {
            targetByItemSeq[med.drug.itemSeq] = resolveMedicationDetailTarget(med)
        }
    }
    for (med in activeMedications) {
        if (med.drug.itemSeq !in targetByItemSeq) {
            targetByItemSeq[med.drug.itemSeq] = resolveMedicationDetailTarget(med)
        }
    }

    val defaultItems = slot.drugs.map {
        HomeDrugItem(
            name = it.name,
            pillImageUrl = it.pillImageUrl,
            bagDetailTarget = targetByItemSeq[it.itemSeq],
        )
    }
    if (prescriptionOrder.size <= 1 || slot.drugs.size <= HOME_COLLAPSED_DRUG_LIMIT) {
        return defaultItems
    }
    val slotByItemSeq = slot.drugs.associateBy { it.itemSeq }
    val usedItemSeqs = HashSet<ItemSeq>(slot.drugs.size)
    val queues = prescriptionOrder.mapNotNull { rxId ->
        val rxItems = medsByRx[rxId].orEmpty().mapNotNull { med ->
            val drug = slotByItemSeq[med.drug.itemSeq] ?: return@mapNotNull null
            if (!usedItemSeqs.add(drug.itemSeq)) return@mapNotNull null
            HomeDrugItem(
                name = drug.name,
                pillImageUrl = drug.pillImageUrl,
                bagDetailTarget = resolveMedicationDetailTarget(med),
            )
        }
        if (rxItems.isNotEmpty()) ArrayDeque(rxItems) else null
    }
    if (queues.size <= 1) return defaultItems

    val ordered = ArrayList<HomeDrugItem>(slot.drugs.size)
    var progressed = true
    while (progressed) {
        progressed = false
        for (queue in queues) {
            if (queue.isNotEmpty()) {
                ordered += queue.removeFirst()
                progressed = true
            }
        }
    }
    for (drug in slot.drugs) {
        if (usedItemSeqs.add(drug.itemSeq)) {
            ordered += HomeDrugItem(
                name = drug.name,
                pillImageUrl = drug.pillImageUrl,
                bagDetailTarget = targetByItemSeq[drug.itemSeq],
            )
        }
    }
    return ordered
}

internal const val HOME_COLLAPSED_DRUG_LIMIT = DEFAULT_COLLAPSED_DRUG_LIMIT
private const val MAX_EXPANDED_HOME_ENTRIES = 64

private fun <T> Set<T>.toggleBounded(item: T, maxSize: Int = MAX_EXPANDED_HOME_ENTRIES): Set<T> {
    if (item in this) return this - item
    val next = LinkedHashSet<T>(size + 1)
    val dropCount = (size + 1 - maxSize).coerceAtLeast(0)
    var skipped = 0
    for (existing in this) {
        if (skipped < dropCount) {
            skipped += 1
        } else {
            next.add(existing)
        }
    }
    next.add(item)
    return next
}

private fun <K, V> putBoundedMapEntry(
    map: Map<K, V>,
    key: K,
    value: V,
    maxSize: Int = MAX_EXPANDED_HOME_ENTRIES,
): Map<K, V> {
    if (key in map) return map + (key to value)
    val next = LinkedHashMap<K, V>(map.size + 1)
    val dropCount = (map.size + 1 - maxSize).coerceAtLeast(0)
    var skipped = 0
    for ((existingKey, existingValue) in map) {
        if (skipped < dropCount) {
            skipped += 1
        } else {
            next[existingKey] = existingValue
        }
    }
    next[key] = value
    return next
}

internal fun hiddenDrugCountForHomeCard(totalCount: Int): Int =
    hiddenCollapsedItemCount(totalCount, HOME_COLLAPSED_DRUG_LIMIT)

internal fun visibleDrugsForHomeCard(
    drugs: List<HomeDrugItem>,
    expanded: Boolean,
): List<HomeDrugItem> = visibleCollapsedItems(drugs, expanded, HOME_COLLAPSED_DRUG_LIMIT)

@Composable
fun HomeScreen(
    state: HomeUiState,
    onIntent: (HomeIntent) -> Unit,
    modifier: Modifier = Modifier,
    bannerSlot: (@Composable (Modifier) -> Unit)? = null,
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(YakColors.CanvasBg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .navigationBarsPadding(),
    ) {
        YakCollapsingTopBarContainer(
            scrollState = scrollState,
            resetKey = state.isEmpty,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            topBar = {
                YakMainTopBar(
                    onOpenSettings = { onIntent(HomeIntent.OpenSettings) },
                    settingsTestTag = YakTestTags.HOME_SETTINGS_BTN,
                ) {
                    if (!state.isEmpty && state.streakDays > 0) {
                        Box(
                            modifier = Modifier
                                .background(YakColors.StreakBadgeBg, RoundedCornerShape(999.dp))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = "🔥 ${state.streakDays}일 연속 복약 중",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.StreakBadgeInk,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clearAndSetSemantics {
                                    contentDescription = "${state.streakDays}일 연속 복약 중"
                                },
                            )
                        }
                    }
                }
            },
        ) { topBarPadding ->
            // Scrollable body: Top Weekly Calendar -> Empty Card (with scan + quick-add CTA) OR Dose Cards Pager
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(top = topBarPadding + 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Date-synced weekly calendar card (Sunday–Saturday) linked to dose pager & Monthly Calendar
                WeeklyCalendarCard(
                    monthLabel = state.calendarMonthLabel,
                    days = state.weeklyDays,
                    daysByPage = state.weeklyDaysByPage,
                    todayEpochDay = state.todayEpochDay,
                    selectedEpochDay = state.selectedEpochDay,
                    notice = state.calendarNotice,
                    onSelectDay = { epochDay -> onIntent(HomeIntent.SelectCalendarDay(epochDay)) },
                    onSwipeWeek = { weekStart -> onIntent(HomeIntent.SwipeCalendarWeek(weekStart)) },
                    onOpenMonthlyCalendar = { onIntent(HomeIntent.OpenMonthlyCalendar) },
                    onDismissNotice = { onIntent(HomeIntent.DismissCalendarNotice) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                )

                val durBanner = state.durBanner
                if (durBanner != null) {
                    val isDanger = durBanner.severity == DurSignal.DANGER
                    val bg = if (isDanger) YakColors.DangerRedTint else YakColors.WarnYellowTint
                    val ink = if (isDanger) YakColors.OnDangerRedTint else YakColors.OnWarnYellowTint
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(bg)
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "약봉투 상세에서 확인",
                            ) {
                                onIntent(HomeIntent.OpenBagDetail(durBanner.targetBag))
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .testTag(YakTestTags.HOME_DUR_BANNER),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            YakDurSignalIconBadge(
                                severity = durBanner.severity,
                                size = 24.dp,
                            )
                            Text(
                                text = durBanner.title,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = ink,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "확인 ›",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = ink,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                    }
                }

                if (state.isEmpty) {
                    val hasPrnMedications = state.activeMedications.isNotEmpty()
                    YakEmptyStateCard(
                        title = if (hasPrnMedications) "예정된 복약 알림이 없어요" else "아직 등록된 약이 없어요",
                        subtitle = if (hasPrnMedications) {
                            "등록한 필요시 복용 상비약 ${state.activeMedications.size}종은\n'내 약봉투' 탭에서 관리하고 있어요"
                        } else {
                            "약봉투를 촬영하면 성분 충돌 검사와\n복약 알림을 바로 시작할 수 있어요"
                        },
                        primaryAction = YakEmptyCardAction(
                            label = "약봉투 촬영하기",
                            onClick = { onIntent(HomeIntent.OpenCamera) },
                            testTag = YakTestTags.HOME_SCAN_BTN,
                            showCameraIcon = true,
                        ),
                        secondaryAction = YakEmptyCardAction(
                            label = "+ 약 추가하기",
                            onClick = { onIntent(HomeIntent.OpenQuickAdd) },
                            testTag = YakTestTags.HOME_ADD_SUPPLEMENT_BTN,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                    )
                } else {
                    DoseCardsPager(
                        cards = state.doseCards,
                        defaultCardIndex = state.defaultCardIndex,
                        focusTargetCardId = state.focusTargetCardId,
                        focusRequestSeq = state.focusRequestSeq,
                        hasMoreOlder = state.hasMoreOlder,
                        hasMoreNewer = state.hasMoreNewer,
                        isLoadingOlder = state.isLoadingOlder,
                        isLoadingNewer = state.isLoadingNewer,
                        isSubmittingDose = state.submissionState is DoseSubmissionState.Submitting,
                        doseActionNotice = state.doseActionNotice,
                        onTakeCard = { cardId -> onIntent(HomeIntent.TakeDoseCard(cardId)) },
                        onUndoCard = { cardId -> onIntent(HomeIntent.UndoDoseCard(cardId)) },
                        onOpenBagDetail = { target -> onIntent(HomeIntent.OpenBagDetail(target)) },
                        expandedCardIds = state.expandedCardIds,
                        expandedBagGroupIdsByCard = state.expandedBagGroupIdsByCard,
                        onToggleCardExpanded = { cardId -> onIntent(HomeIntent.ToggleCardDrugsExpanded(cardId)) },
                        onToggleBagGroupExpanded = { cardId, groupId ->
                            onIntent(HomeIntent.ToggleBagGroupExpanded(cardId, groupId))
                        },
                        onCardSettled = { cardId -> onIntent(HomeIntent.OnPagerCardVisible(cardId)) },
                        onLoadOlder = { onIntent(HomeIntent.LoadOlderPage) },
                        onLoadNewer = { onIntent(HomeIntent.LoadNewerPage) },
                    )
                }
            }
        }

        // Custom Native Advanced Ad Slot (Home/MyBags/MonthlyCalendar only — omitted on Camera, DUR Result & Bag Detail)
        if (bannerSlot != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(YakColors.CanvasBg)
                    .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                bannerSlot(Modifier.fillMaxWidth())
            }
        }

        // BottomNavBar (3 tabs: 홈·알리미 / 약봉투 찍기 / 내 약봉투)
        YakBottomNavBar(
            selectedTab = YakMainTab.HOME,
            onSelectTab = { tab ->
                when (tab) {
                    YakMainTab.HOME -> Unit
                    YakMainTab.CAMERA -> onIntent(HomeIntent.OpenCamera)
                    YakMainTab.MY_BAGS -> onIntent(HomeIntent.OpenMyBags)
                }
            },
        )
    }
}

@Composable
private fun DoseCardsPager(
    cards: List<HomeDoseCard>,
    defaultCardIndex: Int,
    focusTargetCardId: DoseCardId?,
    focusRequestSeq: Long,
    hasMoreOlder: Boolean,
    hasMoreNewer: Boolean,
    isLoadingOlder: Boolean,
    isLoadingNewer: Boolean,
    isSubmittingDose: Boolean,
    doseActionNotice: DoseActionNotice,
    onTakeCard: (DoseCardId) -> Unit,
    onUndoCard: (DoseCardId) -> Unit,
    onOpenBagDetail: (BagDetailTarget) -> Unit,
    expandedCardIds: Set<DoseCardId>,
    expandedBagGroupIdsByCard: Map<DoseCardId, Set<String>>,
    onToggleCardExpanded: (DoseCardId) -> Unit,
    onToggleBagGroupExpanded: (DoseCardId, String) -> Unit,
    onCardSettled: (DoseCardId) -> Unit,
    onLoadOlder: () -> Unit,
    onLoadNewer: () -> Unit,
) {
    val safeInitial = defaultCardIndex.coerceIn(0, (cards.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { cards.size })
    var isProgrammaticScroll by remember { mutableStateOf(false) }

    val currentHasMoreOlder by rememberUpdatedState(hasMoreOlder)
    val currentHasMoreNewer by rememberUpdatedState(hasMoreNewer)
    val currentIsLoadingOlder by rememberUpdatedState(isLoadingOlder)
    val currentIsLoadingNewer by rememberUpdatedState(isLoadingNewer)
    val currentOnLoadOlder by rememberUpdatedState(onLoadOlder)
    val currentOnLoadNewer by rememberUpdatedState(onLoadNewer)
    val currentCards by rememberUpdatedState(cards)
    val currentOnCardSettled by rememberUpdatedState(onCardSettled)

    // Snap when focusTargetCardId or explicit focusRequestSeq changes (initial load, ACTIVE advancing, or calendar day tap).
    // After animation finishes or is interrupted by user touch, reconcile with the actual settled card.
    LaunchedEffect(focusTargetCardId, focusRequestSeq) {
        val targetId = focusTargetCardId ?: return@LaunchedEffect
        val targetIdx = currentCards.indexOfFirst { it.id == targetId }
        if (targetIdx >= 0 && pagerState.currentPage != targetIdx) {
            isProgrammaticScroll = true
            try {
                pagerState.animateScrollToPage(targetIdx)
            } finally {
                isProgrammaticScroll = false
                currentCards.getOrNull(pagerState.settledPage)?.let { settledCard ->
                    if (settledCard.id != targetId) {
                        currentOnCardSettled(settledCard.id)
                    }
                }
            }
        }
    }

    // Sync settled pager card back to weekly calendar by card ID (handles prepend & window shrink cleanly)
    LaunchedEffect(pagerState) {
        snapshotFlow {
            val settled = pagerState.settledPage
            settled to currentCards.getOrNull(settled)?.id
        }
            .distinctUntilChanged()
            .drop(1)
            .collect { (_, cardId) ->
                if (!isProgrammaticScroll && cardId != null) {
                    currentOnCardSettled(cardId)
                }
            }
    }

    // Bidirectional 20-card prefetch when nearing either end of the loaded window
    LaunchedEffect(pagerState, focusTargetCardId) {
        snapshotFlow { pagerState.currentPage to pagerState.pageCount }
            .distinctUntilChanged()
            .collect { (page, count) ->
                if (count == 0) return@collect
                if (currentHasMoreOlder && !currentIsLoadingOlder && page <= TIMELINE_PREFETCH_THRESHOLD) {
                    currentOnLoadOlder()
                }
                if (currentHasMoreNewer && !currentIsLoadingNewer && page >= count - 1 - TIMELINE_PREFETCH_THRESHOLD) {
                    currentOnLoadNewer()
                }
            }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 20.dp),
            pageSpacing = 12.dp,
            verticalAlignment = Alignment.Top,
            key = { index -> cards.getOrNull(index)?.id?.value ?: "idx-$index" },
            modifier = Modifier.fillMaxWidth(),
        ) { page ->
            val card = cards.getOrNull(page) ?: return@HorizontalPager
            val cardNotice = when (doseActionNotice) {
                DoseActionNotice.None -> null
                is DoseActionNotice.ShiftedNextAlarm ->
                    doseActionNotice.message.takeIf { card.status == DoseCardStatus.ACTIVE }
                is DoseActionNotice.DoseUndone ->
                    doseActionNotice.message.takeIf { card.id == doseActionNotice.cardId && card.status != DoseCardStatus.PAST }
            }
            val isCurrentSettledPage = page == pagerState.settledPage
            DoseSchedulePagerCard(
                card = card,
                isDrugsExpanded = isCurrentSettledPage && (card.id in expandedCardIds),
                expandedBagGroupIds = if (isCurrentSettledPage && card.isMultiBagSlot) {
                    expandedBagGroupIdsByCard[card.id].orEmpty()
                } else {
                    emptySet()
                },
                isSubmittingDose = isSubmittingDose,
                actionNotice = cardNotice,
                onTakeClick = { onTakeCard(card.id) },
                onUndoClick = { onUndoCard(card.id) },
                onOpenBagDetail = onOpenBagDetail,
                onToggleCardExpanded = { onToggleCardExpanded(card.id) },
                onToggleBagGroupExpanded = { groupId -> onToggleBagGroupExpanded(card.id, groupId) },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (isLoadingOlder || isLoadingNewer) {
            Text(
                text = if (isLoadingOlder) "이전 복약 기록 불러오는 중..." else "다음 복약 일정 불러오는 중...",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
private fun DoseSchedulePagerCard(
    card: HomeDoseCard,
    isDrugsExpanded: Boolean,
    expandedBagGroupIds: Set<String>,
    isSubmittingDose: Boolean,
    actionNotice: String?,
    onTakeClick: () -> Unit,
    onUndoClick: () -> Unit,
    onOpenBagDetail: (BagDetailTarget) -> Unit,
    onToggleCardExpanded: () -> Unit,
    onToggleBagGroupExpanded: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isPast = card.status == DoseCardStatus.PAST
    val isActiveActionable = card.status == DoseCardStatus.ACTIVE && card.remainingDoses > 0

    // Left (past) card uses dimmed gray surface with WCAG AA readable text (no double alpha dimming);
    // Center (active) and Right (upcoming) cards share crisp active styling.
    val cardSurface = if (isPast) YakColors.PastCardSurface else YakColors.CardWhite
    val titleColor = if (isPast) YakColors.TextSecondary else YakColors.TextPrimary
    val subColor = YakColors.TextSecondary
    val rowBg = if (isPast) YakColors.PastIconBoxBg else YakColors.CardInnerRowBg
    val iconBoxBg = if (isPast) YakColors.CardWhite else YakColors.SafeGreenTintSoft
    val drugTextColor = if (isPast) YakColors.TextSecondary else YakColors.TextPrimary
    val hiddenCount = hiddenDrugCountForHomeCard(card.drugs.size)
    val visibleDrugs = remember(card.drugs, isDrugsExpanded) {
        visibleDrugsForHomeCard(card.drugs, isDrugsExpanded)
    }
    val hasDistinctDrugTargets = remember(card.drugs, card.bagDetailTarget) {
        card.drugs.any { it.bagDetailTarget != null && it.bagDetailTarget != card.bagDetailTarget }
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(cardSurface)
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
            .testTag("${YakTestTags.HOME_DOSE_CARD_PREFIX}${card.id}")
            .then(
                if (!card.isMultiBagSlot && card.bagDetailTarget != null) {
                    Modifier.clickable(
                        role = Role.Button,
                        onClickLabel = "약봉투 상세 보기",
                    ) {
                        onOpenBagDetail(card.bagDetailTarget)
                    }
                } else {
                    Modifier
                },
            )
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Header
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (card.bagTitle.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (isPast) YakColors.PastIconBoxBg else YakColors.SafeGreenTint)
                            .semantics(mergeDescendants = true) {
                                contentDescription = "약봉투: ${card.bagTitle}"
                            }
                            .testTag("${YakTestTags.HOME_DOSE_BAG_TITLE_PREFIX}${card.id}")
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = card.bagTitle,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isPast) YakColors.TextSecondary else YakColors.OnSafeGreenTint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (card.isMultiBagSlot) {
                        Box(
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (isPast) YakColors.PastIconBoxBg else YakColors.SoftSurfaceChip)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = "${card.bagGroups.size}개 봉투",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.TextSecondary,
                            )
                        }
                    } else if (card.bagDetailTarget != null) {
                        Text(
                            text = "상세 ›",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isPast) YakColors.TextSecondary else YakColors.TextMuted,
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .clearAndSetSemantics {},
                        )
                    }
                }
            }
            Text(
                text = card.title.removeSuffix(" ✓"),
                fontSize = 21.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 1.32.em,
                letterSpacing = (-0.4).sp,
                color = titleColor,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = card.subtitle,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 1.42.em,
                color = subColor,
                modifier = if (card.status == DoseCardStatus.ACTIVE) {
                    Modifier
                        .semantics(mergeDescendants = true) {}
                        .testTag(YakTestTags.HOME_REMAINING_TEXT)
                } else {
                    Modifier
                },
            )
        }

        // 2. Primary CTA above drug list so thumb position never shifts regardless of drug count
        if (isActiveActionable) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) { detectTapGestures {} },
            ) {
                Button(
                    onClick = onTakeClick,
                    enabled = !isSubmittingDose,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag(YakTestTags.HOME_TAKE_NOW_BTN),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    elevation = ButtonDefaults.elevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = YakColors.SafeGreenDark,
                        contentColor = Color.White,
                    ),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        YakCheckBadgeIcon(
                            size = 20.dp,
                            containerColor = Color.White.copy(alpha = 0.22f),
                            checkmarkColor = Color.White,
                            strokeWidth = 1.9.dp,
                        )
                        Text(
                            text = card.ctaLabel.removeSuffix(" ✓"),
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 1.32.em,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else if (isPast) {
            val undoBorderColor = if (LocalYakColors.current.isDark) {
                YakColors.OnSafeGreenTint.copy(alpha = 0.45f)
            } else {
                YakColors.SafeGreen.copy(alpha = 0.40f)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) { detectTapGestures {} },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .alpha(if (!isSubmittingDose) 1f else 0.45f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(YakColors.CardWhite)
                        .border(1.dp, undoBorderColor, RoundedCornerShape(14.dp))
                        .clickable(
                            enabled = !isSubmittingDose,
                            role = Role.Button,
                            onClickLabel = "복용 완료 취소",
                            onClick = onUndoClick,
                        )
                        .testTag("${YakTestTags.HOME_UNDO_DOSE_BTN_PREFIX}${card.id}")
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        YakCheckBadgeIcon(
                            size = 20.dp,
                            containerColor = YakColors.SafeGreenTint,
                            checkmarkColor = YakColors.OnSafeGreenTint,
                            strokeWidth = 1.9.dp,
                        )
                        Text(
                            text = card.ctaLabel.removeSuffix(" ✓"),
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.OnSafeGreenTint,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(YakColors.SoftSurfaceChip)
                    .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = card.ctaLabel,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.TextSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        }

        actionNotice?.let { notice ->
            Text(
                text = notice,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 1.4.em,
                color = YakColors.OnSafeGreenTint,
                modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            )
        }

        // 3. Divider + Multi-bag Summary Rows (Option 2) or Compact Drug List
        if (card.isMultiBagSlot) {
            val hiddenBagCount = hiddenDrugCountForHomeCard(card.bagGroups.size)
            val visibleBagGroups = remember(card.bagGroups, isDrugsExpanded) {
                visibleCollapsedItems(card.bagGroups, isDrugsExpanded, HOME_COLLAPSED_DRUG_LIMIT)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(YakColors.DividerSubtle),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (hiddenBagCount > 0) Modifier.animateContentSize() else Modifier),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                visibleBagGroups.forEachIndexed { groupIdx, group ->
                    val isBagExpanded = group.id in expandedBagGroupIds
                    val showSummaryLine = group.drugs.size > 1 ||
                        (group.summaryLine.isNotBlank() && group.summaryLine != group.title)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(rowBg)
                            .border(1.dp, YakColors.DividerSubtle, RoundedCornerShape(12.dp))
                            .animateContentSize(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("${YakTestTags.HOME_DOSE_BAG_GROUP_PREFIX}${card.id}_$groupIdx")
                                .let { base ->
                                    if (group.bagDetailTarget != null) {
                                        base.clickable(
                                            role = Role.Button,
                                            onClickLabel = "${group.title} 상세 보기",
                                        ) {
                                            onOpenBagDetail(group.bagDetailTarget)
                                        }
                                    } else {
                                        base.semantics(mergeDescendants = true) {}
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PillThumbnail(
                                imageUrl = group.primaryThumbnailUrl,
                                contentDescription = group.title,
                                drugName = group.drugs.firstOrNull()?.name ?: group.title,
                                containerColor = iconBoxBg,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clearAndSetSemantics {},
                                cornerRadius = 8.dp,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = group.title,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    lineHeight = 1.32.em,
                                    color = drugTextColor,
                                    maxLines = if (showSummaryLine) 1 else 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (showSummaryLine) {
                                    Text(
                                        text = group.summaryLine,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = subColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (group.bagDetailTarget != null) {
                                Text(
                                    text = "상세 ›",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isPast) YakColors.TextSecondary else YakColors.TextMuted,
                                    modifier = Modifier.clearAndSetSemantics {},
                                )
                            }
                        }

                        if (group.drugs.size > 1) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(YakColors.DividerSubtle),
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("${YakTestTags.HOME_EXPAND_BAG_GROUP_BTN_PREFIX}${card.id}_$groupIdx")
                                    .clickable(role = Role.Button) {
                                        onToggleBagGroupExpanded(group.id)
                                    }
                                    .clearAndSetSemantics {
                                        role = Role.Button
                                        stateDescription = if (isBagExpanded) "펼쳐짐" else "접힘"
                                        contentDescription = if (isBagExpanded) {
                                            "${group.title} 약 목록 접기"
                                        } else {
                                            "${group.title} ${group.drugs.size}종 모두 보기"
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                Text(
                                    text = if (isBagExpanded) "약 목록 접기 ▴" else "${group.drugs.size}종 모두 보기 ▾",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isPast) YakColors.TextSecondary else YakColors.OnSafeGreenTint,
                                )
                            }
                            if (isBagExpanded) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 14.dp, end = 12.dp, top = 2.dp, bottom = 12.dp),
                                ) {
                                    group.drugs.forEach { drug ->
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(if (isPast) YakColors.TextMuted else YakColors.SafeGreen),
                                            )
                                            Text(
                                                text = drug.name,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                lineHeight = 1.35.em,
                                                color = drugTextColor,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (hiddenBagCount > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isPast) YakColors.PastIconBoxBg else YakColors.SafeGreenTint)
                            .testTag("${YakTestTags.HOME_EXPAND_DRUGS_BTN_PREFIX}${card.id}")
                            .clickable(role = Role.Button, onClick = onToggleCardExpanded)
                            .clearAndSetSemantics {
                                role = Role.Button
                                stateDescription = if (isDrugsExpanded) "펼쳐짐" else "접힘"
                                contentDescription = if (isDrugsExpanded) {
                                    "약봉투 목록 접기"
                                } else {
                                    "약봉투 ${hiddenBagCount}개 더 보기"
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (isDrugsExpanded) "접기 ▴" else "+ ${hiddenBagCount}개 더 보기 ▾",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isPast) YakColors.TextSecondary else YakColors.OnSafeGreenTint,
                        )
                    }
                }
            }
        } else if (card.drugs.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(YakColors.DividerSubtle),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (hiddenCount > 0) Modifier.animateContentSize() else Modifier),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (hiddenCount > 0) {
                    Text(
                        text = "이번에 드실 약 ${card.drugs.size}종",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = YakColors.TextSecondary,
                    )
                }

                visibleDrugs.forEachIndexed { drugIdx, drug ->
                    val rowTarget = drug.bagDetailTarget
                    val rowModifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(rowBg)
                        .border(1.dp, YakColors.DividerSubtle, RoundedCornerShape(12.dp))
                        .testTag("${YakTestTags.HOME_DOSE_DRUG_ROW_PREFIX}${card.id}_$drugIdx")
                        .let { base ->
                            if (hasDistinctDrugTargets && rowTarget != null) {
                                base.clickable(role = Role.Button) { onOpenBagDetail(rowTarget) }
                            } else {
                                base.semantics(mergeDescendants = true) {}
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                    Row(
                        modifier = rowModifier,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PillThumbnail(
                            imageUrl = drug.pillImageUrl,
                            contentDescription = drug.name,
                            drugName = drug.name,
                            containerColor = iconBoxBg,
                            modifier = Modifier
                                .size(36.dp)
                                .clearAndSetSemantics {},
                            cornerRadius = 8.dp,
                        )
                        Text(
                            text = drug.name,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 1.35.em,
                            color = drugTextColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (hiddenCount > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isPast) YakColors.PastIconBoxBg else YakColors.SafeGreenTint)
                            .testTag("${YakTestTags.HOME_EXPAND_DRUGS_BTN_PREFIX}${card.id}")
                            .clickable(role = Role.Button, onClick = onToggleCardExpanded)
                            .clearAndSetSemantics {
                                role = Role.Button
                                stateDescription = if (isDrugsExpanded) "펼쳐짐" else "접힘"
                                contentDescription = if (isDrugsExpanded) {
                                    "약 목록 접기"
                                } else {
                                    "약 ${hiddenCount}종 더 보기"
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (isDrugsExpanded) "접기 ▴" else "+ ${hiddenCount}종 더 보기 ▾",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isPast) YakColors.TextSecondary else YakColors.OnSafeGreenTint,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WeeklyCalendarCard(
    monthLabel: String,
    days: List<CalendarDaySummary>,
    daysByPage: Map<Int, List<CalendarDaySummary>>,
    todayEpochDay: EpochDay?,
    selectedEpochDay: EpochDay?,
    notice: String?,
    onSelectDay: (EpochDay) -> Unit,
    onSwipeWeek: (EpochDay) -> Unit,
    onOpenMonthlyCalendar: () -> Unit,
    onDismissNotice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val anchorDay = selectedEpochDay ?: days.firstOrNull()?.epochDay ?: todayEpochDay
    val targetWeekPage = anchorDay?.let(::epochDayToWeekPageIndex)
    val pagerState = rememberSyncedCalendarPagerState(
        targetPage = targetWeekPage ?: 0,
        pageCount = WEEKLY_PAGER_TOTAL_WEEKS,
        onUserSettledPage = { settled ->
            if (targetWeekPage != null) {
                onSwipeWeek(weekPageIndexToSundayEpochDay(settled))
            }
        },
    )

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(YakColors.CardWhite)
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = monthLabel.ifBlank { "이번 주 복약" },
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                color = YakColors.TextPrimary,
            )
            val monthlyCalendarInteractionSource = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(YakTestTags.HOME_OPEN_MONTHLY_CALENDAR_BTN)
                    .clickable(
                        interactionSource = monthlyCalendarInteractionSource,
                        indication = null,
                        role = Role.Button,
                        onClickLabel = "월간 캘린더 열기",
                        onClick = onOpenMonthlyCalendar,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(YakColors.SafeGreenTint)
                        .indication(
                            interactionSource = monthlyCalendarInteractionSource,
                            indication = LocalIndication.current,
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "월간 캘린더 ›",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = YakColors.OnSafeGreenTint,
                    )
                }
            }
        }

        if (anchorDay != null) {
            HorizontalPager(
                state = pagerState,
                pageSpacing = 8.dp,
                key = { it },
                modifier = Modifier.fillMaxWidth(),
            ) { page ->
                val fallbackDays = remember(page, todayEpochDay) {
                    buildSkeletonWeekDays(page = page, todayEpochDay = todayEpochDay)
                }
                val pageDays = daysByPage[page]
                    ?: if (page == targetWeekPage && days.isNotEmpty()) days else fallbackDays

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    pageDays.forEach { day ->
                        WeeklyDayCell(
                            day = day,
                            isSelected = day.epochDay == selectedEpochDay,
                            onSelectDay = onSelectDay,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        notice?.let { message ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(YakColors.SoftSurfaceChip)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "안내 닫기",
                        onClick = onDismissNotice,
                    )
                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                    .testTag(YakTestTags.HOME_CALENDAR_NOTICE)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = message,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = YakColors.TextSecondary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "확인",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.TextPrimary,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }
}

private fun buildSkeletonWeekDays(
    page: Int,
    todayEpochDay: EpochDay?,
): List<CalendarDaySummary> {
    val sunday = weekPageIndexToSundayEpochDay(page)
    return (0L until DAYS_IN_WEEK).map { offset ->
        val day = sunday + offset
        CalendarDaySummary(
            epochDay = day,
            date = epochDayToCivilDate(day.value),
            weekdaySunday0 = offset.toInt(),
            status = CalendarDayStatus.NoSchedule,
            takenCount = 0,
            totalCount = 0,
            isToday = day == todayEpochDay,
        )
    }
}

@Composable
private fun WeeklyDayCell(
    day: CalendarDaySummary,
    isSelected: Boolean,
    onSelectDay: (EpochDay) -> Unit,
    modifier: Modifier = Modifier,
) {
    val weekdayColor = calendarWeekdayColor(day.weekdaySunday0, defaultColor = YakColors.TextSecondary)
    val statusLabel = calendarStatusLabel(day.status)
    Column(
        modifier = modifier
            .heightIn(min = 68.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (isSelected) YakColors.SafeGreenTint else Color.Transparent)
            .then(
                if (isSelected) {
                    Modifier.border(1.5.dp, YakColors.SafeGreen, RoundedCornerShape(12.dp))
                } else {
                    Modifier
                },
            )
            .clickable(
                role = Role.Button,
                onClickLabel = "${day.date.month}월 ${day.date.day}일 선택",
            ) { onSelectDay(day.epochDay) }
            .semantics(mergeDescendants = true) {
                selected = isSelected
                contentDescription = buildString {
                    append("${day.date.month}월 ${day.date.day}일 ")
                    append(KOREAN_WEEKDAYS[day.weekdaySunday0])
                    append("요일")
                    if (day.isToday) append(", 오늘")
                    append(", $statusLabel")
                }
            }
            .testTag("${YakTestTags.HOME_WEEKLY_DAY_PREFIX}${day.epochDay}")
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Text(
            text = KOREAN_WEEKDAYS[day.weekdaySunday0],
            fontSize = 11.sp,
            fontWeight = if (day.isToday || isSelected) FontWeight.Bold else FontWeight.Medium,
            color = if (day.isToday) YakColors.OnSafeGreenTint else weekdayColor,
            maxLines = 1,
            softWrap = false,
        )
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = 26.dp, minHeight = 26.dp)
                .then(
                    if (day.isToday && !isSelected) {
                        Modifier
                            .clip(CircleShape)
                            .border(1.5.dp, YakColors.SafeGreen, CircleShape)
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = day.date.day.toString(),
                fontSize = 13.5.sp,
                fontWeight = if (isSelected || day.isToday) FontWeight.ExtraBold else FontWeight.Bold,
                color = if (isSelected) {
                    YakColors.OnSafeGreenTint
                } else {
                    calendarWeekdayColor(day.weekdaySunday0, defaultColor = YakColors.TextPrimary)
                },
                maxLines = 1,
                softWrap = false,
            )
        }
        WeeklyCalendarStatusIndicator(status = day.status)
    }
}

@Composable
private fun WeeklyCalendarStatusIndicator(status: CalendarDayStatus) {
    Box(
        modifier = Modifier.size(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (status) {
            CalendarDayStatus.AllTaken -> {
                YakCheckBadgeIcon(
                    size = 16.dp,
                    containerColor = YakColors.SafeGreen,
                    checkmarkColor = Color.White,
                    strokeWidth = 1.7.dp,
                )
            }
            CalendarDayStatus.Partial -> {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(YakColors.WarnYellow),
                )
            }
            CalendarDayStatus.Missed -> {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(YakColors.CalendarSundayRed),
                )
            }
            CalendarDayStatus.Upcoming -> {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(YakColors.TextMuted.copy(alpha = 0.65f)),
                )
            }
            CalendarDayStatus.NoSchedule -> Unit
        }
    }
}

internal fun calendarStatusLabel(status: CalendarDayStatus): String = when (status) {
    CalendarDayStatus.AllTaken -> "모두 복용"
    CalendarDayStatus.Partial -> "일부 복용"
    CalendarDayStatus.Missed -> "미복용"
    CalendarDayStatus.Upcoming -> "복용 예정"
    CalendarDayStatus.NoSchedule -> "일정 없음"
}

@Composable
internal fun calendarWeekdayColor(weekdaySunday0: Int, defaultColor: Color): Color = when (weekdaySunday0) {
    0 -> YakColors.CalendarSundayRed
    6 -> YakColors.CalendarSaturdayBlue
    else -> defaultColor
}
