package zero.pilllight.domain.usecase

import kotlin.math.floor
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.DoseAlarmPlan
import zero.pilllight.core.model.DoseRecurrence
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.FirstDoseOption
import zero.pilllight.core.model.FirstDoseRecommendation
import zero.pilllight.core.model.FirstDoseSlot
import zero.pilllight.core.model.KOREAN_WEEKDAYS
import zero.pilllight.core.model.UtcOffsetMinutes
import zero.pilllight.core.model.clockTime
import zero.pilllight.core.model.defaultSlotDurationsForDailyCount
import zero.pilllight.core.model.defaultSlotMinutesForDailyCount
import zero.pilllight.core.model.formatKoreanClockMinute

object DoseScheduleCalculator {
    private val ONE_DAY: Duration = 1.days
    private val HALF_DAY: Duration = 12.hours
    private val MINUTES_PER_DAY: Long = ONE_DAY.inWholeMinutes

    private val MORNING_TIME: Duration = clockTime(8)
    private val LUNCH_TIME: Duration = clockTime(12, 30)
    private val DINNER_TIME: Duration = clockTime(18, 30)

    private val MORNING_CAPTURE_WINDOW: ClosedRange<Duration> = clockTime(5)..clockTime(10, 59)
    private val LUNCH_CAPTURE_WINDOW: ClosedRange<Duration> = clockTime(11)..clockTime(13, 59)
    private val AFTERNOON_CAPTURE_WINDOW: ClosedRange<Duration> = clockTime(14)..clockTime(16, 59)
    private val DINNER_CAPTURE_WINDOW: ClosedRange<Duration> = clockTime(17)..clockTime(20, 59)

    private val MORNING_BUCKET_END: Duration = 11.hours
    private val TWO_DOSE_SPLIT_TIME: Duration = 15.hours
    private val LUNCH_BUCKET_END: Duration = 16.hours
    private const val MAX_WEEKDAY_LOOKAHEAD_DAYS = 8

    fun defaultDurationsForDailyCount(dailyCount: Int): List<Duration> =
        defaultSlotDurationsForDailyCount(dailyCount)

    fun defaultTimesForDailyCount(dailyCount: Int): List<Int> =
        defaultSlotMinutesForDailyCount(dailyCount)

    /** Sunday = 0 .. Saturday = 6 */
    fun dayOfWeekSunday0(epochDay: Long): Int = zero.pilllight.core.model.dayOfWeekSunday0(epochDay)

