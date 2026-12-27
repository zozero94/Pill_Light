package zero.friends.pilllight.core.designsystem

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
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
import kotlinx.coroutines.launch
import zero.friends.pilllight.core.model.CustomScheduleSpec
import zero.friends.pilllight.core.model.DoseRecurrence
import zero.friends.pilllight.core.model.KOREAN_WEEKDAYS
import zero.friends.pilllight.core.model.civilDateToEpochDay
import zero.friends.pilllight.core.model.clockTime
import zero.friends.pilllight.core.model.dayOfWeekSunday0
import zero.friends.pilllight.core.model.daysInCivilMonth
import zero.friends.pilllight.core.model.defaultSlotMinutesForDailyCount
import zero.friends.pilllight.core.model.epochDayToCivilDate
import zero.friends.pilllight.core.model.evaluateWindowPreview
import zero.friends.pilllight.core.model.formatKoreanClockMinute
import zero.friends.pilllight.core.model.formatMonthDayShortKorean

private val MINUTES_IN_DAY: Int = 1.days.inWholeMinutes.toInt()
private val MINUTES_IN_HOUR: Int = 1.hours.inWholeMinutes.toInt()
private val DEFAULT_ADDITIONAL_SLOT_GAP_MINUTES: Int = 3.hours.inWholeMinutes.toInt()
private val LATEST_PICKER_MINUTE_OF_DAY: Int = clockTime(23, 55).inWholeMinutes.toInt()
private val PICKER_STEP_MINUTES: Int = clockTime(0, 5).inWholeMinutes.toInt()

private val HOURS_12_ROWS: List<List<Int>> = (1..12).chunked(4)
private val MINUTES_5_ROWS: List<List<Int>> = (0..55 step 5).chunked(4)

private val IntListSaver = listSaver<List<Int>, Int>(
    save = { it.toList() },
    restore = { it.toList() },
)

private val IntSetSaver = listSaver<Set<Int>, Int>(
    save = { it.sorted() },
    restore = { it.toSet() },
)

private enum class RecurrenceTab(val label: String, val tagSuffix: String) {
    DAILY("매일", "daily"),
    WEEKLY("매주", "weekly"),
    INTERVAL("간격", "interval"),
}

private fun seedSixSlotTimes(initialSpec: CustomScheduleSpec): List<Int> {
    val seed = initialSpec.dailyTimesMinuteOfDay
        .distinct()
        .sorted()
        .take(CustomScheduleSpec.MAX_DAILY_COUNT)
    val defaults = defaultSlotMinutesForDailyCount(CustomScheduleSpec.MAX_DAILY_COUNT)
    val result = ArrayList<Int>(CustomScheduleSpec.MAX_DAILY_COUNT)
    result.addAll(seed)
    while (result.size < CustomScheduleSpec.MAX_DAILY_COUNT) {
        result += defaults[result.size]
    }
    return result
}

private fun pickNextNonCollidingSlotMinute(
    existingActive: List<Int>,
    preferredCandidate: Int,
): Int {
    val used = existingActive.toSet()
    val prev = existingActive.lastOrNull() ?: 0
    val base = if (preferredCandidate > prev && preferredCandidate !in used) {
        preferredCandidate
    } else {
        (prev + DEFAULT_ADDITIONAL_SLOT_GAP_MINUTES).coerceAtMost(LATEST_PICKER_MINUTE_OF_DAY)
    }
    if (base !in used) return base
    var forward = base
    while (forward <= LATEST_PICKER_MINUTE_OF_DAY) {
        if (forward !in used) return forward
        forward += PICKER_STEP_MINUTES
    }
    var backward = base - PICKER_STEP_MINUTES
    while (backward >= 0) {
        if (backward !in used) return backward
        backward -= PICKER_STEP_MINUTES
    }
    return base
}

/**
 * Unified 2-card custom schedule screen matching Stitch `29f8d849d42d46deb30b569d8d2db8a5` (`매일`)
 * and `62aecf81b577493781f74c849f859486` (`매주`).
 * Card 1 (`언제부터 얼마나`) and Card 2 (`반복과 알림 시간`) keep a single fixed structure across `매일 | 매주 | 간격`.
 */
