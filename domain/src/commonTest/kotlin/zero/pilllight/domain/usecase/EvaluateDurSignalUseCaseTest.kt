package zero.pilllight.domain.usecase

import kotlinx.coroutines.test.runTest
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.DurAlertType
import zero.pilllight.core.model.DurSignal
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.domain.repository.DrugCatalogRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EvaluateDurSignalUseCaseTest {

    private val catalog = object : DrugCatalogRepository {
        override suspend fun getAllDrugs() = emptyList<DrugSummary>()
        override suspend fun getContraindicationPairs() = setOf(
            IngredientCode("INGR_IBUP") to IngredientCode("INGR_ASPI"),
            IngredientCode("") to IngredientCode(""),
        )
    }
    private val useCase = EvaluateDurSignalUseCase(catalog)

    private val loxoprofen = DrugSummary(ItemSeq("1"), "록소프로펜나트륨정 60mg", IngredientCode("INGR_LOXO"), "록소프로펜", "소염진통", "소염 완화")
    private val rebamipide = DrugSummary(ItemSeq("2"), "레바미피드정 100mg", IngredientCode("INGR_REBA"), "레바미피드", "위장보호", "위 보호")
    private val tylenol = DrugSummary(ItemSeq("3"), "타이레놀정 500mg", IngredientCode("INGR_ACET"), "아세트아미노펜", "해열진통", "해열")
    private val codewon = DrugSummary(ItemSeq("4"), "코대원정", IngredientCode("INGR_ACET"), "아세트아미노펜", "감기", "기침·발열")
    private val ibuprofen = DrugSummary(ItemSeq("5"), "이부프로펜정 400mg", IngredientCode("INGR_IBUP"), "이부프로펜", "소염진통", "진통")
    private val aspirin = DrugSummary(ItemSeq("6"), "아스피린프로텍트정 100mg", IngredientCode("INGR_ASPI"), "아스피린", "항혈전", "혈전 예방")
    private val omega3 = DrugSummary(ItemSeq("7"), "오메가3", IngredientCode("INGR_OMEGA3"), "오메가3", "영양제", "혈행 개선")

    @Test
    fun returnsSafeWhenNoOverlapExists() = runTest {
        val result = useCase(
            newDrugs = listOf(loxoprofen, rebamipide),
            existingDrugs = listOf(omega3),
        )
        assertEquals(DurSignal.SAFE, result.overallSignal)
        assertTrue(result.alerts.isEmpty())
    }

    @Test
    fun returnsWarnWhenSameIngredientDuplicatesHouseholdMedicine() = runTest {
        val result = useCase(
            newDrugs = listOf(codewon),
            existingDrugs = listOf(tylenol),
        )
        assertEquals(DurSignal.WARN, result.overallSignal)
        assertEquals(1, result.alerts.size)
        assertEquals(DurAlertType.INGREDIENT_DUPLICATE, result.alerts.first().type)
        assertTrue(result.alerts.first().reason.contains("아세트아미노펜"))
    }

    @Test
    fun dangerContraindicationTakesPriorityOverWarnAndSortsFirst() = runTest {
        val result = useCase(
            newDrugs = listOf(codewon, ibuprofen),
            existingDrugs = listOf(tylenol, aspirin),
        )
        assertEquals(DurSignal.DANGER, result.overallSignal)
        assertEquals(2, result.alerts.size)
        assertEquals(DurSignal.DANGER, result.alerts[0].severity)
        assertEquals(DurAlertType.CONTRAINDICATION, result.alerts[0].type)
        assertEquals(ItemSeq("5"), result.alerts[0].newDrugItemSeq)
        assertEquals("이부프로펜", result.alerts[0].newDrugIngredientName)
        assertEquals("아스피린", result.alerts[0].conflictingDrugIngredientName)
        assertEquals(false, result.alerts[0].isIntraPrescription)
        assertEquals(DurSignal.WARN, result.alerts[1].severity)
        assertEquals(ItemSeq("4"), result.alerts[1].newDrugItemSeq)
        assertEquals("아세트아미노펜", result.alerts[1].newDrugIngredientName)
    }

    @Test
    fun distinctSubclassesLikeExpectorantAndAntihistamineAreSafeWhileSameSubclassWarns() = runTest {
        val erdosteine = DrugSummary(ItemSeq("10"), "엘도신캡슐(에르도스테인)", IngredientCode("INGR_ERDO"), "에르도스테인", "", "진해거담제")
        val levocetirizine = DrugSummary(ItemSeq("11"), "레보코나진정(레보세티리진염산염)", IngredientCode("INGR_LEVO"), "레보세티리진염산염", "항히스타민제", "항히스타민제")
        val chlorpheniramine = DrugSummary(ItemSeq("12"), "페니라민정(클로르페니라민말레산염)", IngredientCode("INGR_CHLO"), "클로르페니라민말레산염", "항히스타민제", "항히스타민제")

        val expectorantResult = useCase(
            newDrugs = listOf(erdosteine),
            existingDrugs = listOf(chlorpheniramine),
        )
        assertEquals(DurSignal.SAFE, expectorantResult.overallSignal)
        assertTrue(expectorantResult.alerts.isEmpty())

        val antihistamineResult = useCase(
            newDrugs = listOf(levocetirizine),
            existingDrugs = listOf(chlorpheniramine),
        )
        assertEquals(DurSignal.WARN, antihistamineResult.overallSignal)
        assertEquals(DurAlertType.EFFICACY_DUPLICATE, antihistamineResult.alerts.single().type)
        assertTrue(antihistamineResult.alerts.single().reason.contains("단기 병용"))
    }

    @Test
    fun mucolyticsWithAntitussiveAreSafeUnlessCombinationSharesSameIngredient() = runTest {
        val copu = DrugSummary(ItemSeq("20"), "코푸정", IngredientCode("MFDS_20"), "덱스트로메토르판브롬화수소산염수화물", "진해거담제", "진해거담제")
        val muteran = DrugSummary(ItemSeq("21"), "뮤테란캡슐200밀리그램(아세틸시스테인)", IngredientCode("MFDS_21"), "아세틸시스테인", "진해거담제", "진해거담제")
        val eldoshine = DrugSummary(ItemSeq("22"), "엘도신캡슐(에르도스테인)", IngredientCode("MFDS_22"), "에르도스테인", "진해거담제", "진해거담제")
        val comboWithAcetylcysteine = DrugSummary(
            ItemSeq("23"),
            "복합기침가래정",
            IngredientCode("MFDS_23"),
            "덱스트로메토르판·아세트아미노펜".replace("아세트아미노펜", "아세틸시스테인"),
            "진해거담제",
            "진해거담제",
        )

        val copuPlusMuteran = useCase(newDrugs = listOf(copu), existingDrugs = listOf(muteran))
        assertEquals(DurSignal.SAFE, copuPlusMuteran.overallSignal)
        assertTrue(copuPlusMuteran.alerts.isEmpty())

        val copuPlusEldoshine = useCase(newDrugs = listOf(copu), existingDrugs = listOf(eldoshine))
        assertEquals(DurSignal.SAFE, copuPlusEldoshine.overallSignal)
        assertTrue(copuPlusEldoshine.alerts.isEmpty())

        val comboOverlap = useCase(newDrugs = listOf(comboWithAcetylcysteine), existingDrugs = listOf(muteran))
        assertEquals(DurSignal.WARN, comboOverlap.overallSignal)
        assertEquals(DurAlertType.INGREDIENT_DUPLICATE, comboOverlap.alerts.single().type)
        assertTrue(comboOverlap.alerts.single().reason.contains("아세틸시스테인"))

        // Two mucolytics together must still warn (only single mucolytic + antitussive is exempted)
        val mucolyticPair = useCase(newDrugs = listOf(muteran), existingDrugs = listOf(eldoshine))
        assertEquals(DurSignal.WARN, mucolyticPair.overallSignal)
        assertEquals(DurAlertType.EFFICACY_DUPLICATE, mucolyticPair.alerts.single().type)

        // Salt-suffixed ingredient matches base ingredient
        val ambroxol = DrugSummary(ItemSeq("24"), "뮤코펙트정", IngredientCode("MFDS_24"), "암브록솔염산염", "진해거담제", "진해거담제")
        val ambroxolBase = DrugSummary(ItemSeq("25"), "암브록솔정", IngredientCode("MFDS_25"), "암브록솔", "진해거담제", "진해거담제")
        val saltOverlap = useCase(newDrugs = listOf(ambroxol), existingDrugs = listOf(ambroxolBase))
        assertEquals(DurSignal.WARN, saltOverlap.overallSignal)
        assertEquals(DurAlertType.INGREDIENT_DUPLICATE, saltOverlap.alerts.single().type)
    }

    @Test
    fun healthFunctionalFoodsWithSameManufacturerDoNotTriggerIngredientDuplicate() = runTest {
        val lactofit = DrugSummary(ItemSeq("HTFS_1001"), "종근당건강 락토핏", IngredientCode("HTFS_1001"), "(주)종근당건강", "영양제", "장 건강")
        val omega3 = DrugSummary(ItemSeq("HTFS_1002"), "종근당건강 오메가3", IngredientCode("HTFS_1002"), "(주)종근당건강", "영양제", "혈행 개선")
        val result = useCase(newDrugs = listOf(lactofit), existingDrugs = listOf(omega3))
        assertEquals(DurSignal.SAFE, result.overallSignal)
        assertTrue(result.alerts.isEmpty())
    }

    @Test
    fun blankIngredientCodeDoesNotFalsePositiveAndStillDetectsTokenOverlap() = runTest {
        val drugA = DrugSummary(ItemSeq("ocr_a"), "미확인약A", IngredientCode(""), "성분가", "", "처방약")
        val drugB = DrugSummary(ItemSeq("ocr_b"), "미확인약B", IngredientCode(""), "성분나", "", "처방약")
        val safeResult = useCase(newDrugs = listOf(drugA), existingDrugs = listOf(drugB))
        assertEquals(DurSignal.SAFE, safeResult.overallSignal)
        assertTrue(safeResult.alerts.isEmpty())

        val overlapA = DrugSummary(ItemSeq("ocr_c"), "해열약C", IngredientCode(""), "아세트아미노펜", "", "처방약")
        val overlapB = DrugSummary(ItemSeq("ocr_d"), "감기약D", IngredientCode(""), "아세트아미노펜", "", "처방약")
        val warnResult = useCase(newDrugs = listOf(overlapA), existingDrugs = listOf(overlapB))
        assertEquals(DurSignal.WARN, warnResult.overallSignal)
        assertEquals(DurAlertType.INGREDIENT_DUPLICATE, warnResult.alerts.single().type)
        assertTrue(warnResult.alerts.single().reason.contains("아세트아미노펜"))
    }

    @Test
    fun intraBagDuplicateIngredientWarnsWhileDistinctSameEfficacyStaysSafe() = runTest {
        val dupResult = useCase(newDrugs = listOf(tylenol, codewon), existingDrugs = emptyList())
        assertEquals(DurSignal.WARN, dupResult.overallSignal)
        assertEquals(1, dupResult.alerts.size)
        val alert = dupResult.alerts.single()
        assertEquals(DurAlertType.INGREDIENT_DUPLICATE, alert.type)
        assertTrue(alert.isIntraPrescription)
        assertTrue(alert.reason.contains("아세트아미노펜"))

        val levocetirizine = DrugSummary(ItemSeq("11"), "레보코나진정", IngredientCode("INGR_LEVO"), "레보세티리진", "항히스타민제", "항히스타민제")
        val chlorpheniramine = DrugSummary(ItemSeq("12"), "페니라민정", IngredientCode("INGR_CHLO"), "클로르페니라민", "항히스타민제", "항히스타민제")
        val sameClassResult = useCase(newDrugs = listOf(levocetirizine, chlorpheniramine), existingDrugs = emptyList())
        assertEquals(DurSignal.SAFE, sameClassResult.overallSignal)
        assertTrue(sameClassResult.alerts.isEmpty())
    }

    @Test
    fun detectsCompositePipeIngredientContraindicationWithMfdsReasonAndIgnoresDurNone() = runTest {
        val reasonCatalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs() = emptyList<DrugSummary>()
            override suspend fun getContraindicationPairs() = setOf(
                IngredientCode("D000222") to IngredientCode("D000999"),
            )
            override suspend fun getContraindicationReasons() = mapOf(
                (IngredientCode("D000222") to IngredientCode("D000999")) to "고칼륨혈증 위험",
            )
        }
        val customUseCase = EvaluateDurSignalUseCase(reasonCatalog)
        val composite = DrugSummary(
            itemSeq = ItemSeq("201905956"),
            name = "트루셋정40/5/12.5밀리그램",
            ingredientCode = IngredientCode("D000111|D000222"),
            ingredientName = "암로디핀·텔미사르탄",
        )
        val partner = DrugSummary(
            itemSeq = ItemSeq("201000001"),
            name = "스피로닥톤정",
            ingredientCode = IngredientCode("D000999"),
            ingredientName = "스피로노락톤",
        )
        val result = customUseCase(newDrugs = listOf(composite), existingDrugs = listOf(partner))
        assertEquals(DurSignal.DANGER, result.overallSignal)
        assertEquals(DurAlertType.CONTRAINDICATION, result.alerts.single().type)
        assertTrue(result.alerts.single().reason.contains("고칼륨혈증 위험"))

        val cleanA = DrugSummary(ItemSeq("1"), "깔끔약A", IngredientCode("DUR_NONE_1"), "성분가")
        val cleanB = DrugSummary(ItemSeq("2"), "깔끔약B", IngredientCode("DUR_NONE_1"), "성분나")
        val cleanCatalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs() = emptyList<DrugSummary>()
            override suspend fun getContraindicationPairs() = setOf(
                IngredientCode("DUR_NONE_1") to IngredientCode("DUR_NONE_2"),
            )
        }
        val cleanUseCase = EvaluateDurSignalUseCase(cleanCatalog)
        // Same DUR_NONE_1 code across different products must NOT trigger INGREDIENT_DUPLICATE
        assertEquals(DurSignal.SAFE, cleanUseCase(listOf(cleanA), listOf(cleanB)).overallSignal)
        // Even if a synthetic DUR_NONE_* pair existed in catalog, CONTRAINDICATION must NOT trigger
        val cleanC = DrugSummary(ItemSeq("3"), "깔끔약C", IngredientCode("DUR_NONE_2"), "성분다")
        assertEquals(DurSignal.SAFE, cleanUseCase(listOf(cleanA), listOf(cleanC)).overallSignal)
    }

    @Test
    fun detectsIdenticalHtfsDuplicateAndSingleOverlappingIngredientInCompositeAndPicksDetailedReason() = runTest {
        val omegaA = DrugSummary(ItemSeq("HTFS_100"), "오메가3 프리미엄", IngredientCode("HTFS_100"), "제조사A", "영양제")
        val omegaB = DrugSummary(ItemSeq("HTFS_100"), "오메가3 프리미엄", IngredientCode("HTFS_100"), "제조사A", "영양제")
        val sameSupResult = useCase(listOf(omegaA), listOf(omegaB))
        assertEquals(DurSignal.WARN, sameSupResult.overallSignal)
        assertEquals(DurAlertType.INGREDIENT_DUPLICATE, sameSupResult.alerts.single().type)

        val comboA = DrugSummary(ItemSeq("201"), "혈압복합A", IngredientCode("D000111|D000222"), "암로디핀·텔미사르탄")
        val singleB = DrugSummary(ItemSeq("202"), "텔미정", IngredientCode("D000222"), "텔미사르탄")
        val comboDupResult = useCase(listOf(comboA), listOf(singleB))
        assertEquals(DurSignal.WARN, comboDupResult.overallSignal)
        assertTrue(comboDupResult.alerts.single().reason.startsWith("텔미사르탄 성분이"))

        val multiPairCatalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs() = emptyList<DrugSummary>()
            override suspend fun getContraindicationPairs() = setOf(
                IngredientCode("D000111") to IngredientCode("D000888"),
                IngredientCode("D000222") to IngredientCode("D000999"),
            )
            override suspend fun getContraindicationReasons() = mapOf(
                (IngredientCode("D000111") to IngredientCode("D000888")) to "",
                (IngredientCode("D000999") to IngredientCode("D000222")) to "상세 부작용 사유",
            )
        }
        val multiUseCase = EvaluateDurSignalUseCase(multiPairCatalog)
        val partnerCombo = DrugSummary(ItemSeq("203"), "상대복합", IngredientCode("D000888|D000999"), "성분X·성분Y")
        val multiResult = multiUseCase(listOf(comboA), listOf(partnerCombo))
        assertEquals(DurSignal.DANGER, multiResult.overallSignal)
        assertTrue(multiResult.alerts.single().reason.contains("상세 부작용 사유"))
    }

    @Test
    fun manualCustomDrugProducesNoFalsePositiveDurAlerts() = runTest {
        val catalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs() = emptyList<DrugSummary>()
            override suspend fun getContraindicationPairs() = setOf(
                IngredientCode("MANUAL_abc") to IngredientCode("D000111"),
                IngredientCode("manual_abc") to IngredientCode("D000111"),
            )
        }
        val useCase = EvaluateDurSignalUseCase(catalog)
        val existing = DrugSummary(
            itemSeq = ItemSeq("202100001"),
            name = "기존약",
            ingredientCode = IngredientCode("D000111"),
            ingredientName = "아세트아미노펜",
            efficacyGroup = "해열진통",
        )
        val manualUpper = DrugSummary(
            itemSeq = ItemSeq("manual_abc1"),
            name = "해외직구 감기약",
            ingredientCode = IngredientCode("MANUAL_abc"),
            ingredientName = "",
            efficacyGroup = "",
            oneLineEfficacy = "직접 입력한 약",
            drugClass = "직접 입력",
        )
        val manualLower = DrugSummary(
            itemSeq = ItemSeq("manual_abc2"),
            name = "해외직구 진통제",
            ingredientCode = IngredientCode("manual_abc"),
            ingredientName = "",
            efficacyGroup = "",
            oneLineEfficacy = "직접 입력한 약",
            drugClass = "직접 입력",
        )
        val manualBlankA = DrugSummary.manualCustom(name = "직접약A", token = "blank1")
        val manualBlankB = DrugSummary.manualCustom(name = "직접약B", token = "blank2")

        // MANUAL_ / manual_ synthetic codes must be ignored for both contraindication and duplicate checks
        val crossResult = useCase(listOf(manualUpper), listOf(existing, manualLower))
        assertEquals(DurSignal.SAFE, crossResult.overallSignal)
        assertTrue(crossResult.alerts.isEmpty())

        val intraResult = useCase(listOf(manualBlankA, manualBlankB), emptyList())
        assertEquals(DurSignal.SAFE, intraResult.overallSignal)
        assertTrue(intraResult.alerts.isEmpty())
    }

    @Test
    fun detectsIntraBagAndCrossBagNsaidAndStatinDuplicatesIncludingEnglishIngredients() = runTest {
        val pelubi = DrugSummary(ItemSeq("201501350"), "펠루비서방정(펠루비프로펜)", IngredientCode("D000206"), "펠루비프로펜", "비스테로이드성 소염제")
        val diburufen = DrugSummary(ItemSeq("200302482"), "디부루펜정400밀리그램(덱시부프로펜디.씨)", IngredientCode("D000086"), "덱시부프로펜", "")
        val celebrex = DrugSummary(ItemSeq("200603815"), "쎄레브렉스캡슐100밀리그램(세레콕시브)", IngredientCode("D000138"), "세레콕시브", "비스테로이드성 소염제")
        val acetaminophen = DrugSummary(ItemSeq("199601312"), "삼남아세트아미노펜정500밀리그람", IngredientCode("D000147"), "아세트아미노펜", "아닐리드계 해열진통제")
        val ibufen = DrugSummary(ItemSeq("198800776"), "이부펜정400mg(이부프로펜)", IngredientCode("D000363"), "이부프로펜", "비스테로이드성 소염제")
        val loxco = DrugSummary(ItemSeq("201502705"), "록스코정(록소프로펜나트륨수화물)", IngredientCode("D000525"), "록소프로펜나트륨수화물", "비스테로이드성 소염제")
        val atojet = DrugSummary(ItemSeq("201500367"), "아토젯정10/10밀리그램", IngredientCode("DUR_NONE_201500367"), "Atorvastatin Calcium Trihydrate·Ezetimibe", "")
        val lipitor = DrugSummary(ItemSeq("200410090"), "리피토정10밀리그램(아토르바스타틴칼슘삼수화물)", IngredientCode("D000152"), "아토르바스타틴칼슘삼수화물", "HMG-CoA 환원효소 저해제")

        // 펠루비서방정 + 디부루펜정 (both intra and cross bag)
        val pelubiDibuIntra = useCase(listOf(pelubi, diburufen), emptyList())
        assertEquals(DurSignal.WARN, pelubiDibuIntra.overallSignal)
        assertEquals(DurAlertType.EFFICACY_DUPLICATE, pelubiDibuIntra.alerts.single().type)
        val pelubiDibuCross = useCase(listOf(pelubi), listOf(diburufen))
        assertEquals(DurSignal.WARN, pelubiDibuCross.overallSignal)

        // 쎄레브렉스 + 펠루비서방정
        assertEquals(DurSignal.WARN, useCase(listOf(celebrex, pelubi), emptyList()).overallSignal)

        // 디부루펜정 + 삼남아세트아미노펜 + 이부펜정 -> ONLY NSAIDs pair warns, never acetaminophen
        val tripleResult = useCase(listOf(diburufen, acetaminophen, ibufen), emptyList())
        assertEquals(DurSignal.WARN, tripleResult.overallSignal)
        assertEquals(1, tripleResult.alerts.size)
        val nsaidAlert = tripleResult.alerts.single()
        assertEquals(DurAlertType.EFFICACY_DUPLICATE, nsaidAlert.type)
        assertTrue(setOf(nsaidAlert.newDrugItemSeq, nsaidAlert.conflictingDrugItemSeq) == setOf(diburufen.itemSeq, ibufen.itemSeq))

        // 이부펜정 + 록스코정
        assertEquals(DurSignal.WARN, useCase(listOf(ibufen, loxco), emptyList()).overallSignal)
        assertEquals(DurSignal.WARN, useCase(listOf(ibufen), listOf(loxco)).overallSignal)

        // 아토젯정(영문) + 리피토정(한글) -> ingredient duplicate with Korean label
        val statinResult = useCase(listOf(atojet), listOf(lipitor))
        assertEquals(DurSignal.WARN, statinResult.overallSignal)
        assertEquals(DurAlertType.INGREDIENT_DUPLICATE, statinResult.alerts.single().type)
        assertTrue(statinResult.alerts.single().reason.contains("아토르바스타틴"))
    }

    @Test
    fun detectsAllReportedContraindicationPairsAsDanger() = runTest {
        val reportedCatalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs() = emptyList<DrugSummary>()
            override suspend fun getContraindicationPairs() = setOf(
                IngredientCode("D000297") to IngredientCode("D000373"), // 돔페리돈 + 클래리트로마이신
                IngredientCode("D000246") to IngredientCode("D000498"), // 실데나필 + 니트로글리세린
                IngredientCode("D000758") to IngredientCode("D000158"), // 이소트레티노인 + 독시사이클린
                IngredientCode("D000139") to IngredientCode("D000084"), // 셀레길린 + 다폭세틴
            )
        }
        val reportedUseCase = EvaluateDurSignalUseCase(reportedCatalog)
        val pairs = listOf(
            DrugSummary(ItemSeq("1"), "모렘정", IngredientCode("D000297"), "돔페리돈") to
                DrugSummary(ItemSeq("2"), "클래리시드정", IngredientCode("D000373"), "클래리트로마이신"),
            DrugSummary(ItemSeq("3"), "팔팔정50mg", IngredientCode("D000246"), "실데나필") to
                DrugSummary(ItemSeq("4"), "하나니트로글리세린", IngredientCode("D000498"), "니트로글리세린"),
            DrugSummary(ItemSeq("5"), "이소티논", IngredientCode("D000758"), "이소트레티노인") to
                DrugSummary(ItemSeq("6"), "독시사이클린", IngredientCode("D000158"), "독시사이클린"),
            DrugSummary(ItemSeq("7"), "마오비정(셀레길린)", IngredientCode("D000139"), "셀레길린") to
                DrugSummary(ItemSeq("8"), "프릴리지정(다폭세틴)", IngredientCode("D000084"), "다폭세틴"),
        )
        for ((a, b) in pairs) {
            val cross = reportedUseCase(listOf(a), listOf(b))
            assertEquals(DurSignal.DANGER, cross.overallSignal, "Expected DANGER for ${a.name} + ${b.name}")
            val intra = reportedUseCase(listOf(a, b), emptyList())
            assertEquals(DurSignal.DANGER, intra.overallSignal, "Expected intra DANGER for ${a.name} + ${b.name}")
        }
    }

    @Test
    fun regressionMatrixMatchesExpectedSignalsForReportedAndAuditCases() = runTest {
        data class RegressionPairCase(
            val label: String,
            val first: DrugSummary,
            val second: DrugSummary,
            val expectedSignal: DurSignal,
        )

        // Mirrors post-fix D1 rules (D000147 bystander pairs excluded, clinical supplements retained)
        val auditCatalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs() = emptyList<DrugSummary>()
            override suspend fun getContraindicationPairs() = setOf(
                IngredientCode("D000139") to IngredientCode("D000773"), // 셀레길린 + 트라마돌
                IngredientCode("D000035") to IngredientCode("D000139"), // 에스시탈로프람 + 셀레길린
                IngredientCode("D000527") to IngredientCode("D000712"), // 리바록사반 + 리토나비르
                IngredientCode("D000246") to IngredientCode("D001723"), // 실데나필 + 이소소르비드이질산염
                IngredientCode("D000297") to IngredientCode("D000373"), // 돔페리돈 + 클래리트로마이신
                IngredientCode("D000297") to IngredientCode("D000769"), // 돔페리돈 + 케토코나졸
            )
        }
        val auditUseCase = EvaluateDurSignalUseCase(auditCatalog)

        val cases = listOf(
            RegressionPairCase(
                label = "타이레놀정500mg + 마오비정 -> SAFE (D000147 오탐 차단)",
                first = DrugSummary(ItemSeq("202106092"), "타이레놀정500밀리그람", IngredientCode("D000147"), "아세트아미노펜"),
                second = DrugSummary(ItemSeq("200100001"), "마오비정(셀레길린염산염)", IngredientCode("D000139"), "셀레길린"),
                expectedSignal = DurSignal.SAFE,
            ),
            RegressionPairCase(
                label = "타이레놀정500mg + 메토트렉세이트 -> SAFE (D000147 오탐 차단)",
                first = DrugSummary(ItemSeq("202106092"), "타이레놀정500밀리그람", IngredientCode("D000147"), "아세트아미노펜"),
                second = DrugSummary(ItemSeq("200100002"), "메토트렉세이트정", IngredientCode("D000716"), "메토트렉세이트"),
                expectedSignal = DurSignal.SAFE,
            ),
            RegressionPairCase(
                label = "울트라셋정(복합 트라마돌) + 마오비정 -> DANGER",
                first = DrugSummary(ItemSeq("200400001"), "울트라셋정", IngredientCode("D000147|D000773"), "아세트아미노펜·트라마돌"),
                second = DrugSummary(ItemSeq("200100001"), "마오비정(셀레길린염산염)", IngredientCode("D000139"), "셀레길린"),
                expectedSignal = DurSignal.DANGER,
            ),
            RegressionPairCase(
                label = "크린조 + 팔팔정50mg -> SAFE (stale 오염 제거)",
                first = DrugSummary(ItemSeq("198400096"), "크린조(염화나트륨)", IngredientCode("DUR_NONE_198400096"), "염화나트륨"),
                second = DrugSummary(ItemSeq("201203612"), "팔팔정50밀리그램", IngredientCode("D000246"), "실데나필"),
                expectedSignal = DurSignal.SAFE,
            ),
            RegressionPairCase(
                label = "니조랄2%액(외용) + 모렘정 -> SAFE (외용 케토코나졸 제외)",
                first = DrugSummary(ItemSeq("201802157"), "니조랄2%액(케토코나졸)", IngredientCode("DUR_NONE_201802157"), "케토코나졸"),
                second = DrugSummary(ItemSeq("200500001"), "모렘정(돔페리돈)", IngredientCode("D000297"), "돔페리돈"),
                expectedSignal = DurSignal.SAFE,
            ),
            RegressionPairCase(
                label = "마오비정 + 렉사프로정 -> DANGER (임상 보강)",
                first = DrugSummary(ItemSeq("200100001"), "마오비정(셀레길린염산염)", IngredientCode("D000139"), "셀레길린"),
                second = DrugSummary(ItemSeq("200500002"), "렉사프로정10밀리그램", IngredientCode("D000035"), "에스시탈로프람"),
                expectedSignal = DurSignal.DANGER,
            ),
            RegressionPairCase(
                label = "한화리바록사반정20mg + 팍스로비드정 -> DANGER",
                first = DrugSummary(ItemSeq("202001861"), "한화리바록사반정20밀리그램", IngredientCode("D000527"), "리바록사반"),
                second = DrugSummary(ItemSeq("202200001"), "팍스로비드정", IngredientCode("D000712|D001650"), "리토나비르·니르마트렐비르"),
                expectedSignal = DurSignal.DANGER,
            ),
            RegressionPairCase(
                label = "부광이소맥지속성캡슐 + 팔팔정50mg -> DANGER",
                first = DrugSummary(ItemSeq("198300603"), "부광이소맥지속성캡슐", IngredientCode("D001723"), "이소소르비드이질산염"),
                second = DrugSummary(ItemSeq("201203612"), "팔팔정50밀리그램", IngredientCode("D000246"), "실데나필"),
                expectedSignal = DurSignal.DANGER,
            ),
            RegressionPairCase(
                label = "광동클래리트로마이신건조시럽 + 모렘정 -> DANGER",
                first = DrugSummary(ItemSeq("201206325"), "광동클래리트로마이신건조시럽125mg/5mL", IngredientCode("D000373"), "클래리트로마이신"),
                second = DrugSummary(ItemSeq("200500001"), "모렘정(돔페리돈)", IngredientCode("D000297"), "돔페리돈"),
                expectedSignal = DurSignal.DANGER,
            ),
        )

        for (tc in cases) {
            val cross = auditUseCase(listOf(tc.first), listOf(tc.second))
            assertEquals(tc.expectedSignal, cross.overallSignal, "Cross-bag mismatch: ${tc.label}")
            val intra = auditUseCase(listOf(tc.first, tc.second), emptyList())
            assertEquals(tc.expectedSignal, intra.overallSignal, "Intra-bag mismatch: ${tc.label}")
        }
    }

    @Test
    fun clearsLegacyBroadGroupsMapsAliasesMatchesBidirectionallyAndExcludesTopicalKetoconazole() = runTest {
        val catalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs() = emptyList<DrugSummary>()
            override suspend fun getContraindicationPairs() = setOf(
                IngredientCode("D000297") to IngredientCode("D000769"),
            )
        }
        val uc = EvaluateDurSignalUseCase(catalog)

        // Legacy alias ("소염진통" == "비스테로이드성 소염제") & legacy broad group cleared -> NSAID inferred
        val oldLoxo = DrugSummary(ItemSeq("1"), "록소정", IngredientCode("D000525"), "록소프로펜", "소염진통")
        val oldBroadIbufen = DrugSummary(ItemSeq("2"), "이부펜정", IngredientCode("D000363"), "이부프로펜", "기타의 중추신경용약")
        assertEquals(DurSignal.WARN, uc(listOf(oldLoxo, oldBroadIbufen), emptyList()).overallSignal)

        // Bidirectional token overlap (bracket-only A vs ingredientName B)
        val bracketOnly = DrugSummary(ItemSeq("3"), "디부루펜정(덱시부프로펜)", IngredientCode("DUR_NONE_3"), "")
        val plainIngr = DrugSummary(ItemSeq("4"), "다른약", IngredientCode("DUR_NONE_4"), "덱시부프로펜")
        assertEquals(DurSignal.WARN, uc(listOf(bracketOnly), listOf(plainIngr)).overallSignal)
        assertEquals(DurSignal.WARN, uc(listOf(plainIngr), listOf(bracketOnly)).overallSignal)

        // Defense-in-depth: old Room topical ketoconazole with stale D000769 must not trigger DANGER
        val oldNizoral = DrugSummary(ItemSeq("201802157"), "니조랄2%액(케토코나졸)", IngredientCode("D000769"), "케토코나졸")
        val morem = DrugSummary(ItemSeq("200500001"), "모렘정(돔페리돈)", IngredientCode("D000297"), "돔페리돈")
        assertEquals(DurSignal.SAFE, uc(listOf(oldNizoral), listOf(morem)).overallSignal)

        // evaluateActiveGroups computes cautions, blockedMergePairs, and DANGER > WARN priority in one pass
        val summary = uc.evaluateActiveGroups(
            mapOf(
                zero.pilllight.core.model.CardGroupId("g-warn") to listOf(oldLoxo, oldBroadIbufen),
                zero.pilllight.core.model.CardGroupId("g-a") to listOf(morem),
                zero.pilllight.core.model.CardGroupId("g-b") to listOf(
                    DrugSummary(ItemSeq("9"), "케토정", IngredientCode("D000769"), "케토코나졸"),
                ),
            ),
        )
        assertEquals(DurSignal.WARN, summary.cautionByGroupId[zero.pilllight.core.model.CardGroupId("g-warn")])
        assertEquals(DurSignal.DANGER, summary.cautionByGroupId[zero.pilllight.core.model.CardGroupId("g-a")])
        assertEquals(DurSignal.DANGER, summary.topAlert?.severity)
        assertTrue(summary.blockedMergePairs.contains(zero.pilllight.core.model.CardGroupId("g-a") to zero.pilllight.core.model.CardGroupId("g-b")))
    }
}
