package zero.pilllight.core.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val BottomSheetTopShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

internal fun shouldDismissBottomSheetDrag(
    offsetPx: Float,
    velocityPxPerSec: Float,
    thresholdPx: Float,
    velocityThresholdPxPerSec: Float,
): Boolean {
    if (!offsetPx.isFinite() || !velocityPxPerSec.isFinite()) return false
    if (!thresholdPx.isFinite() || thresholdPx <= 0f) return false
    if (!velocityThresholdPxPerSec.isFinite() || velocityThresholdPxPerSec <= 0f) return false
    return offsetPx >= thresholdPx || (offsetPx > 0f && velocityPxPerSec >= velocityThresholdPxPerSec)
}

/**
 * Shared animated modal bottom sheet host that fades in the scrim and smoothly slides
 * the sheet panel up from the bottom (and back down on dismiss).
 *
 * Layout properties ([sheetModifierFor], [scrollableFor], [contentSpacingFor], [verticalPaddingFor])
 * are derived from the retained sheet payload so exit animations never switch scroll containers
 * or jump heights. Focus and the IME are cleared centrally on visibility transitions. While exiting,
 * focus traversal is blocked via `focusProperties { canFocus = visible }`, pointer events are
 * consumed at the Initial pass, and semantics are hidden from accessibility to prevent ghost clicks;
 * retained references are cleared once the exit transition finishes.
 */
