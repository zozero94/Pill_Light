package zero.pilllight.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.data.local.InMemoryDrugCatalogLocalDataSource
import zero.pilllight.data.local.RoomDrugCatalogLocalDataSource
import zero.pilllight.data.remote.DrugCatalogRemoteDataSource
import zero.pilllight.data.remote.RemoteContraindicationRule
import zero.pilllight.data.remote.RemoteDrugEnrichResult
import zero.pilllight.data.source.dao.DurRuleDao
import zero.pilllight.data.source.entity.DurContraindicationRuleEntity

private class FakeDurRuleDao : DurRuleDao {
    val rows = linkedMapOf<Pair<String, String>, DurContraindicationRuleEntity>()
    var replaceCalls = 0

    override suspend fun getAll(limit: Int): List<DurContraindicationRuleEntity> =
        rows.values.take(limit)

    override suspend fun upsertRule(codeA: String, codeB: String, reason: String) {
        val key = codeA to codeB
        val existing = rows[key]
        rows[key] = DurContraindicationRuleEntity(
            codeA = codeA,
            codeB = codeB,
            reason = reason.ifEmpty { existing?.reason.orEmpty() },
        )
    }

    override suspend fun deleteAll() {
        rows.clear()
    }

    override suspend fun deleteRulesForCode(code: String) {
        rows.keys.removeAll { it.first == code || it.second == code }
    }

    override suspend fun pruneToLimit(maxRows: Int) = Unit

    override suspend fun replaceRulesForCodes(
        codes: List<String>,
        rules: List<DurContraindicationRuleEntity>,
    ) {
        replaceCalls += 1
        super.replaceRulesForCodes(codes, rules)
    }
}

class DrugCatalogLocalDataSourceTest {

    @Test
    fun roomReconcileRemovesStaleD000147RulesWhileKeepingValidPairs() = runTest {
        val dao = FakeDurRuleDao()
        dao.rows["D000139" to "D000147"] = DurContraindicationRuleEntity("D000139", "D000147", "세로토닌 오탐")
        dao.rows["D000297" to "D000373"] = DurContraindicationRuleEntity("D000297", "D000373", "QTc 연장")
        val ds = RoomDrugCatalogLocalDataSource(durRuleDao = dao, seededPairs = emptySet())

        // Server now returns 0 rules for D000147 -> local stale rule must be purged!
        ds.reconcileContraindicationRulesForCodes(
            queriedCodes = setOf(IngredientCode("D000147")),
            pairs = emptySet(),
            reasons = emptyMap(),
        )

        val pairs = ds.getContraindicationPairs()
        assertFalse((IngredientCode("D000139") to IngredientCode("D000147")) in pairs)
        assertTrue((IngredientCode("D000297") to IngredientCode("D000373")) in pairs)
        assertEquals(1, dao.replaceCalls)
        assertEquals(1, dao.rows.size)
    }

    @Test
    fun enrichPreservesMetadataAndSkipsCacheOnUnresolvedMfdsFallbackAndReconcilesOnVerifiedEmpty() = runTest {
        val local = InMemoryDrugCatalogLocalDataSource(seededPairs = emptySet(), seededDrugs = emptyList())
        local.saveContraindicationRules(
            pairs = setOf(IngredientCode("D000139") to IngredientCode("D000147")),
            reasons = mapOf((IngredientCode("D000139") to IngredientCode("D000147")) to "구 오탐"),
        )
        var nextRemoteResult = RemoteDrugEnrichResult(
            drug = DrugSummary(
                itemSeq = ItemSeq("198500032"),
                name = "휴텍스이부프로펜정",
                ingredientCode = IngredientCode("MFDS_198500032"),
                ingredientName = "",
                efficacyGroup = "",
                drugClass = "",
                oneLineEfficacy = "처방약 (약봉투 복약안내 확인)",
                pillImageUrl = null,
            ),
            contraindicationRules = emptyList(),
        )
        val remote = object : DrugCatalogRemoteDataSource {
            override suspend fun searchDrugs(query: String): List<DrugSummary> = emptyList()
            override suspend fun enrichDrug(itemSeq: ItemSeq, name: String): RemoteDrugEnrichResult? = nextRemoteResult
        }
        val repo = HybridDrugCatalogRepository(localDataSource = local, remoteDataSource = remote)

        val original = DrugSummary(
            itemSeq = ItemSeq("198500032"),
            name = "휴텍스이부프로펜정",
            ingredientCode = IngredientCode("MFDS_198500032"),
            ingredientName = "이부프로펜",
            efficacyGroup = "비스테로이드성 소염제",
            drugClass = "소염진통제",
            oneLineEfficacy = "통증 완화",
            pillImageUrl = "https://example.com/pill.jpg",
        )
        val unresolved = repo.enrichDrugForRegistration(original)
        assertEquals("이부프로펜", unresolved.ingredientName)
        assertEquals("통증 완화", unresolved.oneLineEfficacy)
        assertEquals("https://example.com/pill.jpg", unresolved.pillImageUrl)
        assertNull(local.getCachedEnrichedDrug(ItemSeq("198500032")))

        // Verified empty rule response for D000147 must reconcile and drop stale D000139|D000147
        val tylenol = DrugSummary(ItemSeq("202106092"), "타이레놀정500밀리그람", IngredientCode("MFDS_202106092"), "아세트아미노펜")
        nextRemoteResult = RemoteDrugEnrichResult(
            drug = tylenol.copy(ingredientCode = IngredientCode("D000147")),
            contraindicationRules = emptyList<RemoteContraindicationRule>(),
        )
        repo.enrichDrugForRegistration(tylenol)
        assertFalse((IngredientCode("D000139") to IngredientCode("D000147")) in repo.getContraindicationPairs())
    }
}
