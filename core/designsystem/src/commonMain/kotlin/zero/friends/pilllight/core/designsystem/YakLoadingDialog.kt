package zero.friends.pilllight.core.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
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
import io.github.alexzhirkevich.compottie.Compottie
import io.github.alexzhirkevich.compottie.LottieCompositionSpec
import io.github.alexzhirkevich.compottie.animateLottieCompositionAsState
import io.github.alexzhirkevich.compottie.rememberLottieComposition
import io.github.alexzhirkevich.compottie.rememberLottiePainter
import org.jetbrains.compose.resources.ExperimentalResourceApi
import zero.friends.pilllight.core.designsystem.resources.Res

sealed interface YakLoadingDialogState {
    data object Hidden : YakLoadingDialogState

    data class Visible(
        val title: String,
        val subtitle: String? = null,
    ) : YakLoadingDialogState
}

@OptIn(ExperimentalResourceApi::class)
@Composable
fun YakPillBounceLottie(
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val compositionResult = rememberLottieComposition("files/pill_bounce_loading.json") {
        LottieCompositionSpec.JsonString(
            Res.readBytes("files/pill_bounce_loading.json").decodeToString(),
        )
    }
    val progressState = animateLottieCompositionAsState(
        composition = compositionResult.value,
        isPlaying = true,
        iterations = Compottie.IterateForever,
    )

    if (compositionResult.value != null) {
        Image(
            painter = rememberLottiePainter(
                composition = compositionResult.value,
                progress = { progressState.value },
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
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

@Composable
fun YakLoadingDialog(
    state: YakLoadingDialogState,
    modifier: Modifier = Modifier,
    testTag: String = YakTestTags.LOADING_DIALOG,
) {
    var lastVisible by remember { mutableStateOf<YakLoadingDialogState.Visible?>(null) }
    SideEffect {
        if (state is YakLoadingDialogState.Visible) {
            lastVisible = state
        }
    }

    val isVisible = state is YakLoadingDialogState.Visible
    val active = (state as? YakLoadingDialogState.Visible) ?: lastVisible

    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn(animationSpec = tween(durationMillis = 140)),
        exit = fadeOut(animationSpec = tween(durationMillis = 120)),
        modifier = modifier.fillMaxSize(),
    ) {
        if (active != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f))
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                            }
                        }
                    }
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
                        .clip(RoundedCornerShape(24.dp))
                        .background(YakColors.CardWhite)
                        .border(1.dp, YakColors.BorderSubtle, RoundedCornerShape(24.dp))
                        .padding(horizontal = 24.dp, vertical = 22.dp)
                        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    YakPillBounceLottie(
                        modifier = Modifier.size(width = 144.dp, height = 72.dp),
                    )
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
