package zero.friends.pilllight.domain.usecase

import zero.friends.pilllight.core.model.EpochMinute

object CatalogSyncPolicy {
    const val DEFAULT_REFRESH_INTERVAL_MINUTES: Long = 7 * 24 * 60L // 7 days

    fun needsRefresh(
        syncedAt: EpochMinute,
        now: EpochMinute,
        intervalMinutes: Long = DEFAULT_REFRESH_INTERVAL_MINUTES,
    ): Boolean {
        if (syncedAt.value <= 0L || now < syncedAt) return true
        return (now - syncedAt) >= intervalMinutes
    }

    fun hasRevisionChanged(
        localRevision: String?,
        remoteRevision: String?,
    ): Boolean {
        if (remoteRevision.isNullOrBlank()) return false
        return localRevision != remoteRevision
    }
}
