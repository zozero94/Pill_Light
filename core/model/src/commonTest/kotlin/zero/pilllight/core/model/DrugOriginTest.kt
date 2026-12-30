package zero.pilllight.core.model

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
        assertEquals(DrugOrigin.ManualCustom, DrugOrigin.fromItemSeq(ItemSeq("manual_abc")))
        assertEquals(DrugOrigin.ManualCustom, DrugOrigin.fromItemSeq(ItemSeq(" MANUAL_XYZ ")))
        assertEquals(DrugOrigin.ManualCustom, DrugOrigin.fromItemSeq(ItemSeq("manual_")))
        assertEquals(DrugOrigin.MfdsVerified, DrugOrigin.fromItemSeq(ItemSeq("manual")))
        assertEquals(DrugOrigin.MfdsVerified, DrugOrigin.fromItemSeq(ItemSeq("202100001")))
    }

    @Test
    fun drugSummaryVerificationAndSupplementFlagsMatchOrigin() {
        val mfds = DrugSummary(ItemSeq("202100001"), "타이레놀정", efficacyGroup = "해열진통")
        val htfs = DrugSummary(ItemSeq("HTFS_100"), "락토핏", efficacyGroup = "영양제")
        val ocr = DrugSummary(ItemSeq("ocr_abc"), "켈투비정")
        val manual = DrugSummary.manualCustom(name = "  해외 직구 비타민  ", token = "123")
        val localSupplement = DrugSummary(ItemSeq("202100010"), "비타민D", efficacyGroup = "영양제")

        assertTrue(mfds.isMfdsVerified)
        assertTrue(mfds.isCatalogVerified)
        assertFalse(mfds.isHealthFunctionalFood)
        assertFalse(mfds.isManualCustom)
        assertFalse(mfds.isUnverifiedOcr)
        assertFalse(mfds.isSupplementCategory)

        assertFalse(htfs.isMfdsVerified)
        assertTrue(htfs.isCatalogVerified)
        assertTrue(htfs.isHealthFunctionalFood)
        assertFalse(htfs.isManualCustom)
        assertFalse(htfs.isUnverifiedOcr)
        assertTrue(htfs.isSupplementCategory)

        assertFalse(ocr.isMfdsVerified)
        assertFalse(ocr.isCatalogVerified)
        assertFalse(ocr.isHealthFunctionalFood)
        assertFalse(ocr.isManualCustom)
        assertTrue(ocr.isUnverifiedOcr)
        assertFalse(ocr.isSupplementCategory)

        assertEquals(ItemSeq("manual_123"), manual.itemSeq)
        assertEquals("해외 직구 비타민", manual.name)
        assertEquals("직접 입력", manual.drugClass)
        assertFalse(manual.isMfdsVerified)
        assertFalse(manual.isCatalogVerified)
        assertFalse(manual.isHealthFunctionalFood)
        assertTrue(manual.isManualCustom)
        assertFalse(manual.isUnverifiedOcr)
        assertFalse(manual.isSupplementCategory)

        assertTrue(localSupplement.isMfdsVerified)
        assertFalse(localSupplement.isManualCustom)
        assertFalse(localSupplement.isUnverifiedOcr)
        assertTrue(localSupplement.isSupplementCategory)
    }
}
