package zero.friends.pilllight.feature.home

import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlin.math.abs
import kotlinx.coroutines.flow.distinctUntilChanged

private const val MAX_ANIMATED_CALENDAR_PAGE_DISTANCE = 2

/**
 * Creates a [PagerState] bidirectionally synchronized with MVI state without feedback loops.
 * Guards intermediate settled pages during programmatic animations and reconciles drag-cancel back to origin.
 */
@Composable
internal fun rememberSyncedCalendarPagerState(
    targetPage: Int,
    pageCount: Int,
    onUserSettledPage: (Int) -> Unit,
): PagerState {
    val safeTarget = targetPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(
        initialPage = safeTarget,
        pageCount = { pageCount },
    )
    var programmaticTargetPage by remember { mutableStateOf<Int?>(null) }
    val currentTargetPage by rememberUpdatedState(safeTarget)
    val currentOnUserSettledPage by rememberUpdatedState(onUserSettledPage)

    LaunchedEffect(safeTarget) {
        if (pagerState.currentPage != safeTarget) {
            programmaticTargetPage = safeTarget
            try {
                if (abs(pagerState.currentPage - safeTarget) <= MAX_ANIMATED_CALENDAR_PAGE_DISTANCE) {
                    pagerState.animateScrollToPage(safeTarget)
                } else {
                    pagerState.scrollToPage(safeTarget)
                }
            } finally {
                if (programmaticTargetPage == safeTarget) {
                    programmaticTargetPage = null
                }
            }
        }
    }

    LaunchedEffect(pagerState) {
        // Observe (isScrollInProgress, settledPage) so cancelling a drag back to the origin page still reconciles state.
        snapshotFlow { pagerState.isScrollInProgress to pagerState.settledPage }
            .distinctUntilChanged()
            .collect { (scrolling, settled) ->
                if (scrolling) return@collect
                val pendingTarget = programmaticTargetPage
                if (pendingTarget != null && settled != pendingTarget) return@collect
                if (settled != currentTargetPage) {
                    currentOnUserSettledPage(settled)
                }
            }
    }

    return pagerState
}
