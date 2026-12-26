package zero.friends.pilllight.data.source.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import zero.friends.pilllight.core.model.DoseScheduleRecord
import zero.friends.pilllight.core.model.DoseScheduleStatus
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.PrescriptionId
import zero.friends.pilllight.core.model.ScheduleId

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
        id = ScheduleId(id),
        prescriptionId = PrescriptionId(prescriptionId),
        doseNumber = doseNumber,
        totalDoses = totalDoses,
        dailyCount = dailyCount,
        mealRelation = mealRelation,
        scheduledAt = EpochMinute(scheduledEpochMinute),
        status = if (status == DoseScheduleStatus.TAKEN.name) {
            DoseScheduleStatus.TAKEN
        } else {
            DoseScheduleStatus.PENDING
        },
        takenAt = takenAtEpochMinute?.let(::EpochMinute),
    )
}

fun DoseScheduleRecord.toEntity(): DoseScheduleEntity = DoseScheduleEntity(
    id = id.value,
    prescriptionId = prescriptionId.value,
    doseNumber = doseNumber,
    totalDoses = totalDoses,
    dailyCount = dailyCount,
    mealRelation = mealRelation,
    scheduledEpochMinute = scheduledAt.value,
    status = status.name,
    takenAtEpochMinute = takenAt?.value,
)
