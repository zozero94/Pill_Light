package zero.friends.pilllight.data.source

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import zero.friends.pilllight.data.source.dao.MedicationDao
import zero.friends.pilllight.data.source.entity.ActiveMedicationEntity
import zero.friends.pilllight.data.source.entity.AppMetaEntity
import zero.friends.pilllight.data.source.entity.BagFolderEntity
import zero.friends.pilllight.data.source.entity.DoseScheduleEntity

@Database(
    entities = [
        ActiveMedicationEntity::class,
        DoseScheduleEntity::class,
        AppMetaEntity::class,
        BagFolderEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
@ConstructedBy(PillLightDatabaseConstructor::class)
abstract class PillLightDatabase : RoomDatabase() {
    abstract fun medicationDao(): MedicationDao
}

@Suppress("NO_ACTUAL_FOR_EXPECT")
expect object PillLightDatabaseConstructor : RoomDatabaseConstructor<PillLightDatabase> {
    override fun initialize(): PillLightDatabase
}

expect fun getDatabaseBuilder(): RoomDatabase.Builder<PillLightDatabase>

fun getRoomDatabase(
    builder: RoomDatabase.Builder<PillLightDatabase>,
): PillLightDatabase = builder
    // Pre-release: allow clean schema resets without throwaway migrations until v1 ships
    .fallbackToDestructiveMigration(dropAllTables = true)
    .setDriver(BundledSQLiteDriver())
    .setQueryCoroutineContext(Dispatchers.IO)
    .build()
