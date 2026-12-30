package zero.pilllight.data.remote

import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.core.model.ItemSeq

data class RemoteContraindicationRule(
    val codeA: IngredientCode,
    val codeB: IngredientCode,
    val reason: String,
)

data class RemoteDrugEnrichResult(
    val drug: DrugSummary,
    val contraindicationRules: List<RemoteContraindicationRule>,
)

interface DrugCatalogRemoteDataSource {
    suspend fun searchDrugs(query: String): List<DrugSummary>
    suspend fun enrichDrug(itemSeq: ItemSeq, name: String): RemoteDrugEnrichResult?
}

class EdgeDrugCatalogRemoteDataSource(
    private val edgeApi: PillLightEdgeApi,
) : DrugCatalogRemoteDataSource {
    override suspend fun searchDrugs(query: String): List<DrugSummary> =
        edgeApi.searchDrugs(query)

    override suspend fun enrichDrug(itemSeq: ItemSeq, name: String): RemoteDrugEnrichResult? {
        val response = edgeApi.enrichDrug(itemSeq = itemSeq, name = name) ?: return null
        return RemoteDrugEnrichResult(
            drug = response.drug,
            contraindicationRules = response.contraindicationPairs.map { dto ->
                RemoteContraindicationRule(
                    codeA = dto.codeA,
                    codeB = dto.codeB,
                    reason = dto.reason,
                )
            },
        )
    }
}
