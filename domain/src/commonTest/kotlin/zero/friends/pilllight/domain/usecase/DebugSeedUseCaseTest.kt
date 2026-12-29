package zero.friends.pilllight.domain.usecase

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.BagFolder
import zero.friends.pilllight.core.model.CardGroupId
import zero.friends.pilllight.core.model.DebugSeedPreset
import zero.friends.pilllight.core.model.DoseAlarmPlan
import zero.friends.pilllight.core.model.DoseScheduleRecord
import zero.friends.pilllight.core.model.DoseScheduleStatus
import zero.friends.pilllight.core.model.DoseTimelineSlot
import zero.friends.pilllight.core.model.DoseTimelineWindow
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.FolderId
import zero.friends.pilllight.core.model.IngredientCode
import zero.friends.pilllight.core.model.PrescriptionId
import zero.friends.pilllight.core.model.ScheduleId
import zero.friends.pilllight.core.model.TakeDoseOutcome
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.DrugCatalogRepository
import zero.friends.pilllight.domain.repository.MedicationRepository

class DebugSeedUseCaseTest {
    private val now = EpochMinute(29_970_000L)
    private val localHm = 13 to 20

    private class StubDrugCatalogRepository : DrugCatalogRepository {
        override suspend fun getAllDrugs(): List<DrugSummary> = emptyList()
        override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = emptySet()
    }

    private class StubAlarmScheduler : AlarmScheduler {
        val activeSlotAlarms = linkedSetOf<EpochMinute>()
        var cancelAllCount = 0

        override suspend fun schedulePlan(prescriptionId: PrescriptionId, plan: DoseAlarmPlan) = Unit
        override suspend fun rescheduleNextAlarm(prescriptionId: PrescriptionId, newAlarmAt: EpochMinute) = Unit
        override suspend fun syncUnifiedSlotAlarms(slotMinutes: List<EpochMinute>) {
            activeSlotAlarms.clear()
            activeSlotAlarms.addAll(slotMinutes)
        }
        override suspend fun cancelAllAlarmsAndNotifications() {
            cancelAllCount += 1
            activeSlotAlarms.clear()
        }
    }

    private class StubMedicationRepository : MedicationRepository {
        val medications = mutableListOf<ActiveMedication>()
        val schedules = mutableListOf<DoseScheduleRecord>()
        val folders = mutableListOf<BagFolder>()

        override fun observeActiveMedications(): Flow<List<ActiveMedication>> = flowOf(medications)
        override fun observeTimelineChanges(): Flow<Long> = flowOf(0L)
        override fun observeStreakDays(): Flow<Int> = flowOf(0)
        override suspend fun getFolders(): List<BagFolder> = folders.toList()
        override suspend fun getActiveMedications(): List<ActiveMedication> = medications.toList()
        override suspend fun addMedications(medications: List<ActiveMedication>) {
            this.medications.addAll(medications)
        }

        override suspend fun registerPrescriptionSchedule(
            medications: List<ActiveMedication>,
            alarmEpochMinutes: List<EpochMinute>,
            mealRelation: String,
        ) {
            this.medications.addAll(medications)
            val rxId = medications.firstOrNull()?.effectivePrescriptionId ?: return
            alarmEpochMinutes.forEachIndexed { idx, minute ->
                schedules.add(
                    DoseScheduleRecord(
                        id = ScheduleId("${rxId.value}-$idx"),
                        prescriptionId = rxId,
                        doseNumber = idx + 1,
                        totalDoses = alarmEpochMinutes.size,
                        dailyCount = 1,
                        mealRelation = mealRelation,
                        scheduledAt = minute,
                    ),
                )
            }
        }

        override suspend fun createFolder(
            name: String,
            assignCardGroupIds: List<CardGroupId>,
            now: EpochMinute,
        ): BagFolder {
            val folder = BagFolder(id = FolderId("folder-${folders.size + 1}"), name = name, createdAt = now)
            folders.add(folder)
            return folder
        }

        override suspend fun completeCardGroup(cardGroupId: CardGroupId, completedAt: EpochMinute) {
            for (i in medications.indices) {
                if (medications[i].effectiveCardGroupId == cardGroupId) {
                    medications[i] = medications[i].copy(completedAt = completedAt)
                }
            }
        }

        override suspend fun getFirstPendingSlotMinute(): EpochMinute? =
            schedules.filter { it.status == DoseScheduleStatus.PENDING }.minOfOrNull { it.scheduledAt }

        override suspend fun getUpcomingPendingAlarmMinutes(from: EpochMinute, limit: Int): List<EpochMinute> =
            schedules
                .filter { it.status == DoseScheduleStatus.PENDING && it.scheduledAt >= from }
                .map { it.scheduledAt }
                .distinct()
                .sorted()
                .take(limit)

