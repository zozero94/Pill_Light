package zero.friends.pilllight.data.source.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import zero.friends.pilllight.core.model.BagFolder
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.FolderId

@Entity(tableName = "bag_folder")
data class BagFolderEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val sortOrder: Int = 0,
    val createdAtEpochMinute: Long = 0L,
) {
    fun toDomain(): BagFolder = BagFolder(
        id = FolderId(id),
        name = name,
        sortOrder = sortOrder,
        createdAt = EpochMinute(createdAtEpochMinute),
    )
}

fun BagFolder.toEntity(): BagFolderEntity = BagFolderEntity(
    id = id.value,
    name = name,
    sortOrder = sortOrder,
    createdAtEpochMinute = createdAt.value,
)
