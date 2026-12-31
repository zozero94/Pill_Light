package zero.pilllight.data.local

import kotlin.concurrent.Volatile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.data.source.dao.DurRuleDao
import zero.pilllight.data.source.entity.DurContraindicationRuleEntity

internal object SeededDrugCatalogData {
    val drugs: List<DrugSummary> = listOf(
        DrugSummary(ItemSeq("202100001"), "타이레놀정 500mg", IngredientCode("INGR_ACET"), "아세트아미노펜", "아닐리드계 해열진통제", "두통·발열 완화", "술 피하기"),
        DrugSummary(ItemSeq("202100002"), "타이레놀8시간이알서방정", IngredientCode("INGR_ACET"), "아세트아미노펜", "아닐리드계 해열진통제", "8시간 지속 통증 완화", "쪼개 먹기 금지", isExtendedRelease = true),
        DrugSummary(ItemSeq("202100003"), "어린이타이레놀현탁액", IngredientCode("INGR_ACET"), "아세트아미노펜", "아닐리드계 해열진통제", "어린이 해열·진통 시럽", "정량 계량"),
        DrugSummary(ItemSeq("202100004"), "록소프로펜나트륨정 60mg", IngredientCode("INGR_LOXO"), "록소프로펜", "비스테로이드성 소염제", "소염·진통 완화", "술 피하기"),
        DrugSummary(ItemSeq("202100005"), "레바미피드정 100mg", IngredientCode("INGR_REBA"), "레바미피드", "위장보호", "위 점막 보호", "식후 30분"),
        DrugSummary(ItemSeq("202100006"), "이부프로펜정 400mg", IngredientCode("INGR_IBUP"), "이부프로펜", "비스테로이드성 소염제", "염증·통증 완화", "식후 복용"),
        DrugSummary(ItemSeq("202100007"), "아스피린프로텍트정 100mg", IngredientCode("INGR_ASPI"), "아스피린", "항혈전", "혈전 생성 예방", "출혈 주의"),
        DrugSummary(ItemSeq("202100008"), "코대원정", IngredientCode("INGR_ACET"), "아세트아미노펜", "감기·진해", "기침·가래·발열 완화", "졸음 주의"),
        DrugSummary(ItemSeq("202100009"), "오메가3", IngredientCode("INGR_OMEGA3"), "오메가3", "영양제", "혈행 개선 보조"),
        DrugSummary(ItemSeq("202100010"), "비타민D", IngredientCode("INGR_VITD"), "비타민D", "영양제", "뼈 건강 보조"),
    )

    val contraindications: Set<Pair<IngredientCode, IngredientCode>> = setOf(
        IngredientCode("INGR_ASPI") to IngredientCode("INGR_IBUP"),
    )
}

data class NormalizedDurRule(
    val codeA: IngredientCode,
    val codeB: IngredientCode,
    val reason: String,
)

private data class DurRuleSnapshot(
    val pairs: Set<Pair<IngredientCode, IngredientCode>>,
    val reasons: Map<Pair<IngredientCode, IngredientCode>, String>,
)

internal fun canonicalPairKey(
    rawA: IngredientCode,
    rawB: IngredientCode,
): Pair<IngredientCode, IngredientCode>? {
    val a = rawA.value.trim().take(MAX_CODE_LENGTH)
    val b = rawB.value.trim().take(MAX_CODE_LENGTH)
    if (a.isEmpty() || b.isEmpty() || a == b) return null
    return if (a <= b) {
        IngredientCode(a) to IngredientCode(b)
    } else {
        IngredientCode(b) to IngredientCode(a)
    }
}

internal fun sanitizeDurReason(rawReason: String): String {
    val trimmed = rawReason.trim().take(MAX_REASON_LENGTH)
    return if (trimmed.isEmpty() || trimmed.contains("함께 복용하면 안 돼요")) "" else trimmed
}

internal fun normalizeContraindicationRules(
    pairs: Set<Pair<IngredientCode, IngredientCode>>,
    reasons: Map<Pair<IngredientCode, IngredientCode>, String>,
): List<NormalizedDurRule> {
    val merged = LinkedHashMap<Pair<IngredientCode, IngredientCode>, String>()

    for ((rawA, rawB) in pairs) {
        val key = canonicalPairKey(rawA, rawB) ?: continue
        if (key !in merged) merged[key] = ""
    }
    for ((rawPair, rawReason) in reasons) {
        val key = canonicalPairKey(rawPair.first, rawPair.second) ?: continue
        val cleanReason = sanitizeDurReason(rawReason)
        if (cleanReason.isNotEmpty()) {
            merged[key] = cleanReason
        } else if (key !in merged) {
            merged[key] = ""
        }
    }

    return merged.entries
        .take(MAX_RULE_BATCH_SIZE)
        .map { (key, reason) ->
            NormalizedDurRule(
                codeA = key.first,
                codeB = key.second,
                reason = reason,
            )
        }
}

