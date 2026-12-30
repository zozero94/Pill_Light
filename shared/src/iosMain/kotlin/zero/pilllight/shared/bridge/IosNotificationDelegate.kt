package zero.pilllight.shared.bridge

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.Foundation.NSDate
import platform.Foundation.NSNumber
import platform.Foundation.timeIntervalSince1970
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationDefaultActionIdentifier
import platform.UserNotifications.UNNotificationPresentationOptionBanner
import platform.UserNotifications.UNNotificationPresentationOptionList
import platform.UserNotifications.UNNotificationPresentationOptionSound
import platform.UserNotifications.UNNotificationResponse
import platform.UserNotifications.UNUserNotificationCenter
import platform.UserNotifications.UNUserNotificationCenterDelegateProtocol
import platform.darwin.NSObject
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.PendingAlarmAlert
import zero.pilllight.core.mvi.ClockProvider
import zero.pilllight.domain.usecase.CompleteAlarmSlotUseCase
import zero.pilllight.domain.usecase.SnoozeAlarmSlotUseCase

@OptIn(ExperimentalForeignApi::class)
class IosNotificationDelegate(
    private val completeAlarmSlotUseCase: CompleteAlarmSlotUseCase,
    private val snoozeAlarmSlotUseCase: SnoozeAlarmSlotUseCase,
    private val clockProvider: ClockProvider,
) : NSObject(), UNUserNotificationCenterDelegateProtocol {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _pendingAlarmSlot = MutableStateFlow<PendingAlarmAlert?>(null)
    val pendingAlarmSlot: StateFlow<PendingAlarmAlert?> = _pendingAlarmSlot.asStateFlow()

    fun consumePendingAlarmSlot() {
        _pendingAlarmSlot.value = null
    }

    override fun userNotificationCenter(
        center: UNUserNotificationCenter,
        willPresentNotification: UNNotification,
        withCompletionHandler: (ULong) -> Unit,
    ) {
        val options = UNNotificationPresentationOptionBanner or
            UNNotificationPresentationOptionSound or
            UNNotificationPresentationOptionList
        withCompletionHandler(options)
    }

    override fun userNotificationCenter(
        center: UNUserNotificationCenter,
        didReceiveNotificationResponse: UNNotificationResponse,
        withCompletionHandler: () -> Unit,
    ) {
        val userInfo = didReceiveNotificationResponse.notification.request.content.userInfo
        val scheduledLong = (userInfo[IosAlarmScheduler.USER_INFO_SCHEDULED_MINUTE] as? NSNumber)?.longLongValue
        val isSnooze = (userInfo[IosAlarmScheduler.USER_INFO_IS_SNOOZE] as? NSNumber)?.boolValue ?: false
        if (scheduledLong == null) {
            withCompletionHandler()
            return
        }
        val scheduledAt = EpochMinute(scheduledLong)
        val nowMin = EpochMinute((NSDate().timeIntervalSince1970 / 60.0).toLong())

        when (didReceiveNotificationResponse.actionIdentifier) {
            IosAlarmScheduler.ACTION_TAKE_NOW -> {
                scope.launch {
                    runCatching {
                        completeAlarmSlotUseCase(
                            scheduledAt = scheduledAt,
                            takenAt = nowMin,
                            localHourMinute = clockProvider.currentHourMinute(),
                        )
                    }
                    withContext(Dispatchers.Main) { withCompletionHandler() }
                }
            }
            IosAlarmScheduler.ACTION_SNOOZE -> {
                scope.launch {
                    runCatching { snoozeAlarmSlotUseCase(scheduledAt = scheduledAt, now = nowMin) }
                    withContext(Dispatchers.Main) { withCompletionHandler() }
                }
            }
            UNNotificationDefaultActionIdentifier -> {
                _pendingAlarmSlot.value = PendingAlarmAlert(
                    scheduledAt = scheduledAt,
                    isSnoozeTrigger = isSnooze,
                )
                withCompletionHandler()
            }
            else -> withCompletionHandler()
        }
    }
}
