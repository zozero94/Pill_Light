package zero.pilllight.shared

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusDenied
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVAuthorizationStatusRestricted
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.Foundation.NSBundle
import platform.Foundation.NSDate
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationOpenNotificationSettingsURLString
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIViewController
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusDenied
import platform.UserNotifications.UNAuthorizationStatusEphemeral
import platform.UserNotifications.UNAuthorizationStatusNotDetermined
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNUserNotificationCenter
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import zero.pilllight.core.model.AppThemeMode
import zero.pilllight.core.model.BatteryOptimizationStatus
import zero.pilllight.core.model.CameraPermissionStatus
import zero.pilllight.core.model.DEFAULT_APP_VERSION_NAME
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.core.model.NotificationPermissionStatus
import zero.pilllight.core.model.PendingAlarmAlert
import zero.pilllight.core.model.SystemSettingsDestination
import zero.pilllight.core.model.isSafeExternalWebUrl
import zero.pilllight.shared.bridge.AlarmSchedulerRegistry
import zero.pilllight.shared.bridge.AlarmSoundPreviewRegistry
import zero.pilllight.shared.bridge.AnalyticsRegistry
import zero.pilllight.shared.bridge.AnalyticsTracker
import zero.pilllight.shared.bridge.CameraPreviewRegistry
import zero.pilllight.shared.bridge.DebugToolsRegistry
import zero.pilllight.shared.bridge.IosAlarmScheduler
import zero.pilllight.shared.bridge.IosAlarmSoundPlayer
import zero.pilllight.shared.bridge.IosCameraPreviewProvider
import zero.pilllight.shared.bridge.IosDebugToolsController
import zero.pilllight.shared.bridge.IosNotificationDelegate
import zero.pilllight.shared.bridge.NoOpCameraPreviewProvider
import zero.pilllight.shared.di.AppComponent
import zero.pilllight.shared.di.createAppComponent

internal val sharedAppComponent: AppComponent by lazy { createAppComponent() }
private val iosBootstrapScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
private val iosDebugPendingAlarmSlot = MutableStateFlow<PendingAlarmAlert?>(null)
private var iosAlarmScheduler: IosAlarmScheduler? = null
private var iosNotificationDelegate: IosNotificationDelegate? = null
private var iosBridgesInstalled: Boolean = false

@Suppress("unused")
fun installIosAnalyticsTracker(tracker: AnalyticsTracker) {
    AnalyticsRegistry.install(tracker)
}

@Suppress("unused")
fun initializeIosAlarmBridge() {
    if (iosBridgesInstalled) return
    iosBridgesInstalled = true
    val repo = sharedAppComponent.dataComponent.medicationRepository
    val scheduler = IosAlarmScheduler(repo)
    iosAlarmScheduler = scheduler
    scheduler.registerCategories()
    AlarmSchedulerRegistry.install(scheduler)
    AlarmSoundPreviewRegistry.install(IosAlarmSoundPlayer())
    val delegate = IosNotificationDelegate(
        completeAlarmSlotUseCase = sharedAppComponent.completeAlarmSlotUseCase,
        snoozeAlarmSlotUseCase = sharedAppComponent.snoozeAlarmSlotUseCase,
        clockProvider = sharedAppComponent.clockProvider,
    )
    iosNotificationDelegate = delegate
    UNUserNotificationCenter.currentNotificationCenter().delegate = delegate

    iosBootstrapScope.launch {
        val prefs = runCatching { repo.getAlarmPreferences() }.getOrNull()
        if (prefs != null) {
            scheduler.registerCategories(prefs.snoozeMinutes)
        }
        val nowMin = EpochMinute((NSDate().timeIntervalSince1970 / 60.0).toLong())
        runCatching {
            sharedAppComponent.resyncUpcomingAlarmsUseCase(
                now = nowMin,
                localHourMinute = sharedAppComponent.clockProvider.currentHourMinute(),
            )
        }
    }
}

