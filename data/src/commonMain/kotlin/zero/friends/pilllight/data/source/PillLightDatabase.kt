package zero.friends.pilllight.data.source

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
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
    version = 5,
    exportSchema = true,
)
@ConstructedBy(PillLightDatabaseConstructor::class)
abstract class PillLightDatabase : RoomDatabase() {
    abstract fun medicationDao(): MedicationDao
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "ALTER TABLE active_medication ADD COLUMN scheduleSpecJson TEXT NOT NULL DEFAULT ''",
        )
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "ALTER TABLE app_meta ADD COLUMN themeMode TEXT NOT NULL DEFAULT 'SYSTEM'",
        )
    }
}

@Suppress("NO_ACTUAL_FOR_EXPECT")
expect object PillLightDatabaseConstructor : RoomDatabaseConstructor<PillLightDatabase> {
    override fun initialize(): PillLightDatabase
}

expect fun getDatabaseBuilder(): RoomDatabase.Builder<PillLightDatabase>

fun getRoomDatabase(
    builder: RoomDatabase.Builder<PillLightDatabase>,
): PillLightDatabase = builder
    .addMigrations(MIGRATION_3_4, MIGRATION_4_5)
    .fallbackToDestructiveMigration(dropAllTables = true)
    .setDriver(BundledSQLiteDriver())
    .setQueryCoroutineContext(Dispatchers.IO)
    .build()
