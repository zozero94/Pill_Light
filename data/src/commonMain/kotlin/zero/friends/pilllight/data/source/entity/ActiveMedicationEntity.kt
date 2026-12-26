package zero.friends.pilllight.data.source.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.DrugSummary

@Entity(
    tableName = "active_medication",
    indices = [
        Index(value = ["nextAlarmEpochMinute"]),
        Index(value = ["prescriptionId"]),
        Index(value = ["cardGroupId"]),
        Index(value = ["folderId"]),
    ],
)
data class ActiveMedicationEntity(
    @PrimaryKey
    val id: String,
    val itemSeq: String,
    val name: String,
    val ingredientCode: String,
    val ingredientName: String,
    val efficacyGroup: String,
    val oneLineEfficacy: String,
    val cautionTag: String?,
    val isExtendedRelease: Boolean,
    val pillImageUrl: String? = null,
    val catalogRevision: String? = null,
    val drugClass: String = "",
    val remainingDoses: Int,
    val totalDoses: Int,
    val dailyCount: Int,
    val nextAlarmEpochMinute: Long,
    val syncedAtEpochMinute: Long = 0L,
    val prescriptionId: String = "",
    val mealRelation: String = "식후 30분",
    val bagTitle: String = "",
    val cardGroupId: String = "",
    val folderId: String? = null,
    val originalFolderId: String? = null,
    val sortOrder: Int = 0,
    val alarmEnabled: Boolean = true,
    val lastTakenAtEpochMinute: Long? = null,
    val completedAtEpochMinute: Long? = null,
) {
    fun toDomain(): ActiveMedication = ActiveMedication(
        id = id,
        drug = DrugSummary(
            itemSeq = itemSeq,
            name = name,
            ingredientCode = ingredientCode,
            ingredientName = ingredientName,
            efficacyGroup = efficacyGroup,
            oneLineEfficacy = oneLineEfficacy,
            cautionTag = cautionTag,
            isExtendedRelease = isExtendedRelease,
            pillImageUrl = pillImageUrl,
            catalogRevision = catalogRevision,
            drugClass = drugClass,
        ),
        remainingDoses = remainingDoses,
        totalDoses = totalDoses,
        dailyCount = dailyCount,
        nextAlarmEpochMinute = nextAlarmEpochMinute,
        syncedAtEpochMinute = syncedAtEpochMinute,
        prescriptionId = prescriptionId,
        mealRelation = mealRelation,
        bagTitle = bagTitle,
        cardGroupId = cardGroupId,
        folderId = folderId,
        originalFolderId = originalFolderId,
        sortOrder = sortOrder,
        alarmEnabled = alarmEnabled,
        lastTakenAtEpochMinute = lastTakenAtEpochMinute,
        completedAtEpochMinute = completedAtEpochMinute,
    )
}

fun ActiveMedication.toEntity(): ActiveMedicationEntity = ActiveMedicationEntity(
    id = id,
    itemSeq = drug.itemSeq,
    name = drug.name,
    ingredientCode = drug.ingredientCode,
    ingredientName = drug.ingredientName,
    efficacyGroup = drug.efficacyGroup,
    oneLineEfficacy = drug.oneLineEfficacy,
    cautionTag = drug.cautionTag,
    isExtendedRelease = drug.isExtendedRelease,
    pillImageUrl = drug.pillImageUrl,
    catalogRevision = drug.catalogRevision,
    drugClass = drug.drugClass,
    remainingDoses = remainingDoses,
    totalDoses = totalDoses,
    dailyCount = dailyCount,
    nextAlarmEpochMinute = nextAlarmEpochMinute,
    syncedAtEpochMinute = syncedAtEpochMinute,
    prescriptionId = effectivePrescriptionId,
    mealRelation = mealRelation,
    bagTitle = bagTitle,
    cardGroupId = cardGroupId,
    folderId = folderId,
    originalFolderId = originalFolderId,
    sortOrder = sortOrder,
    alarmEnabled = alarmEnabled,
    lastTakenAtEpochMinute = lastTakenAtEpochMinute,
    completedAtEpochMinute = completedAtEpochMinute,
)
