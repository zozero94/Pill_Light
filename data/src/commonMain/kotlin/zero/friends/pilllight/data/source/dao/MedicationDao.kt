package zero.friends.pilllight.data.source.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import zero.friends.pilllight.data.source.entity.ActiveMedicationEntity
import zero.friends.pilllight.data.source.entity.AppMetaEntity

@Dao
interface MedicationDao {
    @Query("SELECT * FROM active_medication ORDER BY nextAlarmEpochMinute ASC")
    fun observeAll(): Flow<List<ActiveMedicationEntity>>

    @Query("SELECT * FROM active_medication ORDER BY nextAlarmEpochMinute ASC")
    suspend fun getAll(): List<ActiveMedicationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ActiveMedicationEntity>)

    @Update
    suspend fun update(item: ActiveMedicationEntity)

    @Query("SELECT streakDays FROM app_meta WHERE `key` = 'singleton' LIMIT 1")
    fun observeStreakDays(): Flow<Int?>

    @Query("SELECT streakDays FROM app_meta WHERE `key` = 'singleton' LIMIT 1")
    suspend fun getStreakDays(): Int?

    @Query(
        "INSERT INTO app_meta(`key`, streakDays) VALUES ('singleton', 1) " +
            "ON CONFLICT(`key`) DO UPDATE SET streakDays = streakDays + 1",
    )
    suspend fun incrementStreakAtomic()

    @Transaction
    suspend fun incrementAndGetStreak(): Int {
        incrementStreakAtomic()
        return getStreakDays() ?: 1
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMeta(meta: AppMetaEntity)
}
