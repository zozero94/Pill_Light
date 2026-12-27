package zero.friends.pilllight.core.model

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

        // Removing repeated drug keeps original header fallback (2x, 30d) instead of overwriting with prior mode (1x, 15d)
        val a1 = DrugSummary(ItemSeq("a1"), "약A1정")
        val a2 = DrugSummary(ItemSeq("a2"), "약A2정")
        val b = DrugSummary(ItemSeq("b"), "약B정")
        val c = DrugSummary(ItemSeq("c"), "약C정")
        val headerFallbackRx = ScannedPrescription(
            drugs = listOf(a1, a2, b, c),
            dailyCount = 1,
            totalDays = 15,
            headerDailyCount = 2,
            headerTotalDays = 30,
            drugDosages = listOf(
                ScannedDrugDosage(ItemSeq("a1"), dailyCount = 1, totalDays = 15),
                ScannedDrugDosage(ItemSeq("a2"), dailyCount = 1, totalDays = 15),
                ScannedDrugDosage(ItemSeq("b"), dailyCount = 2, totalDays = 20),
                ScannedDrugDosage(ItemSeq("c"), dailyCount = 2, totalDays = 30),
            ),
        )
        val afterRemovingA1 = headerFallbackRx.withUpdatedDrugs(listOf(a2, b, c))
        assertEquals(2, afterRemovingA1.dailyCount)
        assertEquals(30, afterRemovingA1.totalDays)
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
}
