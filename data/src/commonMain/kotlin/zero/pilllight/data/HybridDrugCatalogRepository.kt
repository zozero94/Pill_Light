package zero.pilllight.data

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.withTimeoutOrNull
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.data.local.DrugCatalogLocalDataSource
import zero.pilllight.data.local.SeededDrugCatalogData
import zero.pilllight.data.local.canonicalPairKey
import zero.pilllight.data.remote.DrugCatalogRemoteDataSource
import zero.pilllight.data.remote.RemoteContraindicationRule
import zero.pilllight.domain.repository.DrugCatalogRepository

class SeededDrugCatalogRepository : DrugCatalogRepository {
    override suspend fun getAllDrugs(): List<DrugSummary> = SeededDrugCatalogData.drugs
    override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> =
        SeededDrugCatalogData.contraindications
}

class HybridDrugCatalogRepository(
    private val localDataSource: DrugCatalogLocalDataSource,
    private val remoteDataSource: DrugCatalogRemoteDataSource,
) : DrugCatalogRepository {

    override suspend fun getAllDrugs(): List<DrugSummary> =
        localDataSource.getSeededAndCachedDrugs()

    override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> =
        localDataSource.getContraindicationPairs()

    override suspend fun getContraindicationReasons(): Map<Pair<IngredientCode, IngredientCode>, String> =
        localDataSource.getContraindicationReasons()

    override suspend fun searchRemoteDrugs(query: String): List<DrugSummary> {
        val remote = remoteDataSource.searchDrugs(query)
        if (remote.isNotEmpty()) {
            localDataSource.cacheSearchedDrugs(remote)
        }
        return remote
    }

    override suspend fun enrichDrugForRegistration(drug: DrugSummary): DrugSummary {
        if (!drug.isMfdsVerified) {
            return drug
        }
        val cached = localDataSource.getCachedEnrichedDrug(drug.itemSeq)
        if (cached != null) return cached

        val enriched = withTimeoutOrNull(ENRICH_TIMEOUT) {
            remoteDataSource.enrichDrug(itemSeq = drug.itemSeq, name = drug.name)
        } ?: return drug
        val nextDrug = enriched.drug
        if (!nextDrug.isMfdsVerified) {
            return drug
        }
        val isUnresolvedMfdsFallback = nextDrug.ingredientCode.value.startsWith("MFDS_")
        if (isUnresolvedMfdsFallback) {
            return nextDrug.copy(
                ingredientName = nextDrug.ingredientName.ifBlank { drug.ingredientName },
                efficacyGroup = nextDrug.efficacyGroup.ifBlank { drug.efficacyGroup },
                drugClass = nextDrug.drugClass.ifBlank { drug.drugClass },
                oneLineEfficacy = if (drug.oneLineEfficacy.isNotBlank() && nextDrug.oneLineEfficacy.startsWith("처방약 (")) {
                    drug.oneLineEfficacy
                } else {
                    nextDrug.oneLineEfficacy
                },
                pillImageUrl = nextDrug.pillImageUrl ?: drug.pillImageUrl,
            )
        }
        val verifiedCodes = extractVerifiedDurIngredientCodes(nextDrug.ingredientCode)
        val (pairs, reasons) = toNormalizedPairAndReasonMaps(enriched.contraindicationRules)
        if (verifiedCodes.isNotEmpty() && enriched.contraindicationRules.size < 500) {
            reconcileContraindicationPairsForCodes(verifiedCodes, pairs, reasons)
        } else if (pairs.isNotEmpty()) {
            recordContraindicationPairs(pairs, reasons)
        }
        localDataSource.cacheEnrichedDrug(requestedItemSeq = drug.itemSeq, enrichedDrug = nextDrug)
        return nextDrug
    }

    override suspend fun recordContraindicationPairs(
        pairs: Set<Pair<IngredientCode, IngredientCode>>,
        reasons: Map<Pair<IngredientCode, IngredientCode>, String>,
    ) {
        localDataSource.saveContraindicationRules(pairs = pairs, reasons = reasons)
    }

    override suspend fun reconcileContraindicationPairsForCodes(
        queriedCodes: Set<IngredientCode>,
        pairs: Set<Pair<IngredientCode, IngredientCode>>,
        reasons: Map<Pair<IngredientCode, IngredientCode>, String>,
    ) {
        localDataSource.reconcileContraindicationRulesForCodes(
            queriedCodes = queriedCodes,
            pairs = pairs,
            reasons = reasons,
        )
    }
}

private fun extractVerifiedDurIngredientCodes(rawCode: IngredientCode): Set<IngredientCode> {
    val syntheticPrefixes = listOf("MFDS_", "OCR_", "DUR_NONE_", "HTFS_", "MANUAL_")
    return rawCode.value
        .split('|', ',', ';')
        .map(String::trim)
        .filter { code -> code.isNotEmpty() && syntheticPrefixes.none { code.startsWith(it, ignoreCase = true) } }
        .map(::IngredientCode)
        .toSet()
}

internal fun toNormalizedPairAndReasonMaps(
    rules: List<RemoteContraindicationRule>,
): Pair<Set<Pair<IngredientCode, IngredientCode>>, Map<Pair<IngredientCode, IngredientCode>, String>> {
    val pairs = LinkedHashSet<Pair<IngredientCode, IngredientCode>>(rules.size)
    val reasons = LinkedHashMap<Pair<IngredientCode, IngredientCode>, String>(rules.size)
    for (rule in rules) {
        val key = canonicalPairKey(rule.codeA, rule.codeB) ?: continue
        pairs.add(key)
        val cleanReason = rule.reason.trim()
        if (cleanReason.isNotEmpty()) {
            reasons[key] = cleanReason
        }
    }
    return pairs to reasons
}

private val ENRICH_TIMEOUT: Duration = 6.seconds
