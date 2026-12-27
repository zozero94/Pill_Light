package zero.friends.pilllight.data.source.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import zero.friends.pilllight.core.model.ActiveMedication
import zero.friends.pilllight.core.model.CardGroupId
import zero.friends.pilllight.core.model.CustomScheduleSpec
import zero.friends.pilllight.core.model.DosageSchedule
import zero.friends.pilllight.core.model.DrugSummary
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.FolderId
import zero.friends.pilllight.core.model.IngredientCode
import zero.friends.pilllight.core.model.ItemSeq
import zero.friends.pilllight.core.model.MedicationId
import zero.friends.pilllight.core.model.PrescriptionId

private val scheduleSpecJsonCodec = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

internal fun encodeScheduleSpecJson(spec: CustomScheduleSpec?): String =
    if (spec == null) "" else runCatching { scheduleSpecJsonCodec.encodeToString(spec) }.getOrDefault("")

internal fun decodeScheduleSpecJson(raw: String): CustomScheduleSpec? =
    if (raw.isBlank()) null else runCatching { scheduleSpecJsonCodec.decodeFromString<CustomScheduleSpec>(raw) }.getOrNull()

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
    val scheduleSpecJson: String = "",
) {
    fun toDomain(): ActiveMedication = ActiveMedication(
        id = MedicationId(id),
        drug = DrugSummary(
            itemSeq = ItemSeq(itemSeq),
            name = name,
            ingredientCode = IngredientCode(ingredientCode),
            ingredientName = ingredientName,
            efficacyGroup = efficacyGroup,
            oneLineEfficacy = oneLineEfficacy,
            cautionTag = cautionTag,
            isExtendedRelease = isExtendedRelease,
            pillImageUrl = pillImageUrl,
            catalogRevision = catalogRevision,
            drugClass = drugClass,
        ),
        schedule = if (alarmEnabled) {
            DosageSchedule.Scheduled(
                dailyCount = dailyCount,
                remainingDoses = remainingDoses,
                totalDoses = totalDoses,
                nextAlarmAt = EpochMinute(nextAlarmEpochMinute),
            )
        } else {
            DosageSchedule.AsNeeded
        },
        syncedAt = EpochMinute(syncedAtEpochMinute),
        prescriptionId = PrescriptionId(prescriptionId),
        mealRelation = mealRelation,
        bagTitle = bagTitle,
        cardGroupId = CardGroupId(cardGroupId),
        folderId = folderId?.let(::FolderId),
        originalFolderId = originalFolderId?.let(::FolderId),
        sortOrder = sortOrder,
        lastTakenAt = lastTakenAtEpochMinute?.let(::EpochMinute),
        completedAt = completedAtEpochMinute?.let(::EpochMinute),
        customScheduleSpec = decodeScheduleSpecJson(scheduleSpecJson),
    )
}

/**
 * SQLite sort key used exclusively for [DosageSchedule.AsNeeded] (alarm-free PRN) rows so they
 * naturally sort after scheduled prescriptions under `ORDER BY nextAlarmEpochMinute ASC`.
 * Note: `alarmEnabled == false` maps strictly to [DosageSchedule.AsNeeded] (PRN).
 */
internal const val UNSCHEDULED_SORT_KEY = Long.MAX_VALUE

fun ActiveMedication.toEntity(): ActiveMedicationEntity {
    val scheduled = scheduledOrNull
    return ActiveMedicationEntity(
        id = id.value,
        itemSeq = drug.itemSeq.value,
        name = drug.name,
        ingredientCode = drug.ingredientCode.value,
        ingredientName = drug.ingredientName,
        efficacyGroup = drug.efficacyGroup,
        oneLineEfficacy = drug.oneLineEfficacy,
        cautionTag = drug.cautionTag,
        isExtendedRelease = drug.isExtendedRelease,
        pillImageUrl = drug.pillImageUrl,
        catalogRevision = drug.catalogRevision,
        drugClass = drug.drugClass,
        remainingDoses = scheduled?.remainingDoses ?: 0,
        totalDoses = scheduled?.totalDoses ?: customScheduleSpec?.totalDoses ?: 0,
        dailyCount = scheduled?.dailyCount ?: customScheduleSpec?.dailyCount ?: 0,
        nextAlarmEpochMinute = scheduled?.nextAlarmAt?.value ?: UNSCHEDULED_SORT_KEY,
        syncedAtEpochMinute = syncedAt.value,
        prescriptionId = effectivePrescriptionId.value,
        mealRelation = mealRelation,
        bagTitle = bagTitle,
        cardGroupId = cardGroupId.value,
        folderId = folderId?.value,
        originalFolderId = originalFolderId?.value,
        sortOrder = sortOrder,
        alarmEnabled = scheduled != null,
        lastTakenAtEpochMinute = lastTakenAt?.value,
        completedAtEpochMinute = completedAt?.value,
        scheduleSpecJson = encodeScheduleSpecJson(customScheduleSpec),
    )
}
