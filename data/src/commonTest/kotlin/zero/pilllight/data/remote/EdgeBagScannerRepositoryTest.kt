package zero.pilllight.data.remote

import kotlinx.coroutines.test.runTest
import zero.pilllight.core.model.BagScanStage
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.data.EdgeBagScannerRepository
import zero.pilllight.data.HybridDrugCatalogRepository
import zero.pilllight.data.LocalDemoBagScannerRepository
import zero.pilllight.data.local.InMemoryDrugCatalogLocalDataSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class EdgeBagScannerRepositoryTest {

    private class FakeTransport(
        private val postHandler: (String, String, Map<String, String>) -> EdgeHttpResponse,
        private val getHandler: (String, Map<String, String>, Map<String, String>) -> EdgeHttpResponse = { _, _, _ ->
            EdgeHttpResponse(200, """{"items":[]}""")
        },
    ) : EdgeTransport {
        var postCalls = 0
        override suspend fun postJson(
            path: String,
            body: String,
            headers: Map<String, String>,
        ): EdgeHttpResponse {
            postCalls += 1
            return postHandler(path, body, headers)
        }

        override suspend fun get(
            path: String,
            queryParams: Map<String, String>,
            headers: Map<String, String>,
        ): EdgeHttpResponse =
            getHandler(path, queryParams, headers)
    }

    @Test
    fun `real staged image calls edge api, clears staged bytes, and records mfds contraindications`() = runTest {
        val transport = FakeTransport(
            postHandler = { path, _, headers ->
                assertEquals("/v1/bag/parse", path)
                assertTrue(!headers["X-Device-Id"].isNullOrBlank())
                EdgeHttpResponse(
                    statusCode = 200,
                    body = """
                        {
                          "drugs": [
                            {
                              "itemSeq": "202000123",
                              "name": "이부프로펜정 400mg",
                              "ingredientCode": "M040001",
                              "ingredientName": "이부프로펜",
                              "efficacyGroup": "소염진통",
                              "oneLineEfficacy": "해열·진통·소염제",
                              "cautionTag": "식후 복용",
                              "isExtendedRelease": false,
                              "pillImageUrl": "https://nedrug.mfds.go.kr/pill.jpg",
                              "catalogRevision": "20261201"
                            }
                          ],
                          "dailyCount": 3,
                          "totalDays": 5,
                          "mealRelation": "식후 30분",
                          "drugDosages": [
                            { "itemSeq": "202000123", "dailyCount": 3, "totalDays": 5 },
                            { "itemSeq": "202000123", "dailyCount": 1, "totalDays": 99 },
                            { "itemSeq": "999999999", "dailyCount": 2, "totalDays": 7 },
                            { "itemSeq": "202000123", "dailyCount": 0, "totalDays": 999 }
                          ],
                          "contraindicationPairs": [
                            { "codeA": "M040001", "codeB": "M099999", "reason": "병용금기" }
                          ],
                          "diagnostics": {
                            "modelUsed": "gemini-3.5-flash-lite",
                            "rawCandidateCount": 2,
                            "acceptedCount": 1,
                            "mfdsMatchedCount": 1,
                            "unmatchedFallbackCount": 0,
                            "pillImageCount": 1,
                            "nonPillFormCount": 0,
                            "mfdsTimeoutCount": 0,
                            "latencyMs": 1200
                          },
                          "correctionToken": "payload123.sig456"
                        }
                    """.trimIndent(),
                )
            },
        )
        val api = PillLightEdgeApi(transport = transport, deviceIdProvider = { "test-device-1" })
        val local = InMemoryDrugCatalogLocalDataSource()
        val catalog = HybridDrugCatalogRepository(
            localDataSource = local,
            remoteDataSource = EdgeDrugCatalogRemoteDataSource(api),
        )
        val repo = EdgeBagScannerRepository(
            remoteDataSource = EdgeBagScannerRemoteDataSource(api),
            catalogRepository = catalog,
            demoFallback = LocalDemoBagScannerRepository(catalog),
        )

        val capturedBytes = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        repo.stageCapturedBag(capturedBytes)
        val scanned = repo.scanLatestCapturedBag()

        assertEquals(1, transport.postCalls)
        assertEquals(1, scanned.drugs.size)
        assertTrue(scanned.capturedBagImage?.bytes?.contentEquals(capturedBytes) == true)
        assertEquals(ItemSeq("202000123"), scanned.drugs.first().itemSeq)
        assertEquals(IngredientCode("M040001"), scanned.drugs.first().ingredientCode)
        assertEquals("이부프로펜정 400mg", scanned.drugs.first().name)
        assertEquals("https://nedrug.mfds.go.kr/pill.jpg", scanned.drugs.first().pillImageUrl)
        assertEquals(1, scanned.diagnostics?.pillImageCount)
        assertEquals(0, scanned.diagnostics?.nonPillFormCount)
        assertEquals(0, scanned.diagnostics?.mfdsTimeoutCount)
        assertEquals(5, scanned.totalDays)
        assertEquals(
            listOf(zero.pilllight.core.model.ScannedDrugDosage(ItemSeq("202000123"), dailyCount = 3, totalDays = 5)),
            scanned.drugDosages,
        )
        assertTrue((IngredientCode("M040001") to IngredientCode("M099999")) in catalog.getContraindicationPairs())

        // Second call without new staged bytes throws missing_image instead of silently overwriting with demo data
        val missingEx = assertFailsWith<BagScanException> { repo.scanLatestCapturedBag() }
        assertEquals(1, transport.postCalls)
        assertEquals("missing_image", missingEx.errorCode)
        assertEquals(false, missingEx.isSystemFailure)
    }

    @Test
    fun `four-byte noop preview marker uses offline demo fallback`() = runTest {
        val transport = FakeTransport(
            postHandler = { _, _, _ -> error("Should not hit network for NoOp preview marker") },
        )
        val api = PillLightEdgeApi(transport = transport)
        val catalog = HybridDrugCatalogRepository(
            localDataSource = InMemoryDrugCatalogLocalDataSource(),
            remoteDataSource = EdgeDrugCatalogRemoteDataSource(api),
        )
        val repo = EdgeBagScannerRepository(
            remoteDataSource = EdgeBagScannerRemoteDataSource(api),
            catalogRepository = catalog,
            demoFallback = LocalDemoBagScannerRepository(catalog),
        )

        repo.stageCapturedBag(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
        val scanned = repo.scanLatestCapturedBag()

        assertEquals(0, transport.postCalls)
        assertEquals(2, scanned.drugs.size)
        assertEquals(null, scanned.capturedBagImage)
    }

    @Test
    fun `422 and 429 responses surface user-friendly Korean BagScanException`() = runTest {
        val transport422 = FakeTransport(
            postHandler = { _, _, _ ->
                EdgeHttpResponse(
                    statusCode = 422,
                    body = """{"error":"no_drugs_detected","message":"약봉투에서 약 이름을 찾지 못했어요."}""",
                )
            },
        )
        val api422 = PillLightEdgeApi(transport = transport422)
        val catalog = HybridDrugCatalogRepository(
            localDataSource = InMemoryDrugCatalogLocalDataSource(),
            remoteDataSource = EdgeDrugCatalogRemoteDataSource(api422),
        )
        val repo422 = EdgeBagScannerRepository(
            remoteDataSource = EdgeBagScannerRemoteDataSource(api422),
            catalogRepository = catalog,
            demoFallback = LocalDemoBagScannerRepository(catalog),
        )
        repo422.stageCapturedBag(ByteArray(32) { 1 })

        val ex422 = assertFailsWith<BagScanException> { repo422.scanLatestCapturedBag() }
        assertEquals("no_drugs_detected", ex422.errorCode)
        assertTrue(ex422.userMessage.contains("약 이름"))

        val transport429 = FakeTransport(
            postHandler = { _, _, _ ->
                EdgeHttpResponse(
                    statusCode = 429,
                    body = """{"error":"daily_quota_exceeded","message":"오늘 무료 스캔 한도를 모두 사용했어요."}""",
                )
            },
        )
        val api429 = PillLightEdgeApi(transport = transport429)
        val repo429 = EdgeBagScannerRepository(
            remoteDataSource = EdgeBagScannerRemoteDataSource(api429),
            catalogRepository = catalog,
            demoFallback = LocalDemoBagScannerRepository(catalog),
        )
        repo429.stageCapturedBag(ByteArray(32) { 2 })

        val ex429 = assertFailsWith<BagScanException> { repo429.scanLatestCapturedBag() }
        assertEquals("daily_quota_exceeded", ex429.errorCode)
        assertTrue(ex429.userMessage.contains("한도"))
    }

    @Test
    fun `enrichDrug serializes ItemSeq as flat JSON string, trims input, and rejects short names and non-MFDS responses`() = runTest {
        var capturedPath: String? = null
        var capturedBody: String? = null
        var responseItemSeq = "202100001"
        var responsePairsJson = "[]"
        val transport = FakeTransport(
            postHandler = { path, body, _ ->
                capturedPath = path
                capturedBody = body
                EdgeHttpResponse(
                    statusCode = 200,
                    body = """{"drug":{"itemSeq":"$responseItemSeq","name":"타이레놀정"},"contraindicationPairs":$responsePairsJson}""",
                )
            },
        )
        val api = PillLightEdgeApi(transport = transport)
        val catalog = HybridDrugCatalogRepository(
            localDataSource = InMemoryDrugCatalogLocalDataSource(),
            remoteDataSource = EdgeDrugCatalogRemoteDataSource(api),
        )

        // Short name returns null without HTTP call
        assertEquals(null, api.enrichDrug(ItemSeq("202100001"), " 타 "))
        assertEquals(0, transport.postCalls)

        val res = api.enrichDrug(ItemSeq(" 202100001 "), " 타이레놀정 ")
        assertEquals("/v1/drugs/enrich", capturedPath)
        assertEquals("""{"itemSeq":"202100001","name":"타이레놀정"}""", capturedBody)
        assertEquals(ItemSeq("202100001"), res?.drug?.itemSeq)

        // Health functional food response must be rejected symmetrically by catalog without polluting pairs
        responseItemSeq = "HTFS_999"
        responsePairsJson = """[{"codeA":"M040001","codeB":"M088888","reason":"병용금기"}]"""
        val original = zero.pilllight.core.model.DrugSummary(ItemSeq("202100001"), "타이레놀정")
        val enriched = catalog.enrichDrugForRegistration(original)
        assertEquals(2, transport.postCalls)
        assertEquals(original, enriched)
        assertTrue((IngredientCode("M040001") to IngredientCode("M088888")) !in catalog.getContraindicationPairs())

        // Valid MFDS response is cached so repeated enrich calls do not hit Workers again
        responseItemSeq = "202100001"
        val firstValid = catalog.enrichDrugForRegistration(original)
        val secondValid = catalog.enrichDrugForRegistration(original)
        assertEquals(3, transport.postCalls)
        assertEquals(firstValid, secondValid)
    }

    @Test
    fun `ndjson streaming emits deep_scan stage before returning parsed result`() = runTest {
        val streamTransport = object : EdgeTransport {
            override suspend fun postJson(
                path: String,
                body: String,
                headers: Map<String, String>,
            ): EdgeHttpResponse = error("Should use postJsonStream")

            override suspend fun postJsonStream(
                path: String,
                body: String,
                headers: Map<String, String>,
                onLine: suspend (String) -> Unit,
            ): EdgeHttpResponse? {
                assertEquals("/v1/bag/parse", path)
                assertEquals("application/x-ndjson", headers["Accept"])
                onLine("""{"type":"status","stage":"initial"}""")
                onLine("""{"type":"status","stage":"deep_scan"}""")
                onLine(
                    """{"type":"result","data":{"drugs":[{"itemSeq":"202301694","name":"엘탄서방정30밀리그램"}],"dailyCount":2,"totalDays":7,"mealRelation":"식후 30분","contraindicationPairs":[]}}""",
                )
                return null
            }

            override suspend fun get(
                path: String,
                queryParams: Map<String, String>,
                headers: Map<String, String>,
            ): EdgeHttpResponse =
                EdgeHttpResponse(200, """{"items":[]}""")
        }
        val api = PillLightEdgeApi(transport = streamTransport, deviceIdProvider = { "test-device-stream" })
        val stages = mutableListOf<BagScanStage>()

        val parsed = api.parseBagImage(
            imageBytes = ByteArray(32) { 3 },
            onStageChanged = { stages += it },
        )

        assertEquals(listOf(BagScanStage.INITIAL, BagScanStage.DEEP_REANALYSIS), stages)
        assertEquals(1, parsed.drugs.size)
        assertEquals(ItemSeq("202301694"), parsed.drugs.first().itemSeq)
        assertEquals(7, parsed.totalDays)
    }

    @Test
    fun `ndjson streaming error events and premature end map to BagScanException`() = runTest {
        fun streamApi(vararg lines: String): PillLightEdgeApi {
            val transport = object : EdgeTransport {
                override suspend fun postJson(
                    path: String,
                    body: String,
                    headers: Map<String, String>,
                ): EdgeHttpResponse = error("Should use postJsonStream")

                override suspend fun postJsonStream(
                    path: String,
                    body: String,
                    headers: Map<String, String>,
                    onLine: suspend (String) -> Unit,
                ): EdgeHttpResponse? {
                    lines.forEach { onLine(it) }
                    return null
                }

                override suspend fun get(
                    path: String,
                    queryParams: Map<String, String>,
                    headers: Map<String, String>,
                ): EdgeHttpResponse =
                    EdgeHttpResponse(200, """{"items":[]}""")
            }
            return PillLightEdgeApi(transport = transport)
        }

        val err422 = assertFailsWith<BagScanException> {
            streamApi(
                """{"type":"status","stage":"initial"}""",
                """{"type":"status","stage":"deep_scan"}""",
                """{"type":"error","status":422,"error":"no_drugs_detected","message":"약 이름을 찾지 못했어요."}""",
            ).parseBagImage(ByteArray(32) { 4 })
        }
        assertEquals("no_drugs_detected", err422.errorCode)
        assertEquals(false, err422.isSystemFailure)

        val err503 = assertFailsWith<BagScanException> {
            streamApi(
                """{"type":"status","stage":"initial"}""",
                """{"type":"error","status":503,"error":"ai_unavailable","message":"잠시 후 다시 촬영해 주세요."}""",
            ).parseBagImage(ByteArray(32) { 5 })
        }
        assertEquals("ai_unavailable", err503.errorCode)
        assertEquals(true, err503.isSystemFailure)

        val prematureEnd = assertFailsWith<BagScanException> {
            streamApi("""{"type":"status","stage":"initial"}""").parseBagImage(ByteArray(32) { 6 })
        }
        assertEquals("network_error", prematureEnd.errorCode)
        assertEquals(true, prematureEnd.isSystemFailure)
    }

    @Test
    fun `searchDrugs and enrichDrug attach X-Device-Id header`() = runTest {
        var searchHeaders: Map<String, String> = emptyMap()
        var enrichHeaders: Map<String, String> = emptyMap()
        val transport = FakeTransport(
            postHandler = { _, _, headers ->
                enrichHeaders = headers
                EdgeHttpResponse(200, """{"drug":{"itemSeq":"202100001","name":"타이레놀정"},"contraindicationPairs":[]}""")
            },
            getHandler = { _, _, headers ->
                searchHeaders = headers
                EdgeHttpResponse(200, """{"items":[]}""")
            },
        )
        val api = PillLightEdgeApi(transport = transport, deviceIdProvider = { "dev-header-test-1" })
        api.searchDrugs("타이레놀")
        api.enrichDrug(ItemSeq("202100001"), "타이레놀정")
        assertEquals("dev-header-test-1", searchHeaders["X-Device-Id"])
        assertEquals("dev-header-test-1", enrichHeaders["X-Device-Id"])
    }

    @Test
    fun `reportManualCorrection resolves cached correctionToken internally, skips unknown names and ocr targets, and swallows errors`() = runTest {
        var capturedPath: String? = null
        var capturedBody: String? = null
        var capturedDeviceId: String? = null
        var shouldThrow = false
        val transport = FakeTransport(
            postHandler = { path, body, headers ->
                when (path) {
                    "/v1/bag/parse" -> EdgeHttpResponse(
                        statusCode = 200,
                        body = """
                            {
                              "drugs": [
                                { "itemSeq": "ocr_1", "name": "렐만서방전", "ingredientCode": "OCR_1" }
                              ],
                              "dailyCount": 3,
                              "totalDays": 3,
                              "correctionToken": "tok_payload.tok_sig"
                            }
                        """.trimIndent(),
                    )
                    else -> {
                        if (shouldThrow) throw IllegalStateException("network down")
                        capturedPath = path
                        capturedBody = body
                        capturedDeviceId = headers["X-Device-Id"]
                        EdgeHttpResponse(200, """{"ok":true}""")
                    }
                }
            },
        )
        val api = PillLightEdgeApi(transport = transport, deviceIdProvider = { "test-device-corr" })
        val catalog = HybridDrugCatalogRepository(
            localDataSource = InMemoryDrugCatalogLocalDataSource(),
            remoteDataSource = EdgeDrugCatalogRemoteDataSource(api),
        )
        val repo = EdgeBagScannerRepository(
            remoteDataSource = EdgeBagScannerRemoteDataSource(api),
            catalogRepository = catalog,
            demoFallback = LocalDemoBagScannerRepository(catalog),
        )

        val verified = zero.pilllight.core.model.DrugSummary(
            itemSeq = ItemSeq("202301694"),
            name = "엘탄서방정30밀리그램",
            ingredientCode = IngredientCode("M123456"),
        )

        // Before any scan with correctionToken, report must be skipped without network call
        repo.reportManualCorrection("렐만서방전", verified)
        assertEquals(0, transport.postCalls)

        // Scan caches correctionToken internally inside EdgeBagScannerRepository
        repo.stageCapturedBag(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
        repo.scanLatestCapturedBag()
        assertEquals(1, transport.postCalls)

        // Unknown rawName without cached token must be skipped
        repo.reportManualCorrection("다른약이름", verified)
        assertEquals(1, transport.postCalls)

        repo.reportManualCorrection("렐만서방전", verified)
        assertEquals(2, transport.postCalls)
        assertEquals("/v1/ocr/corrections", capturedPath)
        assertEquals("test-device-corr", capturedDeviceId)
        assertEquals(
            """{"rawName":"렐만서방전","matchedItemSeq":"202301694","matchedName":"엘탄서방정30밀리그램","correctionToken":"tok_payload.tok_sig"}""",
            capturedBody,
        )

        // ocr_* target must be ignored
        val unverified = zero.pilllight.core.model.DrugSummary(
            itemSeq = ItemSeq("ocr_1"),
            name = "미확인약",
        )
        repo.reportManualCorrection("렐만서방전", unverified)
        assertEquals(2, transport.postCalls)

        // identical name must be ignored
        repo.reportManualCorrection("엘탄서방정30밀리그램", verified)
        assertEquals(2, transport.postCalls)

        // network error must not propagate
        shouldThrow = true
        repo.reportManualCorrection("렐만서방전", verified)
        assertEquals(3, transport.postCalls)
    }

    @Test
    fun `WAF 429 HTML is reported as system failure retry message while daily_quota_exceeded 429 is user quota`() = runTest {
        val wafTransport = FakeTransport(
            postHandler = { _, _, _ -> EdgeHttpResponse(429, "<html>Rate limited</html>") },
        )
        val wafApi = PillLightEdgeApi(transport = wafTransport, deviceIdProvider = { "dev_waf_test_1" })
        val wafEx = assertFailsWith<BagScanException> { wafApi.parseBagImage(byteArrayOf(1, 2, 3, 4)) }
        assertEquals("http_429", wafEx.errorCode)
        assertEquals(true, wafEx.isSystemFailure)
        assertTrue(wafEx.userMessage.contains("잠시 몰렸어요"))

        val quotaTransport = FakeTransport(
            postHandler = { _, _, _ ->
                EdgeHttpResponse(429, """{"error":"daily_quota_exceeded","message":"오늘 한도 초과"}""")
            },
        )
        val quotaApi = PillLightEdgeApi(transport = quotaTransport, deviceIdProvider = { "dev_quota_test_1" })
        val quotaEx = assertFailsWith<BagScanException> { quotaApi.parseBagImage(byteArrayOf(1, 2, 3, 4)) }
        assertEquals("daily_quota_exceeded", quotaEx.errorCode)
        assertEquals(false, quotaEx.isSystemFailure)
        assertEquals("오늘 한도 초과", quotaEx.userMessage)

        val untrustedJsonTransport = FakeTransport(
            postHandler = { _, _, _ ->
                EdgeHttpResponse(429, """{"message":"English rate limit error"}""")
            },
        )
        val untrustedApi = PillLightEdgeApi(transport = untrustedJsonTransport, deviceIdProvider = { "dev_untrusted_1" })
        val untrustedEx = assertFailsWith<BagScanException> { untrustedApi.parseBagImage(byteArrayOf(1, 2, 3, 4)) }
        assertEquals(true, untrustedEx.isSystemFailure)
        assertTrue(untrustedEx.userMessage.contains("잠시 몰렸어요"))

        assertEquals("https://pilllight-api.zozero94.com", PillLightEdgeConfig.DEFAULT_BASE_URL)
        assertTrue(isValidInstallDeviceId("0123456789abcdef0123456789abcdef"))
        assertEquals(false, isValidInstallDeviceId("short"))
        assertEquals(false, isValidInstallDeviceId("bad id!@#"))
    }

    @Test
    fun `hybrid catalog coordinates local and remote datasources and caches enriched dur rules`() = runTest {
        var remoteCalls = 0
        val local = InMemoryDrugCatalogLocalDataSource()
        val remote = object : DrugCatalogRemoteDataSource {
            override suspend fun searchDrugs(query: String) = emptyList<zero.pilllight.core.model.DrugSummary>()
            override suspend fun enrichDrug(itemSeq: ItemSeq, name: String): RemoteDrugEnrichResult {
                remoteCalls += 1
                return RemoteDrugEnrichResult(
                    drug = zero.pilllight.core.model.DrugSummary(
                        itemSeq = itemSeq,
                        name = name,
                        ingredientCode = IngredientCode("D000456"),
                        ingredientName = "클래리트로마이신",
                    ),
                    contraindicationRules = listOf(
                        RemoteContraindicationRule(
                            codeA = IngredientCode("D000456"),
                            codeB = IngredientCode("D000123"),
                            reason = "횡문근융해증 위험 증가",
                        ),
                    ),
                )
            }
        }
        val catalog = HybridDrugCatalogRepository(localDataSource = local, remoteDataSource = remote)
        val original = zero.pilllight.core.model.DrugSummary(ItemSeq("202199999"), "클래리정")

        val first = catalog.enrichDrugForRegistration(original)
        val second = catalog.enrichDrugForRegistration(original)

        assertEquals(1, remoteCalls)
        assertEquals(first, second)
        assertTrue(catalog.getAllDrugs().any { it.itemSeq == ItemSeq("202199999") && it.ingredientName == "클래리트로마이신" })
        val expectedKey = IngredientCode("D000123") to IngredientCode("D000456")
        assertTrue(expectedKey in local.getContraindicationPairs())
        assertEquals("횡문근융해증 위험 증가", local.getContraindicationReasons()[expectedKey])
    }
}
