package zero.friends.pilllight.core.designsystem

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
fun YakTrafficLightEmblem(
    modifier: Modifier = Modifier,
    decorativeOnly: Boolean = false,
) {
    Row(
        modifier = modifier
            .clearAndSetSemantics {
                if (!decorativeOnly) {
                    contentDescription = "약신호등"
                }
            }
            .background(YakColors.TrafficHousing, RoundedCornerShape(999.dp))
            .border(1.dp, YakColors.TrafficHousingBorder, RoundedCornerShape(999.dp))
            .padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).background(YakColors.DotRed, CircleShape))
        Box(Modifier.size(10.dp).background(YakColors.DotYellow, CircleShape))
        Box(Modifier.size(10.dp).background(YakColors.DotGreen, CircleShape))
    }
}

@Composable
fun YakSettingsIconButton(
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "설정" }
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        YakSettingsGearIcon(
            tint = YakColors.TextSecondary,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
fun YakMainTopBar(
    onOpenSettings: () -> Unit,
    settingsTestTag: String,
    modifier: Modifier = Modifier,
    trailingContent: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        YakTrafficLightEmblem()

        Spacer(Modifier.width(8.dp))

        Row(
            modifier = Modifier.weight(1f, fill = false),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            trailingContent()
            YakSettingsIconButton(
                onClick = onOpenSettings,
                testTag = settingsTestTag,
            )
        }
    }
}

/**
 * Edge-to-edge collapsing top-bar container shared by main scrollable tabs.
 * Keeps a status-bar inset background strip pinned so OS clock/battery icons never clash
 * with scrolling content while the top bar collapses upward on scroll down and reveals on pull up.
 */
@Composable
fun YakCollapsingTopBarContainer(
    scrollState: ScrollState,
    topBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    resetKey: Any? = Unit,
    content: @Composable () -> Unit,
) {
    var topBarHeightPx by remember { mutableFloatStateOf(0f) }
    var topBarOffsetPx by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(resetKey) {
        topBarOffsetPx = 0f
    }

    val nestedScrollConnection = remember(scrollState) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y == 0f || topBarHeightPx <= 0f) return Offset.Zero
                if (scrollState.maxValue == 0 && topBarOffsetPx >= 0f) return Offset.Zero
                val prev = topBarOffsetPx
                val next = (prev + available.y).coerceIn(-topBarHeightPx, 0f)
                val delta = next - prev
                topBarOffsetPx = next
                return Offset(0f, delta)
            }
        }
    }

    Column(
        modifier = modifier.nestedScroll(nestedScrollConnection),
    ) {
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .background(YakColors.CanvasBg),
        )

        Layout(
            content = topBar,
            modifier = Modifier
                .fillMaxWidth()
                .clipToBounds(),
        ) { measurables, constraints ->
            val placeable = measurables.firstOrNull()?.measure(
                constraints.copy(minHeight = 0),
            )
            val fullHeight = placeable?.height ?: 0
            topBarHeightPx = fullHeight.toFloat()
            val clampedOffset = topBarOffsetPx.coerceIn(-fullHeight.toFloat(), 0f)
            val visibleHeight = (fullHeight + clampedOffset).roundToInt().coerceAtLeast(0)
            val fadeAlpha = if (fullHeight > 0) {
                (visibleHeight.toFloat() / fullHeight.toFloat()).coerceIn(0f, 1f)
            } else {
                1f
            }
            layout(constraints.maxWidth, visibleHeight) {
                placeable?.placeWithLayer(0, clampedOffset.roundToInt()) {
                    alpha = fadeAlpha
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            content()
        }
    }
}
