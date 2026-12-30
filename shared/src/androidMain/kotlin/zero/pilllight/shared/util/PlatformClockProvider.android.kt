package zero.pilllight.shared.util

import java.util.Calendar
import kotlin.time.Duration.Companion.milliseconds
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.mvi.ClockProvider

actual object PlatformClockProvider : ClockProvider {
    override fun nowEpochMinutes(): EpochMinute =
        EpochMinute(System.currentTimeMillis().milliseconds.inWholeMinutes)

    override fun currentHourMinute(): Pair<Int, Int> {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.HOUR_OF_DAY) to cal.get(Calendar.MINUTE)
    }
}
