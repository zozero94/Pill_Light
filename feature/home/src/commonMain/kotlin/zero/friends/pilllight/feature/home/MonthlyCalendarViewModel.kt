package zero.friends.pilllight.feature.home

import androidx.lifecycle.viewModelScope
import kotlin.math.floor
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.DoseScheduleStatus
import zero.friends.pilllight.core.model.DoseTimelineSlot
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.civilDateToEpochDay
import zero.friends.pilllight.core.model.clockTime
import zero.friends.pilllight.core.model.epochDayToCivilDate
import zero.friends.pilllight.core.model.formatKoreanClockMinute
import zero.friends.pilllight.core.mvi.ClockProvider
import zero.friends.pilllight.core.mvi.MviViewModel
import zero.friends.pilllight.domain.repository.MedicationRepository
import zero.friends.pilllight.domain.usecase.CalendarStatsCalculator
import zero.friends.pilllight.domain.usecase.DoseScheduleCalculator
import zero.friends.pilllight.domain.usecase.resolveDefaultBagTitle

private data class YearMonth(val year: Int, val month: Int)

class MonthlyCalendarViewModel(
    initialEpochDay: Long? = null,
    private val medicationRepository: MedicationRepository,
    private val clockProvider: ClockProvider,
) : MviViewModel<MonthlyCalendarUiState, MonthlyCalendarIntent, MonthlyCalendarEffect>(
    initialState = run {
        val nowMin = clockProvider.nowEpochMinutes()
        val localHm = clockProvider.currentHourMinute()
        val todayDay = DoseScheduleCalculator.todayLocalEpochDay(nowMin, localHm)
        val anchorDay = initialEpochDay?.takeIf { it > 0L } ?: todayDay
        val anchorDate = epochDayToCivilDate(anchorDay)
        MonthlyCalendarUiState(
            displayedYear = anchorDate.year,
            displayedMonth = anchorDate.month,
            todayEpochDay = todayDay,
            selectedEpochDay = anchorDay,
        )
    },
) {
    private val displayedYearMonth = MutableStateFlow(
        YearMonth(currentState.displayedYear, currentState.displayedMonth),
    )
    private val selectedEpochDay = MutableStateFlow(currentState.selectedEpochDay)

    init {
        viewModelScope.launch {
            combine(
                medicationRepository.observeActiveMedications(),
                medicationRepository.observeTimelineChanges(),
                displayedYearMonth,
                selectedEpochDay,
            ) { medications, _, yearMonth, selectedDay ->
                Triple(medications, yearMonth, selectedDay)
            }.collectLatest { (medications, yearMonth, selectedDay) ->
                rebuildCalendar(medications, yearMonth, selectedDay)
            }
        }
    }

    override fun onIntent(intent: MonthlyCalendarIntent) {
        when (intent) {
            MonthlyCalendarIntent.NavigateBack -> sendEffect(MonthlyCalendarEffect.NavigateBack)

            MonthlyCalendarIntent.PreviousMonth -> {
                val current = displayedYearMonth.value
                val nextYm = if (current.month == 1) {
                    YearMonth(current.year - 1, 12)
                } else {
                    YearMonth(current.year, current.month - 1)
                }
                moveToMonth(nextYm)
            }

            MonthlyCalendarIntent.NextMonth -> {
                val current = displayedYearMonth.value
                val nextYm = if (current.month == 12) {
                    YearMonth(current.year + 1, 1)
                } else {
                    YearMonth(current.year, current.month + 1)
                }
                moveToMonth(nextYm)
            }

            MonthlyCalendarIntent.JumpToToday -> {
                val (todayDay, _) = currentAnchor()
                val todayDate = epochDayToCivilDate(todayDay)
                displayedYearMonth.value = YearMonth(todayDate.year, todayDate.month)
                selectedEpochDay.value = todayDay
            }

            is MonthlyCalendarIntent.SelectDay -> {
                val targetDate = epochDayToCivilDate(intent.epochDay)
                val targetYm = YearMonth(targetDate.year, targetDate.month)
                if (displayedYearMonth.value != targetYm) {
                    displayedYearMonth.value = targetYm
                }
                selectedEpochDay.value = intent.epochDay
            }

            is MonthlyCalendarIntent.OpenSlotDetail -> {
                sendEffect(MonthlyCalendarEffect.OpenBagDetail(intent.target))
            }
        }
    }

    private fun moveToMonth(targetYm: YearMonth) {
        val (todayDay, _) = currentAnchor()
        val todayDate = epochDayToCivilDate(todayDay)
        val nextSelected = if (todayDate.year == targetYm.year && todayDate.month == targetYm.month) {
            todayDay
        } else {
            civilDateToEpochDay(targetYm.year, targetYm.month, 1)
        }
        displayedYearMonth.value = targetYm
        selectedEpochDay.value = nextSelected
    }

    private fun currentAnchor(): Pair<Long, EpochMinute> {
        val nowMin = clockProvider.nowEpochMinutes()
        val localHm = clockProvider.currentHourMinute()
        val todayEpochDay = DoseScheduleCalculator.todayLocalEpochDay(nowMin, localHm)
        val todayStart = nowMin - clockTime(localHm.first, localHm.second)
        return todayEpochDay to todayStart
    }

    private suspend fun rebuildCalendar(
        activeMedications: List<ActiveMedication>,
        yearMonth: YearMonth,
        selectedDay: Long,
    ) {
        val nowMin = clockProvider.nowEpochMinutes()
        val (todayEpochDay, todayStart) = currentAnchor()
        val monthRange = CalendarStatsCalculator.monthDayRange(yearMonth.year, yearMonth.month)
        val monthStart = CalendarStatsCalculator.localDayStart(monthRange.first, todayEpochDay, todayStart)
        val monthEndExclusive = CalendarStatsCalculator.localDayStart(monthRange.last + 1L, todayEpochDay, todayStart)
        val monthRecords = medicationRepository.getSchedulesInRange(monthStart, monthEndExclusive)
        val monthDays = CalendarStatsCalculator.buildDaySummaries(
            dayRange = monthRange,
            records = monthRecords,
            todayEpochDay = todayEpochDay,
            todayStart = todayStart,
        )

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
        val streakRecords = medicationRepository.getSchedulesInRange(streakStart, streakEndExclusive)
        val stats = CalendarStatsCalculator.computeMonthlyStats(
            monthDays = monthDays,
            monthRecords = monthRecords,
            streakRecords = streakRecords,
            now = nowMin,
            todayEpochDay = todayEpochDay,
            todayStart = todayStart,
        )

        val selectedStart = CalendarStatsCalculator.localDayStart(selectedDay, todayEpochDay, todayStart)
        val selectedEndExclusive = CalendarStatsCalculator.localDayStart(selectedDay + 1L, todayEpochDay, todayStart)
        val daySlots = medicationRepository.loadTimelineSlotsInRange(selectedStart, selectedEndExclusive)
        val slotItems = buildSlotItems(
            slots = daySlots,
            activeMedications = activeMedications,
            selectedDay = selectedDay,
            todayEpochDay = todayEpochDay,
            todayStart = todayStart,
        )

        updateState {
            copy(
                displayedYear = yearMonth.year,
                displayedMonth = yearMonth.month,
                todayEpochDay = todayEpochDay,
                selectedEpochDay = selectedDay,
                monthDays = monthDays,
                stats = stats,
                selectedDaySlots = slotItems,
                isLoaded = true,
            )
        }
    }

    private fun buildSlotItems(
        slots: List<DoseTimelineSlot>,
        activeMedications: List<ActiveMedication>,
        selectedDay: Long,
        todayEpochDay: Long,
        todayStart: EpochMinute,
    ): List<CalendarDaySlotItem> {
        if (slots.isEmpty()) return emptyList()
        val medsByRx = activeMedications.groupBy { it.effectivePrescriptionId }
        val minutesPerDay = 1.days.inWholeMinutes
        val firstPendingIdx = slots.indexOfFirst { !it.isAllTaken }

        return slots.mapIndexed { idx, slot ->
            val pendingSchedules = slot.schedules.filter { it.status == DoseScheduleStatus.PENDING }
            val visibleSchedules = if (pendingSchedules.isNotEmpty()) pendingSchedules else slot.schedules
            val rxIds = visibleSchedules.map { it.prescriptionId }.distinct()
            val bagTitles = rxIds
                .mapNotNull { rxId ->
                    medsByRx[rxId]?.takeIf { it.isNotEmpty() }?.let(::resolveDefaultBagTitle)
                }
                .filter { it.isNotBlank() }
                .distinct()
            val formattedBagTitle = when {
                bagTitles.isEmpty() -> "처방 약봉투"
                bagTitles.size <= 2 -> bagTitles.joinToString(" + ")
                else -> "${bagTitles[0]} 외 ${bagTitles.size - 1}개 약봉투"
            }

            val drugNames = slot.drugs.map { it.name.trim() }.filter { it.isNotBlank() }
            val drugSummary = when {
                drugNames.isEmpty() -> ""
                drugNames.size <= 3 -> drugNames.joinToString(" · ")
                else -> "${drugNames[0]} 외 ${drugNames.size - 1}종"
            }

            val offsetMinutes = slot.scheduledAt - todayStart
            val dayDelta = floor(offsetMinutes.toDouble() / minutesPerDay.toDouble()).toLong()
            val minuteOfDay = (offsetMinutes - dayDelta * minutesPerDay).toInt()
            val timeLabel = formatKoreanClockMinute(minuteOfDay, padHour = true)

            val detailTarget = rxIds.firstNotNullOfOrNull { rxId ->
                medsByRx[rxId]?.firstOrNull()?.let(::resolveMedicationDetailTarget)
            }

            val displayStatus = when {
                slot.isAllTaken -> CalendarSlotDisplayStatus.Taken
                selectedDay < todayEpochDay -> CalendarSlotDisplayStatus.Missed
                selectedDay == todayEpochDay && idx == firstPendingIdx -> CalendarSlotDisplayStatus.DueNow
                else -> CalendarSlotDisplayStatus.Upcoming
            }

            CalendarDaySlotItem(
                scheduledAt = slot.scheduledAt,
                timeLabel = timeLabel,
                bagTitle = formattedBagTitle,
                drugSummary = drugSummary,
                status = displayStatus,
                bagDetailTarget = detailTarget,
            )
        }
    }
}
