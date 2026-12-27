package zero.friends.pilllight.core.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Shared animated modal bottom sheet host that fades in the scrim and smoothly slides
 * the sheet panel up from the bottom (and back down on dismiss).
 *
 * Retains the last non-null [sheetData] during the exit animation so content does not
 * flash empty before sliding out.
 */
@Composable
fun <T : Any> YakAnimatedBottomSheet(
    sheetData: T?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    sheetModifier: Modifier = Modifier,
    imeAware: Boolean = true,
    scrollable: Boolean = true,
    showDragHandle: Boolean = true,
    contentSpacing: Dp = 14.dp,
    verticalPadding: Dp = 18.dp,
    content: @Composable ColumnScope.(T) -> Unit,
) {
    val visible = sheetData != null
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    var retainedData by remember { mutableStateOf(sheetData) }
    if (sheetData != null) {
        retainedData = sheetData
    }
    val renderData = sheetData ?: retainedData

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(animationSpec = tween(durationMillis = 240, easing = LinearOutSlowInEasing)),
            exit = fadeOut(animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(YakColors.ModalScrim)
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = { currentOnDismiss() })
                    },
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(
                animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
                initialOffsetY = { fullHeight -> fullHeight },
            ),
            exit = slideOutVertically(
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                targetOffsetY = { fullHeight -> fullHeight },
            ),
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .then(if (imeAware) Modifier.imePadding() else Modifier),
        ) {
            if (renderData != null) {
                val sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
                Column(
                    modifier = sheetModifier
                        .fillMaxWidth()
                        .clip(sheetShape)
                        .background(YakColors.CardWhite)
                        .border(1.dp, YakColors.BorderSubtle, sheetShape)
                        .pointerInput(Unit) { detectTapGestures {} }
                        .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = verticalPadding),
                    verticalArrangement = Arrangement.spacedBy(contentSpacing),
                ) {
                    if (showDragHandle) {
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(YakColors.BorderSubtle)
                                .align(Alignment.CenterHorizontally),
                        )
                    }
                    content(renderData)
                }
            }
        }
    }
}
