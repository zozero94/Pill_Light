package zero.friends.pilllight.feature.camera

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import zero.friends.pilllight.core.designsystem.LightYakColors
import zero.friends.pilllight.core.designsystem.YakCloseIconButton
import zero.friends.pilllight.core.designsystem.YakColors
import zero.friends.pilllight.core.designsystem.YakTestTags
import zero.friends.pilllight.core.mvi.MviViewModel
import zero.friends.pilllight.core.mvi.UiEffect
import zero.friends.pilllight.core.mvi.UiIntent
import zero.friends.pilllight.core.mvi.UiState

private val CameraScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to LightYakColors.textPrimary.copy(alpha = 0.88f),
        0.25f to LightYakColors.pillHousingDark.copy(alpha = 0.20f),
        0.72f to LightYakColors.pillHousingDark.copy(alpha = 0.24f),
        1.0f to LightYakColors.textPrimary.copy(alpha = 0.94f),
    ),
)

sealed interface CameraPermissionState {
    data object Granted : CameraPermissionState
    data class Denied(val requiresSettingsRedirect: Boolean = false) : CameraPermissionState
}

sealed interface CameraCaptureState {
    data object Idle : CameraCaptureState
    data object Capturing : CameraCaptureState
    data class Error(val message: String) : CameraCaptureState
}

@kotlin.jvm.JvmInline
value class CaptureTriggerToken(val sequence: Int = 0) {
    fun next(): CaptureTriggerToken = CaptureTriggerToken(sequence + 1)

    companion object {
        val NONE = CaptureTriggerToken(0)
    }
}

data class CameraUiState(
    val permissionState: CameraPermissionState = CameraPermissionState.Denied(),
    val captureState: CameraCaptureState = CameraCaptureState.Idle,
    val flashEnabled: Boolean = false,
    val captureTrigger: CaptureTriggerToken = CaptureTriggerToken.NONE,
) : UiState {
    val cameraPermissionGranted: Boolean get() = permissionState is CameraPermissionState.Granted
    val requiresSettingsRedirect: Boolean
        get() = (permissionState as? CameraPermissionState.Denied)?.requiresSettingsRedirect == true
    val isCapturing: Boolean get() = captureState is CameraCaptureState.Capturing
    val errorMessage: String? get() = (captureState as? CameraCaptureState.Error)?.message
}

sealed interface CameraIntent : UiIntent {
    data class SyncCameraPermission(
        val granted: Boolean,
        val requiresSettingsRedirect: Boolean = false,
    ) : CameraIntent

    data object CaptureBag : CameraIntent
    data class OnImageCaptured(val imageBytes: ByteArray) : CameraIntent {
        override fun equals(other: Any?): Boolean =
            other is OnImageCaptured && imageBytes.contentEquals(other.imageBytes)

        override fun hashCode(): Int = imageBytes.contentHashCode()
    }

    data class OnGalleryImagePicked(val imageBytes: ByteArray) : CameraIntent {
        override fun equals(other: Any?): Boolean =
            other is OnGalleryImagePicked && imageBytes.contentEquals(other.imageBytes)

        override fun hashCode(): Int = imageBytes.contentHashCode()
    }

    data class OnCaptureError(val message: String) : CameraIntent
    data object DismissError : CameraIntent
    data object ToggleFlash : CameraIntent
    data object OpenGallery : CameraIntent
    data object RequestCameraPermission : CameraIntent
    data object Close : CameraIntent
}

sealed interface CameraEffect : UiEffect {
    data class NavigateToDurResult(val capturedImageBytes: ByteArray? = null) : CameraEffect {
        override fun equals(other: Any?): Boolean =
            other is NavigateToDurResult && (
                (capturedImageBytes == null && other.capturedImageBytes == null) ||
                    (capturedImageBytes != null && other.capturedImageBytes != null &&
                        capturedImageBytes.contentEquals(other.capturedImageBytes))
                )

        override fun hashCode(): Int = capturedImageBytes?.contentHashCode() ?: 0
    }

    data object LaunchGalleryPicker : CameraEffect
    data object RequestCameraPermission : CameraEffect
    data object NavigateBack : CameraEffect
}

