package zero.friends.pilllight.data.source.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import zero.friends.pilllight.data.source.entity.DurContraindicationRuleEntity

@Dao
interface DurRuleDao {
    @Query("SELECT * FROM dur_contraindication_rule")
    suspend fun getAll(): List<DurContraindicationRuleEntity>

    @Query(
        "INSERT INTO dur_contraindication_rule (codeA, codeB, reason, updatedAtEpochSeconds) " +
            "VALUES (:codeA, :codeB, :reason, CAST(strftime('%s', 'now') AS INTEGER)) " +
            "ON CONFLICT(codeA, codeB) DO UPDATE SET " +
            "reason = CASE WHEN excluded.reason != '' THEN excluded.reason ELSE dur_contraindication_rule.reason END, " +
            "updatedAtEpochSeconds = CAST(strftime('%s', 'now') AS INTEGER)",
    )
    suspend fun upsertRule(
        codeA: String,
        codeB: String,
        reason: String,
    )

    @Transaction
    suspend fun upsertAll(rules: List<DurContraindicationRuleEntity>) {
        for (rule in rules) {
            upsertRule(
                codeA = rule.codeA,
                codeB = rule.codeB,
                reason = rule.reason,
            )
        }
    }
}
