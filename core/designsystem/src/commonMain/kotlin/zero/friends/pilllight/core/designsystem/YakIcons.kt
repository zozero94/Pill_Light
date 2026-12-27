package zero.friends.pilllight.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun YakCameraIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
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

@Composable
fun YakSettingsGearIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val strokeWidth = 1.9.dp.toPx()
            val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val w = size.width
            val h = size.height
            val center = Offset(w * 0.50f, h * 0.50f)
            val outerR = w * 0.28f
            val innerR = w * 0.11f
            val ticksPath = Path().apply {
                moveTo(w * 0.50f, h * 0.10f); lineTo(w * 0.50f, h * 0.20f)
                moveTo(w * 0.50f, h * 0.80f); lineTo(w * 0.50f, h * 0.90f)
                moveTo(w * 0.10f, h * 0.50f); lineTo(w * 0.20f, h * 0.50f)
                moveTo(w * 0.80f, h * 0.50f); lineTo(w * 0.90f, h * 0.50f)
                moveTo(w * 0.22f, h * 0.22f); lineTo(w * 0.29f, h * 0.29f)
                moveTo(w * 0.71f, h * 0.71f); lineTo(w * 0.78f, h * 0.78f)
                moveTo(w * 0.78f, h * 0.22f); lineTo(w * 0.71f, h * 0.29f)
                moveTo(w * 0.29f, h * 0.71f); lineTo(w * 0.22f, h * 0.78f)
            }
            onDrawBehind {
                drawCircle(color = tint, radius = outerR, center = center, style = stroke)
                drawCircle(color = tint, radius = innerR, center = center, style = stroke)
                drawPath(path = ticksPath, color = tint, style = stroke)
            }
        },
    )
}

@Composable
fun YakCheckIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val stroke = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val w = size.width
            val h = size.height
            val check = Path().apply {
                moveTo(w * 0.18f, h * 0.52f)
                lineTo(w * 0.42f, h * 0.76f)
                lineTo(w * 0.84f, h * 0.26f)
            }
            onDrawBehind {
                drawPath(path = check, color = tint, style = stroke)
            }
        },
    )
}

@Composable
fun YakPlusIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val strokeWidth = 2.dp.toPx()
            val w = size.width
            val h = size.height
            onDrawBehind {
                drawLine(
                    color = tint,
                    start = Offset(w * 0.5f, h * 0.18f),
                    end = Offset(w * 0.5f, h * 0.82f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.18f, h * 0.5f),
                    end = Offset(w * 0.82f, h * 0.5f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
            }
        },
    )
}

@Composable
fun YakCloseIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val strokeWidth = 2.dp.toPx()
            val inset = size.minDimension * 0.22f
            onDrawBehind {
                drawLine(
                    color = tint,
                    start = Offset(inset, inset),
                    end = Offset(size.width - inset, size.height - inset),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(size.width - inset, inset),
                    end = Offset(inset, size.height - inset),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
            }
        },
    )
}

private const val DISABLED_ICON_ALPHA = 0.38f

@Composable
fun YakCloseIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = YakColors.TextMuted,
    containerColor: Color = Color.Transparent,
    buttonSize: Dp = 48.dp,
    iconSize: Dp = 18.dp,
    contentDescription: String = "닫기",
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .size(buttonSize)
            .clip(CircleShape)
            .background(containerColor)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        YakCloseIcon(
            tint = if (enabled) tint else tint.copy(alpha = DISABLED_ICON_ALPHA),
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
fun YakInputClearButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String = "입력 내용 지우기",
) {
    val badgeColor = YakColors.InputClearBg
    val iconColor = YakColors.InputClearIcon
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(if (enabled) badgeColor else badgeColor.copy(alpha = DISABLED_ICON_ALPHA)),
            contentAlignment = Alignment.Center,
        ) {
            YakCloseIcon(
                tint = if (enabled) iconColor else iconColor.copy(alpha = DISABLED_ICON_ALPHA),
                modifier = Modifier.size(11.dp),
            )
        }
    }
}

@Composable
fun YakEditPencilIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val stroke = Stroke(width = 1.65.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val w = size.width
            val h = size.height
            val body = Path().apply {
                moveTo(w * 0.13f, h * 0.87f)
                lineTo(w * 0.19f, h * 0.65f)
                lineTo(w * 0.68f, h * 0.16f)
                quadraticTo(w * 0.77f, h * 0.08f, w * 0.85f, h * 0.15f)
                quadraticTo(w * 0.92f, h * 0.23f, w * 0.84f, h * 0.32f)
                lineTo(w * 0.35f, h * 0.81f)
                close()
            }
            val capLine = Path().apply {
                moveTo(w * 0.60f, h * 0.24f)
                lineTo(w * 0.76f, h * 0.40f)
            }
            onDrawBehind {
                drawPath(path = body, color = tint, style = stroke)
                drawPath(path = capLine, color = tint, style = stroke)
            }
        },
    )
}

@Composable
fun YakChevronDownIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val w = size.width
            val h = size.height
            val chevron = Path().apply {
                moveTo(w * 0.22f, h * 0.36f)
                lineTo(w * 0.50f, h * 0.66f)
                lineTo(w * 0.78f, h * 0.36f)
            }
            onDrawBehind {
                drawPath(path = chevron, color = tint, style = stroke)
            }
        },
    )
}

@Composable
fun YakChevronLeftIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val w = size.width
            val h = size.height
            val chevron = Path().apply {
                moveTo(w * 0.64f, h * 0.20f)
                lineTo(w * 0.34f, h * 0.50f)
                lineTo(w * 0.64f, h * 0.80f)
            }
            onDrawBehind {
                drawPath(path = chevron, color = tint, style = stroke)
            }
        },
    )
}

@Composable
fun YakChevronRightIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val stroke = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val w = size.width
            val h = size.height
            val chevron = Path().apply {
                moveTo(w * 0.36f, h * 0.22f)
                lineTo(w * 0.66f, h * 0.50f)
                lineTo(w * 0.36f, h * 0.78f)
            }
            onDrawBehind {
                drawPath(path = chevron, color = tint, style = stroke)
            }
        },
    )
}