class CameraViewModel : MviViewModel<CameraUiState, CameraIntent, CameraEffect>(CameraUiState()) {
    override fun onIntent(intent: CameraIntent) {
        when (intent) {
            is CameraIntent.SyncCameraPermission -> {
                updateState {
                    if (intent.granted) {
                        copy(permissionState = CameraPermissionState.Granted)
                    } else {
                        copy(
                            permissionState = CameraPermissionState.Denied(
                                requiresSettingsRedirect = intent.requiresSettingsRedirect,
                            ),
                            flashEnabled = false,
                            captureState = CameraCaptureState.Idle,
                            captureTrigger = CaptureTriggerToken.NONE,
                        )
                    }
                }
            }

            CameraIntent.CaptureBag -> {
                if (!currentState.cameraPermissionGranted) {
                    sendEffect(CameraEffect.RequestCameraPermission)
                    return
                }
                if (currentState.isCapturing) return
                updateState {
                    copy(
                        captureState = CameraCaptureState.Capturing,
                        captureTrigger = captureTrigger.next(),
                    )
                }
            }

            is CameraIntent.OnImageCaptured -> {
                if (currentState.permissionState !is CameraPermissionState.Granted ||
                    currentState.captureState !is CameraCaptureState.Capturing
                ) {
                    return
                }
                if (intent.imageBytes.isEmpty()) {
                    updateState {
                        copy(
                            captureState = CameraCaptureState.Error("사진을 읽지 못했어요. 다시 촬영해 주세요."),
                        )
                    }
                } else {
                    updateState { copy(captureState = CameraCaptureState.Idle) }
                    sendEffect(CameraEffect.NavigateToDurResult(intent.imageBytes))
                }
            }

            is CameraIntent.OnGalleryImagePicked -> {
                if (intent.imageBytes.isEmpty()) {
                    updateState {
                        copy(
                            captureState = CameraCaptureState.Error("선택한 사진을 불러오지 못했어요."),
                        )
                    }
                } else {
                    updateState { copy(captureState = CameraCaptureState.Idle) }
                    sendEffect(CameraEffect.NavigateToDurResult(intent.imageBytes))
                }
            }

            is CameraIntent.OnCaptureError -> {
                updateState { copy(captureState = CameraCaptureState.Error(intent.message)) }
            }

            CameraIntent.DismissError -> {
                if (currentState.captureState is CameraCaptureState.Error) {
                    updateState { copy(captureState = CameraCaptureState.Idle) }
                }
            }

            CameraIntent.ToggleFlash -> {
                if (!currentState.cameraPermissionGranted) return
                updateState { copy(flashEnabled = !flashEnabled) }
            }

            CameraIntent.OpenGallery -> {
                if (currentState.isCapturing) return
                if (currentState.captureState is CameraCaptureState.Error) {
                    updateState { copy(captureState = CameraCaptureState.Idle) }
                }
                sendEffect(CameraEffect.LaunchGalleryPicker)
            }

            CameraIntent.RequestCameraPermission -> {
                sendEffect(CameraEffect.RequestCameraPermission)
            }

            CameraIntent.Close -> {
                updateState {
                    copy(
                        captureState = CameraCaptureState.Idle,
                        flashEnabled = false,
                        captureTrigger = CaptureTriggerToken.NONE,
                    )
                }
                sendEffect(CameraEffect.NavigateBack)
            }
        }
    }
}

/**
 * Stitch 02_camera_capture ("약봉투 1초 촬영하기").
 * Strictly NO banner ad and NO bottom navigation bar on the camera screen.
 */