@Composable
fun YakCustomScheduleScreen(
    todayEpochDay: Long,
    initialSpec: CustomScheduleSpec = CustomScheduleSpec(),
    onApply: (CustomScheduleSpec) -> Unit,
    onBack: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val initialSpecKey = remember(initialSpec) {
        "${initialSpec.startDayOffset}|${initialSpec.totalDays}|${initialSpec.recurrence}|" +
            initialSpec.dailyTimesMinuteOfDay.joinToString(",")
    }

    var startDayOffset by rememberSaveable(initialSpecKey) {
        mutableIntStateOf(initialSpec.startDayOffset.coerceIn(0, CustomScheduleSpec.MAX_START_DAY_OFFSET))
    }
    var totalDays by rememberSaveable(initialSpecKey) {
        mutableIntStateOf(initialSpec.totalDays.coerceIn(1, CustomScheduleSpec.MAX_TOTAL_DAYS))
    }
    var selectedTabName by rememberSaveable(initialSpecKey) {
        mutableStateOf(
            when (initialSpec.recurrence) {
                DoseRecurrence.Daily -> RecurrenceTab.DAILY.name
                is DoseRecurrence.Weekly -> RecurrenceTab.WEEKLY.name
                is DoseRecurrence.IntervalDays -> RecurrenceTab.INTERVAL.name
            },
        )
    }
    val selectedTab = RecurrenceTab.entries.firstOrNull { it.name == selectedTabName } ?: RecurrenceTab.DAILY

    var selectedWeekdays by rememberSaveable(initialSpecKey, stateSaver = IntSetSaver) {
        val initialSet = (initialSpec.recurrence as? DoseRecurrence.Weekly)?.weekdays
            ?.filter { it in 0..6 }
            ?.toSet()
            .orEmpty()
        val clampedOffset = initialSpec.startDayOffset.coerceIn(0, CustomScheduleSpec.MAX_START_DAY_OFFSET)
        mutableStateOf(
            initialSet.ifEmpty { setOf(dayOfWeekSunday0(todayEpochDay + clampedOffset.toLong())) },
        )
    }
    var intervalDays by rememberSaveable(initialSpecKey) {
        val initStep = (initialSpec.recurrence as? DoseRecurrence.IntervalDays)?.intervalDays ?: 2
        mutableIntStateOf(
            initStep.coerceIn(CustomScheduleSpec.MIN_INTERVAL_DAYS, CustomScheduleSpec.MAX_INTERVAL_DAYS),
        )
    }
    var dailyCount by rememberSaveable(initialSpecKey) {
        mutableIntStateOf(initialSpec.dailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT))
    }
    var timesList by rememberSaveable(initialSpecKey, stateSaver = IntListSaver) {
        mutableStateOf(seedSixSlotTimes(initialSpec))
    }

    var showCalendarDialog by rememberSaveable { mutableStateOf(false) }
    var editingSlotIndex by rememberSaveable { mutableIntStateOf(-1) }

    val startEpochDay = todayEpochDay + startDayOffset.toLong()
    val activeRecurrence: DoseRecurrence = remember(selectedTab, selectedWeekdays, intervalDays, startEpochDay) {
        when (selectedTab) {
            RecurrenceTab.DAILY -> DoseRecurrence.Daily
            RecurrenceTab.WEEKLY -> DoseRecurrence.Weekly(
                selectedWeekdays.ifEmpty { setOf(dayOfWeekSunday0(startEpochDay)) },
            )
            RecurrenceTab.INTERVAL -> DoseRecurrence.IntervalDays(intervalDays)
        }
    }
    val windowPreview = remember(todayEpochDay, startDayOffset, totalDays, dailyCount, timesList, activeRecurrence) {
        CustomScheduleSpec(
            startDayOffset = startDayOffset,
            dailyTimesMinuteOfDay = timesList.take(dailyCount),
            totalDays = totalDays,
            recurrence = activeRecurrence,
        ).evaluateWindowPreview(todayEpochDay)
    }

    fun updateDailyCount(nextCount: Int) {
        val clamped = nextCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT)
        if (clamped == dailyCount) return
        val prevDefaults = defaultSlotMinutesForDailyCount(dailyCount)
        val currentActive = timesList.take(dailyCount)
        val nextDefaults = defaultSlotMinutesForDailyCount(clamped)
        val mutable = timesList.toMutableList()
        while (mutable.size < CustomScheduleSpec.MAX_DAILY_COUNT) {
            mutable += defaultSlotMinutesForDailyCount(CustomScheduleSpec.MAX_DAILY_COUNT)[mutable.size]
        }
        if (currentActive == prevDefaults) {
            nextDefaults.forEachIndexed { idx, value -> mutable[idx] = value }
        } else if (clamped > dailyCount) {
            for (idx in dailyCount until clamped) {
                mutable[idx] = pickNextNonCollidingSlotMinute(
                    existingActive = mutable.subList(0, idx),
                    preferredCandidate = nextDefaults[idx],
                )
            }
        }
        timesList = mutable
        dailyCount = clamped
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(YakColors.CanvasBg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .imePadding()
            .pointerInput(Unit) {
                detectTapGestures(onTap = { focusManager.clearFocus() })
            },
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
                        .semantics { contentDescription = "뒤로가기" }
                        .testTag(YakTestTags.CUSTOM_SCHEDULE_BACK_BTN),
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
                                softWrap = false,
                            )
                            Text(
                                text = formatMonthDayShortKorean(todayEpochDay),
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = YakColors.TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }

                        Text(
                            text = "→",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.OnSafeGreenTint,
                        )

                        Column(
                            modifier = Modifier
                                .weight(1.22f)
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
                                    maxLines = 1,
                                    softWrap = false,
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
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                            Text(
                                text = formatMonthDayShortKorean(startEpochDay),
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = YakColors.OnSafeGreenTint,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }

                        Text(
                            text = "→",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.OnSafeGreenTint,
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
                                softWrap = false,
                            )
                            Text(
                                text = formatMonthDayShortKorean(windowPreview.endEpochDay),
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = YakColors.OnSafeGreenTint,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    // 1-Row Start Date Selector: 오늘 · 내일 · 달력 ›
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            Triple(0, "오늘", YakTestTags.CUSTOM_SCHEDULE_START_TODAY_BTN),
                            Triple(1, "내일", YakTestTags.CUSTOM_SCHEDULE_START_TOMORROW_BTN),
                        ).forEach { (offset, label, tag) ->
                            val selected = startDayOffset == offset
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) YakColors.SafeGreen else YakColors.CanvasBg)
                                    .border(
                                        1.dp,
                                        if (selected) YakColors.SafeGreen else YakColors.BorderSubtle,
                                        RoundedCornerShape(12.dp),
                                    )
                                    .selectable(
                                        selected = selected,
                                        role = Role.RadioButton,
                                        onClick = {
                                            focusManager.clearFocus()
                                            startDayOffset = offset
                                        },
                                    )
                                    .testTag(tag),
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
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (calendarSelected) YakColors.SafeGreenTint else YakColors.CardWhite)
                                .border(
                                    width = if (calendarSelected) 1.5.dp else 1.dp,
                                    color = if (calendarSelected) YakColors.SafeGreen else YakColors.BorderSubtle,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .selectable(
                                    selected = calendarSelected,
                                    role = Role.Button,
                                    onClick = {
                                        focusManager.clearFocus()
                                        showCalendarDialog = true
                                    },
                                )
                                .testTag(YakTestTags.CUSTOM_SCHEDULE_START_CALENDAR_BTN),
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
                                    text = "총 ${windowPreview.totalDoses}회",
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
                            accessibilityLabel = "투약 일수",
                            testTagPrefix = YakTestTags.CUSTOM_SCHEDULE_DAYS_STEPPER,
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
                            .padding(4.dp)
                            .selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        RecurrenceTab.entries.forEach { tab ->
                            val selected = selectedTab == tab
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (selected) YakColors.SafeGreen else Color.Transparent)
                                    .selectable(
                                        selected = selected,
                                        role = Role.Tab,
                                        onClick = {
                                            focusManager.clearFocus()
                                            if (tab == RecurrenceTab.WEEKLY && selectedWeekdays.isEmpty()) {
                                                selectedWeekdays = setOf(dayOfWeekSunday0(startEpochDay))
                                            }
                                            selectedTabName = tab.name
                                        },
                                    )
                                    .testTag("${YakTestTags.CUSTOM_SCHEDULE_TAB_PREFIX}${tab.tagSuffix}"),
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
                                            .heightIn(min = 48.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (selected) YakColors.SafeGreen else YakColors.SoftSurfaceChip,
                                            )
                                            .toggleable(
                                                value = selected,
                                                role = Role.Checkbox,
                                                onValueChange = {
                                                    focusManager.clearFocus()
                                                    selectedWeekdays = if (selected && selectedWeekdays.size > 1) {
                                                        selectedWeekdays - weekdayIdx
                                                    } else {
                                                        selectedWeekdays + weekdayIdx
                                                    }
                                                },
                                            )
                                            .semantics { contentDescription = "${dayLabel}요일" }
                                            .testTag("${YakTestTags.CUSTOM_SCHEDULE_WEEKDAY_PREFIX}$weekdayIdx"),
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
                                    accessibilityLabel = "복용 간격",
                                    testTagPrefix = YakTestTags.CUSTOM_SCHEDULE_INTERVAL_STEPPER,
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
                            accessibilityLabel = "하루 복용 횟수",
                            testTagPrefix = YakTestTags.CUSTOM_SCHEDULE_DAILY_COUNT_STEPPER,
                            onValueChange = ::updateDailyCount,
                        )
                    }

                    // Fixed Alarm Time Rows
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (idx in 0 until dailyCount) {
                            val minuteOfDay = timesList.getOrElse(idx) {
                                defaultSlotMinutesForDailyCount(dailyCount).getOrElse(idx) { 480 }
                            }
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
                                    .testTag("${YakTestTags.CUSTOM_SCHEDULE_TIME_ROW_PREFIX}$idx")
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
                                        text = "${formatKoreanClockMinute(minuteOfDay, padHour = true)} ›",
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
                        val activeTimes = timesList.take(dailyCount).distinct().sorted()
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
                    val prevStartWeekday = dayOfWeekSunday0(startEpochDay)
                    if (selectedWeekdays.single() == prevStartWeekday) {
                        selectedWeekdays = setOf(dayOfWeekSunday0(pickedEpochDay))
                    }
                }
                startDayOffset = nextOffset
                showCalendarDialog = false
            },
            onDismiss = { showCalendarDialog = false },
        )
    }

    if (editingSlotIndex in 0 until dailyCount) {
        val slotIdx = editingSlotIndex
        val slotLabel = alarmSlotLabel(dailyCount, slotIdx)
        val otherUsedMinutes = remember(timesList, dailyCount, slotIdx) {
            (0 until dailyCount)
                .filter { it != slotIdx }
                .mapNotNull { timesList.getOrNull(it) }
                .toSet()
        }
        TimePickerDialog(
            title = "$slotLabel 알림 시간",
            initialMinuteOfDay = timesList.getOrElse(slotIdx) { 480 },
            forbiddenMinutesOfDay = otherUsedMinutes,
            onConfirm = { pickedMinute ->
                val updated = timesList.toMutableList()
                if (slotIdx in updated.indices) {
                    updated[slotIdx] = pickedMinute
                    timesList = updated
                }
                editingSlotIndex = -1
            },
            onDismiss = { editingSlotIndex = -1 },
        )
    }
}

