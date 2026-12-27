package zero.friends.pilllight.domain.usecase

import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import zero.friends.pilllight.core.model.EpochMinute

object CatalogSyncPolicy {
    val DEFAULT_REFRESH_INTERVAL: Duration = 7.days

    fun needsRefresh(
        syncedAt: EpochMinute,
        now: EpochMinute,
        interval: Duration = DEFAULT_REFRESH_INTERVAL,
    ): Boolean {
        if (syncedAt.value <= 0L || now < syncedAt) return true
        return now.elapsedSince(syncedAt) >= interval
    }

    fun hasRevisionChanged(
        localRevision: String?,
        remoteRevision: String?,
    ): Boolean {
        if (remoteRevision.isNullOrBlank()) return false
        return localRevision != remoteRevision
    }
}
