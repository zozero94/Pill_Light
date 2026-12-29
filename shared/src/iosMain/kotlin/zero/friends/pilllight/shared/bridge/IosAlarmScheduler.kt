package zero.friends.pilllight.shared.bridge

import kotlin.coroutines.resume
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarUnitDay
import platform.Foundation.NSCalendarUnitHour
import platform.Foundation.NSCalendarUnitMinute
import platform.Foundation.NSCalendarUnitMonth
import platform.Foundation.NSCalendarUnitYear
import platform.Foundation.NSDate
import platform.Foundation.NSNumber
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeIntervalSince1970
import platform.UserNotifications.UNCalendarNotificationTrigger
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationAction
import platform.UserNotifications.UNNotificationActionOptionNone
import platform.UserNotifications.UNNotificationCategory
import platform.UserNotifications.UNNotificationCategoryOptionCustomDismissAction
import platform.UserNotifications.UNNotificationInterruptionLevel
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNTimeIntervalNotificationTrigger
import platform.UserNotifications.UNUserNotificationCenter
import zero.friends.pilllight.core.model.AlarmMode
import zero.friends.pilllight.core.model.AlarmPreferences
import zero.friends.pilllight.core.model.AlarmRingBehavior
import zero.friends.pilllight.core.model.AlarmSound
import zero.friends.pilllight.core.model.DoseAlarmPlan
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.core.model.PrescriptionId
import zero.friends.pilllight.domain.repository.AlarmScheduler
import zero.friends.pilllight.domain.repository.MedicationRepository

