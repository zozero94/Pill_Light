package zero.friends.pilllight.shared.util

import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.mvi.ClockProvider
import java.util.Calendar

actual object PlatformClockProvider : ClockProvider {
    override fun nowEpochMinutes(): EpochMinute = EpochMinute(System.currentTimeMillis() / 60_000L)

    override fun currentHourMinute(): Pair<Int, Int> {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.HOUR_OF_DAY) to cal.get(Calendar.MINUTE)
    }
}
