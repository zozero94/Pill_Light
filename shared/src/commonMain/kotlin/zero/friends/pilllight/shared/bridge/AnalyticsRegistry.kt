package zero.friends.pilllight.shared.bridge

import kotlin.concurrent.Volatile

interface AnalyticsTracker {
    fun logScreenView(screenName: String, screenClass: String = screenName)
    fun logScreenDwell(screenName: String, durationSeconds: Long)
    fun logEvent(name: String, params: Map<String, Any> = emptyMap())
    fun logBreadcrumb(message: String)
    fun setCustomKey(key: String, value: String)
    fun recordNonFatal(tag: String, message: String, throwable: Throwable? = null)
}

object NoOpAnalyticsTracker : AnalyticsTracker {
    override fun logScreenView(screenName: String, screenClass: String) = Unit
    override fun logScreenDwell(screenName: String, durationSeconds: Long) = Unit
    override fun logEvent(name: String, params: Map<String, Any>) = Unit
    override fun logBreadcrumb(message: String) = Unit
    override fun setCustomKey(key: String, value: String) = Unit
    override fun recordNonFatal(tag: String, message: String, throwable: Throwable?) = Unit
}

object AnalyticsSanitizer {
    private const val MAX_IDENTIFIER_LENGTH = 40
    private const val MAX_STRING_VALUE_LENGTH = 100
    private const val DEFAULT_MAX_MESSAGE_LENGTH = 200
    private const val FALLBACK_IDENTIFIER = "ev_unknown"

    /** Sensitive health/PII tokens blocked anywhere in parameter key names. */
    private val blockedKeyTokens = setOf(
        "drug_name",
        "medicine",
        "medication",
        "prescription",
        "ingredient",
        "ocr",
        "patient",
        "hospital",
        "pharmacy",
        "image_bytes",
        "photo",
        "phone",
        "email",
        "birth",
        "user_name",
    )

    private val emailRegex = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val phoneRegex = Regex("\\b01[0-9][- ]?\\d{3,4}[- ]?\\d{4}\\b")

    fun sanitizeName(raw: String): String {
        val cleaned = buildString(raw.length) {
            var lastWasUnderscore = false
            for (ch in raw.trim().lowercase()) {
                val isValid = ch in 'a'..'z' || ch in '0'..'9' || ch == '_'
                if (isValid && ch != '_') {
                    append(ch)
                    lastWasUnderscore = false
                } else if (!lastWasUnderscore && isNotEmpty()) {
                    append('_')
                    lastWasUnderscore = true
                }
            }
        }.trim('_')

        if (cleaned.isEmpty()) return FALLBACK_IDENTIFIER
        val prefixed = if (cleaned.first() !in 'a'..'z') "ev_$cleaned" else cleaned
        return prefixed.take(MAX_IDENTIFIER_LENGTH)
    }

    fun isBlockedKey(sanitizedKey: String): Boolean =
        blockedKeyTokens.any { token -> sanitizedKey.contains(token) }

    fun sanitizeMessage(raw: String, maxLength: Int = DEFAULT_MAX_MESSAGE_LENGTH): String {
        val masked = raw
            .replace(emailRegex, "[email]")
            .replace(phoneRegex, "[phone]")
            .replace('\n', ' ')
            .replace('\r', ' ')
            .trim()
        return masked.take(maxLength.coerceAtLeast(1))
    }

    fun sanitizeParams(params: Map<String, Any>): Map<String, Any> {
        if (params.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, Any>(params.size)
        for ((rawKey, value) in params) {
            val key = sanitizeName(rawKey)
            if (isBlockedKey(key)) continue
            val safeValue: Any = when (value) {
                is String -> sanitizeMessage(value, MAX_STRING_VALUE_LENGTH)
                is Boolean -> if (value) 1L else 0L
                is Int -> value.toLong()
                is Long -> value
                is Double -> if (value.isFinite()) value else continue
                is Float -> if (value.isFinite()) value.toDouble() else continue
                else -> sanitizeMessage(value.toString(), MAX_STRING_VALUE_LENGTH)
            }
            result[key] = safeValue
        }
        return result
    }
}

object AnalyticsRegistry {
    @Volatile
    private var delegate: AnalyticsTracker = NoOpAnalyticsTracker

    fun install(tracker: AnalyticsTracker) {
        delegate = tracker
    }

    fun reset() {
        delegate = NoOpAnalyticsTracker
    }

    fun current(): AnalyticsTracker = delegate
}
