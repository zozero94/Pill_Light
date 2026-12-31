package zero.pilllight.core.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import zero.pilllight.core.model.DurSignal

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
            val strokeWidth = 1.85.dp.toPx()
            val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val center = Offset(size.width * 0.5f, size.height * 0.5f)
            val r = size.minDimension * 0.5f
            val rOuter = r * 0.88f
            val rInner = r * 0.63f
            val rHole = r * 0.27f

            val toothSpec = arrayOf(
                -16.0 to rInner,
                -9.0 to rOuter,
                9.0 to rOuter,
                16.0 to rInner,
                30.0 to (rInner * 1.02f),
            )
            val vertices = ArrayList<Offset>(30)
            for (k in 0 until 6) {
                val baseDeg = -90.0 + k * 60.0
                for ((degOffset, radius) in toothSpec) {
                    val rad = (baseDeg + degOffset) * (PI / 180.0)
                    vertices += Offset(
                        x = center.x + (radius * cos(rad)).toFloat(),
                        y = center.y + (radius * sin(rad)).toFloat(),
                    )
                }
            }

            fun lerpOffset(a: Offset, b: Offset, t: Float): Offset = Offset(
                x = a.x + (b.x - a.x) * t,
                y = a.y + (b.y - a.y) * t,
            )

            val n = vertices.size
            val fillet = 0.30f
            val outerGearPath = Path().apply {
                for (i in 0 until n) {
                    val prev = vertices[(i - 1 + n) % n]
                    val curr = vertices[i]
                    val next = vertices[(i + 1) % n]
                    val enter = lerpOffset(curr, prev, fillet)
                    val leave = lerpOffset(curr, next, fillet)
                    if (i == 0) {
                        moveTo(enter.x, enter.y)
                    } else {
                        lineTo(enter.x, enter.y)
                    }
                    quadraticTo(curr.x, curr.y, leave.x, leave.y)
                }
                close()
            }

            val duotoneFillPath = Path().apply {
                fillType = PathFillType.EvenOdd
                addPath(outerGearPath)
                addOval(
                    Rect(
                        left = center.x - rHole,
                        top = center.y - rHole,
                        right = center.x + rHole,
                        bottom = center.y + rHole,
                    ),
                )
            }
            val fillTint = tint.copy(alpha = 0.10f)

            onDrawBehind {
                drawPath(path = duotoneFillPath, color = fillTint)
                drawPath(path = outerGearPath, color = tint, style = stroke)
                drawCircle(color = tint, radius = rHole, center = center, style = stroke)
            }
        },
    )
}

@Composable
fun YakCheckIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    strokeWidth: Dp = 2.1.dp,
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val stroke = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val w = size.width
            val h = size.height
            val check = Path().apply {
                moveTo(w * 0.17f, h * 0.52f)
                lineTo(w * 0.40f, h * 0.75f)
                lineTo(w * 0.84f, h * 0.27f)
            }
            onDrawBehind {
                drawPath(path = check, color = tint, style = stroke)
            }
        },
    )
}

@Composable
fun YakCheckBadgeIcon(
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    containerColor: Color = YakColors.SafeGreen,
    checkmarkColor: Color = Color.White,
    strokeWidth: Dp = 1.9.dp,
    contentDescription: String? = null,
) {
    Box(
        modifier = modifier
            .then(
                if (contentDescription == null) {
                    Modifier.clearAndSetSemantics {}
                } else {
                    Modifier.semantics { this.contentDescription = contentDescription }
                },
            )
            .size(size)
            .clip(CircleShape)
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        YakCheckIcon(
            tint = checkmarkColor,
            strokeWidth = strokeWidth,
            modifier = Modifier.size(size * 0.56f),
        )
    }
}

@Composable
fun YakCheckboxIcon(
    checked: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
) {
    val containerColor by animateColorAsState(
        targetValue = if (checked) YakColors.SafeGreen else YakColors.CardWhite,
        animationSpec = tween(durationMillis = 150),
        label = "checkbox_container",
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) YakColors.SafeGreen else YakColors.BorderSubtle,
        animationSpec = tween(durationMillis = 150),
        label = "checkbox_border",
    )
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(containerColor)
            .border(1.5.dp, borderColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            YakCheckIcon(
                tint = Color.White,
                strokeWidth = 2.dp,
                modifier = Modifier.size(size * 0.55f),
            )
        }
    }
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

private val DANGER_ORB_STOPS = arrayOf(
    0.00f to Color(0xFFFFB4B2),
    0.38f to Color(0xFFFF5C58),
    1.00f to Color(0xFFDA3437),
)

private val WARN_ORB_STOPS = arrayOf(
    0.00f to Color(0xFFFFF3B0),
    0.42f to Color(0xFFFED01B),
    1.00f to Color(0xFFE5A900),
)

