package zero.pilllight.core.designsystem

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.time.Duration.Companion.hours
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.DoseRecurrence
import zero.pilllight.core.model.ScheduleDuration
import zero.pilllight.core.model.clockTime
import zero.pilllight.core.model.dayOfWeekSunday0
import zero.pilllight.core.model.defaultSlotMinutesForDailyCount
import zero.pilllight.core.model.evaluateWindowPreview
import zero.pilllight.core.model.hasRemainingSlotToday

private val DEFAULT_ADDITIONAL_SLOT_GAP_MINUTES: Int = 3.hours.inWholeMinutes.toInt()
private val LATEST_PICKER_MINUTE_OF_DAY: Int = clockTime(23, 59).inWholeMinutes.toInt()
private val PICKER_STEP_MINUTES: Int = clockTime(0, 5).inWholeMinutes.toInt()
internal val DEFAULT_FALLBACK_SLOT_MINUTE_OF_DAY: Int = clockTime(8, 0).inWholeMinutes.toInt()

private val IntListSaver = listSaver<List<Int>, Int>(
    save = { it.toList() },
    restore = { it.toList() },
)

private val IntSetSaver = listSaver<Set<Int>, Int>(
    save = { it.sorted() },
    restore = { it.toSet() },
)

internal enum class RecurrenceTab(val label: String, val tagSuffix: String) {
    DAILY("매일", "daily"),
    WEEKLY("매주", "weekly"),
    INTERVAL("간격", "interval"),
}

internal enum class StartDaySelectionMode {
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
                SchedulePeriodSection(
                    isUnlimited = isUnlimited,
                    todayEpochDay = todayEpochDay,
                    startEpochDay = startEpochDay,
                    startDayOffset = startDayOffset,
                    endEpochDay = windowPreview.endEpochDay,
                    totalDays = totalDays,
                    totalDoses = windowPreview.totalDoses,
                    canStartToday = canStartToday,
                    onUnlimitedChange = { isUnlimited = it },
                    onSelectStartDayOffset = { offset ->
                        startDayOffset = offset
                        startDaySelectionModeName = if (offset == 0) {
                            StartDaySelectionMode.AUTO.name
                        } else {
                            StartDaySelectionMode.MANUAL.name
                        }
                    },
                    onOpenCalendar = { showCalendarDialog = true },
                    onTotalDaysChange = { totalDays = it },
                )
                ScheduleRecurrenceSection(
                    selectedTab = selectedTab,
                    startEpochDay = startEpochDay,
                    selectedWeekdays = selectedWeekdays,
                    intervalDays = intervalDays,
                    dailyCount = dailyCount,
                    timesList = timesList,
                    onSelectTab = { selectedTabName = it.name },
                    onSelectedWeekdaysChange = { selectedWeekdays = it },
                    onIntervalDaysChange = { intervalDays = it },
                    onDailyCountChange = ::updateDailyCount,
                    onEditSlotIndex = { editingSlotIndex = it },
                )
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

/** Exposed as `internal` for unit tests in `:core:designsystem`. */
internal fun alarmSlotLabel(idx: Int): String = "${idx.coerceAtLeast(0) + 1}회차"
