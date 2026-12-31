package zero.pilllight.data.source.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import zero.pilllight.data.source.entity.DurContraindicationRuleEntity

@Dao
interface DurRuleDao {
    @Query("SELECT * FROM dur_contraindication_rule ORDER BY updatedAtEpochSeconds DESC LIMIT :limit")
    suspend fun getAll(limit: Int = MAX_STORED_DUR_RULES): List<DurContraindicationRuleEntity>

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

    @Query("DELETE FROM dur_contraindication_rule")
    suspend fun deleteAll()

    @Query(
        "DELETE FROM dur_contraindication_rule " +
            "WHERE (codeA || '|' || codeB) NOT IN (" +
            "SELECT codeA || '|' || codeB FROM dur_contraindication_rule " +
            "ORDER BY updatedAtEpochSeconds DESC LIMIT :maxRows" +
            ")",
    )
    suspend fun pruneToLimit(maxRows: Int = MAX_STORED_DUR_RULES)

    @Query("DELETE FROM dur_contraindication_rule WHERE codeA = :code OR codeB = :code")
    suspend fun deleteRulesForCode(code: String)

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

    @Transaction
    suspend fun replaceRulesForCodes(
        codes: List<String>,
        rules: List<DurContraindicationRuleEntity>,
    ) {
        for (code in codes) {
            deleteRulesForCode(code)
        }
        for (rule in rules) {
            upsertRule(
                codeA = rule.codeA,
                codeB = rule.codeB,
                reason = rule.reason,
            )
        }
    }

    companion object {
        const val MAX_STORED_DUR_RULES = 5_000
    }
}
