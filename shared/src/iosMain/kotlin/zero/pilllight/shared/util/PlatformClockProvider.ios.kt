package zero.pilllight.shared.util

import kotlin.time.Duration.Companion.seconds
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarUnitHour
import platform.Foundation.NSCalendarUnitMinute
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.mvi.ClockProvider

actual object PlatformClockProvider : ClockProvider {
    override fun nowEpochMinutes(): EpochMinute =
        EpochMinute(NSDate().timeIntervalSince1970.seconds.inWholeMinutes)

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
