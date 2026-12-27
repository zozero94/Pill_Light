package zero.friends.pilllight.domain.usecase

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import zero.friends.pilllight.core.model.EpochMinute

class CatalogSyncPolicyTest {
    @Test
    fun refreshesWhenNeverSyncedOrPastSevenDays() {
        val now = EpochMinute(50_000L)
        val sevenDays = CatalogSyncPolicy.DEFAULT_REFRESH_INTERVAL

        assertTrue(CatalogSyncPolicy.needsRefresh(syncedAt = EpochMinute(0L), now = now))
        assertTrue(CatalogSyncPolicy.needsRefresh(syncedAt = EpochMinute(-1L), now = now))
        assertTrue(CatalogSyncPolicy.needsRefresh(syncedAt = now + 1.hours, now = now))
        assertFalse(CatalogSyncPolicy.needsRefresh(syncedAt = now - sevenDays + 1.minutes, now = now))
        assertTrue(CatalogSyncPolicy.needsRefresh(syncedAt = now - sevenDays, now = now))
        assertTrue(CatalogSyncPolicy.needsRefresh(syncedAt = now - sevenDays - 1.hours, now = now))
    }

    @Test
    fun detectsRemoteCatalogRevisionChange() {
        assertFalse(CatalogSyncPolicy.hasRevisionChanged(localRevision = "20261201", remoteRevision = null))
        assertFalse(CatalogSyncPolicy.hasRevisionChanged(localRevision = "20261201", remoteRevision = "   "))
        assertFalse(CatalogSyncPolicy.hasRevisionChanged(localRevision = "20261201", remoteRevision = "20261201"))
        assertTrue(CatalogSyncPolicy.hasRevisionChanged(localRevision = null, remoteRevision = "20261201"))
        assertTrue(CatalogSyncPolicy.hasRevisionChanged(localRevision = "20261201", remoteRevision = "20261224"))
    }
}
