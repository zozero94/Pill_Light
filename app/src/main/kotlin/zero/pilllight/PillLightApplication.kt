package zero.pilllight

import android.app.Application
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber
import zero.pilllight.ads.AndroidBannerAdSlotProvider
import zero.pilllight.ads.MobileAdsSdkInitializer
import zero.pilllight.alarm.AlarmChannelInitializer
import zero.pilllight.alarm.AndroidAlarmScheduler
import zero.pilllight.alarm.AndroidAlarmSoundPlayer
import zero.pilllight.analytics.AndroidAnalyticsTracker
import zero.pilllight.camera.AndroidCameraPreviewProvider
import zero.pilllight.core.model.EpochMinute
import zero.pilllight.data.source.initDatabaseContext
import zero.pilllight.debug.AndroidDebugToolsController
import zero.pilllight.di.AndroidAppComponent
import zero.pilllight.di.create
import zero.pilllight.shared.bridge.AlarmSchedulerRegistry
import zero.pilllight.shared.bridge.AlarmSoundPreviewRegistry
import zero.pilllight.shared.bridge.AnalyticsRegistry
import zero.pilllight.shared.bridge.BannerAdSlotRegistry
import zero.pilllight.shared.bridge.CameraPreviewRegistry
import zero.pilllight.shared.bridge.DebugToolsRegistry
import zero.pilllight.shared.di.AppComponent
import zero.pilllight.shared.di.createAppComponent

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
