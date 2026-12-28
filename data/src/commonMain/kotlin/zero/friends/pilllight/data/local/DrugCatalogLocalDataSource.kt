package zero.friends.pilllight.data.local

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.IngredientCode
import zero.friends.pilllight.core.model.ItemSeq
import zero.friends.pilllight.data.SeededDrugCatalogRepository
import zero.friends.pilllight.data.source.dao.DurRuleDao
import zero.friends.pilllight.data.source.entity.DurContraindicationRuleEntity

data class NormalizedDurRule(
    val codeA: IngredientCode,
    val codeB: IngredientCode,
    val reason: String,
)

internal fun canonicalPairKey(
    rawA: IngredientCode,
    rawB: IngredientCode,
): Pair<IngredientCode, IngredientCode>? {
    val a = rawA.value.trim()
    val b = rawB.value.trim()
    if (a.isEmpty() || b.isEmpty() || a == b) return null
    return if (a <= b) {
        IngredientCode(a) to IngredientCode(b)
    } else {
        IngredientCode(b) to IngredientCode(a)
    }
}

internal fun normalizeContraindicationRules(
    pairs: Set<Pair<IngredientCode, IngredientCode>>,
    reasons: Map<Pair<IngredientCode, IngredientCode>, String>,
): List<NormalizedDurRule> {
    val merged = LinkedHashMap<Pair<IngredientCode, IngredientCode>, String>()

    for ((rawA, rawB) in pairs) {
        val key = canonicalPairKey(rawA, rawB) ?: continue
        merged.putIfAbsent(key, "")
    }
    for ((rawPair, rawReason) in reasons) {
        val key = canonicalPairKey(rawPair.first, rawPair.second) ?: continue
        val cleanReason = rawReason.trim()
        val existing = merged[key]
        if (existing == null || (cleanReason.isNotEmpty() && existing != cleanReason)) {
            merged[key] = if (cleanReason.isNotEmpty()) cleanReason else existing.orEmpty()
        }
    }

    return merged.entries.map { (key, reason) ->
        NormalizedDurRule(
            codeA = key.first,
            codeB = key.second,
            reason = reason,
        )
    }
}

interface DrugCatalogLocalDataSource {
    suspend fun getSeededAndCachedDrugs(): List<DrugSummary>
    suspend fun cacheSearchedDrugs(drugs: List<DrugSummary>)
    suspend fun getCachedEnrichedDrug(itemSeq: ItemSeq): DrugSummary?
    suspend fun cacheEnrichedDrug(requestedItemSeq: ItemSeq, enrichedDrug: DrugSummary)
    suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>>
    suspend fun getContraindicationReasons(): Map<Pair<IngredientCode, IngredientCode>, String>
    suspend fun saveContraindicationRules(
        pairs: Set<Pair<IngredientCode, IngredientCode>>,
        reasons: Map<Pair<IngredientCode, IngredientCode>, String> = emptyMap(),
    )
}

class InMemoryDrugCatalogLocalDataSource(
    private val seeded: SeededDrugCatalogRepository = SeededDrugCatalogRepository(),
) : DrugCatalogLocalDataSource {
    private val mutex = Mutex()
    private val dynamicDrugs = LinkedHashMap<ItemSeq, DrugSummary>()
    private val enrichedByItemSeq = LinkedHashMap<ItemSeq, DrugSummary>()
    private val durPairs = LinkedHashSet<Pair<IngredientCode, IngredientCode>>()
    private val durReasons = LinkedHashMap<Pair<IngredientCode, IngredientCode>, String>()

    override suspend fun getSeededAndCachedDrugs(): List<DrugSummary> {
        val base = seeded.getAllDrugs()
        return mutex.withLock {
            if (dynamicDrugs.isEmpty()) return@withLock base
            val merged = LinkedHashMap<ItemSeq, DrugSummary>(base.size + dynamicDrugs.size)
            base.forEach { merged[it.itemSeq] = it }
            dynamicDrugs.values.forEach { merged[it.itemSeq] = it }
            merged.values.toList()
        }
    }

    override suspend fun cacheSearchedDrugs(drugs: List<DrugSummary>) {
        if (drugs.isEmpty()) return
        mutex.withLock {
            putWithLimit(dynamicDrugs, drugs.associateBy { it.itemSeq }, MAX_DYNAMIC_DRUGS_CACHE)
        }
    }

    override suspend fun getCachedEnrichedDrug(itemSeq: ItemSeq): DrugSummary? =
        mutex.withLock { enrichedByItemSeq[itemSeq] }

    override suspend fun cacheEnrichedDrug(requestedItemSeq: ItemSeq, enrichedDrug: DrugSummary) {
        mutex.withLock {
            putWithLimit(
                enrichedByItemSeq,
                mapOf(requestedItemSeq to enrichedDrug, enrichedDrug.itemSeq to enrichedDrug),
                MAX_ENRICHED_CACHE,
            )
        }
    }

    override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> {
        val base = seeded.getContraindicationPairs()
        return mutex.withLock {
            if (durPairs.isEmpty()) base else base + durPairs
        }
    }

    override suspend fun getContraindicationReasons(): Map<Pair<IngredientCode, IngredientCode>, String> =
        mutex.withLock { durReasons.toMap() }

    override suspend fun saveContraindicationRules(
        pairs: Set<Pair<IngredientCode, IngredientCode>>,
        reasons: Map<Pair<IngredientCode, IngredientCode>, String>,
    ) {
        val normalized = normalizeContraindicationRules(pairs, reasons)
        if (normalized.isEmpty()) return
        mutex.withLock {
            for (rule in normalized) {
                val key = rule.codeA to rule.codeB
                durPairs.add(key)
                if (rule.reason.isNotEmpty()) {
                    durReasons[key] = rule.reason
                }
            }
        }
    }
}

