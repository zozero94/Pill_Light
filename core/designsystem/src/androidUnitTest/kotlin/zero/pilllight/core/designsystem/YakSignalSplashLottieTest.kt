package zero.pilllight.core.designsystem

import io.github.alexzhirkevich.compottie.LottieComposition
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class YakSignalSplashLottieTest {

    @Test
    fun yakSignalSplashJsonParsesCleanlyWithCompottie() {
        val candidates = listOf(
            File("src/commonMain/composeResources/files/yak_signal_splash.json"),
            File("core/designsystem/src/commonMain/composeResources/files/yak_signal_splash.json"),
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate yak_signal_splash.json from ${File(".").absolutePath}")

        val raw = file.readText()
        val composition = LottieComposition.parse(raw)
        assertTrue(composition.durationFrames > 0f, "Expected positive durationFrames")
        assertEquals(0f, composition.startFrame)
        assertEquals(132f, composition.endFrame)
        assertEquals(500f, composition.width)
        assertEquals(500f, composition.height)

        listOf("UpperSpecular", "UpperSpecularCrisp", "BottomRim", "FullGlassSheen").forEach { removed ->
            assertTrue("\"$removed\"" !in raw, "Expected $removed to be removed")
        }
        listOf("CenterSeamGlow", "OuterGlassRim", "RedSpec", "YellowSpec", "GreenSpec").forEach { kept ->
            assertTrue("\"$kept\"" in raw, "Expected $kept to remain")
        }
    }
}
