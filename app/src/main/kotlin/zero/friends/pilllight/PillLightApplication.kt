package zero.friends.pilllight

import android.app.Application
import timber.log.Timber
import zero.friends.pilllight.ads.AndroidBannerAdSlotProvider
import zero.friends.pilllight.ads.MobileAdsSdkInitializer
import zero.friends.pilllight.analytics.AndroidAnalyticsTracker
import zero.friends.pilllight.camera.AndroidCameraPreviewProvider
import zero.friends.pilllight.data.source.initDatabaseContext
import zero.friends.pilllight.di.AndroidAppComponent
import zero.friends.pilllight.di.create
import zero.friends.pilllight.shared.bridge.AnalyticsRegistry
import zero.friends.pilllight.shared.bridge.BannerAdSlotRegistry
import zero.friends.pilllight.shared.bridge.CameraPreviewRegistry
import zero.friends.pilllight.shared.di.AppComponent
import zero.friends.pilllight.shared.di.createAppComponent

class PillLightApplication : Application() {

    lateinit var appComponent: AppComponent
        private set

    lateinit var androidAppComponent: AndroidAppComponent
        private set

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }

        initDatabaseContext(this)
        appComponent = createAppComponent()
        androidAppComponent = AndroidAppComponent::class.create(appComponent.dataComponent, this)

        AnalyticsRegistry.install(AndroidAnalyticsTracker(this))
        BannerAdSlotRegistry.install(AndroidBannerAdSlotProvider())
        CameraPreviewRegistry.install(AndroidCameraPreviewProvider())
        MobileAdsSdkInitializer.ensureInitialized(this)
    }
}
