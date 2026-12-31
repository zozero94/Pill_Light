package zero.pilllight.core.testing

import zero.pilllight.core.model.AlarmMode
import zero.pilllight.core.model.AlarmSound
import zero.pilllight.core.model.BagScanStage
import zero.pilllight.core.model.DoseAlarmPlan
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.IngredientCode
import zero.pilllight.core.model.PrescriptionId
import zero.pilllight.core.model.ScannedPrescription
import zero.pilllight.core.model.clockTime
import zero.pilllight.core.mvi.ClockProvider
import zero.pilllight.domain.repository.AlarmScheduler
import zero.pilllight.domain.repository.AlarmSoundPreviewPlayer
import zero.pilllight.domain.repository.BagScannerRepository
import zero.pilllight.domain.repository.DrugCatalogRepository

class FakeClockProvider(
    var epochMinutes: EpochMinute = EpochMinute(clockTime(12, 20).inWholeMinutes),
    var hour: Int = 12,
    var minute: Int = 20,
) : ClockProvider {
    override fun nowEpochMinutes(): EpochMinute = epochMinutes
    override fun currentHourMinute(): Pair<Int, Int> = hour to minute
}

class FakeAlarmScheduler : AlarmScheduler {
    val scheduledPlans = mutableListOf<Pair<PrescriptionId, DoseAlarmPlan>>()
    val rescheduledAlarms = mutableListOf<Pair<PrescriptionId, EpochMinute>>()
    val syncedUnifiedSlots = mutableListOf<List<EpochMinute>>()
    val snoozedAlarms = mutableListOf<Pair<EpochMinute, EpochMinute>>()
    val cancelledSlots = mutableListOf<EpochMinute>()
    val refreshedForPreferences = mutableListOf<List<EpochMinute>>()
    val activeSlotAlarms = linkedSetOf<EpochMinute>()
    val activeSnoozeAlarms = linkedMapOf<EpochMinute, EpochMinute>()
    var cancelAllCount: Int = 0

    override suspend fun schedulePlan(prescriptionId: PrescriptionId, plan: DoseAlarmPlan) {
        scheduledPlans += prescriptionId to plan
    }

    override suspend fun rescheduleNextAlarm(prescriptionId: PrescriptionId, newAlarmAt: EpochMinute) {
        rescheduledAlarms += prescriptionId to newAlarmAt
    }

    override suspend fun syncUnifiedSlotAlarms(slotMinutes: List<EpochMinute>) {
        val sorted = slotMinutes.distinct().sorted()
        syncedUnifiedSlots += sorted
        activeSlotAlarms.clear()
        activeSlotAlarms.addAll(sorted)
    }

    override suspend fun scheduleSnoozeAlarm(scheduledAt: EpochMinute, snoozeUntil: EpochMinute) {
        snoozedAlarms += scheduledAt to snoozeUntil
        activeSnoozeAlarms[scheduledAt] = snoozeUntil
    }

    override suspend fun getScheduledSnoozeSlots(): Set<EpochMinute> = activeSnoozeAlarms.keys.toSet()

    override suspend fun cancelSlotAlarmAndNotification(scheduledAt: EpochMinute) {
        cancelledSlots += scheduledAt
        activeSlotAlarms.remove(scheduledAt)
        activeSnoozeAlarms.remove(scheduledAt)
    }

    override suspend fun cancelAllAlarmsAndNotifications() {
        cancelAllCount += 1
        activeSlotAlarms.clear()
        activeSnoozeAlarms.clear()
    }

    override suspend fun refreshAlarmsForPreferencesChange(slotMinutes: List<EpochMinute>) {
        val sorted = slotMinutes.distinct().sorted()
        refreshedForPreferences += sorted
        syncedUnifiedSlots += sorted
        activeSlotAlarms.clear()
        activeSlotAlarms.addAll(sorted)
    }
}

class FakeAlarmSoundPreviewPlayer : AlarmSoundPreviewPlayer {
    val previews = mutableListOf<Pair<AlarmSound, AlarmMode>>()
    var stopCount: Int = 0

    override fun preview(sound: AlarmSound, mode: AlarmMode) {
        previews += sound to mode
    }

    override fun stopPreview() {
        stopCount += 1
    }
}

class FakeDrugCatalogRepository(
    private val drugs: List<DrugSummary> = emptyList(),
    private val contraindications: Set<Pair<IngredientCode, IngredientCode>> = emptySet(),
) : DrugCatalogRepository {
    override suspend fun getAllDrugs(): List<DrugSummary> = drugs
    override suspend fun getContraindicationPairs(): Set<Pair<IngredientCode, IngredientCode>> = contraindications
}

class FakeBagScannerRepository(
    var nextResult: ScannedPrescription,
    var stagesToEmit: List<BagScanStage> = emptyList(),
) : BagScannerRepository {
    override suspend fun scanLatestCapturedBag(
        onStageChanged: (BagScanStage) -> Unit,
    ): ScannedPrescription {
        stagesToEmit.forEach(onStageChanged)
        return nextResult
    }
}
