package zero.friends.pilllight.data.source.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "app_meta")
data class AppMetaEntity(
    @PrimaryKey
    val key: String = SINGLETON_KEY,
    val streakDays: Int = 0,
    val themeMode: String = DEFAULT_THEME_MODE,
) {
    companion object {
        const val SINGLETON_KEY = "singleton"
        const val DEFAULT_THEME_MODE = "SYSTEM"
    }
}
