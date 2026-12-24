package zero.friends.pilllight.feature.home

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.testing.FakeAlarmScheduler
import zero.friends.pilllight.core.testing.FakeClockProvider
import zero.friends.pilllight.core.testing.FakeDrugCatalogRepository
import zero.friends.pilllight.core.testing.FakeMedicationRepository
import zero.friends.pilllight.domain.repository.DrugCatalogRepository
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
            id = "med-1",
            prescriptionId = "med-1",
            drug = DrugSummary(
                itemSeq = "1",
                name = "아목시실린캡슐 500mg",
                ingredientCode = "INGR_AMOX",
                ingredientName = "아목시실린",
                efficacyGroup = "항생제",
                oneLineEfficacy = "염증 완화",
                pillImageUrl = sampleImageUrl,
            ),
            remainingDoses = 6,
            totalDoses = 9,
            dailyCount = 3,
            nextAlarmEpochMinute = 12 * 60L + 30L, // 12:30 lunch
        )
        // Schedule slots: 3 taken in past, 4th at 12:30 (active), 5th at 18:30 (dinner, 3.5h after 15:00)
        val medRepo = FakeMedicationRepository(streak = 3)
        val alarms = listOf(
            -600L, -240L, 8 * 60L, // 3 taken
            12 * 60L + 30L,        // 4th: active
            18 * 60L + 30L,        // 5th: dinner (18:30 -> should shift to 20:00 when taken at 15:00)
            24 * 60L + 8 * 60L,
            24 * 60L + 12 * 60L + 30L,
            24 * 60L + 18 * 60L + 30L,
            48 * 60L + 8 * 60L,
        )
        medRepo.registerPrescriptionSchedule(listOf(med), alarms)
        val alarmScheduler = FakeAlarmScheduler()
        // User takes dose late at 15:00 (< 5h before 18:30)
        val clock = FakeClockProvider(epochMinutes = 15 * 60L, hour = 15, minute = 0)

        val vm = HomeViewModel(medRepo, alarmScheduler, clock)
        advanceUntilIdle()

        assertEquals(9, vm.state.value.doseCards.size)
        assertEquals(3, vm.state.value.defaultCardIndex)
        assertEquals(DoseCardStatus.PAST, vm.state.value.doseCards[2].status)
        assertEquals(DoseCardStatus.ACTIVE, vm.state.value.doseCards[3].status)
        assertEquals(DoseCardStatus.UPCOMING, vm.state.value.doseCards[4].status)
        assertEquals(sampleImageUrl, vm.state.value.doseCards[3].drugs.first().pillImageUrl)

        val activeId = vm.state.value.doseCards[3].id
        val upcomingId = vm.state.value.doseCards[4].id

        // Tapping UPCOMING card must be ignored
        vm.onIntent(HomeIntent.TakeDoseCard(upcomingId))
        advanceUntilIdle()
        assertEquals(6, vm.state.value.primaryMedication?.remainingDoses)
        assertEquals(3, vm.state.value.streakDays)

        // Tapping ACTIVE card decrements doses, shifts 18:30 -> 20:00, and increments streak
        vm.onIntent(HomeIntent.TakeDoseCard(activeId))
        advanceUntilIdle()

        assertEquals(5, vm.state.value.primaryMedication?.remainingDoses)
        assertEquals(4, vm.state.value.streakDays)
        assertEquals(1, alarmScheduler.rescheduledAlarms.size)
        assertEquals(20 * 60L, alarmScheduler.rescheduledAlarms.first().second) // shifted to 20:00
        val eff = vm.effect.first()
        assertTrue(eff is HomeEffect.ShowDoseTakenFeedback && eff.shiftedAlarm)
    }

    @Test
    fun completedMedicationKeepsAllPastCardsAndFocusesMostRecent() = runTest(dispatcher) {
        val med = ActiveMedication(
            id = "med-done",
            prescriptionId = "med-done",
            drug = DrugSummary("1", "아목시실린", "C1", "아목시실린", "항생제", "염증 완화"),
            remainingDoses = 0,
            totalDoses = 9,
            dailyCount = 3,
            nextAlarmEpochMinute = 18 * 60L,
        )
        val vm = HomeViewModel(
            medicationRepository = FakeMedicationRepository(initial = listOf(med), streak = 7),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(),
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
        val alarms55 = (0 until 55).map { idx -> baseMinute + idx * 360L }
        val med = ActiveMedication(
            id = "rx-long-0",
            prescriptionId = "rx-long",
            drug = DrugSummary("1", "장기처방약", "C1", "성분1", "만성", "관리"),
            remainingDoses = 30,
            totalDoses = 55,
            dailyCount = 3,
            nextAlarmEpochMinute = alarms55[25],
        )
        medRepo.registerPrescriptionSchedule(listOf(med), alarms55)

        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = alarms55[25], hour = 12, minute = 0),
        )
        advanceUntilIdle()

        // Initial load: exactly 20 cards centered around ACTIVE (10 PAST + 1 ACTIVE + 9 UPCOMING)
        assertEquals(20, vm.state.value.doseCards.size)
        assertEquals(10, vm.state.value.defaultCardIndex)
        assertEquals(DoseCardStatus.ACTIVE, vm.state.value.doseCards[10].status)
        assertTrue(vm.state.value.hasMoreOlder)
        assertTrue(vm.state.value.hasMoreNewer)
        val initialFocusId = vm.state.value.focusTargetCardId

        // Swipe left -> LoadOlderPage prepends remaining 15 older cards (25 total past - 10 loaded = 15)
        vm.onIntent(HomeIntent.LoadOlderPage)
        advanceUntilIdle()
        assertEquals(35, vm.state.value.doseCards.size)
        assertFalse(vm.state.value.hasMoreOlder)
        assertEquals(initialFocusId, vm.state.value.focusTargetCardId)

        // Swipe right -> LoadNewerPage appends remaining 20 newer cards (30 total pending - 10 loaded = 20)
        vm.onIntent(HomeIntent.LoadNewerPage)
        advanceUntilIdle()
        assertEquals(55, vm.state.value.doseCards.size)
        assertFalse(vm.state.value.hasMoreNewer)
        assertEquals(initialFocusId, vm.state.value.focusTargetCardId)
    }

    @Test
    fun sameTimePrescriptionsMergeIntoSingleCardAndTakeDoseAdvancesFocus() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository(streak = 1)
        val slot1 = 12 * 60L + 30L
        val slot2 = 18 * 60L + 30L
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = "rx-a-0",
                    prescriptionId = "rx-a",
                    drug = DrugSummary("1", "감기약", "C1", "성분1", "감기", "완화"),
                    remainingDoses = 2,
                    totalDoses = 2,
                    dailyCount = 3,
                    nextAlarmEpochMinute = slot1,
                ),
            ),
            alarmEpochMinutes = listOf(slot1, slot2),
        )
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = "rx-b-0",
                    prescriptionId = "rx-b",
                    drug = DrugSummary("2", "비타민D", "C2", "비타민D", "영양제", "보조"),
                    remainingDoses = 1,
                    totalDoses = 1,
                    dailyCount = 1,
                    nextAlarmEpochMinute = slot1,
                ),
            ),
            alarmEpochMinutes = listOf(slot1),
        )

        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = slot1, hour = 12, minute = 30),
        )
        advanceUntilIdle()

        assertEquals(2, vm.state.value.doseCards.size)
        assertEquals(listOf("감기약", "비타민D"), vm.state.value.doseCards[0].drugs.map { it.name })
        assertEquals("slot-$slot1", vm.state.value.focusTargetCardId)

        vm.onIntent(HomeIntent.TakeDoseCard("slot-$slot1"))
        advanceUntilIdle()

        assertEquals(DoseCardStatus.PAST, vm.state.value.doseCards[0].status)
        assertEquals(DoseCardStatus.ACTIVE, vm.state.value.doseCards[1].status)
        assertEquals("slot-$slot2", vm.state.value.focusTargetCardId)
    }

    @Test
    fun emptyRepositoryProducesEmptyHomeState() = runTest(dispatcher) {
        val vm = HomeViewModel(
            medicationRepository = FakeMedicationRepository(initial = emptyList(), streak = 0),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(),
        )
        advanceUntilIdle()

        assertTrue(vm.state.value.isEmpty)
        assertEquals(0, vm.state.value.doseCards.size)
        assertEquals(0, vm.state.value.defaultCardIndex)
    }

    @Test
    fun completedMedicationWithOverTwentySlotsLoadsInitialTwentyAndPagesOlder() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository(streak = 10)
        val alarms25 = (0 until 25).map { idx -> 50_000L + idx * 360L }
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = "rx-done-25",
                    prescriptionId = "rx-done-25",
                    drug = DrugSummary("1", "완료감기약", "C1", "성분1", "감기", "완화"),
                    remainingDoses = 0,
                    totalDoses = 25,
                    dailyCount = 3,
                    nextAlarmEpochMinute = alarms25.last(),
                ),
            ),
            alarmEpochMinutes = alarms25,
        )

        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = alarms25.last() + 60L, hour = 19, minute = 30),
        )
        advanceUntilIdle()

        assertEquals(20, vm.state.value.doseCards.size)
        assertTrue(vm.state.value.hasMoreOlder)
        assertFalse(vm.state.value.hasMoreNewer)
        assertEquals(19, vm.state.value.defaultCardIndex)
        val focusId = vm.state.value.focusTargetCardId

        vm.onIntent(HomeIntent.LoadOlderPage)
        advanceUntilIdle()

        assertEquals(25, vm.state.value.doseCards.size)
        assertFalse(vm.state.value.hasMoreOlder)
        assertEquals(focusId, vm.state.value.focusTargetCardId)
    }

    @Test
    fun multiPrescriptionSlotReschedulesOnlyShiftedPrescription() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository(streak = 2)
        val alarmScheduler = FakeAlarmScheduler()
        val slot1 = 12 * 60L + 30L
        val slot2Close = 18 * 60L + 30L // 3.5h after 15:00 -> shifts for 3x/day (min 5h)
        val slot2Far = 24 * 60L + 12 * 60L + 30L // 21.5h after 15:00 -> NOT shifted for 1x/day (min 18h)

        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = "rx-shift-0",
                    prescriptionId = "rx-shift",
                    drug = DrugSummary("1", "감기약", "C1", "성분1", "감기", "완화"),
                    remainingDoses = 2,
                    totalDoses = 2,
                    dailyCount = 3,
                    nextAlarmEpochMinute = slot1,
                ),
            ),
            alarmEpochMinutes = listOf(slot1, slot2Close),
        )
        medRepo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = "rx-keep-0",
                    prescriptionId = "rx-keep",
                    drug = DrugSummary("2", "비타민D", "C2", "비타민D", "영양제", "보조"),
                    remainingDoses = 2,
                    totalDoses = 2,
                    dailyCount = 1,
                    nextAlarmEpochMinute = slot1,
                ),
            ),
            alarmEpochMinutes = listOf(slot1, slot2Far),
        )

        // Taken late at 15:00
        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = alarmScheduler,
            clockProvider = FakeClockProvider(epochMinutes = 15 * 60L, hour = 15, minute = 0),
        )
        advanceUntilIdle()

        assertTrue(vm.state.value.doseCards[0].subtitle.contains("총 2종"))

        vm.onIntent(HomeIntent.TakeDoseCard("slot-$slot1"))
        advanceUntilIdle()

        // Only rx-shift should be rescheduled to 20:00; rx-keep stays untouched!
        assertEquals(listOf("rx-shift" to 20 * 60L), alarmScheduler.rescheduledAlarms)
    }

    @Test
    fun openMyBagsEmitsNavigateToMyBagsEffect() = runTest(dispatcher) {
        val vm = HomeViewModel(
            medicationRepository = FakeMedicationRepository(),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(),
        )
        advanceUntilIdle()

        vm.onIntent(HomeIntent.OpenMyBags)
        advanceUntilIdle()

        assertEquals(HomeEffect.NavigateToMyBags, vm.effect.first())
    }

    @Test
    fun backfillsMissingPillImageOnceAndSkipsNonPillSyrups() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val slot = 18 * 60L + 30L
        val pillMed = ActiveMedication(
            id = "rx-1-0",
            prescriptionId = "rx-1",
            drug = DrugSummary("ocr_1", "트라시논정(트리암시놀론)_(4mg/", pillImageUrl = null),
            remainingDoses = 3,
            totalDoses = 3,
            dailyCount = 3,
            nextAlarmEpochMinute = slot,
        )
        val syrupMed = ActiveMedication(
            id = "rx-1-1",
            prescriptionId = "rx-1",
            drug = DrugSummary("200809095", "움카민시럽", pillImageUrl = null),
            remainingDoses = 3,
            totalDoses = 3,
            dailyCount = 3,
            nextAlarmEpochMinute = slot,
        )
        medRepo.registerPrescriptionSchedule(listOf(pillMed, syrupMed), listOf(slot))

        val queriedNames = mutableListOf<String>()
        val catalog = object : DrugCatalogRepository by FakeDrugCatalogRepository() {
            override suspend fun searchRemoteDrugs(query: String): List<DrugSummary> {
                queriedNames += query
                return listOf(
                    DrugSummary(
                        itemSeq = "199401972",
                        name = "트라시논정1밀리그램(트리암시놀론)",
                        pillImageUrl = "https://nedrug.mfds.go.kr/pbp/cmn/itemImageDownload/1OnUY_VtDEJ",
                        catalogRevision = "20260309",
                    ),
                )
            }
        }

        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = slot, hour = 18, minute = 0),
            drugCatalogRepository = catalog,
        )
        advanceUntilIdle()

        assertEquals(listOf("트라시논정(트리암시놀론)_(4mg/"), queriedNames)
        val updatedPill = medRepo.getActiveMedications().first { it.id == "rx-1-0" }
        assertEquals(
            "https://nedrug.mfds.go.kr/pbp/cmn/itemImageDownload/1OnUY_VtDEJ",
            updatedPill.drug.pillImageUrl,
        )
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
        val slot = 12 * 60L + 30L
        val medRepo = FakeMedicationRepository()
        val coldMeds = listOf(
            ActiveMedication(
                id = "rx-cold-1",
                prescriptionId = "rx-cold",
                drug = DrugSummary("c1", "감기약A"),
                remainingDoses = 3,
                totalDoses = 3,
                dailyCount = 3,
                nextAlarmEpochMinute = slot,
            ),
            ActiveMedication(
                id = "rx-cold-2",
                prescriptionId = "rx-cold",
                drug = DrugSummary("c2", "감기약B"),
                remainingDoses = 3,
                totalDoses = 3,
                dailyCount = 3,
                nextAlarmEpochMinute = slot,
            ),
            ActiveMedication(
                id = "rx-cold-3",
                prescriptionId = "rx-cold",
                drug = DrugSummary("c3", "감기약C"),
                remainingDoses = 3,
                totalDoses = 3,
                dailyCount = 3,
                nextAlarmEpochMinute = slot,
            ),
        )
        val vitamin = ActiveMedication(
            id = "rx-vit-1",
            prescriptionId = "rx-vit",
            drug = DrugSummary("v1", "비타민D"),
            remainingDoses = 30,
            totalDoses = 30,
            dailyCount = 1,
            nextAlarmEpochMinute = slot,
        )
        medRepo.registerPrescriptionSchedule(coldMeds, listOf(slot))
        medRepo.registerPrescriptionSchedule(listOf(vitamin), listOf(slot))

        val vm = HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(epochMinutes = slot - 10, hour = 12, minute = 20),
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
    fun navigationIntentsEmitMatchingEffects() = runTest(dispatcher) {
        val vm = HomeViewModel(
            medicationRepository = FakeMedicationRepository(),
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(),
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
    fun legacyBroadEfficacyMedicationIsCleansedAndRefreshedOnLoad() = runTest(dispatcher) {
        val med = ActiveMedication(
            id = "med-legacy-1",
            prescriptionId = "rx-legacy",
            drug = DrugSummary(
                itemSeq = "196000011",
                name = "페니라민정",
                ingredientCode = "D000123",
                ingredientName = "클로르페니라민말레산염",
                efficacyGroup = "호흡기관용약",
                oneLineEfficacy = "약봉투 복약안내",
            ),
            remainingDoses = 6,
            totalDoses = 9,
            dailyCount = 3,
            nextAlarmEpochMinute = 12 * 60L + 30L,
        )
        val medRepo = FakeMedicationRepository()
        medRepo.registerPrescriptionSchedule(listOf(med), listOf(12 * 60L + 30L))
        val requestedNames = mutableListOf<List<String>>()
        val catalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = emptyList()
            override suspend fun getContraindicationPairs(): Set<Pair<String, String>> = emptySet()
            override suspend fun refreshRemoteDrugs(names: List<String>): List<DrugSummary> {
                requestedNames += names
                return listOf(
                    DrugSummary(
                        itemSeq = "196000011",
                        name = "페니라민정(클로르페니라민말레산염)",
                        ingredientCode = "D000123",
                        ingredientName = "클로르페니라민말레산염",
                        efficacyGroup = "항히스타민제",
                        oneLineEfficacy = "서버 문구",
                        pillImageUrl = "https://example.com/peniramin.png",
                    ),
                )
            }
        }

        HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = catalog,
        )
        advanceUntilIdle()

        val updated = medRepo.getActiveMedications().single()
        assertEquals("항히스타민제", updated.drug.efficacyGroup)
        assertEquals("약봉투 복약안내", updated.drug.oneLineEfficacy)
        assertEquals("https://example.com/peniramin.png", updated.drug.pillImageUrl)
        assertEquals(listOf(listOf("페니라민정")), requestedNames)
    }

    @Test
    fun legacyBroadEfficacyMedicationStillCleansesLocallyWhenRefreshFails() = runTest(dispatcher) {
        val med = ActiveMedication(
            id = "med-legacy-offline",
            prescriptionId = "rx-legacy-offline",
            drug = DrugSummary(
                itemSeq = "196000011",
                name = "페니라민정",
                ingredientCode = "D000123",
                ingredientName = "클로르페니라민말레산염",
                efficacyGroup = "호흡기관용약",
                oneLineEfficacy = "졸음 주의",
            ),
            remainingDoses = 3,
            totalDoses = 3,
            dailyCount = 3,
            nextAlarmEpochMinute = 12 * 60L + 30L,
        )
        val medRepo = FakeMedicationRepository()
        medRepo.registerPrescriptionSchedule(listOf(med), listOf(12 * 60L + 30L))
        val failingCatalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = emptyList()
            override suspend fun getContraindicationPairs(): Set<Pair<String, String>> = emptySet()
            override suspend fun refreshRemoteDrugs(names: List<String>): List<DrugSummary> {
                throw IllegalStateException("offline")
            }
        }

        HomeViewModel(
            medicationRepository = medRepo,
            alarmScheduler = FakeAlarmScheduler(),
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = failingCatalog,
        )
        advanceUntilIdle()

        val updated = medRepo.getActiveMedications().single()
        assertEquals("", updated.drug.efficacyGroup)
        assertEquals("졸음 주의", updated.drug.oneLineEfficacy)
    }
}
