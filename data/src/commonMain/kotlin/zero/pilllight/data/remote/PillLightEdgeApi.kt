package zero.pilllight.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import zero.pilllight.core.model.BagScanError
import zero.pilllight.core.model.BagScanStage
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.core.model.ItemSeq
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.time.Duration.Companion.seconds

object PillLightEdgeConfig {
    const val DEFAULT_BASE_URL: String = "https://pilllight-api.zozero94.com"
}

class BagScanException(
    errorCode: String,
    userMessage: String,
    isSystemFailure: Boolean = true,
    cause: Throwable? = null,
) : BagScanError(errorCode, userMessage, isSystemFailure, cause)

data class EdgeHttpResponse(
    val statusCode: Int,
    val body: String,
)

interface EdgeTransport {
    suspend fun postJson(
        path: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
    ): EdgeHttpResponse

    suspend fun postJsonStream(
        path: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        onLine: suspend (String) -> Unit,
    ): EdgeHttpResponse? = postJson(path, body, headers)

    suspend fun get(
        path: String,
        queryParams: Map<String, String> = emptyMap(),
        headers: Map<String, String> = emptyMap(),
    ): EdgeHttpResponse
}

class KtorEdgeTransport(
    private val baseUrl: String = PillLightEdgeConfig.DEFAULT_BASE_URL,
    private val httpClient: HttpClient = HttpClient {
        install(HttpTimeout) {
            requestTimeoutMillis = 40.seconds.inWholeMilliseconds
            connectTimeoutMillis = 8.seconds.inWholeMilliseconds
            socketTimeoutMillis = 40.seconds.inWholeMilliseconds
        }
    },
) : EdgeTransport {
    private val normalizedBase = baseUrl.trimEnd('/')

    override suspend fun postJson(
        path: String,
        body: String,
        headers: Map<String, String>,
    ): EdgeHttpResponse {
        val response = httpClient.post("$normalizedBase$path") {
            contentType(ContentType.Application.Json)
            headers.forEach { (k, v) -> header(k, v) }
            setBody(body)
        }
        return EdgeHttpResponse(
            statusCode = response.status.value,
            body = response.bodyAsText(),
        )
    }

    override suspend fun postJsonStream(
        path: String,
        body: String,
        headers: Map<String, String>,
        onLine: suspend (String) -> Unit,
    ): EdgeHttpResponse? {
        return httpClient.preparePost("$normalizedBase$path") {
            contentType(ContentType.Application.Json)
            headers.forEach { (k, v) -> header(k, v) }
            setBody(body)
        }.execute { response ->
            val contentTypeHeader = response.headers[HttpHeaders.ContentType]
            val isNdjson = response.status.value in 200..299 &&
                contentTypeHeader?.contains("application/x-ndjson", ignoreCase = true) == true
            if (isNdjson) {
                val channel = response.bodyAsChannel()
                while (true) {
                    val line = channel.readUTF8Line() ?: break
                    if (line.isNotBlank()) onLine(line)
                }
                null
            } else {
                EdgeHttpResponse(
                    statusCode = response.status.value,
                    body = response.bodyAsText(),
                )
            }
        }
    }

    override suspend fun get(
        path: String,
        queryParams: Map<String, String>,
        headers: Map<String, String>,
    ): EdgeHttpResponse {
        val response = httpClient.get("$normalizedBase$path") {
            headers.forEach { (k, v) -> header(k, v) }
            queryParams.forEach { (k, v) -> parameter(k, v) }
        }
        return EdgeHttpResponse(
            statusCode = response.status.value,
            body = response.bodyAsText(),
        )
    }
}

@Serializable
private data class BagParseRequestPayload(
    val imageBase64: String,
    val mimeType: String,
)

@Serializable
data class EdgeContraindicationDto(
    val codeA: IngredientCode,
    val codeB: IngredientCode,
    val reason: String = "",
)

@Serializable
data class EdgeParseDiagnosticsDto(
    val modelUsed: String = "",
    val rawCandidateCount: Int = 0,
    val acceptedCount: Int = 0,
    val droppedCautionCount: Int = 0,
    val droppedUngroundedCount: Int = 0,
    val mfdsMatchedCount: Int = 0,
    val unmatchedFallbackCount: Int = 0,
    val mfdsBrandMismatchBlockedCount: Int = 0,
    val pillImageCount: Int = 0,
    val nonPillFormCount: Int = 0,
    val mfdsTimeoutCount: Int = 0,
    val latencyMs: Long = 0L,
)