    fun recommendFirstDose(
        hour: Int,
        minute: Int,
    ): FirstDoseRecommendation {
        val currentTime = clockTime(hour, minute)
        val timeText = formatKoreanClockMinute(currentTime.inWholeMinutes.toInt())

        val advice = when {
            currentTime in MORNING_CAPTURE_WINDOW -> FirstDoseAdvice(
                recommendedSlot = FirstDoseSlot.IMMEDIATE_CURRENT_MEAL,
                showProximityTooltip = true,
                tooltipMessage = "$timeText 촬영 · 아침시간과 가까워요! 식사 후 바로 첫 회 드세요",
                immediateSubtitle = "오늘 아침",
            )

            currentTime in LUNCH_CAPTURE_WINDOW -> FirstDoseAdvice(
                recommendedSlot = FirstDoseSlot.IMMEDIATE_CURRENT_MEAL,
                showProximityTooltip = true,
                tooltipMessage = "$timeText 촬영 · 점심시간과 가까워요! 식사 후 바로 첫 회 드세요",
                immediateSubtitle = "오늘 점심",
            )

            currentTime in AFTERNOON_CAPTURE_WINDOW -> FirstDoseAdvice(
                recommendedSlot = FirstDoseSlot.TODAY_DINNER,
                showProximityTooltip = false,
                tooltipMessage = null,
                immediateSubtitle = "지금 바로",
            )

            currentTime in DINNER_CAPTURE_WINDOW -> FirstDoseAdvice(
                recommendedSlot = FirstDoseSlot.TODAY_DINNER,
                showProximityTooltip = true,
                tooltipMessage = "$timeText 촬영 · 곧 저녁시간이에요! 저녁 식후부터 시작할까요?",
                immediateSubtitle = "지금 바로",
            )

            else -> FirstDoseAdvice(
                recommendedSlot = FirstDoseSlot.TOMORROW_MORNING,
                showProximityTooltip = true,
                tooltipMessage = "$timeText 촬영 · 늦은 밤이에요. 내일 아침 식후부터 안전하게 시작해요",
                immediateSubtitle = "지금 바로",
            )
        }

        val options = listOf(
            FirstDoseOption(
                slot = FirstDoseSlot.IMMEDIATE_CURRENT_MEAL,
                title = "지금 바로",
                subtitle = advice.immediateSubtitle,
                isRecommended = advice.recommendedSlot == FirstDoseSlot.IMMEDIATE_CURRENT_MEAL,
            ),
            FirstDoseOption(
                slot = FirstDoseSlot.TODAY_DINNER,
                title = "오늘 저녁",
                subtitle = "오후 6:30",
                isRecommended = advice.recommendedSlot == FirstDoseSlot.TODAY_DINNER,
            ),
            FirstDoseOption(
                slot = FirstDoseSlot.TOMORROW_MORNING,
                title = "내일 아침",
                subtitle = "오전 8:00",
                isRecommended = advice.recommendedSlot == FirstDoseSlot.TOMORROW_MORNING,
            ),
        )

        return FirstDoseRecommendation(
            recommendedSlot = advice.recommendedSlot,
            showProximityTooltip = advice.showProximityTooltip,
            tooltipMessage = advice.tooltipMessage,
            options = options,
        )
    }

