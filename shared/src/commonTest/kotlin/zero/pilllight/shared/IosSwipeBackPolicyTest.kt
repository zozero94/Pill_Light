package zero.pilllight.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IosSwipeBackPolicyTest {

    @Test
    fun resolveTarget_mapsAllAllowedSubRoutesAndReturnTargets() {
        assertEquals(
            IosSwipeBackTarget(AppRootRoute.HOME, MainSubRoute.HOME),
            resolveIosSwipeBackTarget(
                currentRoute = AppRootRoute.MONTHLY_CALENDAR,
                bagDetailReturnRoute = MainSubRoute.MY_BAGS,
                settingsReturnRoute = MainSubRoute.HOME,
                isBlockedByOverlayOrSheet = false,
            ),
        )
        assertEquals(
            IosSwipeBackTarget(AppRootRoute.HOME, MainSubRoute.HOME),
            resolveIosSwipeBackTarget(
                currentRoute = AppRootRoute.BAG_DETAIL,
                bagDetailReturnRoute = MainSubRoute.HOME,
                settingsReturnRoute = MainSubRoute.HOME,
                isBlockedByOverlayOrSheet = false,
            ),
        )
        assertEquals(
            IosSwipeBackTarget(AppRootRoute.MY_BAGS, MainSubRoute.MY_BAGS),
            resolveIosSwipeBackTarget(
                currentRoute = AppRootRoute.BAG_DETAIL,
                bagDetailReturnRoute = MainSubRoute.MY_BAGS,
                settingsReturnRoute = MainSubRoute.HOME,
                isBlockedByOverlayOrSheet = false,
            ),
        )
        assertEquals(
            IosSwipeBackTarget(AppRootRoute.MONTHLY_CALENDAR, MainSubRoute.MONTHLY_CALENDAR),
            resolveIosSwipeBackTarget(
                currentRoute = AppRootRoute.BAG_DETAIL,
                bagDetailReturnRoute = MainSubRoute.MONTHLY_CALENDAR,
                settingsReturnRoute = MainSubRoute.HOME,
                isBlockedByOverlayOrSheet = false,
            ),
        )
        assertEquals(
            IosSwipeBackTarget(AppRootRoute.HOME, MainSubRoute.HOME),
            resolveIosSwipeBackTarget(
                currentRoute = AppRootRoute.SETTINGS,
                bagDetailReturnRoute = MainSubRoute.HOME,
                settingsReturnRoute = MainSubRoute.HOME,
                isBlockedByOverlayOrSheet = false,
            ),
        )
        assertEquals(
            IosSwipeBackTarget(AppRootRoute.MY_BAGS, MainSubRoute.MY_BAGS),
            resolveIosSwipeBackTarget(
                currentRoute = AppRootRoute.SETTINGS,
                bagDetailReturnRoute = MainSubRoute.HOME,
                settingsReturnRoute = MainSubRoute.MY_BAGS,
                isBlockedByOverlayOrSheet = false,
            ),
        )
        assertEquals(
            IosSwipeBackTarget(AppRootRoute.HOME, MainSubRoute.HOME),
            resolveIosSwipeBackTarget(
                currentRoute = AppRootRoute.DUR_RESULT,
                bagDetailReturnRoute = MainSubRoute.MY_BAGS,
                settingsReturnRoute = MainSubRoute.HOME,
                isBlockedByOverlayOrSheet = false,
            ),
        )
        assertEquals(
            IosSwipeBackTarget(AppRootRoute.SETTINGS, MainSubRoute.SETTINGS),
            resolveIosSwipeBackTarget(
                currentRoute = AppRootRoute.DEBUG,
                bagDetailReturnRoute = MainSubRoute.HOME,
                settingsReturnRoute = MainSubRoute.HOME,
                isBlockedByOverlayOrSheet = false,
            ),
        )
    }

    @Test
    fun resolveTarget_returnsNullForRootBlockedAndSelfReturnRoutes() {
        listOf(
            AppRootRoute.SPLASH,
            AppRootRoute.ONBOARDING,
            AppRootRoute.HOME,
            AppRootRoute.MY_BAGS,
            AppRootRoute.CAMERA,
        ).forEach { route ->
            assertNull(
                resolveIosSwipeBackTarget(
                    currentRoute = route,
                    bagDetailReturnRoute = MainSubRoute.MY_BAGS,
                    settingsReturnRoute = MainSubRoute.HOME,
                    isBlockedByOverlayOrSheet = false,
                ),
            )
        }

        listOf(
            AppRootRoute.MONTHLY_CALENDAR,
            AppRootRoute.BAG_DETAIL,
            AppRootRoute.SETTINGS,
            AppRootRoute.DUR_RESULT,
            AppRootRoute.DEBUG,
        ).forEach { route ->
            assertNull(
                resolveIosSwipeBackTarget(
                    currentRoute = route,
                    bagDetailReturnRoute = MainSubRoute.MY_BAGS,
                    settingsReturnRoute = MainSubRoute.HOME,
                    isBlockedByOverlayOrSheet = true,
                ),
            )
        }

        // Guard against self-underlay when a caller passes an un-sanitized return route
        assertNull(
            resolveIosSwipeBackTarget(
                currentRoute = AppRootRoute.BAG_DETAIL,
                bagDetailReturnRoute = MainSubRoute.BAG_DETAIL,
                settingsReturnRoute = MainSubRoute.HOME,
                isBlockedByOverlayOrSheet = false,
            ),
        )
        assertNull(
            resolveIosSwipeBackTarget(
                currentRoute = AppRootRoute.SETTINGS,
                bagDetailReturnRoute = MainSubRoute.HOME,
                settingsReturnRoute = MainSubRoute.SETTINGS,
                isBlockedByOverlayOrSheet = false,
            ),
        )
    }

    @Test
    fun shouldCommit_checksStrictBoundariesAndInvalidInputs() {
        // Invalid widths / offsets / NaN
        assertFalse(shouldCommitIosSwipeBack(offsetPx = 200f, widthPx = 0f, velocityPxPerSec = 1000f, velocityThresholdPxPerSec = 850f))
        assertFalse(shouldCommitIosSwipeBack(offsetPx = 200f, widthPx = -400f, velocityPxPerSec = 1000f, velocityThresholdPxPerSec = 850f))
        assertFalse(shouldCommitIosSwipeBack(offsetPx = Float.NaN, widthPx = 400f, velocityPxPerSec = 1000f, velocityThresholdPxPerSec = 850f))
        assertFalse(shouldCommitIosSwipeBack(offsetPx = 200f, widthPx = Float.NaN, velocityPxPerSec = 1000f, velocityThresholdPxPerSec = 850f))
        assertFalse(shouldCommitIosSwipeBack(offsetPx = -10f, widthPx = 400f, velocityPxPerSec = 1000f, velocityThresholdPxPerSec = 850f))

        // Distance threshold (35% inclusive)
        assertTrue(shouldCommitIosSwipeBack(offsetPx = 140f, widthPx = 400f, velocityPxPerSec = 0f, velocityThresholdPxPerSec = 850f))
        assertTrue(shouldCommitIosSwipeBack(offsetPx = 140f, widthPx = 400f, velocityPxPerSec = -2000f, velocityThresholdPxPerSec = 850f))
        assertFalse(shouldCommitIosSwipeBack(offsetPx = 139.9f, widthPx = 400f, velocityPxPerSec = -2000f, velocityThresholdPxPerSec = 850f))

        // Fling threshold (distance strictly > 8%, velocity >= threshold)
        assertFalse(shouldCommitIosSwipeBack(offsetPx = 32f, widthPx = 400f, velocityPxPerSec = 1200f, velocityThresholdPxPerSec = 850f))
        assertTrue(shouldCommitIosSwipeBack(offsetPx = 32.1f, widthPx = 400f, velocityPxPerSec = 850f, velocityThresholdPxPerSec = 850f))
        assertFalse(shouldCommitIosSwipeBack(offsetPx = 32.1f, widthPx = 400f, velocityPxPerSec = 849.9f, velocityThresholdPxPerSec = 850f))
        assertFalse(shouldCommitIosSwipeBack(offsetPx = 60f, widthPx = 400f, velocityPxPerSec = Float.NaN, velocityThresholdPxPerSec = 850f))
    }

    @Test
    fun parallaxAndScrim_checkEndpointsAndInvalidInputs() {
        assertEquals(0f, computeIosUnderlayParallaxOffsetPx(widthPx = 0f, progress = 0.5f), 0.001f)
        assertEquals(0f, computeIosUnderlayParallaxOffsetPx(widthPx = -400f, progress = 0.5f), 0.001f)
        assertEquals(0f, computeIosUnderlayParallaxOffsetPx(widthPx = Float.NaN, progress = 0.5f), 0.001f)
        assertEquals(0f, computeIosUnderlayParallaxOffsetPx(widthPx = 400f, progress = Float.NaN), 0.001f)
        assertEquals(-120f, computeIosUnderlayParallaxOffsetPx(widthPx = 400f, progress = 0f), 0.001f)
        assertEquals(-120f, computeIosUnderlayParallaxOffsetPx(widthPx = 400f, progress = -0.2f), 0.001f)
        assertEquals(-60f, computeIosUnderlayParallaxOffsetPx(widthPx = 400f, progress = 0.5f), 0.001f)
        assertEquals(0f, computeIosUnderlayParallaxOffsetPx(widthPx = 400f, progress = 1f), 0.001f)
        assertEquals(0f, computeIosUnderlayParallaxOffsetPx(widthPx = 400f, progress = 1.5f), 0.001f)

        assertEquals(0f, computeIosUnderlayScrimAlpha(progress = Float.NaN), 0.0001f)
        assertEquals(0.35f, computeIosUnderlayScrimAlpha(progress = 0f), 0.0001f)
        assertEquals(0.35f, computeIosUnderlayScrimAlpha(progress = -0.1f), 0.0001f)
        assertEquals(0.175f, computeIosUnderlayScrimAlpha(progress = 0.5f), 0.0001f)
        assertEquals(0f, computeIosUnderlayScrimAlpha(progress = 1f), 0.0001f)
        assertEquals(0f, computeIosUnderlayScrimAlpha(progress = 1.2f), 0.0001f)
    }
}
