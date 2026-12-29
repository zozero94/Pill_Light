package zero.friends.pilllight.core.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade

private val ZoomBadgeScrim = Color(0x99141B2B)
private val ZoomDialogScrim = Color.Black.copy(alpha = 0.86f)

internal fun clampCapturedBagOffset(
    candidate: Offset,
    currentScale: Float,
    viewportSize: IntSize,
): Offset {
    if (currentScale <= 1f || viewportSize.width <= 0 || viewportSize.height <= 0) {
        return Offset.Zero
    }
    val maxX = (viewportSize.width * (currentScale - 1f)) / 2f
    val maxY = (viewportSize.height * (currentScale - 1f)) / 2f
    return Offset(
        x = candidate.x.coerceIn(-maxX, maxX),
        y = candidate.y.coerceIn(-maxY, maxY),
    )
}

@Composable
fun CapturedBagThumbnail(
    imageBytes: ByteArray,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val platformContext = LocalPlatformContext.current
    var retryToken by remember(platformContext, imageBytes) { mutableStateOf(0) }
    val imageRequest = remember(platformContext, imageBytes, retryToken) {
        ImageRequest.Builder(platformContext)
            .data(imageBytes)
            .crossfade(false)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .diskCachePolicy(CachePolicy.DISABLED)
            .build()
    }
    var isLoaded by remember(platformContext, imageBytes, retryToken) { mutableStateOf(false) }
    var hasError by remember(platformContext, imageBytes, retryToken) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .size(52.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(12.dp))
            .background(YakColors.CardInnerRowBg)
            .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(12.dp))
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClickLabel = if (hasError) "약봉투 미리보기 다시 불러오기" else "촬영한 약봉투 사진 크게 보기",
                onClick = {
                    if (hasError) {
                        retryToken += 1
                    } else {
                        onClick()
                    }
                },
            )
            .semantics {
                contentDescription = if (hasError) "약봉투 미리보기 오류, 탭하여 다시 불러오기" else "촬영한 약봉투 미리보기"
            }
            .testTag(YakTestTags.DUR_CAPTURED_BAG_PREVIEW_BTN),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = imageRequest,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            onLoading = {
                isLoaded = false
                hasError = false
            },
            onSuccess = {
                isLoaded = true
                hasError = false
            },
            onError = {
                isLoaded = false
                hasError = true
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (hasError) {
            Text(
                text = "오류",
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = YakColors.TextSecondary,
            )
        } else if (isLoaded) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val badgeRadius = 6.5.dp.toPx()
                val margin = 3.dp.toPx()
                val cx = size.width - badgeRadius - margin
                val cy = size.height - badgeRadius - margin
                drawCircle(
                    color = ZoomBadgeScrim,
                    radius = badgeRadius,
                    center = Offset(cx, cy),
                )
                val arm = 3.dp.toPx()
                val stroke = 1.3.dp.toPx()
                drawLine(
                    color = Color.White,
                    start = Offset(cx - arm, cy),
                    end = Offset(cx + arm, cy),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color.White,
                    start = Offset(cx, cy - arm),
                    end = Offset(cx, cy + arm),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
fun CapturedBagZoomDialog(
    imageBytes: ByteArray,
    onDismiss: () -> Unit,
) {
    val platformContext = LocalPlatformContext.current
    val imageRequest = remember(platformContext, imageBytes) {
        ImageRequest.Builder(platformContext)
            .data(imageBytes)
            .crossfade(false)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .diskCachePolicy(CachePolicy.DISABLED)
            .build()
    }
    var scale by remember(imageBytes) { mutableFloatStateOf(1f) }
    var offset by remember(imageBytes) { mutableStateOf(Offset.Zero) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var isLoading by remember(imageBytes) { mutableStateOf(true) }
    var hasError by remember(imageBytes) { mutableStateOf(false) }
    val showResetButton by remember(imageBytes) { derivedStateOf { scale > 1.05f } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ZoomDialogScrim)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClickLabel = "닫기",
                        onClick = onDismiss,
                    )
                    .semantics { contentDescription = "미리보기 닫기" },
            )
            Column(
                modifier = Modifier
                    .safeDrawingPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .fillMaxWidth()
                    .fillMaxHeight(0.86f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(YakColors.CardWhite)
                    .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(24.dp))
                    .pointerInput(Unit) { detectTapGestures {} }
                    .padding(18.dp)
                    .testTag(YakTestTags.DUR_CAPTURED_BAG_DIALOG),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "촬영한 약봉투 원본",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = "빠진 약이나 오인식된 약이 있는지 비교해 보세요",
                            fontSize = 12.sp,
                            color = YakColors.TextMuted,
                        )
                    }
                    YakCloseIconButton(
                        onClick = onDismiss,
                        tint = YakColors.TextPrimary,
                        containerColor = YakColors.CardInnerRowBg,
                        modifier = Modifier.testTag(YakTestTags.DUR_CAPTURED_BAG_DIALOG_CLOSE_BTN),
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black)
                        .onSizeChanged { newSize ->
                            viewportSize = newSize
                            offset = clampCapturedBagOffset(offset, scale, newSize)
                        }
                        .pointerInput(imageBytes) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.1f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.5f
                                        offset = Offset.Zero
                                    }
                                },
                            )
                        }
                        .pointerInput(imageBytes) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 5f)
                                scale = nextScale
                                offset = clampCapturedBagOffset(offset + pan, nextScale, viewportSize)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = imageRequest,
                        contentDescription = "촬영한 약봉투 원본 확대 이미지",
                        contentScale = ContentScale.Fit,
                        onLoading = {
                            isLoading = true
                            hasError = false
                        },
                        onSuccess = {
                            isLoading = false
                            hasError = false
                        },
                        onError = {
                            isLoading = false
                            hasError = true
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                            },
                    )
                    if (isLoading) {
                        Text(
                            text = "사진을 불러오는 중...",
                            fontSize = 13.sp,
                            color = Color.White.copy(alpha = 0.8f),
                        )
                    } else if (hasError) {
                        Text(
                            text = "사진을 불러오지 못했어요",
                            fontSize = 13.sp,
                            color = Color.White.copy(alpha = 0.8f),
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "두 번 탭하거나 두 손가락으로 확대해 약 이름을 확인하세요",
                        fontSize = 12.sp,
                        color = YakColors.TextMuted,
                        modifier = Modifier.weight(1f),
                    )
                    if (showResetButton) {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button) {
                                    scale = 1f
                                    offset = Offset.Zero
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag(YakTestTags.DUR_CAPTURED_BAG_ZOOM_RESET_BTN),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "원래 크기",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = YakColors.OnSafeGreenTint,
                            )
                        }
                    }
                }
            }
        }
    }
}
