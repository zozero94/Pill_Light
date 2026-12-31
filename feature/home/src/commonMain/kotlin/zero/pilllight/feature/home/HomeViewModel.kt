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
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.CalendarDayStatus
import zero.pilllight.core.model.CalendarDaySummary
import zero.pilllight.core.model.DoseScheduleStatus
import zero.pilllight.core.model.DoseTimelineSlot
import zero.pilllight.core.model.DurAlertType
import zero.pilllight.core.model.DurSignal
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
import zero.pilllight.domain.usecase.formatCombinedBagTitle
import zero.pilllight.domain.usecase.DoseScheduleCalculator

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
