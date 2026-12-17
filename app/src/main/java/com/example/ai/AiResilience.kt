package com.example.ai

import android.util.Log
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.pow

private const val RESILIENCE_TAG = "HiradiaAiResilience"

private val GEMINI_KEY_REGEX = Regex("AIza[0-9A-Za-z_\\-]{8,}")
private val KEY_PARAM_REGEX = Regex("(?i)(api[_-]?key|x-goog-api-key|key)\\s*[:=]\\s*['\"]?[A-Za-z0-9_\\-]{10,}['\"]?")
private val STACK_TRACE_REGEX = Regex("(?s)\\s+(at\\s+[\\w.$]+\\(|Caused by:|Suppressed:).*$")

/**
 * Strips raw API keys, header/query secrets, and Java/Kotlin stack trace tails
 * so UI logs and toasts remain concise, actionable, and free of sensitive credentials.
 */
fun sanitizeSensitiveMessage(raw: String?, maxLen: Int = 220): String {
    if (raw.isNullOrBlank()) return ""
    var cleaned = raw
        .replace(STACK_TRACE_REGEX, "")
        .replace(GEMINI_KEY_REGEX, "AIza••••")
        .replace(KEY_PARAM_REGEX, "$1=[REDACTED]")
        .replace(Regex("[\\r\\n\\t]+"), " ")
        .replace(Regex("\\s{2,}"), " ")
        .trim()
    if (cleaned.length > maxLen) {
        cleaned = cleaned.take(maxLen - 1).trimEnd() + "…"
    }
    return cleaned
}

/**
 * Typed exception hierarchy for precise AI routing, key rotation, logging, and circuit breaking.
 */
sealed class HiradiaAiException(
    val errorCode: String,
    val userMessageFa: String,
    val isRetryable: Boolean,
    val shouldRotateKey: Boolean,
    override val cause: Throwable? = null
) : Exception(userMessageFa, cause)

class RateLimitException(
    val keyId: String,
    val retryAfterMs: Long,
    detail: String,
    cause: Throwable? = null
) : HiradiaAiException(
    errorCode = "HTTP_429_RATE_LIMIT",
    userMessageFa = "محدودیت نرخ درخواست (429): ${sanitizeSensitiveMessage(detail, 140)}",
    isRetryable = true,
    shouldRotateKey = true,
    cause = cause
)

class QuotaExhaustedException(
    val keyId: String,
    val resetDelayMs: Long,
    detail: String,
    cause: Throwable? = null
) : HiradiaAiException(
    errorCode = "KEY_QUOTA_EXHAUSTED",
    userMessageFa = "سهمیه کلید پر شد: ${sanitizeSensitiveMessage(detail, 140)}",
    isRetryable = true,
    shouldRotateKey = true,
    cause = cause
)

class KeyAuthenticationException(
    val keyId: String,
    val statusCode: Int,
    detail: String,
    cause: Throwable? = null
) : HiradiaAiException(
    errorCode = "HTTP_${statusCode}_AUTH",
    userMessageFa = "کلید API نامعتبر یا بدون مجوز ($statusCode): ${sanitizeSensitiveMessage(detail, 140)}",
    isRetryable = true,
    shouldRotateKey = true,
    cause = cause
)

class ModelNotFoundException(
    val modelName: String,
    detail: String,
    cause: Throwable? = null
) : HiradiaAiException(
    errorCode = "HTTP_404_MODEL",
    userMessageFa = "مدل $modelName در دسترس نیست (404): ${sanitizeSensitiveMessage(detail, 140)}",
    isRetryable = true,
    shouldRotateKey = false,
    cause = cause
)

class InvalidRequestException(
    val modelName: String,
    detail: String,
    cause: Throwable? = null
) : HiradiaAiException(
    errorCode = "HTTP_400_INVALID_REQUEST",
    userMessageFa = "درخواست با مدل $modelName سازگار نیست (400): ${sanitizeSensitiveMessage(detail, 140)}",
    isRetryable = true,
    shouldRotateKey = false,
    cause = cause
)

class ImageGenerationException(
    val modelName: String,
    detail: String,
    cause: Throwable? = null
) : HiradiaAiException(
    errorCode = "IMAGE_GEN_EMPTY",
    userMessageFa = "مدل $modelName تصویر خروجی برنگرداند: ${sanitizeSensitiveMessage(detail, 140)}",
    isRetryable = true,
    shouldRotateKey = false,
    cause = cause
)

class UpstreamServerException(
    val statusCode: Int,
    detail: String,
    cause: Throwable? = null
) : HiradiaAiException(
    errorCode = "HTTP_${statusCode}_SERVER",
    userMessageFa = "خطای موقت سرور ($statusCode): ${sanitizeSensitiveMessage(detail, 140)}",
    isRetryable = true,
    shouldRotateKey = true,
    cause = cause
)

