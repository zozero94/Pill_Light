package zero.friends.pilllight.core.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Shared custom schedule bottom sheet matching Stitch `2795645798dd4b70b13541d987d8abc1`.
 * Reused by DUR Result ("직접 설정하기 ›") and Bag Detail ("시간 수정 칩").
 */
@Composable
fun YakCustomScheduleBottomSheet(
    initialStartDayOffset: Int = 0,
    initialDailyTimesMinuteOfDay: List<Int> = listOf(8 * 60, 12 * 60 + 30, 18 * 60 + 30),
    initialTotalDays: Int = 3,
    onApply: (startDayOffset: Int, dailyTimesMinuteOfDay: List<Int>, totalDays: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var startDayOffset by remember(initialStartDayOffset) {
        mutableIntStateOf(initialStartDayOffset.coerceIn(0, 60))
    }
    var showDatePicker by remember { mutableStateOf(false) }

    val defaultTimes = listOf(8 * 60, 12 * 60 + 30, 18 * 60 + 30)
    var dailyCount by remember(initialDailyTimesMinuteOfDay) {
        mutableIntStateOf(initialDailyTimesMinuteOfDay.size.coerceIn(1, 3))
    }
    val times = remember(initialDailyTimesMinuteOfDay) {
        mutableStateListOf<Int>().apply {
            val seed = initialDailyTimesMinuteOfDay.take(3)
            addAll(seed)
            while (size < 3) {
                add(defaultTimes[size])
            }
        }
    }
    var editingSlotIndex by remember { mutableStateOf<Int?>(null) }
    var totalDays by remember(initialTotalDays) {
        mutableIntStateOf(initialTotalDays.coerceIn(1, 90))
    }
    val totalDoses = dailyCount * totalDays

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(YakColors.ModalScrim)
            .statusBarsPadding()
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(YakColors.CardWhite)
                .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .pointerInput(Unit) { detectTapGestures {} }
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Drag Handle
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(YakColors.BorderSubtle),
            )

            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "복용 일정 직접 설정",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = YakColors.TextPrimary,
                )
                YakCloseIconButton(onClick = onDismiss)
            }

            // 1. Start Date
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "시작 날짜",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.TextSecondary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(0 to "오늘", 1 to "내일", 2 to "모레").forEach { (offset, label) ->
                        val selected = !showDatePicker && startDayOffset == offset
                        ScheduleChip(
                            label = label,
                            selected = selected,
                            onClick = {
                                startDayOffset = offset
                                showDatePicker = false
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    val customDateSelected = showDatePicker || startDayOffset >= 3
                    val dateChipLabel = if (startDayOffset >= 3) "${startDayOffset}일 뒤" else "날짜 선택"
                    ScheduleChip(
                        label = dateChipLabel,
                        selected = customDateSelected,
                        onClick = { showDatePicker = !showDatePicker },
                        modifier = Modifier.weight(1.35f),
                    )
                }

                AnimatedVisibility(visible = showDatePicker) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(YakColors.CanvasBg)
                            .border(1.dp, YakColors.DividerSubtle, RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "며칠 뒤부터 시작할까요?",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.TextSecondary,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(3, 4, 5, 6, 7).forEach { delta ->
                                val selected = startDayOffset == delta
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) YakColors.SafeGreen else YakColors.CardWhite)
                                        .border(
                                            1.dp,
                                            if (selected) YakColors.SafeGreen else YakColors.BorderSubtle,
                                            RoundedCornerShape(10.dp),
                                        )
                                        .clickable(role = Role.Button) {
                                            startDayOffset = delta
                                            showDatePicker = false
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "+${delta}일",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) Color.White else YakColors.TextPrimary,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. Daily Count
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "하루 복용 횟수",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = YakColors.TextSecondary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    (1..3).forEach { count ->
                        val selected = dailyCount == count
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) YakColors.SafeGreenTint else YakColors.CanvasBg)
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) YakColors.SafeGreen else YakColors.BorderSubtle,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .clickable(role = Role.Button) {
                                    dailyCount = count
                                    if (editingSlotIndex != null && editingSlotIndex!! >= count) {
                                        editingSlotIndex = null
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "하루 ${count}번",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) YakColors.OnSafeGreenTint else YakColors.TextSecondary,
                            )
                        }
                    }
                }
            }

            // 3. Alarm Times
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "알림 시간",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = YakColors.TextSecondary,
                    )
                    Text(
                        text = "눌러서 수정",
                        fontSize = 12.sp,
                        color = YakColors.TextMuted,
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (idx in 0 until dailyCount) {
                        val minuteOfDay = times[idx]
                        val slotName = when {
                            dailyCount == 1 -> "1회차"
                            dailyCount == 2 && idx == 0 -> "1회차 (아침)"
                            dailyCount == 2 -> "2회차 (저녁)"
                            idx == 0 -> "1회차 (아침)"
                            idx == 1 -> "2회차 (점심)"
                            else -> "3회차 (저녁)"
                        }
                        val isEditing = editingSlotIndex == idx
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(YakColors.CanvasBg)
                                .border(
                                    1.dp,
                                    if (isEditing) YakColors.SafeGreen else YakColors.DividerSubtle,
                                    RoundedCornerShape(14.dp),
                                )
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(role = Role.Button) {
                                        editingSlotIndex = if (isEditing) null else idx
                                    },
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
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(YakColors.CardWhite)
                                        .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(10.dp))
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = "${formatScheduleTimeKorean(minuteOfDay)} ›",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = YakColors.TextPrimary,
                                    )
                                }
                            }

                            AnimatedVisibility(visible = isEditing) {
                                InlineTimeStepper(
                                    minuteOfDay = minuteOfDay,
                                    onChange = { next -> times[idx] = next },
                                )
                            }
                        }
                    }
                }
            }

            // 4. Total Days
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
                        fontSize = 14.sp,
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
                            text = "총 ${totalDoses}포",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.OnSafeGreenTint,
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StepperCircleButton(
                        label = "−",
                        enabled = totalDays > 1,
                        onClick = { totalDays = (totalDays - 1).coerceAtLeast(1) },
                    )
                    Text(
                        text = "${totalDays}일",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = YakColors.TextPrimary,
                        modifier = Modifier.padding(horizontal = 4.dp),
                        textAlign = TextAlign.Center,
                    )
                    StepperCircleButton(
                        label = "+",
                        enabled = totalDays < 90,
                        onClick = { totalDays = (totalDays + 1).coerceAtMost(90) },
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            // Primary Apply CTA
            Button(
                onClick = {
                    val activeTimes = times.take(dailyCount).sorted()
                    onApply(startDayOffset, activeTimes, totalDays)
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
                    text = "이 일정으로 적용하기",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun ScheduleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) YakColors.SafeGreen else YakColors.CanvasBg)
            .border(
                width = 1.dp,
                color = if (selected) YakColors.SafeGreen else YakColors.BorderSubtle,
                shape = RoundedCornerShape(999.dp),
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            color = if (selected) Color.White else YakColors.TextSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun InlineTimeStepper(
    minuteOfDay: Int,
    onChange: (Int) -> Unit,
) {
    val clamped = ((minuteOfDay % 1440) + 1440) % 1440
    val hour24 = clamped / 60
    val minute = clamped % 60
    val isPm = hour24 >= 12
    val displayHour = when {
        hour24 == 0 -> 12
        hour24 > 12 -> hour24 - 12
        else -> hour24
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = 38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(YakColors.CardWhite)
                .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(10.dp))
                .clickable(role = Role.Button) {
                    val toggled = if (isPm) clamped - 720 else clamped + 720
                    onChange(((toggled % 1440) + 1440) % 1440)
                }
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (isPm) "오후" else "오전",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = YakColors.OnSafeGreenTint,
            )
        }

        StepperCircleButton(
            label = "−",
            enabled = true,
            onClick = { onChange(((clamped - 60) % 1440 + 1440) % 1440) },
        )
        Text(
            text = "${displayHour}시",
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = YakColors.TextPrimary,
        )
        StepperCircleButton(
            label = "+",
            enabled = true,
            onClick = { onChange((clamped + 60) % 1440) },
        )

        StepperCircleButton(
            label = "−",
            enabled = true,
            onClick = {
                val base = hour24 * 60
                val nextMin = ((minute - 5) % 60 + 60) % 60
                onChange(base + nextMin)
            },
        )
        Text(
            text = "${minute.toString().padStart(2, '0')}분",
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = YakColors.TextPrimary,
        )
        StepperCircleButton(
            label = "+",
            enabled = true,
            onClick = {
                val base = hour24 * 60
                val nextMin = (minute + 5) % 60
                onChange(base + nextMin)
            },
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
            .sizeIn(minWidth = 36.dp, minHeight = 36.dp)
            .clip(CircleShape)
            .background(if (enabled) YakColors.CardWhite else YakColors.CanvasBg)
            .border(1.dp, YakColors.BorderSubtle, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = if (enabled) YakColors.TextPrimary else YakColors.TextMuted,
        )
    }
}

private fun formatScheduleTimeKorean(minuteOfDay: Int): String {
    val clamped = ((minuteOfDay % 1440) + 1440) % 1440
    val hour24 = clamped / 60
    val minute = clamped % 60
    val period = if (hour24 < 12) "오전" else "오후"
    val displayHour = when {
        hour24 == 0 -> 12
        hour24 > 12 -> hour24 - 12
        else -> hour24
    }
    return "$period ${displayHour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
}
