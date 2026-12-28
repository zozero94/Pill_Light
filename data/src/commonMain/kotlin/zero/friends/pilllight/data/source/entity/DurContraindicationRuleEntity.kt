package zero.friends.pilllight.data.source.entity

import androidx.room.Entity

@Entity(
    tableName = "dur_contraindication_rule",
    primaryKeys = ["codeA", "codeB"],
)
data class DurContraindicationRuleEntity(
    val codeA: String,
    val codeB: String,
    val reason: String,
    val updatedAtEpochSeconds: Long = 0L,
)
