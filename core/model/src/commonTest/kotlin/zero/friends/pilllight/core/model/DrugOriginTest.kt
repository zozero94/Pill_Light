package zero.friends.pilllight.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DrugOriginTest {

    @Test
    fun fromItemSeqHandlesBlankWhitespaceCaseAndPrefixes() {
        assertEquals(DrugOrigin.UnverifiedOcr, DrugOrigin.fromItemSeq(ItemSeq("")))
        assertEquals(DrugOrigin.UnverifiedOcr, DrugOrigin.fromItemSeq(ItemSeq("   ")))
        assertEquals(DrugOrigin.UnverifiedOcr, DrugOrigin.fromItemSeq(ItemSeq("ocr_x")))
        assertEquals(DrugOrigin.UnverifiedOcr, DrugOrigin.fromItemSeq(ItemSeq("OCR_X")))
        assertEquals(DrugOrigin.UnverifiedOcr, DrugOrigin.fromItemSeq(ItemSeq(" ocr_y ")))
        assertEquals(DrugOrigin.HealthFunctionalFood, DrugOrigin.fromItemSeq(ItemSeq(" HTFS_123 ")))
        assertEquals(DrugOrigin.HealthFunctionalFood, DrugOrigin.fromItemSeq(ItemSeq("htfs_123")))
        assertEquals(DrugOrigin.MfdsVerified, DrugOrigin.fromItemSeq(ItemSeq("202100001")))
    }

    @Test
    fun drugSummaryVerificationAndSupplementFlagsMatchOrigin() {
        val mfds = DrugSummary(ItemSeq("202100001"), "타이레놀정", efficacyGroup = "해열진통")
        val htfs = DrugSummary(ItemSeq("HTFS_100"), "락토핏", efficacyGroup = "영양제")
        val ocr = DrugSummary(ItemSeq("ocr_abc"), "켈투비정")
        val localSupplement = DrugSummary(ItemSeq("202100010"), "비타민D", efficacyGroup = "영양제")

        assertTrue(mfds.isMfdsVerified)
        assertTrue(mfds.isCatalogVerified)
        assertFalse(mfds.isHealthFunctionalFood)
        assertFalse(mfds.isSupplementCategory)

        assertFalse(htfs.isMfdsVerified)
        assertTrue(htfs.isCatalogVerified)
        assertTrue(htfs.isHealthFunctionalFood)
        assertTrue(htfs.isSupplementCategory)

        assertFalse(ocr.isMfdsVerified)
        assertFalse(ocr.isCatalogVerified)
        assertFalse(ocr.isHealthFunctionalFood)
        assertFalse(ocr.isSupplementCategory)

        assertTrue(localSupplement.isMfdsVerified)
        assertTrue(localSupplement.isSupplementCategory)
    }
}