@Composable
fun CameraScreen(
    state: CameraUiState,
    onIntent: (CameraIntent) -> Unit,
    previewSlot: @Composable (
        flashEnabled: Boolean,
        captureTrigger: Int,
        onCaptured: (ByteArray) -> Unit,
        onError: (String) -> Unit,
        modifier: Modifier,
    ) -> Unit = { _, _, _, _, _ -> },
    modifier: Modifier = Modifier,
) {
    val captureFlashAlphaState = animateFloatAsState(
        targetValue = if (state.isCapturing) 0.22f else 0f,
        animationSpec = tween(durationMillis = 150),
        label = "capture_flash_alpha",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(LightYakColors.textPrimary),
    ) {
        // Layer 1: Live platform camera preview (CameraX on Android, fallback on iOS/tests)
        if (state.cameraPermissionGranted) {
            previewSlot(
                state.flashEnabled,
                state.captureTrigger.sequence,
                { bytes -> onIntent(CameraIntent.OnImageCaptured(bytes)) },
                { message -> onIntent(CameraIntent.OnCaptureError(message)) },
                Modifier.fillMaxSize(),
            )
        }

        // Layer 2: Subtle dark translucent scrim for crisp contrast on any lighting
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(CameraScrimBrush),
        )

        // Layer 3: Interactive overlay controls
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .statusBarsPadding()
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Top Minimal Overlay Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                YakCloseIconButton(
                    onClick = { onIntent(CameraIntent.Close) },
                    tint = Color.White,
                    iconSize = 22.dp,
                    modifier = Modifier.testTag(YakTestTags.CAMERA_CLOSE_BTN),
                )

                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(horizontal = 8.dp)
                        .background(
                            color = LightYakColors.textPrimary.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(999.dp),
                        )
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "🔒 원본 사진은 서버에 저장되지 않아요",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .alpha(if (state.cameraPermissionGranted) 1f else 0.38f)
                        .clickable(
                            enabled = state.cameraPermissionGranted,
                            role = Role.Button,
                        ) { onIntent(CameraIntent.ToggleFlash) }
                        .semantics {
                            contentDescription = if (state.flashEnabled) "플래시 끄기" else "플래시 켜기"
                        }
                        .testTag(YakTestTags.CAMERA_FLASH_BTN),
                    contentAlignment = Alignment.Center,
                ) {
                    FlashToggleIcon(
                        enabled = state.flashEnabled,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            // Center Viewfinder Guide or Permission Fallback
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (state.cameraPermissionGranted) {
                    val maxFrameWidth = minOf(maxWidth * 0.84f, 300.dp)
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = "약 이름이 적힌 약봉투 앞면을 네모 안에 맞춰주세요",
                            color = Color.White.copy(alpha = 0.95f),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(bottom = 16.dp),
                        )
                        PharmacyEnvelopeGuideFrame(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .widthIn(max = maxFrameWidth)
                                .aspectRatio(3f / 4f),
                        )
                    }
                } else {
                    CameraPermissionPromptCard(
                        requiresSettingsRedirect = state.requiresSettingsRedirect,
                        onAllowClick = { onIntent(CameraIntent.RequestCameraPermission) },
                    )
                }
            }

            // Optional non-blocking error banner (minimum 48dp touch target + polite liveRegion)
            state.errorMessage?.let { errorMsg ->
                Box(
                    modifier = Modifier
                        .padding(horizontal = 24.dp, vertical = 6.dp)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(YakColors.DangerRed.copy(alpha = 0.92f))
                        .clickable(
                            role = Role.Button,
                            onClickLabel = "오류 알림 닫기",
                        ) { onIntent(CameraIntent.DismissError) }
                        .semantics { liveRegion = LiveRegionMode.Polite }
                        .testTag(YakTestTags.CAMERA_ERROR_BANNER)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = errorMsg,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            // Bottom Uncluttered Camera Control Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp)
                    .padding(top = 16.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Left: Gallery Album Button
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .alpha(if (state.isCapturing) 0.5f else 1f)
                        .background(YakColors.PillHousingDark.copy(alpha = 0.80f))
                        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                        .clickable(
                            enabled = !state.isCapturing,
                            role = Role.Button,
                        ) { onIntent(CameraIntent.OpenGallery) }
                        .semantics { contentDescription = "앨범에서 선택" }
                        .testTag(YakTestTags.CAMERA_GALLERY_BTN),
                    contentAlignment = Alignment.Center,
                ) {
                    GalleryPhotoIcon(modifier = Modifier.size(24.dp))
                }

                // Center: Tactile Circular White-and-Green Shutter Button
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .clickable(
                            enabled = !state.isCapturing,
                            role = Role.Button,
                        ) { onIntent(CameraIntent.CaptureBag) }
                        .semantics { contentDescription = "약봉투 촬영" }
                        .testTag(YakTestTags.CAMERA_SHUTTER_BTN)
                        .padding(6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(
                                if (state.isCapturing) YakColors.SafeGreenDark else YakColors.SafeGreen,
                            )
                            .border(4.dp, Color.White, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(YakColors.DotGreen.copy(alpha = 0.20f)),
                        )
                    }
                }

                // Right: Visual symmetry spacer
                Spacer(modifier = Modifier.size(48.dp))
            }
        }

        // Layer 4: Subtle Capture Flash Feedback (deferred to draw phase)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val alpha = captureFlashAlphaState.value
                    if (alpha > 0.01f) {
                        drawRect(color = Color.White.copy(alpha = alpha))
                    }
                },
        )
    }
}

