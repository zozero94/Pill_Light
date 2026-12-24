package zero.friends.pilllight.domain.repository

import kotlinx.coroutines.flow.Flow
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.DoseAlarmPlan
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.ScannedPrescription

interface DrugCatalogRepository {
    suspend fun getAllDrugs(): List<DrugSummary>
    suspend fun getContraindicationPairs(): Set<Pair<String, String>>
    suspend fun searchRemoteDrugs(query: String): List<DrugSummary> = emptyList()
    fun recordContraindicationPairs(pairs: Set<Pair<String, String>>) = Unit
}

interface MedicationRepository {
    fun observeActiveMedications(): Flow<List<ActiveMedication>>
    fun observeStreakDays(): Flow<Int>
    suspend fun getActiveMedications(): List<ActiveMedication>
    suspend fun addMedications(medications: List<ActiveMedication>)
    suspend fun updateMedication(medication: ActiveMedication)
    suspend fun getStreakDays(): Int
    suspend fun incrementStreakDays(): Int
}

interface BagScannerRepository {
    fun stageCapturedBag(imageBytes: ByteArray, mimeType: String = "image/jpeg") = Unit
    suspend fun scanLatestCapturedBag(): ScannedPrescription
}

interface AlarmScheduler {
    suspend fun schedulePlan(prescriptionId: String, plan: DoseAlarmPlan)
    suspend fun rescheduleNextAlarm(medicationId: String, newEpochMinute: Long)
}
