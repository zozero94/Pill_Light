package zero.friends.pilllight.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.data.source.dao.MedicationDao
import zero.friends.pilllight.data.source.entity.ActiveMedicationEntity
import zero.friends.pilllight.data.source.entity.AppMetaEntity
import zero.friends.pilllight.data.source.entity.toEntity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RoomMedicationRepositoryTest {

    private class FakeMedicationDao : MedicationDao {
        private val items = MutableStateFlow<Map<String, ActiveMedicationEntity>>(emptyMap())
        private val meta = MutableStateFlow<AppMetaEntity?>(null)

        override fun observeAll(): Flow<List<ActiveMedicationEntity>> =
            items.map { map -> map.values.sortedBy { it.nextAlarmEpochMinute } }

        override suspend fun getAll(): List<ActiveMedicationEntity> =
            items.value.values.sortedBy { it.nextAlarmEpochMinute }

        override suspend fun upsertAll(items: List<ActiveMedicationEntity>) {
            this.items.update { current ->
                current.toMutableMap().apply { items.forEach { put(it.id, it) } }
            }
        }

        override suspend fun update(item: ActiveMedicationEntity) {
            this.items.update { current ->
                if (item.id in current) current + (item.id to item) else current
            }
        }

        override fun observeStreakDays(): Flow<Int?> = meta.map { it?.streakDays }

        override suspend fun getStreakDays(): Int? = meta.value?.streakDays

        override suspend fun incrementStreakAtomic() {
            meta.update { current ->
                AppMetaEntity(streakDays = (current?.streakDays ?: 0) + 1)
            }
        }

        override suspend fun upsertMeta(meta: AppMetaEntity) {
            this.meta.value = meta
        }
    }

    @Test
    fun entityRoundTripPreservesAllDomainFieldsIncludingImageAndRevision() {
        val original = ActiveMedication(
            id = "rx-100",
            drug = DrugSummary(
                itemSeq = "202100002",
                name = "타이레놀8시간이알서방정",
                ingredientCode = "INGR_ACET",
                ingredientName = "아세트아미노펜",
                efficacyGroup = "해열진통",
                oneLineEfficacy = "8시간 지속 통증 완화",
                cautionTag = "쪼개 먹기 금지",
                isExtendedRelease = true,
                pillImageUrl = "https://nedrug.mfds.go.kr/pbp/cmn/itemImageDownload/example",
                catalogRevision = "20261220",
            ),
            remainingDoses = 5,
            totalDoses = 9,
            dailyCount = 3,
            nextAlarmEpochMinute = 29_000_000L,
            syncedAtEpochMinute = 28_999_500L,
        )

        assertEquals(original, original.toEntity().toDomain())
    }

    @Test
    fun repositoryObservesSortedMedicationsAndIncrementsStreakAtomically() = runTest {
        val repo = RoomMedicationRepository(FakeMedicationDao())
        assertEquals(0, repo.getStreakDays())
        assertEquals(0, repo.observeStreakDays().first())

        val later = ActiveMedication(
            id = "med-later",
            drug = DrugSummary("1", "저녁약", "C1", "성분1", "그룹1", "효능1"),
            remainingDoses = 3,
            totalDoses = 3,
            dailyCount = 1,
            nextAlarmEpochMinute = 2000L,
        )
        val earlier = ActiveMedication(
            id = "med-earlier",
            drug = DrugSummary("2", "아침약", "C2", "성분2", "그룹2", "효능2"),
            remainingDoses = 6,
            totalDoses = 9,
            dailyCount = 3,
            nextAlarmEpochMinute = 1000L,
        )

        repo.addMedications(listOf(later, earlier))
        val observed = repo.observeActiveMedications().first()
        assertEquals(listOf("med-earlier", "med-later"), observed.map { it.id })

        assertEquals(1, repo.incrementStreakDays())
        assertEquals(2, repo.incrementStreakDays())
        assertEquals(2, repo.observeStreakDays().first())
    }

    @Test
    fun seededCatalogProvidesKnownContraindicationAndDrugs() = runTest {
        val catalog = SeededDrugCatalogRepository()
        assertTrue(catalog.getAllDrugs().isNotEmpty())
        assertTrue(("INGR_IBUP" to "INGR_ASPI") in catalog.getContraindicationPairs())
    }
}
