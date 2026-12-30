package zero.pilllight.shared.regression

import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import zero.pilllight.core.model.ActiveMedication
import zero.pilllight.core.model.AlarmAlertLaunch
import zero.pilllight.core.model.BagDetailTarget
import zero.pilllight.core.model.CardGroupId
import zero.pilllight.core.model.CustomScheduleSpec
import zero.pilllight.core.model.DosageSchedule
import zero.pilllight.core.model.DoseScheduleStatus
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.EpochDay
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.core.model.MedicationId
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.civilDateToEpochDay
import zero.pilllight.feature.alarmalert.AlarmAlertIntent
import zero.pilllight.feature.alarmalert.AlarmAlertPhase
import zero.pilllight.feature.home.HomeIntent
import zero.pilllight.feature.mybags.BagDetailIntent

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AlarmScenarioInvariantTest {

    private val dispatcher = StandardTestDispatcher()
    private val baseDay = EpochDay(civilDateToEpochDay(2026, 12, 29))
    // 2026-12-29 00:00 KST = 2026-12-28 15:00 UTC
    private val day0Start = EpochMinute((baseDay.value - 1L) * 1.days.inWholeMinutes + 15.hours.inWholeMinutes)

    private val sampleDrug = DrugSummary(
        itemSeq = ItemSeq("200100586"),
        name = "유한비타민씨정1000mg",
    )

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun atLocal(dayOffset: Int, hour: Int, minute: Int): EpochMinute =
        EpochMinute(day0Start.value + dayOffset * 1440L + hour * 60L + minute)

    private fun setClock(clock: MutableClockProvider, epochMinute: EpochMinute) {
        val delta = epochMinute.value - day0Start.value
        val minuteOfDay = ((delta % 1440L) + 1440L) % 1440L
        clock.epochMinutes = epochMinute
        clock.hour = (minuteOfDay / 60L).toInt()
        clock.minute = (minuteOfDay % 60L).toInt()
    }

    private suspend fun seedDailySchedule(
        harness: PillLightRegressionHarness,
        groupId: CardGroupId = CardGroupId("grp-vit"),
        rxId: PrescriptionId = PrescriptionId("rx-vit"),
        slots: List<EpochMinute>,
        spec: CustomScheduleSpec,
    ) {
        harness.medicationRepository.registerPrescriptionSchedule(
            medications = listOf(
                ActiveMedication(
                    id = MedicationId("med-vit"),
                    prescriptionId = rxId,
                    drug = sampleDrug,
                    schedule = DosageSchedule.Scheduled(
                        dailyCount = spec.dailyCount,
                        remainingDoses = slots.size,
                        totalDoses = slots.size,
                        nextAlarmAt = slots.first(),
                    ),
                    cardGroupId = groupId,
                    customScheduleSpec = spec,
                ),
            ),
            alarmEpochMinutes = slots,
        )
        harness.resyncUpcomingAlarmsUseCase(
            now = harness.clock.nowEpochMinutes(),
            localHourMinute = harness.clock.currentHourMinute(),
        )
    }

    @Test
    fun preTakeBeforeAlarmAndTakeDuringSnoozeNeverRingAndUndoRestoresFutureAlarm() = runTest(dispatcher) {
        val noon = atLocal(0, 12, 0)
        val dinner = atLocal(0, 18, 30)
        val tomorrowNoon = atLocal(1, 12, 0)
        val clock = MutableClockProvider(atLocal(0, 11, 50), hour = 11, minute = 50)

        PillLightRegressionHarness(
            dispatcher = dispatcher,
            clock = clock,
            drugs = listOf(sampleDrug),
        ).use { harness ->
            val spec = CustomScheduleSpec(
                startDayOffset = 0,
                dailyTimesMinuteOfDay = listOf(12 * 60, 18 * 60 + 30),
                totalDays = 2,
            )
            seedDailySchedule(harness, slots = listOf(noon, dinner, tomorrowNoon), spec = spec)
            assertTrue(noon in harness.alarmScheduler.activeSlotAlarms)

            val homeVm = harness.createHomeVm()
            advanceUntilIdle()

            // 1) Pre-take 12:00 at 11:50 -> alarm cancelled and payload null
            val noonCard = homeVm.state.value.doseCards.first { it.scheduledAt == noon }
            homeVm.onIntent(HomeIntent.TakeDoseCard(noonCard.id))
            advanceUntilIdle()
            assertFalse(noon in harness.alarmScheduler.activeSlotAlarms)
            assertFalse(dinner in harness.alarmScheduler.activeSlotAlarms)
            assertTrue(atLocal(0, 19, 50) in harness.alarmScheduler.activeSlotAlarms) // 8h min interval after 11:50
            assertNull(harness.loadAlarmTriggerPayloadUseCase(noon))

            // 2) Undo 12:00 at 11:55 (still before 12:00) -> alarm restored
            setClock(clock, atLocal(0, 11, 55))
            homeVm.onIntent(HomeIntent.UndoDoseCard(noonCard.id))
            advanceUntilIdle()
            assertTrue(noon in harness.alarmScheduler.activeSlotAlarms)
            assertNotNull(harness.loadAlarmTriggerPayloadUseCase(noon))

            // 3) Simulate OS trigger at 12:00 -> payload non-null, resync(+1) prevents re-trigger loop
            setClock(clock, noon)
            assertNotNull(harness.loadAlarmTriggerPayloadUseCase(noon))
            harness.resyncUpcomingAlarmsUseCase(
                now = EpochMinute(maxOf(clock.nowEpochMinutes().value, noon.value) + 1L),
                localHourMinute = clock.currentHourMinute(),
            )
            assertFalse(noon in harness.alarmScheduler.activeSlotAlarms)

            // 4) Snooze 10 minutes from AlarmAlertViewModel
            val alertVm = harness.createAlarmAlertVm(
                AlarmAlertLaunch(scheduledAt = noon, isSnoozeTrigger = false, isLockedDevice = false),
            )
            advanceUntilIdle()
            alertVm.onIntent(AlarmAlertIntent.ClickSnooze(overrideMinutes = 10))
            advanceUntilIdle()
            assertEquals(atLocal(0, 12, 10), harness.alarmScheduler.activeSnoozeAlarms[noon])

            // 5) Take 12:00 from Home at 12:05 (before snooze fires) -> snooze cancelled, payload null
            setClock(clock, atLocal(0, 12, 5))
            val noonCardAfterUndo = homeVm.state.value.doseCards.first { it.scheduledAt == noon }
            homeVm.onIntent(HomeIntent.TakeDoseCard(noonCardAfterUndo.id))
            advanceUntilIdle()
            assertFalse(noon in harness.alarmScheduler.activeSnoozeAlarms)
            assertFalse(noon in harness.alarmScheduler.activeSlotAlarms)
            assertNull(harness.loadAlarmTriggerPayloadUseCase(noon))

            // 6) Re-opening AlarmAlertViewModel for already-taken slot resolves to AlreadyTaken
            val reopenedAlertVm = harness.createAlarmAlertVm(
                AlarmAlertLaunch(scheduledAt = noon, isSnoozeTrigger = true, isLockedDevice = false),
            )
            advanceUntilIdle()
            assertIs<AlarmAlertPhase.AlreadyTaken>(reopenedAlertVm.state.value.phase)
        }
    }

    @Test
    fun randomizedAlarmStateMachinePreservesCoreInvariantsAcrossSeeds() = runTest(dispatcher) {
        val seeds = listOf(1L, 7L, 42L, 99L)
        val stepsPerSeed = 45
        val groupId = CardGroupId("grp-vit")
        val rxId = PrescriptionId("rx-vit")

        for (seed in seeds) {
            val rng = Random(seed)
            val clock = MutableClockProvider(atLocal(0, 8, 0), hour = 8, minute = 0)

            PillLightRegressionHarness(
                dispatcher = dispatcher,
                clock = clock,
                drugs = listOf(sampleDrug),
            ).use { harness ->
                val initialSpec = CustomScheduleSpec(
                    startDayOffset = 0,
                    dailyTimesMinuteOfDay = listOf(9 * 60, 12 * 60, 18 * 60),
                    totalDays = 4,
                )
                val initialSlots = (0 until 4).flatMap { day ->
                    listOf(atLocal(day, 9, 0), atLocal(day, 12, 0), atLocal(day, 18, 0))
                }
                seedDailySchedule(harness, groupId = groupId, rxId = rxId, slots = initialSlots, spec = initialSpec)
                val bagDetailVm = harness.createBagDetailVm(BagDetailTarget.ActiveGroup(groupId))
                advanceUntilIdle()

                var osSyncedWithClock = true

                suspend fun assertInvariants(step: Int, lastAction: String) {
                    val rangeStart = EpochMinute(day0Start.value - 2L * 1440L)
                    val rangeEnd = EpochMinute(day0Start.value + 14L * 1440L)
                    val recordsBySlot = harness.medicationRepository
                        .getSchedulesInRange(rangeStart, rangeEnd)
                        .groupBy { it.scheduledAt }

                    // Invariant 1: No TAKEN slot can ever ring or stay scheduled/snoozed.
                    for ((slot, records) in recordsBySlot) {
                        val allTaken = records.isNotEmpty() && records.all { it.status == DoseScheduleStatus.TAKEN }
                        if (allTaken) {
                            assertNull(
                                harness.loadAlarmTriggerPayloadUseCase(slot),
                                "seed=$seed step=$step ($lastAction): TAKEN slot $slot returned non-null payload",
                            )
                            assertFalse(
                                slot in harness.alarmScheduler.activeSlotAlarms,
                                "seed=$seed step=$step ($lastAction): TAKEN slot $slot remained in activeSlotAlarms",
                            )
                            assertFalse(
                                slot in harness.alarmScheduler.activeSnoozeAlarms,
                                "seed=$seed step=$step ($lastAction): TAKEN slot $slot remained in activeSnoozeAlarms",
                            )
                        }
                    }

                    // Invariant 2: When OS is synced with current clock, active slots match DB upcoming pending.
                    if (osSyncedWithClock) {
                        val expected = harness.medicationRepository
                            .getUpcomingPendingAlarmMinutes(clock.nowEpochMinutes(), limit = 30)
                            .distinct()
                            .sorted()
                        assertEquals(
                            expected,
                            harness.alarmScheduler.activeSlotAlarms.toList().sorted(),
                            "seed=$seed step=$step ($lastAction): activeSlotAlarms diverged from DB pending slots",
                        )
                    }

                    // Invariant 3: No stale/deleted snooze can survive a resync, and even before resync it cannot ring.
                    for (snoozeSlot in harness.alarmScheduler.activeSnoozeAlarms.keys) {
                        val records = recordsBySlot[snoozeSlot].orEmpty()
                        val hasPending = records.any { it.status == DoseScheduleStatus.PENDING }
                        if (!hasPending) {
                            if (osSyncedWithClock) {
                                assertFalse(
                                    true,
                                    "seed=$seed step=$step ($lastAction): stale snooze $snoozeSlot survived resync",
                                )
                            }
                            assertNull(
                                harness.loadAlarmTriggerPayloadUseCase(snoozeSlot),
                                "seed=$seed step=$step ($lastAction): stale snooze $snoozeSlot would still ring",
                            )
                        }
                    }

                    // Invariant 5: Scheduled medication counts and dose numbers/denominators stay unified.
                    val allMeds = harness.medicationRepository.getActiveMedications()
                    val recordsByRx = recordsBySlot.values.flatten().groupBy { it.prescriptionId }
                    for (med in allMeds) {
                        val scheduled = med.scheduledOrNull ?: continue
                        val rows = recordsByRx[med.effectivePrescriptionId].orEmpty()
                        val takenCount = rows.count { it.status == DoseScheduleStatus.TAKEN }
                        val pendingCount = rows.count { it.status == DoseScheduleStatus.PENDING }
                        assertEquals(
                            pendingCount,
                            scheduled.remainingDoses,
                            "seed=$seed step=$step ($lastAction): remainingDoses drifted from pending count",
                        )
                        assertEquals(
                            takenCount + pendingCount,
                            scheduled.totalDoses,
                            "seed=$seed step=$step ($lastAction): totalDoses drifted from taken+pending count",
                        )
                        if (rows.isNotEmpty()) {
                            assertTrue(
                                rows.all { it.totalDoses == scheduled.totalDoses },
                                "seed=$seed step=$step ($lastAction): mixed totalDoses denominators ${rows.map { it.totalDoses }.distinct()}",
                            )
                            assertEquals(
                                (1..scheduled.totalDoses).toSet(),
                                rows.map { it.doseNumber }.toSet(),
                                "seed=$seed step=$step ($lastAction): non-contiguous doseNumbers ${rows.map { it.doseNumber }.sorted()}",
                            )
                        }
                    }
                }

                for (step in 1..stepsPerSeed) {
                    val now = clock.nowEpochMinutes()
                    val allRecords = harness.medicationRepository.getSchedulesInRange(
                        startInclusive = EpochMinute(day0Start.value - 2L * 1440L),
                        endExclusive = EpochMinute(day0Start.value + 14L * 1440L),
                    )
                    val pendingSlots = allRecords
                        .filter { it.status == DoseScheduleStatus.PENDING }
                        .map { it.scheduledAt }
                        .distinct()
                        .sorted()
                    val takenSlots = allRecords
                        .filter { it.status == DoseScheduleStatus.TAKEN }
                        .map { it.scheduledAt }
                        .distinct()
                        .sorted()

                    val action = rng.nextInt(7)
                    val actionLabel: String
                    when (action) {
                        0 -> {
                            // Take earliest pending slot (covers pre-take, on-time, and late take)
                            val target = pendingSlots.firstOrNull()
                            if (target != null) {
                                harness.completeAlarmSlotUseCase(
                                    scheduledAt = target,
                                    takenAt = now,
                                    localHourMinute = clock.currentHourMinute(),
                                )
                                osSyncedWithClock = true
                                actionLabel = "take($target)"
                            } else {
                                actionLabel = "take(none)"
                            }
                        }
                        1 -> {
                            // Undo a taken slot
                            val target = takenSlots.randomOrNull(rng)
                            if (target != null) {
                                harness.medicationRepository.untakeTimelineSlot(target, now)
                                harness.resyncUpcomingAlarmsUseCase(
                                    now = now,
                                    localHourMinute = clock.currentHourMinute(),
                                )
                                osSyncedWithClock = true
                                actionLabel = "undo($target)"
                            } else {
                                actionLabel = "undo(none)"
                            }
                        }
                        2 -> {
                            // Simulate OS alarm trigger (slot or snooze) with +1m resync
                            val dueSlot = harness.alarmScheduler.activeSlotAlarms.firstOrNull { it <= now }
                            val dueSnooze = harness.alarmScheduler.activeSnoozeAlarms.entries
                                .firstOrNull { it.value <= now }
                                ?.key
                            val target = dueSnooze ?: dueSlot
                            if (target != null) {
                                val payload = harness.loadAlarmTriggerPayloadUseCase(target)
                                val recordsAtTarget = allRecords.filter { it.scheduledAt == target }
                                val allTaken = recordsAtTarget.isNotEmpty() &&
                                    recordsAtTarget.all { it.status == DoseScheduleStatus.TAKEN }
                                if (payload != null) {
                                    assertFalse(
                                        allTaken,
                                        "seed=$seed step=$step: trigger fired for TAKEN slot $target",
                                    )
                                }
                                if (dueSnooze != null) {
                                    harness.alarmScheduler.cancelSlotAlarmAndNotification(dueSnooze)
                                }
                                val nextFrom = EpochMinute(maxOf(now.value, target.value) + 1L)
                                harness.resyncUpcomingAlarmsUseCase(
                                    now = nextFrom,
                                    localHourMinute = clock.currentHourMinute(),
                                )
                                // Invariant 4: triggered slot must not be rescheduled for immediate re-trigger.
                                assertFalse(
                                    target in harness.alarmScheduler.activeSlotAlarms,
                                    "seed=$seed step=$step: triggered slot $target re-entered activeSlotAlarms",
                                )
                                osSyncedWithClock = false
                                actionLabel = "trigger($target, snooze=${dueSnooze != null})"
                            } else {
                                actionLabel = "trigger(none)"
                            }
                        }
                        3 -> {
                            // Snooze a pending slot
                            val target = pendingSlots.firstOrNull()
                            if (target != null) {
                                val snoozeMin = listOf(5, 10, 15, 30).random(rng)
                                harness.snoozeAlarmSlotUseCase(target, now, overrideMinutes = snoozeMin)
                                // cancelSlotAlarmAndNotification removes target from activeSlotAlarms
                                osSyncedWithClock = false
                                actionLabel = "snooze($target, +$snoozeMin)"
                            } else {
                                actionLabel = "snooze(none)"
                            }
                        }
                        4 -> {
                            // Edit schedule via BagDetailViewModel (only when active and not completed)
                            if (bagDetailVm.state.value.isLoaded && !bagDetailVm.state.value.isCompleted) {
                                val dailyCount = listOf(1, 2, 3).random(rng)
                                val candidateTimes = listOf(8 * 60, 12 * 60, 18 * 60, 21 * 60)
                                    .shuffled(rng)
                                    .take(dailyCount)
                                    .sorted()
                                val newSpec = CustomScheduleSpec(
                                    startDayOffset = rng.nextInt(0, 2),
                                    dailyTimesMinuteOfDay = candidateTimes,
                                    totalDays = rng.nextInt(2, 5),
                                )
                                bagDetailVm.onIntent(BagDetailIntent.ApplySchedule(newSpec))
                                advanceUntilIdle()
                                osSyncedWithClock = true
                                actionLabel = "editSchedule($newSpec)"
                            } else {
                                actionLabel = "editSchedule(skipped)"
                            }
                        }
                        5 -> {
                            // Toggle alarm off/on via BagDetailViewModel
                            if (bagDetailVm.state.value.isLoaded && !bagDetailVm.state.value.isCompleted) {
                                val nextEnabled = !bagDetailVm.state.value.alarmEnabled
                                bagDetailVm.onIntent(BagDetailIntent.ToggleAlarm(nextEnabled))
                                advanceUntilIdle()
                                osSyncedWithClock = true
                                actionLabel = "toggleAlarm($nextEnabled)"
                            } else {
                                actionLabel = "toggleAlarm(skipped)"
                            }
                        }
                        else -> {
                            // Advance clock (fixed jump or straight to next active alarm/snooze)
                            val nextSlot = harness.alarmScheduler.activeSlotAlarms.firstOrNull { it > now }
                            val nextSnooze = harness.alarmScheduler.activeSnoozeAlarms.values
                                .filter { it > now }
                                .minOrNull()
                            val nextTrigger = listOfNotNull(nextSlot, nextSnooze).minOrNull()
                            val nextClock = if (nextTrigger != null && rng.nextBoolean()) {
                                nextTrigger
                            } else {
                                EpochMinute(now.value + listOf(15L, 45L, 120L).random(rng))
                            }
                            setClock(clock, nextClock)
                            osSyncedWithClock = false
                            actionLabel = "advanceClock($nextClock)"
                        }
                    }

                    assertInvariants(step, actionLabel)
                }
            }
        }
    }
}
