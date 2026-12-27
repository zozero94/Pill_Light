package zero.friends.pilllight.feature.medicinesearch

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import zero.friends.pilllight.core.designsystem.YakLoadingDialogState
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.CardGroupId
import zero.friends.pilllight.core.model.DosageSchedule
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.FolderId
import zero.friends.pilllight.core.model.IngredientCode
import zero.friends.pilllight.core.model.ItemSeq
import zero.friends.pilllight.core.model.MedicationId
import zero.friends.pilllight.core.model.PrescriptionId
import zero.friends.pilllight.core.testing.FakeAlarmScheduler
import zero.friends.pilllight.core.testing.FakeClockProvider
import zero.friends.pilllight.core.testing.FakeDrugCatalogRepository
import zero.friends.pilllight.core.testing.FakeMedicationRepository
import zero.friends.pilllight.domain.repository.DrugCatalogRepository
import zero.friends.pilllight.domain.usecase.SearchDrugsByChoseongUseCase
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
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
        assertEquals(MedicineSearchEffect.DrugAdded(sessionId = 0, drugName = "비타민D"), vm.effect.first())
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
        assertEquals(MedicineSearchEffect.DrugAdded(sessionId = 0, drugName = "고려은단 비타민C 1000"), vm.effect.first())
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
            DrugSummary(ItemSeq("202100001"), "비타펜정 500mg", IngredientCode("MFDS_202100001"), "아세트아미노펜", "", "해열진통제"),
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
        assertEquals(listOf(ItemSeq("v1"), ItemSeq("202100001"), ItemSeq("HTFS_100")), results.items.map { it.itemSeq })
    }

    @Test
    fun addDrugEnrichesUnverifiedSearchResultBeforeSaving() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val enrichedCalls = mutableListOf<ItemSeq>()
        val catalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = emptyList()
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = emptySet()
            override suspend fun enrichDrugForRegistration(drug: DrugSummary): DrugSummary {
                enrichedCalls += drug.itemSeq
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

        assertEquals(listOf(ItemSeq("202100001")), enrichedCalls)
        val saved = medRepo.getActiveMedications().single()
        assertEquals(IngredientCode("D000123"), saved.drug.ingredientCode)
        assertEquals("해열진통제", saved.drug.efficacyGroup)
        assertEquals("https://example.com/tylenol.png", saved.drug.pillImageUrl)
        // Lock stays held after DrugAdded until modal dismiss/reset to block double-taps
        assertEquals(DrugSelectionState.Completed(stub.itemSeq), vm.state.value.selectionState)
        assertTrue(vm.state.value.loadingDialogState is YakLoadingDialogState.Visible)
        vm.onIntent(MedicineSearchIntent.Close)
        assertEquals(DrugSelectionState.Idle, vm.state.value.selectionState)
        assertEquals(YakLoadingDialogState.Hidden, vm.state.value.loadingDialogState)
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
        assertEquals(
            listOf(tylenol.itemSeq),
            (vm.state.value.contentState as MedicineSearchContentState.Results).items.map { it.itemSeq },
        )
        // Same sessionId preserves query and results (configuration change safety)
        vm.onIntent(MedicineSearchIntent.ResetSession(sessionId = 0, purpose = SearchPurpose.AddMedication()))
        assertEquals("타이레놀", vm.state.value.query)
        assertEquals(
            listOf(tylenol.itemSeq),
            (vm.state.value.contentState as MedicineSearchContentState.Results).items.map { it.itemSeq },
        )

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
        assertEquals(zero.friends.pilllight.core.model.DosageSchedule.AsNeeded, saved.schedule)
        assertEquals(FolderId("f-prn"), saved.folderId)

        // Switching from AddMedication to ReplaceScannedDrug applies initialQuery on new sessionId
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
    fun addToBagAppendsDrugToExistingGroupAndShowsDuplicateNotice() = runTest(dispatcher) {
        val baseDrug = DrugSummary(ItemSeq("1"), "감기약", IngredientCode("C1"), "성분1", "감기", "완화")
        val addedDrug = DrugSummary(ItemSeq("2"), "위장약", IngredientCode("C2"), "레바미피드", "위장보호", "위 보호")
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
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(FakeDrugCatalogRepository(drugs = listOf(baseDrug, addedDrug))),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(),
            purpose = SearchPurpose.AddToBag(cardGroupId = CardGroupId("grp-1")),
            initialSessionId = 7,
        )
        advanceUntilIdle()
        assertTrue(vm.state.value.purpose is SearchPurpose.AddToBag)

        // Adding duplicate drug shows inline notice without emitting DrugAdded
        vm.onIntent(MedicineSearchIntent.AddDrug(baseDrug))
        advanceUntilIdle()
        assertEquals(1, medRepo.getActiveMedications().size)
        assertEquals(MedicineSearchNotice.AlreadyInBag(baseDrug.name), vm.state.value.notice)
        assertEquals(DrugSelectionState.Idle, vm.state.value.selectionState)
        assertEquals(YakLoadingDialogState.Hidden, vm.state.value.loadingDialogState)

        // Changing query clears notice
        vm.onIntent(MedicineSearchIntent.QueryChanged("위장"))
        assertEquals(MedicineSearchNotice.None, vm.state.value.notice)

        // Adding new drug appends to the same group and emits DrugAdded
        vm.onIntent(MedicineSearchIntent.AddDrug(addedDrug))
        advanceUntilIdle()
        assertEquals(2, medRepo.getActiveMedications().size)
        assertEquals(MedicineSearchNotice.None, vm.state.value.notice)
        assertEquals(MedicineSearchEffect.DrugAdded(sessionId = 7, drugName = "위장약"), vm.effect.first())
    }

    @Test
    fun addToBagSkipsEnrichOnDuplicateReportsBagNotFoundAndHandlesEnrichFailure() = runTest(dispatcher) {
        val baseDrug = DrugSummary(ItemSeq("1"), "감기약", IngredientCode("C1"), "성분1", "감기", "완화")
        val addedDrug = DrugSummary(ItemSeq("2"), "위장약", IngredientCode("C2"), "레바미피드", "위장보호", "위 보호")
        var enrichCalls = 0
        var shouldFailEnrich = false
        val countingCatalog = object : zero.friends.pilllight.domain.repository.DrugCatalogRepository {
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

        // Duplicate must NOT call remote enrich
        vm.onIntent(MedicineSearchIntent.AddDrug(baseDrug))
        advanceUntilIdle()
        assertEquals(0, enrichCalls)
        assertEquals(MedicineSearchNotice.AlreadyInBag(baseDrug.name), vm.state.value.notice)
        assertEquals(DrugSelectionState.Idle, vm.state.value.selectionState)

        // Enrich failure falls back to original drug and still succeeds
        shouldFailEnrich = true
        vm.onIntent(MedicineSearchIntent.AddDrug(addedDrug))
        advanceUntilIdle()
        assertEquals(1, enrichCalls)
        assertEquals(2, medRepo.getActiveMedications().size)
        // Lock stays held after DrugAdded until modal dismiss/close
        assertEquals(DrugSelectionState.Completed(addedDrug.itemSeq), vm.state.value.selectionState)
        assertEquals(
            YakLoadingDialogState.Visible(
                title = "약봉투에 담고 있어요",
                subtitle = "성분과 안전 정보를 확인하는 중",
            ),
            vm.state.value.loadingDialogState,
        )

        // Missing/completed bag shows BagNotFound notice (not duplicate) and skips enrich
        val missingVm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(countingCatalog),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = countingCatalog,
            purpose = SearchPurpose.AddToBag(cardGroupId = CardGroupId("missing-grp")),
            initialSessionId = 10,
        )
        advanceUntilIdle()
        missingVm.onIntent(MedicineSearchIntent.AddDrug(addedDrug))
        advanceUntilIdle()
        assertEquals(1, enrichCalls)
        assertEquals(MedicineSearchNotice.BagNotFound, missingVm.state.value.notice)
        assertEquals(DrugSelectionState.Idle, missingVm.state.value.selectionState)
        assertEquals(YakLoadingDialogState.Hidden, missingVm.state.value.loadingDialogState)
    }

    @Test
    fun queryChangedNormalizesNewlinesAndCapsLength() = runTest(dispatcher) {
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(FakeDrugCatalogRepository()),
            medicationRepository = FakeMedicationRepository(),
            clockProvider = FakeClockProvider(),
        )
        val longInput = "가\n나\r다" + "라".repeat(60)
        vm.onIntent(MedicineSearchIntent.QueryChanged(longInput))
        assertEquals(40, vm.state.value.query.length)
        assertTrue('\n' !in vm.state.value.query && '\r' !in vm.state.value.query)
    }

    @Test
    fun blocksQueryChangeAndCloseWhileAddIsInFlight() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val addedDrug = DrugSummary(ItemSeq("2"), "위장약", IngredientCode("C2"), "레바미피드", "위장보호", "위 보호")
        val medRepo = FakeMedicationRepository()
        val slowCatalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = listOf(addedDrug)
            override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = emptySet()
            override suspend fun enrichDrugForRegistration(drug: DrugSummary): DrugSummary {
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
            vm.state.value.loadingDialogState,
        )
        vm.onIntent(MedicineSearchIntent.QueryChanged("다른약"))
        vm.onIntent(MedicineSearchIntent.Close)
        testScheduler.runCurrent()

        assertEquals("위장", vm.state.value.query)
        assertEquals(DrugSelectionState.Submitting(addedDrug.itemSeq), vm.state.value.selectionState)
        assertTrue(medRepo.getActiveMedications().isEmpty())

        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(DrugSelectionState.Completed(addedDrug.itemSeq), vm.state.value.selectionState)
        assertEquals(MedicineSearchEffect.DrugAdded(sessionId = 5, drugName = "위장약"), vm.effect.first())
        assertEquals(1, medRepo.getActiveMedications().size)

        vm.onIntent(MedicineSearchIntent.Close)
        assertEquals(DrugSelectionState.Idle, vm.state.value.selectionState)
        assertEquals(YakLoadingDialogState.Hidden, vm.state.value.loadingDialogState)
        assertEquals(MedicineSearchEffect.Dismiss(sessionId = 5), vm.effect.first())
    }

    @Test
    fun replaceModeAndNoResultsAndSaveFailedMapToSealedStates() = runTest(dispatcher) {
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
            replaceVm.state.value.loadingDialogState,
        )
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(DrugSelectionState.Completed(targetDrug.itemSeq), replaceVm.state.value.selectionState)

        val failingRepo = object : zero.friends.pilllight.domain.repository.MedicationRepository by FakeMedicationRepository() {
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
        assertEquals(YakLoadingDialogState.Hidden, failVm.state.value.loadingDialogState)
    }
}
