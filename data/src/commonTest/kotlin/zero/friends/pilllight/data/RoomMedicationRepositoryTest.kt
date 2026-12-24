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

        override suspend fun updateMedications(items: List<ActiveMedicationEntity>) {
            this.items.update { current ->
                current.toMutableMap().apply {
                    items.forEach { item ->
                        if (item.id in this) put(item.id, item)
                    }
                }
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

        override suspend fun getPendingSchedulesForPrescription(prescriptionId: String): List<DoseScheduleEntity> =
            schedules.value.values
                .filter { it.prescriptionId == prescriptionId && it.status == DoseScheduleStatus.PENDING.name }
                .sortedWith(compareBy({ it.scheduledEpochMinute }, { it.doseNumber }, { it.id }))

        override suspend fun getMedicationsForPrescriptions(prescriptionIds: List<String>): List<ActiveMedicationEntity> {
            val set = prescriptionIds.toSet()
            return items.value.values
                .filter { it.prescriptionId in set || (it.prescriptionId.isEmpty() && it.id in set) }
                .sortedBy { it.id }
        }

        override suspend fun upsertSchedules(items: List<DoseScheduleEntity>) {
            schedules.update { current ->
                current.toMutableMap().apply { items.forEach { put(it.id, it) } }
            }
        }

        override suspend fun updateSchedules(items: List<DoseScheduleEntity>) {
            schedules.update { current ->
                current.toMutableMap().apply {
                    items.forEach { item ->
                        if (item.id in this) put(item.id, item)
                    }
                }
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

    @Test
    fun takeTimelineSlotCascadeShiftsSubsequentPendingDosesAndSyncsExactRemainingDoses() = runTest {
        val repo = RoomMedicationRepository(FakeMedicationDao())
        val drug = DrugSummary("1", "항생제", "C1", "아목시실린", "항생제", "염증 완화")
        // 1일 3회 (최소 간격 5h = 300m): 12:30, 18:30, 22:00
        val slot1 = 12 * 60L + 30L
        val slot2 = 18 * 60L + 30L
        val slot3 = 22 * 60L
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = "rx-cascade-0",
                    prescriptionId = "rx-cascade",
                    drug = drug,
                    remainingDoses = 3,
                    totalDoses = 3,
                    dailyCount = 3,
                    nextAlarmEpochMinute = slot1,
                ),
            ),
            alarmEpochMinutes = listOf(slot1, slot2, slot3),
        )

        // Take slot1 very late at 16:00 -> slot2 shifts 18:30 -> 21:00, and slot3 cascades 22:00 -> 26:00 (02:00)
        val outcome = repo.takeTimelineSlot(scheduledEpochMinute = slot1, takenAtEpochMinute = 16 * 60L)
        assertEquals(1, outcome.takenScheduleCount)
        assertTrue(outcome.shiftedAlarm)
        assertEquals(mapOf("rx-cascade" to 21 * 60L), outcome.shiftedAlarms)

        val window = repo.loadInitialTimelineWindow(pageSize = 20)
        val pendingMinutes = window.slots.filterNot { it.isAllTaken }.map { it.scheduledEpochMinute }
        assertEquals(listOf(21 * 60L, 26 * 60L), pendingMinutes)

        val meds = repo.getActiveMedications()
        assertEquals(2, meds.single().remainingDoses)
        assertEquals(21 * 60L, meds.single().nextAlarmEpochMinute)
    }

    @Test
    fun mixedTakenAndPendingSlotExposesOnlyPendingDrugs() = runTest {
        val repo = RoomMedicationRepository(FakeMedicationDao())
        val takenDrug = DrugSummary("1", "이미먹은약", "C1", "성분1", "감기", "완화")
        val pendingDrug = DrugSummary("2", "아직안먹은약", "C2", "성분2", "영양제", "보조")
        val sharedSlot = 12 * 60L + 30L

        // rx-taken already completed (remainingDoses = 0) at sharedSlot
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = "rx-taken-0",
                    prescriptionId = "rx-taken",
                    drug = takenDrug,
                    remainingDoses = 0,
                    totalDoses = 1,
                    dailyCount = 1,
                    nextAlarmEpochMinute = sharedSlot,
                ),
            ),
            alarmEpochMinutes = listOf(sharedSlot),
        )
        // rx-pending still pending at the exact same sharedSlot
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = "rx-pending-0",
                    prescriptionId = "rx-pending",
                    drug = pendingDrug,
                    remainingDoses = 1,
                    totalDoses = 1,
                    dailyCount = 1,
                    nextAlarmEpochMinute = sharedSlot,
                ),
            ),
            alarmEpochMinutes = listOf(sharedSlot),
        )

        val window = repo.loadInitialTimelineWindow(pageSize = 20)
        val slot = window.slots.single()
        assertFalse(slot.isAllTaken)
        assertEquals(listOf("아직안먹은약"), slot.drugs.map { it.name })
    }

    @Test
    fun completedTimelineWithOverTwentySlotsPagesOlderHistoryCorrectly() = runTest {
        val repo = RoomMedicationRepository(FakeMedicationDao())
        val drug = DrugSummary("1", "완료약", "C1", "성분1", "감기", "완화")
        val alarms25 = (0 until 25).map { idx -> 50_000L + idx * 360L }

        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = "rx-done-0",
                    prescriptionId = "rx-done",
                    drug = drug,
                    remainingDoses = 0,
                    totalDoses = 25,
                    dailyCount = 3,
                    nextAlarmEpochMinute = alarms25.last(),
                ),
            ),
            alarmEpochMinutes = alarms25,
        )

        val initial = repo.loadInitialTimelineWindow(pageSize = 20)
        assertEquals(20, initial.slots.size)
        assertTrue(initial.hasMoreOlder)
        assertFalse(initial.hasMoreNewer)
        assertTrue(initial.slots.all { it.isAllTaken })

        val older = repo.loadOlderTimelinePage(beforeEpochMinute = initial.slots.first().scheduledEpochMinute, limit = 20)
        assertEquals(5, older.slots.size)
        assertFalse(older.hasMoreOlder)
    }
}
