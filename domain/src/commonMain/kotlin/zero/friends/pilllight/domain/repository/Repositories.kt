package zero.friends.pilllight.domain.repository

import kotlinx.coroutines.flow.Flow
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.DoseAlarmPlan
import zero.friends.pilllight.core.model.DoseTimelineWindow
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.ScannedPrescription
import zero.friends.pilllight.core.model.TakeDoseOutcome

interface DrugCatalogRepository {
    suspend fun getAllDrugs(): List<DrugSummary>
    suspend fun getContraindicationPairs(): Set<Pair<String, String>>
    suspend fun searchRemoteDrugs(query: String): List<DrugSummary> = emptyList()
    fun recordContraindicationPairs(pairs: Set<Pair<String, String>>) = Unit
}

interface MedicationRepository {
    fun observeActiveMedications(): Flow<List<ActiveMedication>>
    fun observeTimelineChanges(): Flow<Long>
    fun observeStreakDays(): Flow<Int>
    suspend fun getActiveMedications(): List<ActiveMedication>
    suspend fun addMedications(medications: List<ActiveMedication>)
    suspend fun registerPrescriptionSchedule(
        medications: List<ActiveMedication>,
        alarmEpochMinutes: List<Long>,
        mealRelation: String = "식후 30분",
    ) {
        addMedications(medications)
    }

    suspend fun loadInitialTimelineWindow(pageSize: Int = 20): DoseTimelineWindow
    suspend fun loadOlderTimelinePage(beforeEpochMinute: Long, limit: Int = 20): DoseTimelineWindow
    suspend fun loadNewerTimelinePage(afterEpochMinute: Long, limit: Int = 20): DoseTimelineWindow
    suspend fun takeTimelineSlot(
        scheduledEpochMinute: Long,
        takenAtEpochMinute: Long,
    ): TakeDoseOutcome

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
    suspend fun rescheduleNextAlarm(prescriptionId: String, newEpochMinute: Long)
}