class NetworkTimeoutException(
    val timeoutMs: Int,
    detail: String,
    cause: Throwable? = null
) : HiradiaAiException(
    errorCode = "NETWORK_TIMEOUT",
    userMessageFa = "اتمام مهلت پاسخگویی شبکه (${timeoutMs / 1000}s): ${sanitizeSensitiveMessage(detail, 120)}",
    isRetryable = true,
    shouldRotateKey = true,
    cause = cause
)

class NetworkConnectivityException(
    detail: String,
    cause: Throwable? = null
) : HiradiaAiException(
    errorCode = "NETWORK_OFFLINE",
    userMessageFa = "اختلال یا قطعی اینترنت: ${sanitizeSensitiveMessage(detail, 120)}",
    isRetryable = true,
    shouldRotateKey = true,
    cause = cause
)

class CircuitBreakerOpenException(
    val openRemainingMs: Long,
    val consecutiveFailures: Int
) : HiradiaAiException(
    errorCode = "CIRCUIT_BREAKER_OPEN",
    userMessageFa = "وقفه مدار فعال شد (${consecutiveFailures} خطای متوالی) — توقف موقت برای ${((openRemainingMs + 999L) / 1000L)} ثانیه.",
    isRetryable = true,
    shouldRotateKey = false,
    cause = null
)

enum class AiEventSeverity {
    INFO,
    WARN,
    ERROR,
    CRITICAL
}

data class AiLogEvent(
    val timestampMs: Long,
    val severity: AiEventSeverity,
    val category: String,
    val message: String,
    val exceptionType: String? = null
) {
    fun formatLine(): String {
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(timestampMs))
        val exPart = if (!exceptionType.isNullOrBlank()) " [$exceptionType]" else ""
        return "[$stamp] [${severity.name}/$category]$exPart $message"
    }
}

/**
 * Thread-safe real-time structured event logger feeding Android Logcat, StateFlow, and UI live logs.
 */
class AiEventLogger(
    private val maxBufferSize: Int = 60,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val _events = MutableStateFlow<List<AiLogEvent>>(emptyList())
    val events: StateFlow<List<AiLogEvent>> = _events.asStateFlow()

    fun log(
        severity: AiEventSeverity,
        category: String,
        message: String,
        exception: Throwable? = null,
        onLiveLine: ((String) -> Unit)? = null
    ) {
        val cleanMsg = sanitizeSensitiveMessage(message).ifBlank { "عملیات پردازش" }
        val exName = exception?.let {
            if (it is HiradiaAiException) it.errorCode else it::class.java.simpleName
        }
        val event = AiLogEvent(
            timestampMs = clockMs(),
            severity = severity,
            category = category,
            message = cleanMsg,
            exceptionType = exName
        )
        runCatching {
            val line = "[$category]${if (exName != null) " [$exName]" else ""} $cleanMsg"
            when (severity) {
                AiEventSeverity.INFO -> Log.i(RESILIENCE_TAG, line)
                AiEventSeverity.WARN -> Log.w(RESILIENCE_TAG, line, exception)
                AiEventSeverity.ERROR, AiEventSeverity.CRITICAL -> Log.e(RESILIENCE_TAG, line, exception)
            }
        }
        synchronized(this) {
            _events.value = (listOf(event) + _events.value).take(maxBufferSize)
        }
        onLiveLine?.invoke(event.formatLine())
    }
}

enum class CircuitState(val titleFa: String, val titleEn: String) {
    CLOSED("بسته (عادی)", "Closed"),
    OPEN("باز (توقف موقت)", "Open (Paused)"),
    HALF_OPEN("نیمه‌باز (تست بازیابی)", "Half-Open (Probing)")
}

data class CircuitBreakerSnapshot(
    val state: CircuitState = CircuitState.CLOSED,
    val consecutiveFailures: Int = 0,
    val openUntilMs: Long = 0L,
    val tripCount: Int = 0
) {
    fun remainingOpenMs(nowMs: Long = System.currentTimeMillis()): Long =
        if (state == CircuitState.OPEN && openUntilMs > nowMs) openUntilMs - nowMs else 0L
}

/**
 * Protects the API pool from cascading errors by tripping to OPEN after [failureThreshold]
 * consecutive failures and allowing a single HALF_OPEN probe after [openDurationMs].
 */
