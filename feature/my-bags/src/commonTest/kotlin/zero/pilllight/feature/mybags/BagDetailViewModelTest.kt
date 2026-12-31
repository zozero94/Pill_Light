package zero.pilllight.feature.mybags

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
import zero.pilllight.core.model.AddDrugToBagOutcome
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.DosageSchedule
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.DurAlert
import zero.pilllight.core.model.DurAlertType
import zero.pilllight.core.model.DurSignal
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.RemoveDrugFromBagOutcome
import zero.pilllight.core.model.ScheduleDuration
import zero.pilllight.core.model.UtcOffsetMinutes
import zero.pilllight.core.testing.FakeAlarmScheduler
import zero.pilllight.core.testing.FakeClockProvider
import zero.pilllight.core.testing.FakeDrugCatalogRepository
import zero.pilllight.core.testing.FakeMedicationRepository
import zero.pilllight.domain.repository.MedicationRepository
import zero.pilllight.domain.usecase.EvaluateDurSignalUseCase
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
                    recurrence = zero.pilllight.core.model.DoseRecurrence.Weekly(setOf(4)),
                ),
            ),
        )
        advanceUntilIdle()
        assertEquals(1, vm.state.value.dailyCount)
        assertEquals(4, vm.state.value.totalDoses)
        assertEquals("매주 목요일 (오전 9:00)", vm.state.value.alarmTimesSummary)
        assertEquals(
            zero.pilllight.core.model.DoseRecurrence.Weekly(setOf(4)),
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
            zero.pilllight.core.model.DoseRecurrence.Weekly(setOf(4)),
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
        assertEquals(zero.pilllight.core.model.DurSignal.WARN, vm.state.value.durAlerts.single().severity)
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

    @Test
    fun restoreCompletedBagHandlesFullCompletionZeroTakenActiveGuardMinIntervalAndShortWeeklySpec() = runTest(dispatcher) {
        // 1. Full completion (9/9) -> restore -> take 2 -> complete -> restore again
        val fullRepo = FakeMedicationRepository()
        val fullScheduler = FakeAlarmScheduler()
        val alarms = (0 until 9).map { idx -> EpochMinute((idx + 1) * 8 * 60L) }
        fullRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-full-0"),
                    prescriptionId = PrescriptionId("rx-full"),
                    drug = DrugSummary(ItemSeq("1"), "항생제"),
                    schedule = DosageSchedule.Scheduled(3, 9, 9, alarms.first()),
                    cardGroupId = CardGroupId("g-full"),
                ),
            ),
            alarmEpochMinutes = alarms,
        )
        alarms.forEach { slot -> fullRepo.takeTimelineSlot(slot, slot + 1L) }
        assertEquals(9, fullRepo.countTakenSchedules(PrescriptionId("rx-full")))
        assertTrue(fullRepo.getActiveMedications().single().isCompleted)

        val fullVm = BagDetailViewModel(
            target = BagDetailTarget.CompletedBag(PrescriptionId("rx-full")),
            medicationRepository = fullRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(100 * 60L), hour = 4, minute = 0),
            alarmScheduler = fullScheduler,
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        fullVm.onIntent(BagDetailIntent.RestoreCompletedBag)
        advanceUntilIdle()

        val firstRestore = fullRepo.getActiveMedications().single().scheduledOrNull!!
        assertEquals(9, firstRestore.remainingDoses)
        assertEquals(18, firstRestore.totalDoses)
        val firstPending = fullRepo.getPendingAlarmMinutesForPrescriptions(listOf(PrescriptionId("rx-full")))
        assertEquals(9, firstPending.size)
        // Take 2 more doses (re-querying live next slot because 08:01 + 5h shifts 12:30 -> 13:01)
        val slotA = fullRepo.getFirstPendingSlotMinute()!!
        fullRepo.takeTimelineSlot(slotA, slotA + 1L)
        val slotB = fullRepo.getFirstPendingSlotMinute()!!
        fullRepo.takeTimelineSlot(slotB, slotB + 1L)
        fullRepo.completeCardGroup(fullRepo.getActiveMedications().single().effectiveCardGroupId, slotB + 10L)
        assertTrue(fullRepo.getActiveMedications().single().isCompleted)

        val secondVm = BagDetailViewModel(
            target = BagDetailTarget.CompletedBag(PrescriptionId("rx-full")),
            medicationRepository = fullRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = slotB + 12 * 60L, hour = 1, minute = 0),
            alarmScheduler = fullScheduler,
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        secondVm.onIntent(BagDetailIntent.RestoreCompletedBag)
        advanceUntilIdle()
        val secondRestore = fullRepo.getActiveMedications().single().scheduledOrNull!!
        assertEquals(7, secondRestore.remainingDoses)
        assertEquals(18, secondRestore.totalDoses)

        // 2. Zero taken completed bag restores starting from dose 1 with all scheduled alarms
        val zeroRepo = FakeMedicationRepository()
        val start = EpochMinute(10 * 24 * 60L + 8 * 60L)
        zeroRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-zero-0"),
                    prescriptionId = PrescriptionId("rx-zero"),
                    drug = DrugSummary(ItemSeq("2"), "위장약"),
                    schedule = DosageSchedule.Scheduled(2, 4, 4, start),
                    cardGroupId = CardGroupId("g-zero"),
                ),
            ),
            alarmEpochMinutes = listOf(start, start + 600L, start + 1440L, start + 2040L),
        )
        zeroRepo.completeCardGroup(CardGroupId("g-zero"), start + 10L)
        val zeroVm = BagDetailViewModel(
            target = BagDetailTarget.CompletedBag(PrescriptionId("rx-zero")),
            medicationRepository = zeroRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = start + 20L, hour = 8, minute = 20),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        zeroVm.onIntent(BagDetailIntent.RestoreCompletedBag)
        advanceUntilIdle()
        val zeroRestored = zeroRepo.getActiveMedications().single().scheduledOrNull!!
        assertEquals(4, zeroRestored.remainingDoses)
        assertEquals(4, zeroRestored.totalDoses)

        // 3. Active bag ignores RestoreCompletedBag
        val activeVm = BagDetailViewModel(
            target = BagDetailTarget.ActiveGroup(CardGroupId("g-zero")),
            medicationRepository = zeroRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = start + 25L, hour = 8, minute = 25),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        val beforeActive = zeroRepo.getActiveMedications().single()
        activeVm.onIntent(BagDetailIntent.RestoreCompletedBag)
        advanceUntilIdle()
        assertEquals(beforeActive, zeroRepo.getActiveMedications().single())

        // 4. Recent lastTakenAt skips slots closer than minIntervalFor(dailyCount = 3 -> 5h)
        val gapRepo = FakeMedicationRepository()
        val day0 = EpochMinute(20_813L * 24 * 60L)
        val morning = day0 + 8 * 60L
        val lunch = day0 + 12 * 60L + 30L
        val dinner = day0 + 18 * 60L + 30L
        gapRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-gap-0"),
                    prescriptionId = PrescriptionId("rx-gap"),
                    drug = DrugSummary(ItemSeq("3"), "감기약"),
                    schedule = DosageSchedule.Scheduled(3, 3, 3, morning),
                    cardGroupId = CardGroupId("g-gap"),
                    lastTakenAt = morning,
                ),
            ),
            alarmEpochMinutes = listOf(morning, lunch, dinner),
        )
        gapRepo.takeTimelineSlot(morning, morning + 60L) // taken at 09:00 -> min 5h gap = 14:00 (skips 12:30 lunch)
        gapRepo.completeCardGroup(CardGroupId("g-gap"), morning + 70L)
        val gapVm = BagDetailViewModel(
            target = BagDetailTarget.CompletedBag(PrescriptionId("rx-gap")),
            medicationRepository = gapRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = morning + 90L, hour = 9, minute = 30),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        gapVm.onIntent(BagDetailIntent.RestoreCompletedBag)
        advanceUntilIdle()
        val gapPending = gapRepo.getPendingAlarmMinutesForPrescriptions(listOf(PrescriptionId("rx-gap")))
        assertEquals(2, gapPending.size)
        assertTrue(gapPending.first() >= (morning + 60L + 5 * 60L))

        // 5. Short Weekly spec yields fewer alarms than needed -> taken + remaining == total invariant preserved
        val weeklyRepo = FakeMedicationRepository()
        val weeklySpec = zero.pilllight.core.model.CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(8 * 60),
            totalDays = 2,
            recurrence = zero.pilllight.core.model.DoseRecurrence.Weekly(setOf(0)),
        )
        weeklyRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-week-0"),
                    prescriptionId = PrescriptionId("rx-week"),
                    drug = DrugSummary(ItemSeq("4"), "주간약"),
                    schedule = DosageSchedule.Scheduled(1, 5, 5, morning),
                    cardGroupId = CardGroupId("g-week"),
                    customScheduleSpec = weeklySpec,
                ),
            ),
            alarmEpochMinutes = listOf(morning, morning + 7 * 1440L, morning + 14 * 1440L, morning + 21 * 1440L, morning + 28 * 1440L),
        )
        weeklyRepo.takeTimelineSlot(morning, morning)
        weeklyRepo.completeCardGroup(CardGroupId("g-week"), morning + 10L)
        val weeklyVm = BagDetailViewModel(
            target = BagDetailTarget.CompletedBag(PrescriptionId("rx-week")),
            medicationRepository = weeklyRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = day0 + 1440L + 7 * 60L, hour = 7, minute = 0),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        weeklyVm.onIntent(BagDetailIntent.RestoreCompletedBag)
        advanceUntilIdle()
        val weeklyRestored = weeklyRepo.getActiveMedications().single().scheduledOrNull!!
        assertEquals(1 + weeklyRestored.remainingDoses, weeklyRestored.totalDoses)
    }

    @Test
    fun staleStartDayOffsetResolvesFromPendingAlarmsAndResetsOnReenable() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val day0 = 20_814L * 1440L
        val todayNoon = EpochMinute(day0 + 12 * 60L)
        val tomorrowNoon = EpochMinute(day0 + 1440L + 12 * 60L)
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("m-stale"),
                    prescriptionId = PrescriptionId("rx-stale"),
                    drug = DrugSummary(ItemSeq("1"), "비타민C"),
                    schedule = DosageSchedule.Scheduled(2, 2, 1, todayNoon),
                    cardGroupId = CardGroupId("g-stale"),
                    customScheduleSpec = CustomScheduleSpec(
                        startDayOffset = 1,
                        dailyTimesMinuteOfDay = listOf(12 * 60),
                        totalDays = 2,
                    ),
                ),
            ),
            alarmEpochMinutes = listOf(todayNoon, tomorrowNoon),
        )

        val vm = BagDetailViewModel(
            cardGroupId = CardGroupId("g-stale"),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(day0 + 11 * 60L + 45L), hour = 11, minute = 45),
            alarmScheduler = FakeAlarmScheduler(),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()

        // Persisted startDayOffset=1 must resolve to 0 when earliest pending alarm is today
        assertEquals(0, vm.state.value.startDayOffset)
        assertEquals(11 * 60 + 45, vm.state.value.currentMinuteOfDay)

        // Turning alarm off and back on must reset stale startDayOffset to 0
        vm.onIntent(BagDetailIntent.ToggleAlarm(false))
        advanceUntilIdle()
        assertEquals(0, vm.state.value.startDayOffset)

        vm.onIntent(BagDetailIntent.ToggleAlarm(true))
        advanceUntilIdle()
        assertTrue(vm.state.value.alarmEnabled)
        assertEquals(0, vm.state.value.startDayOffset)
        assertEquals(todayNoon, medRepo.getPendingAlarmMinutesForPrescriptions(listOf(PrescriptionId("rx-stale"))).minOrNull())
    }

    @Test
    fun removeConflictingDrugResolvesDurWithoutUnnecessaryAlarmResync() = runTest(dispatcher) {
        val ibuprofen = DrugSummary(ItemSeq("1"), "이부프로펜정", IngredientCode("INGR_IBUP"), "이부프로펜", "소염진통", "진통")
        val aspirin = DrugSummary(ItemSeq("2"), "아스피린정", IngredientCode("INGR_ASPI"), "아스피린", "항혈전", "혈전예방")
        val catalog = FakeDrugCatalogRepository(
            drugs = listOf(ibuprofen, aspirin),
            contraindications = setOf(IngredientCode("INGR_IBUP") to IngredientCode("INGR_ASPI")),
        )
        val alarmScheduler = FakeAlarmScheduler()
        val slot = EpochMinute(20_000L)
        val medRepo = FakeMedicationRepository()
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("m-ibu"),
                    prescriptionId = PrescriptionId("rx-dur"),
                    cardGroupId = CardGroupId("g-dur"),
                    drug = ibuprofen,
                    schedule = DosageSchedule.Scheduled(1, 2, 2, slot),
                ),
                ActiveMedication(
                    id = MedicationId("m-asp"),
                    prescriptionId = PrescriptionId("rx-dur"),
                    cardGroupId = CardGroupId("g-dur"),
                    drug = aspirin,
                    schedule = DosageSchedule.Scheduled(1, 2, 2, slot),
                ),
            ),
            alarmEpochMinutes = listOf(slot, slot + 1440L),
        )
        val vm = BagDetailViewModel(
            cardGroupId = CardGroupId("g-dur"),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(catalog),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(19_000L)),
            alarmScheduler = alarmScheduler,
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        assertTrue(vm.state.value.durAlerts.isNotEmpty())

        vm.onIntent(BagDetailIntent.OpenRemoveDrugConfirm(MedicationId("m-asp")))
        val sheet = vm.state.value.sheetState as BagDetailSheetState.ConfirmRemoveDrug
        assertFalse(sheet.isLastDrugInBag)
        assertFalse(sheet.emptiesSubPrescription)

        vm.onIntent(BagDetailIntent.ConfirmRemoveDrug)
        advanceUntilIdle()

        assertEquals(BagDetailSheetState.Hidden, vm.state.value.sheetState)
        assertEquals("'아스피린정'을(를) 약봉투에서 삭제했어요", vm.state.value.feedbackBanner)
        assertEquals(listOf(MedicationId("m-ibu")), vm.state.value.medications.map { it.id })
        assertTrue(vm.state.value.durAlerts.isEmpty())
        assertTrue(alarmScheduler.syncedUnifiedSlots.isEmpty())
        assertEquals(listOf(slot, slot + 1440L), medRepo.getPendingAlarmMinutesForPrescriptions(listOf(PrescriptionId("rx-dur"))))
    }

    @Test
    fun removeSoleDrugOfSubPrescriptionAutoGraduatesAndResyncsAlarms() = runTest(dispatcher) {
        val slotA = EpochMinute(30_000L)
        val slotB = EpochMinute(30_360L)
        val alarmScheduler = FakeAlarmScheduler()
        val medRepo = FakeMedicationRepository()
        val folderA = medRepo.createFolder("폴더A", emptyList(), EpochMinute(28_000L))
        val folderB = medRepo.createFolder("폴더B", emptyList(), EpochMinute(28_001L))
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("m-a"),
                    prescriptionId = PrescriptionId("rx-a"),
                    folderId = folderA.id,
                    bagTitle = "봉투A",
                    drug = DrugSummary(ItemSeq("1"), "약A"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slotA),
                ),
            ),
            alarmEpochMinutes = listOf(slotA),
        )
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("m-b"),
                    prescriptionId = PrescriptionId("rx-b"),
                    folderId = folderB.id,
                    bagTitle = "봉투B",
                    drug = DrugSummary(ItemSeq("2"), "약B"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slotB),
                ),
            ),
            alarmEpochMinutes = listOf(slotB),
        )
        medRepo.mergeCardGroups(CardGroupId("rx-b"), CardGroupId("rx-a"), UtcOffsetMinutes(540L))

        val vm = BagDetailViewModel(
            cardGroupId = CardGroupId("grp-rx-a"),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(29_000L)),
            alarmScheduler = alarmScheduler,
            durDispatcher = dispatcher,
        )
        val effects = mutableListOf<BagDetailEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }
        advanceUntilIdle()
        assertTrue(vm.state.value.isMerged)

        vm.onIntent(BagDetailIntent.OpenRemoveDrugConfirm(MedicationId("m-a")))
        val sheet = vm.state.value.sheetState as BagDetailSheetState.ConfirmRemoveDrug
        assertFalse(sheet.isLastDrugInBag)
        assertTrue(sheet.emptiesSubPrescription)
        assertTrue(sheet.willUnmergeRemainingBag)
        assertTrue(sheet.hasAlarm)

        vm.onIntent(BagDetailIntent.ConfirmRemoveDrug)
        advanceUntilIdle()

        val graduated = medRepo.getActiveMedications().single()
        assertEquals(MedicationId("m-b"), graduated.id)
        assertEquals(CardGroupId(""), graduated.cardGroupId)
        assertEquals(folderB.id, graduated.folderId)
        assertEquals(null, graduated.originalFolderId)
        assertEquals(listOf(listOf(slotB)), alarmScheduler.syncedUnifiedSlots)
        assertTrue(effects.any { it is BagDetailEffect.ShowToast })
        assertTrue(BagDetailEffect.NavigateBack in effects)
    }

    @Test
    fun removeLastDrugDeletesBagClearsAlarmsAndNavigatesBack() = runTest(dispatcher) {
        val slot = EpochMinute(40_000L)
        val alarmScheduler = FakeAlarmScheduler()
        val medRepo = FakeMedicationRepository()
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("only-1"),
                    prescriptionId = PrescriptionId("rx-only"),
                    cardGroupId = CardGroupId("g-only"),
                    drug = DrugSummary(ItemSeq("1"), "마지막약"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slot),
                ),
            ),
            alarmEpochMinutes = listOf(slot),
        )
        val vm = BagDetailViewModel(
            cardGroupId = CardGroupId("g-only"),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(39_000L)),
            alarmScheduler = alarmScheduler,
            durDispatcher = dispatcher,
        )
        val effects = mutableListOf<BagDetailEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }
        advanceUntilIdle()

        vm.onIntent(BagDetailIntent.OpenRemoveDrugConfirm(MedicationId("only-1")))
        val sheet = vm.state.value.sheetState as BagDetailSheetState.ConfirmRemoveDrug
        assertTrue(sheet.isLastDrugInBag)
        assertFalse(sheet.emptiesSubPrescription)

        vm.onIntent(BagDetailIntent.ConfirmRemoveDrug)
        advanceUntilIdle()

        assertTrue(medRepo.getActiveMedications().isEmpty())
        assertEquals(listOf(emptyList()), alarmScheduler.syncedUnifiedSlots)
        assertTrue(effects.any { it is BagDetailEffect.ShowToast })
        assertTrue(BagDetailEffect.NavigateBack in effects)
    }

    @Test
    fun activeBagPermanentDeleteAndCompleteResyncAlarmsAndIsolateOtherBags() = runTest(dispatcher) {
        val slotDel = EpochMinute(50_000L)
        val slotKeep = EpochMinute(51_000L)
        val alarmScheduler = FakeAlarmScheduler()
        val medRepo = FakeMedicationRepository()
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("del-1"),
                    prescriptionId = PrescriptionId("rx-del"),
                    cardGroupId = CardGroupId("g-del"),
                    drug = DrugSummary(ItemSeq("1"), "삭제대상"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slotDel),
                ),
            ),
            alarmEpochMinutes = listOf(slotDel),
        )
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("keep-1"),
                    prescriptionId = PrescriptionId("rx-keep"),
                    cardGroupId = CardGroupId("g-keep"),
                    drug = DrugSummary(ItemSeq("2"), "유지대상"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slotKeep),
                ),
            ),
            alarmEpochMinutes = listOf(slotKeep),
        )

        val vm = BagDetailViewModel(
            cardGroupId = CardGroupId("g-del"),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(49_000L)),
            alarmScheduler = alarmScheduler,
            durDispatcher = dispatcher,
        )
        val effects = mutableListOf<BagDetailEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect { effects += it }
        }
        advanceUntilIdle()

        vm.onIntent(BagDetailIntent.OpenDeleteConfirm)
        assertEquals(BagDetailSheetState.ConfirmDelete(isCompleted = false), vm.state.value.sheetState)
        vm.onIntent(BagDetailIntent.ConfirmDeletePermanently)
        advanceUntilIdle()

        assertEquals(listOf(MedicationId("keep-1")), medRepo.getActiveMedications().map { it.id })
        assertEquals(listOf(listOf(slotKeep)), alarmScheduler.syncedUnifiedSlots)
        assertTrue(BagDetailEffect.NavigateBack in effects)

        // CompleteGroup on remaining active bag clears upcoming alarms
        val completeVm = BagDetailViewModel(
            cardGroupId = CardGroupId("g-keep"),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(49_000L)),
            alarmScheduler = alarmScheduler,
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        completeVm.onIntent(BagDetailIntent.CompleteGroup)
        advanceUntilIdle()
        assertTrue(medRepo.getActiveMedications().single().isCompleted)
        assertEquals(emptyList<EpochMinute>(), alarmScheduler.syncedUnifiedSlots.last())
    }

    @Test
    fun removeDrugGuardsCompletedMutationLockAndNotFound() = runTest(dispatcher) {
        // Completed bag ignores OpenRemoveDrugConfirm
        val doneRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("done-1"),
                    prescriptionId = PrescriptionId("rx-done"),
                    cardGroupId = CardGroupId("g-done"),
                    drug = DrugSummary(ItemSeq("1"), "완료약"),
                    schedule = DosageSchedule.AsNeeded,
                    completedAt = EpochMinute(1_000L),
                ),
            ),
        )
        val doneVm = BagDetailViewModel(
            target = BagDetailTarget.CompletedBag(PrescriptionId("rx-done")),
            medicationRepository = doneRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        doneVm.onIntent(BagDetailIntent.OpenRemoveDrugConfirm(MedicationId("done-1")))
        assertEquals(BagDetailSheetState.Hidden, doneVm.state.value.sheetState)

        // In-flight mutation blocks double tap and dismiss
        val gate = CompletableDeferred<Unit>()
        var removeCalls = 0
        val baseRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("m1"),
                    prescriptionId = PrescriptionId("rx-1"),
                    cardGroupId = CardGroupId("g-1"),
                    drug = DrugSummary(ItemSeq("1"), "약1"),
                    schedule = DosageSchedule.AsNeeded,
                ),
                ActiveMedication(
                    id = MedicationId("m2"),
                    prescriptionId = PrescriptionId("rx-1"),
                    cardGroupId = CardGroupId("g-1"),
                    drug = DrugSummary(ItemSeq("2"), "약2"),
                    schedule = DosageSchedule.AsNeeded,
                ),
            ),
        )
        val gatedRepo = object : MedicationRepository by baseRepo {
            override suspend fun removeDrugFromCardGroup(
                cardGroupId: CardGroupId,
                medicationId: MedicationId,
            ): RemoveDrugFromBagOutcome {
                removeCalls += 1
                gate.await()
                return baseRepo.removeDrugFromCardGroup(cardGroupId, medicationId)
            }
        }
        val lockVm = BagDetailViewModel(
            cardGroupId = CardGroupId("g-1"),
            medicationRepository = gatedRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        val lockEffects = mutableListOf<BagDetailEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            lockVm.effect.collect { lockEffects += it }
        }
        advanceUntilIdle()

        lockVm.onIntent(BagDetailIntent.OpenRemoveDrugConfirm(MedicationId("m1")))
        lockVm.onIntent(BagDetailIntent.ConfirmRemoveDrug)
        runCurrent()
        assertTrue(lockVm.state.value.isMutating)

        lockVm.onIntent(BagDetailIntent.ConfirmRemoveDrug)
        lockVm.onIntent(BagDetailIntent.DismissSheet)
        lockVm.onIntent(BagDetailIntent.NavigateBack)
        lockVm.onIntent(BagDetailIntent.OpenRemoveDrugConfirm(MedicationId("m2")))
        assertEquals(
            MedicationId("m1"),
            (lockVm.state.value.sheetState as BagDetailSheetState.ConfirmRemoveDrug).medicationId,
        )
        assertTrue(lockEffects.isEmpty())
        assertEquals(1, removeCalls)

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(BagDetailSheetState.Hidden, lockVm.state.value.sheetState)
        assertEquals(1, removeCalls)

        // NotFound outcome closes sheet cleanly without NavigateBack
        val notFoundRepo = object : MedicationRepository by baseRepo {
            override suspend fun removeDrugFromCardGroup(
                cardGroupId: CardGroupId,
                medicationId: MedicationId,
            ): RemoveDrugFromBagOutcome = RemoveDrugFromBagOutcome.NotFound
        }
        val nfVm = BagDetailViewModel(
            cardGroupId = CardGroupId("g-1"),
            medicationRepository = notFoundRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        val nfEffects = mutableListOf<BagDetailEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            nfVm.effect.collect { nfEffects += it }
        }
        advanceUntilIdle()

        nfVm.onIntent(BagDetailIntent.OpenRemoveDrugConfirm(MedicationId("m2")))
        nfVm.onIntent(BagDetailIntent.ConfirmRemoveDrug)
        advanceUntilIdle()
        assertEquals(BagDetailSheetState.Hidden, nfVm.state.value.sheetState)
        assertEquals("이미 삭제되었거나 변경된 약이에요", nfVm.state.value.feedbackBanner)
        assertTrue(nfEffects.isEmpty())
    }

    @Test
    fun confirmRemoveDrugSheetSyncsReactivelyAndClosesWhenTargetRemovedOrCompleted() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("m1"),
                    prescriptionId = PrescriptionId("rx-1"),
                    cardGroupId = CardGroupId("g-sync"),
                    drug = DrugSummary(ItemSeq("1"), "약1"),
                    schedule = DosageSchedule.AsNeeded,
                ),
                ActiveMedication(
                    id = MedicationId("m2"),
                    prescriptionId = PrescriptionId("rx-1"),
                    cardGroupId = CardGroupId("g-sync"),
                    drug = DrugSummary(ItemSeq("2"), "약2"),
                    schedule = DosageSchedule.AsNeeded,
                ),
            ),
        )
        val vm = BagDetailViewModel(
            cardGroupId = CardGroupId("g-sync"),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()

        vm.onIntent(BagDetailIntent.OpenRemoveDrugConfirm(MedicationId("m1")))
        assertFalse((vm.state.value.sheetState as BagDetailSheetState.ConfirmRemoveDrug).isLastDrugInBag)

        // External removal of sibling drug updates open sheet to isLastDrugInBag = true
        medRepo.removeDrugFromCardGroup(CardGroupId("g-sync"), MedicationId("m2"))
        advanceUntilIdle()
        assertTrue((vm.state.value.sheetState as BagDetailSheetState.ConfirmRemoveDrug).isLastDrugInBag)

        // External removal of target drug closes sheet cleanly
        medRepo.removeDrugFromCardGroup(CardGroupId("g-sync"), MedicationId("m1"))
        advanceUntilIdle()
        assertEquals(BagDetailSheetState.Hidden, vm.state.value.sheetState)
    }

    @Test
    fun folderAssignUnmergeAndConfirmDeleteLockWorkFromBagDetail() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val folderA = medRepo.createFolder("폴더A", emptyList(), EpochMinute(100L))
        val folderB = medRepo.createFolder("폴더B", emptyList(), EpochMinute(101L))
        medRepo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("m-a"),
                prescriptionId = PrescriptionId("rx-a"),
                folderId = folderA.id,
                drug = DrugSummary(ItemSeq("1"), "약A"),
                schedule = DosageSchedule.AsNeeded,
            ),
        )
        medRepo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("m-b"),
                prescriptionId = PrescriptionId("rx-b"),
                folderId = folderB.id,
                drug = DrugSummary(ItemSeq("2"), "약B"),
                schedule = DosageSchedule.AsNeeded,
            ),
        )

        // Folder assign on standalone bag
        val folderVm = BagDetailViewModel(
            cardGroupId = CardGroupId("rx-a"),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        folderVm.onIntent(BagDetailIntent.OpenFolderSheet)
        assertEquals(BagDetailSheetState.SelectFolder, folderVm.state.value.sheetState)
        folderVm.onIntent(BagDetailIntent.AssignFolder(folderB.id))
        advanceUntilIdle()
        assertEquals(folderB.id, medRepo.getActiveMedications().first { it.id == MedicationId("m-a") }.folderId)

        // Merge then UnmergeGroup via BagDetailViewModel
        medRepo.mergeCardGroups(CardGroupId("rx-b"), CardGroupId("rx-a"), UtcOffsetMinutes(540L))
        val unmergeVm = BagDetailViewModel(
            cardGroupId = CardGroupId("grp-rx-a"),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        val effects = mutableListOf<BagDetailEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            unmergeVm.effect.collect { effects += it }
        }
        advanceUntilIdle()
        assertTrue(unmergeVm.state.value.isMerged)
        unmergeVm.onIntent(BagDetailIntent.UnmergeGroup)
        advanceUntilIdle()
        assertTrue(medRepo.getActiveMedications().all { it.cardGroupId == CardGroupId("") })
        assertTrue(BagDetailEffect.NavigateBack in effects)

        // ConfirmDeletePermanently lock prevents duplicate delete calls and avoids 0-drug flash during sync
        val gate = CompletableDeferred<Unit>()
        var deleteCalls = 0
        val gatedRepo = object : MedicationRepository by medRepo {
            override suspend fun deleteBagTargetPermanently(target: BagDetailTarget) {
                deleteCalls += 1
                medRepo.deleteBagTargetPermanently(target)
                gate.await()
            }
        }
        val deleteVm = BagDetailViewModel(
            cardGroupId = CardGroupId("rx-a"),
            medicationRepository = gatedRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        deleteVm.onIntent(BagDetailIntent.OpenDeleteConfirm)
        deleteVm.onIntent(BagDetailIntent.ConfirmDeletePermanently)
        runCurrent()
        assertTrue(deleteVm.state.value.isMutating)
        assertEquals(listOf(MedicationId("m-a")), deleteVm.state.value.medications.map { it.id })
        deleteVm.onIntent(BagDetailIntent.ConfirmDeletePermanently)
        deleteVm.onIntent(BagDetailIntent.DismissSheet)
        assertEquals(1, deleteCalls)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(BagDetailSheetState.Hidden, deleteVm.state.value.sheetState)
        assertEquals(1, deleteCalls)
    }

    @Test
    fun unlimitedSchedulePersistsAcrossToggleAlarmAndCompleteRestore() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val alarmScheduler = FakeAlarmScheduler()
        val day0 = EpochMinute(20_800L * 1440L + 7 * 60L)
        medRepo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("u-bag"),
                prescriptionId = PrescriptionId("rx-ubag"),
                cardGroupId = CardGroupId("g-ubag"),
                drug = DrugSummary(ItemSeq("1"), "매일비타민"),
                schedule = DosageSchedule.AsNeeded,
            ),
        )
        val vm = BagDetailViewModel(
            cardGroupId = CardGroupId("g-ubag"),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = day0, hour = 7, minute = 0),
            alarmScheduler = alarmScheduler,
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val unlimitedSpec = CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(8 * 60),
            duration = ScheduleDuration.Unlimited,
        )
        vm.onIntent(BagDetailIntent.ApplySchedule(unlimitedSpec))
        advanceUntilIdle()
        assertTrue(vm.state.value.isUnlimited)
        assertEquals(0, vm.state.value.totalDoses)
        assertEquals(0, medRepo.getActiveMedications().single().scheduledOrNull?.totalDoses)

        // Toggle off -> on retains Unlimited
        vm.onIntent(BagDetailIntent.ToggleAlarm(false))
        advanceUntilIdle()
        assertFalse(vm.state.value.alarmEnabled)
        vm.onIntent(BagDetailIntent.ToggleAlarm(true))
        advanceUntilIdle()
        assertTrue(vm.state.value.isUnlimited)
        assertEquals(0, vm.state.value.totalDoses)

        // Complete -> restore retains Unlimited
        vm.onIntent(BagDetailIntent.CompleteGroup)
        advanceUntilIdle()
        val completedVm = BagDetailViewModel(
            target = BagDetailTarget.CompletedBag(PrescriptionId("rx-ubag")),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = day0, hour = 7, minute = 0),
            alarmScheduler = alarmScheduler,
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        completedVm.onIntent(BagDetailIntent.RestoreCompletedBag)
        advanceUntilIdle()
        val restored = medRepo.getActiveMedications().single()
        assertTrue(restored.isUnlimitedSchedule)
        assertEquals(0, restored.scheduledOrNull?.totalDoses)

        // Switch Unlimited -> FixedDays(5) via ApplySchedule
        val fixedVm = BagDetailViewModel(
            cardGroupId = CardGroupId(restored.effectivePrescriptionId.value),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = day0, hour = 7, minute = 0),
            alarmScheduler = alarmScheduler,
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        fixedVm.onIntent(
            BagDetailIntent.ApplySchedule(
                CustomScheduleSpec(
                    startDayOffset = 0,
                    dailyTimesMinuteOfDay = listOf(8 * 60),
                    totalDays = 5,
                    duration = ScheduleDuration.FixedDays(5),
                ),
            ),
        )
        advanceUntilIdle()
        assertFalse(fixedVm.state.value.isUnlimited)
        assertEquals(5, fixedVm.state.value.totalDoses)
    }

    @Test
    fun mixedMergedCardWithFixedFirstKeepsUnlimitedStatusAcrossEditAndToggle() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val alarmScheduler = FakeAlarmScheduler()
        val day0 = EpochMinute(20_800L * 1440L + 7 * 60L)
        val slot = EpochMinute(20_800L * 1440L + 8 * 60L)
        val fixedSpec = CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(8 * 60),
            totalDays = 3,
            duration = ScheduleDuration.FixedDays(3),
        )
        val unlimitedSpec = CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(8 * 60),
            duration = ScheduleDuration.Unlimited,
        )
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("fix-first"),
                    prescriptionId = PrescriptionId("rx-fix-first"),
                    cardGroupId = CardGroupId("g-mixed"),
                    drug = DrugSummary(ItemSeq("1"), "단기약"),
                    schedule = DosageSchedule.Scheduled(1, 3, 3, slot),
                    customScheduleSpec = fixedSpec,
                ),
                ActiveMedication(
                    id = MedicationId("unl-second"),
                    prescriptionId = PrescriptionId("rx-unl-second"),
                    cardGroupId = CardGroupId("g-mixed"),
                    drug = DrugSummary(ItemSeq("2"), "상시혈압약"),
                    schedule = DosageSchedule.Scheduled(1, 90, 0, slot),
                    customScheduleSpec = unlimitedSpec,
                ),
            ),
            alarmEpochMinutes = listOf(slot),
        )
        val vm = BagDetailViewModel(
            cardGroupId = CardGroupId("g-mixed"),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = day0, hour = 7, minute = 0),
            alarmScheduler = alarmScheduler,
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        assertTrue(vm.state.value.isUnlimited)
        assertTrue(vm.state.value.savedScheduleSpec?.isUnlimited == true)

        vm.onIntent(BagDetailIntent.ToggleAlarm(false))
        advanceUntilIdle()
        val finiteAfterOff = medRepo.getActiveMedications().first { it.id == MedicationId("fix-first") }
        assertFalse(finiteAfterOff.customScheduleSpec?.isUnlimited == true)
        assertEquals(ScheduleDuration.FixedDays(3), finiteAfterOff.customScheduleSpec?.effectiveDuration)

        vm.onIntent(BagDetailIntent.ToggleAlarm(true))
        advanceUntilIdle()
        assertTrue(vm.state.value.isUnlimited)
    }

    @Test
    fun keepsAllOverlappingDurAlertsSortedAndDeduplicatesExactVerbatimDuplicates() = runTest(dispatcher) {
        val clarithromycin = DrugSummary(ItemSeq("1"), "클래리시드정250mg", IngredientCode("D000373"), "클래리트로마이신", "항생제", "감염")
        val lipitor = DrugSummary(ItemSeq("2"), "리피토정10mg", IngredientCode("D000100"), "아토르바스타틴", "고지혈증", "지질저하")
        val tylenol = DrugSummary(ItemSeq("3"), "타이레놀8시간이알서방정", IngredientCode("INGR_ACET"), "아세트아미노펜", "해열진통", "해열")
        val panpyrin = DrugSummary(ItemSeq("4"), "판피린티정", IngredientCode("INGR_ACET"), "아세트아미노펜", "감기약", "종합감기")
        val seospen = DrugSummary(ItemSeq("5"), "써스펜이알서방정", IngredientCode("INGR_ACET"), "아세트아미노펜", "해열진통", "해열")

        val catalog = FakeDrugCatalogRepository(
            contraindications = setOf(IngredientCode("D000373") to IngredientCode("D000100")),
        )
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(MedicationId("m1"), clarithromycin, DosageSchedule.AsNeeded, prescriptionId = PrescriptionId("rx-1"), cardGroupId = CardGroupId("g-1")),
                ActiveMedication(MedicationId("m2"), tylenol, DosageSchedule.AsNeeded, prescriptionId = PrescriptionId("rx-1"), cardGroupId = CardGroupId("g-1")),
                ActiveMedication(MedicationId("m3"), seospen, DosageSchedule.AsNeeded, prescriptionId = PrescriptionId("rx-1"), cardGroupId = CardGroupId("g-1")),
                ActiveMedication(MedicationId("m4"), lipitor, DosageSchedule.AsNeeded, prescriptionId = PrescriptionId("rx-2"), cardGroupId = CardGroupId("g-2")),
                ActiveMedication(MedicationId("m5"), panpyrin, DosageSchedule.AsNeeded, prescriptionId = PrescriptionId("rx-3"), cardGroupId = CardGroupId("g-3")),
            ),
        )
        val vm = BagDetailViewModel(
            cardGroupId = CardGroupId("g-1"),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(catalog),
            clockProvider = FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val alerts = vm.state.value.durAlerts
        assertEquals(4, alerts.size)
        assertEquals(DurSignal.DANGER, alerts.first().severity)
        assertEquals(DurAlertType.CONTRAINDICATION, alerts.first().type)
        assertFalse(alerts.first().isIntraPrescription)
        assertTrue(alerts.all { it.reason.isNotBlank() })
        assertEquals(1, alerts.count(DurAlert::isIntraPrescription))
        assertEquals(3, alerts.count { !it.isIntraPrescription })

        val withDuplicate = listOf(alerts.first(), alerts.first(), alerts.last())
        val deduped = deduplicateDurAlertsForDisplay(withDuplicate)
        assertEquals(2, deduped.size)
        assertEquals(alerts.first(), deduped[0])
        assertEquals(alerts.last(), deduped[1])
    }

    @Test
    fun applyScheduleShowsDistinctFeedbackForAlarmOffVsAlarmOnAndResyncsAlarms() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("m-off"),
                    prescriptionId = PrescriptionId("rx-off"),
                    cardGroupId = CardGroupId("g-off"),
                    drug = DrugSummary(ItemSeq("i-off"), "상비약"),
                    schedule = DosageSchedule.AsNeeded,
                ),
            ),
        )
        val alarmScheduler = FakeAlarmScheduler()
        val vm = BagDetailViewModel(
            cardGroupId = CardGroupId("g-off"),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(7 * 60L), hour = 7, minute = 0),
            alarmScheduler = alarmScheduler,
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        assertFalse(vm.state.value.alarmEnabled)

        // 1. 알람 OFF -> 일정 설정 시 기본 3일 폴백 및 알람 활성화
        vm.onIntent(BagDetailIntent.OpenScheduleSheet)
        val openOffSheet = vm.state.value.sheetState as BagDetailSheetState.EditSchedule
        assertEquals(3, openOffSheet.initialSpec.totalDays)

        val spec = CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(8 * 60, 20 * 60),
            totalDays = 5,
        )
        vm.onIntent(BagDetailIntent.ApplySchedule(spec))
        advanceUntilIdle()

        assertTrue(vm.state.value.alarmEnabled)
        assertEquals(BagDetailSheetState.Hidden, vm.state.value.sheetState)
        assertEquals("복용 일정을 설정하고 알람을 켰어요", vm.state.value.feedbackBanner)
        assertEquals(1, alarmScheduler.syncedUnifiedSlots.size)
        assertTrue(alarmScheduler.syncedUnifiedSlots.single().isNotEmpty())

        // 2. 알람 ON -> 일정 변경 시 전용 문구 및 재동기화
        vm.onIntent(BagDetailIntent.OpenScheduleSheet)
        assertTrue(vm.state.value.sheetState is BagDetailSheetState.EditSchedule)
        vm.onIntent(
            BagDetailIntent.ApplySchedule(
                CustomScheduleSpec(
                    startDayOffset = 0,
                    dailyTimesMinuteOfDay = listOf(9 * 60),
                    totalDays = 3,
                ),
            ),
        )
        advanceUntilIdle()

        assertTrue(vm.state.value.alarmEnabled)
        assertEquals(BagDetailSheetState.Hidden, vm.state.value.sheetState)
        assertEquals("복용 일정을 변경했어요", vm.state.value.feedbackBanner)
        assertEquals(2, alarmScheduler.syncedUnifiedSlots.size)
    }

    @Test
    fun scheduleSheetAndApplyScheduleGuardCompletedBagAndInFlightMutation() = runTest(dispatcher) {
        val spec = CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(8 * 60, 20 * 60),
            totalDays = 3,
        )

        val doneRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("m-done"),
                    prescriptionId = PrescriptionId("rx-done"),
                    cardGroupId = CardGroupId("g-done"),
                    drug = DrugSummary(ItemSeq("i-done"), "완료약"),
                    schedule = DosageSchedule.AsNeeded,
                    completedAt = EpochMinute(1_000L),
                ),
            ),
        )
        val completedVm = BagDetailViewModel(
            target = BagDetailTarget.CompletedBag(PrescriptionId("rx-done")),
            medicationRepository = doneRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()
        completedVm.onIntent(BagDetailIntent.OpenScheduleSheet)
        completedVm.onIntent(BagDetailIntent.ApplySchedule(spec))
        advanceUntilIdle()
        assertEquals(BagDetailSheetState.Hidden, completedVm.state.value.sheetState)
        assertFalse(completedVm.state.value.alarmEnabled)
        assertEquals(null, completedVm.state.value.feedbackBanner)

        val gate = CompletableDeferred<Unit>()
        var scheduleUpdateCalls = 0
        val baseRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("m-lock"),
                    prescriptionId = PrescriptionId("rx-lock"),
                    cardGroupId = CardGroupId("g-lock"),
                    drug = DrugSummary(ItemSeq("i-lock"), "잠금약"),
                    schedule = DosageSchedule.AsNeeded,
                ),
            ),
        )
        val gatedRepo = object : MedicationRepository by baseRepo {
            override suspend fun updateCardGroupAlarmSchedule(
                cardGroupId: CardGroupId,
                alarmEnabled: Boolean,
                alarmEpochMinutes: List<EpochMinute>,
                dailyCount: Int,
                totalDoses: Int,
                mealRelation: String,
                scheduleSpec: CustomScheduleSpec?,
            ) {
                scheduleUpdateCalls += 1
                gate.await()
                baseRepo.updateCardGroupAlarmSchedule(
                    cardGroupId = cardGroupId,
                    alarmEnabled = alarmEnabled,
                    alarmEpochMinutes = alarmEpochMinutes,
                    dailyCount = dailyCount,
                    totalDoses = totalDoses,
                    mealRelation = mealRelation,
                    scheduleSpec = scheduleSpec,
                )
            }
        }
        val lockVm = BagDetailViewModel(
            cardGroupId = CardGroupId("g-lock"),
            medicationRepository = gatedRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(7 * 60L), hour = 7, minute = 0),
            durDispatcher = dispatcher,
        )
        advanceUntilIdle()

        lockVm.onIntent(BagDetailIntent.ApplySchedule(spec))
        runCurrent()
        assertTrue(lockVm.state.value.isMutating)

        lockVm.onIntent(BagDetailIntent.OpenScheduleSheet)
        lockVm.onIntent(BagDetailIntent.ApplySchedule(spec.copy(totalDays = 7)))
        runCurrent()
        assertEquals(BagDetailSheetState.Hidden, lockVm.state.value.sheetState)
        assertEquals(1, scheduleUpdateCalls)

        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(lockVm.state.value.isMutating)
        assertEquals(1, scheduleUpdateCalls)
        assertEquals("복용 일정을 설정하고 알람을 켰어요", lockVm.state.value.feedbackBanner)
    }

    @Test
    fun emitsAlarmEnabledEffectOnTurnOnApplyScheduleAndScheduledRestoreOnly() = runTest(dispatcher) {
        val vitamin = DrugSummary(ItemSeq("1"), "비타민C", IngredientCode("C1"), "아스코르브산", "영양제", "면역")
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("m1"),
                    prescriptionId = PrescriptionId("rx-1"),
                    drug = vitamin,
                    schedule = DosageSchedule.Scheduled(
                        dailyCount = 1,
                        remainingDoses = 5,
                        totalDoses = 5,
                        nextAlarmAt = EpochMinute(1000L),
                    ),
                    bagTitle = "비타민",
                    cardGroupId = CardGroupId("g-1"),
                ),
            ),
        )
        val vm = BagDetailViewModel(
            cardGroupId = CardGroupId("g-1"),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(9 * 60L), hour = 9, minute = 0),
            alarmScheduler = FakeAlarmScheduler(),
            durDispatcher = dispatcher,
        )
        val effects = mutableListOf<BagDetailEffect>()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.effect.collect(effects::add)
        }
        advanceUntilIdle()

        vm.onIntent(BagDetailIntent.ToggleAlarm(false))
        advanceUntilIdle()
        assertEquals(0, effects.count { it == BagDetailEffect.AlarmEnabled })

        vm.onIntent(BagDetailIntent.ToggleAlarm(true))
        advanceUntilIdle()
        assertEquals(1, effects.count { it == BagDetailEffect.AlarmEnabled })

        vm.onIntent(
            BagDetailIntent.ApplySchedule(
                CustomScheduleSpec(
                    startDayOffset = 0,
                    dailyTimesMinuteOfDay = listOf(10 * 60),
                    totalDays = 3,
                ),
            ),
        )
        advanceUntilIdle()
        assertEquals(2, effects.count { it == BagDetailEffect.AlarmEnabled })

        vm.onIntent(BagDetailIntent.CompleteGroup)
        advanceUntilIdle()
        collectJob.cancel()

        val completedVm = BagDetailViewModel(
            target = BagDetailTarget.CompletedBag(PrescriptionId("rx-1")),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(9 * 60L), hour = 9, minute = 0),
            alarmScheduler = FakeAlarmScheduler(),
            durDispatcher = dispatcher,
        )
        val restoreEffects = mutableListOf<BagDetailEffect>()
        val restoreCollectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            completedVm.effect.collect(restoreEffects::add)
        }
        advanceUntilIdle()

        completedVm.onIntent(BagDetailIntent.RestoreCompletedBag)
        advanceUntilIdle()
        assertEquals(1, restoreEffects.count { it == BagDetailEffect.AlarmEnabled })
        restoreCollectJob.cancel()

        // PRN (AsNeeded) completed bag restore must NOT emit AlarmEnabled.
        val prnRx = PrescriptionId("rx-prn")
        medRepo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("m-prn"),
                prescriptionId = prnRx,
                drug = vitamin,
                schedule = DosageSchedule.AsNeeded,
                bagTitle = "상비 비타민",
                cardGroupId = CardGroupId("g-prn"),
            ),
        )
        medRepo.completeCardGroup(CardGroupId("g-prn"), EpochMinute(9 * 60L))
        val prnCompletedVm = BagDetailViewModel(
            target = BagDetailTarget.CompletedBag(prnRx),
            medicationRepository = medRepo,
            evaluateDurSignalUseCase = EvaluateDurSignalUseCase(FakeDrugCatalogRepository()),
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(9 * 60L), hour = 9, minute = 0),
            alarmScheduler = FakeAlarmScheduler(),
            durDispatcher = dispatcher,
        )
        val prnEffects = mutableListOf<BagDetailEffect>()
        val prnCollectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            prnCompletedVm.effect.collect(prnEffects::add)
        }
        advanceUntilIdle()

        prnCompletedVm.onIntent(BagDetailIntent.RestoreCompletedBag)
        advanceUntilIdle()
        assertEquals(0, prnEffects.count { it == BagDetailEffect.AlarmEnabled })
        prnCollectJob.cancel()
    }
}
