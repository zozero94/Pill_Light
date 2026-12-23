package zero.friends.drugblinker.domain.usecase

import kotlinx.coroutines.test.runTest
import zero.friends.drugblinker.core.model.DrugSummary
import zero.friends.drugblinker.domain.repository.DrugCatalogRepository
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
                DrugSummary("1", "어린이타이레놀현탁액", "A", "아세트아미노펜", "해열진통", "어린이 해열"),
                DrugSummary("2", "타이레놀정 500mg", "A", "아세트아미노펜", "해열진통", "두통 완화"),
                DrugSummary("3", "아목시실린캡슐", "B", "아목시실린", "항생제", "염증 완화"),
            )

            override suspend fun getContraindicationPairs() = emptySet<Pair<String, String>>()
        }
        val useCase = SearchDrugsByChoseongUseCase(repo)

        val results = useCase("ㅌㅇㄹㄴ")
        assertEquals(listOf("타이레놀정 500mg", "어린이타이레놀현탁액"), results.map { it.name })
    }
}
