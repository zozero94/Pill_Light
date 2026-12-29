package zero.friends.pilllight.domain.usecase

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.AlarmPreferences
import zero.friends.pilllight.core.model.DoseAlarmPlan
import zero.friends.pilllight.core.model.DoseScheduleRecord
import zero.friends.pilllight.core.model.DoseScheduleStatus
import zero.friends.pilllight.core.model.DoseTimelineSlot
import zero.friends.pilllight.core.model.DoseTimelineWindow
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.ItemSeq
import zero.friends.pilllight.core.model.PrescriptionId
import zero.friends.pilllight.core.model.ScheduleId
import zero.friends.pilllight.core.model.TakeDoseOutcome
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.MedicationRepository

class AlarmActionUseCasesTest {
    private class StubMedicationRepository(
        private val prefs: AlarmPreferences = AlarmPreferences(snoozeMinutes = 10),
        private val takeOutcome: TakeDoseOutcome = TakeDoseOutcome(
            shiftedAlarms = mapOf(PrescriptionId("rx-1") to EpochMinute(1400L)),
            takenScheduleCount = 1,
        ),
        private val upcoming: List<EpochMinute> = listOf(EpochMinute(1400L)),
        private val slotAtResult: DoseTimelineSlot? = null,
    ) : MedicationRepository {
        var lastTakenSlot: Pair<EpochMinute, EpochMinute>? = null
        var lastUpcomingQuery: Pair<EpochMinute, Int>? = null
        override fun observeActiveMedications(): Flow<List<ActiveMedication>> = flowOf(emptyList())
        override fun observeTimelineChanges(): Flow<Long> = flowOf(0L)
        override fun observeStreakDays(): Flow<Int> = flowOf(0)
        override suspend fun getActiveMedications(): List<ActiveMedication> = emptyList()
        override suspend fun addMedications(medications: List<ActiveMedication>) = Unit
        override suspend fun loadInitialTimelineWindow(pageSize: Int): DoseTimelineWindow =
            DoseTimelineWindow(emptyList(), false, false)
        override suspend fun loadOlderTimelinePage(before: EpochMinute, limit: Int): DoseTimelineWindow =
            DoseTimelineWindow(emptyList(), false, false)
        override suspend fun loadNewerTimelinePage(after: EpochMinute, limit: Int): DoseTimelineWindow =
            DoseTimelineWindow(emptyList(), false, false)
        override suspend fun loadTimelineSlotAt(scheduledAt: EpochMinute): DoseTimelineSlot? = slotAtResult
        override suspend fun takeTimelineSlot(scheduledAt: EpochMinute, takenAt: EpochMinute): TakeDoseOutcome {
            lastTakenSlot = scheduledAt to takenAt
            return takeOutcome
        }
        override suspend fun getUpcomingPendingAlarmMinutes(from: EpochMinute, limit: Int): List<EpochMinute> {
            lastUpcomingQuery = from to limit
            return upcoming
        }
        override suspend fun getAlarmPreferences(): AlarmPreferences = prefs
        override suspend fun updateMedication(medication: ActiveMedication) = Unit
        override suspend fun getStreakDays(): Int = 0
        override suspend fun incrementStreakDays(): Int = 1
    }

    private class StubAlarmScheduler : AlarmScheduler {
        val cancelled = mutableListOf<EpochMinute>()
        val rescheduled = mutableListOf<Pair<PrescriptionId, EpochMinute>>()
        val synced = mutableListOf<List<EpochMinute>>()
        val snoozed = mutableListOf<Pair<EpochMinute, EpochMinute>>()
        override suspend fun schedulePlan(prescriptionId: PrescriptionId, plan: DoseAlarmPlan) = Unit
        override suspend fun rescheduleNextAlarm(prescriptionId: PrescriptionId, newAlarmAt: EpochMinute) {
            rescheduled += prescriptionId to newAlarmAt
        }
        override suspend fun syncUnifiedSlotAlarms(slotMinutes: List<EpochMinute>) {
            synced += slotMinutes
        }
        override suspend fun cancelSlotAlarmAndNotification(scheduledAt: EpochMinute) {
            cancelled += scheduledAt
        }
        override suspend fun scheduleSnoozeAlarm(scheduledAt: EpochMinute, snoozeUntil: EpochMinute) {
            snoozed += scheduledAt to snoozeUntil
        }
    }

