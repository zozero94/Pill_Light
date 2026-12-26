package zero.friends.pilllight.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import zero.friends.pilllight.core.model.CustomScheduleSpec
import zero.friends.pilllight.core.model.DoseRecurrence
import zero.friends.pilllight.core.model.clockTime

private val KOREAN_WEEKDAYS = listOf("일", "월", "화", "수", "목", "금", "토")
private val MINUTES_IN_DAY: Int = 1.days.inWholeMinutes.toInt()
private val MINUTES_IN_HOUR: Int = 1.hours.inWholeMinutes.toInt()
private val DEFAULT_ADDITIONAL_SLOT_GAP_MINUTES: Int = 3.hours.inWholeMinutes.toInt()
private val LATEST_PICKER_MINUTE_OF_DAY: Int = clockTime(23, 55).inWholeMinutes.toInt()

private enum class RecurrenceTab(val label: String) {
    DAILY("매일"),
    WEEKLY("매주"),
    INTERVAL("간격"),
}

/**
 * Pure KMP civil calendar representation computed via Howard Hinnant's algorithm.
 * Avoids `java.time` so `:shared:compileKotlinIosSimulatorArm64` compiles cleanly.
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

private fun isLeapYear(year: Int): Boolean =
    (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)

private fun daysInMonth(year: Int, month: Int): Int = when (month) {
    1, 3, 5, 7, 8, 10, 12 -> 31
    4, 6, 9, 11 -> 30
    2 -> if (isLeapYear(year)) 29 else 28
    else -> 30
}

/** Sunday = 0 .. Saturday = 6 */
private fun dayOfWeekIndex(epochDay: Long): Int = (((epochDay + 4L) % 7L) + 7L).toInt() % 7

private fun formatMonthDayShortKorean(epochDay: Long): String {
    val date = epochDayToCivilDate(epochDay)
    val weekday = KOREAN_WEEKDAYS[dayOfWeekIndex(epochDay)]
    return "${date.month}/${date.day}($weekday)"
}

private fun formatScheduleTimeKorean(minuteOfDay: Int): String {
    val clamped = ((minuteOfDay % MINUTES_IN_DAY) + MINUTES_IN_DAY) % MINUTES_IN_DAY
    val hour24 = clamped / MINUTES_IN_HOUR
    val minute = clamped % MINUTES_IN_HOUR
    val period = if (hour24 < 12) "오전" else "오후"
    val displayHour = when {
        hour24 == 0 -> 12
        hour24 > 12 -> hour24 - 12
        else -> hour24
    }
    return "$period ${displayHour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
}

private fun defaultSlotTimes(count: Int): List<Int> = when (count.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)) {
    1 -> listOf(clockTime(8))
    2 -> listOf(clockTime(8), clockTime(18, 30))
    3 -> listOf(clockTime(8), clockTime(12, 30), clockTime(18, 30))
    4 -> listOf(clockTime(8), clockTime(12, 30), clockTime(17, 30), clockTime(22))
    5 -> listOf(clockTime(7), clockTime(11), clockTime(15), clockTime(19), clockTime(23))
    else -> listOf(clockTime(7), clockTime(10), clockTime(13), clockTime(16), clockTime(19), clockTime(22))
}.map { it.inWholeMinutes.toInt() }

private fun computeWindowSummary(
    startEpochDay: Long,
    totalDays: Int,
    dailyCount: Int,
    recurrence: DoseRecurrence,
): Pair<Long, Int> {
    val safeDays = totalDays.coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS)
    val safeDaily = dailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
    return when (recurrence) {
        DoseRecurrence.Daily -> {
            val endDay = startEpochDay + (safeDays - 1).toLong()
            endDay to (safeDays * safeDaily)
        }
        is DoseRecurrence.IntervalDays -> {
            val step = recurrence.intervalDays.coerceIn(
                CustomScheduleSpec.MIN_INTERVAL_DAYS,
                CustomScheduleSpec.MAX_INTERVAL_DAYS,
            )
            val occurrences = ((safeDays - 1) / step) + 1
            val lastDay = startEpochDay + ((occurrences - 1) * step).toLong()
            lastDay to (occurrences * safeDaily)
        }
        is DoseRecurrence.Weekly -> {
            val safeWeekdays = recurrence.weekdays
                .filter { it in 0..6 }
                .toSet()
                .ifEmpty { setOf(dayOfWeekIndex(startEpochDay)) }
            val matchingDays = (0 until safeDays)
                .map { startEpochDay + it.toLong() }
                .filter { dayOfWeekIndex(it) in safeWeekdays }
            if (matchingDays.isNotEmpty()) {
                matchingDays.last() to (matchingDays.size * safeDaily)
            } else {
                val nextMatch = (0..7)
                    .map { startEpochDay + it.toLong() }
                    .first { dayOfWeekIndex(it) in safeWeekdays }
                nextMatch to safeDaily
            }
        }
    }
}

