package zero.friends.pilllight.shared.util

import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarUnitHour
import platform.Foundation.NSCalendarUnitMinute
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.mvi.ClockProvider

actual object PlatformClockProvider : ClockProvider {
    override fun nowEpochMinutes(): EpochMinute =
        EpochMinute((NSDate().timeIntervalSince1970 / 60.0).toLong())

    override fun currentHourMinute(): Pair<Int, Int> {
        val now = NSDate()
        val calendar = NSCalendar.currentCalendar
        val comps = calendar.components(
            unitFlags = NSCalendarUnitHour or NSCalendarUnitMinute,
            fromDate = now,
        )
        return comps.hour.toInt() to comps.minute.toInt()
    }
}
