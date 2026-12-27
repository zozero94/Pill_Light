package zero.friends.pilllight.feature.mybags

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.AddDrugToBagOutcome
import zero.friends.pilllight.core.model.BagDetailTarget
import zero.friends.pilllight.core.model.CardGroupId
import zero.friends.pilllight.core.model.CustomScheduleSpec
import zero.friends.pilllight.core.model.DosageSchedule
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.IngredientCode
import zero.friends.pilllight.core.model.ItemSeq
import zero.friends.pilllight.core.model.MedicationId
import zero.friends.pilllight.core.model.PrescriptionId
import zero.friends.pilllight.core.testing.FakeAlarmScheduler
import zero.friends.pilllight.core.testing.FakeClockProvider
import zero.friends.pilllight.core.testing.FakeDrugCatalogRepository
import zero.friends.pilllight.core.testing.FakeMedicationRepository
import zero.friends.pilllight.domain.usecase.EvaluateDurSignalUseCase
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class BagDetailViewModelTest {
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
    fun loadsGroupWithLiveDurConflictRenameAndAlarmToggle() = runTest(dispatcher) {
        val ibuprofen = DrugSummary(ItemSeq("1"), "이부프로펜정", IngredientCode("INGR_IBUP"), "이부프로펜", "소염진통", "진통")
        val aspirin = DrugSummary(ItemSeq("2"), "아스피린정", IngredientCode("INGR_ASPI"), "아스피린", "항혈전", "혈전예방")
        val catalog = FakeDrugCatalogRepository(
            drugs = listOf(ibuprofen, aspirin),
            contraindications = setOf(IngredientCode("INGR_IBUP") to IngredientCode("INGR_ASPI")),
        )
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("m1"),
                    prescriptionId = PrescriptionId("rx-1"),
                    drug = ibuprofen,
                    schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 6, totalDoses = 9, nextAlarmAt = EpochMinute(1000L)),
                    bagTitle = "감기약",
                    cardGroupId = CardGroupId("g-1"),
                ),
                ActiveMedication(
                    id = MedicationId("m2"),
                    prescriptionId = PrescriptionId("rx-2"),
                    drug = aspirin,
                    schedule = DosageSchedule.Scheduled(dailyCount = 1, remainingDoses = 10, totalDoses = 10, nextAlarmAt = EpochMinute(1100L)),
                    bagTitle = "아침약",
                    cardGroupId = CardGroupId("g-2"),
                ),
            ),
        )
        val vm = BagDetailViewModel(
            cardGroupId = CardGroupId("g-1"),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(catalog),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(9 * 60L), hour = 9, minute = 0),
            alarmScheduler = FakeAlarmScheduler(),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()

        assertTrue(vm.state.value.isLoaded)
        assertEquals("감기약", vm.state.value.title)
        assertEquals(1, vm.state.value.durAlerts.size)
        assertTrue(vm.state.value.alarmEnabled)

        vm.onIntent(BagDetailIntent.OpenRenameSheet)
        vm.onIntent(BagDetailIntent.UpdateRenameInput("아침\n감기\r약"))
        assertEquals(
            "아침 감기 약",
            (vm.state.value.sheetState as BagDetailSheetState.RenameTitle).input,
        )
        vm.onIntent(BagDetailIntent.UpdateRenameInput("가".repeat(40)))
        assertEquals(
            30,
            (vm.state.value.sheetState as BagDetailSheetState.RenameTitle).input.length,
        )
        vm.onIntent(BagDetailIntent.UpdateRenameInput(""))
        vm.onIntent(BagDetailIntent.SubmitRename)
        advanceUntilIdle()
        assertEquals("감기약", vm.state.value.title)
        assertTrue(vm.state.value.sheetState is BagDetailSheetState.RenameTitle)

        vm.onIntent(BagDetailIntent.UpdateRenameInput("\n\r  "))
        vm.onIntent(BagDetailIntent.SubmitRename)
        advanceUntilIdle()
        assertEquals("감기약", vm.state.value.title)
        assertTrue(vm.state.value.sheetState is BagDetailSheetState.RenameTitle)

        vm.onIntent(BagDetailIntent.UpdateRenameInput("저녁 감기약"))
        vm.onIntent(BagDetailIntent.SubmitRename)
        advanceUntilIdle()
        assertEquals("저녁 감기약", vm.state.value.title)

        vm.onIntent(BagDetailIntent.ToggleAlarm(false))
        advanceUntilIdle()
        assertFalse(vm.state.value.alarmEnabled)

        vm.onIntent(
            BagDetailIntent.ApplySchedule(
                CustomScheduleSpec(startDayOffset = 1, dailyTimesMinuteOfDay = listOf(9 * 60, 21 * 60), totalDays = 2),
            ),
        )
        advanceUntilIdle()
        assertTrue(vm.state.value.alarmEnabled)
        assertEquals(2, vm.state.value.dailyCount)
        assertEquals(4, vm.state.value.totalDoses)
        assertEquals(listOf(9 * 60, 21 * 60), vm.state.value.customDailyTimesMinuteOfDay)
        assertEquals(1, vm.state.value.startDayOffset)
        assertEquals("매일 2번 (오전 9:00 · 오후 9:00)", vm.state.value.alarmTimesSummary)

        // Weekly once-a-week schedule (28 days = 4 Thursdays starting day 0 -> day 0 09:00 is >= now 09:00)
        vm.onIntent(
            BagDetailIntent.ApplySchedule(
                CustomScheduleSpec(
                    startDayOffset = 0,
                    dailyTimesMinuteOfDay = listOf(9 * 60),
                    totalDays = 28,
                    recurrence = zero.friends.pilllight.core.model.DoseRecurrence.Weekly(setOf(4)),
                ),
            ),
        )
        advanceUntilIdle()
        assertEquals(1, vm.state.value.dailyCount)
        assertEquals(4, vm.state.value.totalDoses)
        assertEquals("매주 목요일 (오전 9:00)", vm.state.value.alarmTimesSummary)
        assertEquals(
            zero.friends.pilllight.core.model.DoseRecurrence.Weekly(setOf(4)),
            vm.state.value.savedScheduleSpec?.recurrence,
        )

        // Turning alarm OFF then reopening a fresh ViewModel instance and turning ON must restore
        // the persisted 28-day weekly schedule from repository (not from in-memory cache).
        vm.onIntent(BagDetailIntent.ToggleAlarm(false))
        advanceUntilIdle()
        assertFalse(vm.state.value.alarmEnabled)

        val reopenedVm = BagDetailViewModel(
            cardGroupId = CardGroupId("g-1"),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(catalog),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(9 * 60L), hour = 9, minute = 0),
            alarmScheduler = FakeAlarmScheduler(),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        assertFalse(reopenedVm.state.value.alarmEnabled)

        reopenedVm.onIntent(BagDetailIntent.ToggleAlarm(true))
        advanceUntilIdle()
        assertTrue(reopenedVm.state.value.alarmEnabled)
        assertEquals("매주 목요일 (오전 9:00)", reopenedVm.state.value.alarmTimesSummary)
        assertEquals(
            zero.friends.pilllight.core.model.DoseRecurrence.Weekly(setOf(4)),
            reopenedVm.state.value.savedScheduleSpec?.recurrence,
        )
    }

    @Test
    fun mergedLegacyNullSpecAndCustomSpecDoesNotOverwriteGroupWithSingleChildSpec() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val morning = EpochMinute(8 * 60L)
        val lunch = EpochMinute(12 * 60L + 30L)
        val dinner = EpochMinute(18 * 60L + 30L)
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("m-legacy"),
                    prescriptionId = PrescriptionId("rx-legacy"),
                    drug = DrugSummary(ItemSeq("1"), "내과처방약"),
                    schedule = DosageSchedule.Scheduled(3, 3, 3, morning),
                    cardGroupId = CardGroupId("grp-mixed"),
                    customScheduleSpec = null,
                ),
            ),
            alarmEpochMinutes = listOf(morning, lunch, dinner),
        )
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("m-custom"),
                    prescriptionId = PrescriptionId("rx-custom"),
                    drug = DrugSummary(ItemSeq("2"), "영양제"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, morning),
                    cardGroupId = CardGroupId("grp-mixed"),
                    customScheduleSpec = CustomScheduleSpec(
                        startDayOffset = 0,
                        dailyTimesMinuteOfDay = listOf(8 * 60),
                        totalDays = 30,
                    ),
                ),
            ),
            alarmEpochMinutes = listOf(morning),
        )

        val vm = BagDetailViewModel(
            cardGroupId = CardGroupId("grp-mixed"),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(7 * 60L), hour = 7, minute = 0),
            alarmScheduler = FakeAlarmScheduler(),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()

        assertTrue(vm.state.value.isMerged)
        // Must infer unified 3x/day schedule from pending alarms instead of adopting the 1x/day supplement spec
        assertEquals(3, vm.state.value.savedScheduleSpec?.dailyCount)
        assertTrue(vm.state.value.alarmTimesSummary.contains("매일 3번"))
    }

    @Test
    fun completeAndDeletePermanentlyEmitNavigateBack() = runTest(dispatcher) {
        val drug = DrugSummary(ItemSeq("1"), "타이레놀", IngredientCode("INGR_ACET"), "아세트아미노펜", "해열진통", "해열")
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("m1"),
                    prescriptionId = PrescriptionId("rx-1"),
                    drug = drug,
                    schedule = DosageSchedule.Scheduled(dailyCount = 1, remainingDoses = 3, totalDoses = 3, nextAlarmAt = EpochMinute(1000L)),
                    bagTitle = "두통약",
                    cardGroupId = CardGroupId("g-1"),
                ),
            ),
        )
        val vm = BagDetailViewModel(
            cardGroupId = CardGroupId("g-1"),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        val effects = mutableListOf<BagDetailEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }
        advanceUntilIdle()

        vm.onIntent(BagDetailIntent.CompleteGroup)
        advanceUntilIdle()
        assertTrue(medRepo.getActiveMedications().single().isCompleted)
        assertTrue(BagDetailEffect.NavigateBack in effects)

        // Completed cards use BagDetailTarget.CompletedBag(prescriptionId) when reopened from Completed tab or Home past card
        val completedVm = BagDetailViewModel(
            target = BagDetailTarget.CompletedBag(PrescriptionId("rx-1")),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        assertTrue(completedVm.state.value.isCompleted)
        completedVm.onIntent(BagDetailIntent.OpenDeleteConfirm)
        completedVm.onIntent(BagDetailIntent.ConfirmDeletePermanently)
        advanceUntilIdle()
        assertTrue(medRepo.getActiveMedications().isEmpty())
    }

    @Test
    fun openAddDrugSearchOnlyFiresOnActiveBagAndDetectsIntraBagContraindication() = runTest(dispatcher) {
        val ibuprofen = DrugSummary(ItemSeq("1"), "이부프로펜정", IngredientCode("INGR_IBUP"), "이부프로펜", "소염진통", "진통")
        val aspirin = DrugSummary(ItemSeq("2"), "아스피린정", IngredientCode("INGR_ASPI"), "아스피린", "항혈전", "혈전예방")
        val catalog = FakeDrugCatalogRepository(
            drugs = listOf(ibuprofen, aspirin),
            contraindications = setOf(IngredientCode("INGR_IBUP") to IngredientCode("INGR_ASPI")),
        )
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("m1"),
                    prescriptionId = PrescriptionId("rx-1"),
                    drug = ibuprofen,
                    schedule = DosageSchedule.Scheduled(1, 3, 3, EpochMinute(1000L)),
                    cardGroupId = CardGroupId("g-solo"),
                ),
            ),
        )
        val vm = BagDetailViewModel(
            cardGroupId = CardGroupId("g-solo"),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(catalog),
            clockProvider = FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        assertTrue(vm.state.value.durAlerts.isEmpty())

        vm.onIntent(BagDetailIntent.OpenAddDrugSearch)
        assertEquals(BagDetailEffect.OpenAddDrugSearch(CardGroupId("g-solo")), vm.effect.first())

        // Adding contraindicated drug into the ONLY active bag must trigger intra-prescription DUR alert
        assertEquals(AddDrugToBagOutcome.Added, medRepo.addDrugToCardGroup(CardGroupId("g-solo"), aspirin))
        advanceUntilIdle()
        assertEquals(2, vm.state.value.medications.size)
        assertEquals(1, vm.state.value.durAlerts.size)
        assertTrue(vm.state.value.durAlerts.single().isIntraPrescription)

        // Completed bag ignores OpenAddDrugSearch
        medRepo.completeCardGroup(CardGroupId("g-solo"), completedAt = EpochMinute(2000L))
        advanceUntilIdle()
        val completedEffects = mutableListOf<BagDetailEffect>()
        val completedVm = BagDetailViewModel(
            target = BagDetailTarget.CompletedBag(PrescriptionId("rx-1")),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(catalog),
            clockProvider = FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            completedVm.effect.collect { completedEffects += it }
        }
        advanceUntilIdle()
        completedVm.onIntent(BagDetailIntent.OpenAddDrugSearch)
        advanceUntilIdle()
        assertTrue(completedEffects.none { it is BagDetailEffect.OpenAddDrugSearch })
    }

    @Test
    fun detectsIntraBagDuplicateIngredientWarning() = runTest(dispatcher) {
        val tylenol = DrugSummary(ItemSeq("1"), "타이레놀정 500mg", IngredientCode("INGR_ACET"), "아세트아미노펜", "해열진통", "해열")
        val codewon = DrugSummary(ItemSeq("2"), "코대원정", IngredientCode("INGR_ACET"), "아세트아미노펜", "감기", "기침")
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("m1"),
                    prescriptionId = PrescriptionId("rx-1"),
                    drug = tylenol,
                    schedule = DosageSchedule.Scheduled(3, 9, 9, EpochMinute(1000L)),
                    cardGroupId = CardGroupId("g-dup"),
                ),
            ),
        )
        val vm = BagDetailViewModel(
            cardGroupId = CardGroupId("g-dup"),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        assertTrue(vm.state.value.durAlerts.isEmpty())

        assertEquals(AddDrugToBagOutcome.Added, medRepo.addDrugToCardGroup(CardGroupId("g-dup"), codewon))
        advanceUntilIdle()
        assertEquals(1, vm.state.value.durAlerts.size)
        assertEquals(zero.friends.pilllight.core.model.DurSignal.WARN, vm.state.value.durAlerts.single().severity)
        assertTrue(vm.state.value.durAlerts.single().isIntraPrescription)
    }

    @Test
    fun restoresPartiallyTakenScheduledCompletedBagAndPrnCompletedBag() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val alarmScheduler = FakeAlarmScheduler()
        val slot1 = EpochMinute(8 * 60L)
        val slot2 = EpochMinute(12 * 60L + 30L)
        val alarms = (0 until 9).map { idx -> EpochMinute((idx + 1) * 8 * 60L) }
        val med = ActiveMedication(
            id = MedicationId("rx-restore-0"),
            prescriptionId = PrescriptionId("rx-restore"),
            drug = DrugSummary(ItemSeq("1"), "감기약", IngredientCode("C1"), "성분1", "감기", "완화"),
            schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 9, totalDoses = 9, nextAlarmAt = alarms.first()),
            cardGroupId = CardGroupId("g-restore"),
        )
        medRepo.registerPrescriptionSchedule(listOf(med), alarms)
        medRepo.takeTimelineSlot(alarms[0], slot1)
        medRepo.takeTimelineSlot(alarms[1], slot2)
        assertEquals(2, medRepo.countTakenSchedules(PrescriptionId("rx-restore")))

        medRepo.completeCardGroup(CardGroupId("g-restore"), EpochMinute(24 * 60L))
        assertTrue(medRepo.getActiveMedications().single().isCompleted)

        val effects = mutableListOf<BagDetailEffect>()
        val vm = BagDetailViewModel(
            target = BagDetailTarget.CompletedBag(PrescriptionId("rx-restore")),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(25 * 60L), hour = 1, minute = 0),
            alarmScheduler = alarmScheduler,
            durDispatcher = dispatcher,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }
        advanceUntilIdle()
        assertTrue(vm.state.value.isCompleted)

        vm.onIntent(BagDetailIntent.RestoreCompletedBag)
        advanceUntilIdle()

        val restored = medRepo.getActiveMedications().single()
        assertFalse(restored.isCompleted)
        assertTrue(restored.isScheduled)
        assertEquals(7, restored.scheduledOrNull?.remainingDoses)
        assertEquals(9, restored.scheduledOrNull?.totalDoses)
        assertEquals(1, alarmScheduler.syncedUnifiedSlots.size)
        assertEquals(7, alarmScheduler.syncedUnifiedSlots.single().size)
        assertTrue(effects.any { it is BagDetailEffect.ShowToast && it.message == "복용 중 목록으로 되돌렸어요" })
        assertTrue(effects.any { it is BagDetailEffect.NavigateBack })

        // PRN completed bag restores as AsNeeded without pending alarms
        val prnRepo = FakeMedicationRepository()
        val prnScheduler = FakeAlarmScheduler()
        prnRepo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("rx-prn-0"),
                prescriptionId = PrescriptionId("rx-prn"),
                drug = DrugSummary(ItemSeq("2"), "타이레놀정", IngredientCode("C2"), "아세트아미노펜", "해열진통", "완화"),
                schedule = DosageSchedule.AsNeeded,
                cardGroupId = CardGroupId("g-prn"),
                mealRelation = "필요시 복용",
            ),
        )
        prnRepo.completeCardGroup(CardGroupId("g-prn"), EpochMinute(100L))
        val prnVm = BagDetailViewModel(
            target = BagDetailTarget.CompletedBag(PrescriptionId("rx-prn")),
            medicationRepository = prnRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(),
            alarmScheduler = prnScheduler,
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        prnVm.onIntent(BagDetailIntent.RestoreCompletedBag)
        advanceUntilIdle()

        val restoredPrn = prnRepo.getActiveMedications().single()
        assertFalse(restoredPrn.isCompleted)
        assertEquals(DosageSchedule.AsNeeded, restoredPrn.schedule)
        assertTrue(prnScheduler.syncedUnifiedSlots.single().isEmpty())
    }
}
