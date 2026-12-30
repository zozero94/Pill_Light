package zero.pilllight.domain.usecase

import kotlinx.coroutines.test.runTest
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.domain.repository.DrugCatalogRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChoseongMatcherTest {

    @Test
    fun extractsKoreanChoseongAccurately() {
        assertEquals("ㅌㅇㄹㄴㅈ 500mg", ChoseongMatcher.extractChoseong("타이레놀정 500mg"))
        assertEquals("ㅇㅁㄱ3", ChoseongMatcher.extractChoseong("오메가3"))
    }

    @Test
    fun matchesPureChoseongAndMixedSyllablesIgnoringSpaces() {
        assertTrue(ChoseongMatcher.matches("타이레놀정 500mg", "ㅌㅇㄹㄴ"))
        assertTrue(ChoseongMatcher.matches("타이레놀정 500mg", "ㅌㅇ레놀"))
        assertTrue(ChoseongMatcher.matches("타이레놀 8시간 이알 서방정", "ㅌㅇㄹㄴ8"))
        assertFalse(ChoseongMatcher.matches("아목시실린캡슐 500mg", "ㅌㅇㄹㄴ"))
    }

    @Test
    fun ranksPrefixMatchesAheadOfSubstringMatches() = runTest {
        val repo = object : DrugCatalogRepository {
            override suspend fun getAllDrugs() = listOf(
                DrugSummary(ItemSeq("1"), "어린이타이레놀현탁액", IngredientCode("A"), "아세트아미노펜", "해열진통", "어린이 해열"),
                DrugSummary(ItemSeq("2"), "타이레놀정 500mg", IngredientCode("A"), "아세트아미노펜", "해열진통", "두통 완화"),
                DrugSummary(ItemSeq("3"), "아목시실린캡슐", IngredientCode("B"), "아목시실린", "항생제", "염증 완화"),
            )

            override suspend fun getContraindicationPairs() = emptySet<Pair<IngredientCode, IngredientCode>>()
        }
        val useCase = SearchDrugsByChoseongUseCase(repo)

        val results = useCase("ㅌㅇㄹㄴ")
        assertEquals(listOf("타이레놀정 500mg", "어린이타이레놀현탁액"), results.map { it.name })
    }

    @Test
    fun validatesManualDrugNamesAndRejectsJamoSymbolsOrShortInputs() {
        assertTrue(ChoseongMatcher.isChoseongOnly("ㅌㅇㄹㄴ"))
        assertTrue(ChoseongMatcher.isChoseongOnly("ㅌ ㅇ"))
        assertFalse(ChoseongMatcher.isChoseongOnly("ㅌㅇ레놀"))
        assertFalse(ChoseongMatcher.isChoseongOnly("ㅏㅏ"))

        assertEquals("커스텀 감기약", ChoseongMatcher.normalizeManualDrugName("  커스텀   감기약  "))
        assertTrue(ChoseongMatcher.containsIncompleteHangulJamo("ㅌㅇ레놀"))
        assertTrue(ChoseongMatcher.containsIncompleteHangulJamo("ㅏㅏ"))
        assertFalse(ChoseongMatcher.containsIncompleteHangulJamo("비타민D"))
        assertFalse(ChoseongMatcher.containsIncompleteHangulJamo("--"))
        assertTrue(ChoseongMatcher.isValidManualDrugName("비타민D"))
        assertTrue(ChoseongMatcher.isValidManualDrugName("타이레놀 500mg"))
        assertFalse(ChoseongMatcher.isValidManualDrugName("가"))
        assertFalse(ChoseongMatcher.isValidManualDrugName("   "))
        assertFalse(ChoseongMatcher.isValidManualDrugName("ㅌㅇㄹㄴ"))
        assertFalse(ChoseongMatcher.isValidManualDrugName("ㅌㅇ레놀"))
        assertFalse(ChoseongMatcher.isValidManualDrugName("ㅏㅏ"))
        assertFalse(ChoseongMatcher.isValidManualDrugName("--"))
        assertFalse(ChoseongMatcher.isValidManualDrugName("..."))
    }
}
