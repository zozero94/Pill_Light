package zero.friends.pilllight.domain.usecase

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CatalogSyncPolicyTest {

    @Test
    fun needsRefreshWhenNeverSyncedIntervalElapsedOrClockSkewed() {
        val now = 29_000_000L
        val sevenDays = CatalogSyncPolicy.DEFAULT_REFRESH_INTERVAL_MINUTES

        assertTrue(CatalogSyncPolicy.needsRefresh(syncedAtEpochMinute = 0L, nowEpochMinute = now))
        assertTrue(CatalogSyncPolicy.needsRefresh(syncedAtEpochMinute = -1L, nowEpochMinute = now))
        assertTrue(CatalogSyncPolicy.needsRefresh(syncedAtEpochMinute = now + 60L, nowEpochMinute = now))
        assertFalse(CatalogSyncPolicy.needsRefresh(syncedAtEpochMinute = now - sevenDays + 1L, nowEpochMinute = now))
        assertTrue(CatalogSyncPolicy.needsRefresh(syncedAtEpochMinute = now - sevenDays, nowEpochMinute = now))
        assertTrue(CatalogSyncPolicy.needsRefresh(syncedAtEpochMinute = now - sevenDays - 60L, nowEpochMinute = now))
    }

    @Test
    fun hasRevisionChangedDetectsMfdsUpdateDateDifferences() {
        assertFalse(CatalogSyncPolicy.hasRevisionChanged(localRevision = "20261201", remoteRevision = null))
        assertFalse(CatalogSyncPolicy.hasRevisionChanged(localRevision = "20261201", remoteRevision = "   "))
        assertFalse(CatalogSyncPolicy.hasRevisionChanged(localRevision = "20261201", remoteRevision = "20261201"))
        assertTrue(CatalogSyncPolicy.hasRevisionChanged(localRevision = null, remoteRevision = "20261201"))
        assertTrue(CatalogSyncPolicy.hasRevisionChanged(localRevision = "20261201", remoteRevision = "20261224"))
    }
}
