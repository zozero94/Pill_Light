package zero.friends.pilllight.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import zero.friends.pilllight.core.model.BagScanError
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.IngredientCode
import zero.friends.pilllight.core.model.ItemSeq
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

object PillLightEdgeConfig {
    const val DEFAULT_BASE_URL: String = "https://pill-light-edge.zozero94.workers.dev"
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

    suspend fun get(
        path: String,
        queryParams: Map<String, String> = emptyMap(),
    ): EdgeHttpResponse
}

class KtorEdgeTransport(
    private val baseUrl: String = PillLightEdgeConfig.DEFAULT_BASE_URL,
    private val httpClient: HttpClient = HttpClient {
        install(HttpTimeout) {
            requestTimeoutMillis = 35_000L
            connectTimeoutMillis = 8_000L
            socketTimeoutMillis = 35_000L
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

    override suspend fun get(
        path: String,
        queryParams: Map<String, String>,
    ): EdgeHttpResponse {
        val response = httpClient.get("$normalizedBase$path") {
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
data class EdgeBagParseResponse(
    val drugs: List<DrugSummary> = emptyList(),
    val dailyCount: Int = 3,
    val totalDays: Int = 3,
    val mealRelation: String = "식후 30분",
    val contraindicationPairs: List<EdgeContraindicationDto> = emptyList(),
    val diagnostics: EdgeParseDiagnosticsDto? = null,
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
data class EdgeDrugEnrichResponse(
    val drug: DrugSummary,
    val contraindicationPairs: List<EdgeContraindicationDto> = emptyList(),
)

@Serializable
private data class EdgeErrorResponse(
    val error: String = "unknown_error",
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

    @OptIn(ExperimentalEncodingApi::class)
    suspend fun parseBagImage(
        imageBytes: ByteArray,
        mimeType: String = "image/jpeg",
    ): EdgeBagParseResponse {
        val requestBody = withContext(Dispatchers.Default) {
            val payload = BagParseRequestPayload(
                imageBase64 = Base64.Default.encode(imageBytes),
                mimeType = mimeType,
            )
            json.encodeToString(payload)
        }
        val response = try {
            transport.postJson(
                path = "/v1/bag/parse",
                body = requestBody,
                headers = mapOf("X-Device-Id" to deviceIdProvider()),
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

        if (response.statusCode !in 200..299) {
            val err = runCatching { json.decodeFromString<EdgeErrorResponse>(response.body) }.getOrNull()
            val fallbackMessage = when (response.statusCode) {
                422 -> "약봉투에서 약 이름을 찾지 못했어요. 약 이름이 잘 보이게 다시 찍어주세요."
                429 -> "오늘 무료 약봉투 스캔 한도를 모두 사용했어요. 내일 다시 이용해 주세요."
                else -> "약봉투를 분석하지 못했어요. 잠시 후 다시 촬영해 주세요."
            }
            val isSystemFailure = response.statusCode !in setOf(400, 422, 429)
            throw BagScanException(
                errorCode = err?.error ?: "http_${response.statusCode}",
                userMessage = err?.message?.takeIf { it.isNotBlank() } ?: fallbackMessage,
                isSystemFailure = isSystemFailure,
            )
        }

        val parsed = try {
            withContext(Dispatchers.Default) {
                json.decodeFromString<EdgeBagParseResponse>(response.body)
            }
        } catch (t: Throwable) {
            throw BagScanException(
                errorCode = "invalid_response",
                userMessage = "분석 결과를 읽지 못했어요. 다시 촬영해 주세요.",
                isSystemFailure = true,
                cause = t,
            )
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
}