@Composable
private fun DirectNumberStepper(
    value: Int,
    min: Int,
    max: Int,
    unit: String,
    accessibilityLabel: String,
    testTagPrefix: String,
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
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepperCircleButton(
            label = "−",
            contentDesc = "$accessibilityLabel 줄이기",
            testTag = "${testTagPrefix}_dec",
            enabled = value > min,
            onClick = {
                focusManager.clearFocus()
                val next = (value - 1).coerceIn(min, max)
                textValue = next.toString()
                onValueChange(next)
            },
        )

        BasicTextField(
            value = textValue,
            onValueChange = { raw ->
                val rawDigits = raw.filter { it.isDigit() }
                val digitsOnly = if (maxDigits == 1 && rawDigits.length > 1) {
                    val prevChar = textValue.singleOrNull()
                    when {
                        rawDigits.length == 2 && prevChar != null && rawDigits[0] == prevChar ->
                            rawDigits[1].toString()
                        rawDigits.length == 2 && prevChar != null && rawDigits[1] == prevChar ->
                            rawDigits[0].toString()
                        else -> rawDigits.takeLast(1)
                    }
                } else {
                    rawDigits.take(maxDigits)
                }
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
                .widthIn(min = 56.dp)
                .heightIn(min = 48.dp)
                .semantics { contentDescription = "$accessibilityLabel 입력" }
                .testTag("${testTagPrefix}_input")
                .onFocusChanged { focusState ->
                    val wasFocused = isFocused
                    isFocused = focusState.isFocused
                    if (wasFocused && !focusState.isFocused) {
                        val settled = textValue.toIntOrNull()?.coerceIn(min, max) ?: value.coerceIn(min, max)
                        textValue = settled.toString()
                        onValueChange(settled)
                    }
                },
            decorationBox = { innerTextField ->
                Box(
                    modifier = Modifier
                        .widthIn(min = 56.dp)
                        .heightIn(min = 48.dp)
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
                    innerTextField()
                }
            },
        )

        Text(
            text = unit,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = YakColors.TextSecondary,
            modifier = Modifier.padding(horizontal = 2.dp),
        )

        StepperCircleButton(
            label = "+",
            contentDesc = "$accessibilityLabel 늘리기",
            testTag = "${testTagPrefix}_inc",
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
    val minMonthIndex = todayDate.monthIndex
    val maxMonthIndex = maxDate.monthIndex.coerceAtLeast(minMonthIndex)
    val pageCount = maxMonthIndex - minMonthIndex + 1
    val initialPage = (selectedDate.monthIndex.coerceIn(minMonthIndex, maxMonthIndex) - minMonthIndex)
    val pagerState = rememberPagerState(initialPage = initialPage) { pageCount }
    val coroutineScope = rememberCoroutineScope()

    val displayedMonthIndex = minMonthIndex + pagerState.currentPage
    val displayYear = displayedMonthIndex / 12
    val displayMonth = (displayedMonthIndex % 12) + 1
    val canPrev = pagerState.currentPage > 0
    val canNext = pagerState.currentPage < pageCount - 1

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(YakColors.CardWhite)
                .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(24.dp))
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
                .testTag(YakTestTags.CUSTOM_SCHEDULE_CALENDAR_DIALOG),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(enabled = canPrev, role = Role.Button) {
                            coroutineScope.launch {
                                pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0))
                            }
                        }
                        .semantics { contentDescription = "이전 달" }
                        .testTag(YakTestTags.CUSTOM_SCHEDULE_CALENDAR_PREV_BTN),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(YakColors.CanvasBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "‹",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (canPrev) YakColors.TextPrimary else YakColors.TextMuted.copy(alpha = 0.4f),
                        )
                    }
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
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(enabled = canNext, role = Role.Button) {
                            coroutineScope.launch {
                                pagerState.animateScrollToPage((pagerState.currentPage + 1).coerceAtMost(pageCount - 1))
                            }
                        }
                        .semantics { contentDescription = "다음 달" }
                        .testTag(YakTestTags.CUSTOM_SCHEDULE_CALENDAR_NEXT_BTN),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(YakColors.CanvasBg),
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
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                KOREAN_WEEKDAYS.forEachIndexed { idx, dayName ->
                    Text(
                        text = dayName,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = when (idx) {
                            0 -> YakColors.DangerRed
                            6 -> YakColors.CalendarSaturdayBlue
                            else -> YakColors.TextMuted
                        },
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            HorizontalPager(
                state = pagerState,
                pageSpacing = 12.dp,
                verticalAlignment = Alignment.Top,
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(),
            ) { page ->
                val pageMonthIndex = minMonthIndex + page
                val pageYear = pageMonthIndex / 12
                val pageMonth = (pageMonthIndex % 12) + 1
                val daysCount = daysInCivilMonth(pageYear, pageMonth)
                val firstDayEpoch = civilDateToEpochDay(pageYear, pageMonth, 1)
                val leadingBlanks = dayOfWeekSunday0(firstDayEpoch)
                val totalCells = leadingBlanks + daysCount
                val rowCount = (totalCells + 6) / 7
                val isSettledPage = page == pagerState.settledPage

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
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
                                            .heightIn(min = 44.dp)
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
                                            }
                                            .semantics {
                                                contentDescription = "${pageMonth}월 ${dayNum}일" +
                                                    if (isToday) ", 오늘" else ""
                                            }
                                            .then(
                                                if (isSettledPage) {
                                                    Modifier.testTag("${YakTestTags.CUSTOM_SCHEDULE_CALENDAR_DAY_PREFIX}$dayNum")
                                                } else {
                                                    Modifier
                                                },
                                            ),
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
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(YakColors.SoftSurfaceChip)
                    .clickable(role = Role.Button, onClick = onDismiss)
                    .testTag(YakTestTags.CUSTOM_SCHEDULE_CALENDAR_CLOSE_BTN),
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
    forbiddenMinutesOfDay: Set<Int>,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val clamped = ((initialMinuteOfDay % MINUTES_IN_DAY) + MINUTES_IN_DAY) % MINUTES_IN_DAY
    val initHour24 = clamped / MINUTES_IN_HOUR
    val initMinute = ((clamped % MINUTES_IN_HOUR) / 5) * 5

    var isPm by rememberSaveable(initialMinuteOfDay) { mutableStateOf(initHour24 >= 12) }
    var hour12 by rememberSaveable(initialMinuteOfDay) {
        mutableIntStateOf(
            when {
                initHour24 == 0 -> 12
                initHour24 > 12 -> initHour24 - 12
                else -> initHour24
            },
        )
    }
    var minute by rememberSaveable(initialMinuteOfDay) { mutableIntStateOf(initMinute) }

    val selectedHour24 = when {
        !isPm && hour12 == 12 -> 0
        isPm && hour12 == 12 -> 12
        isPm -> hour12 + 12
        else -> hour12
    }
    val selectedMinuteOfDay = clockTime(selectedHour24, minute).inWholeMinutes.toInt()
    val isDuplicateTime = selectedMinuteOfDay in forbiddenMinutesOfDay

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(YakColors.CardWhite)
                .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(24.dp))
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
                .testTag(YakTestTags.CUSTOM_SCHEDULE_TIME_DIALOG),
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
                    text = formatKoreanClockMinute(selectedMinuteOfDay, padHour = true),
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (isDuplicateTime) YakColors.DangerRed else YakColors.OnSafeGreenTint,
                )
                if (isDuplicateTime) {
                    Text(
                        text = "다른 회차와 같은 시간이에요. 다른 시간을 골라 주세요",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = YakColors.DangerRed,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(YakColors.CanvasBg)
                    .padding(4.dp)
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(false to "오전", true to "오후").forEach { (pmOption, label) ->
                    val selected = isPm == pmOption
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) YakColors.SafeGreen else Color.Transparent)
                            .selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = { isPm = pmOption },
                            ),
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

            Column(
                modifier = Modifier.selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "시",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.TextMuted,
                )
                HOURS_12_ROWS.forEach { rowHours ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        rowHours.forEach { h ->
                            PickerGridChip(
                                label = "${h}시",
                                selected = hour12 == h,
                                onClick = { hour12 = h },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "분",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.TextMuted,
                )
                MINUTES_5_ROWS.forEach { rowMins ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        rowMins.forEach { m ->
                            PickerGridChip(
                                label = "${m.toString().padStart(2, '0')}분",
                                selected = minute == m,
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
                        .clickable(role = Role.Button, onClick = onDismiss)
                        .testTag(YakTestTags.CUSTOM_SCHEDULE_TIME_CANCEL_BTN),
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
                        .background(
                            if (isDuplicateTime) YakColors.SafeGreen.copy(alpha = 0.4f) else YakColors.SafeGreen,
                        )
                        .clickable(enabled = !isDuplicateTime, role = Role.Button) {
                            onConfirm(selectedMinuteOfDay)
                        }
                        .testTag(YakTestTags.CUSTOM_SCHEDULE_TIME_CONFIRM_BTN),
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
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) YakColors.SafeGreenTint else YakColors.CanvasBg)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) YakColors.SafeGreen else YakColors.BorderSubtle,
                shape = RoundedCornerShape(10.dp),
            )
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            ),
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
    contentDesc: String,
    testTag: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = contentDesc }
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(if (enabled) YakColors.SoftSurfaceChip else YakColors.SoftSurfaceChip.copy(alpha = 0.45f)),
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
