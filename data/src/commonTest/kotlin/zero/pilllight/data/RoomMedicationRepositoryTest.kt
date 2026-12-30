package zero.pilllight.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.AddDrugToBagOutcome
import zero.pilllight.core.model.AppThemeMode
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.DosageSchedule
import zero.pilllight.core.model.DoseRecurrence
import zero.pilllight.core.model.DoseScheduleStatus
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.FolderId
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.RemoveDrugFromBagOutcome
import zero.pilllight.core.model.RestoreBagSchedule
import zero.pilllight.core.model.ScheduleDuration
import zero.pilllight.core.model.UtcOffsetMinutes
import zero.pilllight.data.source.dao.MedicationDao
import zero.pilllight.data.source.entity.ActiveMedicationEntity
import zero.pilllight.data.source.entity.AppMetaEntity
import zero.pilllight.data.source.entity.BagFolderEntity
import zero.pilllight.data.source.entity.DoseScheduleEntity
import zero.pilllight.data.source.entity.toEntity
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

        override suspend fun getSchedulesInRange(startInclusive: Long, endExclusive: Long): List<DoseScheduleEntity> =
            schedules.value.values
                .filter { it.scheduledEpochMinute >= startInclusive && it.scheduledEpochMinute < endExclusive }
                .sortedWith(compareBy({ it.scheduledEpochMinute }, { it.doseNumber }, { it.id }))

        override suspend fun queryDistinctSlotMinutesInRange(startInclusive: Long, endExclusive: Long): List<Long> =
            schedules.value.values
                .filter { it.scheduledEpochMinute >= startInclusive && it.scheduledEpochMinute < endExclusive }
                .map { it.scheduledEpochMinute }
                .distinct()
                .sorted()

        override suspend fun getPendingSchedulesAt(slotMinute: Long): List<DoseScheduleEntity> =
            schedules.value.values
                .filter { it.scheduledEpochMinute == slotMinute && it.status == DoseScheduleStatus.PENDING.name }
                .sortedBy { it.id }

        override suspend fun getTakenSchedulesAt(slotMinute: Long): List<DoseScheduleEntity> =
            schedules.value.values
                .filter { it.scheduledEpochMinute == slotMinute && it.status == DoseScheduleStatus.TAKEN.name }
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

        override suspend fun getDistinctPendingSlotMinutesForPrescriptions(
            prescriptionIds: List<String>,
        ): List<Long> {
            val rxSet = prescriptionIds.toSet()
            return schedules.value.values
                .filter { it.prescriptionId in rxSet && it.status == DoseScheduleStatus.PENDING.name }
                .map { it.scheduledEpochMinute }
                .distinct()
                .sorted()
        }

        override suspend fun getTakenSchedulesForPrescriptions(
            prescriptionIds: List<String>,
        ): List<DoseScheduleEntity> {
            val rxSet = prescriptionIds.toSet()
            return schedules.value.values
                .filter { it.prescriptionId in rxSet && it.status == DoseScheduleStatus.TAKEN.name }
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

        override fun observeTotalMedicationCount(): Flow<Int> = items.map { it.size }

        override fun observeFolderCount(): Flow<Int> = folders.map { it.size }

        override fun observeStreakDays(): Flow<Int?> = meta.map { it?.streakDays }

        override suspend fun getStreakDays(): Int? = meta.value?.streakDays

        override suspend fun incrementStreakAtomic() {
            meta.update { current ->
                val prev = current ?: AppMetaEntity()
                prev.copy(streakDays = prev.streakDays + 1)
            }
        }

        override fun observeThemeModeRaw(): Flow<String?> = meta.map { it?.themeMode }

        override suspend fun getThemeModeRaw(): String? = meta.value?.themeMode

        override suspend fun upsertThemeModeAtomic(themeMode: String) {
            meta.update { current ->
                val prev = current ?: AppMetaEntity()
                prev.copy(themeMode = themeMode)
            }
        }

        override suspend fun deleteAllSchedules() {
            schedules.value = emptyMap()
        }

        override suspend fun deleteAllMedications() {
            items.value = emptyMap()
        }

        override suspend fun deleteAllFolders() {
            folders.value = emptyMap()
        }

        override suspend fun deleteAllDurRules() = Unit

        override suspend fun resetStreakDaysAtomic() {
            meta.update { current ->
                current?.copy(streakDays = 0)
            }
        }

        override fun observeAppMeta(): Flow<AppMetaEntity?> = meta

        override suspend fun getAppMeta(): AppMetaEntity? = meta.value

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

        override suspend fun deleteAllSchedulesForPrescriptions(prescriptionIds: List<String>) {
            val rxSet = prescriptionIds.toSet()
            schedules.update { current ->
                current.filterValues { it.prescriptionId !in rxSet }
            }
        }

        override suspend fun deleteMedicationsByIds(medicationIds: List<String>) {
            val idSet = medicationIds.toSet()
            items.update { current ->
                current.filterValues { it.id !in idSet }
            }
        }

        override suspend fun getActiveMedicationsInCardGroup(cardGroupId: String): List<ActiveMedicationEntity> =
            items.value.values
                .filter { med ->
                    med.completedAtEpochMinute == null &&
                        !(med.alarmEnabled && med.totalDoses > 0 && med.remainingDoses <= 0) && (
                        med.cardGroupId == cardGroupId ||
                            (
                                med.cardGroupId.isEmpty() && (
                                    med.prescriptionId == cardGroupId ||
                                        (med.prescriptionId.isEmpty() && med.id == cardGroupId)
                                    )
                                )
                        )
                }
                .sortedWith(
                    compareByDescending<ActiveMedicationEntity> { it.alarmEnabled }
                        .thenBy { it.sortOrder }
                        .thenBy { it.nextAlarmEpochMinute }
                        .thenBy { it.prescriptionId.ifBlank { it.id } }
                        .thenBy { it.id },
                )

        override suspend fun existsMedicationId(id: String): Boolean = id in items.value

        override suspend fun countTakenSchedules(prescriptionId: String): Int =
            schedules.value.values.count {
                it.prescriptionId == prescriptionId && it.status == DoseScheduleStatus.TAKEN.name
            }

        override suspend fun getScheduleStatsForPrescriptions(
            prescriptionIds: List<String>,
        ): List<zero.pilllight.data.source.dao.PrescriptionScheduleStats> {
            val rxSet = prescriptionIds.toSet()
            return schedules.value.values
                .filter { it.prescriptionId in rxSet }
                .groupBy { it.prescriptionId }
                .map { (rxId, rows) ->
                    val pending = rows.filter { it.status == DoseScheduleStatus.PENDING.name }
                    val taken = rows.filter { it.status == DoseScheduleStatus.TAKEN.name }
                    zero.pilllight.data.source.dao.PrescriptionScheduleStats(
                        prescriptionId = rxId,
                        pendingCount = pending.size,
                        minPendingEpochMinute = pending.minOfOrNull { it.scheduledEpochMinute },
                        maxScheduledEpochMinute = rows.maxOfOrNull { it.scheduledEpochMinute },
                        maxDoseNumber = rows.maxOfOrNull { it.doseNumber },
                        maxTakenAtEpochMinute = taken.maxOfOrNull {
                            it.takenAtEpochMinute ?: it.scheduledEpochMinute
                        },
                    )
                }
        }

        fun allSchedules(): List<DoseScheduleEntity> = schedules.value.values.toList()
    }

    @Test
    fun themeModePersistenceFallbackAndClearAllMedicationDataPreservesTheme() = runTest {
        val dao = FakeMedicationDao()
        val repo = RoomMedicationRepository(dao)

        assertEquals(AppThemeMode.SYSTEM, repo.getThemeMode())
        assertEquals(AppThemeMode.SYSTEM, repo.observeThemeMode().first())
        assertEquals(0, repo.observeStoredMedicationCount().first())
        assertEquals(0, repo.observeStoredFolderCount().first())

        // Corrupt raw value safely falls back to SYSTEM
        dao.upsertMeta(AppMetaEntity(streakDays = 4, themeMode = "UNKNOWN_MODE"))
        assertEquals(AppThemeMode.SYSTEM, repo.getThemeMode())
        assertEquals(4, repo.getStreakDays())

        // Theme updates preserve streak and streak updates preserve theme
        repo.updateThemeMode(AppThemeMode.DARK)
        assertEquals(AppThemeMode.DARK, repo.getThemeMode())
        assertEquals(4, repo.getStreakDays())
        assertEquals(5, repo.incrementStreakDays())
        assertEquals(AppThemeMode.DARK, repo.getThemeMode())

        val med = ActiveMedication(
            id = MedicationId("rx-theme-1"),
            prescriptionId = PrescriptionId("rx-theme"),
            drug = DrugSummary(ItemSeq("1"), "타이레놀정"),
            schedule = DosageSchedule.Scheduled(1, 2, 2, EpochMinute(10_000L)),
        )
        repo.registerPrescriptionSchedule(listOf(med), listOf(EpochMinute(10_000L), EpochMinute(11_440L)))
        repo.createFolder("상비", listOf(CardGroupId("rx-theme")), EpochMinute(9_000L))
        assertEquals(1, repo.observeStoredMedicationCount().first())
        assertEquals(1, repo.observeStoredFolderCount().first())

        repo.clearAllMedicationData()

        assertEquals(0, repo.observeStoredMedicationCount().first())
        assertEquals(0, repo.observeStoredFolderCount().first())
        assertEquals(0, repo.getStreakDays())
        assertEquals(AppThemeMode.DARK, repo.getThemeMode())
    }

    @Test
    fun entityRoundTripPreservesAllDomainFieldsIncludingImageAndRevision() {
        val original = ActiveMedication(
            id = MedicationId("rx-100"),
            prescriptionId = PrescriptionId("rx-100"),
            mealRelation = "식후 30분",
            drug = DrugSummary(
                itemSeq = ItemSeq("202100002"),
                name = "타이레놀8시간이알서방정",
                ingredientCode = IngredientCode("INGR_ACET"),
                ingredientName = "아세트아미노펜",
                efficacyGroup = "해열진통",
                oneLineEfficacy = "8시간 지속 통증 완화",
                cautionTag = "쪼개 먹기 금지",
                isExtendedRelease = true,
                pillImageUrl = "https://nedrug.mfds.go.kr/pbp/cmn/itemImageDownload/example",
                catalogRevision = "20261220",
            ),
            schedule = DosageSchedule.Scheduled(
                dailyCount = 3,
                remainingDoses = 5,
                totalDoses = 9,
                nextAlarmAt = EpochMinute(29_000_000L),
            ),
            syncedAt = EpochMinute(28_999_500L),
            bagTitle = "내과 처방약",
            cardGroupId = CardGroupId("group-100"),
            folderId = FolderId("folder-cold"),
            originalFolderId = FolderId("folder-orig"),
            sortOrder = 7,
            lastTakenAt = EpochMinute(28_999_900L),
            completedAt = EpochMinute(29_000_100L),
        )

        assertEquals(original, original.toEntity().toDomain())

        val prnOriginal = original.copy(
            id = MedicationId("prn-100"),
            prescriptionId = PrescriptionId("prn-100"),
            schedule = DosageSchedule.AsNeeded,
        )
        val prnEntity = prnOriginal.toEntity()
        assertFalse(prnEntity.alarmEnabled)
        assertEquals(Long.MAX_VALUE, prnEntity.nextAlarmEpochMinute)
        assertEquals(prnOriginal, prnEntity.toDomain())
    }

    @Test
    fun timelineWindowSupportsBidirectionalTwentySlotCursorPagingAndSameTimeMerge() = runTest {
        val repo = RoomMedicationRepository(FakeMedicationDao())
        val coldDrug = DrugSummary(ItemSeq("1"), "감기약", IngredientCode("C1"), "성분1", "감기", "완화")
        val vitaminDrug = DrugSummary(ItemSeq("2"), "비타민D", IngredientCode("C2"), "비타민D", "영양제", "뼈 건강")

        val baseMinute = 100_000L
        val alarms55 = (0 until 55).map { idx -> EpochMinute(baseMinute + idx * 360L) }
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-cold-0"),
                    prescriptionId = PrescriptionId("rx-cold"),
                    drug = coldDrug,
                    schedule = DosageSchedule.Scheduled(
                        dailyCount = 3,
                        remainingDoses = 30,
                        totalDoses = 55,
                        nextAlarmAt = alarms55[25],
                    ),
                ),
            ),
            alarmEpochMinutes = alarms55,
            mealRelation = "식후 30분",
        )
        // Add a supplement sharing the exact same active slot timestamp (alarms55[25])
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-vit-0"),
                    prescriptionId = PrescriptionId("rx-vit"),
                    drug = vitaminDrug,
                    schedule = DosageSchedule.Scheduled(
                        dailyCount = 1,
                        remainingDoses = 1,
                        totalDoses = 1,
                        nextAlarmAt = alarms55[25],
                    ),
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
        val activeSlot = initial.slots.first { it.scheduledAt == alarms55[25] }
        assertEquals(setOf("감기약", "비타민D"), activeSlot.drugs.map { it.name }.toSet())

        val older1 = repo.loadOlderTimelinePage(before = initial.slots.first().scheduledAt, limit = 20)
        assertEquals(15, older1.slots.size)
        assertFalse(older1.hasMoreOlder)

        val newer1 = repo.loadNewerTimelinePage(after = initial.slots.last().scheduledAt, limit = 20)
        assertEquals(20, newer1.slots.size)
        assertFalse(newer1.hasMoreNewer)
    }

    @Test
    fun repositoryObservesSortedMedicationsAndIncrementsStreakAtomically() = runTest {
        val repo = RoomMedicationRepository(FakeMedicationDao())
        assertEquals(0, repo.getStreakDays())
        assertEquals(0, repo.observeStreakDays().first())

        val later = ActiveMedication(
            id = MedicationId("med-later"),
            drug = DrugSummary(ItemSeq("1"), "저녁약", IngredientCode("C1"), "성분1", "그룹1", "효능1"),
            schedule = DosageSchedule.Scheduled(dailyCount = 1, remainingDoses = 3, totalDoses = 3, nextAlarmAt = EpochMinute(2000L)),
        )
        val earlier = ActiveMedication(
            id = MedicationId("med-earlier"),
            drug = DrugSummary(ItemSeq("2"), "아침약", IngredientCode("C2"), "성분2", "그룹2", "효능2"),
            schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 6, totalDoses = 9, nextAlarmAt = EpochMinute(1000L)),
        )

        val prn = ActiveMedication(
            id = MedicationId("med-prn"),
            drug = DrugSummary(ItemSeq("3"), "상비약", IngredientCode("C3"), "성분3", "그룹3", "효능3"),
            schedule = DosageSchedule.AsNeeded,
        )

        repo.addMedications(listOf(prn, later, earlier))
        val observed = repo.observeActiveMedications().first()
        assertEquals(
            listOf(MedicationId("med-earlier"), MedicationId("med-later"), MedicationId("med-prn")),
            observed.map { it.id },
        )

        assertEquals(1, repo.incrementStreakDays())
        assertEquals(2, repo.incrementStreakDays())
        assertEquals(2, repo.observeStreakDays().first())
    }

    @Test
    fun seededCatalogProvidesKnownContraindicationAndDrugs() = runTest {
        val catalog = SeededDrugCatalogRepository()
        assertTrue(catalog.getAllDrugs().isNotEmpty())
        assertTrue((IngredientCode("INGR_ASPI") to IngredientCode("INGR_IBUP")) in catalog.getContraindicationPairs())
    }

    @Test
    fun takeTimelineSlotCascadeShiftsSubsequentPendingDosesAndSyncsExactRemainingDoses() = runTest {
        val repo = RoomMedicationRepository(FakeMedicationDao())
        val drug = DrugSummary(ItemSeq("1"), "항생제", IngredientCode("C1"), "아목시실린", "항생제", "염증 완화")
        // 1일 3회 (최소 간격 5h = 300m): 12:30, 18:30, 22:00
        val slot1 = EpochMinute(12 * 60L + 30L)
        val slot2 = EpochMinute(18 * 60L + 30L)
        val slot3 = EpochMinute(22 * 60L)
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-cascade-0"),
                    prescriptionId = PrescriptionId("rx-cascade"),
                    drug = drug,
                    schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 3, totalDoses = 3, nextAlarmAt = slot1),
                ),
            ),
            alarmEpochMinutes = listOf(slot1, slot2, slot3),
        )

        // Take slot1 very late at 16:00 -> slot2 shifts 18:30 -> 21:00, and slot3 cascades 22:00 -> 26:00 (02:00)
        val outcome = repo.takeTimelineSlot(scheduledAt = slot1, takenAt = EpochMinute(16 * 60L))
        assertEquals(1, outcome.takenScheduleCount)
        assertTrue(outcome.shiftedAlarm)
        assertEquals(mapOf(PrescriptionId("rx-cascade") to EpochMinute(21 * 60L)), outcome.shiftedAlarms)

        val window = repo.loadInitialTimelineWindow(pageSize = 20)
        val pendingMinutes = window.slots.filterNot { it.isAllTaken }.map { it.scheduledAt }
        assertEquals(listOf(EpochMinute(21 * 60L), EpochMinute(26 * 60L)), pendingMinutes)

        val sched = repo.getActiveMedications().single().scheduledOrNull!!
        assertEquals(2, sched.remainingDoses)
        assertEquals(EpochMinute(21 * 60L), sched.nextAlarmAt)
    }

    @Test
    fun mixedTakenAndPendingSlotExposesOnlyPendingDrugs() = runTest {
        val repo = RoomMedicationRepository(FakeMedicationDao())
        val takenDrug = DrugSummary(ItemSeq("1"), "이미먹은약", IngredientCode("C1"), "성분1", "감기", "완화")
        val pendingDrug = DrugSummary(ItemSeq("2"), "아직안먹은약", IngredientCode("C2"), "성분2", "영양제", "보조")
        val sharedSlot = EpochMinute(12 * 60L + 30L)

        // rx-taken already completed (remainingDoses = 0) at sharedSlot
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-taken-0"),
                    prescriptionId = PrescriptionId("rx-taken"),
                    drug = takenDrug,
                    schedule = DosageSchedule.Scheduled(dailyCount = 1, remainingDoses = 0, totalDoses = 1, nextAlarmAt = sharedSlot),
                ),
            ),
            alarmEpochMinutes = listOf(sharedSlot),
        )
        // rx-pending still pending at the exact same sharedSlot
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-pending-0"),
                    prescriptionId = PrescriptionId("rx-pending"),
                    drug = pendingDrug,
                    schedule = DosageSchedule.Scheduled(dailyCount = 1, remainingDoses = 1, totalDoses = 1, nextAlarmAt = sharedSlot),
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
        val drug = DrugSummary(ItemSeq("1"), "완료약", IngredientCode("C1"), "성분1", "감기", "완화")
        val alarms25 = (0 until 25).map { idx -> EpochMinute(50_000L + idx * 360L) }

        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-done-0"),
                    prescriptionId = PrescriptionId("rx-done"),
                    drug = drug,
                    schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 0, totalDoses = 25, nextAlarmAt = alarms25.last()),
                ),
            ),
            alarmEpochMinutes = alarms25,
        )

        val initial = repo.loadInitialTimelineWindow(pageSize = 20)
        assertEquals(20, initial.slots.size)
        assertTrue(initial.hasMoreOlder)
        assertFalse(initial.hasMoreNewer)
        assertTrue(initial.slots.all { it.isAllTaken })

        val older = repo.loadOlderTimelinePage(before = initial.slots.first().scheduledAt, limit = 20)
        assertEquals(5, older.slots.size)
        assertFalse(older.hasMoreOlder)
    }

    @Test
    fun folderCreateDeleteAndCrossFolderMergeWithAutoGraduationWorkCorrectly() = runTest {
        val repo = RoomMedicationRepository(FakeMedicationDao())
        val cold = DrugSummary(ItemSeq("1"), "코대원정", IngredientCode("C1"), "아세트아미노펜", "감기", "완화")
        val omega = DrugSummary(ItemSeq("2"), "오메가3", IngredientCode("C2"), "오메가3", "영양제", "혈행 개선")

        val morning = EpochMinute(24 * 60L + 8 * 60L)
        val nextMorning = EpochMinute(48 * 60L + 8 * 60L)
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-cold-0"),
                    prescriptionId = PrescriptionId("rx-cold"),
                    drug = cold,
                    schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 1, totalDoses = 1, nextAlarmAt = morning),
                    bagTitle = "내과 감기약",
                ),
            ),
            alarmEpochMinutes = listOf(morning),
        )
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-omega-0"),
                    prescriptionId = PrescriptionId("rx-omega"),
                    drug = omega,
                    schedule = DosageSchedule.Scheduled(dailyCount = 1, remainingDoses = 2, totalDoses = 2, nextAlarmAt = morning + 30L),
                    bagTitle = "매일 아침 영양제",
                ),
            ),
            alarmEpochMinutes = listOf(morning + 30L, nextMorning + 30L),
        )

        val fCold = repo.createFolder("처방약", listOf(CardGroupId("rx-cold")), now = EpochMinute(100L))
        val fSupp = repo.createFolder("영양제", listOf(CardGroupId("rx-omega")), now = EpochMinute(101L))

        // Merge rx-omega (영양제) onto rx-cold (처방약) -> merged card adopts target folder (처방약)
        repo.mergeCardGroups(sourceGroupId = CardGroupId("rx-omega"), targetGroupId = CardGroupId("rx-cold"))
        val merged = repo.getActiveMedications()
        assertEquals(fCold.id, merged.first { it.prescriptionId == PrescriptionId("rx-omega") }.folderId)
        assertEquals(fSupp.id, merged.first { it.prescriptionId == PrescriptionId("rx-omega") }.originalFolderId)
        assertEquals(CardGroupId("grp-rx-cold"), merged.first { it.prescriptionId == PrescriptionId("rx-omega") }.cardGroupId)

        // Taking the unified morning slot finishes rx-cold (0 remaining) -> rx-omega auto-returns to 영양제!
        repo.takeTimelineSlot(scheduledAt = morning, takenAt = morning)
        val afterGrad = repo.getActiveMedications()
        val coldAfter = afterGrad.first { it.prescriptionId == PrescriptionId("rx-cold") }
        val omegaAfter = afterGrad.first { it.prescriptionId == PrescriptionId("rx-omega") }
        assertTrue(coldAfter.isCompleted)
        assertFalse(omegaAfter.isCompleted)
        assertEquals(CardGroupId(""), omegaAfter.cardGroupId)
        assertEquals(fSupp.id, omegaAfter.folderId)

        // Deleting 영양제 folder keeps rx-omega safe in 전체 (folderId == null)
        repo.deleteFolder(fSupp.id)
        val afterDelete = repo.getActiveMedications().first { it.prescriptionId == PrescriptionId("rx-omega") }
        assertEquals(null, afterDelete.folderId)
    }

    @Test
    fun mergeCardGroupsUsesLocalTimezoneOffsetSoKstLunchAndDinnerDoNotCollide() = runTest {
        val dao = FakeMedicationDao()
        val repo = RoomMedicationRepository(dao)
        val drugA = DrugSummary(ItemSeq("1"), "감기약", IngredientCode("C1"), "성분1", "감기", "완화")
        val drugB = DrugSummary(ItemSeq("2"), "위장약", IngredientCode("C2"), "성분2", "위장", "보호")

        // KST = UTC+9 (+540 min). Day 20000 KST 00:00 = 20000*1440 - 540 UTC.
        val kstOffset = UtcOffsetMinutes(540L)
        val kstMidnightUtc = EpochMinute(20_000L * 1440L - kstOffset.value)
        val targetLunch = kstMidnightUtc + (12 * 60L + 30L)
        val targetDinner = kstMidnightUtc + (18 * 60L + 30L)
        val sourceLunch = kstMidnightUtc + (13 * 60L)
        val sourceDinner = kstMidnightUtc + (19 * 60L)

        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-a"),
                    prescriptionId = PrescriptionId("rx-a"),
                    drug = drugA,
                    schedule = DosageSchedule.Scheduled(dailyCount = 2, remainingDoses = 2, totalDoses = 2, nextAlarmAt = targetLunch),
                ),
            ),
            alarmEpochMinutes = listOf(targetLunch, targetDinner),
        )
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-b"),
                    prescriptionId = PrescriptionId("rx-b"),
                    drug = drugB,
                    schedule = DosageSchedule.Scheduled(dailyCount = 2, remainingDoses = 2, totalDoses = 2, nextAlarmAt = sourceLunch),
                ),
            ),
            alarmEpochMinutes = listOf(sourceLunch, sourceDinner),
        )

        repo.mergeCardGroups(sourceGroupId = CardGroupId("rx-b"), targetGroupId = CardGroupId("rx-a"), localUtcOffset = kstOffset)

        val sourceSchedules = dao.getPendingSchedulesForPrescription("rx-b").map { it.scheduledEpochMinute }
        assertEquals(listOf(targetLunch.value, targetDinner.value), sourceSchedules)
    }

    @Test
    fun mergeCardGroupsRejectsMixingAlarmPrescriptionWithPrnOtc() = runTest {
        val repo = RoomMedicationRepository(FakeMedicationDao())
        val rxDrug = DrugSummary(ItemSeq("1"), "감기약", IngredientCode("C1"), "성분1", "감기", "완화")
        val otcDrug = DrugSummary(ItemSeq("2"), "타이레놀", IngredientCode("C2"), "아세트아미노펜", "해열진통", "완화")

        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-1"),
                    prescriptionId = PrescriptionId("rx-1"),
                    drug = rxDrug,
                    schedule = DosageSchedule.Scheduled(dailyCount = 3, remainingDoses = 3, totalDoses = 3, nextAlarmAt = EpochMinute(10_000L)),
                ),
            ),
            alarmEpochMinutes = listOf(EpochMinute(10_000L), EpochMinute(10_360L), EpochMinute(10_720L)),
        )
        repo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("prn-1"),
                prescriptionId = PrescriptionId("prn-1"),
                drug = otcDrug,
                schedule = DosageSchedule.AsNeeded,
            ),
        )

        repo.mergeCardGroups(sourceGroupId = CardGroupId("prn-1"), targetGroupId = CardGroupId("rx-1"))

        val prnAfter = repo.getActiveMedications().first { it.prescriptionId == PrescriptionId("prn-1") }
        assertEquals(CardGroupId(""), prnAfter.cardGroupId)
        assertFalse(prnAfter.isScheduled)
    }

    @Test
    fun updateScheduleSupportsSixTimesDailyAndPreservesTakenHistoryAndThreeBagMergeIsolation() = runTest {
        val dao = FakeMedicationDao()
        val repo = RoomMedicationRepository(dao)
        val drugA = DrugSummary(ItemSeq("1"), "약A", IngredientCode("C1"), "성분1", "내과", "완화")
        val drugB = DrugSummary(ItemSeq("2"), "약B", IngredientCode("C2"), "성분2", "내과", "완화")
        val drugC = DrugSummary(ItemSeq("3"), "약C", IngredientCode("C3"), "성분3", "내과", "완화")

        val slot1 = EpochMinute(8 * 60L)
        val slot2 = EpochMinute(12 * 60L + 30L)
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-a"),
                    prescriptionId = PrescriptionId("rx-a"),
                    drug = drugA,
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slot1),
                ),
            ),
            alarmEpochMinutes = listOf(slot1),
        )
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-b"),
                    prescriptionId = PrescriptionId("rx-b"),
                    drug = drugB,
                    schedule = DosageSchedule.Scheduled(2, 2, 2, slot1),
                ),
            ),
            alarmEpochMinutes = listOf(slot1, slot2),
        )
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-c"),
                    prescriptionId = PrescriptionId("rx-c"),
                    drug = drugC,
                    schedule = DosageSchedule.Scheduled(2, 2, 2, slot1),
                ),
            ),
            alarmEpochMinutes = listOf(slot1, slot2),
        )

        // Merge rx-b and rx-c onto rx-a -> mints grp-rx-a
        repo.mergeCardGroups(CardGroupId("rx-b"), CardGroupId("rx-a"))
        repo.mergeCardGroups(CardGroupId("rx-c"), CardGroupId("grp-rx-a"))

        // Taking slot1 completes rx-a (1/1) while rx-b and rx-c remain active in grp-rx-a (1/2 remaining)
        repo.takeTimelineSlot(scheduledAt = slot1, takenAt = slot1)
        val afterSlot1 = repo.getActiveMedications()
        assertTrue(afterSlot1.first { it.prescriptionId == PrescriptionId("rx-a") }.isCompleted)
        assertFalse(afterSlot1.first { it.prescriptionId == PrescriptionId("rx-b") }.isCompleted)
        assertEquals(CardGroupId("grp-rx-a"), afterSlot1.first { it.prescriptionId == PrescriptionId("rx-b") }.cardGroupId)

        // Permanently deleting completed rx-a MUST NOT touch active rx-b or rx-c!
        repo.deleteBagTargetPermanently(BagDetailTarget.CompletedBag(PrescriptionId("rx-a")))
        val surviving = repo.getActiveMedications()
        assertEquals(setOf(PrescriptionId("rx-b"), PrescriptionId("rx-c")), surviving.map { it.prescriptionId }.toSet())

        // Mid-course edit on grp-rx-a to 6x/day preserves prior TAKEN history while applying the new 6-dose schedule
        val sixSlots = (0 until 6).map { idx -> EpochMinute(1440L + idx * 180L) }
        val sixSpec = CustomScheduleSpec(
            startDayOffset = 1,
            dailyTimesMinuteOfDay = listOf(420, 600, 780, 960, 1140, 1320),
            totalDays = 1,
            recurrence = DoseRecurrence.Daily,
        )
        repo.updateCardGroupAlarmSchedule(
            cardGroupId = CardGroupId("grp-rx-a"),
            alarmEnabled = true,
            alarmEpochMinutes = sixSlots,
            dailyCount = 6,
            totalDoses = 6,
            mealRelation = "식후 30분",
            scheduleSpec = sixSpec,
        )
        val updatedB = repo.getActiveMedications().first { it.prescriptionId == PrescriptionId("rx-b") }
        assertEquals(6, updatedB.scheduledOrNull?.dailyCount)
        assertEquals(5, updatedB.scheduledOrNull?.remainingDoses)
        assertEquals(6, updatedB.scheduledOrNull?.totalDoses)
        assertEquals(sixSpec, updatedB.customScheduleSpec)
        val takenB = dao.getTakenSchedulesForPrescriptions(listOf("rx-b"))
        assertEquals(1, takenB.size)
        assertEquals(1, takenB.single().doseNumber)
        assertEquals(6, takenB.single().totalDoses)
        val pendingB = dao.getPendingSchedulesForPrescription("rx-b")
        assertEquals((2..6).toList(), pendingB.map { it.doseNumber })
        assertTrue(pendingB.all { it.totalDoses == 6 })
    }

    @Test
    fun mergeCardGroupsSixTimesOntoThreeTimesAlignsOneToOneWithinNinetyMinutes() = runTest {
        val dao = FakeMedicationDao()
        val repo = RoomMedicationRepository(dao)
        val kstOffset = UtcOffsetMinutes(540L)
        val kstMidnightUtc = EpochMinute(20_000L * 1440L - kstOffset.value)

        val targetSlots = listOf(8 * 60L, 12 * 60L + 30L, 18 * 60L + 30L).map { kstMidnightUtc + it }
        val sourceSlots = listOf(7 * 60L, 10 * 60L, 13 * 60L, 16 * 60L, 19 * 60L, 22 * 60L).map { kstMidnightUtc + it }

        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-3x"),
                    prescriptionId = PrescriptionId("rx-3x"),
                    drug = DrugSummary(ItemSeq("1"), "삼회약", IngredientCode("C1"), "성분1", "내과", "완화"),
                    schedule = DosageSchedule.Scheduled(3, 3, 3, targetSlots.first()),
                ),
            ),
            alarmEpochMinutes = targetSlots,
        )
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-6x"),
                    prescriptionId = PrescriptionId("rx-6x"),
                    drug = DrugSummary(ItemSeq("2"), "육회약", IngredientCode("C2"), "성분2", "내과", "완화"),
                    schedule = DosageSchedule.Scheduled(6, 6, 6, sourceSlots.first()),
                ),
            ),
            alarmEpochMinutes = sourceSlots,
        )

        repo.mergeCardGroups(
            sourceGroupId = CardGroupId("rx-6x"),
            targetGroupId = CardGroupId("rx-3x"),
            localUtcOffset = kstOffset,
        )

        val mergedSourceSlots = dao.getPendingSchedulesForPrescription("rx-6x").map { EpochMinute(it.scheduledEpochMinute) }
        val expected = listOf(
            8 * 60L,        // 07:00 -> 08:00 (60m diff, morning bucket 1:1)
            10 * 60L,       // 10:00 kept (bucket already used)
            12 * 60L + 30L, // 13:00 -> 12:30 (30m diff, lunch bucket 1:1)
            16 * 60L,       // 16:00 kept (dinner bucket 150m away > 90m)
            18 * 60L + 30L, // 19:00 -> 18:30 (30m diff, dinner bucket 1:1)
            22 * 60L,       // 22:00 kept (bucket already used)
        ).map { kstMidnightUtc + it }
        assertEquals(expected, mergedSourceSlots)
    }

    @Test
    fun addDrugToCardGroupInheritsScheduleMetadataReflectsInTimelineAndBlocksDuplicates() = runTest {
        val dao = FakeMedicationDao()
        val repo = RoomMedicationRepository(dao)
        val slot = EpochMinute(12 * 60L + 30L)
        val baseDrug = DrugSummary(ItemSeq("1"), "감기약", IngredientCode("C1"), "성분1", "감기", "완화")
        val addedDrug = DrugSummary(ItemSeq("2"), "위장약", IngredientCode("C2"), "레바미피드", "위장보호", "위 보호")

        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-base"),
                    prescriptionId = PrescriptionId("rx-base"),
                    drug = baseDrug,
                    schedule = DosageSchedule.Scheduled(3, 3, 3, slot),
                    bagTitle = "이비인후과",
                    cardGroupId = CardGroupId("grp-base"),
                    folderId = FolderId("f-cold"),
                ),
            ),
            alarmEpochMinutes = listOf(slot),
        )

        assertEquals(AddDrugToBagOutcome.Added, repo.addDrugToCardGroup(CardGroupId("grp-base"), addedDrug))
        // Duplicate by itemSeq or normalized name must be rejected
        assertEquals(AddDrugToBagOutcome.AlreadyExists, repo.addDrugToCardGroup(CardGroupId("grp-base"), addedDrug))
        assertEquals(
            AddDrugToBagOutcome.AlreadyExists,
            repo.addDrugToCardGroup(CardGroupId("grp-base"), DrugSummary(ItemSeq("999"), "  위장약  ")),
        )
        // Missing or blank drug returns BagNotFound
        assertEquals(AddDrugToBagOutcome.BagNotFound, repo.addDrugToCardGroup(CardGroupId("missing"), addedDrug))

        val allMeds = repo.getActiveMedications()
        assertEquals(2, allMeds.size)
        val addedMed = allMeds.first { it.drug.itemSeq == ItemSeq("2") }
        assertEquals(PrescriptionId("rx-base"), addedMed.prescriptionId)
        assertEquals(CardGroupId("grp-base"), addedMed.cardGroupId)
        assertEquals(FolderId("f-cold"), addedMed.folderId)
        assertEquals("이비인후과", addedMed.bagTitle)
        assertEquals(3, addedMed.scheduledOrNull?.totalDoses)

        val window = repo.loadInitialTimelineWindow(pageSize = 20)
        assertEquals(setOf("감기약", "위장약"), window.slots.single().drugs.map { it.name }.toSet())

        // Completed group rejects additions with BagNotFound
        repo.completeCardGroup(CardGroupId("grp-base"), completedAt = EpochMinute(2000L))
        assertEquals(
            AddDrugToBagOutcome.BagNotFound,
            repo.addDrugToCardGroup(CardGroupId("grp-base"), DrugSummary(ItemSeq("3"), "추가약")),
        )
    }

    @Test
    fun addDrugToCardGroupHandlesEnglishCaseDuplicatesBlankItemSeqPrnAndMergedAnchorDeterministically() = runTest {
        val dao = FakeMedicationDao()
        val repo = RoomMedicationRepository(dao)

        // PRN group with English name
        repo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("rx-prn"),
                prescriptionId = PrescriptionId("rx-prn"),
                drug = DrugSummary(ItemSeq("10"), "Tylenol"),
                schedule = DosageSchedule.AsNeeded,
                cardGroupId = CardGroupId("grp-prn"),
            ),
        )
        assertEquals(
            AddDrugToBagOutcome.AlreadyExists,
            repo.addDrugToCardGroup(CardGroupId("grp-prn"), DrugSummary(ItemSeq("99"), "  tylenol ")),
        )
        // Two drugs with blank itemSeq must both be inserted with distinct PKs
        assertEquals(
            AddDrugToBagOutcome.Added,
            repo.addDrugToCardGroup(CardGroupId("grp-prn"), DrugSummary(ItemSeq(""), "CustomAlpha")),
        )
        assertEquals(
            AddDrugToBagOutcome.Added,
            repo.addDrugToCardGroup(CardGroupId("grp-prn"), DrugSummary(ItemSeq(""), "CustomBeta")),
        )
        assertEquals(3, repo.getActiveMedications().size)

        // Merged card picks anchor deterministically (sortOrder -> nextAlarm -> prescriptionId -> id)
        val sameSlot = EpochMinute(8 * 60L)
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-b"),
                    prescriptionId = PrescriptionId("rx-b"),
                    drug = DrugSummary(ItemSeq("21"), "처방B"),
                    schedule = DosageSchedule.Scheduled(1, 5, 5, sameSlot),
                    cardGroupId = CardGroupId("grp-merged"),
                    sortOrder = 2,
                ),
            ),
            alarmEpochMinutes = listOf(sameSlot),
        )
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-a"),
                    prescriptionId = PrescriptionId("rx-a"),
                    drug = DrugSummary(ItemSeq("20"), "처방A"),
                    schedule = DosageSchedule.Scheduled(1, 10, 10, sameSlot),
                    cardGroupId = CardGroupId("grp-merged"),
                    sortOrder = 1,
                ),
            ),
            alarmEpochMinutes = listOf(sameSlot),
        )
        assertEquals(
            AddDrugToBagOutcome.Added,
            repo.addDrugToCardGroup(CardGroupId("grp-merged"), DrugSummary(ItemSeq("22"), "추가약")),
        )
        val mergedAdded = repo.getActiveMedications().first { it.drug.itemSeq == ItemSeq("22") }
        assertEquals(PrescriptionId("rx-a"), mergedAdded.prescriptionId)
    }

    @Test
    fun rangeQueriesAndWindowAroundPivotReturnExpectedSlots() = runTest {
        val dao = FakeMedicationDao()
        val repo = RoomMedicationRepository(dao)
        val day1 = EpochMinute(100 * 1440L + 8 * 60L)
        val day2 = EpochMinute(101 * 1440L + 8 * 60L)
        val day3 = EpochMinute(102 * 1440L + 8 * 60L)

        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-cal"),
                    prescriptionId = PrescriptionId("rx-cal"),
                    drug = DrugSummary(ItemSeq("1"), "캘린더약"),
                    schedule = DosageSchedule.Scheduled(1, 3, 3, day1),
                ),
            ),
            alarmEpochMinutes = listOf(day1, day2, day3),
        )

        val day2Start = EpochMinute(101 * 1440L)
        val day2End = EpochMinute(102 * 1440L)
        val rangeRecords = repo.getSchedulesInRange(day2Start, day2End)
        assertEquals(listOf(day2), rangeRecords.map { it.scheduledAt })

        val rangeSlots = repo.loadTimelineSlotsInRange(day2Start, day2End)
        assertEquals(listOf(day2), rangeSlots.map { it.scheduledAt })

        val around = repo.loadTimelineWindowAround(pivotMinute = day2, pageSize = 2)
        assertEquals(listOf(day1, day2), around.slots.map { it.scheduledAt })
        assertTrue(around.hasMoreNewer)

        // Inverted/empty range returns empty list
        assertTrue(repo.getSchedulesInRange(day2End, day2Start).isEmpty())
        assertTrue(repo.loadTimelineSlotsInRange(day2Start, day2Start).isEmpty())
        // Upper bound is strictly exclusive
        assertTrue(repo.getSchedulesInRange(EpochMinute(100 * 1440L), day1).isEmpty())

        // Blank cardGroupId and legacy completed row (remainingDoses == 0, completedAt == null) reject additions
        assertEquals(AddDrugToBagOutcome.BagNotFound, repo.addDrugToCardGroup(CardGroupId(""), DrugSummary(ItemSeq("9"), "임의약")))
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-legacy-done"),
                    prescriptionId = PrescriptionId("rx-legacy-done"),
                    drug = DrugSummary(ItemSeq("8"), "완료약"),
                    schedule = DosageSchedule.Scheduled(1, 0, 3, day1),
                    cardGroupId = CardGroupId("grp-legacy-done"),
                ),
            ),
            alarmEpochMinutes = listOf(day1),
        )
        assertEquals(
            AddDrugToBagOutcome.BagNotFound,
            repo.addDrugToCardGroup(CardGroupId("grp-legacy-done"), DrugSummary(ItemSeq("9"), "추가불가약")),
        )
    }

    @Test
    fun restoreCompletedBagClearsCompletedAtAndRebuildsSchedulesFromStartingDoseNumber() = runTest {
        val dao = FakeMedicationDao()
        val repo = RoomMedicationRepository(dao)
        val slot1 = EpochMinute(8 * 60L)
        val slot2 = EpochMinute(12 * 60L + 30L)
        val slot3 = EpochMinute(18 * 60L + 30L)
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-r-0"),
                    prescriptionId = PrescriptionId("rx-r"),
                    drug = DrugSummary(ItemSeq("1"), "항생제"),
                    schedule = DosageSchedule.Scheduled(3, 3, 3, slot1),
                    cardGroupId = CardGroupId("grp-r"),
                ),
            ),
            alarmEpochMinutes = listOf(slot1, slot2, slot3),
        )
        repo.takeTimelineSlot(slot1, slot1 + 5L)
        assertEquals(1, repo.countTakenSchedules(PrescriptionId("rx-r")))

        repo.completeCardGroup(CardGroupId("grp-r"), EpochMinute(1000L))
        assertTrue(repo.getActiveMedications().single().isCompleted)

        val newSlot2 = EpochMinute(24 * 60L + 12 * 60L + 30L)
        val newSlot3 = EpochMinute(24 * 60L + 18 * 60L + 30L)
        repo.restoreCompletedBag(
            prescriptionId = PrescriptionId("rx-r"),
            schedule = RestoreBagSchedule.Scheduled(
                alarmEpochMinutes = listOf(newSlot2, newSlot3),
                dailyCount = 3,
                totalDoses = 3,
                startingDoseNumber = 2,
                mealRelation = "식후 30분",
            ),
        )

        val restored = repo.getActiveMedications().single()
        assertFalse(restored.isCompleted)
        assertEquals(2, restored.scheduledOrNull?.remainingDoses)
        assertEquals(3, restored.scheduledOrNull?.totalDoses)
        assertEquals(listOf(newSlot2, newSlot3), repo.getPendingAlarmMinutesForPrescriptions(listOf(PrescriptionId("rx-r"))))
        assertEquals(
            listOf(2, 3),
            dao.allSchedules().filter { it.status == "PENDING" }.sortedBy { it.doseNumber }.map { it.doseNumber },
        )

        // Restoring again with AsNeeded restores without pending schedules
        repo.completeCardGroup(restored.effectiveCardGroupId, EpochMinute(2000L))
        assertTrue(repo.getActiveMedications().single().isCompleted)
        repo.restoreCompletedBag(
            prescriptionId = PrescriptionId("rx-r"),
            schedule = RestoreBagSchedule.AsNeeded(mealRelation = "필요시 복용"),
        )
        val restoredPrn = repo.getActiveMedications().single()
        assertFalse(restoredPrn.isCompleted)
        assertEquals(DosageSchedule.AsNeeded, restoredPrn.schedule)
        assertTrue(repo.getPendingAlarmMinutesForPrescriptions(listOf(PrescriptionId("rx-r"))).isEmpty())
    }

    @Test
    fun restoreCompletedBagHandlesEmptyAlarmsActiveGuardFolderRestoreAndSpecPreservation() = runTest {
        val dao = FakeMedicationDao()
        val repo = RoomMedicationRepository(dao)
        val slot1 = EpochMinute(8 * 60L)
        val slot2 = EpochMinute(12 * 60L + 30L)
        val validFolder = repo.createFolder("감기폴더", emptyList(), EpochMinute(10L))
        val savedSpec = CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(8 * 60, 12 * 60 + 30),
            totalDays = 2,
            recurrence = DoseRecurrence.Daily,
        )

        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("rx-guard-0"),
                    prescriptionId = PrescriptionId("rx-guard"),
                    drug = DrugSummary(ItemSeq("1"), "해열제"),
                    schedule = DosageSchedule.Scheduled(2, 2, 2, slot1),
                    cardGroupId = CardGroupId("grp-guard"),
                    folderId = validFolder.id,
                    originalFolderId = validFolder.id,
                    customScheduleSpec = savedSpec,
                ),
            ),
            alarmEpochMinutes = listOf(slot1, slot2),
        )

        // Active (non-completed) bag must ignore restoreCompletedBag
        repo.restoreCompletedBag(
            prescriptionId = PrescriptionId("rx-guard"),
            schedule = RestoreBagSchedule.AsNeeded(mealRelation = "필요시 복용"),
        )
        assertFalse(repo.getActiveMedications().single().isCompleted)
        assertTrue(repo.getActiveMedications().single().isScheduled)

        // Complete -> restore with Scheduled(emptyList()) falls back to AsNeeded and preserves customScheduleSpec & valid folder
        repo.completeCardGroup(CardGroupId("grp-guard"), EpochMinute(1000L))
        repo.restoreCompletedBag(
            prescriptionId = PrescriptionId("rx-guard"),
            schedule = RestoreBagSchedule.Scheduled(
                alarmEpochMinutes = emptyList(),
                dailyCount = 2,
                totalDoses = 2,
                startingDoseNumber = 1,
                mealRelation = "식후 30분",
                scheduleSpec = null,
            ),
        )
        val restoredFallback = repo.getActiveMedications().single()
        assertFalse(restoredFallback.isCompleted)
        assertEquals(DosageSchedule.AsNeeded, restoredFallback.schedule)
        assertEquals(validFolder.id, restoredFallback.folderId)
        assertEquals(null, restoredFallback.originalFolderId)
        assertEquals(savedSpec, restoredFallback.customScheduleSpec)

        // Deleted originalFolderId must be cleared to null on restore
        repo.deleteFolder(validFolder.id)
        repo.completeCardGroup(restoredFallback.effectiveCardGroupId, EpochMinute(2000L))
        assertTrue(repo.getActiveMedications().single().isCompleted)
        repo.restoreCompletedBag(
            prescriptionId = PrescriptionId("rx-guard"),
            schedule = RestoreBagSchedule.AsNeeded(),
        )
        assertEquals(null, repo.getActiveMedications().single().folderId)
    }

    @Test
    fun midCourseTimeEditAndUndoPreservesOriginalTotalDoses() = runTest {
        val dao = FakeMedicationDao()
        val repo = RoomMedicationRepository(dao)
        val rxId = PrescriptionId("rx-365")
        val day0 = EpochMinute(20_814L * 1440L)
        val initialSlots = (0 until 10).map { d -> EpochMinute(day0.value + d * 1440L + 13 * 60L) }
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("med-365"),
                    prescriptionId = rxId,
                    drug = DrugSummary(ItemSeq("1"), "비타민C"),
                    schedule = DosageSchedule.Scheduled(1, 10, 10, initialSlots.first()),
                ),
            ),
            alarmEpochMinutes = initialSlots,
        )

        // Take day 0 dose (1/10)
        repo.takeTimelineSlot(initialSlots.first(), initialSlots.first())

        // Edit time from 13:00 -> 12:59 keeping 10 total days
        val editedSlots = (1..10).map { d -> EpochMinute(day0.value + d * 1440L + 12 * 60L + 59L) }
        repo.updateCardGroupAlarmSchedule(
            cardGroupId = CardGroupId(rxId.value),
            alarmEnabled = true,
            alarmEpochMinutes = editedSlots,
            dailyCount = 1,
            totalDoses = 10,
            mealRelation = "식후 30분",
        )

        val afterEdit = repo.getActiveMedications().single().scheduledOrNull!!
        assertEquals(9, afterEdit.remainingDoses)
        assertEquals(10, afterEdit.totalDoses)
        val takenAfterEdit = dao.getTakenSchedulesForPrescriptions(listOf(rxId.value))
        val pendingAfterEdit = dao.getPendingSchedulesForPrescription(rxId.value)
        assertEquals(listOf(1), takenAfterEdit.map { it.doseNumber })
        assertEquals(listOf(10), takenAfterEdit.map { it.totalDoses })
        assertEquals((2..10).toList(), pendingAfterEdit.map { it.doseNumber })
        assertTrue(pendingAfterEdit.all { it.totalDoses == 10 })

        // Undo day 0 dose -> total stays 10, zero 10/11 denominator drift
        repo.untakeTimelineSlot(initialSlots.first(), now = initialSlots.first() + 5L)
        val afterUndo = repo.getActiveMedications().single().scheduledOrNull!!
        assertEquals(10, afterUndo.remainingDoses)
        assertEquals(10, afterUndo.totalDoses)
        val allAfterUndo = dao.getPendingSchedulesForPrescription(rxId.value)
        assertEquals((1..10).toList(), allAfterUndo.map { it.doseNumber })
        assertTrue(allAfterUndo.all { it.totalDoses == 10 })
    }

    @Test
    fun removeDrugFromCardGroupKeepsSharedSchedulesAndDeletesBagOnLastDrug() = runTest {
        val dao = FakeMedicationDao()
        val repo = RoomMedicationRepository(dao)
        val slot1 = EpochMinute(10_000L)
        val slot2 = EpochMinute(10_480L)
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("med-1"),
                    prescriptionId = PrescriptionId("rx-shared"),
                    cardGroupId = CardGroupId("grp-shared"),
                    drug = DrugSummary(ItemSeq("1"), "감기약A", IngredientCode("C1"), "성분A"),
                    schedule = DosageSchedule.Scheduled(2, 2, 2, slot1),
                ),
                ActiveMedication(
                    id = MedicationId("med-2"),
                    prescriptionId = PrescriptionId("rx-shared"),
                    cardGroupId = CardGroupId("grp-shared"),
                    drug = DrugSummary(ItemSeq("2"), "위장약B", IngredientCode("C2"), "성분B"),
                    schedule = DosageSchedule.Scheduled(2, 2, 2, slot1),
                ),
            ),
            alarmEpochMinutes = listOf(slot1, slot2),
        )
        repo.takeTimelineSlot(slot1, slot1)

        // Removing 1 drug from 2-drug bag keeps shared pending + taken schedules intact
        val firstOutcome = repo.removeDrugFromCardGroup(CardGroupId("grp-shared"), MedicationId("med-1"))
        assertEquals(RemoveDrugFromBagOutcome.Removed(prescriptionEmptied = false), firstOutcome)
        assertEquals(listOf(MedicationId("med-2")), repo.getActiveMedications().map { it.id })
        assertEquals(1, dao.getTakenSchedulesForPrescriptions(listOf("rx-shared")).size)
        assertEquals(1, dao.getPendingSchedulesForPrescription("rx-shared").size)

        // Timeline reflects only remaining drug
        val window = repo.loadInitialTimelineWindow()
        assertEquals(2, window.slots.size)
        assertTrue(window.slots.all { slot -> slot.drugs.map { it.name } == listOf("위장약B") })

        // Removing last drug deletes medication + all schedules and returns BagDeleted
        val lastOutcome = repo.removeDrugFromCardGroup(CardGroupId("grp-shared"), MedicationId("med-2"))
        assertEquals(RemoveDrugFromBagOutcome.BagDeleted, lastOutcome)
        assertTrue(repo.getActiveMedications().isEmpty())
        assertTrue(dao.getTakenSchedulesForPrescriptions(listOf("rx-shared")).isEmpty())
        assertTrue(dao.getPendingSchedulesForPrescription("rx-shared").isEmpty())
    }

    @Test
    fun removeDrugInMergedBagCleansEmptiedPrescriptionAndRejectsInvalidTargets() = runTest {
        val dao = FakeMedicationDao()
        val repo = RoomMedicationRepository(dao)
        val slotA = EpochMinute(20_000L)
        val slotB = EpochMinute(20_300L)
        val folderA = repo.createFolder("폴더A", emptyList(), EpochMinute(19_000L))
        val folderB = repo.createFolder("폴더B", emptyList(), EpochMinute(19_001L))
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("m-a"),
                    prescriptionId = PrescriptionId("rx-a"),
                    folderId = folderA.id,
                    drug = DrugSummary(ItemSeq("1"), "약A"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slotA),
                ),
            ),
            alarmEpochMinutes = listOf(slotA),
        )
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("m-b"),
                    prescriptionId = PrescriptionId("rx-b"),
                    folderId = folderB.id,
                    drug = DrugSummary(ItemSeq("2"), "약B"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slotB),
                ),
            ),
            alarmEpochMinutes = listOf(slotB),
        )
        repo.mergeCardGroups(CardGroupId("rx-b"), CardGroupId("rx-a"), UtcOffsetMinutes(540L))
        repo.registerPrnMedication(
            ActiveMedication(
                id = MedicationId("m-done"),
                prescriptionId = PrescriptionId("rx-done"),
                cardGroupId = CardGroupId("grp-done"),
                drug = DrugSummary(ItemSeq("3"), "완료약"),
                schedule = DosageSchedule.AsNeeded,
            ),
        )
        repo.completeCardGroup(CardGroupId("grp-done"), EpochMinute(19_000L))

        val mergedGroupId = CardGroupId("grp-rx-a")
        // Invalid targets: completed bag, wrong group, blank id, missing id
        assertEquals(
            RemoveDrugFromBagOutcome.NotFound,
            repo.removeDrugFromCardGroup(CardGroupId("grp-done"), MedicationId("m-done")),
        )
        assertEquals(
            RemoveDrugFromBagOutcome.NotFound,
            repo.removeDrugFromCardGroup(CardGroupId("grp-other"), MedicationId("m-a")),
        )
        assertEquals(
            RemoveDrugFromBagOutcome.NotFound,
            repo.removeDrugFromCardGroup(CardGroupId(""), MedicationId("m-a")),
        )
        assertEquals(
            RemoveDrugFromBagOutcome.NotFound,
            repo.removeDrugFromCardGroup(mergedGroupId, MedicationId("missing")),
        )

        // Removing sole drug of rx-a inside merged bag cleans rx-a schedules and auto-graduates rx-b back to folderB
        val outcome = repo.removeDrugFromCardGroup(mergedGroupId, MedicationId("m-a"))
        assertEquals(
            RemoveDrugFromBagOutcome.Removed(prescriptionEmptied = true, unmergedRemainingBag = true),
            outcome,
        )
        val remaining = repo.getActiveMedications().single { !it.isCompleted }
        assertEquals(MedicationId("m-b"), remaining.id)
        assertEquals(CardGroupId(""), remaining.cardGroupId)
        assertEquals(folderB.id, remaining.folderId)
        assertEquals(null, remaining.originalFolderId)
        assertTrue(dao.getPendingSchedulesForPrescription("rx-a").isEmpty())
        assertEquals(listOf(slotB.value), dao.getPendingSchedulesForPrescription("rx-b").map { it.scheduledEpochMinute })
    }

    @Test
    fun deleteActiveBagPermanentlyIsolatesOtherActiveBagsAndAlarms() = runTest {
        val dao = FakeMedicationDao()
        val repo = RoomMedicationRepository(dao)
        val slotTaken = EpochMinute(29_000L)
        val slotTarget = EpochMinute(30_000L)
        val slotKeep = EpochMinute(31_000L)

        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("del-1"),
                    prescriptionId = PrescriptionId("rx-del-1"),
                    cardGroupId = CardGroupId("grp-del"),
                    drug = DrugSummary(ItemSeq("1"), "삭제약1"),
                    schedule = DosageSchedule.Scheduled(1, 2, 2, slotTaken),
                ),
            ),
            alarmEpochMinutes = listOf(slotTaken, slotTarget),
        )
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("del-2"),
                    prescriptionId = PrescriptionId("rx-del-2"),
                    cardGroupId = CardGroupId("grp-del"),
                    drug = DrugSummary(ItemSeq("2"), "삭제약2"),
                    schedule = DosageSchedule.Scheduled(1, 2, 2, slotTaken),
                ),
            ),
            alarmEpochMinutes = listOf(slotTaken, slotTarget),
        )
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("keep-1"),
                    prescriptionId = PrescriptionId("rx-keep"),
                    cardGroupId = CardGroupId("grp-keep"),
                    drug = DrugSummary(ItemSeq("3"), "유지약"),
                    schedule = DosageSchedule.Scheduled(1, 1, 1, slotKeep),
                ),
            ),
            alarmEpochMinutes = listOf(slotKeep),
        )
        repo.takeTimelineSlot(slotTaken, slotTaken)

        repo.deleteBagTargetPermanently(BagDetailTarget.ActiveGroup(CardGroupId("grp-del")))

        assertEquals(listOf(MedicationId("keep-1")), repo.getActiveMedications().map { it.id })
        assertTrue(dao.getTakenSchedulesForPrescriptions(listOf("rx-del-1", "rx-del-2")).isEmpty())
        assertTrue(dao.getPendingSchedulesForPrescription("rx-del-1").isEmpty())
        assertTrue(dao.getPendingSchedulesForPrescription("rx-del-2").isEmpty())
        assertEquals(listOf(slotKeep.value), dao.getPendingSchedulesForPrescription("rx-keep").map { it.scheduledEpochMinute })
    }

    @Test
    fun unlimitedLifecyclePreservesZeroTotalDosesAndRefillsIdempotently() = runTest {
        val dao = FakeMedicationDao()
        val repo = RoomMedicationRepository(dao)
        val day0 = EpochMinute(20_800L * 1440L)
        val slot0 = EpochMinute(day0.value + 8 * 60L)
        val spec = CustomScheduleSpec(
            startDayOffset = 0,
            dailyTimesMinuteOfDay = listOf(8 * 60),
            duration = ScheduleDuration.Unlimited,
        )
        repo.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("u-1"),
                    prescriptionId = PrescriptionId("rx-u"),
                    drug = DrugSummary(ItemSeq("1"), "무제한약"),
                    schedule = DosageSchedule.Scheduled(1, 1, 0, slot0),
                    customScheduleSpec = spec,
                ),
            ),
            alarmEpochMinutes = listOf(slot0),
        )
        repo.takeTimelineSlot(slot0, slot0)
        assertFalse(repo.getActiveMedications().single().isCompleted)

        val added1 = repo.refillUnlimitedSchedulesIfNeeded(EpochMinute(slot0.value + 60L), 9 to 0)
        assertEquals(89, added1)
        assertEquals(0, repo.refillUnlimitedSchedulesIfNeeded(EpochMinute(slot0.value + 120L), 10 to 0))
        assertTrue(dao.getPendingSchedulesForPrescription("rx-u").all { it.totalDoses == 0 })

        // Update schedule mid-course keeps totalDoses == 0
        val editedSlots = (1..3).map { d -> EpochMinute(day0.value + d * 1440L + 9 * 60L) }
        repo.updateCardGroupAlarmSchedule(
            cardGroupId = CardGroupId("rx-u"),
            alarmEnabled = true,
            alarmEpochMinutes = editedSlots,
            dailyCount = 1,
            totalDoses = 0,
            mealRelation = "식후 30분",
            scheduleSpec = spec.copy(dailyTimesMinuteOfDay = listOf(9 * 60)),
        )
        assertEquals(0, repo.getActiveMedications().single().scheduledOrNull?.totalDoses)
        assertTrue(dao.getPendingSchedulesForPrescription("rx-u").all { it.totalDoses == 0 })
        assertTrue(dao.getTakenSchedulesForPrescriptions(listOf("rx-u")).all { it.totalDoses == 0 })

        // Untake preserves totalDoses == 0 and updates remainingDoses + doseNumber sequence
        repo.untakeTimelineSlot(slot0, EpochMinute(slot0.value + 180L))
        val afterUntake = repo.getActiveMedications().single()
        assertEquals(0, afterUntake.scheduledOrNull?.totalDoses)
        assertEquals(4, afterUntake.scheduledOrNull?.remainingDoses)
        assertEquals((1..4).toList(), dao.getPendingSchedulesForPrescription("rx-u").map { it.doseNumber })

        // Unlimited -> FixedDays(3) transition updates totalDoses properly
        repo.updateCardGroupAlarmSchedule(
            cardGroupId = CardGroupId("rx-u"),
            alarmEnabled = true,
            alarmEpochMinutes = editedSlots,
            dailyCount = 1,
            totalDoses = 3,
            mealRelation = "식후 30분",
            scheduleSpec = spec.copy(totalDays = 3, duration = ScheduleDuration.FixedDays(3)),
        )
        assertEquals(3, repo.getActiveMedications().single().scheduledOrNull?.totalDoses)
        assertFalse(repo.getActiveMedications().single().isUnlimitedSchedule)

        // FixedDays -> Unlimited transition clears totalDoses back to 0
        repo.updateCardGroupAlarmSchedule(
            cardGroupId = CardGroupId("rx-u"),
            alarmEnabled = true,
            alarmEpochMinutes = editedSlots,
            dailyCount = 1,
            totalDoses = 0,
            mealRelation = "식후 30분",
            scheduleSpec = spec,
        )
        assertEquals(0, repo.getActiveMedications().single().scheduledOrNull?.totalDoses)
        assertTrue(repo.getActiveMedications().single().isUnlimitedSchedule)
    }
}
