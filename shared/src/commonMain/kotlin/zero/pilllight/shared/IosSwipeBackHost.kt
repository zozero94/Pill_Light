package zero.pilllight.shared

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import zero.pilllight.core.designsystem.YakColors

private val IOS_SWIPE_EDGE_WIDTH = 22.dp
private val IOS_SWIPE_VELOCITY_THRESHOLD = 850.dp
private val IOS_SWIPE_LEFT_EDGE_SHADOW_WIDTH = 16.dp
private const val IOS_SWIPE_ACTIVE_OFFSET_THRESHOLD_PX = 0.5f
private const val IOS_SWIPE_COMMIT_DISTANCE_FRACTION = 0.35f
private const val IOS_SWIPE_FLING_MIN_DISTANCE_FRACTION = 0.08f
private const val IOS_SWIPE_PARALLAX_FRACTION = 0.30f
private const val IOS_SWIPE_MAX_SCRIM_ALPHA = 0.35f
private const val IOS_SWIPE_COMMIT_ANIM_MS = 190
private const val IOS_ROUTE_FADE_ANIM_MS = 180
private const val IOS_SWIPE_HORIZONTAL_RATIO = 1.25f
private const val IOS_OVERLAY_DISMISS_RECOVERY_MS = 120L

internal data class IosSwipeBackTarget(
    val underlayRoute: AppRootRoute,
    val returnSubRoute: MainSubRoute,
)

private fun MainSubRoute.toAppRootRoute(): AppRootRoute = when (this) {
    MainSubRoute.HOME -> AppRootRoute.HOME
    MainSubRoute.MONTHLY_CALENDAR -> AppRootRoute.MONTHLY_CALENDAR
    MainSubRoute.MY_BAGS -> AppRootRoute.MY_BAGS
    MainSubRoute.BAG_DETAIL -> AppRootRoute.BAG_DETAIL
    MainSubRoute.CAMERA -> AppRootRoute.CAMERA
    MainSubRoute.DUR_RESULT -> AppRootRoute.DUR_RESULT
    MainSubRoute.SETTINGS -> AppRootRoute.SETTINGS
    MainSubRoute.DEBUG -> AppRootRoute.DEBUG
}

internal fun resolveIosSwipeBackTarget(
    currentRoute: AppRootRoute,
    bagDetailReturnRoute: MainSubRoute,
    settingsReturnRoute: MainSubRoute,
    isBlockedByOverlayOrSheet: Boolean,
): IosSwipeBackTarget? {
    if (isBlockedByOverlayOrSheet) return null
    val candidate = when (currentRoute) {
        AppRootRoute.MONTHLY_CALENDAR -> IosSwipeBackTarget(
            underlayRoute = AppRootRoute.HOME,
            returnSubRoute = MainSubRoute.HOME,
        )
        AppRootRoute.BAG_DETAIL -> IosSwipeBackTarget(
            underlayRoute = bagDetailReturnRoute.toAppRootRoute(),
            returnSubRoute = bagDetailReturnRoute,
        )
        AppRootRoute.SETTINGS -> IosSwipeBackTarget(
            underlayRoute = settingsReturnRoute.toAppRootRoute(),
            returnSubRoute = settingsReturnRoute,
        )
        AppRootRoute.DUR_RESULT -> IosSwipeBackTarget(
            underlayRoute = AppRootRoute.HOME,
            returnSubRoute = MainSubRoute.HOME,
        )
        AppRootRoute.DEBUG -> IosSwipeBackTarget(
            underlayRoute = AppRootRoute.SETTINGS,
            returnSubRoute = MainSubRoute.SETTINGS,
        )
        AppRootRoute.SPLASH,
        AppRootRoute.ONBOARDING,
        AppRootRoute.HOME,
        AppRootRoute.MY_BAGS,
        AppRootRoute.CAMERA,
        -> null
    }
    return candidate?.takeIf { it.underlayRoute != currentRoute }
}

