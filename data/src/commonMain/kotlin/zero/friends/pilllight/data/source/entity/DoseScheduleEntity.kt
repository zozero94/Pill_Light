package zero.friends.pilllight.data.source.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import zero.friends.pilllight.core.model.DoseScheduleRecord
import zero.friends.pilllight.core.model.DoseScheduleStatus

@Entity(
    tableName = "dose_schedule",
    indices = [
        Index(value = ["scheduledEpochMinute"]),
        Index(value = ["status", "scheduledEpochMinute"]),
        Index(value = ["prescriptionId", "status", "scheduledEpochMinute"]),
    ],
)
data class DoseScheduleEntity(
    @PrimaryKey
    val id: String,
    val prescriptionId: String,
    val doseNumber: Int,
    val totalDoses: Int,
    val dailyCount: Int,
    val mealRelation: String,
    val scheduledEpochMinute: Long,
    val status: String,
    val takenAtEpochMinute: Long? = null,
) {
    fun toDomain(): DoseScheduleRecord = DoseScheduleRecord(
        id = id,
        prescriptionId = prescriptionId,
        doseNumber = doseNumber,
        totalDoses = totalDoses,
        dailyCount = dailyCount,
        mealRelation = mealRelation,
        scheduledEpochMinute = scheduledEpochMinute,
        status = if (status == DoseScheduleStatus.TAKEN.name) {
            DoseScheduleStatus.TAKEN
        } else {
            DoseScheduleStatus.PENDING
        },
        takenAtEpochMinute = takenAtEpochMinute,
    )
}

fun DoseScheduleRecord.toEntity(): DoseScheduleEntity = DoseScheduleEntity(
    id = id,
    prescriptionId = prescriptionId,
    doseNumber = doseNumber,
    totalDoses = totalDoses,
    dailyCount = dailyCount,
    mealRelation = mealRelation,
    scheduledEpochMinute = scheduledEpochMinute,
    status = status.name,
    takenAtEpochMinute = takenAtEpochMinute,
)