private class SessionDrugCatalogCache(
    private val seededDrugs: List<DrugSummary> = SeededDrugCatalogData.drugs,
) {
    private val cacheMutex = Mutex()
    private val dynamicDrugs = LinkedHashMap<ItemSeq, DrugSummary>()
    private val enrichedByItemSeq = LinkedHashMap<ItemSeq, DrugSummary>()

    suspend fun getSeededAndCachedDrugs(): List<DrugSummary> = cacheMutex.withLock {
        if (dynamicDrugs.isEmpty()) return@withLock seededDrugs
        val merged = LinkedHashMap<ItemSeq, DrugSummary>(seededDrugs.size + dynamicDrugs.size)
        seededDrugs.associateByTo(merged, DrugSummary::itemSeq)
        dynamicDrugs.values.associateByTo(merged, DrugSummary::itemSeq)
        merged.values.toList()
    }

    suspend fun cacheSearchedDrugs(drugs: List<DrugSummary>) {
        if (drugs.isEmpty()) return
        cacheMutex.withLock {
            putWithLimit(dynamicDrugs, drugs.associateBy(DrugSummary::itemSeq), MAX_DYNAMIC_DRUGS_CACHE)
        }
    }

    suspend fun getCachedEnrichedDrug(itemSeq: ItemSeq): DrugSummary? =
        cacheMutex.withLock { enrichedByItemSeq[itemSeq] }

    suspend fun cacheEnrichedDrug(requestedItemSeq: ItemSeq, enrichedDrug: DrugSummary) {
        cacheMutex.withLock {
            putWithLimit(
                dynamicDrugs,
                mapOf(enrichedDrug.itemSeq to enrichedDrug),
                MAX_DYNAMIC_DRUGS_CACHE,
            )
            putWithLimit(
                enrichedByItemSeq,
                mapOf(requestedItemSeq to enrichedDrug, enrichedDrug.itemSeq to enrichedDrug),
                MAX_ENRICHED_CACHE,
            )
        }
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
    suspend fun reconcileContraindicationRulesForCodes(
        queriedCodes: Set<IngredientCode>,
        pairs: Set<Pair<IngredientCode, IngredientCode>>,
        reasons: Map<Pair<IngredientCode, IngredientCode>, String> = emptyMap(),
    ) {
        saveContraindicationRules(pairs, reasons)
    }
    suspend fun clearContraindicationRules() = Unit
}

class InMemoryDrugCatalogLocalDataSource(
    private val seededPairs: Set<Pair<IngredientCode, IngredientCode>> = SeededDrugCatalogData.contraindications,
    seededDrugs: List<DrugSummary> = SeededDrugCatalogData.drugs,
) : DrugCatalogLocalDataSource {
    private val sessionCache = SessionDrugCatalogCache(seededDrugs)
    private val durMutex = Mutex()
    private val durPairs = LinkedHashSet<Pair<IngredientCode, IngredientCode>>()
    private val durReasons = LinkedHashMap<Pair<IngredientCode, IngredientCode>, String>()

    @Volatile
    private var snapshot = DurRuleSnapshot(pairs = seededPairs, reasons = emptyMap())

    override suspend fun getSeededAndCachedDrugs(): List<DrugSummary> =
        sessionCache.getSeededAndCachedDrugs()

    override suspend fun cacheSearchedDrugs(drugs: List<DrugSummary>) =
        sessionCache.cacheSearchedDrugs(drugs)

    override suspend fun getCachedEnrichedDrug(itemSeq: ItemSeq): DrugSummary? =
        sessionCache.getCachedEnrichedDrug(itemSeq)

    override suspend fun cacheEnrichedDrug(requestedItemSeq: ItemSeq, enrichedDrug: DrugSummary) =
        sessionCache.cacheEnrichedDrug(requestedItemSeq, enrichedDrug)

    override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> =
        snapshot.pairs

    override suspend fun getContraindicationReasons(): Map<Pair<IngredientCode, IngredientCode>, String> =
        snapshot.reasons

    override suspend fun saveContraindicationRules(
        pairs: Set<Pair<IngredientCode, IngredientCode>>,
        reasons: Map<Pair<IngredientCode, IngredientCode>, String>,
    ) {
        val normalized = normalizeContraindicationRules(pairs, reasons)
        if (normalized.isEmpty()) return
        durMutex.withLock {
            var changed = false
            for (rule in normalized) {
                val key = rule.codeA to rule.codeB
                if (durPairs.add(key)) changed = true
                if (rule.reason.isNotEmpty() && durReasons[key] != rule.reason) {
                    durReasons[key] = rule.reason
                    changed = true
                }
            }
            if (changed) {
                snapshot = DurRuleSnapshot(
                    pairs = seededPairs + durPairs,
                    reasons = durReasons.toMap(),
                )
            }
        }
    }

    override suspend fun reconcileContraindicationRulesForCodes(
        queriedCodes: Set<IngredientCode>,
        pairs: Set<Pair<IngredientCode, IngredientCode>>,
        reasons: Map<Pair<IngredientCode, IngredientCode>, String>,
    ) {
        val cleanCodes = queriedCodes.map { IngredientCode(it.value.trim()) }.filter { it.value.isNotEmpty() }.toSet()
        if (cleanCodes.isEmpty()) {
            saveContraindicationRules(pairs, reasons)
            return
        }
        val normalized = normalizeContraindicationRules(pairs, reasons)
        durMutex.withLock {
            durPairs.removeAll { it.first in cleanCodes || it.second in cleanCodes }
            durReasons.keys.removeAll { it.first in cleanCodes || it.second in cleanCodes }
            for (rule in normalized) {
                val key = rule.codeA to rule.codeB
                durPairs.add(key)
                if (rule.reason.isNotEmpty()) {
                    durReasons[key] = rule.reason
                }
            }
            snapshot = DurRuleSnapshot(
                pairs = seededPairs + durPairs,
                reasons = durReasons.toMap(),
            )
        }
    }

    override suspend fun clearContraindicationRules() {
        durMutex.withLock {
            durPairs.clear()
            durReasons.clear()
            snapshot = DurRuleSnapshot(pairs = seededPairs, reasons = emptyMap())
        }
    }
}

class RoomDrugCatalogLocalDataSource(
    private val durRuleDao: DurRuleDao,
    private val seededPairs: Set<Pair<IngredientCode, IngredientCode>> = SeededDrugCatalogData.contraindications,
    seededDrugs: List<DrugSummary> = SeededDrugCatalogData.drugs,
) : DrugCatalogLocalDataSource {
    private val sessionCache = SessionDrugCatalogCache(seededDrugs)
    private val durMutex = Mutex()
    private val persistedPairs = LinkedHashSet<Pair<IngredientCode, IngredientCode>>()
    private val persistedReasons = LinkedHashMap<Pair<IngredientCode, IngredientCode>, String>()
    private var hydrated = false

    @Volatile
    private var snapshot: DurRuleSnapshot? = null

    private fun publishSnapshotLocked() {
        snapshot = DurRuleSnapshot(
            pairs = if (persistedPairs.isEmpty()) seededPairs else seededPairs + persistedPairs,
            reasons = persistedReasons.toMap(),
        )
    }

    private suspend fun ensureHydratedLocked(): Boolean {
        if (hydrated) return true
        val entities = try {
            durRuleDao.getAll(DurRuleDao.MAX_STORED_DUR_RULES)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            return false
        }
        for (entity in entities) {
            val key = canonicalPairKey(IngredientCode(entity.codeA), IngredientCode(entity.codeB)) ?: continue
            persistedPairs.add(key)
            val cleanReason = sanitizeDurReason(entity.reason)
            if (cleanReason.isNotEmpty() && persistedReasons[key].isNullOrEmpty()) {
                persistedReasons[key] = cleanReason
            }
        }
        hydrated = true
        publishSnapshotLocked()
        return true
    }

    override suspend fun getSeededAndCachedDrugs(): List<DrugSummary> =
        sessionCache.getSeededAndCachedDrugs()

    override suspend fun cacheSearchedDrugs(drugs: List<DrugSummary>) =
        sessionCache.cacheSearchedDrugs(drugs)

    override suspend fun getCachedEnrichedDrug(itemSeq: ItemSeq): DrugSummary? =
        sessionCache.getCachedEnrichedDrug(itemSeq)

    override suspend fun cacheEnrichedDrug(requestedItemSeq: ItemSeq, enrichedDrug: DrugSummary) =
        sessionCache.cacheEnrichedDrug(requestedItemSeq, enrichedDrug)

    override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> {
        snapshot?.let { if (hydrated) return it.pairs }
        return durMutex.withLock {
            ensureHydratedLocked()
            snapshot?.pairs ?: (seededPairs + persistedPairs)
        }
    }

    override suspend fun getContraindicationReasons(): Map<Pair<IngredientCode, IngredientCode>, String> {
        snapshot?.let { if (hydrated) return it.reasons }
        return durMutex.withLock {
            ensureHydratedLocked()
            snapshot?.reasons ?: persistedReasons.toMap()
        }
    }

    override suspend fun saveContraindicationRules(
        pairs: Set<Pair<IngredientCode, IngredientCode>>,
        reasons: Map<Pair<IngredientCode, IngredientCode>, String>,
    ) {
        val normalized = normalizeContraindicationRules(pairs, reasons)
        if (normalized.isEmpty()) return

        durMutex.withLock {
            val dbReady = ensureHydratedLocked()
            // Diff against in-memory mirror so unchanged rules trigger 0 SQLite writes.
            val changedEntities = ArrayList<DurContraindicationRuleEntity>(normalized.size)
            for (rule in normalized) {
                val key = rule.codeA to rule.codeB
                val isNewPair = key !in persistedPairs
                val hasBetterReason = rule.reason.isNotEmpty() && persistedReasons[key] != rule.reason
                if (!dbReady || isNewPair || hasBetterReason) {
                    changedEntities += DurContraindicationRuleEntity(
                        codeA = rule.codeA.value,
                        codeB = rule.codeB.value,
                        reason = rule.reason,
                    )
                }
            }
            if (changedEntities.isEmpty()) return

            try {
                durRuleDao.upsertAll(changedEntities)
                if (persistedPairs.size + changedEntities.size > DurRuleDao.MAX_STORED_DUR_RULES) {
                    durRuleDao.pruneToLimit(DurRuleDao.MAX_STORED_DUR_RULES)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Keep session mirror updated so live DUR checks still succeed on transient DB error.
            }

            for (entity in changedEntities) {
                val key = IngredientCode(entity.codeA) to IngredientCode(entity.codeB)
                persistedPairs.add(key)
                if (entity.reason.isNotEmpty()) {
                    persistedReasons[key] = entity.reason
                }
            }
            publishSnapshotLocked()
        }
    }

    override suspend fun reconcileContraindicationRulesForCodes(
        queriedCodes: Set<IngredientCode>,
        pairs: Set<Pair<IngredientCode, IngredientCode>>,
        reasons: Map<Pair<IngredientCode, IngredientCode>, String>,
    ) {
        val cleanCodes = queriedCodes.map { it.value.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanCodes.isEmpty()) {
            saveContraindicationRules(pairs, reasons)
            return
        }
        val cleanCodeSet = cleanCodes.map(::IngredientCode).toSet()
        val normalized = normalizeContraindicationRules(pairs, reasons)
        val entities = normalized.map { rule ->
            DurContraindicationRuleEntity(
                codeA = rule.codeA.value,
                codeB = rule.codeB.value,
                reason = rule.reason,
            )
        }

        durMutex.withLock {
            ensureHydratedLocked()
            val removedKeys = persistedPairs.filter { it.first in cleanCodeSet || it.second in cleanCodeSet }
            val nextPairs = normalized.map { it.codeA to it.codeB }.toSet()
            val hasRemoval = removedKeys.any { it !in nextPairs }
            val hasAdditionOrReasonChange = normalized.any { rule ->
                val key = rule.codeA to rule.codeB
                key !in persistedPairs || (rule.reason.isNotEmpty() && persistedReasons[key] != rule.reason)
            }
            if (!hasRemoval && !hasAdditionOrReasonChange) return

            try {
                durRuleDao.replaceRulesForCodes(cleanCodes, entities)
                if (persistedPairs.size + entities.size > DurRuleDao.MAX_STORED_DUR_RULES) {
                    durRuleDao.pruneToLimit(DurRuleDao.MAX_STORED_DUR_RULES)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Keep session mirror reconciled so live checks stay consistent on transient DB errors.
            }

            persistedPairs.removeAll { it.first in cleanCodeSet || it.second in cleanCodeSet }
            persistedReasons.keys.removeAll { it.first in cleanCodeSet || it.second in cleanCodeSet }
            for (entity in entities) {
                val key = IngredientCode(entity.codeA) to IngredientCode(entity.codeB)
                persistedPairs.add(key)
                if (entity.reason.isNotEmpty()) {
                    persistedReasons[key] = entity.reason
                }
            }
            publishSnapshotLocked()
        }
    }

    override suspend fun clearContraindicationRules() {
        durMutex.withLock {
            persistedPairs.clear()
            persistedReasons.clear()
            hydrated = true
            publishSnapshotLocked()
            try {
                durRuleDao.deleteAll()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // MedicationDao.clearAllMedicationDataAtomic already removes rows atomically when invoked via reset.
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
private const val MAX_CODE_LENGTH = 40
private const val MAX_REASON_LENGTH = 300
private const val MAX_RULE_BATCH_SIZE = 500
