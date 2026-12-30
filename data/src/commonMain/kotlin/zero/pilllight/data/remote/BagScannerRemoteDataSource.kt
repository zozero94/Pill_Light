package zero.pilllight.data.remote

import zero.pilllight.core.model.BagScanStage
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.ScanClassificationDiagnostics
import zero.pilllight.core.model.ScannedDrugDosage

data class RemoteBagParseResult(
    val drugs: List<DrugSummary>,
    val dailyCount: Int,
    val totalDays: Int,
    val mealRelation: String,
    val drugDosages: List<ScannedDrugDosage>,
    val contraindicationRules: List<RemoteContraindicationRule>,
    val diagnostics: ScanClassificationDiagnostics?,
    val correctionToken: String? = null,
)

interface BagScannerRemoteDataSource {
    suspend fun parseBagImage(
        imageBytes: ByteArray,
        mimeType: String,
        onStageChanged: (BagScanStage) -> Unit = {},
    ): RemoteBagParseResult

    suspend fun reportOcrCorrection(
        rawName: String,
        matchedItemSeq: ItemSeq,
        matchedName: String,
        correctionToken: String? = null,
    )
}

class EdgeBagScannerRemoteDataSource(
    private val edgeApi: PillLightEdgeApi,
) : BagScannerRemoteDataSource {
    override suspend fun parseBagImage(
        imageBytes: ByteArray,
        mimeType: String,
        onStageChanged: (BagScanStage) -> Unit,
    ): RemoteBagParseResult {
        val parsed = edgeApi.parseBagImage(
            imageBytes = imageBytes,
            mimeType = mimeType,
            onStageChanged = onStageChanged,
        )
        return RemoteBagParseResult(
            drugs = parsed.drugs,
            dailyCount = parsed.dailyCount,
            totalDays = parsed.totalDays,
            mealRelation = parsed.mealRelation,
            drugDosages = parsed.drugDosages.map { dto ->
                ScannedDrugDosage(
                    itemSeq = dto.itemSeq,
                    dailyCount = dto.dailyCount,
                    totalDays = dto.totalDays,
                )
            },
            contraindicationRules = parsed.contraindicationPairs.map { dto ->
                RemoteContraindicationRule(
                    codeA = dto.codeA,
                    codeB = dto.codeB,
                    reason = dto.reason,
                )
            },
            diagnostics = parsed.diagnostics?.let { d ->
                ScanClassificationDiagnostics(
                    modelUsed = d.modelUsed,
                    rawCandidateCount = d.rawCandidateCount,
                    acceptedCount = d.acceptedCount,
                    droppedCautionCount = d.droppedCautionCount,
                    droppedUngroundedCount = d.droppedUngroundedCount,
                    mfdsMatchedCount = d.mfdsMatchedCount,
                    unmatchedFallbackCount = d.unmatchedFallbackCount,
                    mfdsBrandMismatchBlockedCount = d.mfdsBrandMismatchBlockedCount,
                    pillImageCount = d.pillImageCount,
                    nonPillFormCount = d.nonPillFormCount,
                    mfdsTimeoutCount = d.mfdsTimeoutCount,
                    latencyMs = d.latencyMs,
                )
            },
            correctionToken = parsed.correctionToken,
        )
    }

    override suspend fun reportOcrCorrection(
        rawName: String,
        matchedItemSeq: ItemSeq,
        matchedName: String,
        correctionToken: String?,
    ) {
        edgeApi.reportOcrCorrection(
            rawName = rawName,
            matchedItemSeq = matchedItemSeq,
            matchedName = matchedName,
            correctionToken = correctionToken,
        )
    }
}
