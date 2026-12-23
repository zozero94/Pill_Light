package zero.friends.drugblinker.domain.repository

import kotlinx.coroutines.flow.Flow
import zero.friends.drugblinker.core.model.ActiveMedication
import zero.friends.drugblinker.core.model.DoseAlarmPlan
import zero.friends.drugblinker.core.model.DrugSummary
import zero.friends.drugblinker.core.model.ScannedPrescription

interface DrugCatalogRepository {
    suspend fun getAllDrugs(): List<DrugSummary>
    suspend fun getContraindicationPairs(): Set<Pair<String, String>>
}

interface MedicationRepository {
    fun observeActiveMedications(): Flow<List<ActiveMedication>>
    suspend fun getActiveMedications(): List<ActiveMedication>
    suspend fun addMedications(medications: List<ActiveMedication>)
    suspend fun updateMedication(medication: ActiveMedication)
    suspend fun getStreakDays(): Int
    suspend fun incrementStreakDays(): Int
}

interface BagScannerRepository {
    suspend fun scanLatestCapturedBag(): ScannedPrescription
}

interface AlarmScheduler {
    suspend fun schedulePlan(prescriptionId: String, plan: DoseAlarmPlan)
    suspend fun rescheduleNextAlarm(medicationId: String, newEpochMinute: Long)
}
