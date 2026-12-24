package zero.friends.pilllight.core.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription as semanticsContentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.painterResource
import zero.friends.pilllight.core.designsystem.resources.Res
import zero.friends.pilllight.core.designsystem.resources.pill_fallback_default
import kotlin.math.min

private const val ANALYSIS_WIDTH = 160
private const val ANALYSIS_HEIGHT = 90
private const val MFDS_SHEET_ASPECT_RATIO = 780f / 426f
private const val MAX_CROP_CACHE_ENTRIES = 128

private object PillCropCache {
    private val map = LinkedHashMap<String, NormalizedPillCrop>()

    fun get(url: String): NormalizedPillCrop? = map[url]

    fun put(url: String, crop: NormalizedPillCrop) {
        if (map.size >= MAX_CROP_CACHE_ENTRIES && !map.containsKey(url)) {
            map.keys.firstOrNull()?.let { map.remove(it) }
        }
        map[url] = crop
    }
}

@Composable
fun PillThumbnail(
    imageUrl: String?,
    contentDescription: String?,
    tint: Color,
    containerColor: Color,
    modifier: Modifier = Modifier,
    drugName: String? = contentDescription,
    cornerRadius: Dp = 8.dp,
    iconSize: Dp = 18.dp,
    enableZoomOnClick: Boolean = true,
) {
    var imageLoaded by remember(imageUrl) { mutableStateOf(false) }
    var loadedPainter by remember(imageUrl) { mutableStateOf<Painter?>(null) }
    var pillCrop by remember(imageUrl) {
        mutableStateOf(imageUrl?.let(PillCropCache::get) ?: NormalizedPillCrop.Full)
    }
    var showZoomDialog by rememberSaveable(imageUrl) { mutableStateOf(false) }
    val density = LocalDensity.current
    val platformContext = LocalPlatformContext.current

    val imageRequest = remember(platformContext, imageUrl) {
        imageUrl?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(platformContext)
                .data(url)
                .disableHardwareBitmapForCrop()
                .build()
        }
    }

    val asyncPainter = if (imageRequest != null) {
        rememberAsyncImagePainter(
            model = imageRequest,
            onSuccess = { state ->
                loadedPainter = state.painter
                imageLoaded = true
            },
            onError = {
                loadedPainter = null
                imageLoaded = false
            },
        )
    } else {
        null
    }

    LaunchedEffect(imageUrl, loadedPainter) {
        val url = imageUrl?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        PillCropCache.get(url)?.let { cached ->
            pillCrop = cached
            return@LaunchedEffect
        }
        val painter = loadedPainter ?: return@LaunchedEffect
        val intrinsic = painter.intrinsicSize
        val srcW = intrinsic.width
        val srcH = intrinsic.height
        if (srcW.isFinite() && srcH.isFinite() && srcW > 0f && srcH > 0f) {
            val computed = runCatching {
                analyzePainterForFrontPillCrop(
                    painter = painter,
                    srcWidth = srcW,
                    srcHeight = srcH,
                    density = density,
                )
            }.getOrDefault(NormalizedPillCrop.Full)
            PillCropCache.put(url, computed)
            pillCrop = computed
        } else {
            pillCrop = NormalizedPillCrop.Full
        }
    }

    val isZoomClickable = enableZoomOnClick && imageLoaded && !imageUrl.isNullOrBlank()
    val effectiveBgColor = pillCrop.backgroundArgb?.let(::Color) ?: containerColor

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(if (imageLoaded) effectiveBgColor else containerColor)
            .then(
                if (isZoomClickable) {
                    Modifier
                        .clickable(
                            role = Role.Button,
                            onClickLabel = "알약 사진 크게 보기",
                        ) { showZoomDialog = true }
                        .testTag(YakTestTags.PILL_THUMBNAIL_ZOOM_BTN)
                } else {
                    Modifier
                },
            )
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { semanticsContentDescription = contentDescription }
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!imageLoaded) {
            Image(
                painter = painterResource(Res.drawable.pill_fallback_default),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (asyncPainter != null && imageLoaded) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val intrinsic = asyncPainter.intrinsicSize
                val srcW = if (intrinsic.width.isFinite() && intrinsic.width > 0f) intrinsic.width else size.width
                val srcH = if (intrinsic.height.isFinite() && intrinsic.height > 0f) intrinsic.height else size.height

                val crop = pillCrop
                val cropSrcW = (crop.widthFraction * srcW).coerceAtLeast(1f)
                val cropSrcH = (crop.heightFraction * srcH).coerceAtLeast(1f)
                val scale = min(size.width / cropSrcW, size.height / cropSrcH)

                val fullDrawW = srcW * scale
                val fullDrawH = srcH * scale
                val drawnCropW = cropSrcW * scale
                val drawnCropH = cropSrcH * scale
                val dstLeft = (size.width - drawnCropW) / 2f
                val dstTop = (size.height - drawnCropH) / 2f
                val dstRight = dstLeft + drawnCropW
                val dstBottom = dstTop + drawnCropH

                val offsetX = dstLeft - crop.left * fullDrawW
                val offsetY = dstTop - crop.top * fullDrawH

                drawRect(color = effectiveBgColor)
                clipRect(
                    left = dstLeft,
                    top = dstTop,
                    right = dstRight,
                    bottom = dstBottom,
                ) {
                    translate(left = offsetX, top = offsetY) {
                        with(asyncPainter) {
                            draw(size = Size(fullDrawW, fullDrawH))
                        }
                    }
                }

                // Subtle bottom-right zoom badge on larger thumbnails so tap-to-enlarge is discoverable
                if (isZoomClickable && min(size.width, size.height) >= 38.dp.toPx()) {
                    val badgeRadius = 6.5.dp.toPx()
                    val margin = 3.dp.toPx()
                    val cx = size.width - badgeRadius - margin
                    val cy = size.height - badgeRadius - margin
                    drawCircle(
                        color = Color(0x99141B2B),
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

    if (showZoomDialog && !imageUrl.isNullOrBlank()) {
        PillImageZoomDialog(
            imageUrl = imageUrl,
            drugName = drugName,
            backgroundColor = pillCrop.backgroundArgb?.let(::Color) ?: Color(0xFFA4C2F4),
            onDismiss = { showZoomDialog = false },
        )
    }
}

private suspend fun analyzePainterForFrontPillCrop(
    painter: Painter,
    srcWidth: Float,
    srcHeight: Float,
    density: Density,
): NormalizedPillCrop {
    val aspect = srcWidth / srcHeight
    if (aspect < 1.35f) return NormalizedPillCrop.Full

    val sampleW = ANALYSIS_WIDTH
    val sampleH = (ANALYSIS_WIDTH / aspect).toInt().coerceIn(48, ANALYSIS_HEIGHT)
    val bitmap = ImageBitmap(sampleW, sampleH)
    val canvas = ComposeCanvas(bitmap)
    val drawScope = CanvasDrawScope()
    drawScope.draw(
        density = density,
        layoutDirection = LayoutDirection.Ltr,
        canvas = canvas,
        size = Size(sampleW.toFloat(), sampleH.toFloat()),
    ) {
        with(painter) {
            draw(size = Size(sampleW.toFloat(), sampleH.toFloat()))
        }
    }
    val pixels = IntArray(sampleW * sampleH)
    bitmap.readPixels(
        buffer = pixels,
        startX = 0,
        startY = 0,
        width = sampleW,
        height = sampleH,
    )
    return withContext(Dispatchers.Default) {
        MfdsPillCropCalculator.computeFrontPillCrop(
            width = sampleW,
            height = sampleH,
            pixels = pixels,
        )
    }
}

@Composable
fun PillImageZoomDialog(
    imageUrl: String,
    drugName: String?,
    backgroundColor: Color,
    onDismiss: () -> Unit,
) {
    var scale by remember(imageUrl) { mutableFloatStateOf(1f) }
    var offset by remember(imageUrl) { mutableStateOf(Offset.Zero) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    fun clampOffset(candidate: Offset, currentScale: Float): Offset {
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

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.80f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                )
                .safeDrawingPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(YakColors.CardWhite)
                    .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(24.dp))
                    .pointerInput(Unit) { detectTapGestures {} }
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp)
                    .testTag(YakTestTags.PILL_ZOOM_DIALOG),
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
                            text = drugName?.takeIf { it.isNotBlank() } ?: "알약 이미지 크게 보기",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "식약처 낱알식별 원본 (앞·뒷면 · 실제 크기 mm)",
                            fontSize = 12.sp,
                            color = YakColors.TextMuted,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(YakColors.CardInnerRowBg)
                            .clickable(role = Role.Button, onClick = onDismiss)
                            .semantics { semanticsContentDescription = "닫기" }
                            .testTag(YakTestTags.PILL_ZOOM_CLOSE_BTN),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "✕",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = YakColors.TextPrimary,
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(MFDS_SHEET_ASPECT_RATIO)
                        .clip(RoundedCornerShape(16.dp))
                        .background(backgroundColor)
                        .onSizeChanged { viewportSize = it }
                        .pointerInput(imageUrl) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.1f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.2f
                                        offset = Offset.Zero
                                    }
                                },
                            )
                        }
                        .pointerInput(imageUrl) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 3.5f)
                                scale = nextScale
                                offset = clampOffset(offset + pan, nextScale)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = imageUrl,
                        contentDescription = drugName ?: "알약 확대 이미지",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                            },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "두 번 탭하거나 두 손가락으로 확대해 각인을 확인하세요",
                        fontSize = 12.sp,
                        color = YakColors.TextMuted,
                        modifier = Modifier.weight(1f),
                    )
                    if (scale > 1.05f) {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button) {
                                    scale = 1f
                                    offset = Offset.Zero
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag(YakTestTags.PILL_ZOOM_RESET_BTN),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "원래 크기",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = YakColors.SafeGreen,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun YakCapsuleBadgeIcon(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
) {
    Image(
        painter = painterResource(Res.drawable.pill_fallback_default),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .border(1.dp, YakColors.TrafficHousingBorder, RoundedCornerShape(cornerRadius)),
    )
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
