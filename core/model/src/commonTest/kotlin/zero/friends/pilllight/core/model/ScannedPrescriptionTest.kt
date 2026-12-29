package zero.friends.pilllight.core.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ScannedPrescriptionTest {
    private val oralA = DrugSummary(ItemSeq("1"), "푸루나졸캡슐50밀리그램", IngredientCode("A"), "플루코나졸")
    private val oralB = DrugSummary(ItemSeq("2"), "플라빅스정75밀리그램", IngredientCode("B"), "클로피도그렐")
    private val oralC = DrugSummary(ItemSeq("3"), "펠루비서방정", IngredientCode("C"), "펠루비프로펜")
    private val eyeDrop = DrugSummary(ItemSeq("4"), "뉴히알유니점안액0.15%", IngredientCode("D"), "히알루론산")
    private val ocrUnknown = DrugSummary(ItemSeq("ocr_1"), "켈투비정", IngredientCode("OCR_1"))

    @Test
    fun normalizedOrNullValidatesBoundsAndReusesValidInstance() {
        val valid = ScannedDrugDosage(ItemSeq("1"), dailyCount = 2, totalDays = 14)
        assertSame(valid, valid.normalizedOrNull())

        assertNull(ScannedDrugDosage(ItemSeq("   "), dailyCount = 1, totalDays = 3).normalizedOrNull())
        assertNull(ScannedDrugDosage(ItemSeq("1"), dailyCount = 0, totalDays = 366).normalizedOrNull())
        assertEquals(
            ScannedDrugDosage(ItemSeq("1"), dailyCount = null, totalDays = 14),
            ScannedDrugDosage(ItemSeq("1"), dailyCount = 7, totalDays = 14).normalizedOrNull(),
        )
        assertEquals(
            ScannedDrugDosage(ItemSeq("1"), dailyCount = 2, totalDays = null),
            ScannedDrugDosage(ItemSeq("1"), dailyCount = 2, totalDays = 0).normalizedOrNull(),
        )
    }

    @Test
    fun representativeScheduleHandlesPartialNullAndPreservesHeaderFallback() {
        val partialRx = ScannedPrescription(
            drugs = listOf(oralA, oralB),
            dailyCount = 3,
            totalDays = 5,
            drugDosages = listOf(
                ScannedDrugDosage(ItemSeq("1"), dailyCount = 2, totalDays = null),
                ScannedDrugDosage(ItemSeq("2"), dailyCount = null, totalDays = 14),
            ),
        )
        assertEquals(2 to 14, partialRx.representativeScheduleFor())

        // Unlabelled oral drugs outnumbering a single labeled eye drop keep header fallback
        val sparseEyeDropRx = ScannedPrescription(
            drugs = listOf(oralA, oralB, oralC, eyeDrop),
            dailyCount = 3,
            totalDays = 5,
            drugDosages = listOf(
                ScannedDrugDosage(ItemSeq("4"), dailyCount = 2, totalDays = 30),
            ),
        )
        assertEquals(3 to 5, sparseEyeDropRx.representativeScheduleFor())
        assertTrue(sparseEyeDropRx.hasMixedDrugDosages())

        // Longest oral duration beats mode (1x/15d x2); removing 30d selects next longest oral (2x/20d)
        val a1 = DrugSummary(ItemSeq("a1"), "약A1정")
        val a2 = DrugSummary(ItemSeq("a2"), "약A2정")
        val b = DrugSummary(ItemSeq("b"), "약B정")
        val c = DrugSummary(ItemSeq("c"), "약C정")
        val longestOralRx = ScannedPrescription(
            drugs = listOf(a1, a2, b, c),
            dailyCount = 2,
            totalDays = 30,
            headerDailyCount = 1,
            headerTotalDays = 5,
            drugDosages = listOf(
                ScannedDrugDosage(ItemSeq("a1"), dailyCount = 1, totalDays = 15),
                ScannedDrugDosage(ItemSeq("a2"), dailyCount = 1, totalDays = 15),
                ScannedDrugDosage(ItemSeq("b"), dailyCount = 2, totalDays = 20),
                ScannedDrugDosage(ItemSeq("c"), dailyCount = 2, totalDays = 30),
            ),
        )
        assertEquals(2 to 30, longestOralRx.representativeScheduleFor())
        val afterRemovingC = longestOralRx.withUpdatedDrugs(listOf(a1, a2, b))
        assertEquals(2, afterRemovingC.dailyCount)
        assertEquals(20, afterRemovingC.totalDays)
        // Removing all drugs with explicit dosages falls back to original header schedule
        val fallbackOnly = longestOralRx.withUpdatedDrugs(listOf(ocrUnknown))
        assertEquals(1, fallbackOnly.dailyCount)
        assertEquals(5, fallbackOnly.totalDays)

        // Oral cold medicine (3x/3d) beats longer eye drop (2x/30d); equal days picks higher daily count
        val oralVsEyeDropRx = ScannedPrescription(
            drugs = listOf(oralA, oralB, eyeDrop),
            dailyCount = 3,
            totalDays = 3,
            headerDailyCount = 2,
            headerTotalDays = 30,
            drugDosages = listOf(
                ScannedDrugDosage(ItemSeq("1"), dailyCount = 1, totalDays = 3),
                ScannedDrugDosage(ItemSeq("2"), dailyCount = 3, totalDays = 3),
                ScannedDrugDosage(ItemSeq("4"), dailyCount = 2, totalDays = 30),
            ),
        )
        assertEquals(3 to 3, oralVsEyeDropRx.representativeScheduleFor())
    }

    @Test
    fun replaceWithExistingDrugPreservesExistingVerifiedDrugDosage() {
        val rx = ScannedPrescription(
            drugs = listOf(ocrUnknown, oralB),
            dailyCount = 1,
            totalDays = 90,
            drugDosages = listOf(
                ScannedDrugDosage(ItemSeq("ocr_1"), dailyCount = 1, totalDays = 12),
                ScannedDrugDosage(ItemSeq("2"), dailyCount = 1, totalDays = 90),
            ),
        )
        val merged = rx.withUpdatedDrugs(
            updatedDrugs = listOf(oralB),
            replacedSeqPair = ItemSeq("ocr_1") to ItemSeq("2"),
        )
        assertEquals(listOf(ScannedDrugDosage(ItemSeq("2"), dailyCount = 1, totalDays = 90)), merged.drugDosages)
        assertEquals(1, merged.dailyCount)
        assertEquals(90, merged.totalDays)
    }

    @Test
    fun hasMixedDrugDosagesDeduplicatesSeqAndIgnoresUniformPartialOcr() {
        val duplicateSeqRx = ScannedPrescription(
            drugs = listOf(oralA, oralB),
            dailyCount = 1,
            totalDays = 30,
            drugDosages = listOf(
                ScannedDrugDosage(ItemSeq("1"), dailyCount = 1, totalDays = 30),
                ScannedDrugDosage(ItemSeq("1"), dailyCount = 2, totalDays = 20),
            ),
        )
        assertFalse(duplicateSeqRx.hasMixedDrugDosages())

        val uniformPartialRx = ScannedPrescription(
            drugs = listOf(oralA, oralB),
            dailyCount = 1,
            totalDays = 30,
            drugDosages = listOf(
                ScannedDrugDosage(ItemSeq("1"), dailyCount = 1, totalDays = 30),
            ),
        )
        assertFalse(uniformPartialRx.hasMixedDrugDosages())
    }

    @Test
    fun capturedBagImageSupportsContentEqualityAndSurvivesWithUpdatedDrugs() {
        val imgA = CapturedBagImage(byteArrayOf(1, 2, 3))
        val imgB = CapturedBagImage(byteArrayOf(1, 2, 3))
        val imgC = CapturedBagImage(byteArrayOf(1, 2, 4))

        assertEquals(imgA, imgB)
        assertEquals(imgA.hashCode(), imgB.hashCode())
        assertFalse(imgA == imgC)
        assertEquals("CapturedBagImage(size=3)", imgA.toString())

        val rx = ScannedPrescription(
            drugs = listOf(oralA, oralB),
            dailyCount = 2,
            totalDays = 7,
            capturedBagImage = imgA,
        )
        val updated = rx.withUpdatedDrugs(listOf(oralA))
        assertEquals(imgB, updated.capturedBagImage)

        val encoded = Json.encodeToString(rx)
        assertFalse(encoded.contains("capturedBagImage"))
        val decoded = Json.decodeFromString<ScannedPrescription>(encoded)
        assertNull(decoded.capturedBagImage)
    }
}
