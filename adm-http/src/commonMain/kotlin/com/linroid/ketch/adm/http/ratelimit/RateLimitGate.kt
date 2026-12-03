package com.linroid.ketch.adm.http.ratelimit

import com.linroid.ketch.adm.http.AdmTaskState
import com.linroid.ketch.adm.http.rules.HostPattern
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Configuration for per-host and per-task rate-limit gates.
 */
data class AdmRateLimitConfig(
  val maxConcurrentRequestsPerHost: Int = DEFAULT_MAX_CONCURRENT_PER_HOST,
  val minHostRequestIntervalMs: Long = 0L,
  val maxConcurrentRequestsPerTask: Int = DEFAULT_MAX_CONCURRENT_PER_TASK,
  val minTaskRequestIntervalMs: Long = 0L,
  val defaultRetryAfterMs: Long = DEFAULT_RETRY_AFTER_MS,
  val maxRetryAfterMs: Long = DEFAULT_MAX_RETRY_AFTER_MS,
  val respectRetryAfter: Boolean = true,
) {
  init {
    require(maxConcurrentRequestsPerHost > 0) {
      "maxConcurrentRequestsPerHost must be positive: $maxConcurrentRequestsPerHost"
    }
    require(minHostRequestIntervalMs >= 0L) {
      "minHostRequestIntervalMs must be non-negative: $minHostRequestIntervalMs"
    }
    require(maxConcurrentRequestsPerTask > 0) {
      "maxConcurrentRequestsPerTask must be positive: $maxConcurrentRequestsPerTask"
    }
    require(minTaskRequestIntervalMs >= 0L) {
      "minTaskRequestIntervalMs must be non-negative: $minTaskRequestIntervalMs"
    }
    require(defaultRetryAfterMs >= 0L) {
      "defaultRetryAfterMs must be non-negative: $defaultRetryAfterMs"
    }
    require(maxRetryAfterMs >= 0L) {
      "maxRetryAfterMs must be non-negative: $maxRetryAfterMs"
    }
  }

  companion object {
    const val DEFAULT_MAX_CONCURRENT_PER_HOST: Int = Int.MAX_VALUE
    const val DEFAULT_MAX_CONCURRENT_PER_TASK: Int = Int.MAX_VALUE
    const val DEFAULT_RETRY_AFTER_MS: Long = 1_000L
    const val DEFAULT_MAX_RETRY_AFTER_MS: Long = 300_000L
  }
}

/**
 * Held concurrency lease returned by a rate-limit gate. Must be released via [release] (idempotent).
 */
interface RateLimitLease {
  fun release()

  companion object {
    val NOOP: RateLimitLease = object : RateLimitLease {
      override fun release() {}
    }
  }
}

/**
 * Shared per-host rate-limit gate enforcing:
 * - dynamic per-host concurrency caps
 * - minimum inter-request pacing intervals
 * - shared `Retry-After` / `429` cooldown windows across all tasks targeting the same host
 */
class HostRateLimitGate(
  private val clock: () -> Long = System::currentTimeMillis,
  private val delayFn: suspend (Long) -> Unit = { delay(it) },
) {
  private class HostBucket {
    var inFlight: Int = 0
    var nextAllowedAtMs: Long = 0L
    var blockedUntilMs: Long = 0L
  }

  private val buckets = ConcurrentHashMap<String, HostBucket>()
  private val closed = AtomicBoolean(false)

  /**
   * Acquires a permit for [host], waiting as needed for cooldowns, pacing intervals, and
   * concurrency slots.
   *
   * [checkActive] is invoked before and after every suspension point so closed tasks fail fast
   * without acquiring or leaking a host permit.
   */
  suspend fun acquire(
    host: String,
    maxConcurrent: Int,
    minIntervalMs: Long,
    respectCooldown: Boolean = true,
    checkActive: () -> Unit = {},
  ): RateLimitLease {
    require(maxConcurrent > 0) { "maxConcurrent must be positive: $maxConcurrent" }
    require(minIntervalMs >= 0L) { "minIntervalMs must be non-negative: $minIntervalMs" }

    val normalized = HostPattern.normalizeHost(host)
    if (normalized.isEmpty()) return RateLimitLease.NOOP

    val bucket = buckets.computeIfAbsent(normalized) { HostBucket() }

    while (true) {
      currentCoroutineContext().ensureActive()
      checkNotClosed()
      checkActive()

      var waitMs = 0L
      var acquired = false

      synchronized(bucket) {
        checkNotClosed()
        checkActive()
        val now = clock()
        val cooldownTarget = if (respectCooldown) bucket.blockedUntilMs else 0L
        val earliestStart = maxOf(bucket.nextAllowedAtMs, cooldownTarget)
        if (now < earliestStart) {
          waitMs = earliestStart - now
        } else if (bucket.inFlight >= maxConcurrent) {
          waitMs = CONCURRENCY_POLL_MS
        } else {
          bucket.inFlight++
          if (minIntervalMs > 0L) {
            bucket.nextAllowedAtMs = safeAdd(now, minIntervalMs)
          }
          acquired = true
        }
      }

      if (acquired) {
        return SingleUseLease {
          synchronized(bucket) {
            if (bucket.inFlight > 0) {
              bucket.inFlight--
            }
          }
        }
      }

      if (waitMs > 0L) {
        delayFn(waitMs)
      }
    }
  }

  /**
   * Records a `429` / `Retry-After` cooldown for [host]. Never shortens an already-longer cooldown.
   */
  fun recordCooldown(host: String, retryAtMs: Long) {
    val normalized = HostPattern.normalizeHost(host)
    if (normalized.isEmpty()) return
    val bucket = buckets.computeIfAbsent(normalized) { HostBucket() }
    synchronized(bucket) {
      if (retryAtMs > bucket.blockedUntilMs) {
        bucket.blockedUntilMs = retryAtMs
      }
    }
  }

  /** Returns the current cooldown deadline (epoch millis) for [host], or `0L` if none. */
  fun cooldownUntilMs(host: String): Long {
    val normalized = HostPattern.normalizeHost(host)
    val bucket = buckets[normalized] ?: return 0L
    return synchronized(bucket) { bucket.blockedUntilMs }
  }

  /** Returns the current in-flight count for [host] (for diagnostics and testing). */
  fun inFlightCount(host: String): Int {
    val normalized = HostPattern.normalizeHost(host)
    val bucket = buckets[normalized] ?: return 0
    return synchronized(bucket) { bucket.inFlight }
  }

  fun close() {
    if (closed.compareAndSet(false, true)) {
      buckets.clear()
    }
  }

  private fun checkNotClosed() {
    if (closed.get()) {
      throw IllegalStateException("HostRateLimitGate is closed")
    }
  }

  companion object {
    private const val CONCURRENCY_POLL_MS = 10L
  }
}