@Suppress("unused")
fun MainViewController(
    isDebugBuild: Boolean = false,
    onThemeModeChanged: ((AppThemeMode) -> Unit)? = null,
    onDarkSystemBarsChanged: ((Boolean) -> Unit)? = null,
): UIViewController {
    if (CameraPreviewRegistry.current() === NoOpCameraPreviewProvider) {
        CameraPreviewRegistry.install(IosCameraPreviewProvider)
    }
    initializeIosAlarmBridge()
    if (isDebugBuild) {
        val scheduler = iosAlarmScheduler
        if (scheduler != null) {
            DebugToolsRegistry.install(
                IosDebugToolsController(
                    iosAlarmScheduler = scheduler,
                    medicationRepository = sharedAppComponent.dataComponent.medicationRepository,
                    onOpenInAppAlertPreview = { alert -> iosDebugPendingAlarmSlot.value = alert },
                ),
            )
        }
    } else {
        DebugToolsRegistry.reset()
    }
    return ComposeUIViewController(
        configure = {
            enforceStrictPlistSanityCheck = false
        },
    ) {
        var cameraSettingsStatus by remember {
            mutableStateOf(readIosCameraPermissionStatus())
        }
        val cameraGranted = cameraSettingsStatus == CameraPermissionStatus.Granted
        var notificationStatus by remember {
            mutableStateOf<NotificationPermissionStatus>(NotificationPermissionStatus.NotDetermined)
        }
        var notificationStatusResolved by remember { mutableStateOf(false) }
        var notificationPermissionResultSeq by remember { mutableIntStateOf(0) }
        var cameraPermissionResultSeq by remember { mutableIntStateOf(0) }
        var isRequestingNotificationPermission by remember { mutableStateOf(false) }
        var isRequestingCameraPermission by remember { mutableStateOf(false) }

        val refreshPermissions: () -> Unit = remember {
            {
                cameraSettingsStatus = readIosCameraPermissionStatus()
                UNUserNotificationCenter.currentNotificationCenter()
                    .getNotificationSettingsWithCompletionHandler { settings ->
                        val mapped = mapIosNotificationStatus(settings?.authorizationStatus)
                        dispatch_async(dispatch_get_main_queue()) {
                            notificationStatus = mapped
                            notificationStatusResolved = true
                        }
                    }
            }
        }

        LaunchedEffect(Unit) {
            refreshPermissions()
        }

        DisposableEffect(Unit) {
            val observer = NSNotificationCenter.defaultCenter.addObserverForName(
                name = UIApplicationDidBecomeActiveNotification,
                `object` = null,
                queue = NSOperationQueue.mainQueue,
            ) { _ ->
                refreshPermissions()
            }
            onDispose {
                NSNotificationCenter.defaultCenter.removeObserver(observer)
            }
        }

        val appVersionName = remember {
            (NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String)
                ?.takeIf { it.isNotBlank() }
                ?: DEFAULT_APP_VERSION_NAME
        }
        val delegate = iosNotificationDelegate
        val delegatePendingAlarm = delegate?.pendingAlarmSlot?.collectAsState()?.value
        val debugPendingAlarm = if (isDebugBuild) iosDebugPendingAlarmSlot.collectAsState().value else null
        val pendingAlarmSlot = debugPendingAlarm ?: delegatePendingAlarm

        PillLightApp(
            appComponent = sharedAppComponent,
            initialCameraGranted = cameraGranted,
            cameraSettingsStatus = cameraSettingsStatus,
            notificationPermissionStatus = notificationStatus,
            isNotificationPermissionResolved = notificationStatusResolved,
            batteryOptimizationStatus = BatteryOptimizationStatus.NotApplicable,
            supportsSystemRingtonePicker = false,
            supportsFullScreenAlarm = false,
            supportsSilentModeBypass = false,
            supportsVibrateToggle = false,
            supportsLockScreenDrugPrivacyToggle = false,
            pendingAlarmSlot = pendingAlarmSlot,
            onConsumePendingAlarmSlot = {
                if (debugPendingAlarm != null) {
                    iosDebugPendingAlarmSlot.value = null
                } else {
                    delegate?.consumePendingAlarmSlot()
                }
            },
            appVersionName = appVersionName,
            isDebugBuild = isDebugBuild,
            notificationPermissionResultSeq = notificationPermissionResultSeq,
            cameraPermissionResultSeq = cameraPermissionResultSeq,
            onRequestNotificationPermission = {
                if (isRequestingNotificationPermission) return@PillLightApp
                isRequestingNotificationPermission = true
                val center = UNUserNotificationCenter.currentNotificationCenter()
                center.getNotificationSettingsWithCompletionHandler { settings ->
                    val latestStatus = mapIosNotificationStatus(settings?.authorizationStatus)
                    val publishResult: (NotificationPermissionStatus) -> Unit = { resolved ->
                        dispatch_async(dispatch_get_main_queue()) {
                            isRequestingNotificationPermission = false
                            notificationStatus = resolved
                            notificationStatusResolved = true
                            notificationPermissionResultSeq += 1
                        }
                    }
                    if (latestStatus != NotificationPermissionStatus.NotDetermined) {
                        publishResult(latestStatus)
                    } else {
                        val options = UNAuthorizationOptionAlert or UNAuthorizationOptionSound or UNAuthorizationOptionBadge
                        center.requestAuthorizationWithOptions(options) { notifOk, _ ->
                            center.getNotificationSettingsWithCompletionHandler { updatedSettings ->
                                val updatedStatus = updatedSettings?.authorizationStatus
                                val mapped = if (updatedStatus != null) {
                                    mapIosNotificationStatus(updatedStatus)
                                } else if (notifOk) {
                                    NotificationPermissionStatus.Granted
                                } else {
                                    NotificationPermissionStatus.Denied
                                }
                                publishResult(mapped)
                            }
                        }
                    }
                }
            },
            onRequestCameraPermission = {
                if (isRequestingCameraPermission) return@PillLightApp
                val latestStatus = readIosCameraPermissionStatus()
                if (latestStatus == CameraPermissionStatus.Denied || latestStatus == CameraPermissionStatus.Granted) {
                    cameraSettingsStatus = latestStatus
                    cameraPermissionResultSeq += 1
                    return@PillLightApp
                }
                isRequestingCameraPermission = true
                AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { camOk ->
                    dispatch_async(dispatch_get_main_queue()) {
                        isRequestingCameraPermission = false
                        cameraSettingsStatus = if (camOk) {
                            CameraPermissionStatus.Granted
                        } else {
                            readIosCameraPermissionStatus()
                        }
                        cameraPermissionResultSeq += 1
                    }
                }
            },
            onOpenSystemSettings = { destination ->
                val urlString = if (destination == SystemSettingsDestination.NOTIFICATION_SETTINGS) {
                    UIApplicationOpenNotificationSettingsURLString
                } else {
                    UIApplicationOpenSettingsURLString
                }
                val url = NSURL.URLWithString(urlString)
                    ?: NSURL.URLWithString(UIApplicationOpenSettingsURLString)
                    ?: return@PillLightApp
                UIApplication.sharedApplication.openURL(
                    url = url,
                    options = emptyMap<Any?, Any?>(),
                    completionHandler = null,
                )
            },
            onOpenExternalUrl = { rawUrl ->
                val trimmed = rawUrl.trim()
                if (!isSafeExternalWebUrl(trimmed)) return@PillLightApp
                val url = NSURL.URLWithString(trimmed) ?: return@PillLightApp
                val scheme = url.scheme?.lowercase()
                if (scheme != "https" || url.host.isNullOrBlank()) {
                    return@PillLightApp
                }
                UIApplication.sharedApplication.openURL(
                    url = url,
                    options = emptyMap<Any?, Any?>(),
                    completionHandler = null,
                )
            },
            onThemeModeChanged = onThemeModeChanged,
            onDarkSystemBarsChanged = onDarkSystemBarsChanged,
            enableIosInteractiveSwipeBack = true,
        )
    }
}

private fun readIosCameraPermissionStatus(): CameraPermissionStatus =
    when (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)) {
        AVAuthorizationStatusAuthorized -> CameraPermissionStatus.Granted
        AVAuthorizationStatusNotDetermined -> CameraPermissionStatus.NotDetermined
        AVAuthorizationStatusDenied,
        AVAuthorizationStatusRestricted,
        -> CameraPermissionStatus.Denied
        else -> CameraPermissionStatus.Denied
    }

private fun mapIosNotificationStatus(rawStatus: Long?): NotificationPermissionStatus =
    when (rawStatus) {
        UNAuthorizationStatusAuthorized,
        UNAuthorizationStatusProvisional,
        UNAuthorizationStatusEphemeral,
        -> NotificationPermissionStatus.Granted
        UNAuthorizationStatusNotDetermined -> NotificationPermissionStatus.NotDetermined
        UNAuthorizationStatusDenied -> NotificationPermissionStatus.Denied
        else -> NotificationPermissionStatus.Denied
    }
