package zero.friends.pilllight

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import zero.friends.pilllight.alarm.AlarmPermissionCompat
import zero.friends.pilllight.alarm.AlarmUriValidator
import zero.friends.pilllight.core.model.BatteryOptimizationStatus
import zero.friends.pilllight.core.model.CameraPermissionStatus
import zero.friends.pilllight.core.model.ExactAlarmPermissionStatus
import zero.friends.pilllight.core.model.FullScreenIntentPermissionStatus
import zero.friends.pilllight.core.model.SystemSettingsDestination
import zero.friends.pilllight.core.model.isSafeExternalWebUrl
import zero.friends.pilllight.shared.PillLightApp

class MainActivity : ComponentActivity() {
    private var cameraGrantedState by mutableStateOf(false)
    private var notificationGrantedState by mutableStateOf(false)
    private var batteryOptimizationState by mutableStateOf<BatteryOptimizationStatus>(
        BatteryOptimizationStatus.Restricted,
    )
    private var exactAlarmState by mutableStateOf<ExactAlarmPermissionStatus>(
        ExactAlarmPermissionStatus.NotApplicable,
    )
    private var fullScreenIntentState by mutableStateOf<FullScreenIntentPermissionStatus>(
        FullScreenIntentPermissionStatus.NotApplicable,
    )
    private var notificationPermissionResultSeq by mutableIntStateOf(0)
    private var cameraPermissionResultSeq by mutableIntStateOf(0)
    private var isRequestingNotificationPermission: Boolean = false
    private var isRequestingCameraPermission: Boolean = false
    private var pendingRingtoneCallback: ((String, String) -> Unit)? = null

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!isTaskRoot &&
            intent?.action == Intent.ACTION_MAIN &&
            intent?.hasCategory(Intent.CATEGORY_LAUNCHER) == true
        ) {
            finish()
            return
        }

        val initialDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val initialBarStyle = if (initialDark) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(
            statusBarStyle = initialBarStyle,
            navigationBarStyle = initialBarStyle,
        )
        refreshPermissionStates()

        setContent {
            val notificationPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) { granted ->
                isRequestingNotificationPermission = false
                notificationGrantedState = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    granted && NotificationManagerCompat.from(this).areNotificationsEnabled()
                } else {
                    NotificationManagerCompat.from(this).areNotificationsEnabled()
                }
                notificationPermissionResultSeq += 1
            }
            val cameraPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) { granted ->
                isRequestingCameraPermission = false
                cameraGrantedState = granted || hasCameraPermission()
                cameraPermissionResultSeq += 1
            }
            val ringtonePickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult(),
            ) { result ->
                val callback = pendingRingtoneCallback
                pendingRingtoneCallback = null
                if (result.resultCode == RESULT_OK && callback != null) {
                    val data = result.data
                    val pickedUri = if (data != null) {
                        IntentCompat.getParcelableExtra(
                            data,
                            RingtoneManager.EXTRA_RINGTONE_PICKED_URI,
                            Uri::class.java,
                        )
                    } else {
                        null
                    }
                    if (pickedUri != null && AlarmUriValidator.isAllowedRingtoneUri(this@MainActivity.packageName, pickedUri)) {
                        val title = runCatching {
                            RingtoneManager.getRingtone(this@MainActivity, pickedUri)
                                ?.getTitle(this@MainActivity)
                                .orEmpty()
                        }.getOrDefault("")
                        callback(pickedUri.toString(), title.ifBlank { "선택한 사운드" })
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .semantics { testTagsAsResourceId = true },
            ) {
                PillLightApp(
                    appComponent = (application as PillLightApplication).appComponent,
                    initialCameraGranted = cameraGrantedState,
                    cameraSettingsStatus = CameraPermissionStatus.NotApplicable,
                    initialNotificationGranted = notificationGrantedState,
                    batteryOptimizationStatus = batteryOptimizationState,
                    exactAlarmStatus = exactAlarmState,
                    fullScreenIntentStatus = fullScreenIntentState,
                    supportsSystemRingtonePicker = true,
                    appVersionName = BuildConfig.VERSION_NAME,
                    isDebugBuild = BuildConfig.DEBUG,
                    notificationPermissionResultSeq = notificationPermissionResultSeq,
                    cameraPermissionResultSeq = cameraPermissionResultSeq,
                    onRequestNotificationPermission = {
                        if (isRequestingNotificationPermission) return@PillLightApp
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            isRequestingNotificationPermission = true
                            runCatching {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }.onFailure {
                                isRequestingNotificationPermission = false
                            }
                        } else {
                            notificationGrantedState = NotificationManagerCompat.from(this@MainActivity).areNotificationsEnabled()
                            notificationPermissionResultSeq += 1
                        }
                    },
                    onRequestCameraPermission = {
                        if (isRequestingCameraPermission) return@PillLightApp
                        isRequestingCameraPermission = true
                        runCatching {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }.onFailure {
                            isRequestingCameraPermission = false
                        }
                    },
                    onOpenSystemSettings = { destination ->
                        openSystemSettings(destination)
                    },
                    onLaunchDeviceRingtonePicker = { currentUri, onPicked ->
                        pendingRingtoneCallback = onPicked
                        val pickerIntent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "복약 알람음 선택")
                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                            putExtra(
                                RingtoneManager.EXTRA_RINGTONE_TYPE,
                                RingtoneManager.TYPE_ALARM or RingtoneManager.TYPE_NOTIFICATION,
                            )
                            val existingUri = if (currentUri != null) {
                                runCatching { Uri.parse(currentUri) }.getOrNull()
                            } else {
                                null
                            }
                            if (existingUri != null) {
                                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existingUri)
                            }
                        }
                        runCatching {
                            ringtonePickerLauncher.launch(pickerIntent)
                        }.onFailure {
                            pendingRingtoneCallback = null
                        }
                    },
                    onOpenExternalUrl = { rawUrl ->
                        val trimmed = rawUrl.trim()
                        if (!isSafeExternalWebUrl(trimmed)) return@PillLightApp
                        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return@PillLightApp
                        val scheme = uri.scheme?.lowercase()
                        if (scheme !in setOf("https", "http") || uri.host.isNullOrBlank()) {
                            return@PillLightApp
                        }
                        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                            addCategory(Intent.CATEGORY_BROWSABLE)
                        }
                        runCatching { startActivity(intent) }
                    },
                    backHandler = { enabled, onBack ->
                        BackHandler(enabled = enabled, onBack = onBack)
                    },
                    onDarkSystemBarsChanged = { darkBackground ->
                        val barStyle = if (darkBackground) {
                            SystemBarStyle.dark(Color.TRANSPARENT)
                        } else {
                            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                        }
                        enableEdgeToEdge(
                            statusBarStyle = barStyle,
                            navigationBarStyle = barStyle,
                        )
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStates()
    }

    private fun openSystemSettings(destination: SystemSettingsDestination) {
        val fallbackIntent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val targetIntent = when (destination) {
            SystemSettingsDestination.NOTIFICATION_SETTINGS ->
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            SystemSettingsDestination.APP_DETAILS_SETTINGS -> fallbackIntent
            SystemSettingsDestination.EXACT_ALARM_SETTINGS -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.fromParts("package", packageName, null),
                    ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                } else {
                    fallbackIntent
                }
            }
            SystemSettingsDestination.FULL_SCREEN_INTENT_SETTINGS -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    Intent(
                        Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                        Uri.fromParts("package", packageName, null),
                    ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                } else {
                    fallbackIntent
                }
            }
        }
        try {
            startActivity(targetIntent)
        } catch (_: ActivityNotFoundException) {
            runCatching { startActivity(fallbackIntent) }
        }
    }

    private fun refreshPermissionStates() {
        cameraGrantedState = hasCameraPermission()
        notificationGrantedState = hasNotificationPermission()
        batteryOptimizationState = readBatteryOptimizationStatus()
        exactAlarmState = AlarmPermissionCompat.exactAlarmStatus(this)
        fullScreenIntentState = AlarmPermissionCompat.fullScreenIntentStatus(this)
    }

    private fun readBatteryOptimizationStatus(): BatteryOptimizationStatus {
        val powerManager = getSystemService(POWER_SERVICE) as? PowerManager
        return if (powerManager?.isIgnoringBatteryOptimizations(packageName) == true) {
            BatteryOptimizationStatus.Unrestricted
        } else {
            BatteryOptimizationStatus.Restricted
        }
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun hasNotificationPermission(): Boolean {
        val notificationsEnabled = NotificationManagerCompat.from(this).areNotificationsEnabled()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED && notificationsEnabled
        } else {
            notificationsEnabled
        }
    }
}
