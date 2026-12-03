package com.linroid.ketch.adm.http

import com.linroid.ketch.adm.http.cookies.CookieMatcher
import com.linroid.ketch.adm.http.cookies.HttpOrigin
import com.linroid.ketch.adm.http.ratelimit.RateLimitLease
import com.linroid.ketch.adm.http.ratelimit.RetryAfterParser
import com.linroid.ketch.adm.http.rules.ConfigPrecedenceResolver
import com.linroid.ketch.adm.http.rules.EffectiveRequestConfig
import com.linroid.ketch.adm.http.rules.RequestConfigOverride
import com.linroid.ketch.api.KetchError
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean

/** Configuration for [AdmRedirectHandler]. */
data class AdmRedirectConfig(
  val maxRedirects: Int = 10,
  val convertPostToGetOn301And302: Boolean = true,
) {
  init {
    require(maxRedirects >= 0) { "maxRedirects must be non-negative: $maxRedirects" }
  }
}

/** Result of executing a request through [AdmRedirectHandler]. */
data class AdmRedirectResult(
  val response: AdmResponse,
  val finalUrl: String,
  val redirectCount: Int,
)

/** Thrown when a redirect chain exceeds [AdmRedirectConfig.maxRedirects]. */
class TooManyRedirectsException(
  val maxRedirects: Int,
  val visitedUrls: List<String>,
) : IllegalStateException("Exceeded maximum redirects ($maxRedirects): ${visitedUrls.joinToString(" -> ")}")

/** Thrown when a redirect cycle is detected. */
class RedirectLoopException(
  val url: String,
  val hopCount: Int,
) : IllegalStateException("Redirect loop detected at $url after $hopCount hop(s)")

/** Thrown when a redirect requires replaying a non-repeatable [AdmRequestBody]. */
class NonRepeatableBodyException(
  val status: Int,
  val method: String,
  val url: String,
) : IllegalStateException("Cannot replay non-repeatable request body on HTTP $status redirect for $method $url")

/** Thrown when a `3xx` redirect response has a missing or invalid `Location` header. */
class InvalidRedirectException(
  val status: Int,
  val location: String?,
  val currentUrl: String,
) : IllegalStateException("Invalid redirect Location '$location' on HTTP $status from $currentUrl")

/**
 * Per-task redirect, cookie, host-rule, and rate-limit pipeline.
 *
 * Observes raw `3xx` responses from [AdmHttpTransport], updates [AdmTaskState.cookies] before
 * building the next hop, applies [ConfigPrecedenceResolver] and per-task/per-host rate-limit gates
 * on every hop, records `429`/`Retry-After` cooldowns, enforces cross-origin credential stripping,
 * and checks task/coroutine liveness before every hop.
 */