    fun computeLocalUtcOffsetMinutes(
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): UtcOffsetMinutes {
        val utcMinuteOfDay = ((now.value % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        val localMinuteOfDay = clockTime(localHourMinute.first, localHourMinute.second)
            .inWholeMinutes
            .coerceIn(0L, MINUTES_PER_DAY - 1L)
        var diff = localMinuteOfDay - utcMinuteOfDay
        val halfDayMinutes = HALF_DAY.inWholeMinutes
        if (diff > halfDayMinutes) diff -= MINUTES_PER_DAY
        if (diff < -halfDayMinutes) diff += MINUTES_PER_DAY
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
        val (dayStart, localTimeOfDay) = resolveLocalDayAnchor(now, localHourMinute)

        val dailyOffsets: List<Duration> = when {
            safeDaily == 1 && firstSlot == FirstDoseSlot.TODAY_DINNER -> listOf(DINNER_TIME)
            safeDaily == 1 && firstSlot == FirstDoseSlot.IMMEDIATE_CURRENT_MEAL -> listOf(
                when {
                    localTimeOfDay < MORNING_BUCKET_END -> MORNING_TIME
                    localTimeOfDay < LUNCH_BUCKET_END -> LUNCH_TIME
                    else -> DINNER_TIME
                },
            )
            else -> defaultDurationsForDailyCount(safeDaily)
        }

        val (startDayOffset, startSlotIndex, firstLabel) = when (firstSlot) {
            FirstDoseSlot.IMMEDIATE_CURRENT_MEAL -> {
                val slotIdx = when {
                    safeDaily == 1 -> 0
                    safeDaily == 2 -> if (localTimeOfDay < TWO_DOSE_SPLIT_TIME) 0 else 1
                    safeDaily == 3 -> when {
                        localTimeOfDay < MORNING_BUCKET_END -> 0
                        localTimeOfDay < LUNCH_BUCKET_END -> 1
                        else -> 2
                    }
                    else -> dailyOffsets.indexOfFirst { it >= localTimeOfDay }
                        .takeIf { it >= 0 } ?: dailyOffsets.lastIndex
                }
                val label = "오늘 ${mealNameForTime(localTimeOfDay)}(1회)"
                Triple(0, slotIdx, label)
            }

            FirstDoseSlot.TODAY_DINNER -> Triple(0, dailyOffsets.lastIndex, "오늘 저녁(1회)")
            FirstDoseSlot.TOMORROW_MORNING -> Triple(1, 0, "내일 아침(1회)")
        }

        val alarms = mutableListOf<EpochMinute>()
        var day = startDayOffset
        var idx = startSlotIndex
        repeat(safeTotal) { step ->
            val candidate = if (step == 0 && firstSlot == FirstDoseSlot.IMMEDIATE_CURRENT_MEAL) {
                now
            } else {
                dayStart + day.days + dailyOffsets[idx]
            }
            alarms += candidate
            idx++
            if (idx >= dailyOffsets.size) {
                idx = 0
                day++
            }
        }

        val lastDayTime = resolveLocalDayTime(alarms.last(), dayStart)
        val lastMealName = mealNameForTime(lastDayTime.timeOfDay)
        val dayPrefix = formatRelativeDayPrefix(lastDayTime.dayDelta)

        return DoseAlarmPlan(
            firstSlot = firstSlot,
            totalDoses = safeTotal,
            dailyCount = safeDaily,
            alarmEpochMinutes = alarms,
            firstDoseLabel = firstLabel,
            completionLabel = "$dayPrefix $lastMealName(${safeTotal}회)",
        )
    }

    fun buildCustomAlarmPlan(
        spec: CustomScheduleSpec,
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>? = null,
        earliestAllowed: EpochMinute = now,
    ): DoseAlarmPlan {
        val safeTimes = normalizeDailyTimes(spec)
        val safeDaily = safeTimes.size
        val isUnlimited = spec.isUnlimited
        val safeDays = if (isUnlimited) {
            CustomScheduleSpec.UNLIMITED_ROLLING_HORIZON_DAYS
        } else {
            spec.effectiveFixedDays
        }
        val safeStartOffset = spec.startDayOffset.coerceIn(0, CustomScheduleSpec.MAX_START_DAY_OFFSET)
        val (dayStart, _) = resolveLocalDayAnchor(now, localHourMinute)
        val todayEpochDay = resolveTodayEpochDay(now, localHourMinute)
        val startEpochDay = todayEpochDay + safeStartOffset.toLong()
        val safeWeekdays = (spec.recurrence as? DoseRecurrence.Weekly)
            ?.weekdays
            ?.filter { it in 0..6 }
            ?.toSet()
            ?.ifEmpty { setOf(dayOfWeekSunday0(startEpochDay)) }
        val intervalStep = (spec.recurrence as? DoseRecurrence.IntervalDays)
            ?.intervalDays
            ?.coerceIn(
                CustomScheduleSpec.MIN_INTERVAL_DAYS,
                CustomScheduleSpec.MAX_INTERVAL_DAYS,
            )

        fun isActiveDayIndex(dayIdx: Int): Boolean = when (spec.recurrence) {
            DoseRecurrence.Daily -> true
            is DoseRecurrence.IntervalDays -> {
                val step = intervalStep ?: 1
                dayIdx >= 0 && dayIdx % step == 0
            }
            is DoseRecurrence.Weekly ->
                dayIdx >= 0 && dayOfWeekSunday0(startEpochDay + dayIdx.toLong()) in (safeWeekdays ?: emptySet())
        }

        val cutoff = maxOf(now, earliestAllowed)
        val alarms = mutableListOf<EpochMinute>()
        val safeTotal: Int
        if (isUnlimited) {
            safeTotal = 0
            val maxUnlimitedSlots = safeDays * CustomScheduleSpec.MAX_DAILY_COUNT
            for (dayIdx in 0 until safeDays) {
                if (!isActiveDayIndex(dayIdx)) continue
                val dayFromToday = safeStartOffset + dayIdx
                for (timeOfDay in safeTimes) {
                    if (alarms.size >= maxUnlimitedSlots) break
                    val candidate = dayStart + dayFromToday.days + timeOfDay
                    if (candidate < cutoff) continue
                    alarms += candidate
                }
            }
            if (alarms.isEmpty()) {
                val fallbackSearchDays = CustomScheduleSpec.MAX_INTERVAL_DAYS + MAX_WEEKDAY_LOOKAHEAD_DAYS
                var dayIdx = safeDays
                while (alarms.isEmpty() && dayIdx <= safeDays + fallbackSearchDays) {
                    if (isActiveDayIndex(dayIdx)) {
                        val dayFromToday = safeStartOffset + dayIdx
                        for (timeOfDay in safeTimes) {
                            val candidate = dayStart + dayFromToday.days + timeOfDay
                            if (candidate >= cutoff) {
                                alarms += candidate
                                break
                            }
                        }
                    }
                    dayIdx++
                }
            }
        } else {
            val activeDaysCount = when (spec.recurrence) {
                DoseRecurrence.Daily -> safeDays
                is DoseRecurrence.IntervalDays -> {
                    val step = intervalStep ?: 1
                    ((safeDays - 1) / step) + 1
                }
                is DoseRecurrence.Weekly -> {
                    (0 until safeDays).count { dayIdx -> isActiveDayIndex(dayIdx) }.coerceAtLeast(1)
                }
            }
            safeTotal = (activeDaysCount * safeDaily).coerceAtLeast(1)
            val extraCutoffDays = ((cutoff - dayStart).coerceAtLeast(0L) / MINUTES_PER_DAY).toInt()
            val maxSearchDays = safeDays + extraCutoffDays + CustomScheduleSpec.MAX_INTERVAL_DAYS + MAX_WEEKDAY_LOOKAHEAD_DAYS

            var dayIdx = 0
            while (alarms.size < safeTotal && dayIdx <= maxSearchDays) {
                if (isActiveDayIndex(dayIdx)) {
                    val dayFromToday = safeStartOffset + dayIdx
                    for (timeOfDay in safeTimes) {
                        if (alarms.size >= safeTotal) break
                        val candidate = dayStart + dayFromToday.days + timeOfDay
                        if (candidate < cutoff) continue
                        alarms += candidate
                    }
                }
                dayIdx++
            }
        }
        if (alarms.isEmpty()) {
            alarms += cutoff
        }

        val firstDayTime = resolveLocalDayTime(alarms.first(), dayStart)
        val firstLabel = "${formatRelativeDayPrefix(firstDayTime.dayDelta)} ${
            formatMinuteOfDayKorean(firstDayTime.timeOfDay.inWholeMinutes.toInt())
        }(1회)"
        val completionLabel = if (isUnlimited) {
            "무제한 (계속 반복)"
        } else {
            val lastDayTime = resolveLocalDayTime(alarms.last(), dayStart)
            "${formatRelativeDayPrefix(lastDayTime.dayDelta)} ${
                mealNameForTime(lastDayTime.timeOfDay)
            }(${safeTotal}회)"
        }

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

    fun buildUnlimitedRefillAlarms(
        spec: CustomScheduleSpec,
        lastScheduledAt: EpochMinute?,
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>,
        lastTakenAt: EpochMinute? = null,
        horizonDays: Int = CustomScheduleSpec.UNLIMITED_ROLLING_HORIZON_DAYS,
        refillThresholdDays: Int = CustomScheduleSpec.UNLIMITED_REFILL_THRESHOLD_DAYS,
    ): List<EpochMinute> {
        if (!spec.isUnlimited) return emptyList()
        val safeHorizon = horizonDays.coerceAtLeast(1)
        val safeThreshold = refillThresholdDays.coerceIn(1, safeHorizon)
        val safeTimes = normalizeDailyTimes(spec)
        val (dayStart, _) = resolveLocalDayAnchor(now, localHourMinute)
        val todayEpochDay = resolveTodayEpochDay(now, localHourMinute)
        val lastDay = lastScheduledAt?.let { slot ->
            todayEpochDay + (slot - dayStart).floorDiv(MINUTES_PER_DAY)
        }
        if (lastDay != null && lastDay >= todayEpochDay + safeThreshold.toLong()) {
            return emptyList()
        }

        val horizonEndDay = todayEpochDay + safeHorizon.toLong() - 1L
        val cutoff = maxOf(now, lastScheduledAt?.let { EpochMinute(it.value + 1L) } ?: now)
        val firstCandidateDay = maxOf(todayEpochDay, lastDay ?: todayEpochDay)
        val anchorDay = lastDay ?: todayEpochDay
        val safeWeekdays = (spec.recurrence as? DoseRecurrence.Weekly)
            ?.weekdays
            ?.filter { it in 0..6 }
            ?.toSet()
            ?.ifEmpty { setOf(dayOfWeekSunday0(todayEpochDay)) }
        val intervalStep = (spec.recurrence as? DoseRecurrence.IntervalDays)
            ?.intervalDays
            ?.coerceIn(
                CustomScheduleSpec.MIN_INTERVAL_DAYS,
                CustomScheduleSpec.MAX_INTERVAL_DAYS,
            )
            ?.toLong()

        fun isActiveDay(day: Long): Boolean = when (spec.recurrence) {
            DoseRecurrence.Daily -> true
            is DoseRecurrence.Weekly -> dayOfWeekSunday0(day) in (safeWeekdays ?: emptySet())
            is DoseRecurrence.IntervalDays -> {
                val step = intervalStep ?: 1L
                val diff = day - anchorDay
                diff >= 0L && diff % step == 0L
            }
        }

        val maxSlots = safeHorizon * CustomScheduleSpec.MAX_DAILY_COUNT
        val result = mutableListOf<EpochMinute>()
        var day = firstCandidateDay
        while (day <= horizonEndDay && result.size < maxSlots) {
            if (isActiveDay(day)) {
                val dayDelta = day - todayEpochDay
                for (timeOfDay in safeTimes) {
                    if (result.size >= maxSlots) break
                    val candidate = dayStart + dayDelta.days + timeOfDay
                    if (candidate >= cutoff) {
                        result += candidate
                    }
                }
            }
            day += 1L
        }
        if (lastTakenAt != null && result.isNotEmpty()) {
            var prevTime: EpochMinute = lastTakenAt
            for (i in result.indices) {
                val adjusted = shiftNextAlarmIfTooClose(
                    takenAt = prevTime,
                    scheduledNext = result[i],
                    dailyCount = safeTimes.size,
                )
                if (adjusted <= result[i]) {
                    break
                }
                result[i] = adjusted
                prevTime = adjusted
            }
        }
        return result
    }

    private fun normalizeDailyTimes(spec: CustomScheduleSpec): List<Duration> =
        spec.dailyTimesMinuteOfDay
            .map { it.coerceIn(0, (MINUTES_PER_DAY - 1L).toInt()).minutes }
            .distinct()
            .sorted()
            .ifEmpty { listOf(MORNING_TIME) }
            .take(CustomScheduleSpec.MAX_DAILY_COUNT)

    private fun resolveTodayEpochDay(
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>?,
    ): Long = if (localHourMinute != null) {
        todayLocalEpochDay(now, localHourMinute)
    } else {
        now.value.floorDiv(MINUTES_PER_DAY)
    }

    fun formatRecurrenceSummary(spec: CustomScheduleSpec): String {
        val count = spec.dailyCount
        return when (val r = spec.recurrence) {
            DoseRecurrence.Daily -> "매일 ${count}번"
            is DoseRecurrence.Weekly -> {
                val sorted = r.weekdays.filter { it in 0..6 }.sorted()
                val dayText = when {
                    sorted.isEmpty() -> "주 1회"
                    sorted.size == 1 -> "매주 ${KOREAN_WEEKDAYS[sorted[0]]}요일"
                    else -> "매주 ${sorted.joinToString("·") { KOREAN_WEEKDAYS[it] }}"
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

    fun formatSpecWithTimesSummary(spec: CustomScheduleSpec): String {
        val recurrenceLabel = formatRecurrenceSummary(spec)
        val timesText = spec.dailyTimesMinuteOfDay
            .distinct()
            .sorted()
            .ifEmpty { defaultTimesForDailyCount(spec.dailyCount) }
            .joinToString(" · ") { formatMinuteOfDayKorean(it) }
        return "$recurrenceLabel ($timesText)"
    }

    fun inferSpecFromPendingAlarms(
        pendingAlarms: List<EpochMinute>,
        fallbackDailyCount: Int,
        fallbackTotalDoses: Int,
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): CustomScheduleSpec {
        val safeFallbackDaily = fallbackDailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
        val uniquePending = pendingAlarms.distinct().sorted()
        if (uniquePending.isEmpty()) {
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

        val distinctDays = ArrayList<Long>()
        val minuteFrequency = HashMap<Int, Int>()
        var currentDay = Long.MIN_VALUE
        var slotsOnCurrentDay = 0
        var maxTimesOnSingleDay = 0

        for (epochMin in uniquePending) {
            val localMin = (epochMin + localOffset).value
            val day = localMin.floorDiv(MINUTES_PER_DAY)
            val minuteOfDay = (((localMin % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY).toInt()
            minuteFrequency[minuteOfDay] = (minuteFrequency[minuteOfDay] ?: 0) + 1
            if (day != currentDay) {
                currentDay = day
                distinctDays += day
                slotsOnCurrentDay = 1
            } else {
                slotsOnCurrentDay += 1
            }
            if (slotsOnCurrentDay > maxTimesOnSingleDay) {
                maxTimesOnSingleDay = slotsOnCurrentDay
            }
        }

        val effectiveDaily = maxOf(maxTimesOnSingleDay, safeFallbackDaily)
            .coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)

        // Pick most-frequent daily slots first so one-off '지금 바로' or shifted slots never evict regular dinner time
        val frequentTimes = minuteFrequency.entries
            .sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key })
            .take(effectiveDaily)
            .map { it.key }
            .sorted()

        val times = if (distinctDays.size == 1 && frequentTimes.size < effectiveDaily) {
            (frequentTimes + defaultTimesForDailyCount(effectiveDaily))
                .distinct()
                .sorted()
                .take(effectiveDaily)
        } else {
            frequentTimes.ifEmpty { defaultTimesForDailyCount(effectiveDaily) }
        }

        val startOffset = (distinctDays.first() - todayDay)
            .toInt()
            .coerceIn(0, CustomScheduleSpec.MAX_START_DAY_OFFSET)

        if (distinctDays.size < 2) {
            val estimatedDays = (fallbackTotalDoses / effectiveDaily)
                .coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS)
            return CustomScheduleSpec(
                startDayOffset = startOffset,
                dailyTimesMinuteOfDay = times,
                totalDays = estimatedDays,
                recurrence = DoseRecurrence.Daily,
            )
        }

        val diffs = distinctDays.zipWithNext { a, b -> (b - a).toInt() }
        val distinctDiffs = diffs.distinct()
        return when {
            distinctDiffs == listOf(1) -> CustomScheduleSpec(
                startDayOffset = startOffset,
                dailyTimesMinuteOfDay = times,
                totalDays = (uniquePending.size / effectiveDaily)
                    .coerceAtLeast(1)
                    .coerceAtMost(distinctDays.size)
                    .coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS),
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

    /**
     * Computes the live relative startDayOffset from [pendingAlarms] relative to today's local date.
     * Prevents a persisted historical `startDayOffset` (e.g. `1` saved two days ago) from sticking
     * to "tomorrow" forever when the user later opens schedule editing.
     */
    fun resolveEffectiveStartDayOffset(
        pendingAlarms: List<EpochMinute>,
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): Int {
        val earliestPending = pendingAlarms.minOrNull() ?: return 0
        val (todayStart, _) = resolveLocalDayAnchor(now, localHourMinute)
        val todayDay = todayLocalEpochDay(now, localHourMinute)
        val earliestDay = todayDay + resolveLocalDayTime(earliestPending, todayStart).dayDelta
        return (earliestDay - todayDay)
            .toInt()
            .coerceIn(0, CustomScheduleSpec.MAX_START_DAY_OFFSET)
    }

    fun formatMinuteOfDayKorean(minuteOfDay: Int): String = formatKoreanClockMinute(minuteOfDay)

    fun formatSlotScheduleLabel(
        slotAt: EpochMinute,
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): String {
        val todayStart = now - clockTime(localHourMinute.first, localHourMinute.second)
        val local = resolveLocalDayTime(slotAt, todayStart)
        val dayPrefix = formatRelativeDayPrefix(local.dayDelta)
        val mealLabel = mealNameForTime(local.timeOfDay)
        val clockText = formatMinuteOfDayKorean(local.timeOfDay.inWholeMinutes.toInt())
        return "$dayPrefix $mealLabel · $clockText"
    }

    fun formatTakenTimeLabel(
        takenAt: EpochMinute,
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>,
    ): String {
        val todayStart = now - clockTime(localHourMinute.first, localHourMinute.second)
        val local = resolveLocalDayTime(takenAt, todayStart)
        val dayPrefix = formatRelativeDayPrefix(local.dayDelta)
        val clockText = formatMinuteOfDayKorean(local.timeOfDay.inWholeMinutes.toInt())
        return "$dayPrefix $clockText 복용 완료"
    }

    fun minIntervalFor(dailyCount: Int): Duration = when {
        dailyCount >= 5 -> 2.hours + 30.minutes
        dailyCount == 4 -> 3.hours + 30.minutes
        dailyCount == 3 -> 5.hours
        dailyCount == 2 -> 8.hours
        else -> 18.hours
    }

    /**
     * Deterministic safety minimum interval guard when user taps [방금 먹었어요].
     */
    fun shiftNextAlarmIfTooClose(
        takenAt: EpochMinute,
        scheduledNext: EpochMinute,
        dailyCount: Int,
    ): EpochMinute {
        val earliestSafeMinute = takenAt + minIntervalFor(dailyCount)
        return maxOf(scheduledNext, earliestSafeMinute)
    }

    private fun resolveLocalDayAnchor(
        now: EpochMinute,
        localHourMinute: Pair<Int, Int>?,
    ): Pair<EpochMinute, Duration> {
        val localTimeOfDay: Duration = localHourMinute?.let { (h, m) ->
            clockTime(h, m).inWholeMinutes.coerceIn(0L, MINUTES_PER_DAY - 1L).minutes
        } ?: (((now.value % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY).minutes
        val dayStart = if (localHourMinute != null) {
            now - localTimeOfDay
        } else {
            EpochMinute((now.value / MINUTES_PER_DAY) * MINUTES_PER_DAY)
        }
        return dayStart to localTimeOfDay
    }

    private fun resolveLocalDayTime(
        target: EpochMinute,
        todayStart: EpochMinute,
    ): LocalDayTime {
        val offsetMinutes = target - todayStart
        val dayDelta = floor(offsetMinutes.toDouble() / MINUTES_PER_DAY.toDouble()).toInt()
        val minuteOfDay = ((offsetMinutes % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        return LocalDayTime(dayDelta = dayDelta, timeOfDay = minuteOfDay.minutes)
    }

    private fun formatRelativeDayPrefix(dayDelta: Int): String = when {
        dayDelta == 0 -> "오늘"
        dayDelta == 1 -> "내일"
        dayDelta == -1 -> "어제"
        dayDelta > 1 -> "${dayDelta}일 뒤"
        else -> "${-dayDelta}일 전"
    }

    private fun mealNameForTime(timeOfDay: Duration): String = when {
        timeOfDay < MORNING_BUCKET_END -> "아침"
        timeOfDay < LUNCH_BUCKET_END -> "점심"
        else -> "저녁"
    }

    private data class LocalDayTime(val dayDelta: Int, val timeOfDay: Duration)
    private data class FirstDoseAdvice(
        val recommendedSlot: FirstDoseSlot,
        val showProximityTooltip: Boolean,
        val tooltipMessage: String?,
        val immediateSubtitle: String,
    )
}
