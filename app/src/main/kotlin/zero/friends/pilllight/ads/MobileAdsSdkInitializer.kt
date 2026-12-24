package zero.friends.pilllight.ads

import android.content.Context
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.initialization.InitializationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import zero.friends.pilllight.BuildConfig

object MobileAdsSdkInitializer {
    private enum class InitAction {
        READY,
        ALREADY_INITIALIZING,
        START_INITIALIZATION,
    }

    private val _isInitialized = MutableStateFlow(false)
    val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    private val lock = Any()
    private var isInitializing = false
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Timber.e(throwable, "MobileAdsSdkInitializer coroutine failed")
    }
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)

    fun ensureInitialized(context: Context) {
        val action = synchronized(lock) {
            if (_isInitialized.value || runCatching { MobileAds.isInitialized }.getOrDefault(false)) {
                _isInitialized.value = true
                isInitializing = false
                InitAction.READY
            } else if (isInitializing) {
                InitAction.ALREADY_INITIALIZING
            } else {
                isInitializing = true
                InitAction.START_INITIALIZATION
            }
        }
        if (action != InitAction.START_INITIALIZATION) return

        val appContext = context.applicationContext ?: context
        backgroundScope.launch {
            try {
                val config = InitializationConfig.Builder(BuildConfig.ADMOB_APP_ID).build()
                MobileAds.initialize(appContext, config) { status ->
                    Timber.d("MobileAds initialized: %s", status)
                    synchronized(lock) {
                        _isInitialized.value = true
                        isInitializing = false
                    }
                }
            } catch (ce: CancellationException) {
                synchronized(lock) { isInitializing = false }
                throw ce
            } catch (error: Throwable) {
                synchronized(lock) { isInitializing = false }
                Timber.e(error, "MobileAds.initialize failed")
            }
        }
    }
}
