package zero.pilllight.core.designsystem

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
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.launch
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.DoseRecurrence
import zero.pilllight.core.model.KOREAN_WEEKDAYS
import zero.pilllight.core.model.ScheduleDuration
import zero.pilllight.core.model.civilDateToEpochDay
import zero.pilllight.core.model.clockTime
import zero.pilllight.core.model.dayOfWeekSunday0
import zero.pilllight.core.model.daysInCivilMonth
import zero.pilllight.core.model.defaultSlotMinutesForDailyCount
import zero.pilllight.core.model.epochDayToCivilDate
import zero.pilllight.core.model.evaluateWindowPreview
import zero.pilllight.core.model.formatKoreanClockMinute
import zero.pilllight.core.model.formatMonthDayShortKorean
import zero.pilllight.core.model.hasRemainingSlotToday

private val DEFAULT_ADDITIONAL_SLOT_GAP_MINUTES: Int = 3.hours.inWholeMinutes.toInt()
private val LATEST_PICKER_MINUTE_OF_DAY: Int = clockTime(23, 59).inWholeMinutes.toInt()
private val PICKER_STEP_MINUTES: Int = clockTime(0, 5).inWholeMinutes.toInt()
private val DEFAULT_FALLBACK_SLOT_MINUTE_OF_DAY: Int = clockTime(8, 0).inWholeMinutes.toInt()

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

private enum class StartDaySelectionMode {
    AUTO,
    MANUAL,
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
        (prev + DEFAULT_ADDITIONAL_SLOT_GAP_MINUTES).coerceIn(prev, LATEST_PICKER_MINUTE_OF_DAY)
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
    currentMinuteOfDay: Int? = null,
    onApply: (CustomScheduleSpec) -> Unit,
    onBack: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val initialSpecKey = remember(initialSpec) {
        "${initialSpec.startDayOffset}|${initialSpec.effectiveFixedDays}|${initialSpec.isUnlimited}|" +
            "${initialSpec.recurrence}|${initialSpec.dailyTimesMinuteOfDay.joinToString(",")}"
    }
    val initialClampedOffset = initialSpec.startDayOffset.coerceIn(0, CustomScheduleSpec.MAX_START_DAY_OFFSET)
    val initialSeededTimes = seedSixSlotTimes(initialSpec)
    val initialActiveTimes = initialSeededTimes.take(
        initialSpec.dailyCount.coerceIn(1, CustomScheduleSpec.MAX_DAILY_COUNT),
    )
    val initialCanStartToday = hasRemainingSlotToday(initialActiveTimes, currentMinuteOfDay)
    val initialEffectiveOffset = if (initialClampedOffset == 0 && !initialCanStartToday) 1 else initialClampedOffset
    val initialSelectionMode = if (initialClampedOffset >= 1) {
        StartDaySelectionMode.MANUAL
    } else {
        StartDaySelectionMode.AUTO
    }

