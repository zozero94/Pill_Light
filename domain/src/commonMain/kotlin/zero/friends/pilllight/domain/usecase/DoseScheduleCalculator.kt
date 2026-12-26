package zero.friends.pilllight.domain.usecase

import kotlin.math.floor
import zero.friends.pilllight.core.model.CustomScheduleSpec
import zero.friends.pilllight.core.model.DoseAlarmPlan
import zero.friends.pilllight.core.model.DoseRecurrence
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.FirstDoseOption
import zero.friends.pilllight.core.model.FirstDoseRecommendation
import zero.friends.pilllight.core.model.FirstDoseSlot
import zero.friends.pilllight.core.model.UtcOffsetMinutes

object DoseScheduleCalculator {
    private const val MINUTES_PER_DAY = 24 * 60L
    private const val MORNING_MINUTE_OF_DAY = 8 * 60L       // 08:00
    private const val LUNCH_MINUTE_OF_DAY = 12 * 60L + 30L  // 12:30
    private const val DINNER_MINUTE_OF_DAY = 18 * 60L + 30L // 18:30
    private val WEEKDAY_NAMES_KO = listOf("일", "월", "화", "수", "목", "금", "토")

    fun defaultTimesForDailyCount(dailyCount: Int): List<Int> =
        when (dailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)) {
            1 -> listOf(8 * 60)
            2 -> listOf(8 * 60, 18 * 60 + 30)
            3 -> listOf(8 * 60, 12 * 60 + 30, 18 * 60 + 30)
            4 -> listOf(8 * 60, 12 * 60 + 30, 17 * 60 + 30, 22 * 60)
            5 -> listOf(7 * 60, 11 * 60, 15 * 60, 19 * 60, 23 * 60)
            else -> listOf(7 * 60, 10 * 60, 13 * 60, 16 * 60, 19 * 60, 22 * 60)
        }

    /** Sunday = 0 .. Saturday = 6 */
    fun dayOfWeekSunday0(epochDay: Long): Int = (((epochDay + 4L) % 7L) + 7L).toInt() % 7

    fun recommendFirstDose(
        hour: Int,
        minute: Int,
    ): FirstDoseRecommendation {
        val totalMinutes = hour * 60 + minute
        val timeText = formatKoreanTime(hour, minute)

        val (recommended, showTooltip, tooltip, immediateSub) = when {
            totalMinutes in (5 * 60)..(10 * 60 + 59) -> Quad(
                FirstDoseSlot.IMMEDIATE_CURRENT_MEAL,
                true,
                "$timeText 촬영 · 아침시간과 가까워요! 식사 후 바로 첫 1포 드세요",
                "오늘 아침",
            )

            totalMinutes in (11 * 60)..(13 * 60 + 59) -> Quad(
                FirstDoseSlot.IMMEDIATE_CURRENT_MEAL,
                true,
                "$timeText 촬영 · 점심시간과 가까워요! 식사 후 바로 첫 1포 드세요",
                "오늘 점심",
            )

            totalMinutes in (14 * 60)..(16 * 60 + 59) -> Quad(
                FirstDoseSlot.TODAY_DINNER,
                false,
                null,
                "지금 바로",
            )

            totalMinutes in (17 * 60)..(20 * 60 + 59) -> Quad(
                FirstDoseSlot.TODAY_DINNER,
                true,
                "$timeText 촬영 · 곧 저녁시간이에요! 저녁 식후부터 시작할까요?",
                "지금 바로",
            )

            else -> Quad(
                FirstDoseSlot.TOMORROW_MORNING,
                true,
                "$timeText 촬영 · 늦은 밤이에요. 내일 아침 식후부터 안전하게 시작해요",
                "지금 바로",
            )
        }

        val options = listOf(
            FirstDoseOption(
                slot = FirstDoseSlot.IMMEDIATE_CURRENT_MEAL,
                title = "지금 바로",
                subtitle = immediateSub,
                isRecommended = recommended == FirstDoseSlot.IMMEDIATE_CURRENT_MEAL,
            ),
            FirstDoseOption(
                slot = FirstDoseSlot.TODAY_DINNER,
                title = "오늘 저녁",
                subtitle = "오후 6:30",
                isRecommended = recommended == FirstDoseSlot.TODAY_DINNER,
            ),
            FirstDoseOption(
                slot = FirstDoseSlot.TOMORROW_MORNING,
                title = "내일 아침",
                subtitle = "오전 8:00",
                isRecommended = recommended == FirstDoseSlot.TOMORROW_MORNING,
            ),
        )

        return FirstDoseRecommendation(
            recommendedSlot = recommended,
            showProximityTooltip = showTooltip,
            tooltipMessage = tooltip,
            options = options,
        )
    }

    fun computeLocalUtcOffsetMinutes(
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): UtcOffsetMinutes {
        val utcMinuteOfDay = ((now.value % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        val localMinuteOfDay = (localHourMinute.first * 60L + localHourMinute.second)
            .coerceIn(0L, MINUTES_PER_DAY - 1L)
        var diff = localMinuteOfDay - utcMinuteOfDay
        if (diff > MINUTES_PER_DAY / 2L) diff -= MINUTES_PER_DAY
        if (diff < -MINUTES_PER_DAY / 2L) diff += MINUTES_PER_DAY
        return UtcOffsetMinutes(diff)
    }

    fun todayLocalEpochDay(
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): Long {
        val offset = computeLocalUtcOffsetMinutes(now, localHourMinute)
        return (now + offset).value.floorDiv(MINUTES_PER_DAY)
    }

    fun buildAlarmPlan(
        firstSlot: FirstDoseSlot,
        now: EpochMinute,
        dailyCount: Int,
        totalDoses: Int,
        localHourMinute: Pair<Int, Int>? = null,
    ): DoseAlarmPlan {
        val safeDaily = dailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
        val safeTotal = totalDoses.coerceAtLeast(1)
        val localMinuteOfDay = localHourMinute?.let { (h, m) ->
            (h * 60L + m).coerceIn(0L, MINUTES_PER_DAY - 1L)
        } ?: ((now.value % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        val dayStart = if (localHourMinute != null) {
            now - localMinuteOfDay
        } else {
            EpochMinute((now.value / MINUTES_PER_DAY) * MINUTES_PER_DAY)
        }

        val dailyOffsets = when {
            safeDaily == 1 && firstSlot == FirstDoseSlot.TODAY_DINNER -> listOf(DINNER_MINUTE_OF_DAY)
            safeDaily == 1 && firstSlot == FirstDoseSlot.IMMEDIATE_CURRENT_MEAL -> listOf(
                when {
                    localMinuteOfDay < 11 * 60 -> MORNING_MINUTE_OF_DAY
                    localMinuteOfDay < 16 * 60 -> LUNCH_MINUTE_OF_DAY
                    else -> DINNER_MINUTE_OF_DAY
                },
            )
            safeDaily == 1 -> listOf(MORNING_MINUTE_OF_DAY)
            safeDaily == 2 -> listOf(MORNING_MINUTE_OF_DAY, DINNER_MINUTE_OF_DAY)
            safeDaily == 3 -> listOf(MORNING_MINUTE_OF_DAY, LUNCH_MINUTE_OF_DAY, DINNER_MINUTE_OF_DAY)
            else -> defaultTimesForDailyCount(safeDaily).map { it.toLong() }
        }

        val (startDayOffset, startSlotIndex, firstLabel) = when (firstSlot) {
            FirstDoseSlot.IMMEDIATE_CURRENT_MEAL -> {
                val minuteOfDay = localMinuteOfDay
                val slotIdx = when {
                    safeDaily == 1 -> 0
                    safeDaily == 2 -> if (minuteOfDay < 15 * 60) 0 else 1
                    safeDaily == 3 -> when {
                        minuteOfDay < 11 * 60 -> 0
                        minuteOfDay < 16 * 60 -> 1
                        else -> 2
                    }
                    else -> dailyOffsets.indexOfFirst { it >= minuteOfDay }
                        .takeIf { it >= 0 } ?: dailyOffsets.lastIndex
                }
                val label = "오늘 ${mealNameForMinute(minuteOfDay)}(1포)"
                Triple(0, slotIdx, label)
            }

            FirstDoseSlot.TODAY_DINNER -> Triple(0, dailyOffsets.lastIndex, "오늘 저녁(1포)")
            FirstDoseSlot.TOMORROW_MORNING -> Triple(1, 0, "내일 아침(1포)")
        }

        val alarms = mutableListOf<EpochMinute>()
        var day = startDayOffset
        var idx = startSlotIndex
        repeat(safeTotal) { step ->
            val candidate = if (step == 0 && firstSlot == FirstDoseSlot.IMMEDIATE_CURRENT_MEAL) {
                now
            } else {
                dayStart + day * MINUTES_PER_DAY + dailyOffsets[idx]
            }
            alarms += candidate
            idx++
            if (idx >= dailyOffsets.size) {
                idx = 0
                day++
            }
        }

        val lastDayTime = resolveLocalDayTime(alarms.last(), dayStart)
        val lastMealName = mealNameForMinute(lastDayTime.minuteOfDay)
        val dayPrefix = formatRelativeDayPrefix(lastDayTime.dayDelta)

        return DoseAlarmPlan(
            firstSlot = firstSlot,
            totalDoses = safeTotal,
            dailyCount = safeDaily,
            alarmEpochMinutes = alarms,
            firstDoseLabel = firstLabel,
            completionLabel = "$dayPrefix $lastMealName(${safeTotal}포)",
        )
    }

    fun buildCustomAlarmPlan(
        spec: CustomScheduleSpec,
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>? = null,
    ): DoseAlarmPlan {
        val safeTimes = spec.dailyTimesMinuteOfDay
            .map { it.coerceIn(0, (MINUTES_PER_DAY - 1L).toInt()) }
            .distinct()
            .sorted()
            .ifEmpty { listOf(MORNING_MINUTE_OF_DAY.toInt()) }
            .take(CustomScheduleSpec.MAX_DAILY_COUNT)
        val safeDaily = safeTimes.size
        val safeDays = spec.totalDays.coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS)
        val safeStartOffset = spec.startDayOffset.coerceIn(0, CustomScheduleSpec.MAX_START_DAY_OFFSET)
        val localMinuteOfDay = localHourMinute?.let { (h, m) ->
            (h * 60L + m).coerceIn(0L, MINUTES_PER_DAY - 1L)
        } ?: ((now.value % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        val dayStart = if (localHourMinute != null) {
            now - localMinuteOfDay
        } else {
            EpochMinute((now.value / MINUTES_PER_DAY) * MINUTES_PER_DAY)
        }
        val todayEpochDay = if (localHourMinute != null) {
            todayLocalEpochDay(now, localHourMinute)
        } else {
            now.value.floorDiv(MINUTES_PER_DAY)
        }
        val startEpochDay = todayEpochDay + safeStartOffset.toLong()

        val activeDaysCount: Int
        val isActiveDayIndex: (Int) -> Boolean
        when (val r = spec.recurrence) {
            DoseRecurrence.Daily -> {
                activeDaysCount = safeDays
                isActiveDayIndex = { true }
            }
            is DoseRecurrence.IntervalDays -> {
                val step = r.intervalDays.coerceIn(
                    CustomScheduleSpec.MIN_INTERVAL_DAYS,
                    CustomScheduleSpec.MAX_INTERVAL_DAYS,
                )
                activeDaysCount = ((safeDays - 1) / step) + 1
                isActiveDayIndex = { dayIdx -> dayIdx >= 0 && dayIdx % step == 0 }
            }
            is DoseRecurrence.Weekly -> {
                val safeWeekdays = r.weekdays
                    .filter { it in 0..6 }
                    .toSet()
                    .ifEmpty { setOf(dayOfWeekSunday0(startEpochDay)) }
                val matchedInWindow = (0 until safeDays).count { dayIdx ->
                    dayOfWeekSunday0(startEpochDay + dayIdx.toLong()) in safeWeekdays
                }
                activeDaysCount = matchedInWindow.coerceAtLeast(1)
                isActiveDayIndex = { dayIdx ->
                    dayIdx >= 0 && dayOfWeekSunday0(startEpochDay + dayIdx.toLong()) in safeWeekdays
                }
            }
        }
        val safeTotal = (activeDaysCount * safeDaily).coerceAtLeast(1)

        val alarms = mutableListOf<EpochMinute>()
        var dayIdx = 0
        while (alarms.size < safeTotal && dayIdx <= safeDays + 370) {
            if (isActiveDayIndex(dayIdx)) {
                val dayFromToday = safeStartOffset + dayIdx
                for (minuteOfDay in safeTimes) {
                    if (alarms.size >= safeTotal) break
                    val candidate = dayStart + dayFromToday.toLong() * MINUTES_PER_DAY + minuteOfDay.toLong()
                    if (dayFromToday == 0 && candidate < now) continue
                    alarms += candidate
                }
            }
            dayIdx++
        }

        val firstDayTime = resolveLocalDayTime(alarms.first(), dayStart)
        val lastDayTime = resolveLocalDayTime(alarms.last(), dayStart)
        val firstLabel = "${formatRelativeDayPrefix(firstDayTime.dayDelta)} ${
            formatMinuteOfDayKorean(firstDayTime.minuteOfDay.toInt())
        }(1포)"
        val completionLabel = "${formatRelativeDayPrefix(lastDayTime.dayDelta)} ${
            mealNameForMinute(lastDayTime.minuteOfDay)
        }(${safeTotal}포)"

        return DoseAlarmPlan(
            firstSlot = when (firstDayTime.dayDelta) {
                0 -> FirstDoseSlot.IMMEDIATE_CURRENT_MEAL
                else -> FirstDoseSlot.TOMORROW_MORNING
            },
            totalDoses = safeTotal,
            dailyCount = safeDaily,
            alarmEpochMinutes = alarms,
            firstDoseLabel = firstLabel,
            completionLabel = completionLabel,
        )
    }

    fun formatRecurrenceSummary(spec: CustomScheduleSpec): String {
        val count = spec.dailyCount
        return when (val r = spec.recurrence) {
            DoseRecurrence.Daily -> "매일 ${count}번"
            is DoseRecurrence.Weekly -> {
                val sorted = r.weekdays.filter { it in 0..6 }.sorted()
                val dayText = when {
                    sorted.isEmpty() -> "주 1회"
                    sorted.size == 1 -> "매주 ${WEEKDAY_NAMES_KO[sorted[0]]}요일"
                    else -> "매주 ${sorted.joinToString("·") { WEEKDAY_NAMES_KO[it] }}"
                }
                if (count == 1) dayText else "$dayText · 하루 ${count}번"
            }
            is DoseRecurrence.IntervalDays -> {
                val step = r.intervalDays.coerceIn(
                    CustomScheduleSpec.MIN_INTERVAL_DAYS,
                    CustomScheduleSpec.MAX_INTERVAL_DAYS,
                )
                if (count == 1) "${step}일마다" else "${step}일마다 · 하루 ${count}번"
            }
        }
    }

    fun inferSpecFromPendingAlarms(
        pendingAlarms: List<EpochMinute>,
        fallbackDailyCount: Int,
        fallbackTotalDoses: Int,
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): CustomScheduleSpec {
        val safeFallbackDaily = fallbackDailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
        if (pendingAlarms.isEmpty()) {
            val defaultTimes = defaultTimesForDailyCount(safeFallbackDaily)
            val fallbackDays = (fallbackTotalDoses / safeFallbackDaily)
                .coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS)
            return CustomScheduleSpec(
                startDayOffset = 0,
                dailyTimesMinuteOfDay = defaultTimes,
                totalDays = fallbackDays,
                recurrence = DoseRecurrence.Daily,
            )
        }

        val localOffset = computeLocalUtcOffsetMinutes(now, localHourMinute)
        val todayDay = todayLocalEpochDay(now, localHourMinute)
        val sortedPending = pendingAlarms.sorted()
        val localPairs = sortedPending.map { epochMin ->
            val localMin = (epochMin + localOffset).value
            val day = localMin.floorDiv(MINUTES_PER_DAY)
            val minuteOfDay = (((localMin % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY).toInt()
            day to minuteOfDay
        }
        val distinctDays = localPairs.map { it.first }.distinct().sorted()
        val maxTimesOnSingleDay = localPairs.groupBy { it.first }.maxOf { it.value.size }
        val effectiveDaily = maxOf(maxTimesOnSingleDay, safeFallbackDaily)
            .coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
        val times = localPairs
            .map { it.second }
            .distinct()
            .sorted()
            .take(effectiveDaily)
            .ifEmpty { defaultTimesForDailyCount(effectiveDaily) }
        val startOffset = (distinctDays.first() - todayDay)
            .toInt()
            .coerceIn(0, CustomScheduleSpec.MAX_START_DAY_OFFSET)

        if (distinctDays.size < 2) {
            return CustomScheduleSpec(
                startDayOffset = startOffset,
                dailyTimesMinuteOfDay = times,
                totalDays = 1,
                recurrence = DoseRecurrence.Daily,
            )
        }

        val diffs = distinctDays.zipWithNext { a, b -> (b - a).toInt() }
        val distinctDiffs = diffs.distinct()
        return when {
            distinctDiffs == listOf(1) -> CustomScheduleSpec(
                startDayOffset = startOffset,
                dailyTimesMinuteOfDay = times,
                totalDays = distinctDays.size.coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS),
                recurrence = DoseRecurrence.Daily,
            )
            distinctDiffs == listOf(7) -> CustomScheduleSpec(
                startDayOffset = startOffset,
                dailyTimesMinuteOfDay = times,
                totalDays = (distinctDays.size * 7).coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS),
                recurrence = DoseRecurrence.Weekly(setOf(dayOfWeekSunday0(distinctDays.first()))),
            )
            distinctDiffs.size == 1 &&
                distinctDiffs.first() in CustomScheduleSpec.MIN_INTERVAL_DAYS..CustomScheduleSpec.MAX_INTERVAL_DAYS -> {
                val step = distinctDiffs.first()
                CustomScheduleSpec(
                    startDayOffset = startOffset,
                    dailyTimesMinuteOfDay = times,
                    totalDays = ((distinctDays.size - 1) * step + 1)
                        .coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS),
                    recurrence = DoseRecurrence.IntervalDays(step),
                )
            }
            diffs.all { it in 1..7 } -> {
                val weekdays = distinctDays.map { dayOfWeekSunday0(it) }.toSet()
                val spanDays = (distinctDays.last() - distinctDays.first() + 1L)
                    .toInt()
                    .coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS)
                CustomScheduleSpec(
                    startDayOffset = startOffset,
                    dailyTimesMinuteOfDay = times,
                    totalDays = spanDays,
                    recurrence = if (weekdays.size in 1..6) {
                        DoseRecurrence.Weekly(weekdays)
                    } else {
                        DoseRecurrence.Daily
                    },
                )
            }
            else -> CustomScheduleSpec(
                startDayOffset = startOffset,
                dailyTimesMinuteOfDay = times,
                totalDays = distinctDays.size.coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS),
                recurrence = DoseRecurrence.Daily,
            )
        }
    }

    fun formatMinuteOfDayKorean(minuteOfDay: Int): String {
        val clamped = ((minuteOfDay % 1440) + 1440) % 1440
        return formatKoreanTime(clamped / 60, clamped % 60)
    }

    fun formatSlotScheduleLabel(
        slotAt: EpochMinute,
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): String {
        val todayStart = now - (localHourMinute.first * 60L + localHourMinute.second)
        val local = resolveLocalDayTime(slotAt, todayStart)
        val dayPrefix = formatRelativeDayPrefix(local.dayDelta)
        val mealLabel = mealNameForMinute(local.minuteOfDay)
        val clockText = formatKoreanTime((local.minuteOfDay / 60).toInt(), (local.minuteOfDay % 60).toInt())
        return "$dayPrefix $mealLabel · $clockText"
    }

    fun formatTakenTimeLabel(
        takenAt: EpochMinute,
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): String {
        val todayStart = now - (localHourMinute.first * 60L + localHourMinute.second)
        val local = resolveLocalDayTime(takenAt, todayStart)
        val dayPrefix = formatRelativeDayPrefix(local.dayDelta)
        val clockText = formatKoreanTime((local.minuteOfDay / 60).toInt(), (local.minuteOfDay % 60).toInt())
        return "$dayPrefix $clockText 복용 완료"
    }

    fun minIntervalMinutesFor(dailyCount: Int): Long = when {
        dailyCount >= 5 -> 150L
        dailyCount == 4 -> 210L
        dailyCount == 3 -> 300L
        dailyCount == 2 -> 480L
        else -> 1080L
    }

    /**
     * Deterministic safety minimum interval guard when user taps [방금 1포 먹었어요].
     * - 1일 3회: minimum 5 hours (300m)
     * - 1일 2회: minimum 8 hours (480m)
     * - 1일 1회: minimum 18 hours (1080m)
     */
    fun shiftNextAlarmIfTooClose(
        takenAt: EpochMinute,
        scheduledNext: EpochMinute,
        dailyCount: Int,
    ): EpochMinute {
        val earliestSafeMinute = takenAt + minIntervalMinutesFor(dailyCount)
        return maxOf(scheduledNext, earliestSafeMinute)
    }

    private fun resolveLocalDayTime(
        target: EpochMinute,
        todayStart: EpochMinute,
    ): LocalDayTime {
        val offset = target - todayStart
        val dayDelta = floor(offset.toDouble() / MINUTES_PER_DAY.toDouble()).toInt()
        val minuteOfDay = ((offset % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        return LocalDayTime(dayDelta = dayDelta, minuteOfDay = minuteOfDay)
    }

    private fun formatRelativeDayPrefix(dayDelta: Int): String = when {
        dayDelta == 0 -> "오늘"
        dayDelta == 1 -> "내일"
        dayDelta == -1 -> "어제"
        dayDelta > 1 -> "${dayDelta}일 뒤"
        else -> "${-dayDelta}일 전"
    }

    private fun mealNameForMinute(minuteOfDay: Long): String = when {
        minuteOfDay < 11 * 60 -> "아침"
        minuteOfDay < 16 * 60 -> "점심"
        else -> "저녁"
    }

    private fun formatKoreanTime(hour: Int, minute: Int): String {
        val period = if (hour < 12) "오전" else "오후"
        val displayHour = when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        }
        val paddedMin = minute.toString().padStart(2, '0')
        return "$period $displayHour:$paddedMin"
    }

    private data class LocalDayTime(val dayDelta: Int, val minuteOfDay: Long)
    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
