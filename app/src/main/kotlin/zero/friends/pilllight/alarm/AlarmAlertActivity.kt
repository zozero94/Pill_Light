package zero.friends.pilllight.alarm

import android.app.KeyguardManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import zero.friends.pilllight.BuildConfig
import zero.friends.pilllight.PillLightApplication
import zero.friends.pilllight.core.designsystem.YakTheme
import zero.friends.pilllight.core.model.AlarmAlertLaunch
import zero.friends.pilllight.core.model.AppThemeMode
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.feature.alarmalert.AlarmAlertEffect
import zero.friends.pilllight.feature.alarmalert.AlarmAlertIntent
import zero.friends.pilllight.feature.alarmalert.AlarmAlertScreen
import zero.friends.pilllight.feature.alarmalert.AlarmAlertViewModel

class AlarmAlertActivity : ComponentActivity() {
    private var launchState by mutableStateOf<AlarmAlertLaunch?>(null)

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // minSdk is 29, so setShowWhenLocked/setTurnScreenOn are available without API < 27 fallback.
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        if (!applyAlertIntent(intent)) {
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

        val appComponent = (application as PillLightApplication).appComponent

        setContent {
            val launch = launchState ?: return@setContent
            val themeMode by remember(appComponent) {
                appComponent.observeThemeMode()
            }.collectAsState(initial = AppThemeMode.SYSTEM)
            val isDark = when (themeMode) {
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }
            val activeNotifId by AlarmRingingService.activeNotificationIdFlow.collectAsState()
            val expectedNotifId = AlarmConstants.notificationId(launch.scheduledAt)

            LaunchedEffect(isDark) {
                val barStyle = if (isDark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle,
                )
            }

            // Release FLAG_KEEP_SCREEN_ON immediately once ringing stops, or after safety timeout if opened silently.
            var sawRinging by remember(launch.scheduledAt) { mutableStateOf(false) }
            LaunchedEffect(launch.scheduledAt, activeNotifId) {
                if (activeNotifId == expectedNotifId) {
                    sawRinging = true
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else if (sawRinging) {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    delay(AlarmConstants.RINGING_TIMEOUT_MS + 5_000L)
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            val vm: AlarmAlertViewModel = viewModel(key = SINGLE_ALARM_VM_KEY) {
                appComponent.alarmAlertViewModelFactory(launch)
            }
            LaunchedEffect(launch) {
                vm.rebind(launch)
            }
            val state by vm.state.collectAsState()

            BackHandler(enabled = !state.isBusy) {
                vm.onIntent(AlarmAlertIntent.ClickDismiss)
            }

            LaunchedEffect(vm) {
                vm.effect.collect { eff ->
                    when (eff) {
                        AlarmAlertEffect.StopRinging -> {
                            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                            AlarmRingingService.stopIfMatching(
                                this@AlarmAlertActivity,
                                AlarmConstants.notificationId(vm.state.value.scheduledAt),
                            )
                        }
                        AlarmAlertEffect.RequestUnlockToRevealDrugs -> {
                            requestUnlockToReveal { vm.onIntent(AlarmAlertIntent.OnDeviceUnlockedForReveal) }
                        }
                        AlarmAlertEffect.CloseScreen -> {
                            finish()
                        }
                    }
                }
            }

            YakTheme(darkTheme = isDark) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .semantics { testTagsAsResourceId = true },
                ) {
                    AlarmAlertScreen(
                        state = state,
                        onIntent = vm::onIntent,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!applyAlertIntent(intent)) {
            finish()
        }
    }

    private fun applyAlertIntent(intent: Intent?): Boolean {
        val scheduledValue = intent?.getLongExtra(AlarmConstants.EXTRA_SCHEDULED_MINUTE, Long.MIN_VALUE)
            ?: Long.MIN_VALUE
        if (scheduledValue == Long.MIN_VALUE) return false
        val isSnooze = intent?.getBooleanExtra(AlarmConstants.EXTRA_IS_SNOOZE, false) == true
        val keyguardManager = ContextCompat.getSystemService(this, KeyguardManager::class.java)
        val forceLocked = BuildConfig.DEBUG &&
            intent?.getBooleanExtra(AlarmConstants.EXTRA_DEBUG_FORCE_LOCKED, false) == true
        val isLocked = keyguardManager?.isKeyguardLocked == true || forceLocked
        launchState = AlarmAlertLaunch(
            scheduledAt = EpochMinute(scheduledValue),
            isSnoozeTrigger = isSnooze,
            isLockedDevice = isLocked,
        )
        return true
    }

    private fun requestUnlockToReveal(onUnlocked: () -> Unit) {
        val keyguardManager = ContextCompat.getSystemService(this, KeyguardManager::class.java)
        if (keyguardManager == null || !keyguardManager.isKeyguardLocked) {
            onUnlocked()
            return
        }
        keyguardManager.requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    runOnUiThread(onUnlocked)
                }
            },
        )
    }

    companion object {
        private const val SINGLE_ALARM_VM_KEY = "alarm_alert_active"
    }
}