    var startDayOffset by rememberSaveable(initialSpecKey) {
        mutableIntStateOf(initialEffectiveOffset)
    }
    var startDaySelectionModeName by rememberSaveable(initialSpecKey) {
        mutableStateOf(initialSelectionMode.name)
    }
    val startDaySelectionMode = StartDaySelectionMode.entries
        .firstOrNull { it.name == startDaySelectionModeName } ?: StartDaySelectionMode.AUTO
    var totalDays by rememberSaveable(initialSpecKey) {
        mutableIntStateOf(initialSpec.effectiveFixedDays)
    }
    var isUnlimited by rememberSaveable(initialSpecKey) {
        mutableStateOf(initialSpec.isUnlimited)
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
        mutableStateOf(
            initialSet.ifEmpty { setOf(dayOfWeekSunday0(todayEpochDay + initialEffectiveOffset.toLong())) },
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
        mutableStateOf(initialSeededTimes)
    }

    var showCalendarDialog by rememberSaveable { mutableStateOf(false) }
    var editingSlotIndex by rememberSaveable { mutableIntStateOf(-1) }

    val canStartToday = hasRemainingSlotToday(timesList.take(dailyCount), currentMinuteOfDay)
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
    val activeDuration: ScheduleDuration = remember(isUnlimited, totalDays) {
        if (isUnlimited) ScheduleDuration.Unlimited else ScheduleDuration.FixedDays(totalDays)
    }
    val windowPreview = remember(todayEpochDay, startDayOffset, activeDuration, dailyCount, timesList, activeRecurrence) {
        CustomScheduleSpec(
            startDayOffset = startDayOffset,
            dailyTimesMinuteOfDay = timesList.take(dailyCount),
            totalDays = totalDays,
            recurrence = activeRecurrence,
            duration = activeDuration,
        ).evaluateWindowPreview(todayEpochDay)
    }

    fun syncStartDayForTimes(nextActiveTimes: List<Int>) {
        val nextCanStartToday = hasRemainingSlotToday(nextActiveTimes, currentMinuteOfDay)
        val nextOffset = when {
            !nextCanStartToday && startDayOffset == 0 -> {
                startDaySelectionModeName = StartDaySelectionMode.AUTO.name
                1
            }
            nextCanStartToday && startDaySelectionMode == StartDaySelectionMode.AUTO && startDayOffset == 1 -> 0
            else -> startDayOffset
        }
        if (nextOffset != startDayOffset) {
            if (selectedTab == RecurrenceTab.WEEKLY && selectedWeekdays.size == 1) {
                val prevStartWeekday = dayOfWeekSunday0(todayEpochDay + startDayOffset.toLong())
                if (selectedWeekdays.single() == prevStartWeekday) {
                    selectedWeekdays = setOf(dayOfWeekSunday0(todayEpochDay + nextOffset.toLong()))
                }
            }
            startDayOffset = nextOffset
        }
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
        syncStartDayForTimes(mutable.take(clamped))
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
                .windowInsetsPadding(yakTopSystemBarInsets())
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "언제부터 얼마나",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = YakColors.TextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        val unlimitedInteraction = remember { MutableInteractionSource() }
                        val pillShape = RoundedCornerShape(999.dp)
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag(YakTestTags.CUSTOM_SCHEDULE_UNLIMITED_TOGGLE)
                                .toggleable(
                                    value = isUnlimited,
                                    interactionSource = unlimitedInteraction,
                                    indication = null,
                                    role = Role.Switch,
                                    onValueChange = {
                                        focusManager.clearFocus()
                                        isUnlimited = it
                                    },
                                ),
                            contentAlignment = Alignment.CenterEnd,
                        ) {
                            val switchAccent = if (YakColors.IsDark) YakColors.SafeGreenBright else YakColors.SafeGreen
                            val switchOff = YakColors.SwitchTrackOff
                            Row(
                                modifier = Modifier
                                    .heightIn(min = 34.dp)
                                    .clip(pillShape)
                                    .background(if (isUnlimited) YakColors.SafeGreenTint else YakColors.CanvasBg)
                                    .border(
                                        1.dp,
                                        if (isUnlimited) switchAccent else switchOff,
                                        pillShape,
                                    )
                                    .indication(
                                        interactionSource = unlimitedInteraction,
                                        indication = LocalIndication.current,
                                    )
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "무제한",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isUnlimited) YakColors.OnSafeGreenTint else YakColors.TextSecondary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Box(
                                    modifier = Modifier
                                        .size(width = 34.dp, height = 18.dp)
                                        .clip(CircleShape)
                                        .background(if (isUnlimited) switchAccent else switchOff)
                                        .padding(2.dp),
                                    contentAlignment = if (isUnlimited) Alignment.CenterEnd else Alignment.CenterStart,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isUnlimited && YakColors.IsDark) YakColors.CanvasBg else Color.White,
                                            ),
                                    )
                                }
                            }
                        }
                    }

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
                                text = if (isUnlimited) "∞ 무제한" else formatMonthDayShortKorean(windowPreview.endEpochDay),
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = YakColors.OnSafeGreenTint,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = if (isUnlimited) {
                                    Modifier.semantics { contentDescription = "무제한" }
                                } else {
                                    Modifier
                                },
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
                            val enabled = offset != 0 || canStartToday
                            val selected = startDayOffset == offset
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        when {
                                            !enabled -> YakColors.CanvasBg
                                            selected -> YakColors.SafeGreen
                                            else -> YakColors.CanvasBg
                                        },
                                    )
                                    .border(
                                        1.dp,
                                        when {
                                            !enabled -> YakColors.DividerSubtle
                                            selected -> YakColors.SafeGreen
                                            else -> YakColors.BorderSubtle
                                        },
                                        RoundedCornerShape(12.dp),
                                    )
                                    .selectable(
                                        selected = selected,
                                        enabled = enabled,
                                        role = Role.RadioButton,
                                        onClick = {
                                            focusManager.clearFocus()
                                            startDayOffset = offset
                                            startDaySelectionModeName = if (offset == 0) {
                                                StartDaySelectionMode.AUTO.name
                                            } else {
                                                StartDaySelectionMode.MANUAL.name
                                            }
                                        },
                                    )
                                    .testTag(tag),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        !enabled -> YakColors.TextMuted
                                        selected -> Color.White
                                        else -> YakColors.TextSecondary
                                    },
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

                    if (!canStartToday) {
                        Text(
                            text = "오늘 설정한 시간이 모두 지나 내일부터 시작해요",
                            fontSize = 12.sp,
                            color = YakColors.TextSecondary,
                            modifier = Modifier.testTag(YakTestTags.CUSTOM_SCHEDULE_TODAY_PASSED_HINT),
                        )
                    }

                    // 1-Row Fixed Duration Direct-Input Stepper vs Unlimited Banner
                    if (isUnlimited) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(YakColors.SafeGreenTint)
                                .border(1.dp, YakColors.SafeGreen.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .testTag(YakTestTags.CUSTOM_SCHEDULE_UNLIMITED_BANNER),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "종료일 없이 계속 반복해요",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = YakColors.OnSafeGreenTint,
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Box(
                                modifier = Modifier
                                    .padding(start = 8.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(YakColors.CardWhite)
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = "∞ 계속",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = YakColors.OnSafeGreenTint,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.semantics { contentDescription = "계속 반복" },
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "투약 일수",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = YakColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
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
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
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
                            val stackStepperVertically = LocalDensity.current.fontScale >= 1.35f
                            if (stackStepperVertically) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "복용 간격",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = YakColors.TextPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Box(
                                        modifier = Modifier.fillMaxWidth(),
                                        contentAlignment = Alignment.CenterEnd,
                                    ) {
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
                            } else {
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
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp),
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
                    }

                    // Fixed Daily Count Direct-Input Stepper (1..6)
                    val stackDailyStepperVertically = LocalDensity.current.fontScale >= 1.35f
                    if (stackDailyStepperVertically) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "하루 복용 횟수",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.TextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.CenterEnd,
                            ) {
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
                        }
                    } else {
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
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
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
                    }

                    // Fixed Alarm Time Rows
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (idx in 0 until dailyCount) {
                            val minuteOfDay = timesList.getOrElse(idx) {
                                defaultSlotMinutesForDailyCount(dailyCount).getOrElse(idx) { 480 }
                            }
                            val slotLabel = alarmSlotLabel(idx)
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
                                    text = slotLabel,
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
                                duration = activeDuration,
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
            minSelectableEpochDay = if (canStartToday) todayEpochDay else todayEpochDay + 1L,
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
                startDaySelectionModeName = if (nextOffset == 0) {
                    StartDaySelectionMode.AUTO.name
                } else {
                    StartDaySelectionMode.MANUAL.name
                }
                showCalendarDialog = false
            },
            onDismiss = { showCalendarDialog = false },
        )
    }

    if (editingSlotIndex in 0 until dailyCount) {
        val slotIdx = editingSlotIndex
        val slotLabel = alarmSlotLabel(slotIdx)
        val otherUsedMinutes = remember(timesList, dailyCount, slotIdx) {
            (0 until dailyCount)
                .filter { it != slotIdx }
                .mapNotNull { timesList.getOrNull(it) }
                .toSet()
        }
        YakWheelTimePickerDialog(
            title = "$slotLabel 알림 시간",
            initialMinuteOfDay = timesList.getOrElse(slotIdx) { DEFAULT_FALLBACK_SLOT_MINUTE_OF_DAY },
            forbiddenMinutesOfDay = otherUsedMinutes,
            onConfirm = { pickedMinute ->
                val updated = timesList.toMutableList()
                if (slotIdx in updated.indices) {
                    updated[slotIdx] = pickedMinute
                    timesList = updated
                    syncStartDayForTimes(updated.take(dailyCount))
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
    val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 2f)
    val inputBoxWidth = (60f * (1f + (fontScale - 1f) * 0.45f)).dp.coerceIn(60.dp, 84.dp)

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
                .width(inputBoxWidth)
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
                        .width(inputBoxWidth)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(YakColors.CardWhite)
                        .border(
                            width = if (isFocused) 1.5.dp else 1.2.dp,
                            color = if (isFocused) YakColors.SafeGreen else YakColors.SafeGreen.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp),
                        )
                        .padding(horizontal = 6.dp, vertical = 6.dp),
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
            maxLines = 1,
            softWrap = false,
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
    minSelectableEpochDay: Long = todayEpochDay,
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
            MonthlyCalendarDialogHeader(
                minMonthIndex = minMonthIndex,
                pageCount = pageCount,
                pagerState = pagerState,
                todayEpochDay = todayEpochDay,
                onPrevClick = {
                    coroutineScope.launch {
                        pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0))
                    }
                },
                onNextClick = {
                    coroutineScope.launch {
                        pagerState.animateScrollToPage((pagerState.currentPage + 1).coerceAtMost(pageCount - 1))
                    }
                },
            )

            Row(modifier = Modifier.fillMaxWidth()) {
                KOREAN_WEEKDAYS.forEachIndexed { idx, dayName ->
                    Text(
                        text = dayName,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = when (idx) {
                            0 -> YakColors.CalendarSundayRed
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
                    .animateContentSize()
                    .testTag(YakTestTags.CUSTOM_SCHEDULE_CALENDAR_PAGER),
            ) { page ->
                val pageMonthIndex = minMonthIndex + page
                // Tag only the target page so adjacent pages kept in composition never duplicate day testTags.
                val isTargetPage = page == pagerState.targetPage
                MonthlyCalendarDialogPage(
                    pageMonthIndex = pageMonthIndex,
                    todayEpochDay = todayEpochDay,
                    selectedEpochDay = selectedEpochDay,
                    minSelectableEpochDay = minSelectableEpochDay,
                    maxEpochDay = maxEpochDay,
                    attachDayTestTags = isTargetPage,
                    onSelectDate = onSelectDate,
                )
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

private fun monthIndexToYearMonth(monthIndex: Int): Pair<Int, Int> =
    (monthIndex / 12) to ((monthIndex % 12) + 1)

@Composable
private fun MonthlyCalendarDialogHeader(
    minMonthIndex: Int,
    pageCount: Int,
    pagerState: androidx.compose.foundation.pager.PagerState,
    todayEpochDay: Long,
    onPrevClick: () -> Unit,
    onNextClick: () -> Unit,
) {
    val displayedMonthIndex = minMonthIndex + pagerState.currentPage
    val (displayYear, displayMonth) = monthIndexToYearMonth(displayedMonthIndex)
    val canPrev = pagerState.currentPage > 0
    val canNext = pagerState.currentPage < pageCount - 1

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val prevInteractionSource = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(48.dp)
                .testTag(YakTestTags.CUSTOM_SCHEDULE_CALENDAR_PREV_BTN)
                .clickable(
                    interactionSource = prevInteractionSource,
                    indication = null,
                    enabled = canPrev,
                    role = Role.Button,
                    onClick = onPrevClick,
                )
                .semantics { contentDescription = "이전 달" },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(YakColors.CanvasBg)
                    .indication(
                        interactionSource = prevInteractionSource,
                        indication = LocalIndication.current,
                    ),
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
                modifier = Modifier.testTag(YakTestTags.CUSTOM_SCHEDULE_CALENDAR_MONTH_LABEL),
            )
            Text(
                text = "기준일 오늘 ${formatMonthDayShortKorean(todayEpochDay)}",
                fontSize = 11.5.sp,
                color = YakColors.TextSecondary,
            )
        }

        val nextInteractionSource = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(48.dp)
                .testTag(YakTestTags.CUSTOM_SCHEDULE_CALENDAR_NEXT_BTN)
                .clickable(
                    interactionSource = nextInteractionSource,
                    indication = null,
                    enabled = canNext,
                    role = Role.Button,
                    onClick = onNextClick,
                )
                .semantics { contentDescription = "다음 달" },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(YakColors.CanvasBg)
                    .indication(
                        interactionSource = nextInteractionSource,
                        indication = LocalIndication.current,
                    ),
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
}

@Composable
private fun MonthlyCalendarDialogPage(
    pageMonthIndex: Int,
    todayEpochDay: Long,
    selectedEpochDay: Long,
    maxEpochDay: Long,
    minSelectableEpochDay: Long = todayEpochDay,
    attachDayTestTags: Boolean,
    onSelectDate: (Long) -> Unit,
) {
    val metrics = remember(pageMonthIndex) {
        val (year, month) = monthIndexToYearMonth(pageMonthIndex)
        val daysCount = daysInCivilMonth(year, month)
        val firstDayEpoch = civilDateToEpochDay(year, month, 1)
        val leadingBlanks = dayOfWeekSunday0(firstDayEpoch)
        Triple(month, daysCount, firstDayEpoch to leadingBlanks)
    }
    val (pageMonth, daysCount, epochAndBlanks) = metrics
    val (firstDayEpoch, leadingBlanks) = epochAndBlanks
    val rowCount = (leadingBlanks + daysCount + 6) / 7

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
                        Spacer(modifier = Modifier.weight(1f).height(48.dp))
                    } else {
                        val cellEpoch = firstDayEpoch + (dayNum - 1).toLong()
                        val enabled = cellEpoch in minSelectableEpochDay..maxEpochDay
                        val isToday = cellEpoch == todayEpochDay
                        val isSelected = cellEpoch == selectedEpochDay

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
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
                                    if (attachDayTestTags) {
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

/** Exposed as `internal` for unit tests in `:core:designsystem`. */
internal fun alarmSlotLabel(idx: Int): String = "${idx.coerceAtLeast(0) + 1}회차"