        override suspend fun loadTimelineSlotAt(scheduledAt: EpochMinute): DoseTimelineSlot? {
            val matching = schedules.filter { it.scheduledAt == scheduledAt }
            if (matching.isEmpty()) return null
            val rxIds = matching.map { it.prescriptionId }.toSet()
            val drugs = medications.filter { it.effectivePrescriptionId in rxIds }.map { it.drug }
            return DoseTimelineSlot(scheduledAt = scheduledAt, schedules = matching, drugs = drugs)
        }

        override suspend fun takeTimelineSlot(scheduledAt: EpochMinute, takenAt: EpochMinute): TakeDoseOutcome {
            var count = 0
            for (i in schedules.indices) {
                if (schedules[i].scheduledAt == scheduledAt && schedules[i].status == DoseScheduleStatus.PENDING) {
                    schedules[i] = schedules[i].copy(status = DoseScheduleStatus.TAKEN, takenAt = takenAt)
                    count += 1
                }
            }
            return TakeDoseOutcome(takenScheduleCount = count)
        }

        override suspend fun loadInitialTimelineWindow(pageSize: Int): DoseTimelineWindow =
            DoseTimelineWindow(emptyList(), false, false)
        override suspend fun loadOlderTimelinePage(before: EpochMinute, limit: Int): DoseTimelineWindow =
            DoseTimelineWindow(emptyList(), false, false)
        override suspend fun loadNewerTimelinePage(after: EpochMinute, limit: Int): DoseTimelineWindow =
            DoseTimelineWindow(emptyList(), false, false)
        override suspend fun updateMedication(medication: ActiveMedication) = Unit
        override suspend fun getStreakDays(): Int = 0
        override suspend fun incrementStreakDays(): Int = 1
        override suspend fun clearAllMedicationData() {
            medications.clear()
            schedules.clear()
            folders.clear()
        }
    }

    private fun createSut(
        repo: StubMedicationRepository = StubMedicationRepository(),
        scheduler: StubAlarmScheduler = StubAlarmScheduler(),
    ): Triple<DebugSeedUseCase, StubMedicationRepository, StubAlarmScheduler> {
        val resync = ResyncUpcomingAlarmsUseCase(repo, scheduler)
        val useCase = DebugSeedUseCase(
            medicationRepository = repo,
            drugCatalogRepository = StubDrugCatalogRepository(),
            alarmScheduler = scheduler,
            resyncUpcomingAlarmsUseCase = resync,
        )
        return Triple(useCase, repo, scheduler)
    }

    @Test
    fun ensurePendingSlotCreatesFallbackWhenEmptyAndReusesExisting() = runTest {
        val (useCase, repo, _) = createSut()

        val firstSlot = useCase.ensurePendingSlotForAlarmTest(now)
        assertEquals(EpochMinute(now.value + 1L), firstSlot)
        val loaded = repo.loadTimelineSlotAt(firstSlot)
        assertNotNull(loaded)
        assertTrue(!loaded.isAllTaken)

        val reusedSlot = useCase.ensurePendingSlotForAlarmTest(EpochMinute(now.value + 10L))
        assertEquals(firstSlot, reusedSlot)
    }

    @Test
    fun seedBasicDailyCreatesPrescriptionsPrnFoldersAndUpcomingAlarms() = runTest {
        val (useCase, repo, scheduler) = createSut()

        val msg = useCase.seedPreset(DebugSeedPreset.BASIC_DAILY, now, localHm)
        assertTrue(msg.contains("기본 복약 세트"))
        assertEquals(2, repo.getFolders().size)
        assertTrue(repo.getActiveMedications().size >= 3)
        assertTrue(scheduler.activeSlotAlarms.isNotEmpty())
    }

    @Test
    fun seedDurConflictRegistersAspirinAndTylenol() = runTest {
        val (useCase, repo, _) = createSut()

        val msg = useCase.seedPreset(DebugSeedPreset.DUR_CONFLICT, now, localHm)
        assertTrue(msg.contains("아스피린"))
        val itemSeqs = repo.getActiveMedications().map { it.drug.itemSeq.value }.toSet()
        assertTrue("202100007" in itemSeqs)
        assertTrue("202100001" in itemSeqs)
    }

    @Test
    fun seedThirtyDayHistoryAndClearAllResetEverything() = runTest {
        val (useCase, repo, scheduler) = createSut()

        val msg = useCase.seedPreset(DebugSeedPreset.THIRTY_DAY_HISTORY, now, localHm)
        assertTrue(msg.contains("30일 캘린더"))
        assertTrue(repo.getActiveMedications().any { it.isCompleted })

        useCase.clearAllAndCancelAlarms()
        assertTrue(repo.getActiveMedications().isEmpty())
        assertTrue(repo.getFolders().isEmpty())
        assertTrue(scheduler.activeSlotAlarms.isEmpty())
        assertTrue(scheduler.cancelAllCount >= 1)
    }
}
