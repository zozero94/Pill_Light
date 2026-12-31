package zero.pilllight.data.source

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import zero.pilllight.data.source.dao.DurRuleDao
import zero.pilllight.data.source.dao.MedicationDao
import zero.pilllight.data.source.entity.ActiveMedicationEntity
import zero.pilllight.data.source.entity.AppMetaEntity
import zero.pilllight.data.source.entity.BagFolderEntity
import zero.pilllight.data.source.entity.DoseScheduleEntity
import zero.pilllight.data.source.entity.DurContraindicationRuleEntity

@Database(
    entities = [
        ActiveMedicationEntity::class,
        DoseScheduleEntity::class,
        AppMetaEntity::class,
        BagFolderEntity::class,
        DurContraindicationRuleEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@ConstructedBy(PillLightDatabaseConstructor::class)
abstract class PillLightDatabase : RoomDatabase() {
    abstract fun medicationDao(): MedicationDao
    abstract fun durRuleDao(): DurRuleDao
}

@Suppress("NO_ACTUAL_FOR_EXPECT")
expect object PillLightDatabaseConstructor : RoomDatabaseConstructor<PillLightDatabase> {
    override fun initialize(): PillLightDatabase
}

expect fun getDatabaseBuilder(): RoomDatabase.Builder<PillLightDatabase>

fun getRoomDatabase(
    builder: RoomDatabase.Builder<PillLightDatabase>,
): PillLightDatabase = builder
    .setDriver(BundledSQLiteDriver())
    .setQueryCoroutineContext(Dispatchers.IO)
    .build()
