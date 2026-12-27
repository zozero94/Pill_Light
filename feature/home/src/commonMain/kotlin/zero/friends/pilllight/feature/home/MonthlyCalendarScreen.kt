package zero.friends.pilllight.feature.home

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.distinctUntilChanged
import zero.friends.pilllight.core.designsystem.YakColors
import zero.friends.pilllight.core.designsystem.YakTestTags
import zero.friends.pilllight.core.model.CalendarDayStatus
import zero.friends.pilllight.core.model.CalendarDaySummary
import zero.friends.pilllight.core.model.EpochDay
import zero.friends.pilllight.core.model.KOREAN_WEEKDAYS
import zero.friends.pilllight.core.model.civilDateToEpochDay
import zero.friends.pilllight.core.model.dayOfWeekSunday0
import zero.friends.pilllight.core.model.daysInCivilMonth
import zero.friends.pilllight.core.model.epochDayToCivilDate

/**
 * Independent Monthly Medication Calendar screen matching Stitch `2d25425b232a40d79ac5f74b1511a67b`.
 * Read-only history + Bag Detail navigation with an inline bottom native ad slot and no bottom nav bar.
 */
@Composable
fun MonthlyCalendarScreen(
    state: MonthlyCalendarUiState,
    onIntent: (MonthlyCalendarIntent) -> Unit,
    modifier: Modifier = Modifier,
    bannerSlot: (@Composable (Modifier) -> Unit)? = null,
) {
    val selectedDay = state.selectedEpochDay
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(YakColors.CanvasBg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // 1. Top Navigation Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { onIntent(MonthlyCalendarIntent.NavigateBack) }
                        .semantics { contentDescription = "뒤로가기" }
                        .testTag(YakTestTags.CALENDAR_BACK_BTN),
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
                    text = "복약 캘린더",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = YakColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
            }

            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "오늘 날짜로 이동",
                    ) { onIntent(MonthlyCalendarIntent.JumpToToday) }
                    .padding(horizontal = 4.dp)
                    .testTag(YakTestTags.CALENDAR_TODAY_BTN),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(YakColors.SafeGreenTint)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = "오늘",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = YakColors.OnSafeGreenTint,
                        maxLines = 1,
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 2. Monthly Summary Card
            MonthlySummaryCard(
                monthLabel = state.monthLabel,
                elapsedScheduledDoses = state.stats.elapsedScheduledDoses,
                completionRatePercent = state.stats.completionRatePercent,
                perfectDaysCount = state.stats.perfectDaysCount,
                streakDays = state.stats.streakDays,
                canGoPreviousMonth = state.canGoPreviousMonth,
                canGoNextMonth = state.canGoNextMonth,
                onPreviousMonth = { onIntent(MonthlyCalendarIntent.PreviousMonth) },
                onNextMonth = { onIntent(MonthlyCalendarIntent.NextMonth) },
            )

            // 3. Monthly Grid Card (swipe left/right to move months)
            MonthlyGridCard(
                displayedYear = state.displayedYear,
                displayedMonth = state.displayedMonth,
                todayEpochDay = state.todayEpochDay,
                monthDays = state.monthDays,
                monthDaysByPage = state.monthDaysByPage,
                selectedEpochDay = selectedDay,
                onSelectDay = { epochDay -> onIntent(MonthlyCalendarIntent.SelectDay(epochDay)) },
                onSelectMonth = { year, month -> onIntent(MonthlyCalendarIntent.SelectMonth(year, month)) },
            )

            // 4. Selected Date Dose History Section
            if (selectedDay != null) {
                val selectedDate = epochDayToCivilDate(selectedDay.value)
                val selectedWeekday = KOREAN_WEEKDAYS[dayOfWeekSunday0(selectedDay.value)]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${selectedDate.month}월 ${selectedDate.day}일 ($selectedWeekday)",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = YakColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { heading() },
                    )
                    if (state.selectedDayTotalCount > 0) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(YakColors.SoftSurfaceChip)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "${state.selectedDayTakenCount}/${state.selectedDayTotalCount}회 완료",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = YakColors.TextSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            if (state.isLoaded && state.selectedDaySlots.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(YakColors.CardWhite)
                        .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(16.dp))
                        .padding(horizontal = 20.dp, vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "이 날은 예정된 복용 일정이 없어요",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = YakColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
            } else if (state.selectedDaySlots.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    state.selectedDaySlots.forEach { slot ->
                        CalendarSlotCard(
                            item = slot,
                            onClick = {
                                slot.bagDetailTarget?.let { target ->
                                    onIntent(MonthlyCalendarIntent.OpenSlotDetail(target))
                                }
                            },
                        )
                    }
                }
            }

            if (bannerSlot != null) {
                bannerSlot(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                )
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun MonthlySummaryCard(
    monthLabel: String,
    elapsedScheduledDoses: Int,
    completionRatePercent: Int,
    perfectDaysCount: Int,
    streakDays: Int,
    canGoPreviousMonth: Boolean,
    canGoNextMonth: Boolean,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
) {
    val hasElapsedRecords = elapsedScheduledDoses > 0
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(YakColors.CardWhite)
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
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
                    .clickable(enabled = canGoPreviousMonth, role = Role.Button, onClick = onPreviousMonth)
                    .semantics { contentDescription = "이전 달" }
                    .testTag(YakTestTags.CALENDAR_PREV_MONTH_BTN),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "‹",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (canGoPreviousMonth) YakColors.TextPrimary else YakColors.TextMuted.copy(alpha = 0.4f),
                )
            }
            Text(
                text = monthLabel,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
                color = YakColors.TextPrimary,
                maxLines = 1,
                modifier = Modifier.testTag(YakTestTags.CALENDAR_MONTH_LABEL),
            )
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(enabled = canGoNextMonth, role = Role.Button, onClick = onNextMonth)
                    .semantics { contentDescription = "다음 달" }
                    .testTag(YakTestTags.CALENDAR_NEXT_MONTH_BTN),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "›",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (canGoNextMonth) YakColors.TextPrimary else YakColors.TextMuted.copy(alpha = 0.4f),
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(YakColors.DividerSubtle),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SummaryMetricColumn(
                label = "달성률",
                value = if (hasElapsedRecords) "${completionRatePercent}%" else "-",
                spokenValue = if (hasElapsedRecords) "${completionRatePercent}퍼센트" else "기록 없음",
                valueColor = if (hasElapsedRecords) YakColors.OnSafeGreenTint else YakColors.TextSecondary,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(34.dp)
                    .background(YakColors.DividerSubtle),
            )
            SummaryMetricColumn(
                label = "모두 먹은 날",
                value = "${perfectDaysCount}일",
                spokenValue = "${perfectDaysCount}일",
                valueColor = YakColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(34.dp)
                    .background(YakColors.DividerSubtle),
            )
            SummaryMetricColumn(
                label = "연속 복약",
                value = "${streakDays}일",
                spokenValue = "${streakDays}일",
                valueColor = YakColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SummaryMetricColumn(
    label: String,
    value: String,
    spokenValue: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .padding(horizontal = 4.dp)
            .clearAndSetSemantics { contentDescription = "$label $spokenValue" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = YakColors.TextSecondary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold,
            color = valueColor,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonthlyGridCard(
    displayedYear: Int,
    displayedMonth: Int,
    todayEpochDay: EpochDay?,
    monthDays: List<CalendarDaySummary>,
    monthDaysByPage: Map<Int, List<CalendarDaySummary>>,
    selectedEpochDay: EpochDay?,
    onSelectDay: (EpochDay) -> Unit,
    onSelectMonth: (year: Int, month: Int) -> Unit,
) {
    val targetPage = remember(displayedYear, displayedMonth) {
        yearMonthToPageIndex(displayedYear, displayedMonth)
    }
    val pagerState = rememberPagerState(
        initialPage = targetPage,
        pageCount = { CALENDAR_TOTAL_MONTH_PAGES },
    )
    var programmaticTargetPage by remember { mutableStateOf<Int?>(null) }
    val currentTargetPage by rememberUpdatedState(targetPage)
    val currentOnSelectMonth by rememberUpdatedState(onSelectMonth)

    LaunchedEffect(targetPage) {
        if (pagerState.currentPage != targetPage) {
            programmaticTargetPage = targetPage
            try {
                if (kotlin.math.abs(pagerState.currentPage - targetPage) <= 2) {
                    pagerState.animateScrollToPage(targetPage)
                } else {
                    pagerState.scrollToPage(targetPage)
                }
            } finally {
                if (programmaticTargetPage == targetPage) {
                    programmaticTargetPage = null
                }
            }
        }
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { settled ->
                val pendingTarget = programmaticTargetPage
                if (pendingTarget != null && settled != pendingTarget) return@collect
                if (settled != currentTargetPage) {
                    val (year, month) = pageIndexToYearMonth(settled)
                    currentOnSelectMonth(year, month)
                }
            }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(YakColors.CardWhite)
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            KOREAN_WEEKDAYS.forEachIndexed { idx, label ->
                Text(
                    text = label,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = calendarWeekdayColor(idx, defaultColor = YakColors.TextSecondary),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        HorizontalPager(
            state = pagerState,
            pageSpacing = 12.dp,
            verticalAlignment = Alignment.Top,
            key = { it },
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(),
        ) { page ->
            val pageDays = monthDaysByPage[page]
                ?: if (page == targetPage && monthDays.isNotEmpty()) {
                    monthDays
                } else {
                    remember(page, todayEpochDay) {
                        val (year, month) = pageIndexToYearMonth(page)
                        buildSkeletonMonthDays(year = year, month = month, todayEpochDay = todayEpochDay)
                    }
                }
            val weeks = remember(pageDays) {
                val leadingBlanks = pageDays.firstOrNull()?.weekdaySunday0 ?: 0
                val cells: List<CalendarDaySummary?> = List(leadingBlanks) { null } + pageDays
                cells.chunked(7)
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                weeks.forEach { week ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        for (col in 0 until 7) {
                            val day = week.getOrNull(col)
                            if (day == null) {
                                Spacer(modifier = Modifier.weight(1f).height(56.dp))
                            } else {
                                MonthlyDayCell(
                                    day = day,
                                    isSelected = day.epochDay == selectedEpochDay,
                                    onClick = { onSelectDay(day.epochDay) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
                .height(1.dp)
                .background(YakColors.DividerSubtle),
        )

        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp)
                .clearAndSetSemantics {
                    contentDescription = "범례: 초록 모두 복용, 노랑 일부 복용, 빨강 미복용, 회색 복용 예정"
                },
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LegendItem(dotColor = YakColors.SafeGreen, label = "완료")
            LegendItem(dotColor = YakColors.WarnYellow, label = "일부")
            LegendItem(dotColor = YakColors.CalendarSundayRed, label = "미복용")
            LegendItem(dotColor = YakColors.TextMuted.copy(alpha = 0.65f), label = "예정")
        }
    }
}

@Composable
private fun MonthlyDayCell(
    day: CalendarDaySummary,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dotColor = when (day.status) {
        CalendarDayStatus.AllTaken -> YakColors.SafeGreen
        CalendarDayStatus.Partial -> YakColors.WarnYellow
        CalendarDayStatus.Missed -> YakColors.CalendarSundayRed
        CalendarDayStatus.Upcoming -> YakColors.TextMuted.copy(alpha = 0.65f)
        CalendarDayStatus.NoSchedule -> Color.Transparent
    }
    val statusText = calendarStatusLabel(day.status)
    val numberColor = if (isSelected) {
        YakColors.OnSafeGreenTint
    } else {
        calendarWeekdayColor(day.weekdaySunday0, defaultColor = YakColors.TextPrimary)
    }

    Column(
        modifier = modifier
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (isSelected) YakColors.SafeGreenTint else Color.Transparent)
            .then(
                if (isSelected) {
                    Modifier.border(1.5.dp, YakColors.SafeGreen, RoundedCornerShape(12.dp))
                } else {
                    Modifier
                },
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                selected = isSelected
                contentDescription = buildString {
                    append("${day.date.month}월 ${day.date.day}일 ")
                    append("${KOREAN_WEEKDAYS[day.weekdaySunday0]}요일")
                    if (day.isToday) append(", 오늘")
                    append(", $statusText")
                }
            }
            .testTag("${YakTestTags.CALENDAR_DAY_PREFIX}${day.epochDay}")
            .padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Text(
            text = day.date.day.toString(),
            fontSize = 14.sp,
            fontWeight = if (isSelected || day.isToday) FontWeight.ExtraBold else FontWeight.SemiBold,
            color = numberColor,
            maxLines = 1,
            softWrap = false,
        )
        // Reserve identical slot height on every cell so the row containing Today stays perfectly aligned
        Box(
            modifier = Modifier.height(13.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (day.isToday) {
                Text(
                    text = "오늘",
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.OnSafeGreenTint,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
    }
}

private fun buildSkeletonMonthDays(
    year: Int,
    month: Int,
    todayEpochDay: EpochDay?,
): List<CalendarDaySummary> {
    val safeMonth = month.coerceIn(1, 12)
    val start = EpochDay(civilDateToEpochDay(year, safeMonth, 1))
    val count = daysInCivilMonth(year, safeMonth)
    return (0 until count).map { offset ->
        val day = start + offset.toLong()
        CalendarDaySummary(
            epochDay = day,
            date = epochDayToCivilDate(day.value),
            weekdaySunday0 = dayOfWeekSunday0(day.value),
            status = CalendarDayStatus.NoSchedule,
            takenCount = 0,
            totalCount = 0,
            isToday = day == todayEpochDay,
        )
    }
}

@Composable
private fun LegendItem(dotColor: Color, label: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = YakColors.TextSecondary,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CalendarSlotCard(
    item: CalendarDaySlotItem,
    onClick: () -> Unit,
) {
    val badgeBg: Color
    val badgeInk: Color
    val badgeLabel: String
    when (item.status) {
        CalendarSlotDisplayStatus.Taken -> {
            badgeBg = YakColors.SafeGreenTint
            badgeInk = YakColors.OnSafeGreenTint
            badgeLabel = "복용 완료 ✓"
        }
        CalendarSlotDisplayStatus.DueNow -> {
            badgeBg = YakColors.WarnYellowTint
            badgeInk = YakColors.OnWarnYellowTint
            badgeLabel = "지금 먹을 시간"
        }
        CalendarSlotDisplayStatus.Missed -> {
            badgeBg = YakColors.DangerRedTint
            badgeInk = YakColors.OnDangerRedTint
            badgeLabel = "미복용"
        }
        CalendarSlotDisplayStatus.Upcoming -> {
            badgeBg = YakColors.SoftSurfaceChip
            badgeInk = YakColors.TextSecondary
            badgeLabel = "복용 예정"
        }
    }

    val clickModifier = if (item.bagDetailTarget != null) {
        Modifier.clickable(
            role = Role.Button,
            onClickLabel = "약봉투 상세 보기",
            onClick = onClick,
        )
    } else {
        Modifier
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(YakColors.CardWhite)
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(16.dp))
            .then(clickModifier)
            .testTag("${YakTestTags.CALENDAR_SLOT_PREFIX}${item.scheduledAt}")
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = item.timeLabel,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = YakColors.TextPrimary,
                    maxLines = 1,
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(badgeBg)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = badgeLabel,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = badgeInk,
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = item.bagTitle,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = YakColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.drugSummary.isNotBlank()) {
                Text(
                    text = item.drugSummary,
                    fontSize = 12.5.sp,
                    color = YakColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (item.bagDetailTarget != null) {
            Text(
                text = "›",
                fontSize = 20.sp,
                fontWeight = FontWeight.Medium,
                color = YakColors.TextMuted,
                modifier = Modifier
                    .padding(start = 10.dp)
                    .clearAndSetSemantics {},
            )
        }
    }
}
