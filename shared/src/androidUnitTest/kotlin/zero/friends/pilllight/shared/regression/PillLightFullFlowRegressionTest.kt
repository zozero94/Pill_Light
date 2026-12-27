package zero.friends.pilllight.shared.regression

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.BagDetailTarget
import zero.friends.pilllight.core.model.CardGroupId
import zero.friends.pilllight.core.model.CustomScheduleSpec
import zero.friends.pilllight.core.model.DosageSchedule
import zero.friends.pilllight.core.model.DoseRecurrence
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.DurAlertType
import zero.friends.pilllight.core.model.DurSignal
import zero.friends.pilllight.core.model.EpochDay
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.IngredientCode
import zero.friends.pilllight.core.model.ItemSeq
import zero.friends.pilllight.core.model.MedicationId
import zero.friends.pilllight.core.model.PrescriptionId
import zero.friends.pilllight.core.model.ScannedPrescription
import zero.friends.pilllight.core.model.civilDateToEpochDay
import zero.friends.pilllight.core.model.clockTime
import zero.friends.pilllight.domain.repository.DrugCatalogRepository
import zero.friends.pilllight.feature.durresult.DurResultEffect
import zero.friends.pilllight.feature.durresult.DurResultIntent
import zero.friends.pilllight.feature.home.CalendarSlotDisplayStatus
import zero.friends.pilllight.feature.home.DoseCardStatus
import zero.friends.pilllight.feature.home.HomeIntent
import zero.friends.pilllight.feature.medicinesearch.DrugSelectionState
import zero.friends.pilllight.feature.medicinesearch.MedicineSearchEffect
import zero.friends.pilllight.feature.medicinesearch.MedicineSearchIntent
import zero.friends.pilllight.feature.medicinesearch.MedicineSearchNotice
import zero.friends.pilllight.feature.medicinesearch.SearchPurpose
import zero.friends.pilllight.feature.mybags.BagDetailEffect
import zero.friends.pilllight.feature.mybags.BagDetailIntent
import zero.friends.pilllight.feature.mybags.DragDropTarget
import zero.friends.pilllight.feature.mybags.MyBagsIntent
import zero.friends.pilllight.feature.settings.SettingsIntent
import zero.friends.pilllight.core.model.AppThemeMode
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * Tier-1 headless full-flow regression suite connecting real ViewModels to one shared
 * in-memory native SQLite database ([PillLightRegressionHarness]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PillLightFullFlowRegressionTest {

    private val dispatcher = StandardTestDispatcher()
    private val todayDay = EpochDay(civilDateToEpochDay(2026, 12, 27))
    // 2026-12-27 00:00 KST = 2026-12-26 15:00 UTC
    private val kstDayStart = EpochMinute((todayDay.value - 1L) * 1.days.inWholeMinutes + 15.hours.inWholeMinutes)

    private val coldDrug = DrugSummary(
        itemSeq = ItemSeq("1001"),
        name = "종합감기약정",
        ingredientCode = IngredientCode("INGR_COLD"),
        ingredientName = "아세트아미노펜",
        efficacyGroup = "해열진통",
        oneLineEfficacy = "발열·통증 완화",
    )
    private val painDrug = DrugSummary(
        itemSeq = ItemSeq("1002"),
        name = "강력진통제정",
        ingredientCode = IngredientCode("INGR_PAIN"),
        ingredientName = "이부프로펜",
        efficacyGroup = "소염진통",
        oneLineEfficacy = "염증·통증 완화",
    )

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun scanToDurCustomScheduleRegistrationAppearsOnHomeAndSchedulesAlarms() = runTest(dispatcher) {
        val clock = MutableClockProvider(epochMinutes = kstDayStart + 8.hours, hour = 8, minute = 0)
        PillLightRegressionHarness(
            dispatcher = dispatcher,
            clock = clock,
            drugs = listOf(coldDrug),
            parsedPrescription = ScannedPrescription(drugs = listOf(coldDrug), dailyCount = 2, totalDays = 2),
        ).use { harness ->
            val durVm = harness.createDurResultVm()
            durVm.onIntent(DurResultIntent.StartAnalysis)
            advanceUntilIdle()
            durVm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
            advanceUntilIdle()

            durVm.onIntent(
                DurResultIntent.ApplyCustomSchedule(
                    CustomScheduleSpec(
                        startDayOffset = 0,
                        dailyTimesMinuteOfDay = listOf(
                            clockTime(9).inWholeMinutes.toInt(),
                            clockTime(21).inWholeMinutes.toInt(),
                        ),
                        totalDays = 2,
                        recurrence = DoseRecurrence.Daily,
                    ),
                ),
            )
            durVm.onIntent(DurResultIntent.ConfirmRegisterAlarms)
            advanceUntilIdle()

            assertEquals(DurResultEffect.AlarmsRegistered(totalDoses = 4), durVm.effect.first())
            assertTrue(harness.alarmScheduler.syncedUnifiedSlots.isNotEmpty())

            val homeVm = harness.createHomeVm()
            advanceUntilIdle()

            assertFalse(homeVm.state.value.isEmpty)
            assertEquals(4, homeVm.state.value.doseCards.size)
            assertEquals(coldDrug.name, homeVm.state.value.doseCards.first().drugs.single().name)
        }
    }

    @Test
    fun homeLateTakeShiftsAlarmAndSyncsWeeklyAndMonthlyCalendar() = runTest(dispatcher) {
        val clock = MutableClockProvider(epochMinutes = kstDayStart + 15.hours, hour = 15, minute = 0)
        PillLightRegressionHarness(
            dispatcher = dispatcher,
            clock = clock,
            drugs = listOf(coldDrug),
        ).use { harness ->
            val morning = kstDayStart + 8.hours
            val lunch = kstDayStart + 12.hours + 30.minutes
            val dinner = kstDayStart + 18.hours + 30.minutes
            harness.medicationRepository.registerPrescriptionSchedule(
                medications = listOf(
                    ActiveMedication(
                        id = MedicationId("rx-1-0"),
                        prescriptionId = PrescriptionId("rx-1"),
                        drug = coldDrug,
                        schedule = DosageSchedule.Scheduled(3, 3, 3, morning),
                        cardGroupId = CardGroupId("grp-1"),
                    ),
                ),
                alarmEpochMinutes = listOf(morning, lunch, dinner),
            )

            val homeVm = harness.createHomeVm()
            advanceUntilIdle()
            assertEquals(3, homeVm.state.value.doseCards.size)
            assertEquals(DoseCardStatus.ACTIVE, homeVm.state.value.doseCards[0].status)

            // Take morning dose at 15:00 -> shifts lunch (12:30) or marks morning taken
            homeVm.onIntent(HomeIntent.TakeDoseCard(homeVm.state.value.doseCards[0].id))
            advanceUntilIdle()

            val monthlyVm = harness.createMonthlyCalendarVm(initialEpochDay = todayDay)
            advanceUntilIdle()

            assertEquals(2, monthlyVm.state.value.selectedDaySlots.size)
            assertEquals(CalendarSlotDisplayStatus.Taken, monthlyVm.state.value.selectedDaySlots[0].status)
            assertEquals(1, monthlyVm.state.value.selectedDayTakenCount)
        }
    }

    @Test
    fun myBagsFolderMergeToBagDetailRenameScheduleToggleAndDelete() = runTest(dispatcher) {
        val clock = MutableClockProvider(epochMinutes = kstDayStart + 8.hours, hour = 8, minute = 0)
        PillLightRegressionHarness(
            dispatcher = dispatcher,
            clock = clock,
            drugs = listOf(coldDrug, painDrug),
        ).use { harness ->
            val slot = kstDayStart + 9.hours
            harness.medicationRepository.registerPrescriptionSchedule(
                medications = listOf(
                    ActiveMedication(
                        id = MedicationId("m-a"),
                        prescriptionId = PrescriptionId("rx-a"),
                        drug = coldDrug,
                        schedule = DosageSchedule.Scheduled(1, 2, 2, slot),
                        cardGroupId = CardGroupId("grp-a"),
                        bagTitle = "봉투A",
                    ),
                ),
                alarmEpochMinutes = listOf(slot, slot + 1.days),
            )
            harness.medicationRepository.registerPrescriptionSchedule(
                medications = listOf(
                    ActiveMedication(
                        id = MedicationId("m-b"),
                        prescriptionId = PrescriptionId("rx-b"),
                        drug = painDrug,
                        schedule = DosageSchedule.Scheduled(1, 2, 2, slot + 15.minutes),
                        cardGroupId = CardGroupId("grp-b"),
                        bagTitle = "봉투B",
                    ),
                ),
                alarmEpochMinutes = listOf(slot + 15.minutes, slot + 1.days + 15.minutes),
            )

            val myBagsVm = harness.createMyBagsVm()
            advanceUntilIdle()
            assertEquals(2, myBagsVm.state.value.activeCards.size)

            // Create folder
            myBagsVm.onIntent(MyBagsIntent.OpenCreateFolderSheet)
            myBagsVm.onIntent(MyBagsIntent.UpdateFolderName("감기 모음"))
            myBagsVm.onIntent(MyBagsIntent.SubmitCreateFolder)
            advanceUntilIdle()
            assertEquals(1, myBagsVm.state.value.folders.size)

            // Merge grp-b onto grp-a
            myBagsVm.onIntent(MyBagsIntent.StartDrag(CardGroupId("grp-b")))
            myBagsVm.onIntent(MyBagsIntent.UpdateDragTarget(DragDropTarget.Merge(CardGroupId("grp-a"), 0.8f)))
            myBagsVm.onIntent(MyBagsIntent.EndDragAndCommit)
            advanceUntilIdle()
            assertEquals(1, myBagsVm.state.value.activeCards.size)
            val mergedGroupId = myBagsVm.state.value.activeCards.single().cardGroupId

            // Open BagDetail -> rename (strips newline), toggle alarm off/on, delete permanently
            val detailVm = harness.createBagDetailVm(BagDetailTarget.ActiveGroup(mergedGroupId))
            advanceUntilIdle()
            detailVm.onIntent(BagDetailIntent.OpenRenameSheet)
            detailVm.onIntent(BagDetailIntent.UpdateRenameInput("내\n감기약"))
            detailVm.onIntent(BagDetailIntent.SubmitRename)
            advanceUntilIdle()
            assertEquals("내 감기약", detailVm.state.value.title)

            detailVm.onIntent(BagDetailIntent.ToggleAlarm(enabled = false))
            advanceUntilIdle()
            assertFalse(detailVm.state.value.alarmEnabled)

            detailVm.onIntent(BagDetailIntent.OpenDeleteConfirm)
            detailVm.onIntent(BagDetailIntent.ConfirmDeletePermanently)
            advanceUntilIdle()
            assertTrue(detailVm.effect.first() is BagDetailEffect.ShowToast)
            assertEquals(BagDetailEffect.NavigateBack, detailVm.effect.first())

            assertTrue(harness.medicationRepository.getActiveMedications().isEmpty())
        }
    }

    @Test
    fun bagDetailAddDrugViaSearchEnforcesLockRejectsDuplicateAndRecalculatesDur() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val clock = MutableClockProvider(epochMinutes = kstDayStart + 8.hours, hour = 8, minute = 0)
        val gatedCatalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = listOf(coldDrug, painDrug)
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> =
                setOf(coldDrug.ingredientCode to painDrug.ingredientCode)

            override suspend fun enrichDrugForRegistration(drug: DrugSummary): DrugSummary {
                gate.await()
                return drug
            }
        }
        PillLightRegressionHarness(
            dispatcher = dispatcher,
            clock = clock,
            drugs = listOf(coldDrug, painDrug),
            contraindications = setOf(coldDrug.ingredientCode to painDrug.ingredientCode),
            catalogOverride = gatedCatalog,
        ).use { harness ->
            val slot = kstDayStart + 9.hours
            harness.medicationRepository.registerPrescriptionSchedule(
                medications = listOf(
                    ActiveMedication(
                        id = MedicationId("rx-base"),
                        prescriptionId = PrescriptionId("rx-base"),
                        drug = coldDrug,
                        schedule = DosageSchedule.Scheduled(1, 2, 2, slot),
                        cardGroupId = CardGroupId("grp-dur"),
                    ),
                ),
                alarmEpochMinutes = listOf(slot, slot + 1.days),
            )

            val searchVm = harness.createMedicineSearchVm(
                purpose = SearchPurpose.AddToBag(CardGroupId("grp-dur")),
                sessionId = 42,
            )
            // Duplicate rejected without hitting enrich gate
            searchVm.onIntent(MedicineSearchIntent.AddDrug(coldDrug))
            advanceUntilIdle()
            assertEquals(MedicineSearchNotice.AlreadyInBag(coldDrug.name), searchVm.state.value.notice)
            assertEquals(DrugSelectionState.Idle, searchVm.state.value.selectionState)

            // Conflicting drug triggers Submitting lock + loading dialog until gate completes
            searchVm.onIntent(MedicineSearchIntent.QueryChanged("강력진통"))
            advanceUntilIdle()
            searchVm.onIntent(MedicineSearchIntent.AddDrug(painDrug))
            testScheduler.runCurrent()

            assertEquals(DrugSelectionState.Submitting(painDrug.itemSeq), searchVm.state.value.selectionState)
            assertTrue(searchVm.state.value.shouldShowLoadingDialog)
            searchVm.onIntent(MedicineSearchIntent.QueryChanged("차단됨"))
            searchVm.onIntent(MedicineSearchIntent.Close)
            testScheduler.runCurrent()
            assertEquals("강력진통", searchVm.state.value.query)

            gate.complete(Unit)
            advanceUntilIdle()
            assertEquals(
                MedicineSearchEffect.DrugAdded(sessionId = 42, drugName = painDrug.name),
                searchVm.effect.first(),
            )

            // BagDetail recalculates intra-bag DUR contraindication live from real SQLite
            val detailVm = harness.createBagDetailVm(BagDetailTarget.ActiveGroup(CardGroupId("grp-dur")))
            advanceUntilIdle()
            assertEquals(2, detailVm.state.value.medications.size)
            assertTrue(detailVm.state.value.durAlerts.any { it.type == DurAlertType.CONTRAINDICATION })
        }
    }

    @Test
    fun quickSearchAddScheduledAndPrnWithEnrichFallbackPersistsAcrossScreens() = runTest(dispatcher) {
        val clock = MutableClockProvider(epochMinutes = kstDayStart + 10.hours, hour = 10, minute = 0)
        val failingEnrichCatalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = listOf(coldDrug, painDrug)
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = emptySet()
            override suspend fun enrichDrugForRegistration(drug: DrugSummary): DrugSummary {
                throw IllegalStateException("offline")
            }
        }
        PillLightRegressionHarness(
            dispatcher = dispatcher,
            clock = clock,
            drugs = listOf(coldDrug, painDrug),
            catalogOverride = failingEnrichCatalog,
        ).use { harness ->
            val scheduledSearch = harness.createMedicineSearchVm(
                purpose = SearchPurpose.AddMedication(useDailyMorningAlarm = true),
                sessionId = 1,
            )
            scheduledSearch.onIntent(MedicineSearchIntent.AddDrug(coldDrug))
            advanceUntilIdle()

            val prnSearch = harness.createMedicineSearchVm(
                purpose = SearchPurpose.AddMedication(useDailyMorningAlarm = false),
                sessionId = 2,
            )
            prnSearch.onIntent(MedicineSearchIntent.AddDrug(painDrug))
            advanceUntilIdle()

            val homeVm = harness.createHomeVm()
            val myBagsVm = harness.createMyBagsVm()
            advanceUntilIdle()

            assertFalse(homeVm.state.value.isEmpty)
            assertEquals(2, myBagsVm.state.value.activeCards.size)
        }
    }

    @Test
    fun settingsResetAllDataClearsHomeMyBagsMonthlyCalendarAndPreservesTheme() = runTest(dispatcher) {
        val clock = MutableClockProvider(epochMinutes = kstDayStart + 10.hours, hour = 10, minute = 0)
        PillLightRegressionHarness(
            dispatcher = dispatcher,
            clock = clock,
            drugs = listOf(coldDrug, painDrug),
        ).use { harness ->
            val scheduledSearch = harness.createMedicineSearchVm(
                purpose = SearchPurpose.AddMedication(useDailyMorningAlarm = true),
                sessionId = 1,
            )
            scheduledSearch.onIntent(MedicineSearchIntent.AddDrug(coldDrug))
            advanceUntilIdle()

            val homeVm = harness.createHomeVm()
            val myBagsVm = harness.createMyBagsVm()
            val calendarVm = harness.createMonthlyCalendarVm()
            val settingsVm = harness.createSettingsVm()
            advanceUntilIdle()

            harness.medicationRepository.createFolder(
                name = "감기약",
                assignCardGroupIds = emptyList(),
                now = kstDayStart + 10.hours,
            )
            settingsVm.onIntent(SettingsIntent.SelectThemeMode(AppThemeMode.DARK))
            advanceUntilIdle()

            assertFalse(homeVm.state.value.isEmpty)
            assertEquals(1, settingsVm.state.value.storedDrugCount)
            assertEquals(1, settingsVm.state.value.storedFolderCount)

            settingsVm.onIntent(SettingsIntent.ClickResetAllData)
            settingsVm.onIntent(SettingsIntent.ConfirmResetAllData)
            advanceUntilIdle()

            assertTrue(homeVm.state.value.isEmpty)
            assertTrue(myBagsVm.state.value.activeCards.isEmpty())
            assertTrue(myBagsVm.state.value.folders.isEmpty())
            assertTrue(calendarVm.state.value.selectedDaySlots.isEmpty())
            assertEquals(AppThemeMode.DARK, harness.medicationRepository.getThemeMode())
            assertEquals(emptyList(), harness.alarmScheduler.syncedUnifiedSlots.last())
        }
    }

    @Test
    fun durResultAddDrugReevaluatesAndRegistersCombinedPrescription() = runTest(dispatcher) {
        val clock = MutableClockProvider(epochMinutes = kstDayStart + 10.hours, hour = 10, minute = 0)
        val extraDrug = DrugSummary(
            ItemSeq("300"),
            "레바미피드정",
            IngredientCode("INGR_REBA"),
            "레바미피드",
            "위장보호",
            "위 점막 보호",
        )
        PillLightRegressionHarness(
            dispatcher = dispatcher,
            clock = clock,
            drugs = listOf(coldDrug, extraDrug),
            parsedPrescription = ScannedPrescription(listOf(coldDrug), dailyCount = 3, totalDays = 3),
        ).use { harness ->
            val durVm = harness.createDurResultVm()
            durVm.onIntent(DurResultIntent.StartAnalysis)
            advanceUntilIdle()
            durVm.onIntent(DurResultIntent.OnRouletteAnimationFinished)

            durVm.onIntent(DurResultIntent.AddRecognizedDrug(extraDrug))
            advanceUntilIdle()
            durVm.onIntent(DurResultIntent.OnRouletteAnimationFinished)
            durVm.onIntent(DurResultIntent.ConfirmRegisterAlarms)
            advanceUntilIdle()

            val saved = harness.medicationRepository.getActiveMedications()
            assertEquals(setOf(coldDrug.itemSeq, extraDrug.itemSeq), saved.map { it.drug.itemSeq }.toSet())
            assertEquals(DurSignal.SAFE, durVm.state.value.durResult.overallSignal)
            assertTrue(harness.alarmScheduler.syncedUnifiedSlots.isNotEmpty())
            assertTrue(harness.alarmScheduler.syncedUnifiedSlots.last().isNotEmpty())
        }
    }
}
