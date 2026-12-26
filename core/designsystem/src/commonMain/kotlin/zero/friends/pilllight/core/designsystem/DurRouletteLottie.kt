package zero.friends.pilllight.core.designsystem

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.alexzhirkevich.compottie.Compottie
import io.github.alexzhirkevich.compottie.LottieCompositionSpec
import io.github.alexzhirkevich.compottie.animateLottieCompositionAsState
import io.github.alexzhirkevich.compottie.rememberLottieComposition
import io.github.alexzhirkevich.compottie.rememberLottiePainter
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.ExperimentalResourceApi
import zero.friends.pilllight.core.designsystem.resources.Res

enum class DurRoulettePhase {
    LOOP,
    SAFE,
    WARN,
    DANGER,
}

@OptIn(ExperimentalResourceApi::class)
@Composable
fun DurRouletteLottie(
    phase: DurRoulettePhase,
    isSpinning: Boolean,
    onResultAnimationFinished: () -> Unit,
    modifier: Modifier = Modifier,
    generation: Int = 0,
) {
    val currentOnFinished by rememberUpdatedState(onResultAnimationFinished)
    val assetPath = when (phase) {
        DurRoulettePhase.LOOP -> "files/dur_roulette_loop.json"
        DurRoulettePhase.SAFE -> "files/dur_roulette_safe.json"
        DurRoulettePhase.WARN -> "files/dur_roulette_warn.json"
        DurRoulettePhase.DANGER -> "files/dur_roulette_danger.json"
    }

    val compositionResult = rememberLottieComposition(assetPath) {
        LottieCompositionSpec.JsonString(
            Res.readBytes(assetPath).decodeToString(),
        )
    }

    key(generation) {
        val iterations = if (phase == DurRoulettePhase.LOOP) Compottie.IterateForever else 1
        val progressState = animateLottieCompositionAsState(
            composition = compositionResult.value,
            isPlaying = isSpinning || phase == DurRoulettePhase.LOOP,
            iterations = iterations,
        )

        var notifiedForPhase by remember(phase) { mutableStateOf(false) }

        val resultReachedEnd by remember(phase) {
            derivedStateOf {
                phase != DurRoulettePhase.LOOP &&
                    (
                        compositionResult.isFailure ||
                            (compositionResult.value != null && progressState.value >= 0.995f)
                        )
            }
        }

        LaunchedEffect(phase, isSpinning, resultReachedEnd) {
            if (isSpinning && phase != DurRoulettePhase.LOOP && resultReachedEnd && !notifiedForPhase) {
                notifiedForPhase = true
                currentOnFinished()
            }
        }

        // Safety fallback if Lottie fails to advance on a headless/test renderer
        LaunchedEffect(phase, isSpinning) {
            if (isSpinning && phase != DurRoulettePhase.LOOP) {
                delay(2_400.milliseconds)
                if (!notifiedForPhase) {
                    notifiedForPhase = true
                    currentOnFinished()
                }
            }
        }

        Image(
            painter = rememberLottiePainter(
                composition = compositionResult.value,
                progress = { if (!isSpinning && phase != DurRoulettePhase.LOOP) 1f else progressState.value },
            ),
            contentDescription = when {
                isSpinning -> "약신호등 검사 진행 중"
                phase == DurRoulettePhase.SAFE -> "안심 초록 신호등"
                phase == DurRoulettePhase.WARN -> "주의 노란 신호등"
                phase == DurRoulettePhase.DANGER -> "위험 빨간 신호등"
                else -> "약신호등"
            },
            modifier = modifier,
        )
    }
}
