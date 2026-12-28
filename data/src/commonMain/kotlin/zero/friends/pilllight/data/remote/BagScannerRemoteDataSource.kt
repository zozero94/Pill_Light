package zero.friends.pilllight.data.remote

import zero.friends.pilllight.core.model.BagScanStage
import zero.friends.pilllight.core.model.ItemSeq

interface BagScannerRemoteDataSource {
    suspend fun parseBagImage(
        imageBytes: ByteArray,
        mimeType: String,
        onStageChanged: (BagScanStage) -> Unit = {},
    ): EdgeBagParseResponse

    suspend fun reportOcrCorrection(
        rawName: String,
        matchedItemSeq: ItemSeq,
        matchedName: String,
    )
}

class EdgeBagScannerRemoteDataSource(
    private val edgeApi: PillLightEdgeApi,
) : BagScannerRemoteDataSource {
    override suspend fun parseBagImage(
        imageBytes: ByteArray,
        mimeType: String,
        onStageChanged: (BagScanStage) -> Unit,
    ): EdgeBagParseResponse = edgeApi.parseBagImage(
        imageBytes = imageBytes,
        mimeType = mimeType,
        onStageChanged = onStageChanged,
    )

    override suspend fun reportOcrCorrection(
        rawName: String,
        matchedItemSeq: ItemSeq,
        matchedName: String,
    ) {
        edgeApi.reportOcrCorrection(
            rawName = rawName,
            matchedItemSeq = matchedItemSeq,
            matchedName = matchedName,
        )
    }
}
