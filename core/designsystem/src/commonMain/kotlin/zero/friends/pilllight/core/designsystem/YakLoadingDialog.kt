package zero.friends.pilllight.core.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.alexzhirkevich.compottie.Compottie
import io.github.alexzhirkevich.compottie.LottieComposition
import io.github.alexzhirkevich.compottie.LottieCompositionSpec
import io.github.alexzhirkevich.compottie.animateLottieCompositionAsState
import io.github.alexzhirkevich.compottie.rememberLottieComposition
import io.github.alexzhirkevich.compottie.rememberLottiePainter
import org.jetbrains.compose.resources.ExperimentalResourceApi
import zero.friends.pilllight.core.designsystem.resources.Res

private const val PILL_BOUNCE_LOTTIE_PATH = "files/pill_bounce_loading.json"
private val LoadingDialogCardShape = RoundedCornerShape(24.dp)
private val LoadingLottieStageShape = RoundedCornerShape(16.dp)

@Immutable
sealed interface YakLoadingDialogState {
    data object Hidden : YakLoadingDialogState

    data class Visible(
        val title: String,
        val subtitle: String? = null,
    ) : YakLoadingDialogState
}

@OptIn(ExperimentalResourceApi::class)
private object PillBounceLottieSpec : LottieCompositionSpec {
    override val key: String = PILL_BOUNCE_LOTTIE_PATH

    override suspend fun load(): LottieComposition =
        LottieComposition.parse(Res.readBytes(PILL_BOUNCE_LOTTIE_PATH).decodeToString())
}

@Composable
fun YakPillBounceLottie(
    modifier: Modifier = Modifier,
    isPlaying: Boolean = true,
    contentDescription: String? = null,
) {
    val compositionResult = rememberLottieComposition(PillBounceLottieSpec)
    val progressState = animateLottieCompositionAsState(
        composition = compositionResult.value,
        isPlaying = isPlaying,
        iterations = Compottie.IterateForever,
    )

    if (compositionResult.value != null) {
        Image(
            painter = rememberLottiePainter(
                composition = compositionResult.value,
                progress = { progressState.value },
                enableExpressions = false,
            ),
            contentDescription = contentDescription,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier,
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                color = YakColors.SafeGreen,
                strokeWidth = 3.dp,
                modifier = Modifier
                    .size(28.dp)
                    .then(
                        if (contentDescription == null) {
                            Modifier.clearAndSetSemantics {}
                        } else {
                            Modifier
                        },
                    ),
            )
        }
    }
}

@Composable
fun YakLoadingDialog(
    state: YakLoadingDialogState,
    modifier: Modifier = Modifier,
    scrimColor: Color = YakColors.ModalScrim,
    indicator: @Composable (isPlaying: Boolean) -> Unit = { playing ->
        YakPillBounceLottie(
            isPlaying = playing,
            modifier = Modifier.size(width = 144.dp, height = 72.dp),
        )
    },
    testTag: String = YakTestTags.LOADING_DIALOG,
) {
    val isVisible = state is YakLoadingDialogState.Visible
    var lastVisible by remember { mutableStateOf(state as? YakLoadingDialogState.Visible) }
    val transitionState = remember { MutableTransitionState(isVisible) }
    transitionState.targetState = isVisible

    SideEffect {
        if (state is YakLoadingDialogState.Visible) {
            lastVisible = state
        }
    }

    LaunchedEffect(transitionState.isIdle, transitionState.currentState, isVisible) {
        if (!isVisible && transitionState.isIdle && !transitionState.currentState) {
            lastVisible = null
        }
    }

    val active = (state as? YakLoadingDialogState.Visible) ?: lastVisible
    if (active == null || (!isVisible && transitionState.isIdle && !transitionState.currentState)) {
        return
    }

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        AnimatedVisibility(
            visibleState = transitionState,
            enter = fadeIn(animationSpec = tween(durationMillis = 140)),
            exit = fadeOut(animationSpec = tween(durationMillis = 120)),
            modifier = modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrimColor)
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                            }
                        }
                    }
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .imePadding()
                    .padding(horizontal = 24.dp, vertical = 16.dp)
                    .then(
                        if (!isVisible) {
                            Modifier.clearAndSetSemantics { hideFromAccessibility() }
                        } else {
                            Modifier
                        },
                    )
                    .testTag(testTag),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(min = 224.dp, max = 280.dp)
                        .clip(LoadingDialogCardShape)
                        .background(YakColors.CardWhite)
                        .border(1.dp, YakColors.BorderSubtle, LoadingDialogCardShape)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 22.dp)
                        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(LoadingLottieStageShape)
                            .background(YakColors.CanvasBg)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        indicator(isVisible)
                    }
                    Text(
                        text = active.title,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = YakColors.TextPrimary,
                        textAlign = TextAlign.Center,
                    )
                    active.subtitle?.takeIf { it.isNotBlank() }?.let { subtitle ->
                        Text(
                            text = subtitle,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = YakColors.TextSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}