class RoomDrugCatalogLocalDataSource(
    private val durRuleDao: DurRuleDao,
    private val seeded: SeededDrugCatalogRepository = SeededDrugCatalogRepository(),
) : DrugCatalogLocalDataSource {
    private val mutex = Mutex()
    private val dynamicDrugs = LinkedHashMap<ItemSeq, DrugSummary>()
    private val enrichedByItemSeq = LinkedHashMap<ItemSeq, DrugSummary>()
    private val persistedPairs = LinkedHashSet<Pair<IngredientCode, IngredientCode>>()
    private val persistedReasons = LinkedHashMap<Pair<IngredientCode, IngredientCode>, String>()
    private var hydrated = false

    private suspend fun ensureHydratedLocked() {
        if (hydrated) return
        val entities = try {
            durRuleDao.getAll()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            return
        }
        for (entity in entities) {
            val key = canonicalPairKey(IngredientCode(entity.codeA), IngredientCode(entity.codeB)) ?: continue
            persistedPairs.add(key)
            val cleanReason = entity.reason.trim()
            if (cleanReason.isNotEmpty() && persistedReasons[key].isNullOrEmpty()) {
                persistedReasons[key] = cleanReason
            }
        }
        hydrated = true
    }

    override suspend fun getSeededAndCachedDrugs(): List<DrugSummary> {
        val base = seeded.getAllDrugs()
        return mutex.withLock {
            if (dynamicDrugs.isEmpty()) return@withLock base
            val merged = LinkedHashMap<ItemSeq, DrugSummary>(base.size + dynamicDrugs.size)
            base.forEach { merged[it.itemSeq] = it }
            dynamicDrugs.values.forEach { merged[it.itemSeq] = it }
            merged.values.toList()
        }
    }

    override suspend fun cacheSearchedDrugs(drugs: List<DrugSummary>) {
        if (drugs.isEmpty()) return
        mutex.withLock {
            putWithLimit(dynamicDrugs, drugs.associateBy { it.itemSeq }, MAX_DYNAMIC_DRUGS_CACHE)
        }
    }

    override suspend fun getCachedEnrichedDrug(itemSeq: ItemSeq): DrugSummary? =
        mutex.withLock { enrichedByItemSeq[itemSeq] }

    override suspend fun cacheEnrichedDrug(requestedItemSeq: ItemSeq, enrichedDrug: DrugSummary) {
        mutex.withLock {
            putWithLimit(
                enrichedByItemSeq,
                mapOf(requestedItemSeq to enrichedDrug, enrichedDrug.itemSeq to enrichedDrug),
                MAX_ENRICHED_CACHE,
            )
        }
    }

    override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> {
        val base = seeded.getContraindicationPairs()
        return mutex.withLock {
            ensureHydratedLocked()
            if (persistedPairs.isEmpty()) base else base + persistedPairs
        }
    }

    override suspend fun getContraindicationReasons(): Map<Pair<IngredientCode, IngredientCode>, String> =
        mutex.withLock {
            ensureHydratedLocked()
            persistedReasons.toMap()
        }

    override suspend fun saveContraindicationRules(
        pairs: Set<Pair<IngredientCode, IngredientCode>>,
        reasons: Map<Pair<IngredientCode, IngredientCode>, String>,
    ) {
        val normalized = normalizeContraindicationRules(pairs, reasons)
        if (normalized.isEmpty()) return
        val entities = normalized.map { rule ->
            DurContraindicationRuleEntity(
                codeA = rule.codeA.value,
                codeB = rule.codeB.value,
                reason = rule.reason,
            )
        }
        try {
            durRuleDao.upsertAll(entities)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Keep session mirror updated so live DUR checks still succeed even if persistence fails.
        }
        mutex.withLock {
            for (rule in normalized) {
                val key = rule.codeA to rule.codeB
                persistedPairs.add(key)
                if (rule.reason.isNotEmpty()) {
                    persistedReasons[key] = rule.reason
                }
            }
        }
    }
}

private fun <K, V> putWithLimit(
    target: LinkedHashMap<K, V>,
    entries: Map<K, V>,
    maxSize: Int,
) {
    entries.forEach { (key, value) ->
        target.remove(key)
        target[key] = value
    }
    val iterator = target.entries.iterator()
    while (target.size > maxSize && iterator.hasNext()) {
        iterator.next()
        iterator.remove()
    }
}

private const val MAX_DYNAMIC_DRUGS_CACHE = 200
private const val MAX_ENRICHED_CACHE = 100
