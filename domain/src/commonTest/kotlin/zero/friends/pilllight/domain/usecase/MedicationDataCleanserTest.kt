package zero.friends.pilllight.domain.usecase

import zero.friends.pilllight.core.model.DrugSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MedicationDataCleanserTest {

    @Test
    fun needsEfficacyCleansingMatchesOnlyLegacyBroadGroups() {
        val broad = DrugSummary("1", "페니라민정", "C1", "클로르페니라민", "호흡기관용약", "알레르기 완화")
        val broadOther = DrugSummary("2", "소화제", "C2", "성분", "기타의 소화기관용약", "소화")
        val specific = DrugSummary("3", "레보코나진정", "C3", "레보세티리진", "항히스타민제", "알레르기")
        val supplement = DrugSummary("4", "비타민D", "HTFS_1", "비타민D", "영양제", "뼈 건강")

        assertTrue(MedicationDataCleanser.needsEfficacyCleansing(broad))
        assertTrue(MedicationDataCleanser.needsEfficacyCleansing(broadOther))
        assertFalse(MedicationDataCleanser.needsEfficacyCleansing(specific))
        assertFalse(MedicationDataCleanser.needsEfficacyCleansing(supplement))
    }

    @Test
    fun cleanseLocallyClearsBroadEfficacyGroupWithoutTouchingGuidance() {
        val original = DrugSummary(
            itemSeq = "196000011",
            name = "페니라민정",
            ingredientCode = "D000123",
            ingredientName = "클로르페니라민말레산염",
            efficacyGroup = "호흡기관용약",
            oneLineEfficacy = "콧물·재채기 완화(졸음 주의)",
            pillImageUrl = "https://example.com/pill.png",
        )
        val cleansed = MedicationDataCleanser.cleanseLocally(original)

        assertEquals("", cleansed.efficacyGroup)
        assertEquals("콧물·재채기 완화(졸음 주의)", cleansed.oneLineEfficacy)
        assertEquals("https://example.com/pill.png", cleansed.pillImageUrl)
        assertEquals("D000123", cleansed.ingredientCode)
    }

    @Test
    fun mergeRefreshedMetadataUpdatesDurSubclassAndPreservesLocalGuidanceAndImage() {
        val local = DrugSummary(
            itemSeq = "196000011",
            name = "페니라민정",
            ingredientCode = "MFDS_196000011",
            ingredientName = "페니라민",
            efficacyGroup = "",
            oneLineEfficacy = "약봉투 복약안내 문구",
            pillImageUrl = null,
            catalogRevision = null,
        )
        val remote = DrugSummary(
            itemSeq = "196000011",
            name = "페니라민정(클로르페니라민말레산염)",
            ingredientCode = "D000123",
            ingredientName = "클로르페니라민말레산염",
            efficacyGroup = "항히스타민제",
            oneLineEfficacy = "식약처 기본 문구",
            pillImageUrl = "https://example.com/new.png",
            catalogRevision = "20261201",
        )

        val merged = MedicationDataCleanser.mergeRefreshedMetadata(local, remote)

        assertEquals("D000123", merged.ingredientCode)
        assertEquals("클로르페니라민말레산염", merged.ingredientName)
        assertEquals("항히스타민제", merged.efficacyGroup)
        assertEquals("약봉투 복약안내 문구", merged.oneLineEfficacy)
        assertEquals("https://example.com/new.png", merged.pillImageUrl)
        assertEquals("20261201", merged.catalogRevision)
    }
}
