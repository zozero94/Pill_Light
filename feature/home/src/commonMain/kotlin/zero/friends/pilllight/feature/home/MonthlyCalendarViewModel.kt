package zero.friends.pilllight.feature.home

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.CalendarDaySummary
import zero.friends.pilllight.core.model.DoseScheduleRecord
import zero.friends.pilllight.core.model.DoseScheduleStatus
import zero.friends.pilllight.core.model.EpochDay
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.MonthlyCalendarLaunch
import zero.friends.pilllight.core.model.MonthlyCalendarStats
import zero.friends.pilllight.core.model.civilDateToEpochDay
import zero.friends.pilllight.core.model.epochDayToCivilDate
import zero.friends.pilllight.core.model.formatKoreanClockMinute
import zero.friends.pilllight.core.mvi.ClockProvider
import zero.friends.pilllight.core.mvi.MviViewModel
import zero.friends.pilllight.domain.repository.MedicationRepository
import zero.friends.pilllight.domain.usecase.CalendarStatsCalculator
import zero.friends.pilllight.domain.usecase.formatCombinedBagTitle

private data class YearMonth(val year: Int, val month: Int)
private data class CalendarSelection(val yearMonth: YearMonth, val selectedDay: EpochDay)

class MonthlyCalendarViewModel(
    launch: MonthlyCalendarLaunch = MonthlyCalendarLaunch(),
    private val medicationRepository: MedicationRepository,
    private val clockProvider: ClockProvider,
    private val calendarDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : MviViewModel<MonthlyCalendarUiState, MonthlyCalendarIntent, MonthlyCalendarEffect>(
    initialState = run {
        val (todayDay, _) = CalendarStatsCalculator.computeDayAnchor(
            now = clockProvider.nowEpochMinutes(),
            localHourMinute = clockProvider.currentHourMinute(),
        )
        val anchorDay = launch.initialEpochDay ?: todayDay
        val rawDate = epochDayToCivilDate(anchorDay.value)
        val clampedYear = rawDate.year.coerceIn(CALENDAR_MIN_YEAR, CALENDAR_MAX_YEAR)
        val clampedDay = if (clampedYear == rawDate.year) {
            anchorDay
        } else {
            EpochDay(civilDateToEpochDay(clampedYear, rawDate.month, 1))
        }
        val clampedDate = epochDayToCivilDate(clampedDay.value)
        MonthlyCalendarUiState(
            displayedYear = clampedDate.year,
            displayedMonth = clampedDate.month,
            todayEpochDay = todayDay,
            selectedEpochDay = clampedDay,
        )
    },
) {
    private val selectionFlow = MutableStateFlow(
        CalendarSelection(
            yearMonth = YearMonth(currentState.displayedYear, currentState.displayedMonth),
            selectedDay = currentState.selectedEpochDay ?: EpochDay(civilDateToEpochDay(2026, 1, 1)),
        ),
    )

    private var cachedWindowKey: Triple<Long, EpochDay, YearMonth>? = null
    private var cachedMonthRecords: List<DoseScheduleRecord> = emptyList()
    private var cachedMonthDays: List<CalendarDaySummary> = emptyList()
    private var cachedMonthDaysByPage: Map<Int, List<CalendarDaySummary>> = emptyMap()

    private var cachedStreakKey: Pair<Long, EpochDay>? = null
    private var cachedStreakRecords: List<DoseScheduleRecord> = emptyList()
    private var cachedStatsKey: Triple<Long, EpochDay, YearMonth>? = null
    private var cachedStats: MonthlyCalendarStats? = null

    init {
        viewModelScope.launch {
            combine(
                medicationRepository.observeActiveMedications(),
                medicationRepository.observeTimelineChanges(),
                selectionFlow,
            ) { medications, timelineVersion, selection ->
                Triple(medications, timelineVersion, selection)
            }.collectLatest { (medications, timelineVersion, selection) ->
                rebuildCalendar(medications, timelineVersion, selection)
            }
        }
    }

    override fun onIntent(intent: MonthlyCalendarIntent) {
        when (intent) {
            MonthlyCalendarIntent.NavigateBack -> sendEffect(MonthlyCalendarEffect.NavigateBack)

            MonthlyCalendarIntent.PreviousMonth -> {
                val current = selectionFlow.value.yearMonth
                val nextYm = if (current.month == 1) {
                    YearMonth(current.year - 1, 12)
                } else {
                    YearMonth(current.year, current.month - 1)
                }
                if (nextYm.year < CALENDAR_MIN_YEAR) return
                moveToMonth(nextYm)
            }

            MonthlyCalendarIntent.NextMonth -> {
                val current = selectionFlow.value.yearMonth
                val nextYm = if (current.month == 12) {
                    YearMonth(current.year + 1, 1)
                } else {
                    YearMonth(current.year, current.month + 1)
                }
                if (nextYm.year > CALENDAR_MAX_YEAR) return
                moveToMonth(nextYm)
            }

            is MonthlyCalendarIntent.SelectMonth -> {
                if (intent.year !in CALENDAR_MIN_YEAR..CALENDAR_MAX_YEAR || intent.month !in 1..12) return
                val targetYm = YearMonth(intent.year, intent.month)
                if (targetYm == selectionFlow.value.yearMonth) return
                moveToMonth(targetYm)
            }

            MonthlyCalendarIntent.JumpToToday -> {
                val (todayDay, _) = currentAnchor()
                val todayDate = epochDayToCivilDate(todayDay.value)
                selectionFlow.value = CalendarSelection(
                    yearMonth = YearMonth(todayDate.year, todayDate.month),
                    selectedDay = todayDay,
                )
            }

            is MonthlyCalendarIntent.SelectDay -> {
                val targetDate = epochDayToCivilDate(intent.epochDay.value)
                if (targetDate.year !in CALENDAR_MIN_YEAR..CALENDAR_MAX_YEAR) return
                selectionFlow.value = CalendarSelection(
                    yearMonth = YearMonth(targetDate.year, targetDate.month),
                    selectedDay = intent.epochDay,
                )
            }

            is MonthlyCalendarIntent.OpenSlotDetail -> {
                sendEffect(MonthlyCalendarEffect.OpenBagDetail(intent.target))
            }
        }
    }

    private fun moveToMonth(targetYm: YearMonth) {
        val (todayDay, _) = currentAnchor()
        val todayDate = epochDayToCivilDate(todayDay.value)
        val nextSelected = if (todayDate.year == targetYm.year && todayDate.month == targetYm.month) {
            todayDay
        } else {
            EpochDay(civilDateToEpochDay(targetYm.year, targetYm.month, 1))
        }
        selectionFlow.value = CalendarSelection(
            yearMonth = targetYm,
            selectedDay = nextSelected,
        )
    }

    private fun currentAnchor(): Pair<EpochDay, EpochMinute> = CalendarStatsCalculator.computeDayAnchor(
        now = clockProvider.nowEpochMinutes(),
        localHourMinute = clockProvider.currentHourMinute(),
    )

    private suspend fun rebuildCalendar(
        activeMedications: List<ActiveMedication>,
        timelineVersion: Long,
        selection: CalendarSelection,
    ) {
        val nowMin = clockProvider.nowEpochMinutes()
        val (todayEpochDay, todayStart) = currentAnchor()
        val yearMonth = selection.yearMonth
        val selectedDay = selection.selectedDay

        val monthKey = Triple(timelineVersion, todayEpochDay, yearMonth)
        if (cachedWindowKey != monthKey) {
            val prevYm = if (yearMonth.month == 1) {
                YearMonth(yearMonth.year - 1, 12)
            } else {
                YearMonth(yearMonth.year, yearMonth.month - 1)
            }
            val nextYm = if (yearMonth.month == 12) {
                YearMonth(yearMonth.year + 1, 1)
            } else {
                YearMonth(yearMonth.year, yearMonth.month + 1)
            }
            val windowMonths = listOf(prevYm, yearMonth, nextYm).filter {
                it.year in CALENDAR_MIN_YEAR..CALENDAR_MAX_YEAR
            }
            val firstRange = CalendarStatsCalculator.monthDayRange(windowMonths.first().year, windowMonths.first().month)
            val lastRange = CalendarStatsCalculator.monthDayRange(windowMonths.last().year, windowMonths.last().month)
            val windowStart = CalendarStatsCalculator.localDayStart(firstRange.first(), todayEpochDay, todayStart)
            val windowEndExclusive = CalendarStatsCalculator.localDayStart(lastRange.last() + 1L, todayEpochDay, todayStart)
            val fetchedWindowRecords = medicationRepository.getSchedulesInRange(windowStart, windowEndExclusive)

            val currentRange = CalendarStatsCalculator.monthDayRange(yearMonth.year, yearMonth.month)
            val (daysByPage, currentMonthRecords) = withContext(calendarDispatcher) {
                val map = LinkedHashMap<Int, List<CalendarDaySummary>>(windowMonths.size)
                for (ym in windowMonths) {
                    val range = CalendarStatsCalculator.monthDayRange(ym.year, ym.month)
                    val pageIdx = yearMonthToPageIndex(ym.year, ym.month)
                    map[pageIdx] = CalendarStatsCalculator.buildDaySummaries(
                        dayRange = range,
                        records = fetchedWindowRecords,
                        todayEpochDay = todayEpochDay,
                        todayStart = todayStart,
                    )
                }
                val currentStartDay = currentRange.first()
                val currentEndDay = currentRange.last()
                val filteredCurrent = fetchedWindowRecords.filter { rec ->
                    val day = CalendarStatsCalculator.epochDayForSlot(rec.scheduledAt, todayEpochDay, todayStart)
                    day in currentStartDay..currentEndDay
                }
                map to filteredCurrent
            }
            cachedMonthRecords = currentMonthRecords
            cachedMonthDaysByPage = daysByPage
            cachedMonthDays = daysByPage[yearMonthToPageIndex(yearMonth.year, yearMonth.month)].orEmpty()
            cachedWindowKey = monthKey
            cachedStatsKey = null
        }

        val streakKey = timelineVersion to todayEpochDay
        if (cachedStreakKey != streakKey) {
            val streakStart = CalendarStatsCalculator.localDayStart(
                epochDay = todayEpochDay - CalendarStatsCalculator.STREAK_LOOKBACK_DAYS,
                todayEpochDay = todayEpochDay,
                todayStart = todayStart,
            )
            val streakEndExclusive = CalendarStatsCalculator.localDayStart(
                epochDay = todayEpochDay + 1L,
                todayEpochDay = todayEpochDay,
                todayStart = todayStart,
            )
            cachedStreakRecords = medicationRepository.getSchedulesInRange(streakStart, streakEndExclusive)
            cachedStreakKey = streakKey
            cachedStatsKey = null
        }

        val stats = if (cachedStatsKey == monthKey && cachedStats != null) {
            cachedStats!!
        } else {
            val computedStats = withContext(calendarDispatcher) {
                CalendarStatsCalculator.computeMonthlyStats(
                    monthDays = cachedMonthDays,
                    monthRecords = cachedMonthRecords,
                    streakRecords = cachedStreakRecords,
                    now = nowMin,
                    todayEpochDay = todayEpochDay,
                    todayStart = todayStart,
                )
            }
            cachedStats = computedStats
            cachedStatsKey = monthKey
            computedStats
        }

        val slotItems = withContext(calendarDispatcher) {
            buildSlotItemsFromMonthRecords(
                monthRecords = cachedMonthRecords,
                activeMedications = activeMedications,
                selectedDay = selectedDay,
                todayEpochDay = todayEpochDay,
                todayStart = todayStart,
                now = nowMin,
            )
        }

        updateState {
            copy(
                displayedYear = yearMonth.year,
                displayedMonth = yearMonth.month,
                todayEpochDay = todayEpochDay,
                selectedEpochDay = selectedDay,
                monthDays = cachedMonthDays,
                monthDaysByPage = cachedMonthDaysByPage,
                stats = stats,
                selectedDaySlots = slotItems,
                isLoaded = true,
            )
        }
    }

    private fun buildSlotItemsFromMonthRecords(
        monthRecords: List<DoseScheduleRecord>,
        activeMedications: List<ActiveMedication>,
        selectedDay: EpochDay,
        todayEpochDay: EpochDay,
        todayStart: EpochMinute,
        now: EpochMinute,
    ): List<CalendarDaySlotItem> {
        val dayRecords = monthRecords.filter {
            CalendarStatsCalculator.epochDayForSlot(it.scheduledAt, todayEpochDay, todayStart) == selectedDay
        }
        if (dayRecords.isEmpty()) return emptyList()

        val medsByRx = activeMedications.groupBy { it.effectivePrescriptionId }
        val groupedByMinute = dayRecords
            .groupBy { it.scheduledAt }
            .entries
            .sortedBy { it.key }

        val dueNowMinute: EpochMinute? = if (selectedDay == todayEpochDay) {
            groupedByMinute
                .filter { (scheduledAt, schedules) ->
                    schedules.any { it.status == DoseScheduleStatus.PENDING } && scheduledAt <= now
                }
                .maxByOrNull { it.key }
                ?.key
        } else {
            null
        }

        return groupedByMinute.map { (scheduledAt, schedules) ->
            val isAllTaken = schedules.all { it.status == DoseScheduleStatus.TAKEN }
            val pendingSchedules = schedules.filter { it.status == DoseScheduleStatus.PENDING }
            val visibleSchedules = if (pendingSchedules.isNotEmpty()) pendingSchedules else schedules
            val rxIds = visibleSchedules.map { it.prescriptionId }.distinct()
            val formattedBagTitle = formatCombinedBagTitle(
                prescriptionIds = rxIds,
                medsByPrescription = medsByRx,
                fallbackTitle = "처방 약봉투",
            )

            val drugs = rxIds.flatMap { rxId -> medsByRx[rxId].orEmpty().map { it.drug } }
            val drugNames = drugs.map { it.name.trim() }.filter { it.isNotBlank() }.distinct()
            val drugSummary = when {
                drugNames.isEmpty() -> ""
                drugNames.size <= 3 -> drugNames.joinToString(" · ")
                else -> "${drugNames[0]} 외 ${drugNames.size - 1}종"
            }

            val minuteOfDay = CalendarStatsCalculator.minuteOfDayForSlot(scheduledAt, todayStart)
            val timeLabel = formatKoreanClockMinute(minuteOfDay, padHour = true)
            val detailTarget = rxIds.firstNotNullOfOrNull { rxId ->
                medsByRx[rxId]?.firstOrNull()?.let(::resolveMedicationDetailTarget)
            }

            val displayStatus = when {
                isAllTaken -> CalendarSlotDisplayStatus.Taken
                selectedDay < todayEpochDay -> CalendarSlotDisplayStatus.Missed
                selectedDay > todayEpochDay -> CalendarSlotDisplayStatus.Upcoming
                scheduledAt > now -> CalendarSlotDisplayStatus.Upcoming
                scheduledAt == dueNowMinute -> CalendarSlotDisplayStatus.DueNow
                else -> CalendarSlotDisplayStatus.Missed
            }

            CalendarDaySlotItem(
                scheduledAt = scheduledAt,
                timeLabel = timeLabel,
                bagTitle = formattedBagTitle,
                drugSummary = drugSummary,
                status = displayStatus,
                bagDetailTarget = detailTarget,
            )
        }
    }
}
