package zero.friends.pilllight.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class YakMainTab {
    HOME,
    CAMERA,
    MY_BAGS,
}

@Composable
fun YakBottomNavBar(
    selectedTab: YakMainTab,
    onSelectTab: (YakMainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup()
            .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
            .background(YakColors.CardWhite)
            .border(1.dp, YakColors.DividerSubtle, RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        YakBottomNavTabItem(
            label = "홈·알리미",
            selected = selectedTab == YakMainTab.HOME,
            testTag = YakTestTags.NAV_TAB_HOME,
            onClick = { onSelectTab(YakMainTab.HOME) },
            icon = { tint, filled ->
                HomeNavIcon(tint = tint, filled = filled, modifier = Modifier.size(20.dp))
            },
            modifier = Modifier.weight(1f),
        )

        YakBottomNavTabItem(
            label = "약봉투 찍기",
            selected = selectedTab == YakMainTab.CAMERA,
            testTag = YakTestTags.NAV_TAB_CAMERA,
            onClick = { onSelectTab(YakMainTab.CAMERA) },
            icon = { tint, _ ->
                CameraNavIcon(tint = tint, modifier = Modifier.size(20.dp))
            },
            modifier = Modifier.weight(1f),
        )

        YakBottomNavTabItem(
            label = "내 약봉투",
            selected = selectedTab == YakMainTab.MY_BAGS,
            testTag = YakTestTags.NAV_TAB_MY_BAGS,
            onClick = { onSelectTab(YakMainTab.MY_BAGS) },
            icon = { tint, _ ->
                MedicationBagNavIcon(tint = tint, modifier = Modifier.size(20.dp))
            },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun YakBottomNavTabItem(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    icon: @Composable (tint: Color, filled: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentTint = if (selected) Color.White else YakColors.TextSecondary
    Column(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) YakColors.SafeGreen else Color.Transparent)
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        icon(contentTint, selected)
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = contentTint,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HomeNavIcon(tint: Color, filled: Boolean, modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier.drawWithCache {
            val stroke = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val w = size.width
            val h = size.height
            val house = Path().apply {
                moveTo(w * 0.50f, h * 0.12f)
                lineTo(w * 0.88f, h * 0.45f)
                lineTo(w * 0.78f, h * 0.45f)
                lineTo(w * 0.78f, h * 0.86f)
                lineTo(w * 0.58f, h * 0.86f)
                lineTo(w * 0.58f, h * 0.60f)
                lineTo(w * 0.42f, h * 0.60f)
                lineTo(w * 0.42f, h * 0.86f)
                lineTo(w * 0.22f, h * 0.86f)
                lineTo(w * 0.22f, h * 0.45f)
                lineTo(w * 0.12f, h * 0.45f)
                close()
            }
            onDrawBehind {
                if (filled) {
                    drawPath(path = house, color = tint)
                } else {
                    drawPath(path = house, color = tint, style = stroke)
                }
            }
        },
    )
}

@Composable
private fun CameraNavIcon(tint: Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier.drawWithCache {
            val stroke = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val w = size.width
            val h = size.height
            val body = Path().apply {
                moveTo(w * 0.14f, h * 0.28f)
                lineTo(w * 0.31f, h * 0.28f)
                lineTo(w * 0.38f, h * 0.16f)
                lineTo(w * 0.62f, h * 0.16f)
                lineTo(w * 0.69f, h * 0.28f)
                lineTo(w * 0.86f, h * 0.28f)
                quadraticTo(w * 0.94f, h * 0.28f, w * 0.94f, h * 0.36f)
                lineTo(w * 0.94f, h * 0.78f)
                quadraticTo(w * 0.94f, h * 0.86f, w * 0.86f, h * 0.86f)
                lineTo(w * 0.14f, h * 0.86f)
                quadraticTo(w * 0.06f, h * 0.86f, w * 0.06f, h * 0.78f)
                lineTo(w * 0.06f, h * 0.36f)
                quadraticTo(w * 0.06f, h * 0.28f, w * 0.14f, h * 0.28f)
                close()
            }
            val lensCenter = Offset(w * 0.50f, h * 0.57f)
            val lensRadius = w * 0.17f
            onDrawBehind {
                drawPath(path = body, color = tint, style = stroke)
                drawCircle(color = tint, radius = lensRadius, center = lensCenter, style = stroke)
            }
        },
    )
}

/**
 * Material Symbols `medication` icon: pill bottle cap + rounded bottle body + centered medical cross.
 */
@Composable
private fun MedicationBagNavIcon(tint: Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier.drawWithCache {
            val strokeWidth = 1.9.dp.toPx()
            val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val w = size.width
            val h = size.height
            val capStart = Offset(w * 0.26f, h * 0.15f)
            val capEnd = Offset(w * 0.74f, h * 0.15f)
            val bodyTopLeft = Offset(w * 0.20f, h * 0.28f)
            val bodySize = Size(w * 0.60f, h * 0.60f)
            val bodyRadius = CornerRadius(w * 0.14f, h * 0.14f)
            val crossVStart = Offset(w * 0.50f, h * 0.43f)
            val crossVEnd = Offset(w * 0.50f, h * 0.73f)
            val crossHStart = Offset(w * 0.35f, h * 0.58f)
            val crossHEnd = Offset(w * 0.65f, h * 0.58f)
            onDrawBehind {
                drawLine(
                    color = tint,
                    start = capStart,
                    end = capEnd,
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
                drawRoundRect(
                    color = tint,
                    topLeft = bodyTopLeft,
                    size = bodySize,
                    cornerRadius = bodyRadius,
                    style = stroke,
                )
                drawLine(
                    color = tint,
                    start = crossVStart,
                    end = crossVEnd,
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = crossHStart,
                    end = crossHEnd,
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
            }
        },
    )
}