internal data class DurOrbHaloStops(
    val orbFraction: Float,
    val haloRimStop: Float,
    val haloMidStop: Float,
)

internal fun computeDurOrbHaloStops(orbFraction: Float): DurOrbHaloStops {
    val safeOrbFraction = (if (orbFraction.isFinite()) orbFraction else 0.62f).coerceIn(0.45f, 0.85f)
    val haloRimStop = (safeOrbFraction * 0.94f).coerceIn(0.4f, 0.85f)
    val haloMidStop = haloRimStop + (1f - haloRimStop) * 0.5f
    return DurOrbHaloStops(
        orbFraction = safeOrbFraction,
        haloRimStop = haloRimStop,
        haloMidStop = haloMidStop,
    )
}

@Composable
fun YakDurSignalIconBadge(
    severity: DurSignal,
    modifier: Modifier = Modifier,
    size: Dp = 26.dp,
    orbFraction: Float = 0.62f,
    contentDescription: String? = null,
) {
    if (severity == DurSignal.SAFE) return
    val isDanger = severity == DurSignal.DANGER
    val glowColor = if (isDanger) Color(0xFFFF5C58) else Color(0xFFFED01B)
    val haloPeakAlpha = if (isDanger) 0.42f else 0.45f
    val sheenAlpha = if (isDanger) 0.52f else 0.62f
    val stops = computeDurOrbHaloStops(orbFraction)
    val safeOrbFraction = stops.orbFraction
    val haloRimStop = stops.haloRimStop
    val haloMidStop = stops.haloMidStop
    val orbStops = if (isDanger) DANGER_ORB_STOPS else WARN_ORB_STOPS
    Spacer(
        modifier = modifier
            .then(
                if (contentDescription == null) {
                    Modifier.clearAndSetSemantics {}
                } else {
                    Modifier.semantics { this.contentDescription = contentDescription }
                },
            )
            .size(size)
            .drawWithCache {
                val center = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
                val maxRadius = this.size.minDimension * 0.5f
                val orbRadius = maxRadius * safeOrbFraction
                val lightCenter = Offset(
                    x = center.x - orbRadius * 0.36f,
                    y = center.y - orbRadius * 0.40f,
                )
                val sheenCenter = Offset(
                    x = center.x - orbRadius * 0.28f,
                    y = center.y - orbRadius * 0.36f,
                )
                val sheenRadius = orbRadius * 0.52f

                val haloBrush = Brush.radialGradient(
                    0.00f to glowColor.copy(alpha = haloPeakAlpha),
                    haloRimStop to glowColor.copy(alpha = haloPeakAlpha),
                    haloMidStop to glowColor.copy(alpha = haloPeakAlpha * 0.38f),
                    1.00f to Color.Transparent,
                    center = center,
                    radius = maxRadius,
                )
                val orbBrush = Brush.radialGradient(
                    colorStops = orbStops,
                    center = lightCenter,
                    radius = orbRadius * 1.55f,
                )
                val sheenBrush = Brush.radialGradient(
                    0.00f to Color.White.copy(alpha = sheenAlpha),
                    1.00f to Color.Transparent,
                    center = sheenCenter,
                    radius = sheenRadius,
                )

                onDrawBehind {
                    drawCircle(brush = haloBrush, radius = maxRadius, center = center)
                    drawCircle(brush = orbBrush, radius = orbRadius, center = center)
                    drawCircle(brush = sheenBrush, radius = sheenRadius, center = sheenCenter)
                }
            },
    )
}

@Composable
fun YakDurStatusChip(
    severity: DurSignal,
    label: String,
    modifier: Modifier = Modifier,
    containerColor: Color = when (severity) {
        DurSignal.DANGER -> YakColors.DangerRedTint
        DurSignal.WARN -> YakColors.WarnYellowTint
        DurSignal.SAFE -> YakColors.SafeGreenTint
    },
    contentColor: Color = when (severity) {
        DurSignal.DANGER -> YakColors.OnDangerRedTint
        DurSignal.WARN -> YakColors.OnWarnYellowTint
        DurSignal.SAFE -> YakColors.OnSafeGreenTint
    },
    borderColor: Color? = null,
    iconSize: Dp = 14.dp,
    fontSize: TextUnit = 11.5.sp,
    horizontalPadding: Dp = 8.dp,
    verticalPadding: Dp = 3.dp,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(containerColor)
            .then(
                if (borderColor != null) {
                    Modifier.border(1.dp, borderColor, RoundedCornerShape(999.dp))
                } else {
                    Modifier
                },
            )
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (severity != DurSignal.SAFE) {
            YakDurSignalIconBadge(
                severity = severity,
                size = iconSize,
            )
        }
        Text(
            text = label,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
