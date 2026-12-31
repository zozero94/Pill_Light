package zero.pilllight.core.designsystem

import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import zero.pilllight.core.model.KOREAN_WEEKDAYS
import zero.pilllight.core.model.civilDateToEpochDay
import zero.pilllight.core.model.dayOfWeekSunday0
import zero.pilllight.core.model.daysInCivilMonth
import zero.pilllight.core.model.epochDayToCivilDate
import zero.pilllight.core.model.formatMonthDayShortKorean

/** Exposed as `internal` for unit tests in `:core:designsystem`. */
@Composable
internal fun MonthlyCalendarDialog(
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
