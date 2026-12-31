package zero.pilllight.data.source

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
import zero.pilllight.core.model.DEFAULT_ALARM_SNOOZE_MINUTES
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
    version = 8,
    exportSchema = true,
)
@ConstructedBy(PillLightDatabaseConstructor::class)
abstract class PillLightDatabase : RoomDatabase() {
    abstract fun medicationDao(): MedicationDao
    abstract fun durRuleDao(): DurRuleDao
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

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `dur_contraindication_rule` (" +
                "`codeA` TEXT NOT NULL, " +
                "`codeB` TEXT NOT NULL, " +
                "`reason` TEXT NOT NULL, " +
                "`updatedAtEpochSeconds` INTEGER NOT NULL, " +
                "PRIMARY KEY(`codeA`, `codeB`))",
        )
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "ALTER TABLE app_meta ADD COLUMN alarmMode TEXT NOT NULL DEFAULT '${AppMetaEntity.DEFAULT_ALARM_MODE}'",
        )
        connection.execSQL(
            "ALTER TABLE app_meta ADD COLUMN alarmRingBehavior TEXT NOT NULL DEFAULT '${AppMetaEntity.DEFAULT_ALARM_RING_BEHAVIOR}'",
        )
        connection.execSQL(
            "ALTER TABLE app_meta ADD COLUMN alarmSoundType TEXT NOT NULL DEFAULT '${AppMetaEntity.DEFAULT_ALARM_SOUND_TYPE}'",
        )
        connection.execSQL(
            "ALTER TABLE app_meta ADD COLUMN alarmSoundValue TEXT NOT NULL DEFAULT ''",
        )
        connection.execSQL(
            "ALTER TABLE app_meta ADD COLUMN alarmSoundTitle TEXT NOT NULL DEFAULT ''",
        )
        connection.execSQL(
            "ALTER TABLE app_meta ADD COLUMN alarmSnoozeMinutes INTEGER NOT NULL DEFAULT $DEFAULT_ALARM_SNOOZE_MINUTES",
        )
        connection.execSQL(
            "ALTER TABLE app_meta ADD COLUMN alarmVibrateEnabled INTEGER NOT NULL DEFAULT 1",
        )
        connection.execSQL(
            "ALTER TABLE app_meta ADD COLUMN alarmStrongBypassSilent INTEGER NOT NULL DEFAULT 1",
        )
        connection.execSQL(
            "ALTER TABLE app_meta ADD COLUMN alarmShowDrugNamesOnLockScreen INTEGER NOT NULL DEFAULT 0",
        )
    }
}

val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(connection: SQLiteConnection) {
        // Purge legacy composite-bystander D000147 (acetaminophen) false-positive rules
        // and strip stray wrapping quotes from upstream MFDS contraindication reasons.
        connection.execSQL(
            "DELETE FROM dur_contraindication_rule WHERE codeA = 'D000147' OR codeB = 'D000147'",
        )
        connection.execSQL(
            "UPDATE dur_contraindication_rule " +
                "SET reason = TRIM(reason, ' \"''“”‘’') " +
                "WHERE reason LIKE '\"%' OR reason LIKE '%\"' OR reason LIKE '“%' OR reason LIKE '%”'",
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
    .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
    .fallbackToDestructiveMigration(dropAllTables = true)
    .setDriver(BundledSQLiteDriver())
    .setQueryCoroutineContext(Dispatchers.IO)
    .build()
