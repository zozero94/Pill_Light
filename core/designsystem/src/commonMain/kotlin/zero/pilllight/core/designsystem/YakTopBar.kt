package zero.pilllight.core.designsystem

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import zero.pilllight.core.designsystem.resources.Res
import zero.pilllight.core.designsystem.resources.ic_brand_pilllight
import zero.pilllight.core.designsystem.resources.ic_topbar_pilllight
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Top system bar insets shared across Android (status bar / punch-hole cutout) and
 * iOS (status bar / Dynamic Island) without including IME insets.
 */
@Composable
fun yakTopSystemBarInsets(): WindowInsets =
    WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top)

/**
 * Bottom system bar insets shared across Android (gesture/3-button bar, bottom cutout) and
 * iOS (home indicator). When [excludeIme] is true, IME height is subtracted so screens using
 * `imePadding()` do not double-pad the bottom area while the keyboard is visible.
 */
@Composable
fun yakBottomSystemBarInsets(excludeIme: Boolean = true): WindowInsets {
    val base = WindowInsets.navigationBars
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Bottom)
    return if (excludeIme) base.exclude(WindowInsets.ime) else base
}

internal fun computeTopBarFadeAlpha(
    currentOffsetPx: Float,
    topBarHeightPx: Float,
): Float {
    if (!currentOffsetPx.isFinite() || !topBarHeightPx.isFinite() || topBarHeightPx <= 0f) {
        return 0f
    }
    val clamped = currentOffsetPx.coerceIn(-topBarHeightPx, 0f)
    return ((topBarHeightPx + clamped) / topBarHeightPx).coerceIn(0f, 1f)
}

internal fun computeNextTopBarOffset(
    currentOffsetPx: Float,
    topBarHeightPx: Float,
    deltaY: Float,
    canScrollContent: Boolean,
): Pair<Float, Float> {
    val safeCurrent = if (currentOffsetPx.isFinite()) currentOffsetPx else 0f
    if (!topBarHeightPx.isFinite() || topBarHeightPx <= 0f || !deltaY.isFinite() || deltaY == 0f) {
        return safeCurrent to 0f
    }
    val prev = safeCurrent.coerceIn(-topBarHeightPx, 0f)
    if (!canScrollContent && prev >= 0f) return 0f to 0f
    if (deltaY < 0f && !canScrollContent) return prev to 0f
    val next = (prev + deltaY).coerceIn(-topBarHeightPx, 0f)
    return next to (next - prev)
}

internal fun resolveSnapTopBarOffset(
    currentOffsetPx: Float,
    topBarHeightPx: Float,
    atScrollTop: Boolean,
): Float {
    if (!currentOffsetPx.isFinite() || !topBarHeightPx.isFinite() || topBarHeightPx <= 0f || atScrollTop) {
        return 0f
    }
    val clamped = currentOffsetPx.coerceIn(-topBarHeightPx, 0f)
    return if (clamped > -topBarHeightPx * 0.5f) 0f else -topBarHeightPx
}

@Composable
fun YakBrandIcon(
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    cornerRadius: Dp = 10.dp,
    contentDescription: String? = "약신호등",
) {
    val shape = RoundedCornerShape(cornerRadius)
    Image(
        painter = painterResource(Res.drawable.ic_brand_pilllight),
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .then(if (contentDescription == null) Modifier.clearAndSetSemantics {} else Modifier)
            .size(size)
            .clip(shape)
            .border(1.dp, YakColors.TrafficHousingBorder, shape),
    )
}

@Composable
fun YakTrafficLightEmblem(
    modifier: Modifier = Modifier,
    decorativeOnly: Boolean = false,
) {
    Image(
        painter = painterResource(Res.drawable.ic_topbar_pilllight),
        contentDescription = if (decorativeOnly) null else "약신호등",
        contentScale = ContentScale.Fit,
        modifier = modifier
            .then(if (decorativeOnly) Modifier.clearAndSetSemantics {} else Modifier)
            .width(74.dp)
            .height(32.dp),
    )
}

@Composable
fun YakSettingsIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String? = null,
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "설정" }
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        YakSettingsGearIcon(
            tint = YakColors.TextSecondary,
            modifier = Modifier.size(23.dp),
        )
    }
}

@Composable
fun YakMainTopBar(
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    settingsTestTag: String? = null,
    trailingContent: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        YakTrafficLightEmblem()

        Box(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                trailingContent()
            }
        }

        YakSettingsIconButton(
            onClick = onOpenSettings,
            testTag = settingsTestTag,
        )
    }
}

/**
 * Edge-to-edge overlay collapsing top-bar container shared by main scrollable tabs.
 * Renders content full-bleed behind the top system bar so scrolling up draws all the way into the
 * status bar / Dynamic Island area. The status-bar backdrop fades in sync with the collapsing top
 * bar, avoiding clipped content when collapsed and preventing card bleed-through when expanded.
 * Avoids mutating sibling ScrollState viewport height during scroll, snaps half-collapsed states
 * on fling, auto-restores when content no longer overflows, and skips placement at
 * visibleHeight == 0 so hidden buttons leave the semantics tree.
 */
