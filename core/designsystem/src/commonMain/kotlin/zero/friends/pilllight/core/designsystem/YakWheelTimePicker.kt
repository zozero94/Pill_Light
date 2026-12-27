package zero.friends.pilllight.core.designsystem

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.abs
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import zero.friends.pilllight.core.model.formatKoreanClockMinute

private val WHEEL_MINUTES_PER_DAY: Int = 1.days.inWholeMinutes.toInt()
private val WHEEL_MINUTES_PER_HOUR: Int = 1.hours.inWholeMinutes.toInt()
private const val WHEEL_VISIBLE_ROWS = 5
// Keep fade strictly within outer rows (0 and 4) so adjacent rows (1 and 3) stay crisp and readable.
private const val WHEEL_FADE_HEIGHT_MULTIPLIER = 0.85f
private const val WHEEL_SCALE_DROP_PER_HALF_VIEWPORT = 0.14f
private val WHEEL_MIN_ITEM_HEIGHT: Dp = 48.dp
private val WHEEL_CENTER_FONT_SIZE = 21.sp
private val WHEEL_ADJACENT_FONT_SIZE = 17.sp
private val WHEEL_OUTER_FONT_SIZE = 15.sp
private val AMPM_LABELS = listOf("오전", "오후")
private val HOUR_LABELS = (1..12).map { it.toString().padStart(2, '0') }
private val MINUTE_LABELS = (0..59).map { it.toString().padStart(2, '0') }

// 40 blocks keeps infinite drum-roll headroom while avoiding 10k+ virtual rows in scrollbars/A11y trees.
internal const val CYCLIC_WHEEL_REPEAT_BLOCKS = 40

internal data class Time12hParts(
    val isPm: Boolean,
    val hour12: Int,
    val minute: Int,
)

internal data class WheelVisibleItemSlice(
    val index: Int,
    val offset: Int,
    val size: Int,
)

internal fun normalizeMinuteOfDay(minuteOfDay: Int): Int =
    ((minuteOfDay % WHEEL_MINUTES_PER_DAY) + WHEEL_MINUTES_PER_DAY) % WHEEL_MINUTES_PER_DAY

internal fun decomposeMinuteOfDay12h(minuteOfDay: Int): Time12hParts {
    val normalized = normalizeMinuteOfDay(minuteOfDay)
    val hour24 = normalized / WHEEL_MINUTES_PER_HOUR
    val minute = normalized % WHEEL_MINUTES_PER_HOUR
    val isPm = hour24 >= 12
    val hour12 = when {
        hour24 == 0 -> 12
        hour24 > 12 -> hour24 - 12
        else -> hour24
    }
    return Time12hParts(isPm = isPm, hour12 = hour12, minute = minute)
}

internal fun composeMinuteOfDay12h(
    isPm: Boolean,
    hour12: Int,
    minute: Int,
): Int {
    val safeHour12 = hour12.coerceIn(1, 12)
    val safeMinute = minute.coerceIn(0, 59)
    val hour24 = when {
        !isPm && safeHour12 == 12 -> 0
        isPm && safeHour12 == 12 -> 12
        isPm -> safeHour12 + 12
        else -> safeHour12
    }
    return hour24 * WHEEL_MINUTES_PER_HOUR + safeMinute
}

internal fun cyclicWheelCenterIndex(
    itemCount: Int,
    valueIndex: Int,
    repeatBlocks: Int = CYCLIC_WHEEL_REPEAT_BLOCKS,
): Int {
    require(itemCount > 0) { "itemCount must be positive" }
    require(repeatBlocks > 0) { "repeatBlocks must be positive" }
    return (repeatBlocks / 2) * itemCount + valueIndex.mod(itemCount)
}

internal fun cyclicWheelRecenterTarget(
    currentIndex: Int,
    itemCount: Int,
    repeatBlocks: Int = CYCLIC_WHEEL_REPEAT_BLOCKS,
): Int? {
    // Need at least 4 blocks so maxDrift (= repeatBlocks / 4) is >= 1 full cycle from center.
    if (itemCount <= 0 || repeatBlocks < 4) return null
    val centerBlockStart = (repeatBlocks / 2) * itemCount
    val maxDrift = itemCount * (repeatBlocks / 4)
    return if (abs(currentIndex - centerBlockStart) >= maxDrift) {
        centerBlockStart + currentIndex.mod(itemCount)
    } else {
        null
    }
}

