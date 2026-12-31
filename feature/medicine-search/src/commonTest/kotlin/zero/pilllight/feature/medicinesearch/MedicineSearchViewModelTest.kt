package zero.pilllight.feature.medicinesearch

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import zero.pilllight.core.designsystem.YakLoadingDialogState
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.AddDrugToBagOutcome
import zero.pilllight.core.model.BagDrugRef
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.DosageSchedule
import zero.pilllight.core.model.DrugOrigin
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.FolderId
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.testing.FakeAlarmScheduler
import zero.pilllight.core.testing.FakeClockProvider
import zero.pilllight.core.testing.FakeDrugCatalogRepository
import zero.pilllight.core.testing.FakeMedicationRepository
import zero.pilllight.domain.repository.DrugCatalogRepository
import zero.pilllight.domain.repository.MedicationRepository
import zero.pilllight.domain.usecase.SearchDrugsByChoseongUseCase
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MedicineSearchViewModelTest {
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
    fun addDrugRegistersDailyMorningAlarmWhenAlarmEnabled() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val alarmScheduler = FakeAlarmScheduler()
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(FakeDrugCatalogRepository()),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(12 * 60L), hour = 12, minute = 0),
            alarmScheduler = alarmScheduler,
        )
        advanceUntilIdle()

        val vitamin = DrugSummary(ItemSeq("v1"), "비타민D", IngredientCode("INGR_VITD"), "비타민D", "영양제", "뼈 건강")
        vm.onIntent(MedicineSearchIntent.AddDrug(vitamin))
        advanceUntilIdle()

        val saved = medRepo.getActiveMedications().single()
        assertTrue(saved.isScheduled)
        assertEquals(30, saved.scheduledOrNull?.totalDoses)
        assertEquals("매일 아침 영양제", saved.bagTitle)
        assertEquals(1, alarmScheduler.syncedUnifiedSlots.size)
        assertEquals(30, alarmScheduler.syncedUnifiedSlots.single().size)
        assertEquals(EpochMinute(32 * 60L), alarmScheduler.syncedUnifiedSlots.single().first())
        assertEquals(MedicineSearchEffect.DrugAdded(sessionId = 0, drugName = "비타민D", scheduledAlarm = true), vm.effect.first())
    }

    @Test
    fun addDrugAssignsTargetFolderFromConstructorPurpose() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(FakeDrugCatalogRepository()),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(12 * 60L), hour = 12, minute = 0),
            alarmScheduler = FakeAlarmScheduler(),
            purpose = SearchPurpose.AddMedication(targetFolderId = FolderId("folder-vit")),
        )
        advanceUntilIdle()

        val vitaminC = DrugSummary(ItemSeq("HTFS_100"), "고려은단 비타민C 1000", IngredientCode("HTFS_100"), "고려은단", "영양제", "항산화")
        vm.onIntent(MedicineSearchIntent.AddDrug(vitaminC))
        advanceUntilIdle()

        val saved = medRepo.getActiveMedications().single()
        assertEquals(FolderId("folder-vit"), saved.folderId)
        assertEquals(MedicineSearchEffect.DrugAdded(sessionId = 0, drugName = "고려은단 비타민C 1000", scheduledAlarm = true), vm.effect.first())
    }

    @Test
    fun rapidTypingDebounces400MsBeforeCallingRemoteSearch() = runTest(dispatcher) {
        val recordedQueries = mutableListOf<String>()
        val catalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = emptyList()
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = emptySet()
            override suspend fun searchRemoteDrugs(query: String): List<DrugSummary> {
                recordedQueries += query
                return listOf(DrugSummary(ItemSeq("HTFS_1"), "비타민C", IngredientCode("HTFS_1"), "비타민C", "영양제", "항산화"))
            }
        }
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(catalog),
            medicationRepository = FakeMedicationRepository(),
            clockProvider = FakeClockProvider(),
        )
        runCurrent()

        vm.onIntent(MedicineSearchIntent.QueryChanged("비타"))
        advanceTimeBy(200)
        runCurrent()
        assertTrue(recordedQueries.isEmpty())

        vm.onIntent(MedicineSearchIntent.QueryChanged("비타민C"))
        advanceTimeBy(399)
        runCurrent()
        assertTrue(recordedQueries.isEmpty())

        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("비타민C"), recordedQueries)
    }

    @Test
    fun emptyAndSingleCharQueriesShowEmptyResultsWithoutSearching() = runTest(dispatcher) {
        val recordedQueries = mutableListOf<String>()
        val seeded = listOf(
            DrugSummary(ItemSeq("202100001"), "타이레놀정 500mg", IngredientCode("INGR_ACET"), "아세트아미노펜", "해열진통", "해열"),
        )
        val catalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = seeded
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = emptySet()
            override suspend fun searchRemoteDrugs(query: String): List<DrugSummary> {
                recordedQueries += query
                return emptyList()
            }
        }
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(catalog),
            medicationRepository = FakeMedicationRepository(),
            clockProvider = FakeClockProvider(),
        )
        advanceUntilIdle()

        assertEquals(MedicineSearchContentState.EmptyQuery, vm.state.value.contentState)
        assertTrue(recordedQueries.isEmpty())

        vm.onIntent(MedicineSearchIntent.QueryChanged("타"))
        advanceUntilIdle()
        assertEquals(MedicineSearchContentState.QueryTooShort, vm.state.value.contentState)
        assertTrue(recordedQueries.isEmpty())
    }

    @Test
    fun twoCharQueryReturnsMixedMedicineAndSupplementResults() = runTest(dispatcher) {
        val mixed = listOf(
            DrugSummary(ItemSeq("202199999"), "비타펜정 500mg", IngredientCode("MFDS_202199999"), "아세트아미노펜", "", "해열진통제"),
            DrugSummary(ItemSeq("HTFS_100"), "고려은단 비타민C", IngredientCode("HTFS_100"), "고려은단", "영양제", "항산화"),
            DrugSummary(ItemSeq("v1"), "비타민D", IngredientCode("INGR_VITD"), "비타민D", "영양제", "뼈 건강"),
        )
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(FakeDrugCatalogRepository(drugs = mixed)),
            medicationRepository = FakeMedicationRepository(),
            clockProvider = FakeClockProvider(),
        )
        advanceUntilIdle()

        assertEquals(MedicineSearchContentState.EmptyQuery, vm.state.value.contentState)

        vm.onIntent(MedicineSearchIntent.QueryChanged("비타"))
        advanceUntilIdle()

        val results = vm.state.value.contentState as MedicineSearchContentState.Results
        assertEquals(listOf(ItemSeq("v1"), ItemSeq("202199999"), ItemSeq("HTFS_100")), results.items.map { it.itemSeq })
    }

    @Test
    fun addDrugEnrichesUnverifiedSearchResultBeforeSavingAndBlocksRepeatedTaps() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        var enrichCalls = 0
        val catalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = emptyList()
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = emptySet()
            override suspend fun enrichDrugForRegistration(drug: DrugSummary): DrugSummary {
                enrichCalls += 1
                return drug.copy(
                    ingredientCode = IngredientCode("D000123"),
                    ingredientName = "아세트아미노펜",
                    efficacyGroup = "해열진통제",
                    pillImageUrl = "https://example.com/tylenol.png",
                )
            }
        }
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(catalog),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = catalog,
        )
        vm.onIntent(MedicineSearchIntent.QueryChanged("타이레놀"))
        advanceUntilIdle()

        val stub = DrugSummary(
            itemSeq = ItemSeq("202100001"),
            name = "타이레놀정 500mg",
            ingredientCode = IngredientCode("MFDS_202100001"),
            ingredientName = "타이레놀정",
            efficacyGroup = "",
            oneLineEfficacy = "해열진통제",
        )
        vm.onIntent(MedicineSearchIntent.AddDrug(stub))
        advanceUntilIdle()

        assertEquals(1, enrichCalls)
        val saved = medRepo.getActiveMedications().single()
        assertEquals(IngredientCode("D000123"), saved.drug.ingredientCode)
        assertEquals("해열진통제", saved.drug.efficacyGroup)
        assertEquals("https://example.com/tylenol.png", saved.drug.pillImageUrl)

        val expectedCompleted = DrugSelectionState.Completed(
            itemSeq = stub.itemSeq,
            result = DrugSelectionResult.Added(stub.name, scheduledAlarm = true),
        )
        assertEquals(expectedCompleted, vm.state.value.selectionState)
        assertTrue(vm.state.value.toLoadingDialogState() is YakLoadingDialogState.Visible)

        // Dispatching AddDrug or QueryChanged while Completed must be ignored
        vm.onIntent(MedicineSearchIntent.AddDrug(stub))
        vm.onIntent(MedicineSearchIntent.QueryChanged("다른약"))
        advanceUntilIdle()
        assertEquals(1, enrichCalls)
        assertEquals(1, medRepo.getActiveMedications().size)
        assertEquals("타이레놀", vm.state.value.query)
        assertEquals(MedicineSearchEffect.DrugAdded(sessionId = 0, drugName = stub.name, scheduledAlarm = true), vm.effect.first())

        vm.onIntent(MedicineSearchIntent.Close)
        assertEquals(DrugSelectionState.Idle, vm.state.value.selectionState)
        assertEquals(YakLoadingDialogState.Hidden, vm.state.value.toLoadingDialogState())
    }

    @Test
    fun replaceModeFromConstructorPurposeEmitsSelectedDrugWithoutSaving() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val enrichedDrug = DrugSummary(
            itemSeq = ItemSeq("200704314"),
            name = "펠루비정(펠루비프로펜)",
            ingredientCode = IngredientCode("D000999"),
            ingredientName = "펠루비프로펜",
            efficacyGroup = "소염진통제",
            oneLineEfficacy = "소염·진통",
        )
        val catalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = emptyList()
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = emptySet()
            override suspend fun enrichDrugForRegistration(drug: DrugSummary): DrugSummary = enrichedDrug
        }
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(catalog),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = catalog,
            purpose = SearchPurpose.ReplaceScannedDrug(
                targetItemSeq = ItemSeq("ocr_keltu"),
                initialQuery = "펠루비",
            ),
        )
        advanceUntilIdle()

        assertTrue(vm.state.value.purpose is SearchPurpose.ReplaceScannedDrug)
        assertEquals("펠루비", vm.state.value.query)

        val stub = DrugSummary(ItemSeq("200704314"), "펠루비정", IngredientCode("MFDS_200704314"), "펠루비정", "", "소염제")
        vm.onIntent(MedicineSearchIntent.AddDrug(stub))
        advanceUntilIdle()

        assertTrue(medRepo.getActiveMedications().isEmpty())
        assertEquals(
            DrugSelectionState.Completed(
                itemSeq = stub.itemSeq,
                result = DrugSelectionResult.Replaced(ItemSeq("ocr_keltu"), enrichedDrug),
            ),
            vm.state.value.selectionState,
        )
        assertEquals(
            MedicineSearchEffect.DrugSelectedForReplace(
                sessionId = 0,
                targetItemSeq = ItemSeq("ocr_keltu"),
                drug = enrichedDrug,
            ),
            vm.effect.first(),
        )
    }

    @Test
    fun resetSessionClearsStateOnlyOnNewSessionIdAndPrnPurposeSavesAsNeeded() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val tylenol = DrugSummary(ItemSeq("202100001"), "타이레놀정", IngredientCode("INGR_ACET"), "아세트아미노펜", "해열진통", "해열")
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(FakeDrugCatalogRepository(drugs = listOf(tylenol))),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(),
            purpose = SearchPurpose.AddMedication(targetFolderId = null, useDailyMorningAlarm = false),
        )
        advanceUntilIdle()

        vm.onIntent(MedicineSearchIntent.QueryChanged("타이레놀"))
        advanceUntilIdle()
        assertEquals(listOf(tylenol.itemSeq), vm.state.value.contentState.currentItems.map { it.itemSeq })
        // Same sessionId preserves query and results (configuration change safety)
        vm.onIntent(MedicineSearchIntent.ResetSession(sessionId = 0, purpose = SearchPurpose.AddMedication()))
        assertEquals("타이레놀", vm.state.value.query)
        assertEquals(listOf(tylenol.itemSeq), vm.state.value.contentState.currentItems.map { it.itemSeq })

        // New sessionId resets query and results and switches purpose
        vm.onIntent(
            MedicineSearchIntent.ResetSession(
                sessionId = 2,
                purpose = SearchPurpose.AddMedication(
                    targetFolderId = FolderId("f-prn"),
                    useDailyMorningAlarm = false,
                ),
            ),
        )
        assertEquals("", vm.state.value.query)
        assertEquals(MedicineSearchContentState.EmptyQuery, vm.state.value.contentState)
        assertEquals(2, vm.state.value.sessionId)

        vm.onIntent(MedicineSearchIntent.AddDrug(tylenol))
        advanceUntilIdle()

        val saved = medRepo.getActiveMedications().single()
        assertEquals(DosageSchedule.AsNeeded, saved.schedule)
        assertEquals(FolderId("f-prn"), saved.folderId)
        val completed = vm.state.value.selectionState as DrugSelectionState.Completed
        val addedResult = completed.result as DrugSelectionResult.Added
        assertFalse(addedResult.scheduledAlarm)

        vm.onIntent(
            MedicineSearchIntent.ResetSession(
                sessionId = 3,
                purpose = SearchPurpose.ReplaceScannedDrug(
                    targetItemSeq = ItemSeq("ocr_1"),
                    initialQuery = "펠루비",
                ),
            ),
        )
        assertEquals(3, vm.state.value.sessionId)
        assertEquals("펠루비", vm.state.value.query)
        assertTrue(vm.state.value.isReplaceMode)
        assertEquals(MedicineSearchEffect.DrugAdded(sessionId = 2, drugName = "타이레놀정"), vm.effect.first())
    }

    @Test
    fun addToBagChecksLocalDuplicatesWithoutFlashingDialogAndHandlesPostEnrichOutcomes() = runTest(dispatcher) {
        val baseDrug = DrugSummary(ItemSeq("1"), "감기약", IngredientCode("C1"), "성분1", "감기", "완화")
        val addedDrug = DrugSummary(ItemSeq("2"), "위장약", IngredientCode("C2"), "레바미피드", "위장보호", "위 보호")
        var enrichCalls = 0
        var shouldFailEnrich = false
        val countingCatalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs() = listOf(baseDrug, addedDrug)
            override suspend fun getContraindicationPairs() = emptySet<Pair<IngredientCode, IngredientCode>>()
            override suspend fun enrichDrugForRegistration(drug: DrugSummary): DrugSummary {
                enrichCalls += 1
                if (shouldFailEnrich) throw IllegalStateException("network down")
                return drug.copy(oneLineEfficacy = "강화된 효능")
            }
        }
        val medRepo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("rx-1"),
                    prescriptionId = PrescriptionId("rx-1"),
                    drug = baseDrug,
                    schedule = DosageSchedule.Scheduled(3, 6, 9, EpochMinute(1000L)),
                    cardGroupId = CardGroupId("grp-1"),
                ),
            ),
        )
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(countingCatalog),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = countingCatalog,
            purpose = SearchPurpose.AddToBag(cardGroupId = CardGroupId("grp-1")),
            initialSessionId = 9,
        )
        advanceUntilIdle()

        // Local duplicate check enters CheckingLocal (no loading dialog) and returns to Idle
        vm.onIntent(MedicineSearchIntent.AddDrug(baseDrug))
        testScheduler.runCurrent()
        assertFalse(vm.state.value.shouldShowLoadingDialog)
        advanceUntilIdle()
        assertEquals(0, enrichCalls)
        assertEquals(MedicineSearchNotice.AlreadyInBag(baseDrug.name), vm.state.value.notice)
        assertEquals(DrugSelectionState.Idle, vm.state.value.selectionState)
        assertEquals(YakLoadingDialogState.Hidden, vm.state.value.toLoadingDialogState())

        // Changing query clears notice
        vm.onIntent(MedicineSearchIntent.QueryChanged("위장"))
        assertEquals(MedicineSearchNotice.None, vm.state.value.notice)

        // Enrich failure falls back to original drug and still succeeds
        shouldFailEnrich = true
        vm.onIntent(MedicineSearchIntent.AddDrug(addedDrug))
        advanceUntilIdle()
        assertEquals(1, enrichCalls)
        assertEquals(2, medRepo.getActiveMedications().size)
        assertEquals(
            DrugSelectionState.Completed(addedDrug.itemSeq, DrugSelectionResult.Added(addedDrug.name)),
            vm.state.value.selectionState,
        )
        assertEquals(
            YakLoadingDialogState.Visible(
                title = "약봉투에 담고 있어요",
                subtitle = "성분과 안전 정보를 확인하는 중",
            ),
            vm.state.value.toLoadingDialogState(),
        )

        // Post-enrich AlreadyExists & BagNotFound return selectionState to Idle with notice
        var forcedOutcome: AddDrugToBagOutcome = AddDrugToBagOutcome.AlreadyExists
        val outcomeRepo = object : MedicationRepository by medRepo {
            override suspend fun addDrugToCardGroup(cardGroupId: CardGroupId, drug: DrugSummary): AddDrugToBagOutcome =
                forcedOutcome
        }
        val thirdDrug = DrugSummary(ItemSeq("3"), "비타민C", IngredientCode("C3"), "비타민C", "영양제", "항산화")
        shouldFailEnrich = false
        val postEnrichVm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(countingCatalog),
            medicationRepository = outcomeRepo,
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = countingCatalog,
            purpose = SearchPurpose.AddToBag(cardGroupId = CardGroupId("grp-1")),
            initialSessionId = 15,
        )
        postEnrichVm.onIntent(MedicineSearchIntent.AddDrug(thirdDrug))
        advanceUntilIdle()
        assertEquals(MedicineSearchNotice.AlreadyInBag(thirdDrug.name), postEnrichVm.state.value.notice)
        assertEquals(DrugSelectionState.Idle, postEnrichVm.state.value.selectionState)

        forcedOutcome = AddDrugToBagOutcome.BagNotFound
        postEnrichVm.onIntent(MedicineSearchIntent.AddDrug(thirdDrug))
        advanceUntilIdle()
        assertEquals(MedicineSearchNotice.BagNotFound, postEnrichVm.state.value.notice)
        assertEquals(DrugSelectionState.Idle, postEnrichVm.state.value.selectionState)
    }

    @Test
    fun queryChangedNormalizesNewlinesCapsLengthAndHandlesBoundaries() = runTest(dispatcher) {
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(FakeDrugCatalogRepository()),
            medicationRepository = FakeMedicationRepository(),
            clockProvider = FakeClockProvider(),
        )
        val longInput = "가\n나\r다" + "라".repeat(60)
        vm.onIntent(MedicineSearchIntent.QueryChanged(longInput))
        assertEquals("가 나 다" + "라".repeat(35), vm.state.value.query)

        vm.onIntent(MedicineSearchIntent.QueryChanged("\n\r  "))
        assertEquals(MedicineSearchContentState.EmptyQuery, vm.state.value.contentState)

        vm.onIntent(MedicineSearchIntent.QueryChanged("가\n"))
        assertEquals(MedicineSearchContentState.QueryTooShort, vm.state.value.contentState)
    }

    @Test
    fun searchingPreservesPreviousItemsIgnoresStaleResponsesAndRecoversOnException() = runTest(dispatcher) {
        val initialDrug = DrugSummary(ItemSeq("1"), "타이레놀정", IngredientCode("C1"), "아세트아미노펜", "해열진통", "해열")
        val secondDrug = DrugSummary(ItemSeq("2"), "게보린정", IngredientCode("C2"), "이소프로필안티피린", "진통", "진통")
        val firstGate = CompletableDeferred<List<DrugSummary>>()
        val secondGate = CompletableDeferred<List<DrugSummary>>()
        var failLocal = false

        val catalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> {
                if (failLocal) error("db read failed")
                return listOf(initialDrug)
            }
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = emptySet()
            override suspend fun searchRemoteDrugs(query: String): List<DrugSummary> = when (query) {
                "타이" -> firstGate.await()
                "게보" -> secondGate.await()
                else -> emptyList()
            }
        }
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(catalog),
            medicationRepository = FakeMedicationRepository(),
            clockProvider = FakeClockProvider(),
        )
        vm.onIntent(MedicineSearchIntent.QueryChanged("타이"))
        advanceTimeBy(400)
        runCurrent()
        assertTrue(vm.state.value.contentState is MedicineSearchContentState.Searching)
        firstGate.complete(listOf(initialDrug))
        advanceUntilIdle()
        assertEquals(listOf(initialDrug), vm.state.value.contentState.currentItems)

        // Start a second search -> Searching preserves previousItems
        vm.onIntent(MedicineSearchIntent.QueryChanged("타이레"))
        val searchingWithPrev = vm.state.value.contentState as MedicineSearchContentState.Searching
        assertEquals(listOf(initialDrug), searchingWithPrev.previousItems)

        // Switching to a third query keeps previousItems and ignores stale response
        vm.onIntent(MedicineSearchIntent.QueryChanged("게보"))
        assertEquals(listOf(initialDrug), vm.state.value.contentState.currentItems)
        advanceTimeBy(400)
        runCurrent()
        secondGate.complete(listOf(secondDrug))
        advanceUntilIdle()
        assertEquals(listOf(secondDrug), vm.state.value.contentState.currentItems)

        // Clearing query resets to EmptyQuery
        vm.onIntent(MedicineSearchIntent.QueryChanged(""))
        assertEquals(MedicineSearchContentState.EmptyQuery, vm.state.value.contentState)

        // Exception in getAllDrugs recovers to NoResults instead of sticking in Searching
        failLocal = true
        vm.onIntent(MedicineSearchIntent.QueryChanged("오류검색"))
        advanceUntilIdle()
        assertEquals(MedicineSearchContentState.NoResults, vm.state.value.contentState)
    }

    @Test
    fun blocksInteractionWhileSubmittingAndIsolatesResetSessionFromInFlightAdd() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        var enrichCalls = 0
        val addedDrug = DrugSummary(ItemSeq("2"), "위장약", IngredientCode("C2"), "레바미피드", "위장보호", "위 보호")
        val medRepo = FakeMedicationRepository()
        val slowCatalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = listOf(addedDrug)
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = emptySet()
            override suspend fun enrichDrugForRegistration(drug: DrugSummary): DrugSummary {
                enrichCalls += 1
                gate.await()
                return drug
            }
        }
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(slowCatalog),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = slowCatalog,
            initialSessionId = 5,
        )
        vm.onIntent(MedicineSearchIntent.QueryChanged("위장"))
        advanceUntilIdle()

        vm.onIntent(MedicineSearchIntent.AddDrug(addedDrug))
        testScheduler.runCurrent()

        assertTrue(vm.state.value.isInteractionLocked)
        assertEquals(DrugSelectionState.Submitting(addedDrug.itemSeq), vm.state.value.selectionState)
        assertEquals(
            YakLoadingDialogState.Visible(
                title = "약 정보를 확인하고 있어요",
                subtitle = "성분과 안전 정보를 불러오는 중",
            ),
            vm.state.value.toLoadingDialogState(),
        )
        vm.onIntent(MedicineSearchIntent.AddDrug(addedDrug))
        vm.onIntent(MedicineSearchIntent.QueryChanged("다른약"))
        vm.onIntent(MedicineSearchIntent.Close)
        testScheduler.runCurrent()

        assertEquals(1, enrichCalls)
        assertEquals("위장", vm.state.value.query)
        assertEquals(DrugSelectionState.Submitting(addedDrug.itemSeq), vm.state.value.selectionState)
        assertTrue(medRepo.getActiveMedications().isEmpty())

        // Resetting to a new session while Submitting cancels old addJob and isolates state
        vm.onIntent(MedicineSearchIntent.ResetSession(sessionId = 6, purpose = SearchPurpose.AddMedication()))
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(6, vm.state.value.sessionId)
        assertEquals(DrugSelectionState.Idle, vm.state.value.selectionState)
        assertTrue(medRepo.getActiveMedications().isEmpty())
    }

    @Test
    fun replaceModeAndSaveFailedMapToSealedStates() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val targetDrug = DrugSummary(ItemSeq("1"), "타이레놀정", IngredientCode("C1"), "아세트아미노펜", "해열진통", "해열")
        val slowCatalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = emptyList()
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = emptySet()
            override suspend fun enrichDrugForRegistration(drug: DrugSummary): DrugSummary {
                gate.await()
                return drug
            }
        }
        val replaceVm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(slowCatalog),
            medicationRepository = FakeMedicationRepository(),
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = slowCatalog,
            purpose = SearchPurpose.ReplaceScannedDrug(targetItemSeq = ItemSeq("ocr_1")),
            initialSessionId = 11,
        )
        replaceVm.onIntent(MedicineSearchIntent.QueryChanged("없는약"))
        assertTrue(replaceVm.state.value.contentState is MedicineSearchContentState.Searching)
        advanceUntilIdle()
        assertEquals(MedicineSearchContentState.NoResults, replaceVm.state.value.contentState)

        replaceVm.onIntent(MedicineSearchIntent.AddDrug(targetDrug))
        testScheduler.runCurrent()
        assertEquals(
            YakLoadingDialogState.Visible(
                title = "바꿀 약 정보를 확인하고 있어요",
                subtitle = "성분과 안전 정보를 불러오는 중",
            ),
            replaceVm.state.value.toLoadingDialogState(),
        )
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(
            DrugSelectionState.Completed(
                itemSeq = targetDrug.itemSeq,
                result = DrugSelectionResult.Replaced(ItemSeq("ocr_1"), targetDrug),
            ),
            replaceVm.state.value.selectionState,
        )

        val failingRepo = object : MedicationRepository by FakeMedicationRepository() {
            override suspend fun registerPrescriptionSchedule(
                medications: List<ActiveMedication>,
                alarmEpochMinutes: List<EpochMinute>,
                mealRelation: String,
            ) = error("db write failed")
        }
        val failVm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(FakeDrugCatalogRepository()),
            medicationRepository = failingRepo,
            clockProvider = FakeClockProvider(),
            initialSessionId = 12,
        )
        failVm.onIntent(MedicineSearchIntent.AddDrug(targetDrug))
        advanceUntilIdle()
        assertEquals(MedicineSearchNotice.SaveFailed, failVm.state.value.notice)
        assertEquals(DrugSelectionState.Idle, failVm.state.value.selectionState)
        assertEquals(YakLoadingDialogState.Hidden, failVm.state.value.toLoadingDialogState())
    }

    @Test
    fun addToScannedBagBlocksDuplicateBeforeEnrichAndReturnsEnrichedDrug() = runTest(dispatcher) {
        val existingDrug = DrugSummary(ItemSeq("1"), "타이레놀정 500mg")
        val newDrug = DrugSummary(ItemSeq("2"), "레바미피드정 100mg")
        val enrichedNewDrug = newDrug.copy(oneLineEfficacy = "위 점막 보호")
        var enrichCallCount = 0
        val catalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = listOf(existingDrug, newDrug)
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = emptySet()
            override suspend fun enrichDrugForRegistration(drug: DrugSummary): DrugSummary {
                enrichCallCount += 1
                return enrichedNewDrug
            }
        }
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(catalog),
            medicationRepository = FakeMedicationRepository(),
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = catalog,
            purpose = SearchPurpose.AddToScannedBag(
                existingDrugs = listOf(BagDrugRef(ItemSeq("1"), "타이레놀정 500mg")),
            ),
            initialSessionId = 77,
        )

        vm.onIntent(MedicineSearchIntent.AddDrug(existingDrug))
        advanceUntilIdle()
        assertEquals(0, enrichCallCount)
        assertEquals(MedicineSearchNotice.AlreadyInBag(existingDrug.name), vm.state.value.notice)
        assertEquals(DrugSelectionState.Idle, vm.state.value.selectionState)

        vm.onIntent(MedicineSearchIntent.AddDrug(newDrug))
        advanceUntilIdle()
        assertEquals(1, enrichCallCount)
        assertEquals(
            DrugSelectionState.Completed(
                itemSeq = newDrug.itemSeq,
                result = DrugSelectionResult.SelectedForScannedBag(enrichedNewDrug),
            ),
            vm.state.value.selectionState,
        )
        assertEquals(
            MedicineSearchEffect.DrugSelectedForScannedBag(sessionId = 77, drug = enrichedNewDrug),
            vm.effect.first(),
        )
    }

    @Test
    fun addToScannedBagBlocksPostEnrichDuplicateAndFallsBackOnEnrichFailure() = runTest(dispatcher) {
        val rawCandidate = DrugSummary(ItemSeq("tmp_2"), "아세트아미노펜 500")
        val normalizedDuplicate = DrugSummary(ItemSeq("1"), "타이레놀정 500mg")
        val dupCatalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = listOf(rawCandidate)
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = emptySet()
            override suspend fun enrichDrugForRegistration(drug: DrugSummary): DrugSummary = normalizedDuplicate
        }
        val dupVm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(dupCatalog),
            medicationRepository = FakeMedicationRepository(),
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = dupCatalog,
            purpose = SearchPurpose.AddToScannedBag(
                existingDrugs = listOf(BagDrugRef(ItemSeq("1"), "타이레놀정 500mg")),
            ),
            initialSessionId = 88,
        )
        dupVm.onIntent(MedicineSearchIntent.AddDrug(rawCandidate))
        advanceUntilIdle()
        assertEquals(MedicineSearchNotice.AlreadyInBag(normalizedDuplicate.name), dupVm.state.value.notice)
        assertEquals(DrugSelectionState.Idle, dupVm.state.value.selectionState)

        val fallbackDrug = DrugSummary(ItemSeq("3"), "레바미피드정 100mg")
        val failingCatalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = listOf(fallbackDrug)
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = emptySet()
            override suspend fun enrichDrugForRegistration(drug: DrugSummary): DrugSummary {
                throw IllegalStateException("offline")
            }
        }
        val fallbackVm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(failingCatalog),
            medicationRepository = FakeMedicationRepository(),
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = failingCatalog,
            purpose = SearchPurpose.AddToScannedBag(existingDrugs = emptyList()),
            initialSessionId = 89,
        )
        fallbackVm.onIntent(MedicineSearchIntent.AddDrug(fallbackDrug))
        advanceUntilIdle()
        assertEquals(
            MedicineSearchEffect.DrugSelectedForScannedBag(sessionId = 89, drug = fallbackDrug),
            fallbackVm.effect.first(),
        )
    }

    @Test
    fun manualAddGuardsInvalidQueriesBlankSearchingAndLengthLimit() = runTest(dispatcher) {
        val catalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = emptyList()
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = emptySet()
            override suspend fun searchRemoteDrugs(query: String): List<DrugSummary> {
                return emptyList()
            }
        }
        val medRepo = FakeMedicationRepository()
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(catalog),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = catalog,
        )

        for (invalid in listOf("", "   ", "가", "ㅌㅇㄹㄴ", "ㅌㅇ레놀", "ㅏㅏ", "--")) {
            vm.onIntent(MedicineSearchIntent.QueryChanged(invalid))
            advanceUntilIdle()
            assertFalse(vm.state.value.canManualAdd, "Expected canManualAdd=false for '$invalid'")
            vm.onIntent(MedicineSearchIntent.AddCustomNamedDrug)
            advanceUntilIdle()
        }
        assertTrue(medRepo.getActiveMedications().isEmpty())

        // During Searching debounce, manual add is disabled
        vm.onIntent(MedicineSearchIntent.QueryChanged("비타민D"))
        runCurrent()
        assertTrue(vm.state.value.contentState is MedicineSearchContentState.Searching)
        assertFalse(vm.state.value.canManualAdd)

        // >40 chars truncated safely
        val overLimit = "가".repeat(55)
        vm.onIntent(MedicineSearchIntent.QueryChanged(overLimit))
        advanceUntilIdle()
        assertEquals(40, vm.state.value.query.length)
        assertTrue(vm.state.value.canManualAdd)
    }

    @Test
    fun manualAddMedicationSupportsDailyMorningAlarmAndPrnWithoutEnrich() = runTest(dispatcher) {
        var enrichCallCount = 0
        val catalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = emptyList()
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = emptySet()
            override suspend fun enrichDrugForRegistration(drug: DrugSummary): DrugSummary {
                enrichCallCount += 1
                return drug
            }
        }

        // PRN mode (no alarm scheduled)
        val prnRepo = FakeMedicationRepository()
        val prnScheduler = FakeAlarmScheduler()
        val prnVm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(catalog),
            medicationRepository = prnRepo,
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(12 * 60L), hour = 12, minute = 0),
            alarmScheduler = prnScheduler,
            drugCatalogRepository = catalog,
            purpose = SearchPurpose.AddMedication(targetFolderId = FolderId("f-1"), useDailyMorningAlarm = false),
            initialSessionId = 1,
        )
        prnVm.onIntent(MedicineSearchIntent.QueryChanged("  커스텀   감기약  "))
        advanceUntilIdle()
        assertTrue(prnVm.state.value.canManualAdd)
        prnVm.onIntent(MedicineSearchIntent.AddCustomNamedDrug)
        advanceUntilIdle()

        val savedPrn = prnRepo.getActiveMedications().single()
        assertEquals("커스텀 감기약", savedPrn.drug.name)
        assertEquals(DrugOrigin.ManualCustom, savedPrn.drug.origin)
        assertEquals("커스텀 감기약", savedPrn.bagTitle)
        assertEquals(FolderId("f-1"), savedPrn.folderId)
        assertTrue(prnScheduler.syncedUnifiedSlots.isEmpty())

        // Morning alarm mode (30 daily alarms scheduled)
        val alarmRepo = FakeMedicationRepository()
        val alarmScheduler = FakeAlarmScheduler()
        val alarmVm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(catalog),
            medicationRepository = alarmRepo,
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(12 * 60L), hour = 12, minute = 0),
            alarmScheduler = alarmScheduler,
            drugCatalogRepository = catalog,
            purpose = SearchPurpose.AddMedication(targetFolderId = FolderId("f-2"), useDailyMorningAlarm = true),
            initialSessionId = 2,
        )
        alarmVm.onIntent(MedicineSearchIntent.QueryChanged("해외직구 비타민D"))
        advanceUntilIdle()
        alarmVm.onIntent(MedicineSearchIntent.AddCustomNamedDrug)
        advanceUntilIdle()

        val savedAlarm = alarmRepo.getActiveMedications().single()
        assertTrue(savedAlarm.isScheduled)
        assertEquals("해외직구 비타민D", savedAlarm.bagTitle)
        assertEquals(30, savedAlarm.scheduledOrNull?.totalDoses)
        assertEquals(1, alarmScheduler.syncedUnifiedSlots.size)
        assertEquals(30, alarmScheduler.syncedUnifiedSlots.single().size)
        assertEquals(0, enrichCallCount)
    }

    @Test
    fun manualAddToBagAndScannedModesPersistAndBlockDuplicates() = runTest(dispatcher) {
        var enrichCallCount = 0
        val catalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = listOf(
                DrugSummary(ItemSeq("1"), "타이레놀정 500mg", IngredientCode("INGR_ACET"), "아세트아미노펜"),
            )
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = emptySet()
            override suspend fun enrichDrugForRegistration(drug: DrugSummary): DrugSummary {
                enrichCallCount += 1
                return drug
            }
        }
        val medRepo = FakeMedicationRepository()
        medRepo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("bag-1"),
                prescriptionId = PrescriptionId("rx-bag-1"),
                cardGroupId = CardGroupId("grp-bag-1"),
                drug = DrugSummary(ItemSeq("1"), "타이레놀정 500mg"),
                schedule = DosageSchedule.AsNeeded,
            ),
        )

        // AddToBag succeeds on Results and persists ManualCustom
        val addToBagVm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(catalog),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = catalog,
            purpose = SearchPurpose.AddToBag(cardGroupId = CardGroupId("grp-bag-1")),
            initialSessionId = 2,
        )
        addToBagVm.onIntent(MedicineSearchIntent.QueryChanged("타이레놀"))
        advanceUntilIdle()
        assertTrue(addToBagVm.state.value.contentState is MedicineSearchContentState.Results)
        addToBagVm.onIntent(MedicineSearchIntent.AddCustomNamedDrug)
        advanceUntilIdle()
        assertEquals(MedicineSearchEffect.DrugAdded(sessionId = 2, drugName = "타이레놀"), addToBagVm.effect.first())
        val addedInRepo = medRepo.getActiveMedications().first { it.drug.name == "타이레놀" }
        assertEquals(DrugOrigin.ManualCustom, addedInRepo.drug.origin)
        assertEquals(CardGroupId("grp-bag-1"), addedInRepo.effectiveCardGroupId)

        // Duplicate name in same bag blocked (including internal extra whitespace)
        val dupBagVm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(catalog),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = catalog,
            purpose = SearchPurpose.AddToBag(cardGroupId = CardGroupId("grp-bag-1")),
            initialSessionId = 3,
        )
        dupBagVm.onIntent(MedicineSearchIntent.QueryChanged("타이레놀정   500MG"))
        advanceUntilIdle()
        dupBagVm.onIntent(MedicineSearchIntent.AddCustomNamedDrug)
        advanceUntilIdle()
        assertEquals(MedicineSearchNotice.AlreadyInBag("타이레놀정 500MG"), dupBagVm.state.value.notice)

        // AddToScannedBag blocks duplicate ManualCustom name
        val dupScannedVm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(catalog),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = catalog,
            purpose = SearchPurpose.AddToScannedBag(
                existingDrugs = listOf(BagDrugRef(ItemSeq("manual_prev"), "특수 연고")),
            ),
            initialSessionId = 4,
        )
        dupScannedVm.onIntent(MedicineSearchIntent.QueryChanged("특수   연고"))
        advanceUntilIdle()
        dupScannedVm.onIntent(MedicineSearchIntent.AddCustomNamedDrug)
        advanceUntilIdle()
        assertEquals(MedicineSearchNotice.AlreadyInBag("특수 연고"), dupScannedVm.state.value.notice)

        // ReplaceScannedDrug blocks replacing with a name already held by another drug in bag
        val dupReplaceVm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(catalog),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = catalog,
            purpose = SearchPurpose.ReplaceScannedDrug(
                targetItemSeq = ItemSeq("ocr_old"),
                initialQuery = "기존약이름",
                existingDrugs = listOf(BagDrugRef(ItemSeq("202100002"), "기존약이름")),
            ),
            initialSessionId = 5,
        )
        advanceUntilIdle()
        dupReplaceVm.onIntent(MedicineSearchIntent.AddCustomNamedDrug)
        advanceUntilIdle()
        assertEquals(MedicineSearchNotice.AlreadyInBag("기존약이름"), dupReplaceVm.state.value.notice)

        // ReplaceScannedDrug succeeds when name is unique
        val replaceVm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(catalog),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = catalog,
            purpose = SearchPurpose.ReplaceScannedDrug(
                targetItemSeq = ItemSeq("ocr_old"),
                initialQuery = "새이름약",
                existingDrugs = listOf(BagDrugRef(ItemSeq("202100002"), "기존약이름")),
            ),
            initialSessionId = 6,
        )
        advanceUntilIdle()
        replaceVm.onIntent(MedicineSearchIntent.AddCustomNamedDrug)
        advanceUntilIdle()
        val replacedEffect = replaceVm.effect.first() as MedicineSearchEffect.DrugSelectedForReplace
        assertEquals(ItemSeq("ocr_old"), replacedEffect.targetItemSeq)
        assertEquals("새이름약", replacedEffect.drug.name)
        assertEquals(DrugOrigin.ManualCustom, replacedEffect.drug.origin)
        assertEquals(0, enrichCallCount)
    }

    @Test
    fun rapidDoubleTapOnManualCustomAddSavesOnlyOnce() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        var addCalls = 0
        val baseRepo = FakeMedicationRepository()
        val gatedRepo = object : MedicationRepository by baseRepo {
            override suspend fun registerPrnMedication(medication: ActiveMedication) {
                addCalls += 1
                gate.await()
                baseRepo.registerPrnMedication(medication)
            }
        }
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(FakeDrugCatalogRepository()),
            medicationRepository = gatedRepo,
            clockProvider = FakeClockProvider(),
            purpose = SearchPurpose.AddMedication(useDailyMorningAlarm = false),
            initialSessionId = 10,
        )
        vm.onIntent(MedicineSearchIntent.QueryChanged("연타테스트약"))
        advanceUntilIdle()

        vm.onIntent(MedicineSearchIntent.AddCustomNamedDrug)
        runCurrent()
        assertTrue(vm.state.value.isInteractionLocked)
        vm.onIntent(MedicineSearchIntent.AddCustomNamedDrug)
        runCurrent()

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, addCalls)
        assertEquals(1, baseRepo.getActiveMedications().size)
    }

    @Test
    fun manualAddSheetValidatesInputSubmitsAndHandlesCloseBackOrder() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(FakeDrugCatalogRepository()),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(epochMinutes = EpochMinute(12 * 60L), hour = 12, minute = 0),
            alarmScheduler = FakeAlarmScheduler(),
            purpose = SearchPurpose.AddMedication(targetFolderId = FolderId("f-sheet"), useDailyMorningAlarm = false),
            initialSessionId = 21,
        )
        advanceUntilIdle()

        // Open sheet from empty screen
        assertEquals(MedicineSearchContentState.EmptyQuery, vm.state.value.contentState)
        vm.onIntent(MedicineSearchIntent.OpenManualAddSheet)
        val openSheet = vm.state.value.manualAddSheet as ManualAddSheetState.Visible
        assertEquals(ManualNameValidationHint.Empty, openSheet.validationHint)
        assertFalse(openSheet.canSubmit)

        // Validation hint transitions
        vm.onIntent(MedicineSearchIntent.UpdateManualAddInput("가"))
        assertEquals(ManualNameValidationHint.TooShort, (vm.state.value.manualAddSheet as ManualAddSheetState.Visible).validationHint)

        vm.onIntent(MedicineSearchIntent.UpdateManualAddInput("ㅌㅇ레놀"))
        assertEquals(ManualNameValidationHint.IncompleteJamo, (vm.state.value.manualAddSheet as ManualAddSheetState.Visible).validationHint)

        vm.onIntent(MedicineSearchIntent.UpdateManualAddInput("--"))
        assertEquals(ManualNameValidationHint.SymbolOnly, (vm.state.value.manualAddSheet as ManualAddSheetState.Visible).validationHint)

        // Newline sanitization + length cap
        vm.onIntent(MedicineSearchIntent.UpdateManualAddInput("가\n나" + "다".repeat(50)))
        val clipped = (vm.state.value.manualAddSheet as ManualAddSheetState.Visible).input
        assertEquals(40, clipped.length)
        assertFalse(clipped.contains('\n'))

        // Clear button resets input
        vm.onIntent(MedicineSearchIntent.ClearManualAddInput)
        assertEquals("", (vm.state.value.manualAddSheet as ManualAddSheetState.Visible).input)

        // First Close dismisses only the sheet (no Dismiss effect emitted)
        val collectedEffects = mutableListOf<MedicineSearchEffect>()
        vm.onIntent(MedicineSearchIntent.Close)
        assertEquals(ManualAddSheetState.Hidden, vm.state.value.manualAddSheet)

        // Re-open and submit valid name
        vm.onIntent(MedicineSearchIntent.OpenManualAddSheet)
        vm.onIntent(MedicineSearchIntent.UpdateManualAddInput("  해외직구   비타민D  "))
        val validSheet = vm.state.value.manualAddSheet as ManualAddSheetState.Visible
        assertEquals(ManualNameValidationHint.Valid("해외직구 비타민D"), validSheet.validationHint)
        assertTrue(validSheet.canSubmit)

        vm.onIntent(MedicineSearchIntent.SubmitManualAddSheet)
        advanceUntilIdle()

        assertEquals(ManualAddSheetState.Hidden, vm.state.value.manualAddSheet)
        val saved = medRepo.getActiveMedications().single()
        assertEquals("해외직구 비타민D", saved.drug.name)
        assertEquals(DrugOrigin.ManualCustom, saved.drug.origin)
        assertEquals(FolderId("f-sheet"), saved.folderId)
        collectedEffects += vm.effect.first()
        assertEquals(
            MedicineSearchEffect.DrugAdded(sessionId = 21, drugName = "해외직구 비타민D"),
            collectedEffects.single(),
        )
    }

    @Test
    fun manualAddSheetKeepsOpenOnDuplicateNoticeAndLocksDuringSubmission() = runTest(dispatcher) {
        val dupVm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(FakeDrugCatalogRepository()),
            medicationRepository = FakeMedicationRepository(),
            clockProvider = FakeClockProvider(),
            purpose = SearchPurpose.AddToScannedBag(
                existingDrugs = listOf(BagDrugRef(ItemSeq("1"), "타이레놀")),
            ),
            initialSessionId = 22,
        )
        dupVm.onIntent(MedicineSearchIntent.OpenManualAddSheet)
        dupVm.onIntent(MedicineSearchIntent.UpdateManualAddInput("타이레놀"))
        dupVm.onIntent(MedicineSearchIntent.SubmitManualAddSheet)
        advanceUntilIdle()

        assertTrue(dupVm.state.value.isManualAddSheetOpen)
        assertEquals(
            MedicineSearchNotice.AlreadyInBag("타이레놀"),
            (dupVm.state.value.manualAddSheet as ManualAddSheetState.Visible).notice,
        )
        assertEquals(MedicineSearchNotice.None, dupVm.state.value.notice)

        // Editing clears the notice inside sheet
        dupVm.onIntent(MedicineSearchIntent.UpdateManualAddInput("타이레놀2"))
        assertEquals(
            MedicineSearchNotice.None,
            (dupVm.state.value.manualAddSheet as ManualAddSheetState.Visible).notice,
        )

        // Duplicate again, then ClearManualAddInput clears both input and sheet.notice
        dupVm.onIntent(MedicineSearchIntent.UpdateManualAddInput("타이레놀"))
        dupVm.onIntent(MedicineSearchIntent.SubmitManualAddSheet)
        advanceUntilIdle()
        assertEquals(
            MedicineSearchNotice.AlreadyInBag("타이레놀"),
            (dupVm.state.value.manualAddSheet as ManualAddSheetState.Visible).notice,
        )
        dupVm.onIntent(MedicineSearchIntent.ClearManualAddInput)
        val clearedSheet = dupVm.state.value.manualAddSheet as ManualAddSheetState.Visible
        assertEquals("", clearedSheet.input)
        assertEquals(MedicineSearchNotice.None, clearedSheet.notice)

        // Dismiss preserves sheet.notice during exit animation and leaves outer notice clean
        dupVm.onIntent(MedicineSearchIntent.UpdateManualAddInput("타이레놀"))
        dupVm.onIntent(MedicineSearchIntent.SubmitManualAddSheet)
        advanceUntilIdle()
        dupVm.onIntent(MedicineSearchIntent.DismissManualAddSheet)
        assertEquals(ManualAddSheetState.Hidden, dupVm.state.value.manualAddSheet)
        assertEquals(MedicineSearchNotice.None, dupVm.state.value.notice)

        // Interaction lock ignores dismiss/close/clear/input/submit during CheckingLocal
        val checkGate = CompletableDeferred<Unit>()
        val baseCheckRepo = FakeMedicationRepository()
        val gatedCheckRepo = object : MedicationRepository by baseCheckRepo {
            override suspend fun getActiveMedications(): List<ActiveMedication> {
                checkGate.await()
                return baseCheckRepo.getActiveMedications()
            }
        }
        val checkVm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(FakeDrugCatalogRepository()),
            medicationRepository = gatedCheckRepo,
            clockProvider = FakeClockProvider(),
            purpose = SearchPurpose.AddToBag(cardGroupId = CardGroupId("grp-check")),
            initialSessionId = 24,
        )
        checkVm.onIntent(MedicineSearchIntent.OpenManualAddSheet)
        checkVm.onIntent(MedicineSearchIntent.UpdateManualAddInput("로컬체크약"))
        checkVm.onIntent(MedicineSearchIntent.SubmitManualAddSheet)
        runCurrent()

        assertTrue(checkVm.state.value.selectionState is DrugSelectionState.CheckingLocal)
        checkVm.onIntent(MedicineSearchIntent.Close)
        checkVm.onIntent(MedicineSearchIntent.ClearManualAddInput)
        checkVm.onIntent(MedicineSearchIntent.DismissManualAddSheet)
        assertTrue(checkVm.state.value.isManualAddSheetOpen)
        assertEquals("로컬체크약", (checkVm.state.value.manualAddSheet as ManualAddSheetState.Visible).input)

        checkGate.complete(Unit)
        advanceUntilIdle()
        assertEquals(
            MedicineSearchNotice.BagNotFound,
            (checkVm.state.value.manualAddSheet as ManualAddSheetState.Visible).notice,
        )
        assertEquals(MedicineSearchNotice.None, checkVm.state.value.notice)

        // Interaction lock ignores dismiss/close/clear/input/submit during in-flight save (Submitting)
        val gate = CompletableDeferred<Unit>()
        val baseRepo = FakeMedicationRepository()
        val gatedRepo = object : MedicationRepository by baseRepo {
            override suspend fun registerPrnMedication(medication: ActiveMedication) {
                gate.await()
                baseRepo.registerPrnMedication(medication)
            }
        }
        val lockVm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(FakeDrugCatalogRepository()),
            medicationRepository = gatedRepo,
            clockProvider = FakeClockProvider(),
            purpose = SearchPurpose.AddMedication(useDailyMorningAlarm = false),
            initialSessionId = 23,
        )
        lockVm.onIntent(MedicineSearchIntent.OpenManualAddSheet)
        lockVm.onIntent(MedicineSearchIntent.UpdateManualAddInput("잠금테스트약"))
        lockVm.onIntent(MedicineSearchIntent.SubmitManualAddSheet)
        runCurrent()

        assertTrue(lockVm.state.value.isInteractionLocked)
        lockVm.onIntent(MedicineSearchIntent.Close)
        lockVm.onIntent(MedicineSearchIntent.ClearManualAddInput)
        lockVm.onIntent(MedicineSearchIntent.DismissManualAddSheet)
        lockVm.onIntent(MedicineSearchIntent.UpdateManualAddInput("변경시도"))
        lockVm.onIntent(MedicineSearchIntent.SubmitManualAddSheet)
        assertTrue(lockVm.state.value.isManualAddSheetOpen)
        assertEquals("잠금테스트약", (lockVm.state.value.manualAddSheet as ManualAddSheetState.Visible).input)

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(ManualAddSheetState.Hidden, lockVm.state.value.manualAddSheet)
        assertEquals(1, baseRepo.getActiveMedications().size)
    }

    @Test
    fun resetSessionPreservesManualAddSheetOnSameIdAndHidesOnNewId() = runTest(dispatcher) {
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(FakeDrugCatalogRepository()),
            medicationRepository = FakeMedicationRepository(),
            clockProvider = FakeClockProvider(),
            initialSessionId = 30,
        )
        vm.onIntent(MedicineSearchIntent.OpenManualAddSheet)
        vm.onIntent(MedicineSearchIntent.UpdateManualAddInput("세션유지약"))

        // Same sessionId preserves open sheet and input
        vm.onIntent(MedicineSearchIntent.ResetSession(sessionId = 30, purpose = SearchPurpose.AddMedication()))
        val preserved = vm.state.value.manualAddSheet as ManualAddSheetState.Visible
        assertEquals("세션유지약", preserved.input)

        // New sessionId resets sheet to Hidden
        vm.onIntent(MedicineSearchIntent.ResetSession(sessionId = 31, purpose = SearchPurpose.AddMedication()))
        assertEquals(ManualAddSheetState.Hidden, vm.state.value.manualAddSheet)
        assertEquals(31, vm.state.value.sessionId)
    }

    @Test
    fun addingConflictingMedicationSeparatelyEmitsDurWarningSummary() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        medRepo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("ex-1"),
                prescriptionId = PrescriptionId("rx-ex-1"),
                drug = DrugSummary(ItemSeq("1"), "모렘정", zero.pilllight.core.model.IngredientCode("D000297"), "돔페리돈"),
                schedule = DosageSchedule.AsNeeded,
            ),
        )
        val clari = DrugSummary(ItemSeq("2"), "클래리시드정", zero.pilllight.core.model.IngredientCode("D000373"), "클래리트로마이신")
        val catalog = FakeDrugCatalogRepository(
            drugs = listOf(clari),
            contraindications = setOf(
                zero.pilllight.core.model.IngredientCode("D000297") to zero.pilllight.core.model.IngredientCode("D000373"),
            ),
        )
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(catalog),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = catalog,
            evaluateDurSignalUseCase = zero.pilllight.domain.usecase.EvaluateDurSignalUseCase(catalog),
        )
        vm.onIntent(MedicineSearchIntent.AddDrug(clari))
        advanceUntilIdle()

        val addedEffect = vm.effect.first() as MedicineSearchEffect.DrugAdded
        assertEquals(zero.pilllight.core.model.DurSignal.DANGER, addedEffect.durSignal)
        assertTrue(addedEffect.durAlertSummary?.contains("모렘정") == true)
    }

    @Test
    fun addingToBagAlsoEmitsDurWarningAndSkipsHealForManualDrugs() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        medRepo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("ex-1"),
                prescriptionId = PrescriptionId("rx-ex-1"),
                cardGroupId = CardGroupId("g-1"),
                drug = DrugSummary(ItemSeq("1"), "모렘정", zero.pilllight.core.model.IngredientCode("D000297"), "돔페리돈"),
                schedule = DosageSchedule.AsNeeded,
            ),
        )
        medRepo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("ex-2"),
                prescriptionId = PrescriptionId("rx-ex-2"),
                cardGroupId = CardGroupId("g-2"),
                drug = DrugSummary(ItemSeq("200"), "오래된약", zero.pilllight.core.model.IngredientCode("MFDS_200"), "성분"),
                schedule = DosageSchedule.AsNeeded,
            ),
        )
        val clari = DrugSummary(ItemSeq("2"), "클래리시드정", zero.pilllight.core.model.IngredientCode("D000373"), "클래리트로마이신")
        val catalog = FakeDrugCatalogRepository(
            drugs = listOf(clari),
            contraindications = setOf(
                zero.pilllight.core.model.IngredientCode("D000297") to zero.pilllight.core.model.IngredientCode("D000373"),
            ),
        )
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(catalog),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = catalog,
            purpose = SearchPurpose.AddToBag(CardGroupId("g-1")),
            evaluateDurSignalUseCase = zero.pilllight.domain.usecase.EvaluateDurSignalUseCase(catalog),
        )
        vm.onIntent(MedicineSearchIntent.AddDrug(clari))
        advanceUntilIdle()

        val addedEffect = vm.effect.first() as MedicineSearchEffect.DrugAdded
        assertEquals(zero.pilllight.core.model.DurSignal.DANGER, addedEffect.durSignal)
        assertTrue(addedEffect.durAlertSummary?.contains("모렘정") == true)
    }

    @Test
    fun trueInFlightStaleResponseIsIgnoredAndCaseABTransitionsMatchContract() = runTest(dispatcher) {
        val firstDrug = DrugSummary(ItemSeq("1"), "타이레놀정", IngredientCode("C1"), "아세트아미노펜")
        val secondDrug = DrugSummary(ItemSeq("2"), "게보린정", IngredientCode("C2"), "이소프로필안티피린")
        val slowFirstGate = CompletableDeferred<List<DrugSummary>>()
        val fastSecondGate = CompletableDeferred<List<DrugSummary>>()

        val catalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = emptyList()
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = emptySet()
            override suspend fun searchRemoteDrugs(query: String): List<DrugSummary> = when (query) {
                "타이" -> slowFirstGate.await()
                "게보" -> fastSecondGate.await()
                else -> emptyList()
            }
        }
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(catalog),
            medicationRepository = FakeMedicationRepository(),
            clockProvider = FakeClockProvider(),
        )

        vm.onIntent(MedicineSearchIntent.QueryChanged("타이"))
        advanceTimeBy(400)
        runCurrent()
        assertTrue(vm.state.value.contentState is MedicineSearchContentState.Searching)
        assertTrue(vm.state.value.contentState.currentItems.isEmpty())

        vm.onIntent(MedicineSearchIntent.QueryChanged("게보"))
        advanceTimeBy(400)
        runCurrent()
        fastSecondGate.complete(listOf(secondDrug))
        runCurrent()
        assertEquals(listOf(secondDrug), vm.state.value.contentState.currentItems)

        slowFirstGate.complete(listOf(firstDrug))
        advanceUntilIdle()
        assertEquals(listOf(secondDrug), vm.state.value.contentState.currentItems)

        vm.onIntent(MedicineSearchIntent.QueryChanged("게보린"))
        val caseB = vm.state.value.contentState as MedicineSearchContentState.Searching
        assertEquals(listOf(secondDrug), caseB.previousItems)
        assertFalse(vm.state.value.canManualAdd)

        vm.onIntent(MedicineSearchIntent.QueryChanged("타"))
        assertEquals(MedicineSearchContentState.QueryTooShort, vm.state.value.contentState)
        vm.onIntent(MedicineSearchIntent.QueryChanged("없는약"))
        val resetToCaseA = vm.state.value.contentState as MedicineSearchContentState.Searching
        assertTrue(resetToCaseA.previousItems.isEmpty())
    }

    @Test
    fun addDrugDuringSearchingSettlesToEmptyOrPreviousResultsOnLocalFailure() = runTest(dispatcher) {
        val existing = DrugSummary(ItemSeq("1"), "타이레놀정", IngredientCode("C1"), "아세트아미노펜")
        val repo = FakeMedicationRepository(
            initial = listOf(
                ActiveMedication(
                    id = MedicationId("m1"),
                    prescriptionId = PrescriptionId("rx1"),
                    drug = existing,
                    schedule = DosageSchedule.AsNeeded,
                    cardGroupId = CardGroupId("g1"),
                ),
            ),
        )
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(FakeDrugCatalogRepository(drugs = listOf(existing))),
            medicationRepository = repo,
            clockProvider = FakeClockProvider(),
            purpose = SearchPurpose.AddToBag(CardGroupId("g1")),
        )

        vm.onIntent(MedicineSearchIntent.QueryChanged("없는검색"))
        runCurrent()
        assertTrue(vm.state.value.contentState is MedicineSearchContentState.Searching)
        vm.onIntent(MedicineSearchIntent.AddDrug(existing))
        advanceUntilIdle()
        assertEquals(MedicineSearchContentState.EmptyQuery, vm.state.value.contentState)
        assertEquals(MedicineSearchNotice.AlreadyInBag(existing.name), vm.state.value.notice)

        vm.onIntent(MedicineSearchIntent.QueryChanged("타이"))
        advanceUntilIdle()
        assertEquals(listOf(existing), vm.state.value.contentState.currentItems)
        vm.onIntent(MedicineSearchIntent.QueryChanged("타이레"))
        runCurrent()
        assertTrue(vm.state.value.contentState is MedicineSearchContentState.Searching)
        vm.onIntent(MedicineSearchIntent.AddDrug(existing))
        advanceUntilIdle()
        assertEquals(MedicineSearchContentState.Results(listOf(existing)), vm.state.value.contentState)
    }
}
