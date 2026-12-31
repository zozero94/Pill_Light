package zero.pilllight.feature.durresult

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.CapturedBagImage
import zero.pilllight.core.model.BagScanStage
import zero.pilllight.core.model.DosageSchedule
import zero.pilllight.core.model.BagDrugRef
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.DurSignal
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.FirstDoseSlot
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.ScannedDrugDosage
import zero.pilllight.core.model.ScannedPrescription
import zero.pilllight.core.testing.FakeAlarmScheduler
import zero.pilllight.core.testing.FakeBagScannerRepository
import zero.pilllight.core.testing.FakeClockProvider
import zero.pilllight.core.testing.FakeDrugCatalogRepository
import zero.pilllight.core.testing.FakeMedicationRepository
import zero.pilllight.domain.repository.MedicationRepository
import zero.pilllight.domain.repository.BagScannerRepository
import zero.pilllight.domain.usecase.EvaluateDurSignalUseCase
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DurResultViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun rouletteSpinToSettledSlotSwitchAndAlarmRegistrationFlow() = runTest(dispatcher) {
        val sampleDrug = DrugSummary(ItemSeq("1"), "록소프로펜나트륨정 60mg", IngredientCode("INGR_LOXO"), "록소프로펜", "소염진통", "소염 완화")
        val scanner = FakeBagScannerRepository(ScannedPrescription(listOf(sampleDrug), dailyCount = 3, totalDays = 3))
        val medRepo = FakeMedicationRepository()
        val alarmScheduler = FakeAlarmScheduler()
        val clock = FakeClockProvider(epochMinutes = EpochMinute(12 * 60L + 20L), hour = 12, minute = 20)

        val vm = DurResultViewModel(
            bagScannerRepository = scanner,
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = alarmScheduler,
            clockProvider = clock,
        )

        assertTrue(vm.state.value.phase is DurAnalysisPhase.Idle)
        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()

        assertTrue(vm.state.value.phase is DurAnalysisPhase.SpinningToResult)
        assertTrue(vm.state.value.isRouletteSpinning)
        assertEquals(DurSignal.SAFE, vm.state.value.durResult.overallSignal)
        assertEquals(FirstDoseSlot.IMMEDIATE_CURRENT_MEAL, vm.state.value.selectedSlot)
        assertTrue(vm.state.value.recommendation!!.showProximityTooltip)
        assertTrue(vm.state.value.isTooltipVisible)

        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Settled)
        assertFalse(vm.state.value.isRouletteSpinning)

        vm.onIntent(DurResultIntent.SelectFirstDoseSlot(FirstDoseSlot.TODAY_DINNER))
        assertEquals(FirstDoseSlot.TODAY_DINNER, vm.state.value.selectedSlot)
        assertEquals("오늘 저녁(1회)", vm.state.value.alarmPlan!!.firstDoseLabel)
        assertFalse(vm.state.value.isTooltipVisible)

        vm.onIntent(DurResultIntent.ConfirmRegisterAlarms)
        advanceUntilIdle()

        assertEquals(1, alarmScheduler.scheduledPlans.size)
        assertEquals(9, alarmScheduler.scheduledPlans.first().second.totalDoses)
        assertEquals(1, medRepo.getActiveMedications().size)
        assertEquals(DurResultEffect.AlarmsRegistered(9), vm.effect.first())
    }

    @Test
    fun dismissTooltipHidesBubbleWithoutChangingSelectedSlot() = runTest(dispatcher) {
        val sampleDrug = DrugSummary(ItemSeq("1"), "록소프로펜나트륨정 60mg", IngredientCode("INGR_LOXO"), "록소프로펜", "소염진통", "소염 완화")
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(ScannedPrescription(listOf(sampleDrug), dailyCount = 3, totalDays = 3)),
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L + 20L), hour = 10, minute = 20),
        )

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()

        assertEquals(FirstDoseSlot.IMMEDIATE_CURRENT_MEAL, vm.state.value.selectedSlot)
        assertTrue(vm.state.value.isTooltipVisible)

        vm.onIntent(DurResultIntent.DismissTooltip)

        assertFalse(vm.state.value.isTooltipVisible)
        assertEquals(FirstDoseSlot.IMMEDIATE_CURRENT_MEAL, vm.state.value.selectedSlot)
    }

    @Test
    fun nonProximityHourKeepsTooltipHidden() = runTest(dispatcher) {
        val sampleDrug = DrugSummary(ItemSeq("1"), "록소프로펜나트륨정 60mg", IngredientCode("INGR_LOXO"), "록소프로펜", "소염진통", "소염 완화")
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(ScannedPrescription(listOf(sampleDrug), dailyCount = 3, totalDays = 3)),
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(15 * 60L), hour = 15, minute = 0),
        )

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()

        assertFalse(vm.state.value.recommendation!!.showProximityTooltip)
        assertFalse(vm.state.value.isTooltipVisible)
    }

    @Test
    fun scanFailureStopsRouletteShowsErrorAndRetryKeepsFailedPhase() = runTest(dispatcher) {
        val failingScanner = object : BagScannerRepository {
            override suspend fun scanLatestCapturedBag(
                onStageChanged: (BagScanStage) -> Unit,
            ): ScannedPrescription {
                throw IllegalStateException("약봉투에서 약 이름을 찾지 못했어요.")
            }
        }
        val vm = DurResultViewModel(
            bagScannerRepository = failingScanner,
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()

        assertTrue(vm.state.value.phase is DurAnalysisPhase.Failed)
        assertFalse(vm.state.value.isRouletteSpinning)
        assertEquals("약봉투에서 약 이름을 찾지 못했어요.", vm.state.value.errorMessage)
        assertEquals(
            DurResultEffect.ScanFailed(errorCode = "illegalstateexception", isSystemFailure = true),
            vm.effect.first(),
        )

        vm.onIntent(DurResultIntent.RetryCapture)
        advanceUntilIdle()
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Failed)
        assertFalse(vm.state.value.isRouletteSpinning)
        assertEquals(DurResultEffect.NavigateBackToCamera(leaveCurrentResult = false), vm.effect.first())
    }

    @Test
    fun conflictFlowFiltersOutConflictingDrugsWhenRegisteringSafeOnlyAlarms() = runTest(dispatcher) {
        val aspirin = DrugSummary(ItemSeq("6"), "아스피린프로텍트정 100mg", IngredientCode("INGR_ASPI"), "아스피린", "항혈전", "혈전 예방")
        val tylenol = DrugSummary(ItemSeq("3"), "타이레놀정 500mg", IngredientCode("INGR_ACET"), "아세트아미노펜", "해열진통", "해열")
        val ibuprofen = DrugSummary(ItemSeq("5"), "이부프로펜정 400mg", IngredientCode("INGR_IBUP"), "이부프로펜", "소염진통", "진통")
        val codewon = DrugSummary(ItemSeq("4"), "코대원정", IngredientCode("INGR_ACET"), "아세트아미노펜", "감기", "기침·발열")
        val rebamipide = DrugSummary(ItemSeq("2"), "레바미피드정 100mg", IngredientCode("INGR_REBA"), "레바미피드", "위장보호", "위 보호")

        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(MedicationId("existing-1"), aspirin, DosageSchedule.Scheduled(1, 10, 10, EpochMinute(1000L))),
                ActiveMedication(MedicationId("existing-2"), tylenol, DosageSchedule.Scheduled(1, 10, 10, EpochMinute(1000L))),
            ),
        )
        val alarmScheduler = FakeAlarmScheduler()
        val catalog = FakeDrugCatalogRepository(
            contraindications = setOf(IngredientCode("INGR_IBUP") to IngredientCode("INGR_ASPI")),
        )
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(listOf(ibuprofen, codewon, rebamipide), dailyCount = 3, totalDays = 3),
            ),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(catalog),
            alarmScheduler = alarmScheduler,
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(12 * 60L + 20L), hour = 12, minute = 20),
        )

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()

        assertTrue(vm.state.value.hasConflicts)
        assertTrue(vm.state.value.hasDanger)
        assertTrue(vm.state.value.hasWarn)
        assertEquals(2, vm.state.value.conflictingDrugCount)
        assertEquals(listOf("레바미피드정 100mg"), vm.state.value.safeDrugs.map { it.name })

        vm.onIntent(DurResultIntent.ConfirmRegisterAlarms)
        advanceUntilIdle()

        val savedNames = medRepo.getActiveMedications().map { it.drug.name }
        assertEquals(3, savedNames.size)
        assertTrue("레바미피드정 100mg" in savedNames)
        assertFalse("이부프로펜정 400mg" in savedNames)
        assertFalse("코대원정" in savedNames)
        assertEquals(DurResultEffect.AlarmsRegistered(9), vm.effect.first())
    }

    @Test
    fun dismissWithoutAlarmsEmitsDismissedWithoutSavingMedications() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val alarmScheduler = FakeAlarmScheduler()
        val sampleDrug = DrugSummary(ItemSeq("1"), "록소프로펜나트륨정 60mg", IngredientCode("INGR_LOXO"), "록소프로펜", "소염진통", "소염 완화")
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(ScannedPrescription(listOf(sampleDrug), dailyCount = 3, totalDays = 3)),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = alarmScheduler,
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()

        vm.onIntent(DurResultIntent.DismissWithoutAlarms)
        advanceUntilIdle()

        assertTrue(medRepo.getActiveMedications().isEmpty())
        assertTrue(alarmScheduler.scheduledPlans.isEmpty())
        assertEquals(DurResultEffect.Dismissed, vm.effect.first())
    }

    @Test
    fun removeWrongRecognizedDrugReevaluatesDurAndTurnsSignalSafe() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val existingTylenol = DrugSummary(ItemSeq("202100001"), "타이레놀정 500mg", IngredientCode("INGR_ACET"), "아세트아미노펜", "해열진통", "해열")
        medRepo.addMedications(
            listOf(ActiveMedication(MedicationId("m1"), existingTylenol, DosageSchedule.Scheduled(1, 3, 3, EpochMinute(100L)))),
        )
        val phantomTylenol = DrugSummary(ItemSeq("202106092"), "타이레놀정500밀리그람", IngredientCode("INGR_ACET"), "아세트아미노펜", "해열진통", "해열")
        val realDrug = DrugSummary(ItemSeq("197000049"), "셉트린정", IngredientCode("INGR_TMP"), "트리메토프림·설파메톡사졸", "항균제", "항균")
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(listOf(phantomTylenol, realDrug), dailyCount = 3, totalDays = 3),
            ),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(12 * 60L), hour = 12, minute = 0),
        )

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        assertEquals(DurSignal.WARN, vm.state.value.durResult.overallSignal)

        vm.onIntent(DurResultIntent.RemoveRecognizedDrug(ItemSeq("202106092")))
        advanceUntilIdle()

        assertEquals(DurSignal.SAFE, vm.state.value.durResult.overallSignal)
        assertEquals(listOf("셉트린정"), vm.state.value.prescription?.drugs?.map { it.name })
        assertEquals(
            DurResultEffect.WrongDrugRemoved(
                remainingCount = 1,
                wasMfdsMatched = true,
                resolvedConflict = true,
            ),
            vm.effect.first(),
        )
    }

    @Test
    fun duplicateStartAnalysisIsIgnoredAndRapidDrugRemovalRemovesBoth() = runTest(dispatcher) {
        var scanCalls = 0
        val drugA = DrugSummary(ItemSeq("1"), "약A", IngredientCode("INGR_A"), "성분A", "효능A", "설명A")
        val drugB = DrugSummary(ItemSeq("2"), "약B", IngredientCode("INGR_B"), "성분B", "효능B", "설명B")
        val drugC = DrugSummary(ItemSeq("3"), "약C", IngredientCode("INGR_C"), "성분C", "효능C", "설명C")
        val countingScanner = object : BagScannerRepository {
            override suspend fun scanLatestCapturedBag(
                onStageChanged: (BagScanStage) -> Unit,
            ): ScannedPrescription {
                scanCalls += 1
                return ScannedPrescription(listOf(drugA, drugB, drugC), dailyCount = 3, totalDays = 3)
            }
        }
        val vm = DurResultViewModel(
            bagScannerRepository = countingScanner,
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(12 * 60L), hour = 12, minute = 0),
        )

        // Premature tap before prescription arrives must keep Idle phase
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Idle)

        vm.onIntent(DurResultIntent.StartAnalysis)
        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        assertEquals(1, scanCalls)

        // Rapid consecutive removals without advancing coroutines in between must remove BOTH
        vm.onIntent(DurResultIntent.RemoveRecognizedDrug(ItemSeq("1")))
        vm.onIntent(DurResultIntent.RemoveRecognizedDrug(ItemSeq("2")))
        advanceUntilIdle()

        assertEquals(listOf("약C"), vm.state.value.prescription?.drugs?.map { it.name })
    }

    @Test
    fun extractDistinctIngredientSubtitleSkipsDuplicateIngredient() {
        assertEquals(
            null,
            extractDistinctIngredientSubtitle("뮤테란캡슐200밀리그램(아세틸시스테인)", "아세틸시스테인"),
        )
        assertEquals(
            null,
            extractDistinctIngredientSubtitle("이부프로펜정 400mg", "이부프로펜"),
        )
        assertEquals(
            "아세트아미노펜",
            extractDistinctIngredientSubtitle("코대원정", "아세트아미노펜"),
        )
    }

    @Test
    fun efficacyDuplicateOnlyWarnKeepsAllNewDrugsWhenRegisteringAlarms() = runTest(dispatcher) {
        val chlorpheniramine = DrugSummary(ItemSeq("12"), "페니라민정", IngredientCode("INGR_CHLO"), "클로르페니라민말레산염", "항히스타민제", "항히스타민제")
        val levocetirizine = DrugSummary(ItemSeq("11"), "레보코나진정", IngredientCode("INGR_LEVO"), "레보세티리진염산염", "항히스타민제", "항히스타민제")
        val erdosteine = DrugSummary(ItemSeq("10"), "엘도신캡슐", IngredientCode("INGR_ERDO"), "에르도스테인", "", "진해거담제")

        val medRepo = FakeMedicationRepository(
            initial = listOf(ActiveMedication(MedicationId("existing-1"), chlorpheniramine, DosageSchedule.Scheduled(1, 10, 10, EpochMinute(1000L)))),
        )
        val alarmScheduler = FakeAlarmScheduler()
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(listOf(levocetirizine, erdosteine), dailyCount = 2, totalDays = 3),
            ),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = alarmScheduler,
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(12 * 60L), hour = 12, minute = 0),
        )

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()

        assertTrue(vm.state.value.hasConflicts)
        assertTrue(vm.state.value.isEfficacyOnlyWarn)
        assertFalse(vm.state.value.hasBlockingConflicts)
        assertEquals(listOf("레보코나진정", "엘도신캡슐"), vm.state.value.safeDrugs.map { it.name })

        vm.onIntent(DurResultIntent.ConfirmRegisterAlarms)
        advanceUntilIdle()

        val savedNames = medRepo.getActiveMedications().map { it.drug.name }
        assertTrue("레보코나진정" in savedNames)
        assertTrue("엘도신캡슐" in savedNames)
        assertEquals(DurResultEffect.AlarmsRegistered(6), vm.effect.first())
    }

    @Test
    fun mfdsVerifiedFlagAndCompoundDosageNonPillCheck() {
        val verified = DrugSummary(ItemSeq("201602206"), "로이코비에스액")
        val unverified = DrugSummary(ItemSeq("ocr_ab12cd"), "페니리민정 2mg")
        val lipstar = DrugSummary(ItemSeq("202000123"), "립스타플러스정10/5밀리")
        val syrup = DrugSummary(ItemSeq("202000124"), "코푸시럽200mg/5mL")
        val mounjaro = DrugSummary(ItemSeq("202301984"), "마운자로프리필드펜주5밀리그램/0.5밀리리터(터제파타이드)")
        val patch = DrugSummary(ItemSeq("202000125"), "키미테패취")
        val fineGranule = DrugSummary(ItemSeq("202000126"), "타이레놀세립")

        assertTrue(verified.isMfdsVerified)
        assertFalse(unverified.isMfdsVerified)
        assertFalse(lipstar.isNonPillDosageForm)
        assertTrue(verified.isNonPillDosageForm)
        assertTrue(syrup.isNonPillDosageForm)
        assertTrue(mounjaro.isNonPillDosageForm)
        assertTrue(patch.isNonPillDosageForm)
        assertTrue(fineGranule.isNonPillDosageForm)
    }

    @Test
    fun replaceRecognizedDrugSwapsUnverifiedDrugAndReevaluatesDur() = runTest(dispatcher) {
        val unverified = DrugSummary(ItemSeq("ocr_keltu"), "켈투비정", IngredientCode("OCR_keltu"), "켈투비정", "", "처방약")
        val existing = DrugSummary(ItemSeq("202100007"), "아스피린프로텍트정", IngredientCode("INGR_ASPI"), "아스피린", "항혈전", "혈전 예방")
        val replacement = DrugSummary(ItemSeq("200704314"), "펠루비정(펠루비프로펜)", IngredientCode("INGR_PELU"), "펠루비프로펜", "소염진통", "소염 완화")
        val medRepo = FakeMedicationRepository(
            initial = listOf(ActiveMedication(MedicationId("ex-1"), existing, DosageSchedule.Scheduled(1, 10, 10, EpochMinute(1000L)))),
        )
        val catalog = FakeDrugCatalogRepository(
            contraindications = setOf(IngredientCode("INGR_PELU") to IngredientCode("INGR_ASPI")),
        )
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(ScannedPrescription(listOf(unverified), dailyCount = 3, totalDays = 3)),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(catalog),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(),
        )

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Settled)
        assertEquals(DurSignal.SAFE, vm.state.value.durResult.overallSignal)
        assertEquals(1, vm.state.value.unverifiedDrugCount)

        vm.onIntent(DurResultIntent.ReplaceRecognizedDrug(ItemSeq("ocr_keltu"), replacement))
        // Premature finish during Reevaluating must be ignored
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Reevaluating)

        advanceUntilIdle()

        assertTrue(vm.state.value.phase is DurAnalysisPhase.SpinningToResult)
        assertFalse(vm.state.value.isReevaluating)
        assertEquals(1, vm.state.value.durCheckGeneration)
        assertEquals(0, vm.state.value.unverifiedDrugCount)
        assertEquals(listOf(ItemSeq("200704314")), vm.state.value.prescription!!.drugs.map { it.itemSeq })
        assertEquals(DurSignal.DANGER, vm.state.value.durResult.overallSignal)
    }

    @Test
    fun removeDrugWhileReevaluatingExitsToSpinningAndNeverStalls() = runTest(dispatcher) {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val unverified = DrugSummary(ItemSeq("ocr_1"), "켈투비정", IngredientCode("OCR_1"), "켈투비정", "", "처방약")
        val kept = DrugSummary(ItemSeq("202100001"), "타이레놀정", IngredientCode("INGR_ACET"), "아세트아미노펜", "해열진통", "해열")
        val replacement = DrugSummary(ItemSeq("200704314"), "펠루비정", IngredientCode("INGR_PELU"), "펠루비프로펜", "소염진통", "소염")
        var blockCatalog = false
        val gatedCatalog = object : zero.pilllight.domain.repository.DrugCatalogRepository {
            override suspend fun getAllDrugs() = emptyList<DrugSummary>()
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> {
                if (blockCatalog) gate.await()
                return setOf(IngredientCode("INGR_PELU") to IngredientCode("INGR_ACET"))
            }
        }
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(ScannedPrescription(listOf(unverified, kept), dailyCount = 3, totalDays = 3)),
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(gatedCatalog),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(),
        )
        val effects = mutableListOf<DurResultEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }
        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()

        blockCatalog = true
        vm.onIntent(DurResultIntent.ReplaceRecognizedDrug(ItemSeq("ocr_1"), replacement))
        testScheduler.runCurrent()
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Reevaluating)

        // Removing while Reevaluating cancels old job and completes cleanly back to SpinningToResult
        vm.onIntent(DurResultIntent.RemoveRecognizedDrug(ItemSeq("200704314")))
        gate.complete(Unit)
        advanceUntilIdle()

        assertTrue(vm.state.value.phase is DurAnalysisPhase.SpinningToResult)
        assertEquals(DurSignal.SAFE, vm.state.value.durResult.overallSignal)
        assertEquals(listOf(ItemSeq("202100001")), vm.state.value.prescription?.drugs?.map { it.itemSeq })
        assertTrue(effects.any { it is DurResultEffect.WrongDrugRemoved && it.remainingCount == 1 })
    }

    @Test
    fun registeringAlarmsBlocksConcurrentEditsAndSurfacesFailures() = runTest(dispatcher) {
        val sampleDrug = DrugSummary(ItemSeq("1"), "록소프로펜정", IngredientCode("INGR_LOXO"), "록소프로펜", "소염진통", "완화")
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        var registerCalls = 0
        var shouldFail = false
        val baseRepo = FakeMedicationRepository()
        val controlledRepo = object : zero.pilllight.domain.repository.MedicationRepository by baseRepo {
            override suspend fun registerPrescriptionSchedule(
                medications: List<ActiveMedication>,
                alarmEpochMinutes: List<EpochMinute>,
                mealRelation: String,
            ) {
                registerCalls += 1
                gate.await()
                if (shouldFail) error("disk full")
                baseRepo.registerPrescriptionSchedule(medications, alarmEpochMinutes, mealRelation)
            }
        }
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(ScannedPrescription(listOf(sampleDrug), dailyCount = 3, totalDays = 3)),
            medicationRepository = controlledRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(),
        )
        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Settled)

        shouldFail = true
        vm.onIntent(DurResultIntent.ConfirmRegisterAlarms)
        testScheduler.runCurrent()
        assertTrue(vm.state.value.phase is DurAnalysisPhase.RegisteringAlarms)

        // Duplicate tap and drug removal during RegisteringAlarms must be ignored
        vm.onIntent(DurResultIntent.ConfirmRegisterAlarms)
        vm.onIntent(DurResultIntent.RemoveRecognizedDrug(ItemSeq("1")))
        vm.onIntent(DurResultIntent.RetryCapture)
        testScheduler.runCurrent()
        assertEquals(1, registerCalls)
        assertTrue(vm.state.value.phase is DurAnalysisPhase.RegisteringAlarms)

        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(1, registerCalls)
        assertEquals(listOf(ItemSeq("1")), vm.state.value.prescription?.drugs?.map { it.itemSeq })
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Settled)
        assertEquals("disk full", vm.state.value.registrationError)
        assertEquals(
            DurResultEffect.RegistrationFailed(
                message = "disk full",
                errorCode = "illegalstateexception",
            ),
            vm.effect.first(),
        )
    }

    @Test
    fun retryCaptureCancelsInFlightScanWithoutOverwritingPhase() = runTest(dispatcher) {
        val gate = kotlinx.coroutines.CompletableDeferred<ScannedPrescription>()
        val slowScanner = object : BagScannerRepository {
            override suspend fun scanLatestCapturedBag(
                onStageChanged: (BagScanStage) -> Unit,
            ): ScannedPrescription = gate.await()
        }
        val vm = DurResultViewModel(
            bagScannerRepository = slowScanner,
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(),
        )
        val effects = mutableListOf<DurResultEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }

        vm.onIntent(DurResultIntent.StartAnalysis)
        testScheduler.runCurrent()
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Scanning)

        vm.onIntent(DurResultIntent.RetryCapture)
        testScheduler.runCurrent()
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Exiting)
        assertFalse(vm.state.value.isRouletteSpinning)
        assertEquals(listOf<DurResultEffect>(DurResultEffect.NavigateBackToCamera(leaveCurrentResult = true)), effects)

        gate.complete(ScannedPrescription(listOf(DrugSummary(ItemSeq("1"), "약")), dailyCount = 3, totalDays = 3))
        advanceUntilIdle()
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Exiting)
        assertEquals(listOf<DurResultEffect>(DurResultEffect.NavigateBackToCamera(leaveCurrentResult = true)), effects)
    }

    @Test
    fun retryCaptureIgnoresLateScanFailure() = runTest(dispatcher) {
        val gate = kotlinx.coroutines.CompletableDeferred<ScannedPrescription>()
        val slowScanner = object : BagScannerRepository {
            override suspend fun scanLatestCapturedBag(
                onStageChanged: (BagScanStage) -> Unit,
            ): ScannedPrescription = gate.await()
        }
        val vm = DurResultViewModel(
            bagScannerRepository = slowScanner,
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(),
        )
        val effects = mutableListOf<DurResultEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }

        vm.onIntent(DurResultIntent.StartAnalysis)
        testScheduler.runCurrent()
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Scanning)

        vm.onIntent(DurResultIntent.RetryCapture)
        gate.completeExceptionally(IllegalStateException("late boom"))
        advanceUntilIdle()

        assertTrue(vm.state.value.phase is DurAnalysisPhase.Exiting)
        assertEquals(listOf<DurResultEffect>(DurResultEffect.NavigateBackToCamera(leaveCurrentResult = true)), effects)
    }

    @Test
    fun deepReanalysisStageUpdatesWhileScanningAndIsIgnoredAfterRetry() = runTest(dispatcher) {
        val gate = kotlinx.coroutines.CompletableDeferred<ScannedPrescription>()
        var capturedStageCallback: ((BagScanStage) -> Unit)? = null
        val stagedScanner = object : BagScannerRepository {
            override suspend fun scanLatestCapturedBag(
                onStageChanged: (BagScanStage) -> Unit,
            ): ScannedPrescription {
                capturedStageCallback = onStageChanged
                return gate.await()
            }
        }
        val vm = DurResultViewModel(
            bagScannerRepository = stagedScanner,
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(),
        )

        vm.onIntent(DurResultIntent.StartAnalysis)
        testScheduler.runCurrent()
        assertEquals(BagScanStage.INITIAL, vm.state.value.scanningStage)

        capturedStageCallback?.invoke(BagScanStage.DEEP_REANALYSIS)
        assertEquals(BagScanStage.DEEP_REANALYSIS, vm.state.value.scanningStage)

        vm.onIntent(DurResultIntent.RetryCapture)
        testScheduler.runCurrent()
        capturedStageCallback?.invoke(BagScanStage.DEEP_REANALYSIS)
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Exiting)
        assertEquals(BagScanStage.INITIAL, vm.state.value.scanningStage)

        gate.complete(ScannedPrescription(listOf(DrugSummary(ItemSeq("1"), "약")), dailyCount = 3, totalDays = 3))
        advanceUntilIdle()
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Exiting)
    }

    @Test
    fun replaceRecognizedDrugReportsManualCorrectionEvenWhenReportingFails() = runTest(dispatcher) {
        val reported = mutableListOf<Pair<String, DrugSummary>>()
        val original = DrugSummary(ItemSeq("ocr_1"), "렐만서방전")
        val replacement = DrugSummary(
            itemSeq = ItemSeq("202301694"),
            name = "엘탄서방정30밀리그램",
            ingredientCode = IngredientCode("M123456"),
        )
        val scanner = object : BagScannerRepository {
            override suspend fun scanLatestCapturedBag(
                onStageChanged: (BagScanStage) -> Unit,
            ): ScannedPrescription = ScannedPrescription(listOf(original), dailyCount = 3, totalDays = 3)

            override suspend fun reportManualCorrection(rawName: String, correctedDrug: DrugSummary) {
                reported += rawName to correctedDrug
                throw IllegalStateException("offline")
            }
        }
        val vm = DurResultViewModel(
            bagScannerRepository = scanner,
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(),
        )

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        advanceUntilIdle()

        vm.onIntent(DurResultIntent.ReplaceRecognizedDrug(ItemSeq("ocr_1"), replacement))
        advanceUntilIdle()

        assertEquals(listOf("렐만서방전" to replacement), reported)
        assertEquals(listOf(ItemSeq("202301694")), vm.state.value.prescription?.drugs?.map { it.itemSeq })
        assertTrue(vm.state.value.phase is DurAnalysisPhase.SpinningToResult)
    }

    @Test
    fun applyCustomScheduleUpdatesPlanAndPresetRevertsSelection() = runTest(dispatcher) {
        val scanner = FakeBagScannerRepository(
            ScannedPrescription(listOf(DrugSummary(ItemSeq("1"), "타이레놀")), dailyCount = 3, totalDays = 3),
        )
        val vm = DurResultViewModel(
            bagScannerRepository = scanner,
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        advanceUntilIdle()

        vm.onIntent(DurResultIntent.OpenCustomScheduleSheet)
        assertTrue(vm.state.value.sheetState is DurSheetState.CustomSchedule)
        assertEquals(0L, vm.state.value.todayEpochDay)

        val spec = zero.pilllight.core.model.CustomScheduleSpec(
            startDayOffset = 1,
            dailyTimesMinuteOfDay = listOf(9 * 60, 21 * 60),
            totalDays = 2,
        )
        vm.onIntent(DurResultIntent.ApplyCustomSchedule(spec))
        assertTrue(vm.state.value.sheetState is DurSheetState.Hidden)
        assertEquals(DurScheduleSelection.Custom(spec), vm.state.value.scheduleSelection)
        assertEquals(2, vm.state.value.alarmPlan?.dailyCount)
        assertEquals(4, vm.state.value.alarmPlan?.totalDoses)

        vm.onIntent(DurResultIntent.SelectFirstDoseSlot(FirstDoseSlot.TOMORROW_MORNING))
        assertEquals(
            DurScheduleSelection.Preset(FirstDoseSlot.TOMORROW_MORNING),
            vm.state.value.scheduleSelection,
        )
    }

    @Test
    fun longTermCustomScheduleCapsUnifiedAlarmSyncToThirtyAndMergesExistingActiveAlarms() = runTest(dispatcher) {
        val existingMed = ActiveMedication(
            id = MedicationId("rx-existing-0"),
            prescriptionId = PrescriptionId("rx-existing"),
            drug = DrugSummary(ItemSeq("100"), "기존혈압약"),
            schedule = DosageSchedule.Scheduled(
                dailyCount = 1,
                remainingDoses = 1,
                totalDoses = 1,
                nextAlarmAt = EpochMinute(11 * 60L),
            ),
        )
        val medRepo = FakeMedicationRepository()
        medRepo.registerPrescriptionSchedule(listOf(existingMed), listOf(EpochMinute(11 * 60L)))

        val alarmScheduler = FakeAlarmScheduler()
        val scanner = FakeBagScannerRepository(
            ScannedPrescription(listOf(DrugSummary(ItemSeq("200"), "장기처방약")), dailyCount = 1, totalDays = 30),
        )
        val vm = DurResultViewModel(
            bagScannerRepository = scanner,
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = alarmScheduler,
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)

        val longSpec = zero.pilllight.core.model.CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(12 * 60, 18 * 60, 22 * 60),
            totalDays = 180,
        )
        vm.onIntent(DurResultIntent.ApplyCustomSchedule(longSpec))
        vm.onIntent(DurResultIntent.ConfirmRegisterAlarms)
        advanceUntilIdle()

        assertTrue(vm.state.value.phase is DurAnalysisPhase.Exiting)
        val synced = alarmScheduler.syncedUnifiedSlots.single()
        assertEquals(30, synced.size)
        // Existing active prescription's 11:00 alarm must be preserved at the front of the unified 30-slot window!
        assertEquals(EpochMinute(11 * 60L), synced.first())
        assertEquals(30, alarmScheduler.scheduledPlans.single().second.alarmEpochMinutes.size)
    }

    @Test
    fun intraPrescriptionDuplicateIngredientWarnsWithoutBlockingAlarmRegistration() = runTest(dispatcher) {
        val tylenol = DrugSummary(ItemSeq("1"), "타이레놀정", IngredientCode("INGR_ACET"), "아세트아미노펜", "해열진통", "해열")
        val codewon = DrugSummary(ItemSeq("2"), "코대원정", IngredientCode("INGR_ACET"), "아세트아미노펜", "감기", "기침")
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(listOf(tylenol, codewon), dailyCount = 3, totalDays = 3),
            ),
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)

        val settled = vm.state.value.phase as DurAnalysisPhase.Settled
        assertTrue(settled.content.hasConflicts)
        assertEquals(false, settled.content.hasBlockingConflicts)
        assertEquals(2, settled.content.safeDrugs.size)
    }

    @Test
    fun addRecognizedDrugReevaluatesDurAndIgnoresDuplicates() = runTest(dispatcher) {
        val aspirin = DrugSummary(ItemSeq("1"), "아스피린프로텍트정", IngredientCode("INGR_ASPI"), "아스피린", "항혈전", "혈전 예방")
        val ibuprofen = DrugSummary(ItemSeq("2"), "이부프로펜정", IngredientCode("INGR_IBUP"), "이부프로펜", "소염진통", "통증 완화")
        val vitamin = DrugSummary(ItemSeq("3"), "비타민D", IngredientCode("INGR_VITD"), "비타민D", "영양제", "뼈 건강")
        val catalog = FakeDrugCatalogRepository(
            contraindications = setOf(IngredientCode("INGR_IBUP") to IngredientCode("INGR_ASPI")),
        )
        val medRepo = FakeMedicationRepository()
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(listOf(aspirin), dailyCount = 1, totalDays = 3),
            ),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(catalog),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        assertEquals(DurSignal.SAFE, vm.state.value.durResult.overallSignal)

        vm.onIntent(DurResultIntent.RequestAddDrug)
        assertEquals(
            DurResultEffect.OpenAddDrugSearch(listOf(BagDrugRef(ItemSeq("1"), "아스피린프로텍트정"))),
            vm.effect.first(),
        )

        // Duplicate ignored without re-spinning
        vm.onIntent(DurResultIntent.AddRecognizedDrug(aspirin))
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Settled)
        assertEquals(1, vm.state.value.prescription?.drugs?.size)

        // Adding safe vitamin keeps SAFE and updates list
        vm.onIntent(DurResultIntent.AddRecognizedDrug(vitamin))
        advanceUntilIdle()
        assertEquals(2, vm.state.value.prescription?.drugs?.size)
        assertEquals(DurSignal.SAFE, vm.state.value.durResult.overallSignal)
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)

        // Adding conflicting ibuprofen flips DUR signal to DANGER
        vm.onIntent(DurResultIntent.AddRecognizedDrug(ibuprofen))
        advanceUntilIdle()
        assertEquals(3, vm.state.value.prescription?.drugs?.size)
        assertEquals(DurSignal.DANGER, vm.state.value.durResult.overallSignal)
        assertTrue(vm.state.value.hasBlockingConflicts)
    }

    @Test
    fun mixedDosageBannerDialogAndAutoDismissOnRemovalWork() = runTest(dispatcher) {
        val fluconazole = DrugSummary(ItemSeq("1"), "푸루나졸캡슐50밀리그램", IngredientCode("A"), "플루코나졸")
        val plavix = DrugSummary(ItemSeq("2"), "플라빅스정75밀리그램", IngredientCode("B"), "클로피도그렐")
        val pelubi = DrugSummary(ItemSeq("3"), "펠루비서방정", IngredientCode("C"), "펠루비프로펜")
        val eyeDrop = DrugSummary(ItemSeq("4"), "뉴히알유니점안액0.15%", IngredientCode("D"), "히알루론산")

        val uniformVm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(
                    drugs = listOf(fluconazole, plavix),
                    dailyCount = 1,
                    totalDays = 30,
                    drugDosages = listOf(
                        ScannedDrugDosage(ItemSeq("1"), dailyCount = 1, totalDays = 30),
                        ScannedDrugDosage(ItemSeq("2"), dailyCount = 1, totalDays = 30),
                    ),
                ),
            ),
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        uniformVm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        assertFalse(uniformVm.state.value.hasMixedDrugDosages)

        val mixedVm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(
                    drugs = listOf(fluconazole, plavix, pelubi, eyeDrop),
                    dailyCount = 1,
                    totalDays = 90,
                    drugDosages = listOf(
                        ScannedDrugDosage(ItemSeq("1"), dailyCount = 1, totalDays = 12),
                        ScannedDrugDosage(ItemSeq("2"), dailyCount = 1, totalDays = 90),
                        ScannedDrugDosage(ItemSeq("3"), dailyCount = 2, totalDays = 20),
                        ScannedDrugDosage(ItemSeq("4"), dailyCount = 2, totalDays = 30),
                    ),
                ),
            ),
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        mixedVm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        mixedVm.onIntent(DurResultIntent.OnRouletteAnimationFinished)

        assertTrue(mixedVm.state.value.hasMixedDrugDosages)
        mixedVm.onIntent(DurResultIntent.OpenMixedDosageGuide)
        assertEquals(DurSheetState.MixedDosageGuideDialog, mixedVm.state.value.sheetState)

        // Remove 3 drugs leaving only plavix (1x/day, 90 days) -> banner hides & dialog auto-dismisses
        mixedVm.onIntent(DurResultIntent.RemoveRecognizedDrug(ItemSeq("1")))
        mixedVm.onIntent(DurResultIntent.RemoveRecognizedDrug(ItemSeq("3")))
        mixedVm.onIntent(DurResultIntent.RemoveRecognizedDrug(ItemSeq("4")))
        advanceUntilIdle()

        assertFalse(mixedVm.state.value.hasMixedDrugDosages)
        assertEquals(DurSheetState.Hidden, mixedVm.state.value.sheetState)
        assertEquals(1, mixedVm.state.value.prescription?.dailyCount)
        assertEquals(90, mixedVm.state.value.prescription?.totalDays)
        assertEquals(90, mixedVm.state.value.alarmPlan?.totalDoses)
    }

    @Test
    fun blockingConflictUsesSafeDrugsScheduleForAlarmPlanAndBanner() = runTest(dispatcher) {
        val aspirin = DrugSummary(ItemSeq("1"), "아스피린정", IngredientCode("INGR_ASPI"), "아스피린")
        val ibuprofen = DrugSummary(ItemSeq("2"), "이부프로펜정", IngredientCode("INGR_IBUP"), "이부프로펜")
        val codeine = DrugSummary(ItemSeq("3"), "코대원정", IngredientCode("INGR_ASPI"), "아스피린")
        val plavix = DrugSummary(ItemSeq("4"), "플라빅스정", IngredientCode("INGR_CLOP"), "클로피도그렐")
        val catalog = FakeDrugCatalogRepository(
            contraindications = setOf(IngredientCode("INGR_IBUP") to IngredientCode("INGR_ASPI")),
        )
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("m-existing"),
                    prescriptionId = PrescriptionId("rx-existing"),
                    drug = aspirin,
                    schedule = DosageSchedule.Scheduled(1, 10, 10, EpochMinute(600)),
                ),
            ),
        )
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(
                    drugs = listOf(ibuprofen, codeine, plavix),
                    dailyCount = 3,
                    totalDays = 5,
                    drugDosages = listOf(
                        ScannedDrugDosage(ItemSeq("2"), dailyCount = 3, totalDays = 5),
                        ScannedDrugDosage(ItemSeq("3"), dailyCount = 3, totalDays = 5),
                        ScannedDrugDosage(ItemSeq("4"), dailyCount = 1, totalDays = 30),
                    ),
                ),
            ),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(catalog),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)

        assertTrue(vm.state.value.hasBlockingConflicts)
        assertFalse(vm.state.value.hasMixedDrugDosages)
        assertEquals(1, vm.state.value.effectiveDailyCount)
        assertEquals(30, vm.state.value.effectiveTotalDays)
        assertEquals(1, vm.state.value.alarmPlan?.dailyCount)
        assertEquals(30, vm.state.value.alarmPlan?.totalDoses)
    }

    @Test
    fun replaceDrugSyncsPresetAlarmPlanAndKeepsCustomSchedule() = runTest(dispatcher) {
        val ocrDrug = DrugSummary(ItemSeq("ocr_1"), "켈투비정", IngredientCode("OCR_1"))
        val pelubi = DrugSummary(ItemSeq("200704314"), "펠루비서방정", IngredientCode("INGR_PELU"), "펠루비프로펜")
        val eyeDrop = DrugSummary(ItemSeq("201000999"), "뉴히알유니점안액0.15%", IngredientCode("INGR_HYAL"), "히알루론산")

        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(
                    drugs = listOf(ocrDrug, eyeDrop),
                    dailyCount = 2,
                    totalDays = 30,
                    drugDosages = listOf(
                        ScannedDrugDosage(ItemSeq("ocr_1"), dailyCount = 2, totalDays = 20),
                        ScannedDrugDosage(ItemSeq("201000999"), dailyCount = 2, totalDays = 30),
                    ),
                ),
            ),
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        vm.onIntent(DurResultIntent.OpenMixedDosageGuide)
        assertEquals(DurSheetState.MixedDosageGuideDialog, vm.state.value.sheetState)

        // Replacing ocr_1 with existing eyeDrop merges to a single 2x/30d drug -> dialog closes & alarmPlan stays 60
        vm.onIntent(DurResultIntent.ReplaceRecognizedDrug(ItemSeq("ocr_1"), eyeDrop))
        advanceUntilIdle()
        assertFalse(vm.state.value.hasMixedDrugDosages)
        assertEquals(DurSheetState.Hidden, vm.state.value.sheetState)
        assertEquals(60, vm.state.value.alarmPlan?.totalDoses)

        // Custom schedule survives subsequent drug removal
        val customVm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(
                    drugs = listOf(pelubi, eyeDrop),
                    dailyCount = 2,
                    totalDays = 20,
                    drugDosages = listOf(
                        ScannedDrugDosage(ItemSeq("200704314"), dailyCount = 2, totalDays = 20),
                        ScannedDrugDosage(ItemSeq("201000999"), dailyCount = 2, totalDays = 30),
                    ),
                ),
            ),
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        customVm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        customVm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        val customSpec = CustomScheduleSpec(startDayOffset = 0, dailyTimesMinuteOfDay = listOf(8 * 60), totalDays = 7)
        customVm.onIntent(DurResultIntent.ApplyCustomSchedule(customSpec))
        val customAlarms = customVm.state.value.alarmPlan?.alarmEpochMinutes

        customVm.onIntent(DurResultIntent.RemoveRecognizedDrug(ItemSeq("200704314")))
        advanceUntilIdle()
        assertEquals(DurScheduleSelection.Custom(customSpec), customVm.state.value.scheduleSelection)
        assertEquals(customAlarms, customVm.state.value.alarmPlan?.alarmEpochMinutes)
    }

    @Test
    fun retryCaptureFromSettledKeepsCurrentResultVisibleUntilNewScanArrives() = runTest(dispatcher) {
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(
                    drugs = listOf(DrugSummary(ItemSeq("1"), "오티렌정")),
                    dailyCount = 3,
                    totalDays = 3,
                ),
            ),
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        advanceUntilIdle()
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Settled)

        vm.onIntent(DurResultIntent.RetryCapture)
        advanceUntilIdle()

        assertTrue(vm.state.value.phase is DurAnalysisPhase.Settled)
        assertEquals(listOf(DrugSummary(ItemSeq("1"), "오티렌정")), vm.state.value.prescription?.drugs)
        assertEquals(DurResultEffect.NavigateBackToCamera(leaveCurrentResult = false), vm.effect.first())
    }

    @Test
    fun retryCaptureDuringReevaluatingExitsInsteadOfSettlingWithStaleDurResult() = runTest(dispatcher) {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        var blockCatalog = false
        val catalog = object : zero.pilllight.domain.repository.DrugCatalogRepository {
            override suspend fun getAllDrugs() = emptyList<DrugSummary>()
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> {
                if (blockCatalog) gate.await()
                return emptySet()
            }
        }
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(
                    drugs = listOf(DrugSummary(ItemSeq("1"), "오티렌정")),
                    dailyCount = 3,
                    totalDays = 3,
                ),
            ),
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(catalog),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        advanceUntilIdle()

        blockCatalog = true
        vm.onIntent(DurResultIntent.AddRecognizedDrug(DrugSummary(ItemSeq("2"), "타이레놀정")))
        testScheduler.runCurrent()
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Reevaluating)

        vm.onIntent(DurResultIntent.RetryCapture)
        testScheduler.runCurrent()
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Exiting)
        assertEquals(DurResultEffect.NavigateBackToCamera(leaveCurrentResult = true), vm.effect.first())
        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Exiting)
    }

    @Test
    fun removingLastDrugTransitionsToExitingAndRequestsCameraLeavingCurrentResult() = runTest(dispatcher) {
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(
                    drugs = listOf(DrugSummary(ItemSeq("1"), "오티렌정", IngredientCode("C1"), "애엽")),
                    dailyCount = 3,
                    totalDays = 3,
                ),
            ),
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        val effects = mutableListOf<DurResultEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }
        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        advanceUntilIdle()

        vm.onIntent(DurResultIntent.RemoveRecognizedDrug(ItemSeq("1")))
        advanceUntilIdle()

        assertTrue(vm.state.value.phase is DurAnalysisPhase.Exiting)
        assertEquals(
            listOf(
                DurResultEffect.WrongDrugRemoved(
                    remainingCount = 0,
                    wasMfdsMatched = true,
                    resolvedConflict = false,
                ),
                DurResultEffect.NavigateBackToCamera(leaveCurrentResult = true),
            ),
            effects,
        )
    }

    @Test
    fun capturedBagPreviewTransitionsAndPersistsAcrossDrugMutations() = runTest(dispatcher) {
        val previewBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(
                    drugs = listOf(DrugSummary(ItemSeq("1"), "펠루비서방정")),
                    dailyCount = 2,
                    totalDays = 7,
                    capturedBagImage = CapturedBagImage(previewBytes),
                ),
            ),
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        advanceUntilIdle()

        vm.onIntent(DurResultIntent.OpenCapturedBagPreview)
        assertEquals(DurSheetState.CapturedBagPreview, vm.state.value.sheetState)

        vm.onIntent(DurResultIntent.DismissCapturedBagPreview)
        assertEquals(DurSheetState.Hidden, vm.state.value.sheetState)

        vm.onIntent(DurResultIntent.AddRecognizedDrug(DrugSummary(ItemSeq("2"), "위캡정10밀리그램")))
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        advanceUntilIdle()

        assertEquals(CapturedBagImage(previewBytes), vm.state.value.prescription?.capturedBagImage)
    }

    @Test
    fun openCapturedBagPreviewIsIgnoredWhenImageIsNull() = runTest(dispatcher) {
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(
                    drugs = listOf(DrugSummary(ItemSeq("1"), "펠루비서방정")),
                    dailyCount = 2,
                    totalDays = 7,
                    capturedBagImage = null,
                ),
            ),
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        advanceUntilIdle()

        vm.onIntent(DurResultIntent.OpenCapturedBagPreview)
        assertEquals(DurSheetState.Hidden, vm.state.value.sheetState)
    }

    @Test
    fun capturedBagPreviewGuardsEmptyBytesRegisteringStateOtherSheetsAndSurvivesReplaceRemove() = runTest(dispatcher) {
        val emptyVm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(
                    drugs = listOf(DrugSummary(ItemSeq("1"), "펠루비서방정")),
                    dailyCount = 2,
                    totalDays = 7,
                    capturedBagImage = CapturedBagImage(ByteArray(0)),
                ),
            ),
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        emptyVm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        emptyVm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        advanceUntilIdle()
        emptyVm.onIntent(DurResultIntent.OpenCapturedBagPreview)
        assertEquals(DurSheetState.Hidden, emptyVm.state.value.sheetState)

        val previewBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 9, 8, 7)
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(
                    drugs = listOf(
                        DrugSummary(ItemSeq("1"), "펠루비서방정"),
                        DrugSummary(ItemSeq("2"), "조인스정200밀리그램"),
                    ),
                    dailyCount = 2,
                    totalDays = 7,
                    capturedBagImage = CapturedBagImage(previewBytes),
                ),
            ),
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        advanceUntilIdle()

        // 등록 진행 중(RegisteringAlarms)에는 원본 약봉투 미리보기가 열리지 않아야 함
        val gate = CompletableDeferred<Unit>()
        val gatedRepo = object : MedicationRepository by FakeMedicationRepository() {
            override suspend fun registerPrescriptionSchedule(
                medications: List<ActiveMedication>,
                alarmEpochMinutes: List<EpochMinute>,
                mealRelation: String,
            ) {
                gate.await()
            }
        }
        val registeringVm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(
                    drugs = listOf(DrugSummary(ItemSeq("1"), "펠루비서방정")),
                    dailyCount = 2,
                    totalDays = 7,
                    capturedBagImage = CapturedBagImage(previewBytes),
                ),
            ),
            medicationRepository = gatedRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        registeringVm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        registeringVm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        advanceUntilIdle()
        registeringVm.onIntent(DurResultIntent.ConfirmRegisterAlarms)
        runCurrent()
        assertTrue(registeringVm.state.value.phase is DurAnalysisPhase.RegisteringAlarms)
        registeringVm.onIntent(DurResultIntent.OpenCapturedBagPreview)
        assertEquals(DurSheetState.Hidden, registeringVm.state.value.sheetState)
        gate.complete(Unit)
        advanceUntilIdle()

        // 다른 시트가 열린 상태에서 DismissCapturedBagPreview는 무시되어야 함
        vm.onIntent(DurResultIntent.OpenCustomScheduleSheet)
        assertEquals(DurSheetState.CustomSchedule, vm.state.value.sheetState)
        vm.onIntent(DurResultIntent.DismissCapturedBagPreview)
        assertEquals(DurSheetState.CustomSchedule, vm.state.value.sheetState)
        vm.onIntent(DurResultIntent.DismissCustomScheduleSheet)

        // 교체·제외 후에도 원본 약봉투 이미지는 유지되어야 함
        vm.onIntent(DurResultIntent.ReplaceRecognizedDrug(ItemSeq("1"), DrugSummary(ItemSeq("3"), "위캡정10밀리그램")))
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        advanceUntilIdle()
        assertEquals(CapturedBagImage(previewBytes), vm.state.value.prescription?.capturedBagImage)

        vm.onIntent(DurResultIntent.RemoveRecognizedDrug(ItemSeq("2")))
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        advanceUntilIdle()
        assertEquals(CapturedBagImage(previewBytes), vm.state.value.prescription?.capturedBagImage)
    }

    @Test
    fun manualCustomDrugSkipsCorrectionReportAndCountsAsUnverifiedWhileRegisteringNormally() = runTest(dispatcher) {
        val reportedCorrections = mutableListOf<Pair<String, DrugSummary>>()
        val scannerRepo = object : BagScannerRepository {
            override suspend fun scanLatestCapturedBag(onStageChanged: (BagScanStage) -> Unit): ScannedPrescription =
                ScannedPrescription(
                    drugs = listOf(DrugSummary(ItemSeq("ocr_1"), "모호한약")),
                    dailyCount = 3,
                    totalDays = 3,
                )

            override suspend fun reportManualCorrection(rawName: String, correctedDrug: DrugSummary) {
                reportedCorrections += rawName to correctedDrug
            }
        }
        val medRepo = FakeMedicationRepository()
        val vm = DurResultViewModel(
            bagScannerRepository = scannerRepo,
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        advanceUntilIdle()

        val manualReplacement = DrugSummary(
            itemSeq = ItemSeq("manual_r1"),
            name = "직접 입력 약",
            ingredientCode = IngredientCode(""),
            ingredientName = "",
            efficacyGroup = "",
            oneLineEfficacy = "직접 입력한 약",
            drugClass = "직접 입력",
        )
        vm.onIntent(DurResultIntent.ReplaceRecognizedDrug(ItemSeq("ocr_1"), manualReplacement))
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        advanceUntilIdle()

        assertTrue(reportedCorrections.isEmpty())
        assertEquals(1, vm.state.value.unverifiedDrugCount)

        val manualAdded = DrugSummary(
            itemSeq = ItemSeq("manual_a1"),
            name = "추가 직접 입력 약",
            oneLineEfficacy = "직접 입력한 약",
            drugClass = "직접 입력",
        )
        vm.onIntent(DurResultIntent.AddRecognizedDrug(manualAdded))
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        advanceUntilIdle()

        assertEquals(2, vm.state.value.unverifiedDrugCount)
        vm.onIntent(DurResultIntent.ConfirmRegisterAlarms)
        advanceUntilIdle()

        assertEquals(2, medRepo.getActiveMedications().size)
        assertTrue(medRepo.getActiveMedications().all { it.drug.isManualCustom })
    }

    @Test
    fun replacingManualCustomOrDuplicateNameGuardsCorrectionReportAndBagUniqueness() = runTest(dispatcher) {
        val reportedCorrections = mutableListOf<Pair<String, DrugSummary>>()
        val scannerRepo = object : BagScannerRepository {
            override suspend fun scanLatestCapturedBag(onStageChanged: (BagScanStage) -> Unit): ScannedPrescription =
                ScannedPrescription(
                    drugs = listOf(
                        DrugSummary.manualCustom(name = "직접입력약", token = "m1"),
                        DrugSummary(ItemSeq("202100001"), "타이레놀정 500mg"),
                    ),
                    dailyCount = 3,
                    totalDays = 3,
                )

            override suspend fun reportManualCorrection(rawName: String, correctedDrug: DrugSummary) {
                reportedCorrections += rawName to correctedDrug
            }
        }
        val effects = mutableListOf<DurResultEffect>()
        val vm = DurResultViewModel(
            bagScannerRepository = scannerRepo,
            medicationRepository = FakeMedicationRepository(),
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }
        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        advanceUntilIdle()

        // Duplicate name replacement (random manual_* matching existing Tylenol name) is ignored
        vm.onIntent(
            DurResultIntent.ReplaceRecognizedDrug(
                oldItemSeq = ItemSeq("manual_m1"),
                replacement = DrugSummary.manualCustom(name = "타이레놀정   500MG", token = "dup2"),
            ),
        )
        advanceUntilIdle()
        assertEquals(2, vm.state.value.prescription?.drugs?.size)

        // Replacing ManualCustom with MfdsVerified must NOT report an OCR correction
        vm.onIntent(
            DurResultIntent.ReplaceRecognizedDrug(
                oldItemSeq = ItemSeq("manual_m1"),
                replacement = DrugSummary(ItemSeq("202100002"), "아목시실린캡슐"),
            ),
        )
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        advanceUntilIdle()
        assertTrue(reportedCorrections.isEmpty())

        // Removing ManualCustom reports wasMfdsMatched = false
        val addedManual = DrugSummary.manualCustom(name = "임시직접약", token = "rm1")
        vm.onIntent(DurResultIntent.AddRecognizedDrug(addedManual))
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.RemoveRecognizedDrug(addedManual.itemSeq))
        advanceUntilIdle()
        val removedEffect = effects.filterIsInstance<DurResultEffect.WrongDrugRemoved>().last()
        assertFalse(removedEffect.wasMfdsMatched)
    }

    @Test
    fun applyUnlimitedCustomScheduleSetsLabelAndRegistersZeroTotalDoses() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val scannerRepo = FakeBagScannerRepository(
            nextResult = ScannedPrescription(
                drugs = listOf(DrugSummary(ItemSeq("202100001"), "타이레놀정 500mg")),
                dailyCount = 1,
                totalDays = 3,
            ),
        )
        val vm = DurResultViewModel(
            bagScannerRepository = scannerRepo,
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(20_800L * 1440L + 7 * 60L), hour = 7, minute = 0),
        )
        val effects = mutableListOf<DurResultEffect>()
        val effectJob = launch { vm.effect.collect { effects += it } }
        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
        advanceUntilIdle()

        val unlimitedSpec = CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(8 * 60),
            duration = zero.pilllight.core.model.ScheduleDuration.Unlimited,
        )
        vm.onIntent(DurResultIntent.ApplyCustomSchedule(unlimitedSpec))
        advanceUntilIdle()

        assertEquals(0, vm.state.value.alarmPlan?.totalDoses)
        assertEquals("무제한 (계속 반복)", vm.state.value.alarmPlan?.completionLabel)

        vm.onIntent(DurResultIntent.ConfirmRegisterAlarms)
        advanceUntilIdle()

        val saved = medRepo.getActiveMedications().single()
        assertTrue(saved.isUnlimitedSchedule)
        assertEquals(0, saved.scheduledOrNull?.totalDoses)
        assertEquals(90, saved.scheduledOrNull?.remainingDoses)
        assertTrue(saved.customScheduleSpec?.isUnlimited == true)
        assertTrue(effects.any { it is DurResultEffect.AlarmsRegistered && it.totalDoses == 0 })
        effectJob.cancel()
    }

    @Test
    fun partialDangerConflictRequiresConfirmationBeforeRegisteringAllDrugs() = runTest(dispatcher) {
        val aspirin = DrugSummary(ItemSeq("1"), "아스피린프로텍트정 100mg", IngredientCode("INGR_ASPI"), "아스피린")
        val ibuprofen = DrugSummary(ItemSeq("2"), "이부프로펜정 400mg", IngredientCode("INGR_IBUP"), "이부프로펜")
        val rebamipide = DrugSummary(ItemSeq("3"), "레바미피드정 100mg", IngredientCode("INGR_REBA"), "레바미피드")
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("existing-1"),
                    prescriptionId = PrescriptionId("rx-existing"),
                    drug = aspirin,
                    schedule = DosageSchedule.Scheduled(1, 10, 10, EpochMinute(1000L)),
                ),
            ),
        )
        val alarmScheduler = FakeAlarmScheduler()
        val catalog = FakeDrugCatalogRepository(
            contraindications = setOf(IngredientCode("INGR_IBUP") to IngredientCode("INGR_ASPI")),
        )
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(listOf(ibuprofen, rebamipide), dailyCount = 3, totalDays = 3),
            ),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(catalog),
            alarmScheduler = alarmScheduler,
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(12 * 60L), hour = 12, minute = 0),
        )
        val effects = mutableListOf<DurResultEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)

        assertTrue(vm.state.value.hasDanger)
        assertEquals(listOf("레바미피드정 100mg"), vm.state.value.safeDrugs.map { it.name })

        vm.onIntent(DurResultIntent.RequestRegisterAllWithConflicts)
        advanceUntilIdle()
        assertEquals(DurSheetState.ConfirmIncludeConflictDialog, vm.state.value.sheetState)
        assertEquals(1, medRepo.getActiveMedications().size)
        assertTrue(alarmScheduler.scheduledPlans.isEmpty())

        vm.onIntent(DurResultIntent.DismissIncludeConflictDialog)
        assertEquals(DurSheetState.Hidden, vm.state.value.sheetState)

        vm.onIntent(DurResultIntent.RequestRegisterAllWithConflicts)
        assertEquals(DurSheetState.ConfirmIncludeConflictDialog, vm.state.value.sheetState)
        vm.onIntent(DurResultIntent.ConfirmRegisterAllWithConflicts)
        advanceUntilIdle()

        val savedNames = medRepo.getActiveMedications().map { it.drug.name }
        assertEquals(3, savedNames.size)
        assertTrue("이부프로펜정 400mg" in savedNames)
        assertTrue("레바미피드정 100mg" in savedNames)
        assertEquals(
            DurResultEffect.AlarmsRegistered(totalDoses = 9, includedConflicting = true),
            effects.last(),
        )
    }

    @Test
    fun partialWarnOnlyConflictRegistersAllDrugsImmediatelyWithoutDialog() = runTest(dispatcher) {
        val tylenol = DrugSummary(ItemSeq("1"), "타이레놀정 500mg", IngredientCode("INGR_ACET"), "아세트아미노펜")
        val geborin = DrugSummary(ItemSeq("2"), "게보린정", IngredientCode("INGR_ACET"), "아세트아미노펜")
        val rebamipide = DrugSummary(ItemSeq("3"), "레바미피드정 100mg", IngredientCode("INGR_REBA"), "레바미피드")
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("existing-1"),
                    prescriptionId = PrescriptionId("rx-existing"),
                    drug = tylenol,
                    schedule = DosageSchedule.Scheduled(1, 10, 10, EpochMinute(1000L)),
                ),
            ),
        )
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(listOf(geborin, rebamipide), dailyCount = 3, totalDays = 2),
            ),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(12 * 60L), hour = 12, minute = 0),
        )
        val effects = mutableListOf<DurResultEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)

        assertTrue(vm.state.value.hasBlockingConflicts)
        assertFalse(vm.state.value.hasDanger)
        assertTrue(vm.state.value.hasWarn)

        vm.onIntent(DurResultIntent.RequestRegisterAllWithConflicts)
        advanceUntilIdle()

        assertEquals(DurSheetState.Hidden, vm.state.value.sheetState)
        val savedNames = medRepo.getActiveMedications().map { it.drug.name }
        assertEquals(3, savedNames.size)
        assertTrue("게보린정" in savedNames)
        assertTrue("레바미피드정 100mg" in savedNames)
        assertEquals(
            DurResultEffect.AlarmsRegistered(totalDoses = 6, includedConflicting = true),
            effects.last(),
        )
    }

    @Test
    fun allDrugsConflictingCanRegisterAllWithDangerConfirmationAndKeepsCustomSchedule() = runTest(dispatcher) {
        val aspirin = DrugSummary(ItemSeq("1"), "아스피린정", IngredientCode("INGR_ASPI"), "아스피린")
        val ibuprofen = DrugSummary(ItemSeq("2"), "이부프로펜정", IngredientCode("INGR_IBUP"), "이부프로펜")
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("existing-1"),
                    prescriptionId = PrescriptionId("rx-existing"),
                    drug = aspirin,
                    schedule = DosageSchedule.Scheduled(1, 10, 10, EpochMinute(1000L)),
                ),
            ),
        )
        val catalog = FakeDrugCatalogRepository(
            contraindications = setOf(IngredientCode("INGR_IBUP") to IngredientCode("INGR_ASPI")),
        )
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(listOf(ibuprofen), dailyCount = 3, totalDays = 3),
            ),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(catalog),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        val effects = mutableListOf<DurResultEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)

        assertTrue(vm.state.value.safeDrugs.isEmpty())
        assertTrue(vm.state.value.hasDanger)

        val customSpec = CustomScheduleSpec(startDayOffset = 0, dailyTimesMinuteOfDay = listOf(9 * 60), totalDays = 5)
        vm.onIntent(DurResultIntent.ApplyCustomSchedule(customSpec))
        vm.onIntent(DurResultIntent.RequestRegisterAllWithConflicts)
        assertEquals(DurSheetState.ConfirmIncludeConflictDialog, vm.state.value.sheetState)

        vm.onIntent(DurResultIntent.ConfirmRegisterAllWithConflicts)
        advanceUntilIdle()

        val saved = medRepo.getActiveMedications().first { it.drug.itemSeq == ItemSeq("2") }
        assertEquals(customSpec, saved.customScheduleSpec)
        assertEquals(5, saved.scheduledOrNull?.totalDoses)
        assertEquals(
            DurResultEffect.AlarmsRegistered(totalDoses = 5, includedConflicting = true),
            effects.last(),
        )
    }

    @Test
    fun registerAllWithMixedDosagesRecomputesPresetScheduleForAllDrugs() = runTest(dispatcher) {
        val aspirin = DrugSummary(ItemSeq("1"), "아스피린정", IngredientCode("INGR_ASPI"), "아스피린")
        val ibuprofen = DrugSummary(ItemSeq("2"), "이부프로펜정", IngredientCode("INGR_IBUP"), "이부프로펜")
        val plavix = DrugSummary(ItemSeq("3"), "플라빅스정", IngredientCode("INGR_CLOP"), "클로피도그렐")
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("existing-1"),
                    prescriptionId = PrescriptionId("rx-existing"),
                    drug = aspirin,
                    schedule = DosageSchedule.Scheduled(1, 10, 10, EpochMinute(600)),
                ),
            ),
        )
        val catalog = FakeDrugCatalogRepository(
            contraindications = setOf(IngredientCode("INGR_IBUP") to IngredientCode("INGR_ASPI")),
        )
        val alarmScheduler = FakeAlarmScheduler()
        // Conflicting drug has longer duration (1x/30d) than safe drug (3x/5d) so include-all must recompute 15 -> 30
        val rx = ScannedPrescription(
            drugs = listOf(ibuprofen, plavix),
            dailyCount = 3,
            totalDays = 5,
            drugDosages = listOf(
                ScannedDrugDosage(ItemSeq("2"), dailyCount = 1, totalDays = 30),
                ScannedDrugDosage(ItemSeq("3"), dailyCount = 3, totalDays = 5),
            ),
        )
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(rx),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(catalog),
            alarmScheduler = alarmScheduler,
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        val effects = mutableListOf<DurResultEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)

        assertEquals(3, vm.state.value.alarmPlan?.dailyCount)
        assertEquals(15, vm.state.value.alarmPlan?.totalDoses)

        vm.onIntent(DurResultIntent.SelectFirstDoseSlot(FirstDoseSlot.TODAY_DINNER))
        vm.onIntent(DurResultIntent.RequestRegisterAllWithConflicts)
        assertEquals(DurSheetState.ConfirmIncludeConflictDialog, vm.state.value.sheetState)
        vm.onIntent(DurResultIntent.ConfirmRegisterAllWithConflicts)
        advanceUntilIdle()

        val savedPlan = alarmScheduler.scheduledPlans.single().second
        assertEquals(FirstDoseSlot.TODAY_DINNER, savedPlan.firstSlot)
        assertEquals(1, savedPlan.dailyCount)
        assertEquals(30, savedPlan.totalDoses)
        assertEquals(
            DurResultEffect.AlarmsRegistered(totalDoses = 30, includedConflicting = true),
            effects.last(),
        )
    }

    @Test
    fun includeConflictDialogDismissesWhenDangerDrugRemovedAndIgnoresDuringReevaluating() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        var blockCatalog = false
        val aspirin = DrugSummary(ItemSeq("1"), "아스피린정", IngredientCode("INGR_ASPI"), "아스피린")
        val ibuprofen = DrugSummary(ItemSeq("2"), "이부프로펜정", IngredientCode("INGR_IBUP"), "이부프로펜")
        val rebamipide = DrugSummary(ItemSeq("3"), "레바미피드정", IngredientCode("INGR_REBA"), "레바미피드")
        val catalog = object : zero.pilllight.domain.repository.DrugCatalogRepository {
            override suspend fun getAllDrugs() = emptyList<DrugSummary>()
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> {
                if (blockCatalog) gate.await()
                return setOf(IngredientCode("INGR_IBUP") to IngredientCode("INGR_ASPI"))
            }
        }
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("existing-1"),
                    prescriptionId = PrescriptionId("rx-existing"),
                    drug = aspirin,
                    schedule = DosageSchedule.Scheduled(1, 10, 10, EpochMinute(600)),
                ),
            ),
        )
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(listOf(ibuprofen, rebamipide), dailyCount = 3, totalDays = 3),
            ),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(catalog),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)

        vm.onIntent(DurResultIntent.RequestRegisterAllWithConflicts)
        assertEquals(DurSheetState.ConfirmIncludeConflictDialog, vm.state.value.sheetState)

        // Removing the conflicting drug closes the stale confirmation dialog immediately
        vm.onIntent(DurResultIntent.RemoveRecognizedDrug(ItemSeq("2")))
        advanceUntilIdle()
        assertEquals(DurSheetState.Hidden, vm.state.value.sheetState)
        assertFalse(vm.state.value.hasDanger)

        // Request/confirm during Reevaluating are ignored
        blockCatalog = true
        vm.onIntent(DurResultIntent.AddRecognizedDrug(ibuprofen))
        runCurrent()
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Reevaluating)

        vm.onIntent(DurResultIntent.RequestRegisterAllWithConflicts)
        vm.onIntent(DurResultIntent.ConfirmRegisterAllWithConflicts)
        assertEquals(DurSheetState.Hidden, vm.state.value.sheetState)
        assertEquals(1, medRepo.getActiveMedications().size)

        gate.complete(Unit)
        advanceUntilIdle()
    }

    @Test
    fun confirmRegisterAllWithConflictsIgnoredWhenDialogIsClosed() = runTest(dispatcher) {
        val aspirin = DrugSummary(ItemSeq("1"), "아스피린정", IngredientCode("INGR_ASPI"), "아스피린")
        val ibuprofen = DrugSummary(ItemSeq("2"), "이부프로펜정", IngredientCode("INGR_IBUP"), "이부프로펜")
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("existing-1"),
                    prescriptionId = PrescriptionId("rx-existing"),
                    drug = aspirin,
                    schedule = DosageSchedule.Scheduled(1, 10, 10, EpochMinute(600)),
                ),
            ),
        )
        val alarmScheduler = FakeAlarmScheduler()
        val catalog = FakeDrugCatalogRepository(
            contraindications = setOf(IngredientCode("INGR_IBUP") to IngredientCode("INGR_ASPI")),
        )
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(listOf(ibuprofen), dailyCount = 3, totalDays = 3),
            ),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(catalog),
            alarmScheduler = alarmScheduler,
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)

        // Ignored without opening dialog
        vm.onIntent(DurResultIntent.ConfirmRegisterAllWithConflicts)
        advanceUntilIdle()
        assertEquals(1, medRepo.getActiveMedications().size)
        assertTrue(alarmScheduler.scheduledPlans.isEmpty())

        // Ignored after dialog is dismissed
        vm.onIntent(DurResultIntent.RequestRegisterAllWithConflicts)
        assertEquals(DurSheetState.ConfirmIncludeConflictDialog, vm.state.value.sheetState)
        vm.onIntent(DurResultIntent.DismissIncludeConflictDialog)
        vm.onIntent(DurResultIntent.ConfirmRegisterAllWithConflicts)
        advanceUntilIdle()
        assertEquals(1, medRepo.getActiveMedications().size)
        assertTrue(alarmScheduler.scheduledPlans.isEmpty())
    }

    @Test
    fun removingLastDangerDrugClearsConfirmIncludeConflictDialog() = runTest(dispatcher) {
        val aspirin = DrugSummary(ItemSeq("1"), "아스피린정", IngredientCode("INGR_ASPI"), "아스피린")
        val ibuprofen = DrugSummary(ItemSeq("2"), "이부프로펜정", IngredientCode("INGR_IBUP"), "이부프로펜")
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("existing-1"),
                    prescriptionId = PrescriptionId("rx-existing"),
                    drug = aspirin,
                    schedule = DosageSchedule.Scheduled(1, 10, 10, EpochMinute(600)),
                ),
            ),
        )
        val catalog = FakeDrugCatalogRepository(
            contraindications = setOf(IngredientCode("INGR_IBUP") to IngredientCode("INGR_ASPI")),
        )
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(listOf(ibuprofen), dailyCount = 3, totalDays = 3),
            ),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(catalog),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)

        vm.onIntent(DurResultIntent.RequestRegisterAllWithConflicts)
        assertEquals(DurSheetState.ConfirmIncludeConflictDialog, vm.state.value.sheetState)

        vm.onIntent(DurResultIntent.RemoveRecognizedDrug(ItemSeq("2")))
        advanceUntilIdle()
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Exiting)
        assertEquals(DurSheetState.Hidden, vm.state.value.sheetState)
    }

    @Test
    fun registeringAllWithConflictsBlocksDuplicateTapsAndRecoversOnFailure() = runTest(dispatcher) {
        val aspirin = DrugSummary(ItemSeq("1"), "아스피린정", IngredientCode("INGR_ASPI"), "아스피린")
        val ibuprofen = DrugSummary(ItemSeq("2"), "이부프로펜정", IngredientCode("INGR_IBUP"), "이부프로펜")
        val rebamipide = DrugSummary(ItemSeq("3"), "레바미피드정", IngredientCode("INGR_REBA"), "레바미피드")
        val baseRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("existing-1"),
                    prescriptionId = PrescriptionId("rx-existing"),
                    drug = aspirin,
                    schedule = DosageSchedule.Scheduled(1, 10, 10, EpochMinute(600)),
                ),
            ),
        )
        var gate = CompletableDeferred<Unit>()
        var shouldFail = true
        var registerCalls = 0
        val gatedRepo = object : MedicationRepository by baseRepo {
            override suspend fun registerPrescriptionSchedule(
                medications: List<ActiveMedication>,
                alarmEpochMinutes: List<EpochMinute>,
                mealRelation: String,
            ) {
                registerCalls += 1
                gate.await()
                if (shouldFail) {
                    throw IllegalStateException("저장 실패")
                }
                baseRepo.registerPrescriptionSchedule(medications, alarmEpochMinutes, mealRelation)
            }
        }
        val catalog = FakeDrugCatalogRepository(
            contraindications = setOf(IngredientCode("INGR_IBUP") to IngredientCode("INGR_ASPI")),
        )
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(listOf(ibuprofen, rebamipide), dailyCount = 3, totalDays = 2),
            ),
            medicationRepository = gatedRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(catalog),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        val effects = mutableListOf<DurResultEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)

        vm.onIntent(DurResultIntent.RequestRegisterAllWithConflicts)
        assertEquals(DurSheetState.ConfirmIncludeConflictDialog, vm.state.value.sheetState)
        vm.onIntent(DurResultIntent.ConfirmRegisterAllWithConflicts)
        runCurrent()

        assertTrue(vm.state.value.isRegisteringWithConflicts)
        assertFalse(vm.state.value.isRegisteringSafeOnly)
        assertEquals(DurSheetState.Hidden, vm.state.value.sheetState)

        // Rapid taps during RegisteringAlarms are ignored
        vm.onIntent(DurResultIntent.ConfirmRegisterAllWithConflicts)
        vm.onIntent(DurResultIntent.RequestRegisterAllWithConflicts)
        vm.onIntent(DurResultIntent.ConfirmRegisterAlarms)
        runCurrent()
        assertEquals(1, registerCalls)

        // Fail once -> returns to Settled with error message and dialog closed
        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Settled)
        assertEquals("저장 실패", vm.state.value.registrationError)
        assertEquals(DurSheetState.Hidden, vm.state.value.sheetState)
        assertTrue(effects.any { it is DurResultEffect.RegistrationFailed && it.message == "저장 실패" })

        // Retry succeeds and saves all drugs
        shouldFail = false
        gate = CompletableDeferred()
        vm.onIntent(DurResultIntent.RequestRegisterAllWithConflicts)
        assertEquals(DurSheetState.ConfirmIncludeConflictDialog, vm.state.value.sheetState)
        vm.onIntent(DurResultIntent.ConfirmRegisterAllWithConflicts)
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(2, registerCalls)
        assertEquals(3, baseRepo.getActiveMedications().size)
        assertEquals(
            DurResultEffect.AlarmsRegistered(totalDoses = 6, includedConflicting = true),
            effects.last(),
        )
    }

    @Test
    fun removeDrugReevaluationGateBlocksRegisterAllAndAllWarnUnlimitedRegistersImmediately() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        var blockCatalog = false
        val tylenol = DrugSummary(ItemSeq("1"), "타이레놀정", IngredientCode("INGR_ACET"), "아세트아미노펜")
        val geborin = DrugSummary(ItemSeq("2"), "게보린정", IngredientCode("INGR_ACET"), "아세트아미노펜")
        val rebamipide = DrugSummary(ItemSeq("3"), "레바미피드정", IngredientCode("INGR_REBA"), "레바미피드")
        val catalog = object : zero.pilllight.domain.repository.DrugCatalogRepository {
            override suspend fun getAllDrugs() = emptyList<DrugSummary>()
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> {
                if (blockCatalog) gate.await()
                return emptySet()
            }
        }
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("existing-1"),
                    prescriptionId = PrescriptionId("rx-existing"),
                    drug = tylenol,
                    schedule = DosageSchedule.Scheduled(1, 10, 10, EpochMinute(600)),
                ),
            ),
        )
        val vm = DurResultViewModel(
            bagScannerRepository = FakeBagScannerRepository(
                ScannedPrescription(listOf(geborin, rebamipide), dailyCount = 3, totalDays = 2),
            ),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(catalog),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(10 * 60L), hour = 10, minute = 0),
        )
        val effects = mutableListOf<DurResultEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }

        vm.onIntent(DurResultIntent.StartAnalysis)
        advanceUntilIdle()
        vm.onIntent(DurResultIntent.OnRouletteAnimationFinished)

        // Remove safe drug while reevaluation is blocked -> phase stays Settled, reevaluateJob is active
        blockCatalog = true
        vm.onIntent(DurResultIntent.RemoveRecognizedDrug(ItemSeq("3")))
        runCurrent()
        assertTrue(vm.state.value.phase is DurAnalysisPhase.Settled)
        vm.onIntent(DurResultIntent.RequestRegisterAllWithConflicts)
        assertEquals(1, medRepo.getActiveMedications().size)

        // After reevaluation finishes, only conflicting WARN drug remains (safeDrugs empty) -> unlimited registers in 1 tap
        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(vm.state.value.safeDrugs.isEmpty())
        assertTrue(vm.state.value.hasBlockingConflicts)
        assertFalse(vm.state.value.hasDanger)

        val unlimitedSpec = CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(8 * 60),
            duration = zero.pilllight.core.model.ScheduleDuration.Unlimited,
        )
        vm.onIntent(DurResultIntent.ApplyCustomSchedule(unlimitedSpec))
        vm.onIntent(DurResultIntent.RequestRegisterAllWithConflicts)
        advanceUntilIdle()

        assertEquals(DurSheetState.Hidden, vm.state.value.sheetState)
        val saved = medRepo.getActiveMedications().first { it.drug.itemSeq == ItemSeq("2") }
        assertTrue(saved.isUnlimitedSchedule)
        assertEquals(0, saved.scheduledOrNull?.totalDoses)
        assertEquals(
            DurResultEffect.AlarmsRegistered(totalDoses = 0, includedConflicting = true),
            effects.last(),
        )
    }
}