internal fun findCenteredWheelItemIndex(
    viewportStartOffset: Int,
    viewportEndOffset: Int,
    visibleItems: List<WheelVisibleItemSlice>,
    fallbackIndex: Int,
): Int {
    if (visibleItems.isEmpty()) return fallbackIndex
    val viewportCenter = (viewportStartOffset + viewportEndOffset) / 2
    return visibleItems.minByOrNull { item ->
        abs((item.offset + item.size / 2) - viewportCenter)
    }?.index ?: fallbackIndex
}

private fun findCenteredVisibleItemIndexZeroAlloc(
    listState: LazyListState,
    fallbackIndex: Int,
): Int {
    val layoutInfo = listState.layoutInfo
    val items = layoutInfo.visibleItemsInfo
    if (items.isEmpty()) return fallbackIndex
    val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
    var bestIndex = fallbackIndex
    var bestDistance = Int.MAX_VALUE
    for (i in items.indices) {
        val item = items[i]
        val distance = abs((item.offset + item.size / 2) - viewportCenter)
        if (distance < bestDistance) {
            bestDistance = distance
            bestIndex = item.index
        }
    }
    return bestIndex
}

/**
 * Shared KMP 3-column drum-roll wheel time picker (`오전/오후 · 시 · 분`)
 * used identically across Android and iOS.
 */
