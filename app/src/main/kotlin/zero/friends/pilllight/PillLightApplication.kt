package zero.friends.pilllight

import android.app.Application
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber
import zero.friends.pilllight.ads.AndroidBannerAdSlotProvider
import zero.friends.pilllight.ads.MobileAdsSdkInitializer
import zero.friends.pilllight.alarm.AlarmChannelInitializer
import zero.friends.pilllight.alarm.AndroidAlarmScheduler
import zero.friends.pilllight.alarm.AndroidAlarmSoundPlayer
import zero.friends.pilllight.analytics.AndroidAnalyticsTracker
import zero.friends.pilllight.camera.AndroidCameraPreviewProvider
import zero.friends.pilllight.core.model.EpochMinute
import zero.friends.pilllight.data.source.initDatabaseContext
import zero.friends.pilllight.debug.AndroidDebugToolsController
import zero.friends.pilllight.di.AndroidAppComponent
import zero.friends.pilllight.di.create
import zero.friends.pilllight.shared.bridge.AlarmSchedulerRegistry
import zero.friends.pilllight.shared.bridge.AlarmSoundPreviewRegistry
import zero.friends.pilllight.shared.bridge.AnalyticsRegistry
import zero.friends.pilllight.shared.bridge.BannerAdSlotRegistry
import zero.friends.pilllight.shared.bridge.CameraPreviewRegistry
import zero.friends.pilllight.shared.bridge.DebugToolsRegistry
import zero.friends.pilllight.shared.di.AppComponent
import zero.friends.pilllight.shared.di.createAppComponent

class PillLightApplication : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var appComponent: AppComponent
        private set

    lateinit var androidAppComponent: AndroidAppComponent
        private set

    lateinit var androidAlarmScheduler: AndroidAlarmScheduler
        private set

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        } else {
            Timber.plant(CrashlyticsNonFatalTree())
        }

        initDatabaseContext(this)
        AlarmChannelInitializer.ensureChannels(this)
        appComponent = createAppComponent()
        androidAppComponent = AndroidAppComponent::class.create(appComponent.dataComponent, this)

        androidAlarmScheduler = AndroidAlarmScheduler(
            context = this,
            medicationRepository = appComponent.dataComponent.medicationRepository,
        )
        AlarmSchedulerRegistry.install(androidAlarmScheduler)
        AlarmSoundPreviewRegistry.install(AndroidAlarmSoundPlayer(this))
        AnalyticsRegistry.install(AndroidAnalyticsTracker(this))
        BannerAdSlotRegistry.install(AndroidBannerAdSlotProvider())
        CameraPreviewRegistry.install(AndroidCameraPreviewProvider())
        if (BuildConfig.DEBUG) {
            DebugToolsRegistry.install(
                AndroidDebugToolsController(
                    context = this,
                    androidAlarmScheduler = androidAlarmScheduler,
                    loadAlarmTriggerPayloadUseCase = appComponent.loadAlarmTriggerPayloadUseCase,
                ),
            )
        }
        MobileAdsSdkInitializer.ensureInitialized(this)

        appScope.launch {
            val nextMinute = EpochMinute((System.currentTimeMillis() / 60_000L) + 1L)
            runCatching { appComponent.resyncUpcomingAlarmsUseCase(nextMinute) }
        }
    }

    private class CrashlyticsNonFatalTree : Timber.Tree() {
        override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
            if (priority >= Log.WARN && t != null) {
                AnalyticsRegistry.current().recordNonFatal(
                    tag = tag ?: "timber_non_fatal",
                    message = t::class.simpleName ?: "Throwable",
                    throwable = t,
                )
            }
        }
    }
}
