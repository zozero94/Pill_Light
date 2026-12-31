package zero.pilllight.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.KOREAN_WEEKDAYS
import zero.pilllight.core.model.dayOfWeekSunday0
import zero.pilllight.core.model.defaultSlotMinutesForDailyCount
import zero.pilllight.core.model.formatKoreanClockMinute

@Composable
internal fun ScheduleRecurrenceSection(
    selectedTab: RecurrenceTab,
    startEpochDay: Long,
    selectedWeekdays: Set<Int>,
    intervalDays: Int,
    dailyCount: Int,
    timesList: List<Int>,
    onSelectTab: (RecurrenceTab) -> Unit,
    onSelectedWeekdaysChange: (Set<Int>) -> Unit,
    onIntervalDaysChange: (Int) -> Unit,
    onDailyCountChange: (Int) -> Unit,
    onEditSlotIndex: (Int) -> Unit,
) {
    val focusManager = LocalFocusManager.current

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
                                    onSelectedWeekdaysChange(setOf(dayOfWeekSunday0(startEpochDay)))
                                }
                                onSelectTab(tab)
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
                                        val next = if (selected && selectedWeekdays.size > 1) {
                                            selectedWeekdays - weekdayIdx
                                        } else {
                                            selectedWeekdays + weekdayIdx
                                        }
                                        onSelectedWeekdaysChange(next)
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
                                onValueChange = onIntervalDaysChange,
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
                            onValueChange = onIntervalDaysChange,
                        )
                    }
                }
            }
        }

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
                        onValueChange = onDailyCountChange,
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
                    onValueChange = onDailyCountChange,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (idx in 0 until dailyCount) {
                val minuteOfDay = timesList.getOrElse(idx) {
                    defaultSlotMinutesForDailyCount(dailyCount).getOrElse(idx) {
                        DEFAULT_FALLBACK_SLOT_MINUTE_OF_DAY
                    }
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
                            onEditSlotIndex(idx)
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
}