@Composable
private fun PharmacyEnvelopeGuideFrame(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(3.dp, YakColors.DotGreen, RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center,
    ) {
        // Dashed Korean pharmacy paper envelope (약봉투) outline
        Box(
            modifier = Modifier
                .fillMaxSize(0.80f)
                .drawWithCache {
                    val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
                    val stroke = Stroke(width = 1.2.dp.toPx(), pathEffect = dash)
                    val corner = 12.dp.toPx()
                    val strokeColor = Color.White.copy(alpha = 0.35f)
                    onDrawBehind {
                        drawRoundRect(
                            color = strokeColor,
                            cornerRadius = CornerRadius(corner, corner),
                            style = stroke,
                        )
                    }
                }
                .padding(16.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // Top flap / hospital header bars
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.32f)
                            .height(10.dp)
                            .background(Color.White.copy(alpha = 0.20f), RoundedCornerShape(999.dp)),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.56f)
                            .height(8.dp)
                            .background(Color.White.copy(alpha = 0.15f), RoundedCornerShape(999.dp)),
                    )
                }

                // Center medication table bars
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(12.dp)
                            .background(Color.White.copy(alpha = 0.15f), RoundedCornerShape(4.dp)),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.83f)
                            .height(12.dp)
                            .background(Color.White.copy(alpha = 0.15f), RoundedCornerShape(4.dp)),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.66f)
                            .height(12.dp)
                            .background(Color.White.copy(alpha = 0.15f), RoundedCornerShape(4.dp)),
                    )
                }

                // Bottom-right pharmacy stamp dashed circle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .drawWithCache {
                                val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                                val stroke = Stroke(width = 1.2.dp.toPx(), pathEffect = dash)
                                val circleColor = Color.White.copy(alpha = 0.25f)
                                onDrawBehind {
                                    drawCircle(
                                        color = circleColor,
                                        style = stroke,
                                    )
                                }
                            },
                    )
                }
            }
        }
    }
}

@Composable
private fun CameraPermissionPromptCard(
    requiresSettingsRedirect: Boolean,
    onAllowClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .clip(RoundedCornerShape(20.dp))
            .background(YakColors.PillHousingDark.copy(alpha = 0.92f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(20.dp))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "카메라 권한이 필요해요",
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "약봉투를 촬영하려면 카메라 접근을 허용해 주세요.\n왼쪽 아래 앨범 버튼으로 저장된 사진을 고를 수도 있어요.",
            color = Color.White.copy(alpha = 0.80f),
            fontSize = 13.sp,
            lineHeight = 19.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Button(
            onClick = onAllowClick,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag(YakTestTags.CAMERA_PERMISSION_BTN),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                backgroundColor = YakColors.SafeGreen,
                contentColor = Color.White,
            ),
        ) {
            Text(
                text = if (requiresSettingsRedirect) "설정에서 카메라 권한 켜기" else "카메라 권한 허용하기",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun FlashToggleIcon(
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val tint = if (enabled) YakColors.DotYellow else Color.White
    Box(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val boltPath = Path().apply {
                moveTo(w * 0.56f, h * 0.12f)
                lineTo(w * 0.28f, h * 0.54f)
                lineTo(w * 0.50f, h * 0.54f)
                lineTo(w * 0.44f, h * 0.88f)
                lineTo(w * 0.74f, h * 0.44f)
                lineTo(w * 0.52f, h * 0.44f)
                close()
            }
            val stroke = Stroke(
                width = 1.9.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            )
            onDrawBehind {
                if (enabled) {
                    drawPath(path = boltPath, color = tint)
                } else {
                    drawPath(path = boltPath, color = tint, style = stroke)
                    drawLine(
                        color = tint,
                        start = Offset(w * 0.16f, h * 0.16f),
                        end = Offset(w * 0.84f, h * 0.84f),
                        strokeWidth = stroke.width,
                        cap = StrokeCap.Round,
                    )
                }
            }
        },
    )
}

@Composable
private fun GalleryPhotoIcon(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val stroke = Stroke(
                width = 1.8.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            )
            val corner = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
            val mountainPath = Path().apply {
                moveTo(w * 0.30f, h * 0.64f)
                lineTo(w * 0.46f, h * 0.46f)
                lineTo(w * 0.58f, h * 0.58f)
                lineTo(w * 0.68f, h * 0.48f)
                lineTo(w * 0.82f, h * 0.64f)
            }
            onDrawBehind {
                // Back stacked card outline
                drawLine(
                    color = Color.White,
                    start = Offset(w * 0.14f, h * 0.30f),
                    end = Offset(w * 0.14f, h * 0.82f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color.White,
                    start = Offset(w * 0.14f, h * 0.82f),
                    end = Offset(w * 0.72f, h * 0.82f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
                // Front photo card
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(w * 0.26f, h * 0.16f),
                    size = Size(w * 0.60f, h * 0.54f),
                    cornerRadius = corner,
                    style = stroke,
                )
                // Sun dot
                drawCircle(
                    color = Color.White,
                    radius = w * 0.055f,
                    center = Offset(w * 0.42f, h * 0.33f),
                )
                // Mountain silhouette
                drawPath(path = mountainPath, color = Color.White, style = stroke)
            }
        },
    )
}