/**
 * Unified 2-card custom schedule screen matching Stitch `3c08c37f08384655b29a8836c6068cfc` (without top prefill badge).
 * Card 1 (`언제부터 얼마나`) and Card 2 (`반복과 알림 시간`) maintain a single fixed structure across `매일 | 매주 | 간격`.
 */
@Composable
fun YakCustomScheduleScreen(
    todayEpochDay: Long,
    initialSpec: CustomScheduleSpec = CustomScheduleSpec(),
    onApply: (CustomScheduleSpec) -> Unit,
    onBack: () -> Unit,
) {
    val focusManager = LocalFocusManager.current

    var startDayOffset by remember(initialSpec) {
        mutableIntStateOf(initialSpec.startDayOffset.coerceIn(0, CustomScheduleSpec.MAX_START_DAY_OFFSET))
    }
    var totalDays by remember(initialSpec) {
        mutableIntStateOf(initialSpec.totalDays.coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS))
    }
    var selectedTab by remember(initialSpec) {
        mutableStateOf(
            when (initialSpec.recurrence) {
                DoseRecurrence.Daily -> RecurrenceTab.DAILY
                is DoseRecurrence.Weekly -> RecurrenceTab.WEEKLY
                is DoseRecurrence.IntervalDays -> RecurrenceTab.INTERVAL
            },
        )
    }
    var selectedWeekdays by remember(initialSpec, todayEpochDay) {
        val initialSet = (initialSpec.recurrence as? DoseRecurrence.Weekly)?.weekdays
            ?.filter { it in 0..6 }
            ?.toSet()
            .orEmpty()
        mutableStateOf(
            initialSet.ifEmpty { setOf(dayOfWeekIndex(todayEpochDay + startDayOffset.toLong())) },
        )
    }
    var intervalDays by remember(initialSpec) {
        val initStep = (initialSpec.recurrence as? DoseRecurrence.IntervalDays)?.intervalDays ?: 2
        mutableIntStateOf(
            initStep.coerceIn(CustomScheduleSpec.MIN_INTERVAL_DAYS, CustomScheduleSpec.MAX_INTERVAL_DAYS),
        )
    }
    var dailyCount by remember(initialSpec) {
        mutableIntStateOf(initialSpec.dailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT))
    }
    val times = remember(initialSpec) {
        mutableStateListOf<Int>().apply {
            val seed = initialSpec.dailyTimesMinuteOfDay.take(CustomScheduleSpec.MAX_DAILY_COUNT)
            val defaults = defaultSlotTimes(CustomScheduleSpec.MAX_DAILY_COUNT)
            addAll(seed)
            val presetForSeed = defaultSlotTimes(seed.size.coerceAtLeast(1))
            while (size < CustomScheduleSpec.MAX_DAILY_COUNT) {
                add(defaults[size])
            }
            if (seed == presetForSeed) {
                // Keep clean spacing when user later changes dailyCount
            }
        }
    }

    var showCalendarDialog by remember { mutableStateOf(false) }
    var editingSlotIndex by remember { mutableStateOf<Int?>(null) }

    val startEpochDay = todayEpochDay + startDayOffset.toLong()
    val activeRecurrence: DoseRecurrence = when (selectedTab) {
        RecurrenceTab.DAILY -> DoseRecurrence.Daily
        RecurrenceTab.WEEKLY -> DoseRecurrence.Weekly(
            selectedWeekdays.ifEmpty { setOf(dayOfWeekIndex(startEpochDay)) },
        )
        RecurrenceTab.INTERVAL -> DoseRecurrence.IntervalDays(intervalDays)
    }
    val (endEpochDay, totalScheduledDoses) = computeWindowSummary(
        startEpochDay = startEpochDay,
        totalDays = totalDays,
        dailyCount = dailyCount,
        recurrence = activeRecurrence,
    )

    fun updateDailyCount(nextCount: Int) {
        val clamped = nextCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
        if (clamped == dailyCount) return
        val prevDefaults = defaultSlotTimes(dailyCount)
        val currentActive = times.take(dailyCount)
        val nextDefaults = defaultSlotTimes(clamped)
        if (currentActive == prevDefaults) {
            nextDefaults.forEachIndexed { idx, value -> times[idx] = value }
        } else if (clamped > dailyCount) {
            for (idx in dailyCount until clamped) {
                val candidate = nextDefaults[idx]
                times[idx] = if (candidate > times[idx - 1]) {
                    candidate
                } else {
                    (times[idx - 1] + DEFAULT_ADDITIONAL_SLOT_GAP_MINUTES)
                        .coerceAtMost(LATEST_PICKER_MINUTE_OF_DAY)
                }
            }
        }
        dailyCount = clamped
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(YakColors.CanvasBg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .imePadding()
            .pointerInput(Unit) {},
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Top Bar (60dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 60.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) {
                            focusManager.clearFocus()
                            onBack()
                        }
                        .semantics { contentDescription = "뒤로가기" },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "‹",
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Medium,
                        color = YakColors.TextPrimary,
                    )
                }
                Text(
                    text = "복용 일정 설정",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = YakColors.TextPrimary,
                )
            }

            // Scrollable 2-Card Body
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Card 1: 언제부터 얼마나 (Fixed structure across all tabs)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(YakColors.CardWhite)
                        .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = "언제부터 얼마나",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = YakColors.TextPrimary,
                    )

                    // 3-Column Reference Date Strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(YakColors.SafeGreenTint)
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "기준일 오늘",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = YakColors.TextSecondary,
                                maxLines = 1,
                            )
                            Text(
                                text = formatMonthDayShortKorean(todayEpochDay),
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = YakColors.TextPrimary,
                                maxLines = 1,
                            )
                        }

                        Text(
                            text = "→",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.TextMuted,
                        )

                        Column(
                            modifier = Modifier
                                .weight(1.18f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(YakColors.CardWhite)
                                .border(1.5.dp, YakColors.SafeGreen, RoundedCornerShape(10.dp))
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "시작일",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = YakColors.OnSafeGreenTint,
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(YakColors.SafeGreenTint)
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        text = if (startDayOffset == 0) "오늘" else "+${startDayOffset}일",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = YakColors.OnSafeGreenTint,
                                    )
                                }
                            }
                            Text(
                                text = formatMonthDayShortKorean(startEpochDay),
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = YakColors.OnSafeGreenTint,
                                maxLines = 1,
                            )
                        }

                        Text(
                            text = "→",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.SafeGreenDark,
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "종료 예정",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = YakColors.OnSafeGreenTint,
                                maxLines = 1,
                            )
                            Text(
                                text = formatMonthDayShortKorean(endEpochDay),
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = YakColors.OnSafeGreenTint,
                                maxLines = 1,
                            )
                        }
                    }

                    // 1-Row Start Date Selector: 오늘 · 내일 · 달력 ›
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(0 to "오늘", 1 to "내일").forEach { (offset, label) ->
                            val selected = startDayOffset == offset
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) YakColors.SafeGreen else YakColors.CanvasBg)
                                    .border(
                                        1.dp,
                                        if (selected) YakColors.SafeGreen else YakColors.BorderSubtle,
                                        RoundedCornerShape(12.dp),
                                    )
                                    .clickable(role = Role.Button) {
                                        focusManager.clearFocus()
                                        startDayOffset = offset
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) Color.White else YakColors.TextSecondary,
                                    maxLines = 1,
                                )
                            }
                        }

                        val calendarSelected = startDayOffset >= 2
                        Box(
                            modifier = Modifier
                                .weight(1.15f)
                                .heightIn(min = 44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (calendarSelected) YakColors.SafeGreenTint else YakColors.CardWhite)
                                .border(
                                    width = if (calendarSelected) 1.5.dp else 1.dp,
                                    color = if (calendarSelected) YakColors.SafeGreen else YakColors.BorderSubtle,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .clickable(role = Role.Button) {
                                    focusManager.clearFocus()
                                    showCalendarDialog = true
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (calendarSelected) {
                                    "${formatMonthDayShortKorean(startEpochDay)} ›"
                                } else {
                                    "달력 ›"
                                },
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (calendarSelected) YakColors.OnSafeGreenTint else YakColors.TextPrimary,
                                maxLines = 1,
                            )
                        }
                    }

                    // 1-Row Fixed Duration Direct-Input Stepper
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "투약 일수",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.TextPrimary,
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(YakColors.SafeGreenTint)
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = "총 ${totalScheduledDoses}회",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = YakColors.OnSafeGreenTint,
                                )
                            }
                        }

                        DirectNumberStepper(
                            value = totalDays,
                            min = 1,
                            max = CustomScheduleSpec.MAX_TOTAL_DAYS,
                            unit = "일",
                            onValueChange = { totalDays = it },
                        )
                    }
                }

                // Card 2: 반복과 알림 시간 (Fixed structure, only 1 sub-row changes per tab)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(YakColors.CardWhite)
                        .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = "반복과 알림 시간",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = YakColors.TextPrimary,
                    )

                    // 3-Segment Recurrence Tab: 매일 | 매주 | 간격
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(YakColors.SoftSurfaceChip)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        RecurrenceTab.entries.forEach { tab ->
                            val selected = selectedTab == tab
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 40.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (selected) YakColors.SafeGreen else Color.Transparent)
                                    .clickable(role = Role.Button) {
                                        focusManager.clearFocus()
                                        if (tab == RecurrenceTab.WEEKLY && selectedWeekdays.isEmpty()) {
                                            selectedWeekdays = setOf(dayOfWeekIndex(startEpochDay))
                                        }
                                        selectedTab = tab
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = tab.label,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) Color.White else YakColors.TextSecondary,
                                )
                            }
                        }
                    }

                    // Tab-specific 1-row sub-control
                    when (selectedTab) {
                        RecurrenceTab.DAILY -> Unit

                        RecurrenceTab.WEEKLY -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                KOREAN_WEEKDAYS.forEachIndexed { weekdayIdx, dayLabel ->
                                    val selected = weekdayIdx in selectedWeekdays
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 42.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (selected) YakColors.SafeGreen else YakColors.SoftSurfaceChip,
                                            )
                                            .clickable(role = Role.Button) {
                                                focusManager.clearFocus()
                                                selectedWeekdays = if (selected && selectedWeekdays.size > 1) {
                                                    selectedWeekdays - weekdayIdx
                                                } else {
                                                    selectedWeekdays + weekdayIdx
                                                }
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = dayLabel,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (selected) Color.White else YakColors.TextSecondary,
                                        )
                                    }
                                }
                            }
                        }

                        RecurrenceTab.INTERVAL -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "복용 간격",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = YakColors.TextPrimary,
                                )
                                DirectNumberStepper(
                                    value = intervalDays,
                                    min = CustomScheduleSpec.MIN_INTERVAL_DAYS,
                                    max = CustomScheduleSpec.MAX_INTERVAL_DAYS,
                                    unit = "일마다",
                                    onValueChange = { intervalDays = it },
                                )
                            }
                        }
                    }

                    // Fixed Daily Count Direct-Input Stepper (1..6)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "하루 복용 횟수",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.TextPrimary,
                        )
                        DirectNumberStepper(
                            value = dailyCount,
                            min = 1,
                            max = CustomScheduleSpec.MAX_DAILY_COUNT,
                            unit = "번",
                            onValueChange = ::updateDailyCount,
                        )
                    }

                    // Fixed Alarm Time Rows
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (idx in 0 until dailyCount) {
                            val minuteOfDay = times[idx]
                            val slotName = alarmSlotLabel(dailyCount, idx)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(YakColors.CanvasBg)
                                    .border(1.dp, YakColors.DividerSubtle, RoundedCornerShape(14.dp))
                                    .clickable(role = Role.Button) {
                                        focusManager.clearFocus()
                                        editingSlotIndex = idx
                                    }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = slotName,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = YakColors.TextPrimary,
                                )
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 36.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(YakColors.CardWhite)
                                        .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(999.dp))
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "${formatScheduleTimeKorean(minuteOfDay)} ›",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = YakColors.TextPrimary,
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
            }

            // Pinned Bottom Apply CTA ("적용")
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(YakColors.CanvasBg)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                Button(
                    onClick = {
                        focusManager.clearFocus()
                        val activeTimes = times.take(dailyCount).distinct().sorted()
                        onApply(
                            CustomScheduleSpec(
                                startDayOffset = startDayOffset,
                                dailyTimesMinuteOfDay = activeTimes,
                                totalDays = totalDays,
                                recurrence = activeRecurrence,
                            ),
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .testTag(YakTestTags.CUSTOM_SCHEDULE_APPLY_BTN),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = YakColors.SafeGreen,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(
                        text = "적용",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }

    if (showCalendarDialog) {
        MonthlyCalendarDialog(
            todayEpochDay = todayEpochDay,
            selectedEpochDay = startEpochDay,
            maxEpochDay = todayEpochDay + CustomScheduleSpec.MAX_START_DAY_OFFSET.toLong(),
            onSelectDate = { pickedEpochDay ->
                val nextOffset = (pickedEpochDay - todayEpochDay)
                    .toInt()
                    .coerceIn(0, CustomScheduleSpec.MAX_START_DAY_OFFSET)
                if (selectedTab == RecurrenceTab.WEEKLY && selectedWeekdays.size == 1) {
                    val prevStartWeekday = dayOfWeekIndex(startEpochDay)
                    if (selectedWeekdays.single() == prevStartWeekday) {
                        selectedWeekdays = setOf(dayOfWeekIndex(pickedEpochDay))
                    }
                }
                startDayOffset = nextOffset
                showCalendarDialog = false
            },
            onDismiss = { showCalendarDialog = false },
        )
    }

    editingSlotIndex?.let { slotIdx ->
        val slotLabel = alarmSlotLabel(dailyCount, slotIdx)
        TimePickerDialog(
            title = "$slotLabel 알림 시간",
            initialMinuteOfDay = times[slotIdx],
            onConfirm = { pickedMinute ->
                times[slotIdx] = pickedMinute
                editingSlotIndex = null
            },
            onDismiss = { editingSlotIndex = null },
        )
    }
}

@Composable
private fun DirectNumberStepper(
    value: Int,
    min: Int,
    max: Int,
    unit: String,
    onValueChange: (Int) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var textValue by remember { mutableStateOf(value.toString()) }
    var isFocused by remember { mutableStateOf(false) }

    LaunchedEffect(value, isFocused) {
        if (!isFocused) {
            textValue = value.toString()
        }
    }

    val maxDigits = max.toString().length

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepperCircleButton(
            label = "−",
            enabled = value > min,
            onClick = {
                focusManager.clearFocus()
                val next = (value - 1).coerceIn(min, max)
                textValue = next.toString()
                onValueChange(next)
            },
        )

        Box(
            modifier = Modifier
                .widthIn(min = 54.dp)
                .heightIn(min = 40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(YakColors.CardWhite)
                .border(
                    width = if (isFocused) 1.5.dp else 1.2.dp,
                    color = if (isFocused) YakColors.SafeGreen else YakColors.SafeGreen.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(10.dp),
                )
                .padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            BasicTextField(
                value = textValue,
                onValueChange = { raw ->
                    val digitsOnly = raw.filter { it.isDigit() }.take(maxDigits)
                    textValue = digitsOnly
                    digitsOnly.toIntOrNull()?.let { parsed ->
                        onValueChange(parsed.coerceIn(min, max))
                    }
                },
                singleLine = true,
                textStyle = TextStyle(
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = YakColors.TextPrimary,
                    textAlign = TextAlign.Center,
                ),
                cursorBrush = SolidColor(YakColors.SafeGreen),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = { focusManager.clearFocus() },
                ),
                modifier = Modifier
                    .widthIn(min = 32.dp)
                    .onFocusChanged { focusState ->
                        val wasFocused = isFocused
                        isFocused = focusState.isFocused
                        if (wasFocused && !focusState.isFocused) {
                            val settled = textValue.toIntOrNull()?.coerceIn(min, max) ?: value.coerceIn(min, max)
                            textValue = settled.toString()
                            onValueChange(settled)
                        }
                    },
            )
        }

        Text(
            text = unit,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = YakColors.TextSecondary,
        )

        StepperCircleButton(
            label = "+",
            enabled = value < max,
            onClick = {
                focusManager.clearFocus()
                val next = (value + 1).coerceIn(min, max)
                textValue = next.toString()
                onValueChange(next)
            },
        )
    }
}

@Composable
private fun MonthlyCalendarDialog(
    todayEpochDay: Long,
    selectedEpochDay: Long,
    maxEpochDay: Long,
    onSelectDate: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val todayDate = remember(todayEpochDay) { epochDayToCivilDate(todayEpochDay) }
    val maxDate = remember(maxEpochDay) { epochDayToCivilDate(maxEpochDay) }
    val selectedDate = remember(selectedEpochDay) { epochDayToCivilDate(selectedEpochDay) }

    var displayedMonthIndex by remember(selectedEpochDay) {
        mutableIntStateOf(selectedDate.monthIndex.coerceIn(todayDate.monthIndex, maxDate.monthIndex))
    }
    val displayYear = displayedMonthIndex / 12
    val displayMonth = (displayedMonthIndex % 12) + 1
    val daysCount = daysInMonth(displayYear, displayMonth)
    val firstDayEpoch = civilDateToEpochDay(displayYear, displayMonth, 1)
    val leadingBlanks = dayOfWeekIndex(firstDayEpoch)
    val canPrev = displayedMonthIndex > todayDate.monthIndex
    val canNext = displayedMonthIndex < maxDate.monthIndex

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(YakColors.CardWhite)
                .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(24.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(YakColors.CanvasBg)
                        .clickable(enabled = canPrev, role = Role.Button) { displayedMonthIndex -= 1 },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "‹",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (canPrev) YakColors.TextPrimary else YakColors.TextMuted.copy(alpha = 0.4f),
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "${displayYear}년 ${displayMonth}월",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = YakColors.TextPrimary,
                    )
                    Text(
                        text = "기준일 오늘 ${formatMonthDayShortKorean(todayEpochDay)}",
                        fontSize = 11.5.sp,
                        color = YakColors.TextSecondary,
                    )
                }

                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(YakColors.CanvasBg)
                        .clickable(enabled = canNext, role = Role.Button) { displayedMonthIndex += 1 },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "›",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (canNext) YakColors.TextPrimary else YakColors.TextMuted.copy(alpha = 0.4f),
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                KOREAN_WEEKDAYS.forEachIndexed { idx, dayName ->
                    Text(
                        text = dayName,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = when (idx) {
                            0 -> YakColors.DangerRed
                            6 -> Color(0xFF2563EB)
                            else -> YakColors.TextMuted
                        },
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            val totalCells = leadingBlanks + daysCount
            val rowCount = (totalCells + 6) / 7
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (row in 0 until rowCount) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        for (col in 0 until 7) {
                            val cellIndex = row * 7 + col
                            val dayNum = cellIndex - leadingBlanks + 1
                            if (dayNum < 1 || dayNum > daysCount) {
                                Spacer(modifier = Modifier.weight(1f).height(44.dp))
                            } else {
                                val cellEpoch = firstDayEpoch + (dayNum - 1).toLong()
                                val enabled = cellEpoch in todayEpochDay..maxEpochDay
                                val isToday = cellEpoch == todayEpochDay
                                val isSelected = cellEpoch == selectedEpochDay

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            when {
                                                isSelected -> YakColors.SafeGreen
                                                isToday -> YakColors.SafeGreenTint
                                                else -> Color.Transparent
                                            },
                                        )
                                        .border(
                                            width = if (isToday && !isSelected) 1.dp else 0.dp,
                                            color = if (isToday && !isSelected) YakColors.SafeGreen else Color.Transparent,
                                            shape = RoundedCornerShape(12.dp),
                                        )
                                        .clickable(enabled = enabled, role = Role.Button) {
                                            onSelectDate(cellEpoch)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = dayNum.toString(),
                                            fontSize = 14.sp,
                                            fontWeight = if (isSelected || isToday) FontWeight.ExtraBold else FontWeight.SemiBold,
                                            color = when {
                                                isSelected -> Color.White
                                                !enabled -> YakColors.TextMuted.copy(alpha = 0.45f)
                                                isToday -> YakColors.OnSafeGreenTint
                                                else -> YakColors.TextPrimary
                                            },
                                        )
                                        if (isToday) {
                                            Text(
                                                text = "오늘",
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isSelected) Color.White else YakColors.OnSafeGreenTint,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(YakColors.SoftSurfaceChip)
                    .clickable(role = Role.Button, onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "닫기",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun TimePickerDialog(
    title: String,
    initialMinuteOfDay: Int,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val clamped = ((initialMinuteOfDay % MINUTES_IN_DAY) + MINUTES_IN_DAY) % MINUTES_IN_DAY
    val initHour24 = clamped / MINUTES_IN_HOUR
    val initMinute = ((clamped % MINUTES_IN_HOUR) / 5) * 5

    var isPm by remember(initialMinuteOfDay) { mutableStateOf(initHour24 >= 12) }
    var hour12 by remember(initialMinuteOfDay) {
        mutableIntStateOf(
            when {
                initHour24 == 0 -> 12
                initHour24 > 12 -> initHour24 - 12
                else -> initHour24
            },
        )
    }
    var minute by remember(initialMinuteOfDay) { mutableIntStateOf(initMinute) }

    val selectedHour24 = when {
        !isPm && hour12 == 12 -> 0
        isPm && hour12 == 12 -> 12
        isPm -> hour12 + 12
        else -> hour12
    }
    val selectedMinuteOfDay = clockTime(selectedHour24, minute).inWholeMinutes.toInt()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(YakColors.CardWhite)
                .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(24.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.TextSecondary,
                )
                Text(
                    text = formatScheduleTimeKorean(selectedMinuteOfDay),
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = YakColors.OnSafeGreenTint,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(YakColors.CanvasBg)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(false to "오전", true to "오후").forEach { (pmOption, label) ->
                    val selected = isPm == pmOption
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) YakColors.SafeGreen else Color.Transparent)
                            .clickable(role = Role.Button) { isPm = pmOption },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) Color.White else YakColors.TextSecondary,
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "시",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.TextMuted,
                )
                val hours = (1..12).toList()
                hours.chunked(4).forEach { rowHours ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        rowHours.forEach { h ->
                            val selected = hour12 == h
                            PickerGridChip(
                                label = "${h}시",
                                selected = selected,
                                onClick = { hour12 = h },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "분",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.TextMuted,
                )
                val minutes = (0..55 step 5).toList()
                minutes.chunked(4).forEach { rowMins ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        rowMins.forEach { m ->
                            val selected = minute == m
                            PickerGridChip(
                                label = "${m.toString().padStart(2, '0')}분",
                                selected = selected,
                                onClick = { minute = m },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(YakColors.SoftSurfaceChip)
                        .clickable(role = Role.Button, onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "취소",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = YakColors.TextSecondary,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(YakColors.SafeGreen)
                        .clickable(role = Role.Button) { onConfirm(selectedMinuteOfDay) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "확인",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun PickerGridChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) YakColors.SafeGreenTint else YakColors.CanvasBg)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) YakColors.SafeGreen else YakColors.BorderSubtle,
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = if (selected) YakColors.OnSafeGreenTint else YakColors.TextPrimary,
        )
    }
}

@Composable
private fun StepperCircleButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .sizeIn(minWidth = 38.dp, minHeight = 38.dp)
            .clip(CircleShape)
            .background(if (enabled) YakColors.SoftSurfaceChip else YakColors.SoftSurfaceChip.copy(alpha = 0.45f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = if (enabled) YakColors.TextPrimary else YakColors.TextMuted,
        )
    }
}

private fun alarmSlotLabel(dailyCount: Int, idx: Int): String = when {
    dailyCount == 1 -> "1회차 (아침)"
    dailyCount == 2 && idx == 0 -> "1회차 (아침)"
    dailyCount == 2 -> "2회차 (저녁)"
    dailyCount == 3 && idx == 0 -> "1회차 (아침)"
    dailyCount == 3 && idx == 1 -> "2회차 (점심)"
    dailyCount == 3 -> "3회차 (저녁)"
    dailyCount == 4 && idx == 0 -> "1회차 (아침)"
    dailyCount == 4 && idx == 1 -> "2회차 (점심)"
    dailyCount == 4 && idx == 2 -> "3회차 (저녁)"
    dailyCount == 4 -> "4회차 (취침 전)"
    else -> "${idx + 1}회차"
}
