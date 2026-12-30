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
}
