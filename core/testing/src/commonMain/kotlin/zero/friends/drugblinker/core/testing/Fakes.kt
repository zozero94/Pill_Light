package zero.friends.drugblinker.core.testing

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import zero.friends.drugblinker.core.model.ActiveMedication
import zero.friends.drugblinker.core.model.DoseAlarmPlan
import zero.friends.drugblinker.core.model.DrugSummary
import zero.friends.drugblinker.core.model.ScannedPrescription
import zero.friends.drugblinker.core.mvi.ClockProvider
import zero.friends.drugblinker.domain.repository.AlarmScheduler
import zero.friends.drugblinker.domain.repository.BagScannerRepository
import zero.friends.drugblinker.domain.repository.DrugCatalogRepository
import zero.friends.drugblinker.domain.repository.MedicationRepository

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
    private var streak: Int = 3,
) : MedicationRepository {
    private val flow = MutableStateFlow(initial)

    override fun observeActiveMedications(): Flow<List<ActiveMedication>> = flow.asStateFlow()
    override suspend fun getActiveMedications(): List<ActiveMedication> = flow.value
    override suspend fun addMedications(medications: List<ActiveMedication>) {
        flow.update { it + medications }
    }

    override suspend fun updateMedication(medication: ActiveMedication) {
        flow.update { list -> list.map { if (it.id == medication.id) medication else it } }
    }

    override suspend fun getStreakDays(): Int = streak
    override suspend fun incrementStreakDays(): Int {
        streak += 1
        return streak
    }
}

class FakeBagScannerRepository(
    var nextResult: ScannedPrescription,
) : BagScannerRepository {
    override suspend fun scanLatestCapturedBag(): ScannedPrescription = nextResult
}