class AiCircuitBreaker(
    private val failureThreshold: Int = 5,
    private val openDurationMs: Long = 14_000L,
    private val maxOpenDurationMs: Long = 45_000L,
    private val eventLogger: AiEventLogger? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val mutex = Mutex()
    private var halfOpenProbeInFlight = false
    private val _snapshot = MutableStateFlow(CircuitBreakerSnapshot())
    val snapshot: StateFlow<CircuitBreakerSnapshot> = _snapshot.asStateFlow()

    suspend fun beforeRequest(onLiveLine: ((String) -> Unit)? = null) = mutex.withLock {
        val now = clockMs()
        val cur = _snapshot.value
        when (cur.state) {
            CircuitState.CLOSED -> return@withLock
            CircuitState.OPEN -> {
                if (now < cur.openUntilMs) {
                    val remaining = cur.openUntilMs - now
                    val ex = CircuitBreakerOpenException(remaining, cur.consecutiveFailures)
                    eventLogger?.log(
                        AiEventSeverity.WARN,
                        "CircuitBreaker",
                        ex.userMessageFa,
                        ex,
                        onLiveLine
                    )
                    throw ex
                }
                halfOpenProbeInFlight = true
                _snapshot.value = cur.copy(state = CircuitState.HALF_OPEN)
                eventLogger?.log(
                    AiEventSeverity.INFO,
                    "CircuitBreaker",
                    "مدار وارد وضعیت نیمه‌باز شد؛ ارسال درخواست آزمایشی برای بازیابی...",
                    onLiveLine = onLiveLine
                )
            }
            CircuitState.HALF_OPEN -> {
                if (halfOpenProbeInFlight) {
                    val ex = CircuitBreakerOpenException(2_500L, cur.consecutiveFailures)
                    throw ex
                }
                halfOpenProbeInFlight = true
            }
        }
    }

    suspend fun recordSuccess(onLiveLine: ((String) -> Unit)? = null) = mutex.withLock {
        val prev = _snapshot.value
        halfOpenProbeInFlight = false
        if (prev.state != CircuitState.CLOSED || prev.consecutiveFailures > 0) {
            _snapshot.value = CircuitBreakerSnapshot(
                state = CircuitState.CLOSED,
                consecutiveFailures = 0,
                openUntilMs = 0L,
                tripCount = prev.tripCount
            )
            if (prev.state != CircuitState.CLOSED) {
                eventLogger?.log(
                    AiEventSeverity.INFO,
                    "CircuitBreaker",
                    "مدار پس از پاسخ موفق بسته شد و پردازش عادی از سر گرفته شد.",
                    onLiveLine = onLiveLine
                )
            }
        }
    }

    suspend fun recordFailure(
        error: HiradiaAiException,
        onLiveLine: ((String) -> Unit)? = null
    ) = mutex.withLock {
        val now = clockMs()
        val cur = _snapshot.value
        val nextFailures = cur.consecutiveFailures + 1
        val shouldTrip = cur.state == CircuitState.HALF_OPEN || nextFailures >= failureThreshold

        if (shouldTrip) {
            halfOpenProbeInFlight = false
            val nextTrips = cur.tripCount + 1
            val duration = (openDurationMs * (1L shl min(nextTrips - 1, 2))).coerceAtMost(maxOpenDurationMs)
            _snapshot.value = CircuitBreakerSnapshot(
                state = CircuitState.OPEN,
                consecutiveFailures = nextFailures,
                openUntilMs = now + duration,
                tripCount = nextTrips
            )
            eventLogger?.log(
                AiEventSeverity.CRITICAL,
                "CircuitBreaker",
                "مدار به دلیل $nextFailures خطای متوالی باز شد (توقف ${duration / 1000} ثانیه‌ای): ${error.errorCode}",
                error,
                onLiveLine
            )
        } else {
            _snapshot.value = cur.copy(consecutiveFailures = nextFailures)
        }
    }

    suspend fun reset() = mutex.withLock {
        halfOpenProbeInFlight = false
        _snapshot.value = CircuitBreakerSnapshot()
    }
}

/**
 * Serializes outbound dispatch timestamps with a configurable minimum gap so concurrent workers
 * never burst requests simultaneously at the server.
 */
class StaggeredRequestQueue(
    private val eventLogger: AiEventLogger? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val sleepFn: suspend (Long) -> Unit = { delay(it) }
) {
    private val dispatchMutex = Mutex()
    private var nextAllowedDispatchMs = 0L
    private val _queuedCount = MutableStateFlow(0)
    val queuedCount: StateFlow<Int> = _queuedCount.asStateFlow()

    suspend fun awaitTurn(
        minSpacingMs: Long,
        label: String = "",
        onLiveLine: ((String) -> Unit)? = null
    ): Long {
        _queuedCount.value = _queuedCount.value + 1
        return try {
            val waitMs = dispatchMutex.withLock {
                val now = clockMs()
                val scheduledAt = maxOf(now, nextAllowedDispatchMs)
                val wait = (scheduledAt - now).coerceAtLeast(0L)
                nextAllowedDispatchMs = scheduledAt + minSpacingMs.coerceAtLeast(0L)
                wait
            }
            if (waitMs > 0L) {
                if (waitMs >= 400L && label.isNotBlank()) {
                    eventLogger?.log(
                        AiEventSeverity.INFO,
                        "RequestQueue",
                        "صف زمان‌بندی ($label): انتظار ${waitMs}ms برای جلوگیری از هجوم هم‌زمان",
                        onLiveLine = onLiveLine
                    )
                }
                sleepFn(waitMs)
            }
            waitMs
        } finally {
            _queuedCount.value = (_queuedCount.value - 1).coerceAtLeast(0)
        }
    }
}