@Serializable
data class EdgeScannedDrugDosageDto(
    val itemSeq: ItemSeq = ItemSeq(""),
    val dailyCount: Int? = null,
    val totalDays: Int? = null,
)

@Serializable
data class EdgeBagParseResponse(
    val drugs: List<DrugSummary> = emptyList(),
    val dailyCount: Int = 3,
    val totalDays: Int = 3,
    val mealRelation: String = "식후 30분",
    val drugDosages: List<EdgeScannedDrugDosageDto> = emptyList(),
    val contraindicationPairs: List<EdgeContraindicationDto> = emptyList(),
    val diagnostics: EdgeParseDiagnosticsDto? = null,
    val correctionToken: String? = null,
)

@Serializable
private data class EdgeDrugSearchResponse(
    val items: List<DrugSummary> = emptyList(),
)

@Serializable
private data class EdgeDrugEnrichRequest(
    val itemSeq: ItemSeq,
    val name: String,
)

@Serializable
private data class EdgeOcrCorrectionRequest(
    val rawName: String,
    val matchedItemSeq: ItemSeq,
    val matchedName: String,
    val correctionToken: String,
)

@Serializable
data class EdgeDrugEnrichResponse(
    val drug: DrugSummary,
    val contraindicationPairs: List<EdgeContraindicationDto> = emptyList(),
)

@Serializable
private data class EdgeErrorResponse(
    val error: String? = null,
    val message: String? = null,
)

@Serializable
private data class BagParseStreamEvent(
    val type: String = "",
    val stage: String? = null,
    val data: EdgeBagParseResponse? = null,
    val status: Int? = null,
    val error: String? = null,
    val message: String? = null,
)

