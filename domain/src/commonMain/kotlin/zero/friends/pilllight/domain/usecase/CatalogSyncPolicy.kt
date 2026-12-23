package zero.friends.pilllight.domain.usecase

object CatalogSyncPolicy {
    const val DEFAULT_REFRESH_INTERVAL_MINUTES: Long = 7 * 24 * 60L // 7 days

    fun needsRefresh(
        syncedAtEpochMinute: Long,
        nowEpochMinute: Long,
        intervalMinutes: Long = DEFAULT_REFRESH_INTERVAL_MINUTES,
    ): Boolean {
        if (syncedAtEpochMinute <= 0L || nowEpochMinute < syncedAtEpochMinute) return true
        return (nowEpochMinute - syncedAtEpochMinute) >= intervalMinutes
    }

    fun hasRevisionChanged(
        localRevision: String?,
        remoteRevision: String?,
    ): Boolean {
        if (remoteRevision.isNullOrBlank()) return false
        return localRevision != remoteRevision
    }
}
