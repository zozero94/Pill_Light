package zero.pilllight.feature.home

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.DosageSchedule
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.testing.FakeAlarmScheduler
import zero.pilllight.core.testing.FakeClockProvider
import zero.pilllight.core.testing.FakeMedicationRepository
import zero.pilllight.domain.usecase.LoadAlarmTriggerPayloadUseCase
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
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
    fun takeDoseCardOnlyActsOnActiveCardAndShiftsCloseAlarm() = runTest(dispatcher) {
        val sampleImageUrl = "https://nedrug.mfds.go.kr/pbp/cmn/itemImageDownload/sample"
        val med = ActiveMedication(
            id = MedicationId("med-1"),
            prescriptionId = PrescriptionId("med-1"),
            drug = DrugSummary(
                itemSeq = ItemSeq("1"),
                name = "아목시실린캡슐 500mg",
                ingredientCode = IngredientCode("INGR_AMOX"),
                ingredientName = "아목시실린",
                efficacyGroup = "항생제",
                oneLineEfficacy = "염증 완화",
                pillImageUrl = sampleImageUrl,
            ),
            schedule = DosageSchedule.Scheduled(
                dailyCount = 3,
                remainingDoses = 6,
                totalDoses = 9,
                nextAlarmAt = EpochMinute(12 * 60L + 30L),
            ),
        )
        // Schedule slots: 3 taken in past, 4th at 12:30 (active), 5th at 18:30 (dinner, 3.5h after 15:00)
        val medRepo = FakeMedicationRepository(streak = 3)
        val alarms = listOf(
            EpochMinute(-600L), EpochMinute(-240L), EpochMinute(8 * 60L),
            EpochMinute(12 * 60L + 30L),
            EpochMinute(18 * 60L + 30L),
            EpochMinute(24 * 60L + 8 * 60L),
            EpochMinute(24 * 60L + 12 * 60L + 30L),
            EpochMinute(24 * 60L + 18 * 60L + 30L),
            EpochMinute(48 * 60L + 8 * 60L),
        )
        medRepo.registerPrescriptionSchedule(listOf(med), alarms)
        val alarmScheduler = FakeAlarmScheduler()
        // User takes dose late at 15:00 (< 5h before 18:30)
        val clock = FakeClockProvider(epochMinutes = EpochMinute(15 * 60L), hour = 15, minute = 0)

        val vm = HomeViewModel(medRepo, alarmScheduler, clock, calendarDispatcher = dispatcher)
        advanceUntilIdle()

        assertEquals(9, vm.state.value.doseCards.size)
        assertEquals(3, vm.state.value.defaultCardIndex)
        assertEquals(DoseCardStatus.PAST, vm.state.value.doseCards[2].status)
        assertEquals(DoseCardStatus.ACTIVE, vm.state.value.doseCards[3].status)
        assertEquals(DoseCardStatus.UPCOMING, vm.state.value.doseCards[4].status)
        assertTrue(vm.state.value.doseCards[2].subtitle.endsWith("3/9회"))
        assertTrue(vm.state.value.doseCards[3].subtitle.endsWith("4/9회"))
        assertTrue(vm.state.value.doseCards[4].subtitle.endsWith("5/9회"))
        assertEquals("방금 먹었어요 ✓", vm.state.value.doseCards[3].ctaLabel)
        assertEquals(sampleImageUrl, vm.state.value.doseCards[3].drugs.first().pillImageUrl)

        val activeId = vm.state.value.doseCards[3].id
        val upcomingId = vm.state.value.doseCards[4].id

        // Tapping UPCOMING card must be ignored (day -1 has all TAKEN => real streak = 1)
        vm.onIntent(HomeIntent.TakeDoseCard(upcomingId))
        advanceUntilIdle()
        assertEquals(6, vm.state.value.primaryMedication?.scheduledOrNull?.remainingDoses)
        assertEquals(1, vm.state.value.streakDays)

        // Tapping ACTIVE card decrements doses and shifts 18:30 -> 20:00 (today still has 20:00 pending => real streak stays 1)
        vm.onIntent(HomeIntent.TakeDoseCard(activeId))
        advanceUntilIdle()

        assertEquals(5, vm.state.value.primaryMedication?.scheduledOrNull?.remainingDoses)
        assertEquals(1, vm.state.value.streakDays)
        assertEquals(1, alarmScheduler.rescheduledAlarms.size)
        assertEquals(EpochMinute(20 * 60L), alarmScheduler.rescheduledAlarms.first().second) // shifted to 20:00
        val eff = vm.effect.first()
        assertTrue(eff is HomeEffect.ShowDoseTakenFeedback && eff.shiftedAlarm)
    }

    @Test
    fun completedMedicationKeepsAllPastCardsAndFocusesMostRecent() = runTest(dispatcher) {
        val med = ActiveMedication(
            id = MedicationId("med-done"),
            prescriptionId = PrescriptionId("med-done"),
            drug = DrugSummary(ItemSeq("1"), "아목시실린", IngredientCode("C1"), "아목시실린", "항생제", "염증 완화"),
            schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 0, totalDoses = 9, nextAlarmAt = EpochMinute(18 * 60L)),
        )
        val vm = HomeViewModel(
            medicationRepository = FakeMedicationRepository(initial = listOf(med), streak = 7),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        assertEquals(9, vm.state.value.doseCards.size)
        assertTrue(vm.state.value.doseCards.all { it.status == DoseCardStatus.PAST })
        assertEquals(8, vm.state.value.defaultCardIndex)
        assertEquals("모든 약 복용 완료 ✓", vm.state.value.doseCards.last().title)
    }

    @Test
    fun bidirectionalTwentyCardPagingLoadsOlderAndNewerChunksWithoutJumpingFocus() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository(streak = 5)
        val baseMinute = 100_000L
        val alarms55 = (0 until 55).map { idx -> EpochMinute(baseMinute + idx * 360L) }
        val med = ActiveMedication(
            id = MedicationId("rx-long-0"),
            prescriptionId = PrescriptionId("rx-long"),
            drug = DrugSummary(ItemSeq("1"), "장기처방약", IngredientCode("C1"), "성분1", "만성", "관리"),
            schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 30, totalDoses = 55, nextAlarmAt = alarms55[25]),
        )
        medRepo.registerPrescriptionSchedule(listOf(med), alarms55)

        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = alarms55[25], hour = 12, minute = 0),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        // Initial load: exactly 20 cards centered around ACTIVE (10 PAST + 1 ACTIVE + 9 UPCOMING)
        assertEquals(20, vm.state.value.doseCards.size)
        assertEquals(10, vm.state.value.defaultCardIndex)
        assertEquals(DoseCardStatus.ACTIVE, vm.state.value.doseCards[10].status)
        assertEquals(TimelinePageState.ReadyToLoad, vm.state.value.olderPageState)
        assertEquals(TimelinePageState.ReadyToLoad, vm.state.value.newerPageState)
        val initialFocusId = vm.state.value.focusTargetCardId

        // Swipe left -> LoadOlderPage prepends remaining 15 older cards (25 total past - 10 loaded = 15)
        vm.onIntent(HomeIntent.LoadOlderPage)
        advanceUntilIdle()
        assertEquals(35, vm.state.value.doseCards.size)
        assertEquals(TimelinePageState.Exhausted, vm.state.value.olderPageState)
        assertEquals(initialFocusId, vm.state.value.focusTargetCardId)

        // Swipe right -> LoadNewerPage appends remaining 20 newer cards (30 total pending - 10 loaded = 20)
        vm.onIntent(HomeIntent.LoadNewerPage)
        advanceUntilIdle()
        assertEquals(55, vm.state.value.doseCards.size)
        assertEquals(TimelinePageState.Exhausted, vm.state.value.newerPageState)
        assertEquals(initialFocusId, vm.state.value.focusTargetCardId)
    }

    @Test
    fun sameTimePrescriptionsMergeIntoSingleCardAndTakeDoseAdvancesFocus() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository(streak = 1)
        val slot1 = EpochMinute(12 * 60L + 30L)
        val slot2 = EpochMinute(18 * 60L + 30L)
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-a-0"),
                    prescriptionId = PrescriptionId("rx-a"),
                    drug = DrugSummary(ItemSeq("1"), "감기약", IngredientCode("C1"), "성분1", "감기", "완화"),
                    schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 2, totalDoses = 2, nextAlarmAt = slot1),
                ),
            ),
            alarmEpochMinutes = listOf(slot1, slot2),
        )
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-b-0"),
                    prescriptionId = PrescriptionId("rx-b"),
                    drug = DrugSummary(ItemSeq("2"), "비타민D", IngredientCode("C2"), "비타민D", "영양제", "보조"),
                    schedule = DosageSchedule.Scheduled(dailyCount = 1, remainingDoses = 1, totalDoses = 1, nextAlarmAt = slot1),
                ),
            ),
            alarmEpochMinutes = listOf(slot1),
        )

        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = slot1, hour = 12, minute = 30),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        assertEquals(2, vm.state.value.doseCards.size)
        assertEquals(listOf("감기약", "비타민D"), vm.state.value.doseCards[0].drugs.map { it.name })
        assertEquals(DoseCardId("slot-$slot1"), vm.state.value.focusTargetCardId)

        vm.onIntent(HomeIntent.TakeDoseCard(DoseCardId("slot-$slot1")))
        advanceUntilIdle()

        assertEquals(DoseCardStatus.PAST, vm.state.value.doseCards[0].status)
        assertEquals(DoseCardStatus.ACTIVE, vm.state.value.doseCards[1].status)
        assertEquals(DoseCardId("slot-$slot2"), vm.state.value.focusTargetCardId)
    }

    @Test
    fun emptyRepositoryProducesEmptyHomeState() = runTest(dispatcher) {
        val vm = HomeViewModel(
            medicationRepository = FakeMedicationRepository(initial = emptyList(), streak = 0),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        assertTrue(vm.state.value.isEmpty)
        assertEquals(0, vm.state.value.doseCards.size)
        assertEquals(0, vm.state.value.defaultCardIndex)
        assertEquals(7, vm.state.value.weeklyDays.size)
        assertTrue(vm.state.value.calendarMonthLabel.isNotBlank())
        assertEquals(vm.state.value.todayEpochDay, vm.state.value.selectedEpochDay)
    }

    @Test
    fun completedMedicationWithOverTwentySlotsLoadsInitialTwentyAndPagesOlder() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository(streak = 10)
        val alarms25 = (0 until 25).map { idx -> EpochMinute(50_000L + idx * 360L) }
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-done-25"),
                    prescriptionId = PrescriptionId("rx-done-25"),
                    drug = DrugSummary(ItemSeq("1"), "완료감기약", IngredientCode("C1"), "성분1", "감기", "완화"),
                    schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 0, totalDoses = 25, nextAlarmAt = alarms25.last()),
                ),
            ),
            alarmEpochMinutes = alarms25,
        )

        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = alarms25.last() + 60L, hour = 19, minute = 30),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        assertEquals(20, vm.state.value.doseCards.size)
        assertEquals(TimelinePageState.ReadyToLoad, vm.state.value.olderPageState)
        assertEquals(TimelinePageState.Exhausted, vm.state.value.newerPageState)
        assertEquals(19, vm.state.value.defaultCardIndex)
        val focusId = vm.state.value.focusTargetCardId

        vm.onIntent(HomeIntent.LoadOlderPage)
        advanceUntilIdle()

        assertEquals(25, vm.state.value.doseCards.size)
        assertEquals(TimelinePageState.Exhausted, vm.state.value.olderPageState)
        assertEquals(focusId, vm.state.value.focusTargetCardId)
    }

    @Test
    fun multiPrescriptionSlotReschedulesOnlyShiftedPrescription() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository(streak = 2)
        val alarmScheduler = FakeAlarmScheduler()
        val slot1 = EpochMinute(12 * 60L + 30L)
        val slot2Close = EpochMinute(18 * 60L + 30L) // 3.5h after 15:00 -> shifts for 3x/day (min 5h)
        val slot2Far = EpochMinute(24 * 60L + 12 * 60L + 30L) // 21.5h after 15:00 -> NOT shifted for 1x/day (min 18h)

        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-shift-0"),
                    prescriptionId = PrescriptionId("rx-shift"),
                    drug = DrugSummary(ItemSeq("1"), "감기약", IngredientCode("C1"), "성분1", "감기", "완화"),
                    schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 2, totalDoses = 2, nextAlarmAt = slot1),
                ),
            ),
            alarmEpochMinutes = listOf(slot1, slot2Close),
        )
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-keep-0"),
                    prescriptionId = PrescriptionId("rx-keep"),
                    drug = DrugSummary(ItemSeq("2"), "비타민D", IngredientCode("C2"), "비타민D", "영양제", "보조"),
                    schedule = DosageSchedule.Scheduled(dailyCount = 1, remainingDoses = 2, totalDoses = 2, nextAlarmAt = slot1),
                ),
            ),
            alarmEpochMinutes = listOf(slot1, slot2Far),
        )

        // Taken late at 15:00
        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = alarmScheduler,
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(15 * 60L), hour = 15, minute = 0),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        assertTrue(vm.state.value.doseCards[0].subtitle.contains("총 2종"))

        vm.onIntent(HomeIntent.TakeDoseCard(DoseCardId("slot-$slot1")))
        advanceUntilIdle()

        // Only rx-shift should be rescheduled to 20:00; rx-keep stays untouched!
        assertEquals(listOf(PrescriptionId("rx-shift") to EpochMinute(20 * 60L)), alarmScheduler.rescheduledAlarms)
    }

    @Test
    fun openMyBagsEmitsNavigateToMyBagsEffect() = runTest(dispatcher) {
        val vm = HomeViewModel(
            medicationRepository = FakeMedicationRepository(),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        vm.onIntent(HomeIntent.OpenMyBags)
        advanceUntilIdle()

        assertEquals(HomeEffect.NavigateToMyBags, vm.effect.first())
    }

    @Test
    fun loadsMedicationsWithMissingImagesWithoutRemoteBackfill() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val slot = EpochMinute(18 * 60L + 30L)
        val pillMed = ActiveMedication(
            id = MedicationId("rx-1-0"),
            prescriptionId = PrescriptionId("rx-1"),
            drug = DrugSummary(ItemSeq("ocr_1"), "트라시논정(트리암시놀론)_(4mg/", pillImageUrl = null),
            schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 3, totalDoses = 3, nextAlarmAt = slot),
        )
        val syrupMed = ActiveMedication(
            id = MedicationId("rx-1-1"),
            prescriptionId = PrescriptionId("rx-1"),
            drug = DrugSummary(ItemSeq("200809095"), "움카민시럽", pillImageUrl = null),
            schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 3, totalDoses = 3, nextAlarmAt = slot),
        )
        medRepo.registerPrescriptionSchedule(listOf(pillMed, syrupMed), listOf(slot))

        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = slot, hour = 18, minute = 0),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val updatedPill = medRepo.getActiveMedications().first { it.id == MedicationId("rx-1-0") }
        assertEquals(null, updatedPill.drug.pillImageUrl)
        assertTrue(vm.state.value.doseCards.any { card -> card.drugs.any { it.name == pillMed.drug.name } })
    }

    @Test
    fun visibleDrugsForHomeCardCapsAtThreeUntilExpanded() {
        assertEquals(0, hiddenDrugCountForHomeCard(0))
        assertEquals(emptyList(), visibleDrugsForHomeCard(emptyList(), expanded = false))

        val threeDrugs = (1..3).map { HomeDrugItem(name = "약$it") }
        assertEquals(0, hiddenDrugCountForHomeCard(threeDrugs.size))
        assertEquals(threeDrugs, visibleDrugsForHomeCard(threeDrugs, expanded = false))

        val fourDrugs = (1..4).map { HomeDrugItem(name = "약$it") }
        assertEquals(1, hiddenDrugCountForHomeCard(fourDrugs.size))
        assertEquals(fourDrugs.take(HOME_COLLAPSED_DRUG_LIMIT), visibleDrugsForHomeCard(fourDrugs, expanded = false))
        assertEquals(fourDrugs, visibleDrugsForHomeCard(fourDrugs, expanded = true))

        val fiveDrugs = (1..5).map { HomeDrugItem(name = "약$it") }
        assertEquals(2, hiddenDrugCountForHomeCard(fiveDrugs.size))
        assertEquals(fiveDrugs.take(HOME_COLLAPSED_DRUG_LIMIT), visibleDrugsForHomeCard(fiveDrugs, expanded = false))
        assertEquals(fiveDrugs, visibleDrugsForHomeCard(fiveDrugs, expanded = true))
    }

    @Test
    fun mergedMultiBagSlotOrdersRepresentativeDrugsAndShowsTotalCountCta() = runTest(dispatcher) {
        val slot = EpochMinute(12 * 60L + 30L)
        val medRepo = FakeMedicationRepository()
        val coldMeds = listOf(
            ActiveMedication(
                id = MedicationId("rx-cold-1"),
                prescriptionId = PrescriptionId("rx-cold"),
                drug = DrugSummary(ItemSeq("c1"), "감기약A"),
                schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 3, totalDoses = 3, nextAlarmAt = slot),
            ),
            ActiveMedication(
                id = MedicationId("rx-cold-2"),
                prescriptionId = PrescriptionId("rx-cold"),
                drug = DrugSummary(ItemSeq("c2"), "감기약B"),
                schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 3, totalDoses = 3, nextAlarmAt = slot),
            ),
            ActiveMedication(
                id = MedicationId("rx-cold-3"),
                prescriptionId = PrescriptionId("rx-cold"),
                drug = DrugSummary(ItemSeq("c3"), "감기약C"),
                schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 3, totalDoses = 3, nextAlarmAt = slot),
            ),
        )
        val vitamin = ActiveMedication(
            id = MedicationId("rx-vit-1"),
            prescriptionId = PrescriptionId("rx-vit"),
            drug = DrugSummary(ItemSeq("v1"), "비타민D"),
            schedule = DosageSchedule.Scheduled(dailyCount = 1, remainingDoses = 30, totalDoses = 30, nextAlarmAt = slot),
        )
        medRepo.registerPrescriptionSchedule(coldMeds, listOf(slot))
        medRepo.registerPrescriptionSchedule(listOf(vitamin), listOf(slot))

        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = slot - 10, hour = 12, minute = 20),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val activeCard = vm.state.value.doseCards.single()
        assertEquals("이번 약 4종 모두 먹었어요 ✓", activeCard.ctaLabel)
        val collapsedTopThreeNames = visibleDrugsForHomeCard(activeCard.drugs, expanded = false).map { it.name }
        assertEquals(3, collapsedTopThreeNames.size)
        assertTrue("비타민D" in collapsedTopThreeNames)
        assertTrue("감기약A" in collapsedTopThreeNames)
    }

    @Test
    fun timelinePageFailureBlocksRepeatedLoadAndRecoversOnReload() = runTest(dispatcher) {
        val baseRepo = FakeMedicationRepository()
        val alarms = (0 until 25).map { idx -> EpochMinute(10_000L + idx * 360L) }
        baseRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-fail"),
                    prescriptionId = PrescriptionId("rx-fail"),
                    drug = DrugSummary(ItemSeq("1"), "약"),
                    schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 0, totalDoses = 25, nextAlarmAt = alarms.last()),
                ),
            ),
            alarmEpochMinutes = alarms,
        )
        var olderCalls = 0
        var shouldFail = true
        val flakyRepo = object : zero.pilllight.domain.repository.MedicationRepository by baseRepo {
            override suspend fun loadOlderTimelinePage(before: EpochMinute, limit: Int) =
                if (shouldFail) {
                    olderCalls += 1
                    error("boom")
                } else {
                    olderCalls += 1
                    baseRepo.loadOlderTimelinePage(before, limit)
                }
        }
        val vm = HomeViewModel(
            medicationRepository = flakyRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        vm.onIntent(HomeIntent.LoadOlderPage)
        advanceUntilIdle()
        assertEquals(TimelinePageState.Failed, vm.state.value.olderPageState)
        assertFalse(vm.state.value.hasMoreOlder)
        assertEquals(1, olderCalls)

        // Repeated request while Failed is ignored
        vm.onIntent(HomeIntent.LoadOlderPage)
        advanceUntilIdle()
        assertEquals(1, olderCalls)

        // Full Load recovers to ReadyToLoad
        shouldFail = false
        vm.onIntent(HomeIntent.Load)
        advanceUntilIdle()
        assertEquals(TimelinePageState.ReadyToLoad, vm.state.value.olderPageState)
        vm.onIntent(HomeIntent.LoadOlderPage)
        advanceUntilIdle()
        assertEquals(TimelinePageState.Exhausted, vm.state.value.olderPageState)
        assertEquals(2, olderCalls)
    }

    @Test
    fun doseSubmissionStateBlocksDuplicateTapsAndRecoversToIdle() = runTest(dispatcher) {
        val slot = EpochMinute(12 * 60L + 30L)
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        var takeCalls = 0
        val baseRepo = FakeMedicationRepository()
        baseRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-sub"),
                    prescriptionId = PrescriptionId("rx-sub"),
                    drug = DrugSummary(ItemSeq("1"), "감기약"),
                    schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 1, totalDoses = 1, nextAlarmAt = slot),
                ),
            ),
            alarmEpochMinutes = listOf(slot),
        )
        val slowRepo = object : zero.pilllight.domain.repository.MedicationRepository by baseRepo {
            override suspend fun takeTimelineSlot(scheduledAt: EpochMinute, takenAt: EpochMinute) = run {
                takeCalls += 1
                gate.await()
                throw kotlinx.coroutines.CancellationException("cancelled")
            }
        }
        val vm = HomeViewModel(slowRepo, FakeAlarmScheduler(), FakeClockProvider(epochMinutes = slot), calendarDispatcher = dispatcher)
        advanceUntilIdle()

        val cardId = DoseCardId("slot-$slot")
        vm.onIntent(HomeIntent.TakeDoseCard(cardId))
        testScheduler.runCurrent()
        assertEquals(DoseSubmissionState.Submitting(cardId), vm.state.value.submissionState)

        vm.onIntent(HomeIntent.TakeDoseNow)
        vm.onIntent(HomeIntent.TakeDoseCard(cardId))
        testScheduler.runCurrent()
        assertEquals(1, takeCalls)

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, takeCalls)
        assertEquals(DoseSubmissionState.Idle, vm.state.value.submissionState)
    }

    @Test
    fun navigationIntentsEmitMatchingEffects() = runTest(dispatcher) {
        val vm = HomeViewModel(
            medicationRepository = FakeMedicationRepository(),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        vm.onIntent(HomeIntent.OpenCamera)
        assertEquals(HomeEffect.NavigateToCamera, vm.effect.first())

        vm.onIntent(HomeIntent.OpenQuickAdd)
        assertEquals(HomeEffect.NavigateToQuickAdd, vm.effect.first())

        vm.onIntent(HomeIntent.OpenSettings)
        assertEquals(HomeEffect.NavigateToSettings, vm.effect.first())
    }

    @Test
    fun wholeCardDetailTargetDistinguishesActiveGroupFromCompletedPastBag() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val pastSlot = EpochMinute(8 * 60L)
        val activeSlot = EpochMinute(12 * 60L + 30L)
        // Completed prescription with same drug itemSeq as active prescription must NOT hijack active card target
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-old-0"),
                    prescriptionId = PrescriptionId("rx-old"),
                    drug = DrugSummary(ItemSeq("1"), "타이레놀정"),
                    schedule = DosageSchedule.Scheduled(1, 0, 1, pastSlot),
                    completedAt = pastSlot,
                ),
            ),
            alarmEpochMinutes = listOf(pastSlot),
        )
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-now-0"),
                    prescriptionId = PrescriptionId("rx-now"),
                    drug = DrugSummary(ItemSeq("1"), "타이레놀정"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, activeSlot),
                    cardGroupId = CardGroupId("grp-rx-now"),
                ),
            ),
            alarmEpochMinutes = listOf(activeSlot),
        )

        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = activeSlot, hour = 12, minute = 30),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val pastCard = vm.state.value.doseCards.first { it.status == DoseCardStatus.PAST }
        val activeCard = vm.state.value.doseCards.first { it.status == DoseCardStatus.ACTIVE }
        assertEquals(BagDetailTarget.CompletedBag(PrescriptionId("rx-old")), pastCard.bagDetailTarget)
        assertEquals(BagDetailTarget.ActiveGroup(CardGroupId("grp-rx-now")), activeCard.bagDetailTarget)

        vm.onIntent(HomeIntent.OpenBagDetail(activeCard.bagDetailTarget!!))
        assertEquals(HomeEffect.OpenBagDetail(BagDetailTarget.ActiveGroup(CardGroupId("grp-rx-now"))), vm.effect.first())
    }

    @Test
    fun formatsSinglePairDeduplicatedAndThreePlusBagTitlesOnDoseCards() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val slotSingle = EpochMinute(8 * 60L)
        val slotPair = EpochMinute(12 * 60L + 30L)
        val slotDup = EpochMinute(18 * 60L + 30L)
        val slotThree = EpochMinute(22 * 60L)

        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-1"),
                    prescriptionId = PrescriptionId("rx-1"),
                    drug = DrugSummary(ItemSeq("1"), "약1"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slotSingle),
                    bagTitle = "이비인후과 감기약",
                ),
            ),
            alarmEpochMinutes = listOf(slotSingle),
        )
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-2a"),
                    prescriptionId = PrescriptionId("rx-2a"),
                    drug = DrugSummary(ItemSeq("2"), "약2"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slotPair),
                    bagTitle = "내과 처방약",
                ),
            ),
            alarmEpochMinutes = listOf(slotPair),
        )
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-2b"),
                    prescriptionId = PrescriptionId("rx-2b"),
                    drug = DrugSummary(ItemSeq("3"), "오메가3", efficacyGroup = "영양제"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slotPair),
                ),
            ),
            alarmEpochMinutes = listOf(slotPair),
        )
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-3a"),
                    prescriptionId = PrescriptionId("rx-3a"),
                    drug = DrugSummary(ItemSeq("4"), "약4"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slotDup),
                    bagTitle = "아침 묶음약",
                ),
            ),
            alarmEpochMinutes = listOf(slotDup),
        )
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-3b"),
                    prescriptionId = PrescriptionId("rx-3b"),
                    drug = DrugSummary(ItemSeq("5"), "약5"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slotDup),
                    bagTitle = "아침 묶음약",
                ),
            ),
            alarmEpochMinutes = listOf(slotDup),
        )
        listOf("rx-4a" to "감기약", "rx-4b" to "위장약", "rx-4c" to "비타민").forEachIndexed { idx, (id, title) ->
            medRepo.registerPrescriptionSchedule(
                medications = listOf(
                    ActiveMedication(
                        id = MedicationId(id),
                        prescriptionId = PrescriptionId(id),
                        drug = DrugSummary(ItemSeq("1$idx"), title),
                        schedule = DosageSchedule.Scheduled(1, 1, 1, slotThree),
                        bagTitle = title,
                    ),
                ),
                alarmEpochMinutes = listOf(slotThree),
            )
        }

        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = slotSingle, hour = 8, minute = 0),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val cards = vm.state.value.doseCards.associateBy { it.scheduledAt }
        assertEquals("이비인후과 감기약", cards[slotSingle]?.bagTitle)
        assertEquals("내과 처방약 + 매일 영양제", cards[slotPair]?.bagTitle)
        assertEquals("아침 묶음약", cards[slotDup]?.bagTitle)
        assertEquals("감기약 외 2개 약봉투", cards[slotThree]?.bagTitle)
    }

    @Test
    fun fallsBackCleanlyWhenDrugNameAndBagTitleAreBlank() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val slot = EpochMinute(9 * 60L)
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-blank"),
                    prescriptionId = PrescriptionId("rx-blank"),
                    drug = DrugSummary(ItemSeq("1"), "   "),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slot),
                ),
            ),
            alarmEpochMinutes = listOf(slot),
        )
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-named"),
                    prescriptionId = PrescriptionId("rx-named"),
                    drug = DrugSummary(ItemSeq("2"), "감기약"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slot),
                    bagTitle = "감기약",
                ),
            ),
            alarmEpochMinutes = listOf(slot),
        )

        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = slot, hour = 9, minute = 0),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val title = vm.state.value.doseCards.single().bagTitle
        assertTrue(!title.startsWith(" + "), "Unexpected leading separator: $title")
        assertEquals("처방 약봉투 + 감기약", title)
    }

    @Test
    fun weeklyCalendarSyncsDaySelectionEmptyNoticeWeekShiftAndOpensMonthlyCalendar() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val todayDay = zero.pilllight.core.model.EpochDay(
            zero.pilllight.core.model.civilDateToEpochDay(2026, 12, 27),
        ) // Sunday
        val todayStart = EpochMinute(todayDay.value * 1440L)
        val day0Slot = todayStart + 8 * 60L
        val day2Slot = todayStart + 2 * 1440L + 8 * 60L
        val nextWeekSlot = todayStart + 10 * 1440L + 8 * 60L
        // Add 25 extra slots in between so day + 28 is outside the initial 20-card window
        val extraSlots = (3..27).map { d -> todayStart + d * 1440L + 8 * 60L }
        val farFutureDay = todayDay + 28L
        val farFutureSlot = todayStart + 28 * 1440L + 8 * 60L

        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-sync"),
                    prescriptionId = PrescriptionId("rx-sync"),
                    drug = DrugSummary(ItemSeq("1"), "주간약"),
                    schedule = DosageSchedule.Scheduled(1, 29, 29, day0Slot),
                ),
            ),
            alarmEpochMinutes = listOf(day0Slot, day2Slot, nextWeekSlot) + extraSlots + listOf(farFutureSlot),
        )

        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = todayStart + 7 * 60L, hour = 7, minute = 0),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        assertEquals(7, vm.state.value.weeklyDays.size)
        assertEquals("2026년 12월", vm.state.value.calendarMonthLabel)
        assertEquals(todayDay, vm.state.value.selectedEpochDay)
        assertEquals(0, vm.state.value.streakDays)

        // Taking today's only dose bumps real streakDays from 0 -> 1
        vm.onIntent(HomeIntent.TakeDoseCard(DoseCardId("slot-$day0Slot")))
        advanceUntilIdle()
        assertEquals(1, vm.state.value.streakDays)
        assertTrue(vm.effect.first() is HomeEffect.ShowDoseTakenFeedback)

        // Selecting a day with a dose card in window focuses that card
        vm.onIntent(HomeIntent.SelectCalendarDay(todayDay + 2L))
        advanceUntilIdle()
        assertEquals(DoseCardId("slot-$day2Slot"), vm.state.value.focusTargetCardId)
        assertEquals(null, vm.state.value.calendarNotice)

        // Selecting a day without any schedule shows a notice
        vm.onIntent(HomeIntent.SelectCalendarDay(todayDay + 1L))
        advanceUntilIdle()
        assertTrue(vm.state.value.calendarNotice?.contains("예정된 복용 일정이 없어요") == true)

        // Dismiss notice
        vm.onIntent(HomeIntent.DismissCalendarNotice)
        assertEquals(null, vm.state.value.calendarNotice)

        // Selecting an out-of-window future day reloads window around it WITHOUT falsely marking it ACTIVE
        vm.onIntent(HomeIntent.SelectCalendarDay(farFutureDay))
        advanceUntilIdle()
        val farCard = vm.state.value.doseCards.first { it.scheduledAt == farFutureSlot }
        assertEquals(DoseCardStatus.UPCOMING, farCard.status)
        assertEquals(farCard.id, vm.state.value.focusTargetCardId)

        // Swiping pager to next week's card shifts weeklyDays to that week
        vm.onIntent(HomeIntent.OnPagerCardVisible(DoseCardId("slot-$nextWeekSlot")))
        advanceUntilIdle()
        assertEquals(todayDay + 10L, vm.state.value.selectedEpochDay)
        assertEquals("2027년 1월", vm.state.value.calendarMonthLabel)
        assertTrue(vm.state.value.weeklyDays.any { it.epochDay == todayDay + 10L })

        // OpenMonthlyCalendar passes selectedEpochDay
        vm.onIntent(HomeIntent.OpenMonthlyCalendar)
        assertEquals(HomeEffect.NavigateToMonthlyCalendar(initialEpochDay = todayDay + 10L), vm.effect.first())
    }

    @Test
    fun swipeCalendarWeekPrefetchesAdjacentWeeksIsIdempotentAndDoesNotShowEmptyNotice() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val todayDay = zero.pilllight.core.model.EpochDay(
            zero.pilllight.core.model.civilDateToEpochDay(2026, 12, 27),
        ) // Sunday
        val minutesPerDay = 1440L
        val todayStart = EpochMinute(todayDay.value * minutesPerDay)
        val nextWeekTuesdaySlot = todayStart + 9 * minutesPerDay + 8 * 60L
        assertEquals(todayDay, weekPageIndexToSundayEpochDay(epochDayToWeekPageIndex(todayDay)))

        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-week-swipe"),
                    prescriptionId = PrescriptionId("rx-week-swipe"),
                    drug = DrugSummary(ItemSeq("1"), "감기약"),
                    schedule = DosageSchedule.Scheduled(1, 2, 2, todayStart + 8 * 60L),
                ),
            ),
            alarmEpochMinutes = listOf(todayStart + 8 * 60L, nextWeekTuesdaySlot),
        )

        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = todayStart + 7 * 60L, hour = 7, minute = 0),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        // Adjacent 3 weeks are prefetched (prev, current, next)
        val currentPage = epochDayToWeekPageIndex(todayDay)
        assertTrue((currentPage - 1) in vm.state.value.weeklyDaysByPage)
        assertTrue(currentPage in vm.state.value.weeklyDaysByPage)
        assertTrue((currentPage + 1) in vm.state.value.weeklyDaysByPage)

        // Swiping to the week containing the already-selected day is a no-op (keeps Tuesday)
        val tuesday = todayDay + 2L
        vm.onIntent(HomeIntent.SelectCalendarDay(tuesday))
        advanceUntilIdle()
        vm.onIntent(HomeIntent.SwipeCalendarWeek(todayDay))
        advanceUntilIdle()
        assertEquals(tuesday, vm.state.value.selectedEpochDay)

        // Swiping to next week preserves Tuesday offset and focuses the in-window dose card on that day
        val nextSunday = todayDay + 7L
        val prevFocusSeq = vm.state.value.focusRequestSeq
        vm.onIntent(HomeIntent.SwipeCalendarWeek(nextSunday))
        advanceUntilIdle()
        assertEquals(7, vm.state.value.weeklyDays.size)
        assertEquals(nextSunday, vm.state.value.weeklyDays.first().epochDay)
        assertEquals(todayDay + 9L, vm.state.value.selectedEpochDay)
        assertEquals(DoseCardId("slot-$nextWeekTuesdaySlot"), vm.state.value.focusTargetCardId)
        assertTrue(vm.state.value.focusRequestSeq > prevFocusSeq)
        assertEquals(null, vm.state.value.calendarNotice)
        assertEquals("2027년 1월", vm.state.value.calendarMonthLabel)

        // Swiping to a past week without today preserves Tuesday weekday offset (no empty-day notice)
        val prevSunday = todayDay - 7L
        vm.onIntent(HomeIntent.SwipeCalendarWeek(prevSunday))
        advanceUntilIdle()
        assertEquals(prevSunday + 2L, vm.state.value.selectedEpochDay)
        assertEquals(null, vm.state.value.calendarNotice)

        // Swiping back to today's week selects todayDay
        vm.onIntent(HomeIntent.SwipeCalendarWeek(todayDay))
        advanceUntilIdle()
        assertEquals(todayDay, vm.state.value.selectedEpochDay)

        // Out-of-bounds week swipe is ignored
        val beforeOutOfBounds = vm.state.value.selectedEpochDay
        val minDay = zero.pilllight.core.model.EpochDay(
            zero.pilllight.core.model.civilDateToEpochDay(CALENDAR_MIN_YEAR, 1, 1),
        )
        vm.onIntent(HomeIntent.SwipeCalendarWeek(minDay - 14L))
        advanceUntilIdle()
        assertEquals(beforeOutOfBounds, vm.state.value.selectedEpochDay)

        // OnPagerCardVisible moving back to next week's card keeps selected day in sync without notice
        vm.onIntent(HomeIntent.OnPagerCardVisible(DoseCardId("slot-$nextWeekTuesdaySlot")))
        advanceUntilIdle()
        assertEquals(todayDay + 9L, vm.state.value.selectedEpochDay)
        assertEquals(null, vm.state.value.calendarNotice)
    }

    @Test
    fun undoDoseCardRevertsTakenSlotAndPreservesFocusOnThatCard() = runTest(dispatcher) {
        val base = EpochMinute(20_700L * 1440L)
        val slot1 = base + 8 * 60L
        val slot2 = base + 12 * 60L
        val slot3 = base + 18 * 60L
        val med = ActiveMedication(
            id = MedicationId("rx-undo-0"),
            prescriptionId = PrescriptionId("rx-undo"),
            drug = DrugSummary(ItemSeq("1"), "타이레놀정", IngredientCode("C1"), "아세트아미노펜"),
            schedule = DosageSchedule.Scheduled(
                dailyCount = 3,
                remainingDoses = 3,
                totalDoses = 3,
                nextAlarmAt = slot1,
            ),
        )
        val medRepo = FakeMedicationRepository()
        medRepo.registerPrescriptionSchedule(listOf(med), listOf(slot1, slot2, slot3))
        val scheduler = FakeAlarmScheduler()
        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = scheduler,
            clockProvider = FakeClockProvider(epochMinutes = slot1, hour = 8, minute = 0),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val card1Id = DoseCardId("slot-$slot1")
        val card2Id = DoseCardId("slot-$slot2")

        // Take slot1 -> advances to slot2, remaining 2
        vm.onIntent(HomeIntent.TakeDoseCard(card1Id))
        advanceUntilIdle()
        assertTrue(vm.effect.first() is HomeEffect.ShowDoseTakenFeedback)
        assertEquals(DoseCardStatus.PAST, vm.state.value.doseCards[0].status)
        assertEquals(DoseCardStatus.ACTIVE, vm.state.value.doseCards[1].status)
        assertEquals(2, vm.state.value.primaryMedication?.scheduledOrNull?.remainingDoses)

        // Undo slot1 -> stays focused on slot1, reverts slot1 back to ACTIVE, remaining 3, reschedules alarm
        vm.onIntent(HomeIntent.UndoDoseCard(card1Id))
        advanceUntilIdle()
        assertEquals(HomeEffect.ShowDoseUndoneFeedback, vm.effect.first())
        assertEquals(card1Id, vm.state.value.focusTargetCardId)
        assertEquals(0, vm.state.value.defaultCardIndex)
        assertEquals(DoseCardStatus.ACTIVE, vm.state.value.doseCards[0].status)
        assertEquals(DoseCardStatus.UPCOMING, vm.state.value.doseCards[1].status)
        assertEquals(3, vm.state.value.primaryMedication?.scheduledOrNull?.remainingDoses)
        assertEquals(slot1, scheduler.rescheduledAlarms.last().second)

        // Undo on non-PAST card is ignored
        vm.onIntent(HomeIntent.UndoDoseCard(card2Id))
        advanceUntilIdle()
        assertEquals(3, vm.state.value.primaryMedication?.scheduledOrNull?.remainingDoses)
    }

    @Test
    fun undoLastDoseReopensCompletedPrescriptionAndCanBeRetaken() = runTest(dispatcher) {
        val base = EpochMinute(20_700L * 1440L)
        val slot1 = base + 8 * 60L
        val slot2 = base + 18 * 60L
        val med = ActiveMedication(
            id = MedicationId("rx-last-0"),
            prescriptionId = PrescriptionId("rx-last"),
            drug = DrugSummary(ItemSeq("2"), "오티렌정", IngredientCode("C2"), "애엽"),
            schedule = DosageSchedule.Scheduled(
                dailyCount = 2,
                remainingDoses = 2,
                totalDoses = 2,
                nextAlarmAt = slot1,
            ),
        )
        val medRepo = FakeMedicationRepository()
        medRepo.registerPrescriptionSchedule(listOf(med), listOf(slot1, slot2))
        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = slot1, hour = 8, minute = 0),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        vm.onIntent(HomeIntent.TakeDoseCard(DoseCardId("slot-$slot1")))
        advanceUntilIdle()
        val secondCardId = vm.state.value.doseCards[1].id
        vm.onIntent(HomeIntent.TakeDoseCard(secondCardId))
        advanceUntilIdle()
        assertTrue(vm.state.value.primaryMedication?.isCompleted == true)
        assertEquals("모든 약 복용 완료 ✓", vm.state.value.doseCards.last().title)

        // Undo last dose reopens the completed prescription
        vm.onIntent(HomeIntent.UndoDoseCard(secondCardId))
        advanceUntilIdle()
        assertEquals(false, vm.state.value.primaryMedication?.isCompleted)
        assertEquals(1, vm.state.value.primaryMedication?.scheduledOrNull?.remainingDoses)
        assertEquals(DoseCardStatus.ACTIVE, vm.state.value.doseCards[1].status)
        assertEquals(secondCardId, vm.state.value.focusTargetCardId)

        // Retaking completes it again
        vm.onIntent(HomeIntent.TakeDoseCard(secondCardId))
        advanceUntilIdle()
        assertTrue(vm.state.value.primaryMedication?.isCompleted == true)
    }

    @Test
    fun undoPastMorningSlotInEveningNeverReschedulesPastAlarmAndKeepsFocusAcrossExtraEmission() = runTest(dispatcher) {
        val base = EpochMinute(20_700L * 1440L)
        val slotMorning = base + 8 * 60L
        val slotTomorrow = base + (24 + 8) * 60L
        val eveningNow = base + 20 * 60L
        val med = ActiveMedication(
            id = MedicationId("rx-past-0"),
            prescriptionId = PrescriptionId("rx-past"),
            drug = DrugSummary(ItemSeq("3"), "오티렌정", IngredientCode("C3"), "애엽"),
            schedule = DosageSchedule.Scheduled(
                dailyCount = 1,
                remainingDoses = 2,
                totalDoses = 2,
                nextAlarmAt = slotMorning,
            ),
        )
        val medRepo = FakeMedicationRepository()
        medRepo.registerPrescriptionSchedule(listOf(med), listOf(slotMorning, slotTomorrow))
        val scheduler = FakeAlarmScheduler()
        val clock = FakeClockProvider(epochMinutes = slotMorning, hour = 8, minute = 0)
        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = scheduler,
            clockProvider = clock,
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val morningCardId = DoseCardId("slot-$slotMorning")
        vm.onIntent(HomeIntent.TakeDoseCard(morningCardId))
        advanceUntilIdle()
        scheduler.rescheduledAlarms.clear()

        // Advance clock to evening (20:00), then undo morning (08:00) card
        clock.epochMinutes = eveningNow
        clock.hour = 20
        vm.onIntent(HomeIntent.UndoDoseCard(morningCardId))
        advanceUntilIdle()

        // Must NOT reschedule an OS alarm in the past (08:00); only future slot (tomorrow 08:00) is allowed
        assertTrue(scheduler.rescheduledAlarms.none { it.second < eveningNow })
        assertEquals(slotTomorrow, scheduler.rescheduledAlarms.lastOrNull()?.second)
        assertEquals(morningCardId, vm.state.value.focusTargetCardId)
        assertEquals(
            DoseActionNotice.DoseUndone(cardId = morningCardId),
            vm.state.value.doseActionNotice,
        )

        // Simulate a second DB emission (like Room firing active_medication + dose_schedule separately)
        val currentMed = medRepo.getActiveMedications().single()
        medRepo.updateMedication(currentMed.copy(bagTitle = "위장약"))
        advanceUntilIdle()

        // Focus must remain preserved on the undone card across subsequent emissions
        assertEquals(morningCardId, vm.state.value.focusTargetCardId)
        assertEquals(0, vm.state.value.defaultCardIndex)
    }

    @Test
    fun undoLaterCompletedSlotShowsUndoneNoticeEvenWhenCardBecomesUpcoming() = runTest(dispatcher) {
        val base = EpochMinute(20_700L * 1440L)
        val slot1 = base + 8 * 60L
        val slot2 = base + 12 * 60L
        val medA = ActiveMedication(
            id = MedicationId("rx-first-0"),
            prescriptionId = PrescriptionId("rx-first"),
            drug = DrugSummary(ItemSeq("4"), "시네츄라시럽", IngredientCode("C4"), "아이비엽"),
            schedule = DosageSchedule.Scheduled(
                dailyCount = 1,
                remainingDoses = 1,
                totalDoses = 1,
                nextAlarmAt = slot1,
            ),
        )
        val medB = ActiveMedication(
            id = MedicationId("rx-second-0"),
            prescriptionId = PrescriptionId("rx-second"),
            drug = DrugSummary(ItemSeq("5"), "오티렌정", IngredientCode("C5"), "애엽"),
            schedule = DosageSchedule.Scheduled(
                dailyCount = 1,
                remainingDoses = 1,
                totalDoses = 1,
                nextAlarmAt = slot2,
            ),
        )
        val medRepo = FakeMedicationRepository()
        medRepo.registerPrescriptionSchedule(listOf(medA), listOf(slot1))
        medRepo.registerPrescriptionSchedule(listOf(medB), listOf(slot2))
        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = slot1, hour = 8, minute = 0),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        // Take rxB at slot2 while rxA at slot1 is still PENDING -> slot2 becomes PAST, slot1 stays ACTIVE
        val slot2CardId = DoseCardId("slot-$slot2")
        medRepo.takeTimelineSlot(slot2, slot2)
        advanceUntilIdle()
        assertEquals(DoseCardStatus.ACTIVE, vm.state.value.doseCards[0].status)
        assertEquals(DoseCardStatus.PAST, vm.state.value.doseCards[1].status)

        vm.onIntent(HomeIntent.UndoDoseCard(slot2CardId))
        advanceUntilIdle()

        assertEquals(DoseCardStatus.UPCOMING, vm.state.value.doseCards[1].status)
        assertEquals(slot2CardId, vm.state.value.focusTargetCardId)
        assertEquals(
            DoseActionNotice.DoseUndone(cardId = slot2CardId),
            vm.state.value.doseActionNotice,
        )

        // Swiping away to slot1 clears the undone notice and releases preserved focus
        vm.onIntent(HomeIntent.OnPagerCardVisible(DoseCardId("slot-$slot1")))
        advanceUntilIdle()
        assertEquals(DoseActionNotice.None, vm.state.value.doseActionNotice)
    }

    @Test
    fun preTakeBeforeAlarmCancelsSlotAndFutureUndoRestoresIt() = runTest(dispatcher) {
        val lunch = EpochMinute(12 * 60L)
        val dinner = EpochMinute(18 * 60L + 30L)
        val med = ActiveMedication(
            id = MedicationId("med-pre"),
            prescriptionId = PrescriptionId("rx-pre"),
            drug = DrugSummary(ItemSeq("10"), "비타민C"),
            schedule = DosageSchedule.Scheduled(
                dailyCount = 2,
                remainingDoses = 2,
                totalDoses = 2,
                nextAlarmAt = lunch,
            ),
        )
        val medRepo = FakeMedicationRepository()
        medRepo.registerPrescriptionSchedule(listOf(med), listOf(lunch, dinner))
        val alarmScheduler = FakeAlarmScheduler()
        alarmScheduler.syncUnifiedSlotAlarms(listOf(lunch, dinner))
        val clock = FakeClockProvider(epochMinutes = EpochMinute(11 * 60L + 50L), hour = 11, minute = 50)
        val loadPayload = LoadAlarmTriggerPayloadUseCase(medRepo)

        val vm = HomeViewModel(medRepo, alarmScheduler, clock, calendarDispatcher = dispatcher)
        advanceUntilIdle()

        val lunchCard = vm.state.value.doseCards.first { it.scheduledAt == lunch }
        vm.onIntent(HomeIntent.TakeDoseCard(lunchCard.id))
        advanceUntilIdle()

        val shiftedDinner = EpochMinute(19 * 60L + 50L) // dailyCount=2 enforces 8h min interval after 11:50
        assertTrue(lunch in alarmScheduler.cancelledSlots)
        assertFalse(lunch in alarmScheduler.activeSlotAlarms)
        assertFalse(dinner in alarmScheduler.activeSlotAlarms)
        assertTrue(shiftedDinner in alarmScheduler.activeSlotAlarms)
        assertEquals(null, loadPayload(lunch))

        clock.epochMinutes = EpochMinute(11 * 60L + 55L)
        clock.minute = 55
        vm.onIntent(HomeIntent.UndoDoseCard(lunchCard.id))
        advanceUntilIdle()

        assertTrue(lunch in alarmScheduler.activeSlotAlarms)
        assertTrue(loadPayload(lunch) != null)
    }

    @Test
    fun launchAndPostTakeStayFocusedOnTodayWhenTodayCompletedAndTomorrowActive() = runTest(dispatcher) {
        val todayStart = EpochMinute(20_700L * 1440L)
        val todaySlot = todayStart + 9 * 60L
        val tomorrowSlot = todayStart + (24 + 9) * 60L

        val med = ActiveMedication(
            id = MedicationId("med-today-done"),
            prescriptionId = PrescriptionId("rx-today-done"),
            drug = DrugSummary(ItemSeq("20"), "유한비타민씨정"),
            schedule = DosageSchedule.Scheduled(
                dailyCount = 1,
                remainingDoses = 2,
                totalDoses = 2,
                nextAlarmAt = todaySlot,
            ),
        )
        val medRepo = FakeMedicationRepository()
        medRepo.registerPrescriptionSchedule(listOf(med), listOf(todaySlot, tomorrowSlot))
        val clock = FakeClockProvider(epochMinutes = todayStart + 13 * 60L, hour = 13, minute = 0)
        val vm = HomeViewModel(medRepo, FakeAlarmScheduler(), clock, calendarDispatcher = dispatcher)
        advanceUntilIdle()

        val expectedTodayDay = vm.state.value.todayEpochDay
        val todayCardId = DoseCardId("slot-$todaySlot")
        assertEquals(expectedTodayDay, vm.state.value.selectedEpochDay)
        assertEquals(todayCardId, vm.state.value.focusTargetCardId)

        // Taking today's only pending dose keeps calendar and card focused on today (not tomorrow's ACTIVE card)
        vm.onIntent(HomeIntent.TakeDoseCard(todayCardId))
        advanceUntilIdle()
        assertEquals(DoseCardStatus.PAST, vm.state.value.doseCards[0].status)
        assertEquals(DoseCardStatus.ACTIVE, vm.state.value.doseCards[1].status)
        assertEquals(expectedTodayDay, vm.state.value.selectedEpochDay)
        assertEquals(todayCardId, vm.state.value.focusTargetCardId)
        assertEquals(0, vm.state.value.defaultCardIndex)

        // Fresh launch after today is already completed still focuses on today's completed card
        val relaunched = HomeViewModel(medRepo, FakeAlarmScheduler(), clock, calendarDispatcher = dispatcher)
        advanceUntilIdle()
        assertEquals(expectedTodayDay, relaunched.state.value.selectedEpochDay)
        assertEquals(todayCardId, relaunched.state.value.focusTargetCardId)
        assertEquals(0, relaunched.state.value.defaultCardIndex)
    }

    @Test
    fun launchFocusesCalendarOnTodayEvenWhenScheduleStartsTomorrow() = runTest(dispatcher) {
        val todayStart = EpochMinute(20_700L * 1440L)
        val tomorrowSlot = todayStart + (24 + 9) * 60L

        val med = ActiveMedication(
            id = MedicationId("med-tomorrow"),
            prescriptionId = PrescriptionId("rx-tomorrow"),
            drug = DrugSummary(ItemSeq("21"), "마그비맥스"),
            schedule = DosageSchedule.Scheduled(
                dailyCount = 1,
                remainingDoses = 1,
                totalDoses = 1,
                nextAlarmAt = tomorrowSlot,
            ),
        )
        val medRepo = FakeMedicationRepository()
        medRepo.registerPrescriptionSchedule(listOf(med), listOf(tomorrowSlot))
        val clock = FakeClockProvider(epochMinutes = todayStart + 13 * 60L, hour = 13, minute = 0)
        val vm = HomeViewModel(medRepo, FakeAlarmScheduler(), clock, calendarDispatcher = dispatcher)
        advanceUntilIdle()

        assertEquals(vm.state.value.todayEpochDay, vm.state.value.selectedEpochDay)
    }

    @Test
    fun unlimitedCardRendersDoseRoundWithoutDenominatorAndRefillsLowBufferOnLaunch() = runTest(dispatcher) {
        val todayStart = EpochMinute(20_800L * 1440L)
        val slot0 = todayStart + 8 * 60L
        val unlimitedSpec = zero.pilllight.core.model.CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(8 * 60),
            duration = zero.pilllight.core.model.ScheduleDuration.Unlimited,
        )
        val medRepo = FakeMedicationRepository()
        val alarmScheduler = FakeAlarmScheduler()
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("u-home"),
                    prescriptionId = PrescriptionId("rx-u-home"),
                    drug = DrugSummary(ItemSeq("1"), "매일혈압약"),
                    schedule = DosageSchedule.Scheduled(1, 1, 0, slot0),
                    customScheduleSpec = unlimitedSpec,
                ),
            ),
            alarmEpochMinutes = listOf(slot0),
        )
        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = alarmScheduler,
            clockProvider = FakeClockProvider(epochMinutes = todayStart + 7 * 60L, hour = 7, minute = 0),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val firstCard = vm.state.value.doseCards.first()
        assertTrue(firstCard.subtitle.endsWith("1회차"), "Expected '1회차' suffix, got: ${firstCard.subtitle}")
        assertFalse(firstCard.subtitle.contains("/1회"))
        assertTrue(firstCard.remainingDoses > 0)
        assertEquals(0, firstCard.totalDoses)
        assertEquals(30, alarmScheduler.syncedUnifiedSlots.last().size)
        assertEquals(90, medRepo.getActiveMedications().single().scheduledOrNull?.remainingDoses)

        // Taking slot triggers resync without turning unlimited into completed
        vm.onIntent(HomeIntent.TakeDoseNow)
        advanceUntilIdle()
        assertFalse(medRepo.getActiveMedications().single().isCompleted)
        val pastCard = vm.state.value.doseCards.first { it.status == DoseCardStatus.PAST }
        assertTrue(pastCard.subtitle.endsWith("1회차"), "Expected past '1회차', got: ${pastCard.subtitle}")
    }

    @Test
    fun computesDurBannerWithDangerPriorityOverWarn() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val now = EpochMinute(20_800L * 1440L + 8 * 60L)
        medRepo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("w-1"),
                prescriptionId = PrescriptionId("rx-w1"),
                cardGroupId = CardGroupId("g-w1"),
                drug = DrugSummary(ItemSeq("10"), "이부펜정", IngredientCode("D000363"), "이부프로펜", "비스테로이드성 소염제"),
                schedule = DosageSchedule.AsNeeded,
            ),
        )
        medRepo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("w-2"),
                prescriptionId = PrescriptionId("rx-w2"),
                cardGroupId = CardGroupId("g-w2"),
                drug = DrugSummary(ItemSeq("11"), "록스코정", IngredientCode("D000525"), "록소프로펜", "비스테로이드성 소염제"),
                schedule = DosageSchedule.AsNeeded,
            ),
        )
        val catalog = zero.pilllight.core.testing.FakeDrugCatalogRepository(
            contraindications = setOf(IngredientCode("D000297") to IngredientCode("D000373")),
        )
        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = now, hour = 8, minute = 0),
            calendarDispatcher = dispatcher,
            evaluateDurSignalUseCase = zero.pilllight.domain.usecase.EvaluateDurSignalUseCase(catalog),
        )
        advanceUntilIdle()

        val warnBanner = vm.state.value.durBanner
        assertEquals(zero.pilllight.core.model.DurSignal.WARN, warnBanner?.severity)
        assertEquals("같은 계열 약이 겹쳐요", warnBanner?.title)

        // Add DANGER pair after WARN pair -> DANGER must win over WARN
        medRepo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("m-1"),
                prescriptionId = PrescriptionId("rx-1"),
                cardGroupId = CardGroupId("g-1"),
                drug = DrugSummary(ItemSeq("1"), "모렘정", IngredientCode("D000297"), "돔페리돈"),
                schedule = DosageSchedule.AsNeeded,
            ),
        )
        medRepo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("m-2"),
                prescriptionId = PrescriptionId("rx-2"),
                cardGroupId = CardGroupId("g-2"),
                drug = DrugSummary(ItemSeq("2"), "클래리시드정", IngredientCode("D000373"), "클래리트로마이신"),
                schedule = DosageSchedule.AsNeeded,
            ),
        )
        advanceUntilIdle()

        val dangerBanner = vm.state.value.durBanner
        assertEquals(zero.pilllight.core.model.DurSignal.DANGER, dangerBanner?.severity)
        assertEquals("함께 드시면 안 되는 약이 있어요", dangerBanner?.title)
    }

    @Test
    fun buildsBagGroupsSeparatingDistinctBagsAndKeepingMergedCardGroupAsSingleBag() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val now = EpochMinute(20_800L * 1440L + 7 * 60L)
        val slotMulti = EpochMinute(20_800L * 1440L + 8 * 60L)
        val slotMerged = EpochMinute(20_800L * 1440L + 20 * 60L)

        medRepo.registerPrescriptionSchedule(
            medications = listOf("클래리시드정", "펠루비정", "타이레놀정", "스티렌정").mapIndexed { idx, name ->
                ActiveMedication(
                    id = MedicationId("o-$idx"),
                    prescriptionId = PrescriptionId("rx-ortho"),
                    cardGroupId = CardGroupId("g-ortho"),
                    bagTitle = "정형외과 처방약",
                    drug = DrugSummary(ItemSeq("o-$idx"), name),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slotMulti),
                )
            },
            alarmEpochMinutes = listOf(slotMulti),
        )
        medRepo.registerPrescriptionSchedule(
            medications = listOf("리피토정", "아모잘탄정", "아스피린정").mapIndexed { idx, name ->
                ActiveMedication(
                    id = MedicationId("i-$idx"),
                    prescriptionId = PrescriptionId("rx-internal"),
                    cardGroupId = CardGroupId("g-internal"),
                    bagTitle = "내과 처방약",
                    drug = DrugSummary(ItemSeq("i-$idx"), name),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slotMulti),
                )
            },
            alarmEpochMinutes = listOf(slotMulti),
        )
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("m-1"),
                    prescriptionId = PrescriptionId("rx-merged-a"),
                    cardGroupId = CardGroupId("g-merged"),
                    bagTitle = "저녁약 A",
                    drug = DrugSummary(ItemSeq("m-1"), "약A"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slotMerged),
                ),
                ActiveMedication(
                    id = MedicationId("m-2"),
                    prescriptionId = PrescriptionId("rx-merged-b"),
                    cardGroupId = CardGroupId("g-merged"),
                    bagTitle = "저녁약 B",
                    drug = DrugSummary(ItemSeq("m-2"), "약B"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slotMerged),
                ),
            ),
            alarmEpochMinutes = listOf(slotMerged),
        )

        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = now, hour = 7, minute = 0),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val cards = vm.state.value.doseCards.associateBy { it.scheduledAt }
        val multiCard = cards.getValue(slotMulti)
        assertTrue(multiCard.isMultiBagSlot)
        assertEquals(2, multiCard.bagGroups.size)
        val groupsByTitle = multiCard.bagGroups.associateBy { it.title }
        val orthoGroup = groupsByTitle.getValue("정형외과 처방약")
        assertEquals(4, orthoGroup.drugs.size)
        assertEquals("클래리시드정 외 3종", orthoGroup.summaryLine)
        assertEquals(BagDetailTarget.ActiveGroup(CardGroupId("g-ortho")), orthoGroup.bagDetailTarget)
        val internalGroup = groupsByTitle.getValue("내과 처방약")
        assertEquals(3, internalGroup.drugs.size)
        assertEquals("리피토정 외 2종", internalGroup.summaryLine)
        assertEquals(BagDetailTarget.ActiveGroup(CardGroupId("g-internal")), internalGroup.bagDetailTarget)

        val mergedCard = cards.getValue(slotMerged)
        assertEquals(1, mergedCard.bagGroups.size)
        assertTrue(!mergedCard.isMultiBagSlot)
    }

    @Test
    fun persistsExpandedCardAndBagGroupStatesAcrossPagerSwipesAndReload() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val now = EpochMinute(20_800L * 1440L + 7 * 60L)
        val slotA = EpochMinute(20_800L * 1440L + 8 * 60L)
        val slotB = EpochMinute(20_800L * 1440L + 20 * 60L)
        medRepo.registerPrescriptionSchedule(
            medications = (1..4).map { i ->
                ActiveMedication(
                    id = MedicationId("o-$i"),
                    prescriptionId = PrescriptionId("rx-ortho"),
                    cardGroupId = CardGroupId("g-ortho"),
                    bagTitle = "정형외과 처방약",
                    drug = DrugSummary(ItemSeq("o-$i"), "정형약$i"),
                    schedule = DosageSchedule.Scheduled(2, 2, 2, slotA),
                )
            },
            alarmEpochMinutes = listOf(slotA, slotB),
        )
        medRepo.registerPrescriptionSchedule(
            medications = (1..2).map { i ->
                ActiveMedication(
                    id = MedicationId("n-$i"),
                    prescriptionId = PrescriptionId("rx-internal"),
                    cardGroupId = CardGroupId("g-internal"),
                    bagTitle = "내과 처방약",
                    drug = DrugSummary(ItemSeq("n-$i"), "내과약$i"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slotA),
                )
            },
            alarmEpochMinutes = listOf(slotA),
        )
        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = now, hour = 7, minute = 0),
            calendarDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val cardA = vm.state.value.doseCards.first { it.scheduledAt == slotA }
        val cardB = vm.state.value.doseCards.first { it.scheduledAt == slotB }
        assertTrue(cardA.isMultiBagSlot)
        assertEquals(2, cardA.bagGroups.size)
        val group0 = cardA.bagGroups[0].id
        val group1 = cardA.bagGroups[1].id

        vm.onIntent(HomeIntent.ToggleCardDrugsExpanded(cardA.id))
        vm.onIntent(HomeIntent.ToggleCardDrugsExpanded(cardB.id))
        vm.onIntent(HomeIntent.ToggleBagGroupExpanded(cardA.id, group0))
        vm.onIntent(HomeIntent.ToggleBagGroupExpanded(cardA.id, group1))
        assertTrue(cardA.id in vm.state.value.expandedCardIds)
        assertTrue(cardB.id in vm.state.value.expandedCardIds)
        assertEquals(setOf(group0, group1), vm.state.value.expandedBagGroupIdsByCard[cardA.id])

        // group0만 접어도 group1 및 카드 펼침 유지
        vm.onIntent(HomeIntent.ToggleBagGroupExpanded(cardA.id, group0))
        assertEquals(setOf(group1), vm.state.value.expandedBagGroupIdsByCard[cardA.id])
        assertTrue(cardA.id in vm.state.value.expandedCardIds)

        // 페이저 이동, 복용/취소, 재로드 후에도 상태 유지
        vm.onIntent(HomeIntent.OnPagerCardVisible(cardB.id))
        advanceUntilIdle()
        vm.onIntent(HomeIntent.TakeDoseCard(cardA.id))
        advanceUntilIdle()
        vm.onIntent(HomeIntent.UndoDoseCard(cardA.id))
        advanceUntilIdle()
        vm.onIntent(HomeIntent.Load)
        advanceUntilIdle()
        assertTrue(cardA.id in vm.state.value.expandedCardIds)
        assertEquals(setOf(group1), vm.state.value.expandedBagGroupIdsByCard[cardA.id])

        // 빠른 연타 토글(홀수 3회 -> 반전, 짝수 4회 -> 원복)
        repeat(3) { vm.onIntent(HomeIntent.ToggleCardDrugsExpanded(cardB.id)) }
        assertFalse(cardB.id in vm.state.value.expandedCardIds)
        repeat(4) { vm.onIntent(HomeIntent.ToggleCardDrugsExpanded(cardB.id)) }
        assertFalse(cardB.id in vm.state.value.expandedCardIds)

        // 마지막 그룹 해제 시 맵 엔트리 제거
        vm.onIntent(HomeIntent.ToggleBagGroupExpanded(cardA.id, group1))
        assertTrue(cardA.id !in vm.state.value.expandedBagGroupIdsByCard)

        // 전체 약 삭제(빈 목록) 시 펼침 상태 초기화
        vm.onIntent(HomeIntent.ToggleBagGroupExpanded(cardA.id, group0))
        medRepo.clearAllMedicationData()
        advanceUntilIdle()
        assertTrue(vm.state.value.expandedCardIds.isEmpty())
        assertTrue(vm.state.value.expandedBagGroupIdsByCard.isEmpty())
    }
}
