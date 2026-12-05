package com.linroid.ketch.adm.http.ratelimit

import com.linroid.ketch.adm.http.AdmResponse
import com.linroid.ketch.adm.http.cookies.CookieParser

/** Origin of a parsed [RetryAfterDirective]. */
enum class RetryAfterSource {
  RETRY_AFTER_SECONDS,
  RETRY_AFTER_HTTP_DATE,
  RATE_LIMIT_RESET_DELTA,
  RATE_LIMIT_RESET_EPOCH,
  DEFAULT_FALLBACK,
}

/**
 * Parsed rate-limit backoff directive derived from `Retry-After`, `RateLimit-Reset`, or a
 * configured fallback.
 */
data class RetryAfterDirective(
  val delayMs: Long,
  val retryAtMs: Long,
  val source: RetryAfterSource,
) {
  /** Whole seconds rounded up so callers never retry slightly before the server window opens. */
  val retryAfterSeconds: Long
    get() = if (delayMs <= 0L) 0L else (delayMs + 999L) / 1000L
}

/**
 * RFC 9110 `Retry-After` (delta-seconds and HTTP-date) and `RateLimit-*` header parser.
 */
object RetryAfterParser {

  /** Threshold distinguishing Unix epoch seconds (~2001+) from relative delta-seconds. */
  private const val EPOCH_SECONDS_THRESHOLD = 1_000_000_000L

  /**
   * Parses a raw `Retry-After` header value (either non-negative delta-seconds or an HTTP-date).
   *
   * Returns `null` if the value is blank or malformed. Past HTTP-dates clamp cleanly to `0ms`.
   */
  fun parseHeader(
    rawValue: String?,
    nowMs: Long,
    maxRetryAfterMs: Long = Long.MAX_VALUE,
  ): RetryAfterDirective? {
    val trimmed = rawValue?.trim()?.takeIf { it.isNotEmpty() } ?: return null

    // 1. Delta-seconds (RFC 9110 Section 10.2.3: 1*DIGIT)
    if (trimmed.all { it in '0'..'9' }) {
      val seconds = trimmed.toLongOrNull() ?: return null
      val unclampedMs = if (seconds > Long.MAX_VALUE / 1000L) Long.MAX_VALUE else seconds * 1000L
      val delayMs = unclampedMs.coerceIn(0L, maxRetryAfterMs)
      return RetryAfterDirective(
        delayMs = delayMs,
        retryAtMs = safeAdd(nowMs, delayMs),
        source = RetryAfterSource.RETRY_AFTER_SECONDS,
      )
    }

    // 2. HTTP-date (IMF-fixdate / RFC 850 / asctime)
    val targetEpochMs = CookieParser.parseHttpDateMillis(trimmed) ?: return null
    val rawDelayMs = (targetEpochMs - nowMs).coerceAtLeast(0L)
    val delayMs = rawDelayMs.coerceAtMost(maxRetryAfterMs)
    return RetryAfterDirective(
      delayMs = delayMs,
      retryAtMs = safeAdd(nowMs, delayMs),
      source = RetryAfterSource.RETRY_AFTER_HTTP_DATE,
    )
  }

  /**
   * Parses `RateLimit-Reset` or `X-RateLimit-Reset` (either delta-seconds or Unix epoch seconds).
   */
  fun parseRateLimitReset(
    rawValue: String?,
    nowMs: Long,
    maxRetryAfterMs: Long = Long.MAX_VALUE,
  ): RetryAfterDirective? {
    val trimmed = rawValue?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val numeric = trimmed.toLongOrNull()?.takeIf { it >= 0L } ?: return null
    return if (numeric >= EPOCH_SECONDS_THRESHOLD) {
      val targetMs = if (numeric > Long.MAX_VALUE / 1000L) Long.MAX_VALUE else numeric * 1000L
      val delayMs = (targetMs - nowMs).coerceAtLeast(0L).coerceAtMost(maxRetryAfterMs)
      RetryAfterDirective(
        delayMs = delayMs,
        retryAtMs = safeAdd(nowMs, delayMs),
        source = RetryAfterSource.RATE_LIMIT_RESET_EPOCH,
      )
    } else {
      val unclampedMs = if (numeric > Long.MAX_VALUE / 1000L) Long.MAX_VALUE else numeric * 1000L
      val delayMs = unclampedMs.coerceIn(0L, maxRetryAfterMs)
      RetryAfterDirective(
        delayMs = delayMs,
        retryAtMs = safeAdd(nowMs, delayMs),
        source = RetryAfterSource.RATE_LIMIT_RESET_DELTA,
      )
    }
  }

  /**
   * Extracts a [RetryAfterDirective] from an [AdmResponse]:
   * 1. `Retry-After` (delta-seconds or HTTP-date)
   * 2. `RateLimit-Reset` / `X-RateLimit-Reset`
   * 3. Optional [defaultRetryAfterMs] fallback (only when non-null and >= 0)
   */
  fun parseResponse(
    response: AdmResponse,
    nowMs: Long,
    defaultRetryAfterMs: Long? = null,
    maxRetryAfterMs: Long = Long.MAX_VALUE,
  ): RetryAfterDirective? {
    parseHeader(response.header("retry-after"), nowMs, maxRetryAfterMs)?.let { return it }

    val resetHeader = response.header("ratelimit-reset") ?: response.header("x-ratelimit-reset")
    parseRateLimitReset(resetHeader, nowMs, maxRetryAfterMs)?.let { return it }

    if (defaultRetryAfterMs != null && defaultRetryAfterMs >= 0L) {
      val clamped = defaultRetryAfterMs.coerceAtMost(maxRetryAfterMs)
      return RetryAfterDirective(
        delayMs = clamped,
        retryAtMs = safeAdd(nowMs, clamped),
        source = RetryAfterSource.DEFAULT_FALLBACK,
      )
    }
    return null
  }

  /** Extracts `X-RateLimit-Remaining` or `RateLimit-Remaining` if present and non-negative. */
  fun parseRateLimitRemaining(response: AdmResponse): Long? {
    val raw = response.header("x-ratelimit-remaining") ?: response.header("ratelimit-remaining")
    return raw?.trim()?.toLongOrNull()?.takeIf { it >= 0L }
  }

  private fun safeAdd(base: Long, delta: Long): Long =
    if (delta > Long.MAX_VALUE - base) Long.MAX_VALUE else base + delta
}
