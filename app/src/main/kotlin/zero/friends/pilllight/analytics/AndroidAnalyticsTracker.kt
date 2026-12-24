package zero.friends.pilllight.analytics

import android.content.Context
import android.os.Bundle
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics
import timber.log.Timber
import zero.friends.pilllight.BuildConfig
import zero.friends.pilllight.shared.bridge.AnalyticsSanitizer
import zero.friends.pilllight.shared.bridge.AnalyticsTracker

class AndroidAnalyticsTracker(context: Context) : AnalyticsTracker {

    private val appContext = context.applicationContext
    private val isFirebaseInitialized = FirebaseApp.getApps(appContext).isNotEmpty()

    private val analytics: FirebaseAnalytics? = if (isFirebaseInitialized) {
        runCatching { FirebaseAnalytics.getInstance(appContext) }
            .onFailure { t -> Timber.w(t, "FirebaseAnalytics unavailable") }
            .getOrNull()
    } else {
        null
    }

    private val crashlytics: FirebaseCrashlytics? = if (isFirebaseInitialized) {
        runCatching {
            FirebaseCrashlytics.getInstance().apply {
                // Keep production Crashlytics free of local debug crashes/noise
                isCrashlyticsCollectionEnabled = !BuildConfig.DEBUG
            }
        }.onFailure { t ->
            Timber.w(t, "FirebaseCrashlytics unavailable")
        }.getOrNull()
    } else {
        null
    }

    override fun logScreenView(screenName: String, screenClass: String) {
        if (analytics == null && crashlytics == null && !BuildConfig.DEBUG) return
        val safeName = AnalyticsSanitizer.sanitizeName(screenName)
        val safeClass = AnalyticsSanitizer.sanitizeName(screenClass)
        analytics?.logEvent(
            FirebaseAnalytics.Event.SCREEN_VIEW,
            Bundle().apply {
                putString(FirebaseAnalytics.Param.SCREEN_NAME, safeName)
                putString(FirebaseAnalytics.Param.SCREEN_CLASS, safeClass)
            },
        )
        crashlytics?.setCustomKey("last_screen", safeName)
        if (BuildConfig.DEBUG) {
            Timber.tag(TAG).d("screen_view: %s", safeName)
        }
    }

    override fun logScreenDwell(screenName: String, durationSeconds: Long) {
        if (durationSeconds <= 0L) return
        logEvent(
            name = "screen_dwell",
            params = mapOf(
                "screen_name" to AnalyticsSanitizer.sanitizeName(screenName),
                "duration_sec" to durationSeconds,
            ),
        )
    }

    override fun logEvent(name: String, params: Map<String, Any>) {
        if (analytics == null && !BuildConfig.DEBUG) return
        val safeName = AnalyticsSanitizer.sanitizeName(name)
        val safeParams = AnalyticsSanitizer.sanitizeParams(params)
        val bundle = if (safeParams.isEmpty()) {
            null
        } else {
            Bundle().apply {
                safeParams.forEach { (key, value) ->
                    when (value) {
                        is Long -> putLong(key, value)
                        is Double -> putDouble(key, value)
                        is String -> putString(key, value)
                        else -> putString(key, value.toString())
                    }
                }
            }
        }
        analytics?.logEvent(safeName, bundle)
        if (BuildConfig.DEBUG) {
            Timber.tag(TAG).d("event: %s params=%s", safeName, safeParams)
        }
    }

    override fun logBreadcrumb(message: String) {
        if (crashlytics == null && !BuildConfig.DEBUG) return
        val safeMsg = AnalyticsSanitizer.sanitizeMessage(message, MAX_LOG_MESSAGE_LENGTH)
        crashlytics?.log(safeMsg)
        if (BuildConfig.DEBUG) {
            Timber.tag(TAG).d("breadcrumb: %s", safeMsg)
        }
    }

    override fun setCustomKey(key: String, value: String) {
        if (crashlytics == null && !BuildConfig.DEBUG) return
        val safeKey = AnalyticsSanitizer.sanitizeName(key)
        if (AnalyticsSanitizer.isBlockedKey(safeKey)) return
        val safeValue = AnalyticsSanitizer.sanitizeMessage(value, MAX_CUSTOM_KEY_VALUE_LENGTH)
        crashlytics?.setCustomKey(safeKey, safeValue)
        if (BuildConfig.DEBUG) {
            Timber.tag(TAG).d("custom_key: %s=%s", safeKey, safeValue)
        }
    }

    override fun recordNonFatal(tag: String, message: String, throwable: Throwable?) {
        if (crashlytics == null && !BuildConfig.DEBUG) return
        val safeTag = AnalyticsSanitizer.sanitizeName(tag)
        val safeMsg = AnalyticsSanitizer.sanitizeMessage(message, MAX_LOG_MESSAGE_LENGTH)
        val exceptionType = throwable?.let { it::class.simpleName } ?: "NonFatal"
        val sanitizedLog = "[$safeTag][$exceptionType] $safeMsg"
        crashlytics?.log(sanitizedLog)
        val groupedException = PillLightNonFatalException(sanitizedLog).apply {
            val topFrame = StackTraceElement(
                "zero.friends.pilllight.nonfatal.$safeTag",
                exceptionType,
                "$safeTag.kt",
                1,
            )
            val originalFrames = throwable?.stackTrace?.take(12)?.toTypedArray().orEmpty()
            stackTrace = arrayOf(topFrame, *originalFrames)
        }
        crashlytics?.recordException(groupedException)
        if (BuildConfig.DEBUG) {
            Timber.tag(TAG).w("non_fatal: %s", sanitizedLog)
        }
    }

    private class PillLightNonFatalException(message: String) : RuntimeException(message)

    private companion object {
        const val TAG = "PillLightAnalytics"
        const val MAX_LOG_MESSAGE_LENGTH = 200
        const val MAX_CUSTOM_KEY_VALUE_LENGTH = 100
    }
}