internal fun shouldCommitIosSwipeBack(
    offsetPx: Float,
    widthPx: Float,
    velocityPxPerSec: Float,
    velocityThresholdPxPerSec: Float,
): Boolean {
    if (widthPx.isNaN() || offsetPx.isNaN() || widthPx <= 0f || offsetPx < 0f) return false
    if (offsetPx >= widthPx * IOS_SWIPE_COMMIT_DISTANCE_FRACTION) return true
    if (velocityPxPerSec.isNaN() || velocityThresholdPxPerSec.isNaN()) return false
    return offsetPx > widthPx * IOS_SWIPE_FLING_MIN_DISTANCE_FRACTION &&
        velocityPxPerSec >= velocityThresholdPxPerSec
}

internal fun computeIosUnderlayParallaxOffsetPx(
    widthPx: Float,
    progress: Float,
): Float {
    if (widthPx.isNaN() || progress.isNaN() || widthPx <= 0f) return 0f
    return -widthPx * IOS_SWIPE_PARALLAX_FRACTION * (1f - progress.coerceIn(0f, 1f))
}

internal fun computeIosUnderlayScrimAlpha(
    progress: Float,
): Float {
    if (progress.isNaN()) return 0f
    return IOS_SWIPE_MAX_SCRIM_ALPHA * (1f - progress.coerceIn(0f, 1f))
}

@Composable
internal fun PillLightRouteTransitionHost(
    currentRoute: AppRootRoute,
    enableIosInteractiveSwipeBack: Boolean,
    bagDetailReturnRoute: MainSubRoute,
    settingsReturnRoute: MainSubRoute,
    isBlockedByOverlayOrSheet: Boolean,
    suppressNextRouteTransition: Boolean,
    modifier: Modifier = Modifier,
    onCommitSwipeBack: (MainSubRoute) -> Unit,
    renderRoute: @Composable (AppRootRoute, isUnderlay: Boolean) -> Unit,
) {
    if (enableIosInteractiveSwipeBack) {
        val swipeTarget = resolveIosSwipeBackTarget(
            currentRoute = currentRoute,
            bagDetailReturnRoute = bagDetailReturnRoute,
            settingsReturnRoute = settingsReturnRoute,
            isBlockedByOverlayOrSheet = isBlockedByOverlayOrSheet,
        )
        IosInteractiveSwipeBackHost(
            currentRoute = currentRoute,
            swipeTarget = swipeTarget,
            modifier = modifier,
            onCommitBack = onCommitSwipeBack,
            underlayContent = { underlayRoute -> renderRoute(underlayRoute, true) },
            activeContent = {
                AnimatedContent(
                    targetState = currentRoute,
                    transitionSpec = {
                        if (suppressNextRouteTransition) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            fadeIn(tween(IOS_ROUTE_FADE_ANIM_MS)) togetherWith
                                fadeOut(tween(IOS_ROUTE_FADE_ANIM_MS))
                        }
                    },
                    label = "root_route_ios_animated_content",
                ) { route ->
                    renderRoute(route, false)
                }
            },
        )
    } else {
        Crossfade(
            targetState = currentRoute,
            label = "root_route_crossfade",
            modifier = modifier,
        ) { route ->
            renderRoute(route, false)
        }
    }
}

private class SwipeAnimJobHolder(var job: Job? = null)

@Composable
internal fun IosInteractiveSwipeBackHost(
    currentRoute: AppRootRoute,
    swipeTarget: IosSwipeBackTarget?,
    modifier: Modifier = Modifier,
    onCommitBack: (MainSubRoute) -> Unit,
    underlayContent: @Composable (AppRootRoute) -> Unit,
    activeContent: @Composable () -> Unit,
) {
    var committingTarget by remember { mutableStateOf<IosSwipeBackTarget?>(null) }
    val latestCurrentRoute by rememberUpdatedState(currentRoute)
    val latestSwipeTarget by rememberUpdatedState(swipeTarget)
    val latestOnCommitBack by rememberUpdatedState(onCommitBack)
    LaunchedEffect(currentRoute) {
        committingTarget = null
    }
    val displayedUnderlayRoute = committingTarget?.underlayRoute ?: swipeTarget?.underlayRoute

    IosSwipeBackSurface(
        resetKey = currentRoute,
        enabled = swipeTarget != null,
        modifier = modifier,
        onCommit = { settleAndReturn ->
            val target = latestSwipeTarget ?: return@IosSwipeBackSurface
            val capturedRoute = latestCurrentRoute
            committingTarget = target
            try {
                val finishedCommit = settleAndReturn()
                if (finishedCommit && latestSwipeTarget == target) {
                    latestOnCommitBack(target.returnSubRoute)
                    withFrameNanos { }
                    if (latestCurrentRoute == capturedRoute) {
                        return@IosSwipeBackSurface
                    }
                }
            } finally {
                committingTarget = null
            }
        },
        underlayContent = if (displayedUnderlayRoute != null) {
            { underlayContent(displayedUnderlayRoute) }
        } else {
            null
        },
        activeContent = activeContent,
    )
}

