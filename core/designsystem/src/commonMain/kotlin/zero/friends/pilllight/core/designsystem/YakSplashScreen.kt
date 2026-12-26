package zero.friends.pilllight.core.designsystem

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.alexzhirkevich.compottie.LottieCompositionSpec
import io.github.alexzhirkevich.compottie.animateLottieCompositionAsState
import io.github.alexzhirkevich.compottie.rememberLottieComposition
import io.github.alexzhirkevich.compottie.rememberLottiePainter
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.ExperimentalResourceApi
import zero.friends.pilllight.core.designsystem.resources.Res

@OptIn(ExperimentalResourceApi::class)
@Composable
fun YakSplashScreen(
    onSplashFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnFinish by rememberUpdatedState(onSplashFinished)
    val compositionResult = rememberLottieComposition {
        LottieCompositionSpec.JsonString(
            Res.readBytes("files/yak_signal_splash.json").decodeToString(),
        )
    }
    val progressState = animateLottieCompositionAsState(compositionResult.value)
    var finished by remember { mutableStateOf(false) }

    val finishOnce: () -> Unit = {
        if (!finished) {
            finished = true
            currentOnFinish()
        }
    }

    val isDone by remember {
        derivedStateOf {
            compositionResult.isFailure || progressState.value >= 1f
        }
    }

    LaunchedEffect(isDone) {
        if (isDone) finishOnce()
    }

    LaunchedEffect(Unit) {
        delay(2_800.milliseconds)
        finishOnce()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(YakColors.CanvasBg),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = rememberLottiePainter(
                composition = compositionResult.value,
                progress = { progressState.value },
            ),
            contentDescription = "약신호등",
            modifier = Modifier.size(260.dp),
        )
    }
}
