package zero.friends.pilllight.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription as semanticsContentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

@Composable
fun PillThumbnail(
    imageUrl: String?,
    contentDescription: String?,
    tint: Color,
    containerColor: Color,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 8.dp,
    iconSize: Dp = 18.dp,
) {
    var imageLoaded by remember(imageUrl) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(containerColor)
            .then(
                if (contentDescription != null && !imageLoaded) {
                    Modifier.semantics { semanticsContentDescription = contentDescription }
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!imageLoaded) {
            CapsulePillIcon(tint = tint, modifier = Modifier.size(iconSize))
        }
        if (!imageUrl.isNullOrBlank()) {
            AsyncImage(
                model = imageUrl,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onSuccess = { imageLoaded = true },
                onError = { imageLoaded = false },
            )
        }
    }
}

@Composable
fun CapsulePillIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val strokeWidth = 2.dp.toPx()
            val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val w = size.width
            val h = size.height
            val topLeft = Offset(w * 0.14f, h * 0.28f)
            val rectSize = Size(w * 0.72f, h * 0.44f)
            val radius = CornerRadius(h * 0.22f, h * 0.22f)
            val divStart = Offset(w * 0.50f, h * 0.28f)
            val divEnd = Offset(w * 0.50f, h * 0.72f)
            onDrawBehind {
                drawRoundRect(
                    color = tint,
                    topLeft = topLeft,
                    size = rectSize,
                    cornerRadius = radius,
                    style = stroke,
                )
                drawLine(
                    color = tint,
                    start = divStart,
                    end = divEnd,
                    strokeWidth = strokeWidth,
                )
            }
        },
    )
}