@Composable
internal fun IosSwipeBackOverlayBox(
    sessionKey: Int,
    enabled: Boolean,
    onCommitDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val latestEnabled by rememberUpdatedState(enabled)
    val latestOnCommitDismiss by rememberUpdatedState(onCommitDismiss)

    IosSwipeBackSurface(
        resetKey = sessionKey,
        enabled = enabled,
        modifier = modifier,
        onCommit = { settle ->
            val finished = settle()
            if (finished && latestEnabled) {
                latestOnCommitDismiss()
                // If dismiss was rejected or deferred, return overlay so touches are never trapped off-screen.
                delay(IOS_OVERLAY_DISMISS_RECOVERY_MS)
            }
        },
        underlayContent = null,
        activeContent = content,
    )
}

@Composable
private fun IosSwipeBackSurface(
    resetKey: Any,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onCommit: suspend (settle: suspend () -> Boolean) -> Unit,
    underlayContent: (@Composable () -> Unit)?,
    activeContent: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val scope = rememberCoroutineScope()

    val edgeWidthPx = with(density) { IOS_SWIPE_EDGE_WIDTH.toPx() }
    val velocityThresholdPxPerSec = with(density) { IOS_SWIPE_VELOCITY_THRESHOLD.toPx() }
    val leftShadowWidthPx = with(density) { IOS_SWIPE_LEFT_EDGE_SHADOW_WIDTH.toPx() }
    val edgeBorderStrokePx = with(density) { 1.dp.toPx() }
    val scrimBaseColor = YakColors.ModalScrim
    val borderSubtleColor = YakColors.BorderSubtle
    val shadowEdgeColor = if (YakColors.IsDark) {
        Color.Black.copy(alpha = 0.42f)
    } else {
        Color.Black.copy(alpha = 0.14f)
    }
    val leftShadowBrush = remember(leftShadowWidthPx, shadowEdgeColor) {
        Brush.horizontalGradient(
            colors = listOf(Color.Transparent, shadowEdgeColor),
            startX = -leftShadowWidthPx,
            endX = 0f,
        )
    }

    var containerWidthPx by remember { mutableFloatStateOf(0f) }
    val offsetAnimatable = remember { Animatable(0f) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var isSettlingCommit by remember { mutableStateOf(false) }
    val animJobHolder = remember { SwipeAnimJobHolder() }

    val latestEnabled by rememberUpdatedState(enabled)
    val latestOnCommit by rememberUpdatedState(onCommit)
    val latestResetKey by rememberUpdatedState(resetKey)
    val currentOffsetPx = remember(offsetAnimatable) {
        { if (isDragging) dragOffsetPx else offsetAnimatable.value }
    }

    val isOffsetActive by remember {
        derivedStateOf { currentOffsetPx() > IOS_SWIPE_ACTIVE_OFFSET_THRESHOLD_PX }
    }
    val showTransitionLayer by remember {
        derivedStateOf { isDragging || isSettlingCommit || isOffsetActive }
    }
    val blockActiveInput by remember {
        derivedStateOf { isDragging || isSettlingCommit }
    }
    val latestBlockActiveInput by rememberUpdatedState(blockActiveInput)

    val cancelAnimJob: () -> Unit = {
        animJobHolder.job?.cancel()
        animJobHolder.job = null
    }

    val animateCancel: () -> Unit = {
        val fromPx = currentOffsetPx()
        cancelAnimJob()
        var launchedJob: Job? = null
        launchedJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                offsetAnimatable.snapTo(fromPx)
                isDragging = false
                dragOffsetPx = 0f
                offsetAnimatable.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                )
            } finally {
                if (animJobHolder.job === launchedJob) {
                    animJobHolder.job = null
                }
            }
        }
        animJobHolder.job = launchedJob
    }

    LaunchedEffect(resetKey) {
        cancelAnimJob()
        isDragging = false
        isSettlingCommit = false
        dragOffsetPx = 0f
        if (offsetAnimatable.value != 0f) {
            offsetAnimatable.snapTo(0f)
        }
    }

    LaunchedEffect(enabled) {
        if (!enabled && !isSettlingCommit && (isDragging || currentOffsetPx() > 0f)) {
            animateCancel()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { size -> containerWidthPx = size.width.toFloat() }
            .edgeSwipeBackGesture(
                edgeWidthPx = edgeWidthPx,
                touchSlop = touchSlop,
                velocityThresholdPxPerSec = velocityThresholdPxPerSec,
                widthProvider = { containerWidthPx },
                offsetProvider = currentOffsetPx,
                isEnabled = { latestEnabled && !isSettlingCommit },
                onDragStart = {
                    focusManager.clearFocus(force = true)
                    keyboardController?.hide()
                    val fromPx = currentOffsetPx()
                    cancelAnimJob()
                    dragOffsetPx = fromPx
                    isDragging = true
                },
                onDragDelta = { offsetPx ->
                    dragOffsetPx = offsetPx
                },
                onDragEnd = { shouldCommit ->
                    if (shouldCommit && latestEnabled) {
                        val capturedKey = latestResetKey
                        val fromPx = currentOffsetPx()
                        cancelAnimJob()
                        isSettlingCommit = true
                        var launchedJob: Job? = null
                        launchedJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            try {
                                offsetAnimatable.snapTo(fromPx)
                                isDragging = false
                                dragOffsetPx = 0f
                                val settle: suspend () -> Boolean = {
                                    if (!latestEnabled || containerWidthPx <= 0f) {
                                        false
                                    } else {
                                        offsetAnimatable.animateTo(
                                            targetValue = containerWidthPx,
                                            animationSpec = tween(
                                                durationMillis = IOS_SWIPE_COMMIT_ANIM_MS,
                                                easing = FastOutSlowInEasing,
                                            ),
                                        )
                                        true
                                    }
                                }
                                latestOnCommit(settle)
                                val stillOnSameKey = latestResetKey == capturedKey
                                if (stillOnSameKey && offsetAnimatable.value > 0f) {
                                    offsetAnimatable.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                            stiffness = Spring.StiffnessMediumLow,
                                        ),
                                    )
                                }
                            } finally {
                                isSettlingCommit = false
                                if (animJobHolder.job === launchedJob) {
                                    animJobHolder.job = null
                                }
                            }
                        }
                        animJobHolder.job = launchedJob
                    } else {
                        animateCancel()
                    }
                },
                onUnexpectedCancel = {
                    if (isDragging && !isSettlingCommit) {
                        animateCancel()
                    }
                },
            ),
    ) {
        if (showTransitionLayer && underlayContent != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val currentProgress = if (containerWidthPx > 0f) {
                            (currentOffsetPx() / containerWidthPx).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        translationX = computeIosUnderlayParallaxOffsetPx(containerWidthPx, currentProgress)
                    }
                    .clearAndSetSemantics { hideFromAccessibility() }
                    .focusProperties { canFocus = false },
            ) {
                underlayContent()
            }
        }

        if (showTransitionLayer) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val currentProgress = if (containerWidthPx > 0f) {
                            (currentOffsetPx() / containerWidthPx).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        alpha = computeIosUnderlayScrimAlpha(currentProgress)
                    }
                    .background(scrimBaseColor)
                    .blockInitialPointerEventsWhen { true },
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = currentOffsetPx()
                }
                .drawBehind {
                    if (isOffsetActive) {
                        drawRect(
                            brush = leftShadowBrush,
                            topLeft = Offset(-leftShadowWidthPx, 0f),
                            size = Size(leftShadowWidthPx, size.height),
                        )
                        drawRect(
                            color = borderSubtleColor,
                            topLeft = Offset(-edgeBorderStrokePx, 0f),
                            size = Size(edgeBorderStrokePx, size.height),
                        )
                    }
                }
                .blockInitialPointerEventsWhen { latestBlockActiveInput },
        ) {
            activeContent()
        }
    }
}