@OptIn(ExperimentalForeignApi::class)
class IosAlarmScheduler(
    private val medicationRepository: MedicationRepository,
) : AlarmScheduler {

    private val syncMutex = Mutex()
    private val center: UNUserNotificationCenter
        get() = UNUserNotificationCenter.currentNotificationCenter()

    fun registerCategories(snoozeMinutes: Int = 10) {
        val takeAction = UNNotificationAction.actionWithIdentifier(
            identifier = ACTION_TAKE_NOW,
            title = "먹었어요 ✓",
            options = UNNotificationActionOptionNone,
        )
        val snoozeAction = UNNotificationAction.actionWithIdentifier(
            identifier = ACTION_SNOOZE,
            title = "${snoozeMinutes.coerceIn(1, 120)}분 뒤 다시",
            options = UNNotificationActionOptionNone,
        )
        val category = UNNotificationCategory.categoryWithIdentifier(
            identifier = CATEGORY_DOSE_ALARM,
            actions = listOf(takeAction, snoozeAction),
            intentIdentifiers = emptyList<String>(),
            options = UNNotificationCategoryOptionCustomDismissAction,
        )
        center.setNotificationCategories(setOf(category))
    }

    override suspend fun schedulePlan(prescriptionId: PrescriptionId, plan: DoseAlarmPlan) = Unit

    override suspend fun rescheduleNextAlarm(prescriptionId: PrescriptionId, newAlarmAt: EpochMinute) = Unit

    override suspend fun syncUnifiedSlotAlarms(slotMinutes: List<EpochMinute>) = syncMutex.withLock {
        val prefs = runCatching { medicationRepository.getAlarmPreferences() }.getOrDefault(AlarmPreferences())
        registerCategories(prefs.snoozeMinutes)

        val pendingRequests = fetchPendingRequests()
        val clearSnoozes = slotMinutes.isEmpty()
        val nowSeconds = NSDate().timeIntervalSince1970
        val activeSlotSet = slotMinutes.mapTo(HashSet()) { it.value.toString() }

        val idsToRemove = pendingRequests
            .map { it.identifier }
            .filter { id ->
                when {
                    id.startsWith(SLOT_ID_PREFIX) -> true
                    id.startsWith(SNOOZE_ID_PREFIX) -> {
                        val slotKey = id.removePrefix(SNOOZE_ID_PREFIX)
                        clearSnoozes || slotKey !in activeSlotSet
                    }
                    else -> false
                }
            }
        if (idsToRemove.isNotEmpty()) {
            center.removePendingNotificationRequestsWithIdentifiers(idsToRemove)
        }
        if (clearSnoozes) {
            center.removeDeliveredNotificationsWithIdentifiers(idsToRemove)
            return@withLock
        }

        val isStrongContinuous = prefs.mode == AlarmMode.STRONG &&
            prefs.ringBehavior == AlarmRingBehavior.CONTINUOUS
        val maxSlots = if (isStrongContinuous) MAX_SLOTS_STRONG_WITH_FOLLOWUPS else MAX_SLOTS_STANDARD
        val followUpOffsets = if (isStrongContinuous) listOf(0L, 2L, 5L) else listOf(0L)

        slotMinutes
            .distinct()
            .sorted()
            .filter { it.value * 60.0 > nowSeconds }
            .take(maxSlots)
            .forEach { slot ->
                followUpOffsets.forEach { offsetMin ->
                    val fireMinute = EpochMinute(slot.value + offsetMin)
                    val identifier = if (offsetMin == 0L) {
                        "$SLOT_ID_PREFIX${slot.value}"
                    } else {
                        "$SLOT_ID_PREFIX${slot.value}_r$offsetMin"
                    }
                    scheduleLocalRequest(
                        identifier = identifier,
                        scheduledAt = slot,
                        fireAt = fireMinute,
                        isSnooze = false,
                        isFollowUp = offsetMin > 0L,
                        preferences = prefs,
                    )
                }
            }
    }

    override suspend fun scheduleSnoozeAlarm(scheduledAt: EpochMinute, snoozeUntil: EpochMinute) = syncMutex.withLock {
        val prefs = runCatching { medicationRepository.getAlarmPreferences() }.getOrDefault(AlarmPreferences())
        registerCategories(prefs.snoozeMinutes)
        scheduleLocalRequest(
            identifier = "$SNOOZE_ID_PREFIX${scheduledAt.value}",
            scheduledAt = scheduledAt,
            fireAt = snoozeUntil,
            isSnooze = true,
            isFollowUp = false,
            preferences = prefs,
        )
    }

    override suspend fun getScheduledSnoozeSlots(): Set<EpochMinute> = syncMutex.withLock {
        fetchPendingRequests()
            .map { it.identifier }
            .filter { it.startsWith(SNOOZE_ID_PREFIX) }
            .mapNotNull { it.removePrefix(SNOOZE_ID_PREFIX).toLongOrNull()?.let(::EpochMinute) }
            .toSet()
    }

    suspend fun getScheduledSlotMinutes(): Set<EpochMinute> = syncMutex.withLock {
        fetchPendingRequests()
            .map { it.identifier }
            .filter { it.startsWith(SLOT_ID_PREFIX) && !it.contains("_r") }
            .mapNotNull { it.removePrefix(SLOT_ID_PREFIX).toLongOrNull()?.let(::EpochMinute) }
            .toSet()
    }

    suspend fun scheduleDebugDelayedNotification(
        scheduledAt: EpochMinute,
        delaySeconds: Int,
        isSnooze: Boolean,
        useTimeSensitive: Boolean,
    ): Boolean = syncMutex.withLock {
        val prefs = runCatching { medicationRepository.getAlarmPreferences() }.getOrDefault(AlarmPreferences())
        registerCategories(prefs.snoozeMinutes)
        val trigger = UNTimeIntervalNotificationTrigger.triggerWithTimeInterval(
            timeInterval = delaySeconds.coerceIn(1, 60).toDouble(),
            repeats = false,
        )
        val id = "$DEBUG_ID_PREFIX${scheduledAt.value}"
        val failed = addRequestAwaiting(
            buildRequest(
                identifier = id,
                scheduledAt = scheduledAt,
                isSnooze = isSnooze,
                isFollowUp = false,
                preferences = prefs,
                useTimeSensitive = useTimeSensitive,
                trigger = trigger,
            ),
        )
        if (failed && useTimeSensitive) {
            !addRequestAwaiting(
                buildRequest(
                    identifier = id,
                    scheduledAt = scheduledAt,
                    isSnooze = isSnooze,
                    isFollowUp = false,
                    preferences = prefs,
                    useTimeSensitive = false,
                    trigger = trigger,
                ),
            )
        } else {
            !failed
        }
    }

    override suspend fun cancelSlotAlarmAndNotification(scheduledAt: EpochMinute) = syncMutex.withLock {
        val ids = listOf(
            "$SLOT_ID_PREFIX${scheduledAt.value}",
            "$SLOT_ID_PREFIX${scheduledAt.value}_r2",
            "$SLOT_ID_PREFIX${scheduledAt.value}_r5",
            "$SNOOZE_ID_PREFIX${scheduledAt.value}",
        )
        center.removePendingNotificationRequestsWithIdentifiers(ids)
        center.removeDeliveredNotificationsWithIdentifiers(ids)
    }

    override suspend fun cancelAllAlarmsAndNotifications() = syncMutex.withLock {
        val pendingIds = fetchPendingRequests()
            .map { it.identifier }
            .filter { it.startsWith(SLOT_ID_PREFIX) || it.startsWith(SNOOZE_ID_PREFIX) }
        if (pendingIds.isNotEmpty()) {
            center.removePendingNotificationRequestsWithIdentifiers(pendingIds)
        }
        center.removeAllDeliveredNotifications()
    }

    private suspend fun fetchPendingRequests(): List<UNNotificationRequest> =
        suspendCancellableCoroutine { cont ->
            center.getPendingNotificationRequestsWithCompletionHandler { requests ->
                val list = requests.orEmpty().mapNotNull { it as? UNNotificationRequest }
                if (cont.isActive) cont.resume(list)
            }
        }

    private suspend fun scheduleLocalRequest(
        identifier: String,
        scheduledAt: EpochMinute,
        fireAt: EpochMinute,
        isSnooze: Boolean,
        isFollowUp: Boolean,
        preferences: AlarmPreferences,
    ) {
        val fireSeconds = fireAt.value * 60.0
        val nowSeconds = NSDate().timeIntervalSince1970
        val trigger = if (fireSeconds <= nowSeconds) {
            UNTimeIntervalNotificationTrigger.triggerWithTimeInterval(timeInterval = 2.0, repeats = false)
        } else {
            val fireDate = NSDate.dateWithTimeIntervalSince1970(fireSeconds)
            val components = NSCalendar.currentCalendar.components(
                NSCalendarUnitYear or NSCalendarUnitMonth or NSCalendarUnitDay or NSCalendarUnitHour or NSCalendarUnitMinute,
                fromDate = fireDate,
            )
            UNCalendarNotificationTrigger.triggerWithDateMatchingComponents(components, repeats = false)
        }

        val tryTimeSensitive = preferences.mode == AlarmMode.STRONG
        val firstError = addRequestAwaiting(
            buildRequest(
                identifier = identifier,
                scheduledAt = scheduledAt,
                isSnooze = isSnooze,
                isFollowUp = isFollowUp,
                preferences = preferences,
                useTimeSensitive = tryTimeSensitive,
                trigger = trigger,
            ),
        )
        // Fallback to standard active interruption level if the Time Sensitive entitlement is absent/denied.
        if (firstError && tryTimeSensitive) {
            addRequestAwaiting(
                buildRequest(
                    identifier = identifier,
                    scheduledAt = scheduledAt,
                    isSnooze = isSnooze,
                    isFollowUp = isFollowUp,
                    preferences = preferences,
                    useTimeSensitive = false,
                    trigger = trigger,
                ),
            )
        }
    }

    private fun buildRequest(
        identifier: String,
        scheduledAt: EpochMinute,
        isSnooze: Boolean,
        isFollowUp: Boolean,
        preferences: AlarmPreferences,
        useTimeSensitive: Boolean,
        trigger: platform.UserNotifications.UNNotificationTrigger,
    ): UNNotificationRequest {
        val content = UNMutableNotificationContent().apply {
            setTitle(
                when {
                    isSnooze -> "다시 알림 · 복약 시간이에요"
                    isFollowUp -> "아직 복용하지 않은 약이 있어요"
                    else -> "복약 시간이에요"
                },
            )
            setBody("탭해서 복용한 약을 확인하고 체크해 주세요.")
            setCategoryIdentifier(CATEGORY_DOSE_ALARM)
            setSound(resolveIosSound(preferences.sound))
            setUserInfo(
                mapOf(
                    USER_INFO_SCHEDULED_MINUTE to NSNumber(longLong = scheduledAt.value),
                    USER_INFO_IS_SNOOZE to NSNumber(bool = isSnooze),
                ),
            )
            if (useTimeSensitive) {
                setInterruptionLevel(UNNotificationInterruptionLevel.UNNotificationInterruptionLevelTimeSensitive)
            }
        }
        return UNNotificationRequest.requestWithIdentifier(identifier, content, trigger)
    }

    private suspend fun addRequestAwaiting(request: UNNotificationRequest): Boolean =
        suspendCancellableCoroutine { cont ->
            center.addNotificationRequest(request) { error ->
                if (cont.isActive) cont.resume(error != null)
            }
        }

    private fun resolveIosSound(sound: AlarmSound): UNNotificationSound? = when (sound) {
        AlarmSound.VibrateOnly -> UNNotificationSound.defaultSound()
        AlarmSound.SystemDefault -> UNNotificationSound.defaultSound()
        is AlarmSound.BuiltIn -> UNNotificationSound.soundNamed("${sound.preset.resourceKey}.wav")
        is AlarmSound.DeviceUri -> UNNotificationSound.defaultSound()
    }

    companion object {
        const val CATEGORY_DOSE_ALARM = "PILLLIGHT_DOSE_CATEGORY"
        const val ACTION_TAKE_NOW = "PILLLIGHT_ACTION_TAKE_NOW"
        const val ACTION_SNOOZE = "PILLLIGHT_ACTION_SNOOZE"

        const val USER_INFO_SCHEDULED_MINUTE = "scheduledMinute"
        const val USER_INFO_IS_SNOOZE = "isSnooze"

        private const val SLOT_ID_PREFIX = "pilllight-slot-"
        private const val SNOOZE_ID_PREFIX = "pilllight-snooze-"
        private const val DEBUG_ID_PREFIX = "pilllight-debug-"
        private const val MAX_SLOTS_STANDARD = 30
        private const val MAX_SLOTS_STRONG_WITH_FOLLOWUPS = 18
    }
}
