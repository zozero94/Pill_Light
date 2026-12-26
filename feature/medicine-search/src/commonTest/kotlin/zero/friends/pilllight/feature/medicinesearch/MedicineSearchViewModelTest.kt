package zero.friends.pilllight.feature.medicinesearch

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
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.FolderId
import zero.friends.pilllight.core.model.IngredientCode
import zero.friends.pilllight.core.model.ItemSeq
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
        assertEquals(MedicineSearchEffect.DrugAdded("비타민D"), vm.effect.first())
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
        assertEquals(MedicineSearchEffect.DrugAdded("고려은단 비타민C 1000"), vm.effect.first())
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
    fun filterChipsSeparateMedicineAndSupplementResults() = runTest(dispatcher) {
        val mixed = listOf(
            DrugSummary(ItemSeq("202100001"), "타이레놀정 500mg", IngredientCode("MFDS_202100001"), "아세트아미노펜", "", "해열진통제"),
            DrugSummary(ItemSeq("HTFS_100"), "고려은단 비타민C", IngredientCode("HTFS_100"), "고려은단", "영양제", "항산화"),
            DrugSummary(ItemSeq("v1"), "비타민D", IngredientCode("INGR_VITD"), "비타민D", "영양제", "뼈 건강"),
        )
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(FakeDrugCatalogRepository(drugs = mixed)),
            medicationRepository = FakeMedicationRepository(),
            clockProvider = FakeClockProvider(),
        )
        advanceUntilIdle()

        assertEquals(3, vm.state.value.filteredResults.size)

        vm.onIntent(MedicineSearchIntent.SelectFilter(MedicineSearchFilter.MEDICINE))
        assertEquals(listOf(ItemSeq("202100001")), vm.state.value.filteredResults.map { it.itemSeq })

        vm.onIntent(MedicineSearchIntent.SelectFilter(MedicineSearchFilter.SUPPLEMENT))
        assertEquals(listOf(ItemSeq("HTFS_100"), ItemSeq("v1")), vm.state.value.filteredResults.map { it.itemSeq })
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
        assertEquals(null, vm.state.value.addingItemSeq)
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

        assertTrue(vm.state.value.isReplaceMode)
        assertEquals("펠루비", vm.state.value.query)

        val stub = DrugSummary(ItemSeq("200704314"), "펠루비정", IngredientCode("MFDS_200704314"), "펠루비정", "", "소염제")
        vm.onIntent(MedicineSearchIntent.AddDrug(stub))
        advanceUntilIdle()

        assertTrue(medRepo.getActiveMedications().isEmpty())
        assertEquals(MedicineSearchEffect.DrugSelectedForReplace(enrichedDrug), vm.effect.first())
    }
}
