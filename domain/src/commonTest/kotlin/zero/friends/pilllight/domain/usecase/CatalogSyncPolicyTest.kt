package zero.friends.pilllight.domain.usecase

import zero.friends.pilllight.core.model.EpochMinute
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CatalogSyncPolicyTest {

    @Test
    fun needsRefreshWhenNeverSyncedIntervalElapsedOrClockSkewed() {
        val now = EpochMinute(29_000_000L)
        val sevenDays = CatalogSyncPolicy.DEFAULT_REFRESH_INTERVAL_MINUTES

        assertTrue(CatalogSyncPolicy.needsRefresh(syncedAt = EpochMinute(0L), now = now))
        assertTrue(CatalogSyncPolicy.needsRefresh(syncedAt = EpochMinute(-1L), now = now))
        assertTrue(CatalogSyncPolicy.needsRefresh(syncedAt = now + 60L, now = now))
        assertFalse(CatalogSyncPolicy.needsRefresh(syncedAt = now - sevenDays + 1L, now = now))
        assertTrue(CatalogSyncPolicy.needsRefresh(syncedAt = now - sevenDays, now = now))
        assertTrue(CatalogSyncPolicy.needsRefresh(syncedAt = now - sevenDays - 60L, now = now))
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