@Composable
fun YakCollapsingTopBarContainer(
    scrollState: ScrollState,
    topBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    showTopBar: Boolean = true,
    resetKey: Any? = Unit,
    content: @Composable (topBarPadding: Dp) -> Unit,
) {
    val density = LocalDensity.current
    val topSystemInsets = yakTopSystemBarInsets()
    val statusBarTopDp = with(density) { topSystemInsets.getTop(density).toDp() }
    val canvasBg = YakColors.CanvasBg
    var topBarHeightPx by remember { mutableFloatStateOf(with(density) { 68.dp.toPx() }) }
    var topBarHeightDp by remember { mutableStateOf(68.dp) }
    var topBarOffsetPx by rememberSaveable { mutableFloatStateOf(0f) }

    val canScrollContent by remember(scrollState) {
        derivedStateOf { scrollState.canScrollForward || scrollState.canScrollBackward }
    }
    val currentCanScroll by rememberUpdatedState(canScrollContent)
    val currentShowTopBar by rememberUpdatedState(showTopBar)

    var previousResetKey by remember { mutableStateOf(resetKey) }
    // Compare against the initial key so config-change restoration keeps the saved collapsed offset.
    LaunchedEffect(resetKey) {
        if (previousResetKey != resetKey) {
            previousResetKey = resetKey
            topBarOffsetPx = 0f
        }
    }

    LaunchedEffect(canScrollContent, showTopBar) {
        if ((!canScrollContent || !showTopBar) && topBarOffsetPx < 0f) {
            animate(
                initialValue = topBarOffsetPx,
                targetValue = 0f,
                animationSpec = tween(durationMillis = 180),
            ) { value, _ ->
                topBarOffsetPx = value
            }
        }
    }

    val nestedScrollConnection = remember(scrollState) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (!currentShowTopBar) return Offset.Zero
                val (next, delta) = computeNextTopBarOffset(
                    currentOffsetPx = topBarOffsetPx,
                    topBarHeightPx = topBarHeightPx,
                    deltaY = consumed.y,
                    canScrollContent = currentCanScroll,
                )
                if (delta != 0f) {
                    topBarOffsetPx = next
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (!currentShowTopBar) return Velocity.Zero
                val fullHeight = topBarHeightPx
                if (fullHeight > 0f && topBarOffsetPx < 0f && topBarOffsetPx > -fullHeight) {
                    val target = resolveSnapTopBarOffset(
                        currentOffsetPx = topBarOffsetPx,
                        topBarHeightPx = fullHeight,
                        atScrollTop = !scrollState.canScrollBackward,
                    )
                    animate(
                        initialValue = topBarOffsetPx,
                        targetValue = target,
                        animationSpec = tween(durationMillis = 160),
                    ) { value, _ ->
                        topBarOffsetPx = value
                    }
                }
                return Velocity.Zero
            }
        }
    }

    val contentTopPadding = if (showTopBar) statusBarTopDp + topBarHeightDp else statusBarTopDp

    Box(
        modifier = modifier
            .nestedScroll(nestedScrollConnection)
            .clipToBounds(),
    ) {
        content(contentTopPadding)

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth(),
        ) {
            Spacer(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsTopHeight(topSystemInsets)
                    .drawBehind {
                        val backdropAlpha = if (showTopBar) {
                            computeTopBarFadeAlpha(
                                currentOffsetPx = topBarOffsetPx,
                                topBarHeightPx = topBarHeightPx,
                            )
                        } else {
                            0f
                        }
                        if (backdropAlpha > 0f) {
                            drawRect(color = canvasBg.copy(alpha = backdropAlpha))
                        }
                    },
            )

            Layout(
                content = {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(YakColors.CanvasBg)
                            .onSizeChanged { size ->
                                if (size.height > 0) {
                                    val measuredPx = size.height.toFloat()
                                    if (topBarHeightPx != measuredPx) {
                                        topBarHeightPx = measuredPx
                                    }
                                    val measuredDp = with(density) { size.height.toDp() }
                                    if (abs(measuredDp.value - topBarHeightDp.value) > 0.5f) {
                                        topBarHeightDp = measuredDp
                                    }
                                }
                            }
                            .pointerInput(Unit) {
                                detectTapGestures(onTap = {})
                            },
                    ) {
                        topBar()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clipToBounds(),
            ) { measurables, constraints ->
                if (!showTopBar) {
                    return@Layout layout(constraints.maxWidth, 0) {}
                }
                val placeable = measurables.firstOrNull()?.measure(
                    constraints.copy(minHeight = 0),
                )
                val fullHeight = placeable?.height ?: 0
                val measuredHeightPx = fullHeight.toFloat()
                val clampedOffset = if (topBarOffsetPx.isFinite()) {
                    topBarOffsetPx.coerceIn(-measuredHeightPx, 0f)
                } else {
                    0f
                }
                val visibleHeight = (fullHeight + clampedOffset).roundToInt().coerceAtLeast(0)
                val fadeAlpha = computeTopBarFadeAlpha(
                    currentOffsetPx = clampedOffset,
                    topBarHeightPx = measuredHeightPx,
                )
                layout(constraints.maxWidth, visibleHeight) {
                    if (visibleHeight > 0) {
                        placeable?.placeWithLayer(0, clampedOffset.roundToInt()) {
                            alpha = fadeAlpha
                        }
                    }
                }
            }
        }
    }
}