class PillLightEdgeApi(
    private val transport: EdgeTransport = KtorEdgeTransport(),
    private val deviceIdProvider: () -> String = { getOrCreateInstallDeviceId() },
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private fun authHeaders(extra: Map<String, String> = emptyMap()): Map<String, String> =
        buildMap(extra.size + 1) {
            put("X-Device-Id", deviceIdProvider())
            putAll(extra)
        }

    private fun buildHttpErrorException(
        statusCode: Int,
        errorCode: String?,
        errorMessage: String?,
    ): BagScanException {
        val isDailyQuota = statusCode == 429 && errorCode == "daily_quota_exceeded"
        val fallbackMessage = when {
            statusCode == 422 -> "약봉투에서 약 이름을 찾지 못했어요. 약 이름이 잘 보이게 다시 찍어주세요."
            isDailyQuota -> "오늘 무료 약봉투 스캔 한도를 모두 사용했어요. 내일 다시 이용해 주세요."
            statusCode == 429 -> "요청이 잠시 몰렸어요. 몇 초 뒤 다시 촬영해 주세요."
            else -> "약봉투를 분석하지 못했어요. 잠시 후 다시 촬영해 주세요."
        }
        val isSystemFailure = when {
            statusCode == 400 || statusCode == 422 || isDailyQuota -> false
            else -> true
        }
        val resolvedMessage = if (!errorCode.isNullOrBlank() && !errorMessage.isNullOrBlank()) {
            errorMessage
        } else {
            fallbackMessage
        }
        return BagScanException(
            errorCode = errorCode?.takeIf { it.isNotBlank() } ?: "http_$statusCode",
            userMessage = resolvedMessage,
            isSystemFailure = isSystemFailure,
        )
    }

    @OptIn(ExperimentalEncodingApi::class)
    suspend fun parseBagImage(
        imageBytes: ByteArray,
        mimeType: String = "image/jpeg",
        onStageChanged: (BagScanStage) -> Unit = {},
    ): EdgeBagParseResponse {
        val requestBody = withContext(Dispatchers.Default) {
            val payload = BagParseRequestPayload(
                imageBase64 = Base64.Default.encode(imageBytes),
                mimeType = mimeType,
            )
            json.encodeToString(payload)
        }
        var streamResult: EdgeBagParseResponse? = null
        var streamError: BagParseStreamEvent? = null
        val fallbackResponse = try {
            transport.postJsonStream(
                path = "/v1/bag/parse",
                body = requestBody,
                headers = authHeaders(mapOf("Accept" to "application/x-ndjson")),
                onLine = { line ->
                    val event = runCatching { json.decodeFromString<BagParseStreamEvent>(line) }.getOrNull()
                        ?: return@postJsonStream
                    when (event.type) {
                        "status" -> when (event.stage) {
                            "deep_scan" -> onStageChanged(BagScanStage.DEEP_REANALYSIS)
                            "initial" -> onStageChanged(BagScanStage.INITIAL)
                        }
                        "result" -> streamResult = event.data
                        "error" -> streamError = event
                    }
                },
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            throw BagScanException(
                errorCode = "network_error",
                userMessage = "네트워크 연결이 불안정해요. 인터넷 연결을 확인한 뒤 다시 촬영해 주세요.",
                isSystemFailure = true,
                cause = t,
            )
        }

        val parsed = if (fallbackResponse == null) {
            streamError?.let { err ->
                throw buildHttpErrorException(
                    statusCode = err.status ?: 503,
                    errorCode = err.error,
                    errorMessage = err.message,
                )
            }
            streamResult ?: throw BagScanException(
                errorCode = "network_error",
                userMessage = "네트워크 연결이 불안정해요. 인터넷 연결을 확인한 뒤 다시 촬영해 주세요.",
                isSystemFailure = true,
            )
        } else {
            if (fallbackResponse.statusCode !in 200..299) {
                val err = runCatching { json.decodeFromString<EdgeErrorResponse>(fallbackResponse.body) }.getOrNull()
                throw buildHttpErrorException(
                    statusCode = fallbackResponse.statusCode,
                    errorCode = err?.error,
                    errorMessage = err?.message,
                )
            }

            try {
                withContext(Dispatchers.Default) {
                    json.decodeFromString<EdgeBagParseResponse>(fallbackResponse.body)
                }
            } catch (t: Throwable) {
                throw BagScanException(
                    errorCode = "invalid_response",
                    userMessage = "분석 결과를 읽지 못했어요. 다시 촬영해 주세요.",
                    isSystemFailure = true,
                    cause = t,
                )
            }
        }

        if (parsed.drugs.isEmpty()) {
            throw BagScanException(
                errorCode = "no_drugs_detected",
                userMessage = "약봉투에서 약 이름을 찾지 못했어요. 약 이름이 잘 보이게 다시 찍어주세요.",
                isSystemFailure = false,
            )
        }

        return parsed
    }

    suspend fun searchDrugs(query: String): List<DrugSummary> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val response = try {
            transport.get(
                path = "/v1/drugs/search",
                queryParams = mapOf("q" to trimmed),
                headers = authHeaders(),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            return emptyList()
        }
        if (response.statusCode !in 200..299) return emptyList()
        return runCatching {
            json.decodeFromString<EdgeDrugSearchResponse>(response.body).items
        }.getOrDefault(emptyList())
    }

    suspend fun enrichDrug(itemSeq: ItemSeq, name: String): EdgeDrugEnrichResponse? {
        val trimmedName = name.trim()
        if (trimmedName.length < 2) return null
        val body = json.encodeToString(
            EdgeDrugEnrichRequest(itemSeq = ItemSeq(itemSeq.value.trim()), name = trimmedName),
        )
        val response = try {
            transport.postJson(
                path = "/v1/drugs/enrich",
                body = body,
                headers = authHeaders(),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            return null
        }
        if (response.statusCode !in 200..299) return null
        return runCatching {
            json.decodeFromString<EdgeDrugEnrichResponse>(response.body)
        }.getOrNull()
    }

    suspend fun reportOcrCorrection(
        rawName: String,
        matchedItemSeq: ItemSeq,
        matchedName: String,
        correctionToken: String? = null,
    ): Boolean {
        val cleanRaw = rawName.trim()
        val cleanSeq = matchedItemSeq.value.trim()
        val cleanMatched = matchedName.trim()
        val cleanToken = correctionToken?.trim().orEmpty()
        if (
            cleanRaw.length < 2 ||
            cleanSeq.length < 2 ||
            cleanSeq.startsWith("ocr_") ||
            cleanMatched.length < 2 ||
            cleanRaw == cleanMatched ||
            cleanToken.isEmpty()
        ) {
            return false
        }
        val body = json.encodeToString(
            EdgeOcrCorrectionRequest(
                rawName = cleanRaw,
                matchedItemSeq = ItemSeq(cleanSeq),
                matchedName = cleanMatched,
                correctionToken = cleanToken,
            ),
        )
        val response = try {
            transport.postJson(
                path = "/v1/ocr/corrections",
                body = body,
                headers = authHeaders(),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            return false
        }
        return response.statusCode in 200..299
    }
}