@Composable
fun <T : Any> YakAnimatedBottomSheet(
    sheetData: T?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    sheetModifierFor: (T) -> Modifier = { Modifier },
    imeAware: Boolean = true,
    scrollableFor: (T) -> Boolean = { true },
    showDragHandle: Boolean = true,
    dragToDismissEnabled: Boolean = true,
    contentSpacingFor: (T) -> Dp = { 14.dp },
    verticalPaddingFor: (T) -> Dp = { 18.dp },
    scrimTestTag: String? = YakTestTags.BOTTOM_SHEET_SCRIM,
    content: @Composable ColumnScope.(T) -> Unit,
) {
    val visible = sheetData != null
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val currentVisible by rememberUpdatedState(visible)
    val currentDragToDismissEnabled by rememberUpdatedState(dragToDismissEnabled)
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 96.dp.toPx() }
    val dismissVelocityPxPerSec = with(density) { 900.dp.toPx() }
    val scrimMaxDragPx = (dismissThresholdPx * 2.2f).coerceAtLeast(1f)
    val dragOffsetY = remember { mutableFloatStateOf(0f) }
    val coroutineScope = rememberCoroutineScope()
    var settleJob by remember { mutableStateOf<Job?>(null) }
    var retainedData by remember { mutableStateOf<T?>(null) }
    val renderData = sheetData ?: retainedData
    val sheetClass = if (sheetData != null) sheetData::class else null

    val transitionState = remember { MutableTransitionState(false) }
    transitionState.targetState = visible

    var previousVisible by remember { mutableStateOf(visible) }
    LaunchedEffect(visible) {
        if (previousVisible != visible) {
            previousVisible = visible
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }

    LaunchedEffect(visible, sheetClass) {
        if (visible) {
            settleJob?.cancel()
            settleJob = null
            dragOffsetY.floatValue = 0f
        }
    }

    suspend fun snapBackToOrigin() {
        animate(
            initialValue = dragOffsetY.floatValue,
            targetValue = 0f,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        ) { value, _ ->
            dragOffsetY.floatValue = value
        }
    }

    LaunchedEffect(dragToDismissEnabled) {
        if (!dragToDismissEnabled && dragOffsetY.floatValue > 0f) {
            settleJob?.cancel()
            settleJob = coroutineScope.launch {
                snapBackToOrigin()
            }
        }
    }

    SideEffect {
        if (sheetData != null) {
            retainedData = sheetData
        }
    }

    LaunchedEffect(transitionState.isIdle, transitionState.currentState, visible) {
        if (!visible && transitionState.isIdle && !transitionState.currentState) {
            settleJob?.cancel()
            settleJob = null
            dragOffsetY.floatValue = 0f
            retainedData = null
        }
    }

    if (renderData == null && !visible && transitionState.isIdle && !transitionState.currentState) {
        return
    }

    val applyDragDelta: (Float) -> Unit = { delta ->
        settleJob?.cancel()
        settleJob = null
        dragOffsetY.floatValue = (dragOffsetY.floatValue + delta).coerceAtLeast(0f)
    }

    val settleDrag: (Float) -> Unit = { velocityPxPerSec ->
        settleJob?.cancel()
        settleJob = coroutineScope.launch {
            val shouldDismiss = currentVisible &&
                currentDragToDismissEnabled &&
                shouldDismissBottomSheetDrag(
                    offsetPx = dragOffsetY.floatValue,
                    velocityPxPerSec = velocityPxPerSec,
                    thresholdPx = dismissThresholdPx,
                    velocityThresholdPxPerSec = dismissVelocityPxPerSec,
                )
            if (shouldDismiss) {
                currentOnDismiss()
                delay(120L)
            }
            if (currentVisible) {
                snapBackToOrigin()
            }
        }
    }

    val draggableState = rememberDraggableState { delta ->
        if (currentVisible && currentDragToDismissEnabled) {
            applyDragDelta(delta)
        }
    }

    val dragToDismissModifier = Modifier.draggable(
        orientation = Orientation.Vertical,
        enabled = visible && dragToDismissEnabled,
        state = draggableState,
        onDragStopped = { velocity -> settleDrag(velocity) },
    )

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visibleState = transitionState,
            enter = fadeIn(animationSpec = tween(durationMillis = 240, easing = LinearOutSlowInEasing)),
            exit = fadeOut(animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val progress = (dragOffsetY.floatValue / scrimMaxDragPx).coerceIn(0f, 0.85f)
                        alpha = (1f - progress).coerceIn(0.15f, 1f)
                    }
                    .background(YakColors.ModalScrim)
                    .then(if (scrimTestTag != null) Modifier.testTag(scrimTestTag) else Modifier)
                    .clickable(
                        enabled = visible && dragToDismissEnabled,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClickLabel = "닫기",
                        onClick = { if (visible && dragToDismissEnabled) currentOnDismiss() },
                    )
                    .semantics { contentDescription = "바텀시트 닫기" },
            )
        }

        AnimatedVisibility(
            visibleState = transitionState,
            enter = slideInVertically(
                animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
                initialOffsetY = { fullHeight -> fullHeight },
            ),
            exit = slideOutVertically(
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                targetOffsetY = { fullHeight -> fullHeight },
            ),
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(yakTopSystemBarInsets())
                .then(if (imeAware) Modifier.imePadding() else Modifier),
        ) {
            val activeData = renderData ?: return@AnimatedVisibility
            val isScrollable = scrollableFor(activeData)
            val contentSpacing = contentSpacingFor(activeData)
            val verticalPadding = verticalPaddingFor(activeData)
            val resolvedSheetModifier = sheetModifierFor(activeData)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .focusProperties { canFocus = visible }
                    .then(
                        if (!visible) {
                            Modifier
                                .clearAndSetSemantics { hideFromAccessibility() }
                                .pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val event = awaitPointerEvent(PointerEventPass.Initial)
                                            event.changes.forEach { it.consume() }
                                        }
                                    }
                                }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                key(activeData::class) {
                    val sheetScrollState = rememberScrollState()
                    val nestedScrollConnection = remember(sheetScrollState, isScrollable) {
                        object : NestedScrollConnection {
                            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                                if (!currentVisible || !currentDragToDismissEnabled) return Offset.Zero
                                if (dragOffsetY.floatValue > 0f && available.y < 0f) {
                                    val consumed = available.y.coerceAtLeast(-dragOffsetY.floatValue)
                                    applyDragDelta(consumed)
                                    return Offset(0f, consumed)
                                }
                                return Offset.Zero
                            }

                            override fun onPostScroll(
                                consumed: Offset,
                                available: Offset,
                                source: NestedScrollSource,
                            ): Offset {
                                if (!currentVisible || !currentDragToDismissEnabled) return Offset.Zero
                                val atTop = !isScrollable || sheetScrollState.value == 0
                                if (source == NestedScrollSource.UserInput && available.y > 0f && atTop) {
                                    applyDragDelta(available.y)
                                    return Offset(0f, available.y)
                                }
                                return Offset.Zero
                            }

                            override suspend fun onPreFling(available: Velocity): Velocity {
                                if (currentVisible && currentDragToDismissEnabled && dragOffsetY.floatValue > 0f) {
                                    settleDrag(available.y)
                                    return available
                                }
                                return Velocity.Zero
                            }
                        }
                    }

                    val sheetContentInsets = WindowInsets.navigationBars
                        .union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                        .let { insets -> if (imeAware) insets.exclude(WindowInsets.ime) else insets }
                    Column(
                        modifier = resolvedSheetModifier
                            .fillMaxWidth()
                            .graphicsLayer { translationY = dragOffsetY.floatValue }
                            .clip(BottomSheetTopShape)
                            .background(YakColors.CardWhite)
                            .border(1.dp, YakColors.BorderSubtle, BottomSheetTopShape)
                            .pointerInput(Unit) { detectTapGestures {} }
                            .nestedScroll(nestedScrollConnection)
                            .then(
                                if (isScrollable) {
                                    Modifier.verticalScroll(sheetScrollState)
                                } else {
                                    dragToDismissModifier
                                },
                            )
                            .windowInsetsPadding(sheetContentInsets)
                            .padding(
                                start = 20.dp,
                                end = 20.dp,
                                top = if (showDragHandle) 0.dp else verticalPadding,
                                bottom = verticalPadding,
                            ),
                        verticalArrangement = Arrangement.spacedBy(contentSpacing),
                    ) {
                        if (showDragHandle) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (isScrollable) dragToDismissModifier else Modifier)
                                    .padding(top = 14.dp, bottom = 4.dp)
                                    .clearAndSetSemantics {},
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(36.dp)
                                        .height(4.dp)
                                        .clip(CircleShape)
                                        .background(YakColors.BorderSubtle),
                                )
                            }
                        }
                        content(activeData)
                    }
                }
            }
        }
    }
}
