package zero.friends.pilllight.data.remote

import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.ItemSeq

interface DrugCatalogRemoteDataSource {
    suspend fun searchDrugs(query: String): List<DrugSummary>
    suspend fun enrichDrug(itemSeq: ItemSeq, name: String): EdgeDrugEnrichResponse?
}

class EdgeDrugCatalogRemoteDataSource(
    private val edgeApi: PillLightEdgeApi,
) : DrugCatalogRemoteDataSource {
    override suspend fun searchDrugs(query: String): List<DrugSummary> =
        edgeApi.searchDrugs(query)

    override suspend fun enrichDrug(itemSeq: ItemSeq, name: String): EdgeDrugEnrichResponse? =
        edgeApi.enrichDrug(itemSeq = itemSeq, name = name)
}