class AdmRedirectHandler internal constructor(
  private val taskState: AdmTaskState,
  private val config: AdmRedirectConfig = AdmRedirectConfig(),
) {

  private data class RedirectHopKey(
    val method: String,
    val url: String,
    val cookieHeader: String?,
  )

  suspend fun execute(
    request: AdmRequest,
    transport: AdmHttpTransport,
  ): AdmRedirectResult = runPipeline(request, holdLeaseOnStreamBody = false) { hopRequest ->
    transport.execute(hopRequest)
  }

  suspend fun openStream(
    request: AdmRequest,
    transport: AdmHttpTransport,
  ): AdmRedirectResult = runPipeline(request, holdLeaseOnStreamBody = true) { hopRequest ->
    transport.openStream(hopRequest)
  }

  suspend fun stream(
    request: AdmRequest,
    range: LongRange?,
    transport: AdmHttpTransport,
    onData: suspend (ByteArray) -> Unit,
  ): AdmRedirectResult = runPipeline(request, holdLeaseOnStreamBody = false) { hopRequest ->
    transport.stream(hopRequest, range, onData)
  }

  private suspend inline fun runPipeline(
    initialRequest: AdmRequest,
    holdLeaseOnStreamBody: Boolean,
    crossinline send: suspend (AdmRequest) -> AdmResponse,
  ): AdmRedirectResult {
    var currentMethod = initialRequest.method.uppercase()
    var currentUrl = initialRequest.url
    var currentBody = initialRequest.body

    // Separate caller-supplied Cookie headers so they are never persisted into TaskCookieJar
    // and can be stripped cleanly on cross-origin redirects.
    var activeCallerCookie: String? = initialRequest.headers("cookie")
      .map { it.trim() }
      .filter { it.isNotEmpty() }
      .joinToString("; ")
      .takeIf { it.isNotEmpty() }

    var forwardedHeaders = initialRequest.headers.filterNot { (name, _) ->
      name.equals("cookie", ignoreCase = true)
    }

    val initialOrigin: HttpOrigin? = CookieMatcher.parseUrl(currentUrl)?.origin
    val visitedHops = LinkedHashSet<RedirectHopKey>()
    val visitedUrls = ArrayList<String>()
    var redirects = 0

    while (true) {
      currentCoroutineContext().ensureActive()
      taskState.checkActive()

      val parsedCurrentUrl = CookieMatcher.parseUrl(currentUrl)
      val currentOrigin = parsedCurrentUrl?.origin
      if (initialOrigin != null && currentOrigin != null && currentOrigin != initialOrigin) {
        activeCallerCookie = null
      }

      val effectiveConfig: EffectiveRequestConfig = ConfigPrecedenceResolver.resolve(
        url = currentUrl,
        registry = taskState.hostRuleRegistry,
        defaults = taskState.engineDefaults.copy(redirectConfig = config),
        requestOverride = RequestConfigOverride(headers = forwardedHeaders),
      )

      val jarCookie = taskState.cookies.cookieHeaderFor(currentUrl)
      val combinedCookie = combineCookies(activeCallerCookie, jarCookie)
      val hopHeaders = if (combinedCookie != null) {
        effectiveConfig.headers + ("Cookie" to combinedCookie)
      } else {
        effectiveConfig.headers
      }

      val hopKey = RedirectHopKey(method = currentMethod, url = currentUrl, cookieHeader = combinedCookie)
      if (!visitedHops.add(hopKey)) {
        throw RedirectLoopException(url = currentUrl, hopCount = redirects)
      }
      visitedUrls.add(currentUrl)

      val hopRequest = AdmRequest(
        method = currentMethod,
        url = currentUrl,
        headers = hopHeaders,
        body = currentBody,
        maxBodyBytes = initialRequest.maxBodyBytes,
      )

      val hostForGate = parsedCurrentUrl?.host.orEmpty()
      val lease = if (hostForGate.isNotEmpty()) {
        taskState.combinedRateLimitGate.acquire(
          host = hostForGate,
          maxConcurrentPerHost = effectiveConfig.maxConcurrentRequestsPerHost,
          minHostIntervalMs = effectiveConfig.minRequestIntervalMs,
          respectCooldown = effectiveConfig.respectRetryAfter,
        )
      } else {
        RateLimitLease.NOOP
      }

      var leaseTransferredToStream = false
      val response = try {
        val rawResponse = send(hopRequest)
        observeRateLimitResponse(hostForGate, rawResponse, effectiveConfig)
        if (!rawResponse.isRedirect && holdLeaseOnStreamBody && rawResponse.streamingBody != null) {
          leaseTransferredToStream = true
          rawResponse.copy(
            streamingBody = LeaseHoldingResponseBody(rawResponse.streamingBody, lease),
          )
        } else {
          rawResponse
        }
      } catch (e: KetchError.Http) {
        observeRateLimitError(hostForGate, e, effectiveConfig)
        throw e
      } finally {
        if (!leaseTransferredToStream) {
          lease.release()
        }
      }

      // Always store Set-Cookie headers before evaluating/building the next hop.
      val setCookies = response.headers("set-cookie")
      if (setCookies.isNotEmpty()) {
        taskState.cookies.store(currentUrl, setCookies)
      }

      if (!response.isRedirect) {
        val resolvedFinalUrl = response.url?.takeIf { it.isNotBlank() } ?: currentUrl
        return AdmRedirectResult(
          response = if (response.url == null) response.copy(url = resolvedFinalUrl) else response,
          finalUrl = resolvedFinalUrl,
          redirectCount = redirects,
        )
      }

      // Close any intermediate redirect body before following the next hop.
      response.streamingBody?.close()

      val effectiveRedirectConfig = effectiveConfig.redirectConfig
      if (redirects >= effectiveRedirectConfig.maxRedirects) {
        throw TooManyRedirectsException(
          maxRedirects = effectiveRedirectConfig.maxRedirects,
          visitedUrls = visitedUrls,
        )
      }

      val location = response.header("location")
      val nextUrl = resolveLocation(currentUrl, location)
        ?: throw InvalidRedirectException(status = response.status, location = location, currentUrl = currentUrl)

      val nextOrigin = CookieMatcher.parseUrl(nextUrl)?.origin
      if (currentOrigin != null && nextOrigin != null && nextOrigin != currentOrigin) {
        activeCallerCookie = null
        forwardedHeaders = forwardedHeaders.filterNot { (name, _) ->
          name.equals("authorization", ignoreCase = true) ||
            name.equals("proxy-authorization", ignoreCase = true)
        }
      }

      when (response.status) {
        301, 302 -> {
          if (effectiveRedirectConfig.convertPostToGetOn301And302 && currentMethod == "POST") {
            currentMethod = "GET"
            currentBody = null
            forwardedHeaders = stripBodyHeaders(forwardedHeaders)
          } else if (currentBody != null && !currentBody.isReplayable) {
            throw NonRepeatableBodyException(status = response.status, method = currentMethod, url = currentUrl)
          }
        }
        303 -> {
          if (currentMethod == "HEAD") {
            currentMethod = "HEAD"
          } else {
            currentMethod = "GET"
          }
          currentBody = null
          forwardedHeaders = stripBodyHeaders(forwardedHeaders)
        }
        307, 308 -> {
          if (currentBody != null && !currentBody.isReplayable) {
            throw NonRepeatableBodyException(status = response.status, method = currentMethod, url = currentUrl)
          }
        }
      }

      currentUrl = nextUrl
      redirects++
    }
  }

  private fun observeRateLimitResponse(
    host: String,
    response: AdmResponse,
    effectiveConfig: EffectiveRequestConfig,
  ) {
    if (host.isEmpty() || !effectiveConfig.respectRetryAfter) return
    val defaultFallback = if (response.status == 429) effectiveConfig.defaultRetryAfterMs else null
    if (response.status != 429 && response.status != 503) return

    val directive = RetryAfterParser.parseResponse(
      response = response,
      nowMs = taskState.clock(),
      defaultRetryAfterMs = defaultFallback,
      maxRetryAfterMs = effectiveConfig.maxRetryAfterMs,
    ) ?: return

    if (directive.delayMs > 0L) {
      taskState.combinedRateLimitGate.recordCooldown(host, directive.retryAtMs)
    }
  }

  private fun observeRateLimitError(
    host: String,
    error: KetchError.Http,
    effectiveConfig: EffectiveRequestConfig,
  ) {
    if (host.isEmpty() || !effectiveConfig.respectRetryAfter) return
    if (error.code != 429 && error.code != 503) return
    val delayMs = error.retryAfterSeconds?.let { sec ->
      val ms = if (sec > Long.MAX_VALUE / 1000L) Long.MAX_VALUE else sec * 1000L
      ms.coerceIn(0L, effectiveConfig.maxRetryAfterMs)
    } ?: if (error.code == 429) {
      effectiveConfig.defaultRetryAfterMs.coerceAtMost(effectiveConfig.maxRetryAfterMs)
    } else {
      return
    }
    if (delayMs > 0L) {
      val now = taskState.clock()
      val retryAt = if (delayMs > Long.MAX_VALUE - now) Long.MAX_VALUE else now + delayMs
      taskState.combinedRateLimitGate.recordCooldown(host, retryAt)
    }
  }

  private fun combineCookies(callerCookie: String?, jarCookie: String?): String? = when {
    callerCookie.isNullOrEmpty() && jarCookie.isNullOrEmpty() -> null
    callerCookie.isNullOrEmpty() -> jarCookie
    jarCookie.isNullOrEmpty() -> callerCookie
    else -> "$callerCookie; $jarCookie"
  }

  private fun stripBodyHeaders(headers: List<Pair<String, String>>): List<Pair<String, String>> =
    headers.filterNot { (name, _) ->
      name.equals("content-length", ignoreCase = true) ||
        name.equals("content-type", ignoreCase = true)
    }

  internal fun resolveLocation(currentUrl: String, location: String?): String? {
    val trimmed = location?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val resolved = runCatching { URI(currentUrl).resolve(trimmed) }.getOrNull() ?: return null
    val scheme = resolved.scheme?.lowercase() ?: return null
    if (scheme != "http" && scheme != "https") return null
    if (resolved.host.isNullOrBlank()) return null
    return resolved.toString()
  }
}

private class LeaseHoldingResponseBody(
  private val delegate: AdmResponseBody,
  private val lease: RateLimitLease,
) : AdmResponseBody {
  private val closed = AtomicBoolean(false)

  override suspend fun readChunk(maxBytes: Int): ByteArray? = delegate.readChunk(maxBytes)

  override fun close() {
    if (closed.compareAndSet(false, true)) {
      try {
        delegate.close()
      } finally {
        lease.release()
      }
    }
  }
}