private fun Modifier.blockInitialPointerEventsWhen(
    isBlocked: () -> Boolean,
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!isBlocked()) return@awaitEachGesture
        down.consume()
        while (true) {
            val event = awaitPointerEvent(pass = PointerEventPass.Initial)
            event.changes.forEach(PointerInputChange::consume)
            if (event.changes.none { it.pressed }) break
        }
    }
}

private fun Modifier.edgeSwipeBackGesture(
    edgeWidthPx: Float,
    touchSlop: Float,
    velocityThresholdPxPerSec: Float,
    widthProvider: () -> Float,
    offsetProvider: () -> Float,
    isEnabled: () -> Boolean,
    onDragStart: () -> Unit,
    onDragDelta: (offsetPx: Float) -> Unit,
    onDragEnd: (shouldCommit: Boolean) -> Unit,
    onUnexpectedCancel: () -> Unit,
): Modifier = pointerInput(edgeWidthPx, touchSlop, velocityThresholdPxPerSec) {
    val velocityTracker = VelocityTracker()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!isEnabled() || down.position.x > edgeWidthPx) return@awaitEachGesture

        velocityTracker.resetTracking()
        val pointerId = down.id
        val startX = down.position.x
        val startY = down.position.y
        velocityTracker.addPosition(down.uptimeMillis, down.position)

        var dragStarted = false
        var finished = false
        var dragOriginX = startX
        var baseOffsetPx = 0f
        var latestOffsetPx = 0f

        try {
            while (true) {
                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                if (!isEnabled()) {
                    if (dragStarted) {
                        finished = true
                        onUnexpectedCancel()
                    }
                    break
                }
                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                if (!change.pressed) {
                    if (dragStarted) {
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        event.changes.forEach(PointerInputChange::consume)
                        val velocityX = velocityTracker.calculateVelocity().x
                        val shouldCommit = shouldCommitIosSwipeBack(
                            offsetPx = latestOffsetPx,
                            widthPx = widthProvider(),
                            velocityPxPerSec = velocityX,
                            velocityThresholdPxPerSec = velocityThresholdPxPerSec,
                        )
                        finished = true
                        onDragEnd(shouldCommit)
                    }
                    break
                }

                velocityTracker.addPosition(change.uptimeMillis, change.position)
                if (!dragStarted) {
                    val dx = change.position.x - startX
                    val dy = change.position.y - startY
                    if (abs(dy) > touchSlop && abs(dy) >= abs(dx)) {
                        break
                    }
                    if (dx < -touchSlop) {
                        break
                    }
                    if (dx > touchSlop && dx > abs(dy) * IOS_SWIPE_HORIZONTAL_RATIO) {
                        dragStarted = true
                        dragOriginX = change.position.x
                        baseOffsetPx = offsetProvider().coerceAtLeast(0f)
                        latestOffsetPx = baseOffsetPx
                        onDragStart()
                        event.changes.forEach(PointerInputChange::consume)
                    }
                } else {
                    if (change.positionChange() != Offset.Zero || change.isConsumed || event.changes.size > 1) {
                        event.changes.forEach(PointerInputChange::consume)
                    }
                    val maxW = widthProvider().coerceAtLeast(0f)
                    val nextOffsetPx = (baseOffsetPx + (change.position.x - dragOriginX)).coerceIn(0f, maxW)
                    if (nextOffsetPx != latestOffsetPx) {
                        latestOffsetPx = nextOffsetPx
                        onDragDelta(nextOffsetPx)
                    }
                }
            }
        } finally {
            if (dragStarted && !finished) {
                onUnexpectedCancel()
            }
        }
    }
}