@Composable
fun YakWheelTimePickerDialog(
    title: String,
    initialMinuteOfDay: Int,
    forbiddenMinutesOfDay: Set<Int>,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedMinuteOfDay by rememberSaveable(initialMinuteOfDay) {
        mutableIntStateOf(normalizeMinuteOfDay(initialMinuteOfDay))
    }
    var isAnyWheelScrolling by remember { mutableStateOf(false) }
    val isDuplicateTime = selectedMinuteOfDay in forbiddenMinutesOfDay
    val canConfirm = !isDuplicateTime && !isAnyWheelScrolling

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
                .animateContentSize()
                .testTag(YakTestTags.CUSTOM_SCHEDULE_TIME_DIALOG),
            verticalArrangement = Arrangement.spacedBy(16.dp),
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
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = formatKoreanClockMinute(selectedMinuteOfDay, padHour = true),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (isDuplicateTime) YakColors.DangerRed else YakColors.OnSafeGreenTint,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag(YakTestTags.CUSTOM_SCHEDULE_TIME_SELECTED_TEXT),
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

            YakWheelTimePicker(
                selectedMinuteOfDay = selectedMinuteOfDay,
                onMinuteOfDayChanged = { selectedMinuteOfDay = it },
                onScrollingChanged = { isAnyWheelScrolling = it },
                modifier = Modifier.fillMaxWidth(),
            )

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
                            if (canConfirm) YakColors.SafeGreen else YakColors.SafeGreen.copy(alpha = 0.4f),
                        )
                        .clickable(enabled = canConfirm, role = Role.Button) {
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
fun YakWheelTimePicker(
    selectedMinuteOfDay: Int,
    onMinuteOfDayChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onScrollingChanged: (Boolean) -> Unit = {},
) {
    val normalizedSelected = normalizeMinuteOfDay(selectedMinuteOfDay)
    val selectedParts = remember(normalizedSelected) { decomposeMinuteOfDay12h(normalizedSelected) }
    // Synchronous holder prevents simultaneous multi-column flings from overwriting each other with stale state.
    val latestPartsHolder = remember { mutableStateOf(selectedParts) }
    LaunchedEffect(selectedParts) {
        latestPartsHolder.value = selectedParts
    }

    val currentOnChange by rememberUpdatedState(onMinuteOfDayChanged)
    val currentOnScrollingChanged by rememberUpdatedState(onScrollingChanged)

    var amPmScrolling by remember { mutableStateOf(false) }
    var hourScrolling by remember { mutableStateOf(false) }
    var minuteScrolling by remember { mutableStateOf(false) }
    LaunchedEffect(amPmScrolling, hourScrolling, minuteScrolling) {
        currentOnScrollingChanged(amPmScrolling || hourScrolling || minuteScrolling)
    }

    val density = LocalDensity.current
    val itemHeight: Dp = maxOf(WHEEL_MIN_ITEM_HEIGHT, with(density) { 28.sp.toDp() })
    val wheelHeight: Dp = itemHeight * WHEEL_VISIBLE_ROWS
    val fadeHeight: Dp = itemHeight * WHEEL_FADE_HEIGHT_MULTIPLIER
    val cardBg = YakColors.CardWhite
    // Consume leftover vertical drag/fling inside the wheel so the non-cyclic AM/PM column never moves the parent dialog scroll.
    val consumeWheelOverflow = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset = available.copy(x = 0f)

            override suspend fun onPostFling(
                consumed: Velocity,
                available: Velocity,
            ): Velocity = available.copy(x = 0f)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(wheelHeight)
            .nestedScroll(consumeWheelOverflow),
        contentAlignment = Alignment.Center,
    ) {
        // Shared center selection highlight bar across all 3 columns
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(itemHeight)
                .clip(RoundedCornerShape(14.dp))
                .background(YakColors.SafeGreenTint)
                .border(1.dp, YakColors.SafeGreen.copy(alpha = 0.45f), RoundedCornerShape(14.dp)),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            WheelColumn(
                labels = AMPM_LABELS,
                selectedValueIndex = if (selectedParts.isPm) 1 else 0,
                cyclic = false,
                itemHeight = itemHeight,
                columnDescription = "오전 오후 선택",
                valueDescription = { it },
                testTag = YakTestTags.CUSTOM_SCHEDULE_TIME_WHEEL_AMPM,
                onScrollingChanged = { amPmScrolling = it },
                onValueIndexSelected = { amPmIdx ->
                    val nextPm = amPmIdx == 1
                    val parts = latestPartsHolder.value
                    if (nextPm != parts.isPm) {
                        val updated = parts.copy(isPm = nextPm)
                        latestPartsHolder.value = updated
                        currentOnChange(composeMinuteOfDay12h(updated.isPm, updated.hour12, updated.minute))
                    }
                },
                modifier = Modifier.weight(1.25f),
            )

            WheelColumn(
                labels = HOUR_LABELS,
                selectedValueIndex = selectedParts.hour12 - 1,
                cyclic = true,
                itemHeight = itemHeight,
                columnDescription = "시 선택",
                valueDescription = { "${it.toInt()}시" },
                testTag = YakTestTags.CUSTOM_SCHEDULE_TIME_WHEEL_HOUR,
                onScrollingChanged = { hourScrolling = it },
                onValueIndexSelected = { hourIdx ->
                    val nextHour12 = hourIdx + 1
                    val parts = latestPartsHolder.value
                    if (nextHour12 != parts.hour12) {
                        val updated = parts.copy(hour12 = nextHour12)
                        latestPartsHolder.value = updated
                        currentOnChange(composeMinuteOfDay12h(updated.isPm, updated.hour12, updated.minute))
                    }
                },
                modifier = Modifier.weight(1f),
            )

            Text(
                text = ":",
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                color = YakColors.OnSafeGreenTint,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .clearAndSetSemantics {},
            )

            WheelColumn(
                labels = MINUTE_LABELS,
                selectedValueIndex = selectedParts.minute,
                cyclic = true,
                itemHeight = itemHeight,
                columnDescription = "분 선택",
                valueDescription = { "${it.toInt()}분" },
                testTag = YakTestTags.CUSTOM_SCHEDULE_TIME_WHEEL_MINUTE,
                onScrollingChanged = { minuteScrolling = it },
                onValueIndexSelected = { minuteIdx ->
                    val parts = latestPartsHolder.value
                    if (minuteIdx != parts.minute) {
                        val updated = parts.copy(minute = minuteIdx)
                        latestPartsHolder.value = updated
                        currentOnChange(composeMinuteOfDay12h(updated.isPm, updated.hour12, updated.minute))
                    }
                },
                modifier = Modifier.weight(1f),
            )
        }

        // Top & bottom fade masks (non-interactive so wheel drag/tap passes straight through)
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(fadeHeight)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(cardBg, cardBg.copy(alpha = 0f)),
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(fadeHeight)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(cardBg.copy(alpha = 0f), cardBg),
                    ),
                ),
        )
    }
}

