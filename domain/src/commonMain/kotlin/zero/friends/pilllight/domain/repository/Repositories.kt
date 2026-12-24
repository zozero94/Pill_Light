package zero.friends.pilllight.domain.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.BagFolder
import zero.friends.pilllight.core.model.DoseAlarmPlan
import zero.friends.pilllight.core.model.DoseTimelineWindow
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.ScannedPrescription
import zero.friends.pilllight.core.model.TakeDoseOutcome

interface DrugCatalogRepository {
    suspend fun getAllDrugs(): List<DrugSummary>
    suspend fun getContraindicationPairs(): Set<Pair<String, String>>
    suspend fun searchRemoteDrugs(query: String): List<DrugSummary> = emptyList()
    suspend fun refreshRemoteDrugs(names: List<String>): List<DrugSummary> = emptyList()
    fun recordContraindicationPairs(pairs: Set<Pair<String, String>>) = Unit
}

interface MedicationRepository {
    fun observeActiveMedications(): Flow<List<ActiveMedication>>
    fun observeTimelineChanges(): Flow<Long>
    fun observeStreakDays(): Flow<Int>
    fun observeFolders(): Flow<List<BagFolder>> = flowOf(emptyList())
    suspend fun getFolders(): List<BagFolder> = emptyList()
    suspend fun getActiveMedications(): List<ActiveMedication>
    suspend fun addMedications(medications: List<ActiveMedication>)
    suspend fun registerPrescriptionSchedule(
        medications: List<ActiveMedication>,
        alarmEpochMinutes: List<Long>,
        mealRelation: String = "식후 30분",
    ) {
        addMedications(medications)
    }

    suspend fun registerPrnMedication(medication: ActiveMedication) {
        addMedications(listOf(medication.copy(alarmEnabled = false, remainingDoses = 0, totalDoses = 0, dailyCount = 0)))
    }

    suspend fun recordPrnDoseTaken(prescriptionId: String, takenAtEpochMinute: Long) = Unit

    suspend fun createFolder(
        name: String,
        assignCardGroupIds: List<String>,
        nowEpochMinute: Long,
    ): BagFolder = BagFolder(id = "folder-$nowEpochMinute", name = name.trim().take(8), createdAtEpochMinute = nowEpochMinute)

    suspend fun renameFolder(folderId: String, newName: String) = Unit
    suspend fun deleteFolder(folderId: String) = Unit
    suspend fun assignCardGroupFolder(cardGroupId: String, folderId: String?) = Unit
    suspend fun mergeCardGroups(
        sourceGroupId: String,
        targetGroupId: String,
        localUtcOffsetMinutes: Long = 0L,
    ) = Unit
    suspend fun unmergeCardGroup(cardGroupId: String) = Unit
    suspend fun reorderCardGroups(orderedCardGroupIds: List<String>) = Unit
    suspend fun completeCardGroup(cardGroupId: String, completedAtEpochMinute: Long) = Unit
    suspend fun getUpcomingPendingAlarmMinutes(fromEpochMinute: Long, limit: Int = 30): List<Long> = emptyList()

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
    suspend fun syncUnifiedSlotAlarms(slotEpochMinutes: List<Long>) = Unit
}
