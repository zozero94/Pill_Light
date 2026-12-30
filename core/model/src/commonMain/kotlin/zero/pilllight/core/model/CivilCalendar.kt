package zero.pilllight.core.model

import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours

val KOREAN_WEEKDAYS: List<String> = listOf("일", "월", "화", "수", "목", "금", "토")

private val MINUTES_IN_DAY_INT: Int = 1.days.inWholeMinutes.toInt()
private val MINUTES_IN_HOUR_INT: Int = 1.hours.inWholeMinutes.toInt()

/**
 * Pure KMP proleptic Gregorian civil calendar representation (Howard Hinnant's algorithm).
 */
data class CivilDate(
    val year: Int,
    val month: Int,
    val day: Int,
) {
    val monthIndex: Int get() = year * 12 + (month - 1)
}

fun epochDayToCivilDate(epochDay: Long): CivilDate {
    val z = epochDay + 719468L
    val era = (if (z >= 0L) z else z - 146096L) / 146097L
    val doe = z - era * 146097L
    val yoe = (doe - doe / 1460L + doe / 36524L - doe / 146096L) / 365L
    var y = yoe + era * 400L
    val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
    val mp = (5L * doy + 2L) / 153L
    val d = doy - (153L * mp + 2L) / 5L + 1L
    val m = mp + if (mp < 10L) 3L else -9L
    if (m <= 2L) y += 1L
    return CivilDate(year = y.toInt(), month = m.toInt(), day = d.toInt())
}

fun civilDateToEpochDay(year: Int, month: Int, day: Int): Long {
    val y = (year - if (month <= 2) 1 else 0).toLong()
    val era = (if (y >= 0L) y else y - 399L) / 400L
    val yoe = y - era * 400L
    val m = month.toLong()
    val doy = (153L * (m + if (m > 2L) -3L else 9L) + 2L) / 5L + day.toLong() - 1L
    val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
    return era * 146097L + doe - 719468L
}

fun isLeapCivilYear(year: Int): Boolean =
    (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)

fun daysInCivilMonth(year: Int, month: Int): Int = when (month) {
    1, 3, 5, 7, 8, 10, 12 -> 31
    4, 6, 9, 11 -> 30
    2 -> if (isLeapCivilYear(year)) 29 else 28
    else -> 30
}

/** Sunday = 0 .. Saturday = 6 */
fun dayOfWeekSunday0(epochDay: Long): Int = (((epochDay + 4L) % 7L) + 7L).toInt() % 7

fun formatMonthDayShortKorean(epochDay: Long): String {
    val date = epochDayToCivilDate(epochDay)
    val weekday = KOREAN_WEEKDAYS[dayOfWeekSunday0(epochDay)]
    return "${date.month}/${date.day}($weekday)"
}

fun formatKoreanClockMinute(minuteOfDay: Int, padHour: Boolean = false): String {
    val clamped = ((minuteOfDay % MINUTES_IN_DAY_INT) + MINUTES_IN_DAY_INT) % MINUTES_IN_DAY_INT
    val hour24 = clamped / MINUTES_IN_HOUR_INT
    val minute = clamped % MINUTES_IN_HOUR_INT
    val period = if (hour24 < 12) "오전" else "오후"
    val displayHour = when {
        hour24 == 0 -> 12
        hour24 > 12 -> hour24 - 12
        else -> hour24
    }
    val hourText = if (padHour) displayHour.toString().padStart(2, '0') else displayHour.toString()
    return "$period $hourText:${minute.toString().padStart(2, '0')}"
}

fun defaultSlotDurationsForDailyCount(dailyCount: Int): List<Duration> =
    when (dailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)) {
        1 -> listOf(clockTime(8))
        2 -> listOf(clockTime(8), clockTime(18, 30))
        3 -> listOf(clockTime(8), clockTime(12, 30), clockTime(18, 30))
        4 -> listOf(clockTime(8), clockTime(12, 30), clockTime(17, 30), clockTime(22))
        5 -> listOf(clockTime(7), clockTime(11), clockTime(15), clockTime(19), clockTime(23))
        else -> listOf(clockTime(7), clockTime(10), clockTime(13), clockTime(16), clockTime(19), clockTime(22))
    }