/**
 * Per-task rate-limit gate bound to a single [AdmTaskState] generation.
 *
 * Enforces task-level concurrency, pacing, and cooldown windows. Closed generations immediately
 * fail with [com.linroid.ketch.core.engine.InactiveTaskEngineException].
 */
class TaskRateLimitGate internal constructor(
  private val taskState: AdmTaskState,
  private val maxConcurrent: Int = AdmRateLimitConfig.DEFAULT_MAX_CONCURRENT_PER_TASK,
  private val minIntervalMs: Long = 0L,
  private val clock: () -> Long = System::currentTimeMillis,
  private val delayFn: suspend (Long) -> Unit = { delay(it) },
) {
  private val stateLock = Any()
  private var inFlight: Int = 0
  private var nextAllowedAtMs: Long = 0L
  private var blockedUntilMs: Long = 0L

  suspend fun acquire(respectCooldown: Boolean = true): RateLimitLease {
    while (true) {
      currentCoroutineContext().ensureActive()
      taskState.checkActive()

      var waitMs = 0L
      var acquired = false

      synchronized(stateLock) {
        taskState.checkActive()
        val now = clock()
        val cooldownTarget = if (respectCooldown) blockedUntilMs else 0L
        val earliestStart = maxOf(nextAllowedAtMs, cooldownTarget)
        if (now < earliestStart) {
          waitMs = earliestStart - now
        } else if (inFlight >= maxConcurrent) {
          waitMs = CONCURRENCY_POLL_MS
        } else {
          inFlight++
          if (minIntervalMs > 0L) {
            nextAllowedAtMs = safeAdd(now, minIntervalMs)
          }
          acquired = true
        }
      }

      if (acquired) {
        return SingleUseLease {
          synchronized(stateLock) {
            if (inFlight > 0) inFlight--
          }
        }
      }

      if (waitMs > 0L) {
        delayFn(waitMs)
      }
    }
  }

  fun recordCooldown(retryAtMs: Long) {
    taskState.checkActive()
    synchronized(stateLock) {
      if (retryAtMs > blockedUntilMs) {
        blockedUntilMs = retryAtMs
      }
    }
  }

  fun cooldownUntilMs(): Long = synchronized(stateLock) { blockedUntilMs }

  fun inFlightCount(): Int = synchronized(stateLock) { inFlight }

  internal fun clearOnClose() {
    synchronized(stateLock) {
      inFlight = 0
      nextAllowedAtMs = 0L
      blockedUntilMs = 0L
    }
  }

  companion object {
    private const val CONCURRENCY_POLL_MS = 10L
  }
}

/**
 * Coordinates acquiring a [TaskRateLimitGate] lease followed by a [HostRateLimitGate] lease,
 * guaranteeing that if host acquisition fails or is cancelled, the task lease is released
 * immediately without leaking permits.
 */
internal class CombinedRateLimitGate(
  private val taskState: AdmTaskState,
  private val taskGate: TaskRateLimitGate,
  private val hostGate: HostRateLimitGate,
) {
  suspend fun acquire(
    host: String,
    maxConcurrentPerHost: Int,
    minHostIntervalMs: Long,
    respectCooldown: Boolean,
  ): RateLimitLease {
    val taskLease = taskGate.acquire(respectCooldown = respectCooldown)
    val hostLease = try {
      hostGate.acquire(
        host = host,
        maxConcurrent = maxConcurrentPerHost,
        minIntervalMs = minHostIntervalMs,
        respectCooldown = respectCooldown,
        checkActive = { taskState.checkActive() },
      )
    } catch (t: Throwable) {
      taskLease.release()
      throw t
    }
    return SingleUseLease {
      try {
        hostLease.release()
      } finally {
        taskLease.release()
      }
    }
  }

  fun recordCooldown(host: String, retryAtMs: Long) {
    if (!taskState.isClosed) {
      taskGate.recordCooldown(retryAtMs)
    }
    hostGate.recordCooldown(host, retryAtMs)
  }
}

private class SingleUseLease(
  private val onRelease: () -> Unit,
) : RateLimitLease {
  private val released = AtomicBoolean(false)

  override fun release() {
    if (released.compareAndSet(false, true)) {
      onRelease()
    }
  }
}

private fun safeAdd(base: Long, delta: Long): Long =
  if (delta > Long.MAX_VALUE - base) Long.MAX_VALUE else base + delta
