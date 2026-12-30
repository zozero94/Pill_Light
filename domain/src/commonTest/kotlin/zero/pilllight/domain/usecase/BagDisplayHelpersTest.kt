package zero.pilllight.domain.usecase

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.DosageSchedule
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.PrescriptionId

class BagDisplayHelpersTest {

    @Test
    fun isDuplicateDrugFieldsMatchesItemSeqAndNormalizedName() {
        val existing = listOf("100" to "Tylenol 500mg", "" to "CustomAlpha")

        assertTrue(isDuplicateDrugFields(existing, candidateItemSeq = " 100 ", candidateName = "다른이름"))
        assertTrue(isDuplicateDrugFields(existing, candidateItemSeq = "999", candidateName = "  tylenol 500mg "))
        assertTrue(isDuplicateDrugFields(existing, candidateItemSeq = "999", candidateName = "tylenol   500mg"))
        assertTrue(isDuplicateDrugFields(existing, candidateItemSeq = "", candidateName = "customalpha"))
        assertFalse(isDuplicateDrugFields(existing, candidateItemSeq = "", candidateName = "CustomBeta"))

        val refs = listOf(
            zero.pilllight.core.model.BagDrugRef(ItemSeq("100"), "Tylenol 500mg"),
            zero.pilllight.core.model.BagDrugRef(ItemSeq(""), "CustomAlpha"),
        )
        assertTrue(isDuplicateDrugFields(refs, candidateItemSeq = ItemSeq(" 100 "), candidateName = "다른이름"))
        assertTrue(isDuplicateDrugFields(refs, candidateItemSeq = ItemSeq("999"), candidateName = "  tylenol   500mg "))
        assertFalse(isDuplicateDrugFields(refs, candidateItemSeq = ItemSeq(""), candidateName = "CustomBeta"))
    }

    @Test
    fun formatCombinedBagTitleHandlesSinglePairDeduplicatedThreePlusAndBlankFallback() {
        fun med(rxId: String, name: String, bagTitle: String = "", efficacyGroup: String = ""): ActiveMedication =
            ActiveMedication(
                id = MedicationId("m-$rxId-$name"),
                prescriptionId = PrescriptionId(rxId),
                drug = DrugSummary(ItemSeq(rxId), name, efficacyGroup = efficacyGroup),
                schedule = DosageSchedule.Scheduled(1, 1, 1, EpochMinute(100)),
                bagTitle = bagTitle,
            )

        val medsByRx = mapOf(
            PrescriptionId("r1") to listOf(med("r1", "약1", bagTitle = "이비인후과")),
            PrescriptionId("r2") to listOf(med("r2", "오메가3", efficacyGroup = "영양제")),
            PrescriptionId("r3") to listOf(med("r3", "약3", bagTitle = "이비인후과")),
            PrescriptionId("r4") to listOf(med("r4", "약4", bagTitle = "피부과")),
            PrescriptionId("r5") to listOf(med("r5", "   ")),
        )

        assertEquals("이비인후과", formatCombinedBagTitle(listOf(PrescriptionId("r1")), medsByRx))
        assertEquals("이비인후과 + 매일 영양제", formatCombinedBagTitle(listOf(PrescriptionId("r1"), PrescriptionId("r2")), medsByRx))
        assertEquals("이비인후과", formatCombinedBagTitle(listOf(PrescriptionId("r1"), PrescriptionId("r3")), medsByRx))
        assertEquals(
            "이비인후과 외 2개 약봉투",
            formatCombinedBagTitle(listOf(PrescriptionId("r1"), PrescriptionId("r2"), PrescriptionId("r4")), medsByRx),
        )
        assertEquals("처방 약봉투", formatCombinedBagTitle(listOf(PrescriptionId("r5")), medsByRx))
        assertEquals("기본 제목", formatCombinedBagTitle(emptyList(), medsByRx, fallbackTitle = "기본 제목"))
    }
}