fun defaultSlotMinutesForDailyCount(dailyCount: Int): List<Int> =
    defaultSlotDurationsForDailyCount(dailyCount).map { it.inWholeMinutes.toInt() }

data class ScheduleWindowPreview(
    val startEpochDay: Long,
    val endEpochDay: Long,
    val totalDoses: Int,
    val isUnlimited: Boolean = false,
)

/**
 * Single source of truth for previewing a [CustomScheduleSpec]'s date span and exact total dose count
 * anchored on [todayEpochDay] in O(1) without allocating per-day lists.
 */
fun CustomScheduleSpec.evaluateWindowPreview(todayEpochDay: Long): ScheduleWindowPreview {
    val safeStartOffset = startDayOffset.coerceIn(0, CustomScheduleSpec.MAX_START_DAY_OFFSET)
    val startDay = todayEpochDay + safeStartOffset.toLong()
    if (isUnlimited) {
        return ScheduleWindowPreview(
            startEpochDay = startDay,
            endEpochDay = startDay,
            totalDoses = 0,
            isUnlimited = true,
        )
    }
    val safeDays = effectiveFixedDays
    val safeDaily = dailyTimesMinuteOfDay
        .map { ((it % MINUTES_IN_DAY_INT) + MINUTES_IN_DAY_INT) % MINUTES_IN_DAY_INT }
        .distinct()
        .size
        .coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)

    return when (val r = recurrence) {
        DoseRecurrence.Daily -> ScheduleWindowPreview(
            startEpochDay = startDay,
            endEpochDay = startDay + (safeDays - 1).toLong(),
            totalDoses = safeDays * safeDaily,
        )
        is DoseRecurrence.IntervalDays -> {
            val step = r.intervalDays.coerceIn(
                CustomScheduleSpec.MIN_INTERVAL_DAYS,
                CustomScheduleSpec.MAX_INTERVAL_DAYS,
            )
            val occurrences = ((safeDays - 1) / step) + 1
            ScheduleWindowPreview(
                startEpochDay = startDay,
                endEpochDay = startDay + ((occurrences - 1) * step).toLong(),
                totalDoses = occurrences * safeDaily,
            )
        }
        is DoseRecurrence.Weekly -> {
            val safeWeekdays = r.weekdays
                .filter { it in 0..6 }
                .toSet()
                .ifEmpty { setOf(dayOfWeekSunday0(startDay)) }
            val fullWeeks = safeDays / 7
            val remDays = safeDays % 7
            var remMatches = 0
            for (d in 0 until remDays) {
                if (dayOfWeekSunday0(startDay + d.toLong()) in safeWeekdays) {
                    remMatches += 1
                }
            }
            val totalMatches = fullWeeks * safeWeekdays.size + remMatches
            if (totalMatches > 0) {
                var lastMatchingDay = startDay + (safeDays - 1).toLong()
                while (lastMatchingDay > startDay && dayOfWeekSunday0(lastMatchingDay) !in safeWeekdays) {
                    lastMatchingDay -= 1L
                }
                ScheduleWindowPreview(
                    startEpochDay = startDay,
                    endEpochDay = lastMatchingDay,
                    totalDoses = totalMatches * safeDaily,
                )
            } else {
                var nextMatch = startDay
                for (d in 0..7) {
                    val cand = startDay + d.toLong()
                    if (dayOfWeekSunday0(cand) in safeWeekdays) {
                        nextMatch = cand
                        break
                    }
                }
                ScheduleWindowPreview(
                    startEpochDay = startDay,
                    endEpochDay = nextMatch,
                    totalDoses = safeDaily,
                )
            }
        }
    }
}

/**
 * Returns true if at least one slot in [dailyTimesMinuteOfDay] is strictly ahead of
 * [currentMinuteOfDay] today. Returns true when [currentMinuteOfDay] is null.
 */
fun hasRemainingSlotToday(
    dailyTimesMinuteOfDay: List<Int>,
    currentMinuteOfDay: Int?,
): Boolean {
    if (currentMinuteOfDay == null) return true
    return dailyTimesMinuteOfDay.any { it > currentMinuteOfDay }
}
