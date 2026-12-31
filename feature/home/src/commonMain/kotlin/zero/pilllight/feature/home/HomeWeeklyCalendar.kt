package zero.pilllight.feature.home

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import zero.pilllight.core.designsystem.YakCheckBadgeIcon
import zero.pilllight.core.designsystem.YakColors
import zero.pilllight.core.designsystem.YakTestTags
import zero.pilllight.core.model.CalendarDayStatus
import zero.pilllight.core.model.CalendarDaySummary
import zero.pilllight.core.model.EpochDay
import zero.pilllight.core.model.KOREAN_WEEKDAYS
import zero.pilllight.core.model.epochDayToCivilDate

@Composable
internal fun WeeklyCalendarCard(
    monthLabel: String,
    days: List<CalendarDaySummary>,
    daysByPage: Map<Int, List<CalendarDaySummary>>,
    todayEpochDay: EpochDay?,
    selectedEpochDay: EpochDay?,
    notice: String?,
    onSelectDay: (EpochDay) -> Unit,
    onSwipeWeek: (EpochDay) -> Unit,
    onOpenMonthlyCalendar: () -> Unit,
    onDismissNotice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val anchorDay = selectedEpochDay ?: days.firstOrNull()?.epochDay ?: todayEpochDay
    val targetWeekPage = anchorDay?.let(::epochDayToWeekPageIndex)
    val pagerState = rememberSyncedCalendarPagerState(
        targetPage = targetWeekPage ?: 0,
        pageCount = WEEKLY_PAGER_TOTAL_WEEKS,
        onUserSettledPage = { settled ->
            if (targetWeekPage != null) {
                onSwipeWeek(weekPageIndexToSundayEpochDay(settled))
            }
        },
    )

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(YakColors.CardWhite)
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = monthLabel.ifBlank { "이번 주 복약" },
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                color = YakColors.TextPrimary,
            )
            val monthlyCalendarInteractionSource = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(YakTestTags.HOME_OPEN_MONTHLY_CALENDAR_BTN)
                    .clickable(
                        interactionSource = monthlyCalendarInteractionSource,
                        indication = null,
                        role = Role.Button,
                        onClickLabel = "월간 캘린더 열기",
                        onClick = onOpenMonthlyCalendar,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(YakColors.SafeGreenTint)
                        .indication(
                            interactionSource = monthlyCalendarInteractionSource,
                            indication = LocalIndication.current,
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "월간 캘린더 ›",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = YakColors.OnSafeGreenTint,
                    )
                }
            }
        }

        if (anchorDay != null) {
            HorizontalPager(
                state = pagerState,
                pageSpacing = 8.dp,
                key = { it },
                modifier = Modifier.fillMaxWidth(),
            ) { page ->
                val fallbackDays = remember(page, todayEpochDay) {
                    buildSkeletonWeekDays(page = page, todayEpochDay = todayEpochDay)
                }
                val pageDays = daysByPage[page]
                    ?: if (page == targetWeekPage && days.isNotEmpty()) days else fallbackDays

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    pageDays.forEach { day ->
                        WeeklyDayCell(
                            day = day,
                            isSelected = day.epochDay == selectedEpochDay,
                            onSelectDay = onSelectDay,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        notice?.let { message ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(YakColors.SoftSurfaceChip)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "안내 닫기",
                        onClick = onDismissNotice,
                    )
                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                    .testTag(YakTestTags.HOME_CALENDAR_NOTICE)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = message,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = YakColors.TextSecondary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "확인",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.TextPrimary,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }
}

private fun buildSkeletonWeekDays(
    page: Int,
    todayEpochDay: EpochDay?,
): List<CalendarDaySummary> {
    val sunday = weekPageIndexToSundayEpochDay(page)
    return (0L until DAYS_IN_WEEK).map { offset ->
        val day = sunday + offset
        CalendarDaySummary(
            epochDay = day,
            date = epochDayToCivilDate(day.value),
            weekdaySunday0 = offset.toInt(),
            status = CalendarDayStatus.NoSchedule,
            takenCount = 0,
            totalCount = 0,
            isToday = day == todayEpochDay,
        )
    }
}

@Composable
private fun WeeklyDayCell(
    day: CalendarDaySummary,
    isSelected: Boolean,
    onSelectDay: (EpochDay) -> Unit,
    modifier: Modifier = Modifier,
) {
    val weekdayColor = calendarWeekdayColor(day.weekdaySunday0, defaultColor = YakColors.TextSecondary)
    val statusLabel = calendarStatusLabel(day.status)
    Column(
        modifier = modifier
            .heightIn(min = 68.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (isSelected) YakColors.SafeGreenTint else Color.Transparent)
            .then(
                if (isSelected) {
                    Modifier.border(1.5.dp, YakColors.SafeGreen, RoundedCornerShape(12.dp))
                } else {
                    Modifier
                },
            )
            .clickable(
                role = Role.Button,
                onClickLabel = "${day.date.month}월 ${day.date.day}일 선택",
            ) { onSelectDay(day.epochDay) }
            .semantics(mergeDescendants = true) {
                selected = isSelected
                contentDescription = buildString {
                    append("${day.date.month}월 ${day.date.day}일 ")
                    append(KOREAN_WEEKDAYS[day.weekdaySunday0])
                    append("요일")
                    if (day.isToday) append(", 오늘")
                    append(", $statusLabel")
                }
            }
            .testTag("${YakTestTags.HOME_WEEKLY_DAY_PREFIX}${day.epochDay}")
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Text(
            text = KOREAN_WEEKDAYS[day.weekdaySunday0],
            fontSize = 11.sp,
            fontWeight = if (day.isToday || isSelected) FontWeight.Bold else FontWeight.Medium,
            color = if (day.isToday) YakColors.OnSafeGreenTint else weekdayColor,
            maxLines = 1,
            softWrap = false,
        )
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = 26.dp, minHeight = 26.dp)
                .then(
                    if (day.isToday && !isSelected) {
                        Modifier
                            .clip(CircleShape)
                            .border(1.5.dp, YakColors.SafeGreen, CircleShape)
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = day.date.day.toString(),
                fontSize = 13.5.sp,
                fontWeight = if (isSelected || day.isToday) FontWeight.ExtraBold else FontWeight.Bold,
                color = if (isSelected) {
                    YakColors.OnSafeGreenTint
                } else {
                    calendarWeekdayColor(day.weekdaySunday0, defaultColor = YakColors.TextPrimary)
                },
                maxLines = 1,
                softWrap = false,
            )
        }
        WeeklyCalendarStatusIndicator(status = day.status)
    }
}

@Composable
private fun WeeklyCalendarStatusIndicator(status: CalendarDayStatus) {
    Box(
        modifier = Modifier.size(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (status) {
            CalendarDayStatus.AllTaken -> {
                YakCheckBadgeIcon(
                    size = 16.dp,
                    containerColor = YakColors.SafeGreen,
                    checkmarkColor = Color.White,
                    strokeWidth = 1.7.dp,
                )
            }
            CalendarDayStatus.Partial -> {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(YakColors.WarnYellow),
                )
            }
            CalendarDayStatus.Missed -> {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(YakColors.CalendarSundayRed),
                )
            }
            CalendarDayStatus.Upcoming -> {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(YakColors.TextMuted.copy(alpha = 0.65f)),
                )
            }
            CalendarDayStatus.NoSchedule -> Unit
        }
    }
}

internal fun calendarStatusLabel(status: CalendarDayStatus): String = when (status) {
    CalendarDayStatus.AllTaken -> "모두 복용"
    CalendarDayStatus.Partial -> "일부 복용"
    CalendarDayStatus.Missed -> "미복용"
    CalendarDayStatus.Upcoming -> "복용 예정"
    CalendarDayStatus.NoSchedule -> "일정 없음"
}

@Composable
internal fun calendarWeekdayColor(weekdaySunday0: Int, defaultColor: Color): Color = when (weekdaySunday0) {
    0 -> YakColors.CalendarSundayRed
    6 -> YakColors.CalendarSaturdayBlue
    else -> defaultColor
}
