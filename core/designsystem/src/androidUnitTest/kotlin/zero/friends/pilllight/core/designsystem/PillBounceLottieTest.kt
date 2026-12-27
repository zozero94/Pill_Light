package zero.friends.pilllight.core.designsystem

import io.github.alexzhirkevich.compottie.LottieComposition
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PillBounceLottieTest {

    @Test
    fun pillBounceLoadingJsonParsesCleanlyWithCompottie() {
        val candidates = listOf(
            File("src/commonMain/composeResources/files/pill_bounce_loading.json"),
            File("core/designsystem/src/commonMain/composeResources/files/pill_bounce_loading.json"),
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate pill_bounce_loading.json from ${File(".").absolutePath}")

        val composition = LottieComposition.parse(file.readText())
        assertTrue(composition.durationFrames > 0f, "Expected positive durationFrames")
        assertEquals(0f, composition.startFrame)
        assertEquals(72f, composition.endFrame)
        assertEquals(240f, composition.width)
        assertEquals(120f, composition.height)
    }
}
