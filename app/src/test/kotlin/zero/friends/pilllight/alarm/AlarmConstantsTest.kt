package zero.friends.pilllight.alarm

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import zero.friends.pilllight.core.model.EpochMinute

class AlarmConstantsTest {
    @Test
    fun requestCodesAreDeterministicAndSeparatedByKind() {
        val slot = EpochMinute(29_000_000L)
        val slotCode = AlarmConstants.slotRequestCode(slot)
        val snoozeCode = AlarmConstants.snoozeRequestCode(slot)
        val showCode = AlarmConstants.showIntentRequestCode(slot)
        val notifId = AlarmConstants.notificationId(slot)

        assertEquals(slotCode, AlarmConstants.slotRequestCode(slot))
        assertNotEquals(slotCode, snoozeCode)
        assertNotEquals(slotCode, showCode)
        assertNotEquals(slotCode, notifId)
        assertNotEquals(snoozeCode, notifId)
        assertNotEquals(showCode, notifId)
    }

    @Test
    fun requestCodesDoNotCollideAcrossThirtyDayRollingWindow() {
        val start = EpochMinute(29_000_000L)
        val codes = (0L until 60L).map { day ->
            AlarmConstants.slotRequestCode(EpochMinute(start.value + day * 1440L))
        }
        assertEquals(codes.size, codes.toSet().size)
    }

    @Test
    fun negativeMinutesStillProducePositiveRequestCodes() {
        val negative = EpochMinute(-42L)
        assertTrue(AlarmConstants.slotRequestCode(negative) > 0)
        assertTrue(AlarmConstants.snoozeRequestCode(negative) > 0)
        assertTrue(AlarmConstants.showIntentRequestCode(negative) > 0)
        assertTrue(AlarmConstants.notificationId(negative) > 0)
    }

    @Test
    fun computeRetainedSnoozesKeepsPastActiveSnoozesAndDropsExpiredOnes() {
        val now = 29_976_000L
        val previous = setOf(now - 1L, now - 30L, now - 120L, now - 121L)
        val retained = AndroidAlarmScheduler.computeRetainedSnoozes(previous, now)

        assertEquals(setOf(now - 1L, now - 30L, now - 120L), retained)
        assertTrue(AndroidAlarmScheduler.computeRetainedSnoozes(emptySet(), now).isEmpty())
    }
}
