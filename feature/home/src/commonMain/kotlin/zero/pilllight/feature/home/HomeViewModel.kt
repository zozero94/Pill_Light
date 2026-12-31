package zero.pilllight.feature.home

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.CalendarDayStatus
import zero.pilllight.core.model.CalendarDaySummary
import zero.pilllight.core.model.DoseTimelineSlot
import zero.pilllight.core.model.EpochDay
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.dayOfWeekSunday0
import zero.pilllight.core.model.epochDayToCivilDate
import zero.pilllight.core.model.formatMonthDayShortKorean
import zero.pilllight.core.mvi.ClockProvider
import zero.pilllight.core.mvi.MviViewModel
import zero.pilllight.domain.repository.AlarmScheduler
import zero.pilllight.domain.repository.MedicationRepository
import zero.pilllight.domain.usecase.CalendarStatsCalculator
import zero.pilllight.domain.usecase.CompleteAlarmSlotUseCase
import zero.pilllight.domain.usecase.EvaluateDurSignalUseCase
import zero.pilllight.domain.usecase.ResyncUpcomingAlarmsUseCase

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
    private val doseCardBuilder = HomeDoseCardBuilder(clockProvider, calendarDispatcher, evaluateDurSignalUseCase)
    private val calendarWeekLoader = HomeCalendarWeekLoader(medicationRepository, clockProvider, calendarDispatcher)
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
        val (todayEpochDay, todayStart) = calendarWeekLoader.currentDayAnchor()
        loadedSlots = window.slots
        val cards = doseCardBuilder.buildCardsFromSlots(
            slots = loadedSlots,
            activeMedications = list,
            globalFirstPendingMinute = firstPending,
            todayEpochDay = todayEpochDay,
            todayStart = todayStart,
        )
        val preservedIdx = preservedFocusMinute
            ?.let { target -> cards.indexOfFirst { it.scheduledAt == target } }
            ?.takeIf { it >= 0 }
        val defaultIdx = preservedIdx ?: doseCardBuilder.resolveDefaultCardIndex(cards, todayEpochDay)
        val focusId = cards.getOrNull(defaultIdx)?.id
        val selectedDay = if (preservedIdx != null) {
            cards.getOrNull(defaultIdx)?.localEpochDay ?: todayEpochDay
        } else {
            todayEpochDay
        }
        val (weekDays, weekDaysByPage) = calendarWeekLoader.loadWeeklyWindowSummaries(selectedDay, todayEpochDay, todayStart)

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
        val durBanner = doseCardBuilder.computeHomeDurBanner(list)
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

    private fun handleSwipeCalendarWeek(anchorEpochDay: EpochDay) {
        val sunday = sundayOfWeek(anchorEpochDay)
        val weekEnd = sunday + (DAYS_IN_WEEK - 1L)
        if (weekEnd < WEEKLY_PAGER_MIN_DAY || sunday > WEEKLY_PAGER_MAX_DAY) return
        val currentSelected = currentState.selectedEpochDay
        if (currentSelected != null && currentSelected in sunday..weekEnd) return

        val (todayEpochDay, todayStart) = calendarWeekLoader.currentDayAnchor()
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

        val (todayEpochDay, todayStart) = calendarWeekLoader.currentDayAnchor()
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
            val cards = doseCardBuilder.buildCardsFromSlots(
                slots = loadedSlots,
                activeMedications = currentState.activeMedications,
                globalFirstPendingMinute = firstPending,
                todayEpochDay = todayEpochDay,
                todayStart = todayStart,
            )
            val targetCard = cards.firstOrNull { it.localEpochDay == epochDay && it.status == DoseCardStatus.ACTIVE }
                ?: cards.firstOrNull { it.localEpochDay == epochDay }
            val defaultIdx = doseCardBuilder.resolveDefaultCardIndex(cards, todayEpochDay)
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
            val (todayEpochDay, todayStart) = calendarWeekLoader.currentDayAnchor()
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
            val (updatedWeek, updatedByPage) = calendarWeekLoader.loadWeeklyWindowSummaries(anchorEpochDay, todayEpochDay, todayStart)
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
                val merged = doseCardBuilder.mergeSlotsChronologically(olderWindow.slots, loadedSlots)
                loadedSlots = merged
                val (todayEpochDay, todayStart) = calendarWeekLoader.currentDayAnchor()
                val cards = doseCardBuilder.buildCardsFromSlots(
                    slots = merged,
                    activeMedications = currentState.activeMedications,
                    globalFirstPendingMinute = globalFirstPendingMinute,
                    todayEpochDay = todayEpochDay,
                    todayStart = todayStart,
                )
                val defaultIdx = doseCardBuilder.resolveDefaultCardIndex(cards, todayEpochDay)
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
                val merged = doseCardBuilder.mergeSlotsChronologically(loadedSlots, newerWindow.slots)
                loadedSlots = merged
                val (todayEpochDay, todayStart) = calendarWeekLoader.currentDayAnchor()
                val cards = doseCardBuilder.buildCardsFromSlots(
                    slots = merged,
                    activeMedications = currentState.activeMedications,
                    globalFirstPendingMinute = globalFirstPendingMinute,
                    todayEpochDay = todayEpochDay,
                    todayStart = todayStart,
                )
                val defaultIdx = doseCardBuilder.resolveDefaultCardIndex(cards, todayEpochDay)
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
}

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
