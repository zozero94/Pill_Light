package zero.pilllight.core.designsystem

import io.github.alexzhirkevich.compottie.LottieCompositionSpec
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DurRouletteLottieAssetTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun resolveAssetFile(fileName: String): File {
        val local = File("src/commonMain/composeResources/files/$fileName")
        if (local.exists()) return local
        return File("core/designsystem/src/commonMain/composeResources/files/$fileName")
    }

    @Test
    fun allFourRouletteAssetsParseInCompottieAndHaveValidFinalFrameLamps() = runTest {
        val cases = listOf(
            Triple("dur_roulette_loop.json", 36, null),
            Triple("dur_roulette_safe.json", 110, "GreenLampLit"),
            Triple("dur_roulette_warn.json", 110, "YellowLampLit"),
            Triple("dur_roulette_danger.json", 110, "RedLampLit"),
        )

        for ((fileName, expectedOp, expectedLitLayer) in cases) {
            val file = resolveAssetFile(fileName)
            assertTrue(file.exists(), "Asset not found: ${file.path}")
            val raw = file.readText()
            val root = json.parseToJsonElement(raw).jsonObject

            val composition = LottieCompositionSpec.JsonString(raw).load()
            assertTrue(composition.durationFrames > 0f, "$fileName durationFrames must be > 0")

            assertEquals(expectedOp, root["op"]!!.jsonPrimitive.int, fileName)
            val layersByName = root["layers"]!!.jsonArray.associateBy {
                it.jsonObject["nm"]!!.jsonPrimitive.content
            }
            val required = buildList {
                addAll(listOf("TrafficLight", "RedLampLit", "YellowLampLit", "GreenLampLit"))
                if (expectedLitLayer != null) add("ResultHaloRing")
            }
            required.forEach { layerName ->
                assertTrue(layerName in layersByName, "$fileName missing layer $layerName")
            }

            for (layer in layersByName.values) {
                val shapes = layer.jsonObject["shapes"]?.jsonArray.orEmpty()
                for (group in shapes) {
                    for (item in group.jsonObject["it"]?.jsonArray.orEmpty()) {
                        val obj = item.jsonObject
                        if (obj["ty"]?.jsonPrimitive?.content == "gf") {
                            val gradient = obj["g"]!!.jsonObject
                            val stopCount = gradient["p"]!!.jsonPrimitive.int
                            val values = gradient["k"]!!.jsonObject["k"]!!.jsonArray
                            assertEquals(stopCount * 4, values.size, "$fileName invalid gf stops")
                        }
                    }
                }
            }

            if (expectedLitLayer != null) {
                listOf("RedLampLit", "YellowLampLit", "GreenLampLit").forEach { lamp ->
                    val keyframes = layersByName.getValue(lamp).jsonObject["ks"]!!
                        .jsonObject["o"]!!.jsonObject["k"]!!.jsonArray
                    val last = keyframes.last().jsonObject
                    assertEquals(expectedOp, last["t"]!!.jsonPrimitive.int, "$fileName $lamp last t")
                    val expectedOpacity = if (lamp == expectedLitLayer) 100 else 0
                    assertEquals(
                        expectedOpacity,
                        last["s"]!!.jsonArray.first().jsonPrimitive.int,
                        "$fileName $lamp final opacity",
                    )
                }
            }
        }
    }

    @Test
    fun durRouletteLoopSpecKeyMatchesAssetPathAndParsesViaCompottieParse() {
        val raw = resolveAssetFile("dur_roulette_loop.json").readText()
        val parsed = io.github.alexzhirkevich.compottie.LottieComposition.parse(raw)
        assertEquals(DUR_ROULETTE_LOOP_ASSET, DurRouletteLoopSpec.key)
        assertTrue(parsed.durationFrames > 0f)
    }
}
