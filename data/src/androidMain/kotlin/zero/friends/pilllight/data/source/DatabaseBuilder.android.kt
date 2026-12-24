package zero.friends.pilllight.data.source

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase

@Volatile
private var appContext: Context? = null

fun initDatabaseContext(context: Context) {
    appContext = context.applicationContext
}

internal fun getInitializedAppContextOrNull(): Context? = appContext

actual fun getDatabaseBuilder(): RoomDatabase.Builder<PillLightDatabase> {
    val context = checkNotNull(appContext) {
        "initDatabaseContext(context) must be called before creating PillLightDatabase."
    }
    val dbFile = context.getDatabasePath("pill_light.db")
    return Room.databaseBuilder<PillLightDatabase>(
        context = context,
        name = dbFile.absolutePath,
    )
}
