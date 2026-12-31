package zero.pilllight.core.designsystem

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import zero.pilllight.core.model.formatMonthDayShortKorean

@Composable
internal fun SchedulePeriodSection(
    isUnlimited: Boolean,
    todayEpochDay: Long,
    startEpochDay: Long,
    startDayOffset: Int,
    endEpochDay: Long,
    totalDays: Int,
    totalDoses: Int,
    canStartToday: Boolean,
    onUnlimitedChange: (Boolean) -> Unit,
    onSelectStartDayOffset: (Int) -> Unit,
    onOpenCalendar: () -> Unit,
    onTotalDaysChange: (Int) -> Unit,
) {
    val focusManager = LocalFocusManager.current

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
                            onUnlimitedChange(it)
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
                    text = if (isUnlimited) "∞ 무제한" else formatMonthDayShortKorean(endEpochDay),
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
                                onSelectStartDayOffset(offset)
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
                            onOpenCalendar()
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
                            text = "총 ${totalDoses}회",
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
                    onValueChange = onTotalDaysChange,
                )
            }
        }
    }
}
