package zero.friends.pilllight.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.DoseScheduleStatus
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.data.source.dao.MedicationDao
import zero.friends.pilllight.data.source.entity.ActiveMedicationEntity
import zero.friends.pilllight.data.source.entity.AppMetaEntity
import zero.friends.pilllight.data.source.entity.DoseScheduleEntity
import zero.friends.pilllight.data.source.entity.toEntity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RoomMedicationRepositoryTest {

    private class FakeMedicationDao : MedicationDao {
        private val items = MutableStateFlow<Map<String, ActiveMedicationEntity>>(emptyMap())
        private val schedules = MutableStateFlow<Map<String, DoseScheduleEntity>>(emptyMap())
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

        override fun observeTimelineVersion(): Flow<Long> =
            schedules.map { map ->
                map.size * 31L +
                    map.values.sumOf { if (it.status == DoseScheduleStatus.TAKEN.name) 17L else 3L } +
                    (map.values.maxOfOrNull { it.scheduledEpochMinute } ?: 0L)
            }

        override suspend fun findFirstPendingSlotMinute(): Long? =
            schedules.value.values
                .filter { it.status == DoseScheduleStatus.PENDING.name }
                .minOfOrNull { it.scheduledEpochMinute }

        override suspend fun queryDistinctSlotMinutesBefore(beforeMinute: Long, limit: Int): List<Long> =
            schedules.value.values
                .map { it.scheduledEpochMinute }
                .distinct()
                .filter { it < beforeMinute }
                .sortedDescending()
                .take(limit)

        override suspend fun queryDistinctSlotMinutesFrom(fromMinute: Long, limit: Int): List<Long> =
            schedules.value.values
                .map { it.scheduledEpochMinute }
                .distinct()
                .filter { it >= fromMinute }
                .sorted()
                .take(limit)

        override suspend fun queryDistinctSlotMinutesAfter(afterMinute: Long, limit: Int): List<Long> =
            schedules.value.values
                .map { it.scheduledEpochMinute }
                .distinct()
                .filter { it > afterMinute }
                .sorted()
                .take(limit)

        override suspend fun queryLatestDistinctSlotMinutes(limit: Int): List<Long> =
            schedules.value.values
                .map { it.scheduledEpochMinute }
                .distinct()
                .sortedDescending()
                .take(limit)

        override suspend fun getSchedulesForSlotMinutes(slotMinutes: List<Long>): List<DoseScheduleEntity> {
            val set = slotMinutes.toSet()
            return schedules.value.values
                .filter { it.scheduledEpochMinute in set }
                .sortedWith(compareBy({ it.scheduledEpochMinute }, { it.doseNumber }, { it.id }))
        }

        override suspend fun getPendingSchedulesAt(slotMinute: Long): List<DoseScheduleEntity> =
            schedules.value.values
                .filter { it.scheduledEpochMinute == slotMinute && it.status == DoseScheduleStatus.PENDING.name }
                .sortedBy { it.id }

        override suspend fun findNextPendingSchedule(prescriptionId: String): DoseScheduleEntity? =
            schedules.value.values
                .filter { it.prescriptionId == prescriptionId && it.status == DoseScheduleStatus.PENDING.name }
                .minByOrNull { it.scheduledEpochMinute }

        override suspend fun getMedicationsForPrescriptions(prescriptionIds: List<String>): List<ActiveMedicationEntity> {
            val set = prescriptionIds.toSet()
            return items.value.values
                .filter { it.prescriptionId in set || it.id in set }
                .sortedBy { it.id }
        }

        override suspend fun upsertSchedules(items: List<DoseScheduleEntity>) {
            schedules.update { current ->
                current.toMutableMap().apply { items.forEach { put(it.id, it) } }
            }
        }

        override suspend fun updateSchedule(item: DoseScheduleEntity) {
            schedules.update { current ->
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
            prescriptionId = "rx-100",
            mealRelation = "식후 30분",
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
    fun timelineWindowSupportsBidirectionalTwentySlotCursorPagingAndSameTimeMerge() = runTest {
        val repo = RoomMedicationRepository(FakeMedicationDao())
        val coldDrug = DrugSummary("1", "감기약", "C1", "성분1", "감기", "완화")
        val vitaminDrug = DrugSummary("2", "비타민D", "C2", "비타민D", "영양제", "뼈 건강")

        val baseMinute = 100_000L
        val alarms55 = (0 until 55).map { idx -> baseMinute + idx * 360L }
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = "rx-cold-0",
                    prescriptionId = "rx-cold",
                    drug = coldDrug,
                    remainingDoses = 30,
                    totalDoses = 55,
                    dailyCount = 3,
                    nextAlarmEpochMinute = alarms55[25],
                ),
            ),
            alarmEpochMinutes = alarms55,
            mealRelation = "식후 30분",
        )
        // Add a supplement sharing the exact same active slot timestamp (alarms55[25])
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = "rx-vit-0",
                    prescriptionId = "rx-vit",
                    drug = vitaminDrug,
                    remainingDoses = 1,
                    totalDoses = 1,
                    dailyCount = 1,
                    nextAlarmEpochMinute = alarms55[25],
                ),
            ),
            alarmEpochMinutes = listOf(alarms55[25]),
            mealRelation = "식후 30분",
        )

        val initial = repo.loadInitialTimelineWindow(pageSize = 20)
        assertEquals(20, initial.slots.size)
        assertTrue(initial.hasMoreOlder)
        assertTrue(initial.hasMoreNewer)
        // Same-time slot merges both coldDrug and vitaminDrug into 1 slot
        val activeSlot = initial.slots.first { it.scheduledEpochMinute == alarms55[25] }
        assertEquals(setOf("감기약", "비타민D"), activeSlot.drugs.map { it.name }.toSet())

        val older1 = repo.loadOlderTimelinePage(beforeEpochMinute = initial.slots.first().scheduledEpochMinute, limit = 20)
        assertEquals(15, older1.slots.size)
        assertFalse(older1.hasMoreOlder)

        val newer1 = repo.loadNewerTimelinePage(afterEpochMinute = initial.slots.last().scheduledEpochMinute, limit = 20)
        assertEquals(20, newer1.slots.size)
        assertFalse(newer1.hasMoreNewer)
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
