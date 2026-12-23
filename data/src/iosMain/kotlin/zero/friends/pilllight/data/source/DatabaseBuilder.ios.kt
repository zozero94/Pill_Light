package zero.friends.pilllight.data.source

import androidx.room.Room
import androidx.room.RoomDatabase
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDomainMask

actual fun getDatabaseBuilder(): RoomDatabase.Builder<PillLightDatabase> {
    val fileManager = NSFileManager.defaultManager
    val supportDir = requireNotNull(
        fileManager.URLForDirectory(
            directory = NSApplicationSupportDirectory,
            inDomain = NSUserDomainMask,
            appropriateForURL = null,
            create = true,
            error = null,
        ),
    ) { "Unable to resolve iOS Application Support directory for PillLightDatabase." }

    val dbDir = requireNotNull(supportDir.URLByAppendingPathComponent("PillLight", isDirectory = true))
    fileManager.createDirectoryAtURL(
        url = dbDir,
        withIntermediateDirectories = true,
        attributes = null,
        error = null,
    )
    // Match Android allowBackup=false: exclude health DB & SQLite WAL files from iCloud backup
    dbDir.setResourceValue(
        value = true,
        forKey = NSURLIsExcludedFromBackupKey,
        error = null,
    )

    val dbFile = requireNotNull(dbDir.path) + "/pill_light.db"
    return Room.databaseBuilder<PillLightDatabase>(
        name = dbFile,
        factory = { PillLightDatabaseConstructor.initialize() },
    )
}
