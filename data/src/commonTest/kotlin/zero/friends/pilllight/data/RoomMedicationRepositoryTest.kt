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
import zero.friends.pilllight.data.source.entity.BagFolderEntity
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

        override suspend fun getPendingSchedulesForPrescriptions(
            prescriptionIds: List<String>,
        ): List<DoseScheduleEntity> {
            val rxSet = prescriptionIds.toSet()
            return schedules.value.values
                .filter { it.prescriptionId in rxSet && it.status == DoseScheduleStatus.PENDING.name }
                .sortedWith(compareBy({ it.scheduledEpochMinute }, { it.doseNumber }, { it.id }))
        }

        override suspend fun getUpcomingPendingSlotMinutes(fromMinute: Long, limit: Int): List<Long> =
            schedules.value.values
                .filter { it.status == DoseScheduleStatus.PENDING.name && it.scheduledEpochMinute >= fromMinute }
                .map { it.scheduledEpochMinute }
                .distinct()
                .sorted()
                .take(limit)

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

        private val folders = MutableStateFlow<Map<String, BagFolderEntity>>(emptyMap())

        override fun observeFolders(): Flow<List<BagFolderEntity>> =
            folders.map { it.values.sortedWith(compareBy({ f -> f.sortOrder }, { f -> f.createdAtEpochMinute })) }

        override suspend fun getFolders(): List<BagFolderEntity> =
            folders.value.values.sortedWith(compareBy({ it.sortOrder }, { it.createdAtEpochMinute }))

        override suspend fun upsertFolder(folder: BagFolderEntity) {
            folders.update { it + (folder.id to folder) }
        }

        override suspend fun renameFolder(folderId: String, newName: String) {
            folders.update { current ->
                val target = current[folderId] ?: return@update current
                current + (folderId to target.copy(name = newName))
            }
        }

        override suspend fun deleteFolderById(folderId: String) {
            folders.update { it - folderId }
        }

        override suspend fun clearFolderId(folderId: String) {
            items.update { current ->
                current.mapValues { (_, v) -> if (v.folderId == folderId) v.copy(folderId = null) else v }
            }
        }

        override suspend fun clearOriginalFolderId(folderId: String) {
            items.update { current ->
                current.mapValues { (_, v) -> if (v.originalFolderId == folderId) v.copy(originalFolderId = null) else v }
            }
        }

        override suspend fun deletePendingSchedulesForPrescriptions(prescriptionIds: List<String>) {
            val rxSet = prescriptionIds.toSet()
            schedules.update { current ->
                current.filterValues { !(it.prescriptionId in rxSet && it.status == DoseScheduleStatus.PENDING.name) }
            }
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
            bagTitle = "내과 처방약",
            cardGroupId = "group-100",
            folderId = "folder-cold",
            originalFolderId = "folder-orig",
            sortOrder = 7,
            alarmEnabled = false,
            lastTakenAtEpochMinute = 28_999_900L,
            completedAtEpochMinute = 29_000_100L,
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

    @Test
    fun folderCreateDeleteAndCrossFolderMergeWithAutoGraduationWorkCorrectly() = runTest {
        val repo = RoomMedicationRepository(FakeMedicationDao())
        val cold = DrugSummary("1", "코대원정", "C1", "아세트아미노펜", "감기", "완화")
        val omega = DrugSummary("2", "오메가3", "C2", "오메가3", "영양제", "혈행 개선")

        val morning = 24 * 60L + 8 * 60L
        val nextMorning = 48 * 60L + 8 * 60L
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = "rx-cold-0",
                    prescriptionId = "rx-cold",
                    drug = cold,
                    remainingDoses = 1,
                    totalDoses = 1,
                    dailyCount = 3,
                    nextAlarmEpochMinute = morning,
                    bagTitle = "내과 감기약",
                ),
            ),
            alarmEpochMinutes = listOf(morning),
        )
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = "rx-omega-0",
                    prescriptionId = "rx-omega",
                    drug = omega,
                    remainingDoses = 2,
                    totalDoses = 2,
                    dailyCount = 1,
                    nextAlarmEpochMinute = morning + 30L,
                    bagTitle = "매일 아침 영양제",
                ),
            ),
            alarmEpochMinutes = listOf(morning + 30L, nextMorning + 30L),
        )

        val fCold = repo.createFolder("처방약", listOf("rx-cold"), nowEpochMinute = 100L)
        val fSupp = repo.createFolder("영양제", listOf("rx-omega"), nowEpochMinute = 101L)

        // Merge rx-omega (영양제) onto rx-cold (처방약) -> merged card adopts target folder (처방약)
        repo.mergeCardGroups(sourceGroupId = "rx-omega", targetGroupId = "rx-cold")
        val merged = repo.getActiveMedications()
        assertEquals(fCold.id, merged.first { it.prescriptionId == "rx-omega" }.folderId)
        assertEquals(fSupp.id, merged.first { it.prescriptionId == "rx-omega" }.originalFolderId)
        assertEquals("rx-cold", merged.first { it.prescriptionId == "rx-omega" }.cardGroupId)

        // Taking the unified morning slot finishes rx-cold (0 remaining) -> rx-omega auto-returns to 영양제!
        repo.takeTimelineSlot(scheduledEpochMinute = morning, takenAtEpochMinute = morning)
        val afterGrad = repo.getActiveMedications()
        val coldAfter = afterGrad.first { it.prescriptionId == "rx-cold" }
        val omegaAfter = afterGrad.first { it.prescriptionId == "rx-omega" }
        assertTrue(coldAfter.isCompleted)
        assertFalse(omegaAfter.isCompleted)
        assertEquals("", omegaAfter.cardGroupId)
        assertEquals(fSupp.id, omegaAfter.folderId)

        // Deleting 영양제 folder keeps rx-omega safe in 전체 (folderId == null)
        repo.deleteFolder(fSupp.id)
        val afterDelete = repo.getActiveMedications().first { it.prescriptionId == "rx-omega" }
        assertEquals(null, afterDelete.folderId)
    }

    @Test
    fun mergeCardGroupsUsesLocalTimezoneOffsetSoKstLunchAndDinnerDoNotCollide() = runTest {
        val dao = FakeMedicationDao()
        val repo = RoomMedicationRepository(dao)
        val drugA = DrugSummary("1", "감기약", "C1", "성분1", "감기", "완화")
        val drugB = DrugSummary("2", "위장약", "C2", "성분2", "위장", "보호")

        // KST = UTC+9 (+540 min). Day 20000 KST 00:00 = 20000*1440 - 540 UTC.
        val kstOffset = 540L
        val kstMidnightUtc = 20_000L * 1440L - kstOffset
        val targetLunch = kstMidnightUtc + 12 * 60L + 30L // 12:30 KST = 03:30 UTC
        val targetDinner = kstMidnightUtc + 18 * 60L + 30L // 18:30 KST = 09:30 UTC
        val sourceLunch = kstMidnightUtc + 13 * 60L // 13:00 KST = 04:00 UTC
        val sourceDinner = kstMidnightUtc + 19 * 60L // 19:00 KST = 10:00 UTC

        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(id = "rx-a", prescriptionId = "rx-a", drug = drugA, remainingDoses = 2, totalDoses = 2, dailyCount = 2, nextAlarmEpochMinute = targetLunch),
            ),
            alarmEpochMinutes = listOf(targetLunch, targetDinner),
        )
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(id = "rx-b", prescriptionId = "rx-b", drug = drugB, remainingDoses = 2, totalDoses = 2, dailyCount = 2, nextAlarmEpochMinute = sourceLunch),
            ),
            alarmEpochMinutes = listOf(sourceLunch, sourceDinner),
        )

        repo.mergeCardGroups(sourceGroupId = "rx-b", targetGroupId = "rx-a", localUtcOffsetMinutes = kstOffset)

        val sourceSchedules = dao.getPendingSchedulesForPrescription("rx-b").map { it.scheduledEpochMinute }
        assertEquals(listOf(targetLunch, targetDinner), sourceSchedules)
    }

    @Test
    fun mergeCardGroupsRejectsMixingAlarmPrescriptionWithPrnOtc() = runTest {
        val repo = RoomMedicationRepository(FakeMedicationDao())
        val rxDrug = DrugSummary("1", "감기약", "C1", "성분1", "감기", "완화")
        val otcDrug = DrugSummary("2", "타이레놀", "C2", "아세트아미노펜", "해열진통", "완화")

        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(id = "rx-1", prescriptionId = "rx-1", drug = rxDrug, remainingDoses = 3, totalDoses = 3, dailyCount = 3, nextAlarmEpochMinute = 10_000L),
            ),
            alarmEpochMinutes = listOf(10_000L, 10_360L, 10_720L),
        )
        repo.registerPrnMedication(
            ActiveMedication(
                id = "prn-1",
                prescriptionId = "prn-1",
                drug = otcDrug,
                remainingDoses = 0,
                totalDoses = 0,
                dailyCount = 0,
                nextAlarmEpochMinute = Long.MAX_VALUE,
                alarmEnabled = false,
            ),
        )

        repo.mergeCardGroups(sourceGroupId = "prn-1", targetGroupId = "rx-1")

        val prnAfter = repo.getActiveMedications().first { it.prescriptionId == "prn-1" }
        assertEquals("", prnAfter.cardGroupId)
        assertFalse(prnAfter.alarmEnabled)
    }
}