@Composable
private fun WheelColumn(
    labels: List<String>,
    selectedValueIndex: Int,
    cyclic: Boolean,
    itemHeight: Dp,
    columnDescription: String,
    valueDescription: (String) -> String,
    testTag: String,
    onScrollingChanged: (Boolean) -> Unit,
    onValueIndexSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val itemCount = labels.size
    val totalCount = if (cyclic) itemCount * CYCLIC_WHEEL_REPEAT_BLOCKS else itemCount
    val safeValueIndex = selectedValueIndex.coerceIn(0, itemCount - 1)
    val startIndex = remember(cyclic, itemCount) {
        if (cyclic) {
            cyclicWheelCenterIndex(itemCount = itemCount, valueIndex = safeValueIndex)
        } else {
            safeValueIndex
        }
    }

    val listState = rememberLazyListState(initialFirstVisibleItemIndex = startIndex)
    val snapFlingBehavior = rememberSnapFlingBehavior(lazyListState = listState)
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val currentOnSelected by rememberUpdatedState(onValueIndexSelected)
    val currentOnScrollingChanged by rememberUpdatedState(onScrollingChanged)

    val centeredIndex by remember(listState, startIndex) {
        derivedStateOf {
            findCenteredVisibleItemIndexZeroAlloc(listState = listState, fallbackIndex = startIndex)
        }
    }
    val centeredValueIndex = centeredIndex.mod(itemCount)

    // Track whether the initial settled value has already been observed so mount never triggers haptic.
    var hasEmittedInitial by remember { mutableStateOf(false) }
    var suppressedExternalValue by remember { mutableStateOf<Int?>(null) }

    // Keep internal wheel aligned when a parent updates selectedValueIndex externally without firing spurious haptics.
    LaunchedEffect(safeValueIndex) {
        if (listState.isScrollInProgress) return@LaunchedEffect
        val currentMod = centeredIndex.mod(itemCount)
        if (currentMod != safeValueIndex) {
            val targetIndex = if (cyclic) {
                cyclicWheelCenterIndex(itemCount = itemCount, valueIndex = safeValueIndex)
            } else {
                safeValueIndex
            }
            suppressedExternalValue = safeValueIndex
            listState.scrollToItem(targetIndex)
        }
    }

    LaunchedEffect(listState, itemCount) {
        // Deduplicate by modulo value so silent cyclic recentering never fires haptic or duplicate callbacks.
        snapshotFlow { centeredIndex }
            .map { it.mod(itemCount) }
            .distinctUntilChanged()
            .collect { valueIdx ->
                if (!hasEmittedInitial) {
                    hasEmittedInitial = true
                    currentOnSelected(valueIdx)
                    return@collect
                }
                if (suppressedExternalValue == valueIdx) {
                    suppressedExternalValue = null
                    return@collect
                }
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                currentOnSelected(valueIdx)
            }
    }

    LaunchedEffect(listState, cyclic, itemCount) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { scrolling ->
                currentOnScrollingChanged(scrolling)
                if (cyclic && !scrolling) {
                    val recenter = cyclicWheelRecenterTarget(
                        currentIndex = centeredIndex,
                        itemCount = itemCount,
                    )
                    if (recenter != null) {
                        listState.scrollToItem(recenter)
                    }
                }
            }
    }

    val verticalPadding = itemHeight * (WHEEL_VISIBLE_ROWS / 2)
    val wheelHeight = itemHeight * WHEEL_VISIBLE_ROWS
    val currentValueLabel = valueDescription(labels[centeredValueIndex])
    val accessibilityActions = remember(listState, totalCount) {
        listOf(
            CustomAccessibilityAction("이전 값") {
                val target = (centeredIndex - 1).coerceAtLeast(0)
                if (target != centeredIndex) {
                    coroutineScope.launch { listState.animateScrollToItem(target) }
                    true
                } else {
                    false
                }
            },
            CustomAccessibilityAction("다음 값") {
                val target = (centeredIndex + 1).coerceAtMost(totalCount - 1)
                if (target != centeredIndex) {
                    coroutineScope.launch { listState.animateScrollToItem(target) }
                    true
                } else {
                    false
                }
            },
        )
    }

    LazyColumn(
        state = listState,
        flingBehavior = snapFlingBehavior,
        contentPadding = PaddingValues(vertical = verticalPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .height(wheelHeight)
            .selectableGroup()
            .semantics {
                contentDescription = columnDescription
                stateDescription = currentValueLabel
                customActions = accessibilityActions
            }
            .testTag(testTag),
    ) {
        items(count = totalCount) { index ->
            val label = labels[index.mod(itemCount)]
            val isCentered by remember(index) {
                derivedStateOf { centeredIndex == index }
            }
            val distanceFromCenter by remember(index) {
                derivedStateOf { abs(index - centeredIndex) }
            }
            WheelItemRow(
                label = label,
                isCentered = isCentered,
                distanceFromCenter = distanceFromCenter,
                hideFromAccessibility = cyclic && distanceFromCenter > 1,
                itemHeight = itemHeight,
                listState = listState,
                itemIndex = index,
                contentDesc = valueDescription(label),
                onClick = {
                    if (!isCentered) {
                        coroutineScope.launch {
                            listState.animateScrollToItem(index)
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun WheelItemRow(
    label: String,
    isCentered: Boolean,
    distanceFromCenter: Int,
    hideFromAccessibility: Boolean,
    itemHeight: Dp,
    listState: LazyListState,
    itemIndex: Int,
    contentDesc: String,
    onClick: () -> Unit,
) {
    val textColor = when {
        isCentered -> YakColors.OnSafeGreenTint
        distanceFromCenter == 1 -> YakColors.TextPrimary
        else -> YakColors.TextSecondary
    }
    val fontSize = when {
        isCentered -> WHEEL_CENTER_FONT_SIZE
        distanceFromCenter == 1 -> WHEEL_ADJACENT_FONT_SIZE
        else -> WHEEL_OUTER_FONT_SIZE
    }
    val fontWeight = when {
        isCentered -> FontWeight.ExtraBold
        distanceFromCenter == 1 -> FontWeight.SemiBold
        else -> FontWeight.Medium
    }

    val semanticsModifier = if (hideFromAccessibility) {
        Modifier.clearAndSetSemantics {}
    } else {
        Modifier.semantics {
            selected = isCentered
            contentDescription = contentDesc
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(itemHeight)
            .graphicsLayer {
                val layoutInfo = listState.layoutInfo
                val visibleItems = layoutInfo.visibleItemsInfo
                val itemInfo = if (visibleItems.isNotEmpty()) {
                    val approxIdx = itemIndex - visibleItems.first().index
                    visibleItems.getOrNull(approxIdx)?.takeIf { it.index == itemIndex }
                        ?: visibleItems.firstOrNull { it.index == itemIndex }
                } else {
                    null
                }
                val viewportHeight = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset)
                    .coerceAtLeast(1)
                val fraction = if (itemInfo != null) {
                    val itemCenter = itemInfo.offset + itemInfo.size / 2f
                    val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f
                    (abs(itemCenter - viewportCenter) / (viewportHeight / 2f)).coerceIn(0f, 1f)
                } else {
                    1f
                }
                val scale = 1f - (WHEEL_SCALE_DROP_PER_HALF_VIEWPORT * fraction)
                scaleX = scale
                scaleY = scale
            }
            .selectable(
                selected = isCentered,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .then(semanticsModifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = fontSize,
            fontWeight = fontWeight,
            color = textColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}