    @Test
    fun completeAlarmSlotCancelsReschedulesAndSyncsUpcoming() = runTest {
        val repo = StubMedicationRepository()
        val scheduler = StubAlarmScheduler()
        val useCase = CompleteAlarmSlotUseCase(repo, scheduler)

        val outcome = useCase(EpochMinute(1000L), EpochMinute(1010L))

        assertEquals(1, outcome.takenScheduleCount)
        assertEquals(EpochMinute(1000L) to EpochMinute(1010L), repo.lastTakenSlot)
        assertEquals(EpochMinute(1010L) to 30, repo.lastUpcomingQuery)
        assertEquals(listOf(EpochMinute(1000L)), scheduler.cancelled)
        assertEquals(listOf(PrescriptionId("rx-1") to EpochMinute(1400L)), scheduler.rescheduled)
        assertEquals(listOf(listOf(EpochMinute(1400L))), scheduler.synced)
    }

    @Test
    fun completeAlarmSlotWithZeroTakenStillCancelsWithoutResync() = runTest {
        val repo = StubMedicationRepository(takeOutcome = TakeDoseOutcome(takenScheduleCount = 0))
        val scheduler = StubAlarmScheduler()
        val useCase = CompleteAlarmSlotUseCase(repo, scheduler)

        val outcome = useCase(EpochMinute(1000L), EpochMinute(1010L))

        assertEquals(0, outcome.takenScheduleCount)
        assertEquals(listOf(EpochMinute(1000L)), scheduler.cancelled)
        assertTrue(scheduler.rescheduled.isEmpty())
        assertTrue(scheduler.synced.isEmpty())
    }

    @Test
    fun snoozeAlarmSlotClampsOverrideAndKeepsOriginalSlotUntouched() = runTest {
        val repo = StubMedicationRepository(prefs = AlarmPreferences(snoozeMinutes = 15))
        val scheduler = StubAlarmScheduler()
        val useCase = SnoozeAlarmSlotUseCase(repo, scheduler)

        assertEquals(EpochMinute(1020L), useCase(EpochMinute(1000L), EpochMinute(1005L)))
        assertEquals(EpochMinute(1006L), useCase(EpochMinute(1000L), EpochMinute(1005L), overrideMinutes = 0))
        assertEquals(EpochMinute(1125L), useCase(EpochMinute(1000L), EpochMinute(1005L), overrideMinutes = 999))
        assertNull(repo.lastTakenSlot)
        assertEquals(3, scheduler.cancelled.size)
    }

    @Test
    fun resyncUpcomingAlarmsPassesLimitAndSyncs() = runTest {
        val repo = StubMedicationRepository(upcoming = listOf(EpochMinute(1200L), EpochMinute(1500L)))
        val scheduler = StubAlarmScheduler()
        val useCase = ResyncUpcomingAlarmsUseCase(repo, scheduler)

        val result = useCase(EpochMinute(1100L))

        assertEquals(2, result.size)
        assertEquals(EpochMinute(1100L) to 30, repo.lastUpcomingQuery)
        assertEquals(listOf(listOf(EpochMinute(1200L), EpochMinute(1500L))), scheduler.synced)
    }

    @Test
    fun loadAlarmTriggerPayloadFormatsSummaryAndSkipsTakenSlots() = runTest {
        val slot = EpochMinute(1000L)
        val pendingSlot = DoseTimelineSlot(
            scheduledAt = slot,
            schedules = listOf(
                DoseScheduleRecord(
                    id = ScheduleId("s1"),
                    prescriptionId = PrescriptionId("rx-1"),
                    doseNumber = 1,
                    totalDoses = 3,
                    dailyCount = 3,
                    mealRelation = "식전 30분",
                    scheduledAt = slot,
                    status = DoseScheduleStatus.PENDING,
                ),
            ),
            drugs = listOf(
                DrugSummary(ItemSeq("1"), "약A"),
                DrugSummary(ItemSeq("2"), "약B"),
                DrugSummary(ItemSeq("3"), "약C"),
                DrugSummary(ItemSeq("4"), "약D"),
            ),
        )
        val payload = LoadAlarmTriggerPayloadUseCase(StubMedicationRepository(slotAtResult = pendingSlot))(slot)
        assertNotNull(payload)
        assertEquals("약A, 약B, 약C 외 1종", payload.drugSummaryText)
        assertEquals(4, payload.drugCount)
        assertEquals("식전 30분", payload.mealRelation)

        val takenSlot = pendingSlot.copy(
            schedules = pendingSlot.schedules.map { it.copy(status = DoseScheduleStatus.TAKEN) },
        )
        assertNull(LoadAlarmTriggerPayloadUseCase(StubMedicationRepository(slotAtResult = takenSlot))(slot))
    }
}
