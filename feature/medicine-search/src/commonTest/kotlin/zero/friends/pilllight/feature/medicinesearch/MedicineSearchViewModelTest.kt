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
            clockProvider = FakeClockProvider(epochMinutes = 12 * 60L, hour = 12, minute = 0),
            alarmScheduler = alarmScheduler,
        )
        advanceUntilIdle()

        val vitamin = DrugSummary("v1", "비타민D", "INGR_VITD", "비타민D", "영양제", "뼈 건강")
        vm.onIntent(MedicineSearchIntent.SelectAlarmMode(true))
        vm.onIntent(MedicineSearchIntent.AddDrug(vitamin))
        advanceUntilIdle()

        val saved = medRepo.getActiveMedications().single()
        assertTrue(saved.alarmEnabled)
        assertEquals(30, saved.totalDoses)
        assertEquals("매일 아침 영양제", saved.bagTitle)
        assertEquals(1, alarmScheduler.syncedUnifiedSlots.size)
        assertEquals(30, alarmScheduler.syncedUnifiedSlots.single().size)
        assertEquals(32 * 60L, alarmScheduler.syncedUnifiedSlots.single().first())
        assertEquals(MedicineSearchEffect.DrugAdded("비타민D"), vm.effect.first())
    }

    @Test
    fun addDrugRegistersPrnWithoutAlarmWhenAlarmDisabled() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val alarmScheduler = FakeAlarmScheduler()
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(FakeDrugCatalogRepository()),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(epochMinutes = 12 * 60L, hour = 12, minute = 0),
            alarmScheduler = alarmScheduler,
        )
        advanceUntilIdle()

        val tylenol = DrugSummary("202100001", "타이레놀정 500mg", "INGR_AAP", "아세트아미노펜", "해열진통제", "두통 완화")
        vm.onIntent(MedicineSearchIntent.SelectAlarmMode(false))
        vm.onIntent(MedicineSearchIntent.AddDrug(tylenol))
        advanceUntilIdle()

        val saved = medRepo.getActiveMedications().single()
        assertFalse(saved.alarmEnabled)
        assertEquals(0, saved.dailyCount)
        assertEquals("필요시 복용", saved.mealRelation)
        assertTrue(alarmScheduler.syncedUnifiedSlots.isEmpty())
        assertEquals(MedicineSearchEffect.DrugAdded("타이레놀정 500mg"), vm.effect.first())
    }

    @Test
    fun addDrugAssignsTargetFolderWhenOpenedFromFolderTab() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(FakeDrugCatalogRepository()),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(epochMinutes = 12 * 60L, hour = 12, minute = 0),
            alarmScheduler = FakeAlarmScheduler(),
        )
        advanceUntilIdle()

        val vitaminC = DrugSummary("HTFS_100", "고려은단 비타민C 1000", "HTFS_100", "고려은단", "영양제", "항산화")
        vm.onIntent(MedicineSearchIntent.SetTargetFolder("folder-vit"))
        vm.onIntent(MedicineSearchIntent.SelectAlarmMode(true))
        vm.onIntent(MedicineSearchIntent.AddDrug(vitaminC))
        advanceUntilIdle()

        val saved = medRepo.getActiveMedications().single()
        assertEquals("folder-vit", saved.folderId)
        assertEquals(MedicineSearchEffect.DrugAdded("고려은단 비타민C 1000"), vm.effect.first())
    }

    @Test
    fun rapidTypingDebounces400MsBeforeCallingRemoteSearch() = runTest(dispatcher) {
        val recordedQueries = mutableListOf<String>()
        val catalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = emptyList()
            override suspend fun getContraindicationPairs(): Set<Pair<String, String>> = emptySet()
            override suspend fun searchRemoteDrugs(query: String): List<DrugSummary> {
                recordedQueries += query
                return listOf(DrugSummary("HTFS_1", "비타민C", "HTFS_1", "비타민C", "영양제", "항산화"))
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
            DrugSummary("202100001", "타이레놀정 500mg", "MFDS_202100001", "아세트아미노펜", "", "해열진통제"),
            DrugSummary("HTFS_100", "고려은단 비타민C", "HTFS_100", "고려은단", "영양제", "항산화"),
            DrugSummary("v1", "비타민D", "INGR_VITD", "비타민D", "영양제", "뼈 건강"),
        )
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(FakeDrugCatalogRepository(drugs = mixed)),
            medicationRepository = FakeMedicationRepository(),
            clockProvider = FakeClockProvider(),
        )
        advanceUntilIdle()

        assertEquals(3, vm.state.value.filteredResults.size)

        vm.onIntent(MedicineSearchIntent.SelectFilter(MedicineSearchFilter.MEDICINE))
        assertEquals(listOf("202100001"), vm.state.value.filteredResults.map { it.itemSeq })

        vm.onIntent(MedicineSearchIntent.SelectFilter(MedicineSearchFilter.SUPPLEMENT))
        assertEquals(listOf("HTFS_100", "v1"), vm.state.value.filteredResults.map { it.itemSeq })
    }

    @Test
    fun addDrugEnrichesUnverifiedSearchResultBeforeSaving() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val enrichedCalls = mutableListOf<String>()
        val catalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = emptyList()
            override suspend fun getContraindicationPairs(): Set<Pair<String, String>> = emptySet()
            override suspend fun enrichDrugForRegistration(drug: DrugSummary): DrugSummary {
                enrichedCalls += drug.itemSeq
                return drug.copy(
                    ingredientCode = "D000123",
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
            itemSeq = "202100001",
            name = "타이레놀정 500mg",
            ingredientCode = "MFDS_202100001",
            ingredientName = "타이레놀정",
            efficacyGroup = "",
            oneLineEfficacy = "해열진통제",
        )
        vm.onIntent(MedicineSearchIntent.SelectAlarmMode(false))
        vm.onIntent(MedicineSearchIntent.AddDrug(stub))
        advanceUntilIdle()

        assertEquals(listOf("202100001"), enrichedCalls)
        val saved = medRepo.getActiveMedications().single()
        assertEquals("D000123", saved.drug.ingredientCode)
        assertEquals("해열진통제", saved.drug.efficacyGroup)
        assertEquals("https://example.com/tylenol.png", saved.drug.pillImageUrl)
        assertEquals(null, vm.state.value.addingItemSeq)
    }

    @Test
    fun replaceModeEmitsSelectedDrugWithoutSavingToRepository() = runTest(dispatcher) {
        val medRepo = FakeMedicationRepository()
        val enrichedDrug = DrugSummary(
            itemSeq = "200704314",
            name = "펠루비정(펠루비프로펜)",
            ingredientCode = "D000999",
            ingredientName = "펠루비프로펜",
            efficacyGroup = "소염진통제",
            oneLineEfficacy = "소염·진통",
        )
        val catalog = object : DrugCatalogRepository {
            override suspend fun getAllDrugs(): List<DrugSummary> = emptyList()
            override suspend fun getContraindicationPairs(): Set<Pair<String, String>> = emptySet()
            override suspend fun enrichDrugForRegistration(drug: DrugSummary): DrugSummary = enrichedDrug
        }
        val vm = MedicineSearchViewModel(
            searchDrugsUseCase = SearchDrugsByChoseongUseCase(catalog),
            medicationRepository = medRepo,
            clockProvider = FakeClockProvider(),
            drugCatalogRepository = catalog,
        )
        advanceUntilIdle()

        vm.onIntent(MedicineSearchIntent.SetReplaceMode(enabled = true))
        val stub = DrugSummary("200704314", "펠루비정", "MFDS_200704314", "펠루비정", "", "소염제")
        vm.onIntent(MedicineSearchIntent.AddDrug(stub))
        advanceUntilIdle()

        assertTrue(medRepo.getActiveMedications().isEmpty())
        assertEquals(MedicineSearchEffect.DrugSelectedForReplace(enrichedDrug), vm.effect.first())
    }
}
