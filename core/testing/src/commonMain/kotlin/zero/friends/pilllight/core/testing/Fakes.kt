package zero.friends.pilllight.core.testing

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.DoseAlarmPlan
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.ScannedPrescription
import zero.friends.pilllight.core.mvi.ClockProvider
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.BagScannerRepository
import zero.friends.pilllight.domain.repository.DrugCatalogRepository
import zero.friends.pilllight.domain.repository.MedicationRepository

class FakeClockProvider(
    var epochMinutes: Long = 12 * 60L + 20L,
    var hour: Int = 12,
    var minute: Int = 20,
) : ClockProvider {
    override fun nowEpochMinutes(): Long = epochMinutes
    override fun currentHourMinute(): Pair<Int, Int> = hour to minute
}

class FakeAlarmScheduler : AlarmScheduler {
    val scheduledPlans = mutableListOf<Pair<String, DoseAlarmPlan>>()
    val rescheduledAlarms = mutableListOf<Pair<String, Long>>()

    override suspend fun schedulePlan(prescriptionId: String, plan: DoseAlarmPlan) {
        scheduledPlans += prescriptionId to plan
    }

    override suspend fun rescheduleNextAlarm(medicationId: String, newEpochMinute: Long) {
        rescheduledAlarms += medicationId to newEpochMinute
    }
}

class FakeDrugCatalogRepository(
    private val drugs: List<DrugSummary> = emptyList(),
    private val contraindications: Set<Pair<String, String>> = emptySet(),
) : DrugCatalogRepository {
    override suspend fun getAllDrugs(): List<DrugSummary> = drugs
    override suspend fun getContraindicationPairs(): Set<Pair<String, String>> = contraindications
}

class FakeMedicationRepository(
    initial: List<ActiveMedication> = emptyList(),
    streak: Int = 3,
) : MedicationRepository {
    private val flow = MutableStateFlow(initial)
    private val streakFlow = MutableStateFlow(streak)

    override fun observeActiveMedications(): Flow<List<ActiveMedication>> = flow.asStateFlow()
    override fun observeStreakDays(): Flow<Int> = streakFlow.asStateFlow()
    override suspend fun getActiveMedications(): List<ActiveMedication> = flow.value
    override suspend fun addMedications(medications: List<ActiveMedication>) {
        flow.update { existing ->
            val byId = LinkedHashMap<String, ActiveMedication>(existing.size + medications.size)
            existing.forEach { byId[it.id] = it }
            medications.forEach { byId[it.id] = it }
            byId.values.toList()
        }
    }

    override suspend fun updateMedication(medication: ActiveMedication) {
        flow.update { list -> list.map { if (it.id == medication.id) medication else it } }
    }

    override suspend fun getStreakDays(): Int = streakFlow.value
    override suspend fun incrementStreakDays(): Int {
        val next = streakFlow.value + 1
        streakFlow.value = next
        return next
    }
}

class FakeBagScannerRepository(
    var nextResult: ScannedPrescription,
) : BagScannerRepository {
    override suspend fun scanLatestCapturedBag(): ScannedPrescription = nextResult
}