/**
 * Per-API-key token bucket rate limiter so independent healthy keys execute in parallel
 * while each key respects its RPM allowance, minimum per-key spacing, and 429 cooldowns.
 */
class PerKeyTokenBucketLimiter(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val sleepFn: suspend (Long) -> Unit = { delay(it) }
) {
    private data class BucketState(
        var tokens: Double,
        var lastRefillMs: Long,
        var lastDispatchMs: Long = 0L,
        var cooldownUntilMs: Long = 0L
    )

    private val mutex = Mutex()
    private val buckets = mutableMapOf<String, BucketState>()

    suspend fun acquireToken(
        keyId: String,
        rpmLimit: Int,
        minSpacingMs: Long = 250L
    ): Long {
        val safeRpm = rpmLimit.coerceIn(1, 120)
        val refillPerMs = safeRpm.toDouble() / 60_000.0
        val capacity = safeRpm.toDouble().coerceAtLeast(1.0)

        while (true) {
            val waitMs = mutex.withLock {
                val now = clockMs()
                val bucket = buckets.getOrPut(keyId) {
                    BucketState(tokens = capacity, lastRefillMs = now)
                }
                val elapsed = (now - bucket.lastRefillMs).coerceAtLeast(0L)
                if (elapsed > 0L) {
                    bucket.tokens = min(capacity, bucket.tokens + elapsed * refillPerMs)
                    bucket.lastRefillMs = now
                }

                val cooldownWait = (bucket.cooldownUntilMs - now).coerceAtLeast(0L)
                val spacingWait = if (bucket.lastDispatchMs > 0L) {
                    (bucket.lastDispatchMs + minSpacingMs - now).coerceAtLeast(0L)
                } else 0L
                val tokenWait = if (bucket.tokens >= 1.0) {
                    0L
                } else {
                    (((1.0 - bucket.tokens) / refillPerMs) + 1.0).toLong().coerceAtLeast(50L)
                }

                val requiredWait = maxOf(cooldownWait, spacingWait, tokenWait)
                if (requiredWait <= 0L) {
                    bucket.tokens = (bucket.tokens - 1.0).coerceAtLeast(0.0)
                    bucket.lastDispatchMs = now
                    0L
                } else {
                    requiredWait
                }
            }
            if (waitMs <= 0L) return 0L
            sleepFn(waitMs)
        }
    }

    suspend fun notifyCooldown(keyId: String, cooldownMs: Long) = mutex.withLock {
        val now = clockMs()
        val bucket = buckets.getOrPut(keyId) {
            BucketState(tokens = 0.0, lastRefillMs = now)
        }
        bucket.tokens = 0.0
        bucket.cooldownUntilMs = maxOf(bucket.cooldownUntilMs, now + cooldownMs.coerceAtLeast(0L))
    }

    suspend fun clearCooldown(keyId: String) = mutex.withLock {
        val now = clockMs()
        buckets[keyId]?.let {
            it.cooldownUntilMs = 0L
            it.tokens = maxOf(it.tokens, 1.0)
            it.lastRefillMs = now
        }
    }

    suspend fun remainingCooldownMs(keyId: String): Long = mutex.withLock {
        val now = clockMs()
        val until = buckets[keyId]?.cooldownUntilMs ?: 0L
        (until - now).coerceAtLeast(0L)
    }
}

/**
 * Exponential backoff delay calculator for retries.
 */
object ExponentialBackoffPolicy {
    fun computeDelayMs(
        attempt: Int,
        baseDelayMs: Long = 1_500L,
        maxDelayMs: Long = 22_000L,
        jitterMs: Long = 0L
    ): Long {
        val safeAttempt = attempt.coerceAtLeast(1)
        val multiplier = 2.0.pow((safeAttempt - 1).coerceAtMost(6)).toLong()
        val raw = baseDelayMs.coerceAtLeast(250L) * multiplier
        return raw.coerceAtMost(maxDelayMs) + jitterMs.coerceAtLeast(0L)
    }
}
