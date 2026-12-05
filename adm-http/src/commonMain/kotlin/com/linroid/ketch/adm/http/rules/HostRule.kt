package com.linroid.ketch.adm.http.rules

import com.linroid.ketch.adm.http.AdmRedirectConfig
import com.linroid.ketch.adm.http.cookies.CookieMatcher
import com.linroid.ketch.adm.http.probe.AdmProbeConfig
import com.linroid.ketch.adm.http.ratelimit.AdmRateLimitConfig

/**
 * Host matching pattern for a [HostRule].
 *
 * Supports exact hosts (e.g. `cdn.example.com`) and wildcard subdomains (`*.example.com`, which
 * matches `a.example.com` and `a.b.example.com` but not apex `example.com`).
 */
data class HostPattern(
  val raw: String,
  val isWildcard: Boolean,
  val normalizedHost: String,
) {
  fun matches(requestHost: String): Boolean {
    val host = normalizeHost(requestHost)
    if (host.isEmpty()) return false
    return if (isWildcard) {
      host.length > normalizedHost.length + 1 && host.endsWith(".$normalizedHost")
    } else {
      host == normalizedHost
    }
  }

  companion object {
    fun parse(pattern: String): HostPattern {
      val trimmed = pattern.trim().lowercase()
      require(trimmed.isNotEmpty()) { "Host pattern must not be blank" }
      return if (trimmed.startsWith("*.")) {
        val suffix = normalizeHost(trimmed.removePrefix("*."))
        require(suffix.isNotEmpty() && !suffix.contains('*')) {
          "Invalid wildcard host pattern: '$pattern'"
        }
        HostPattern(raw = trimmed, isWildcard = true, normalizedHost = suffix)
      } else {
        val normalized = normalizeHost(trimmed)
        require(normalized.isNotEmpty() && !normalized.contains('*')) {
          "Invalid host pattern: '$pattern'"
        }
        HostPattern(raw = trimmed, isWildcard = false, normalizedHost = normalized)
      }
    }

    internal fun normalizeHost(host: String): String =
      host.trim().removePrefix("[").removeSuffix("]").removeSuffix(".").lowercase()
  }
}

/**
 * Per-host (and optional path-prefix) policy rule stored in [HostRuleRegistry].
 *
 * Any `null` property defers to engine-level defaults; any non-null property overrides defaults
 * while still yielding to explicit per-request caller overrides.
 */
data class HostRule(
  val id: String,
  val hostPattern: String,
  val pathPrefix: String? = null,
  val priority: Int = 0,
  val headers: Map<String, String> = emptyMap(),
  val userAgent: String? = null,
  val maxRedirects: Int? = null,
  val convertPostToGetOn301And302: Boolean? = null,
  val maxPrefixBytes: Int? = null,
  val allowAuthoritativeHead: Boolean? = null,
  val cacheTtlMs: Long? = null,
  val maxConcurrentRequestsPerHost: Int? = null,
  val minRequestIntervalMs: Long? = null,
  val defaultRetryAfterMs: Long? = null,
  val maxRetryAfterMs: Long? = null,
  val respectRetryAfter: Boolean? = null,
) {
  internal val parsedPattern: HostPattern = HostPattern.parse(hostPattern)
  internal val normalizedPathPrefix: String? = pathPrefix?.trim()?.takeIf { it.isNotEmpty() }?.let {
    require(it.startsWith('/')) { "pathPrefix must start with '/': '$pathPrefix'" }
    it
  }

  init {
    require(id.isNotBlank()) { "HostRule.id must not be blank" }
    maxRedirects?.let { require(it >= 0) { "maxRedirects must be non-negative: $it" } }
    maxPrefixBytes?.let { require(it > 0) { "maxPrefixBytes must be positive: $it" } }
    cacheTtlMs?.let { require(it >= 0L) { "cacheTtlMs must be non-negative: $it" } }
    maxConcurrentRequestsPerHost?.let {
      require(it > 0) { "maxConcurrentRequestsPerHost must be positive: $it" }
    }
    minRequestIntervalMs?.let {
      require(it >= 0L) { "minRequestIntervalMs must be non-negative: $it" }
    }
    defaultRetryAfterMs?.let {
      require(it >= 0L) { "defaultRetryAfterMs must be non-negative: $it" }
    }
    maxRetryAfterMs?.let {
      require(it >= 0L) { "maxRetryAfterMs must be non-negative: $it" }
    }
  }

  internal fun matches(host: String, path: String): Boolean {
    if (!parsedPattern.matches(host)) return false
    val prefix = normalizedPathPrefix ?: return true
    return CookieMatcher.pathMatches(path, prefix)
  }
}

/**
 * Engine-wide default configuration used as the lowest-precedence fallback when neither a
 * [HostRule] nor a per-request override specifies a value.
 */
data class AdmEngineDefaults(
  val headers: Map<String, String> = emptyMap(),
  val userAgent: String? = null,
  val redirectConfig: AdmRedirectConfig = AdmRedirectConfig(),
  val probeConfig: AdmProbeConfig = AdmProbeConfig(),
  val rateLimitConfig: AdmRateLimitConfig = AdmRateLimitConfig(),
)

/**
 * Optional per-request overrides (highest precedence above [HostRule] and [AdmEngineDefaults]).
 */
data class RequestConfigOverride(
  val headers: List<Pair<String, String>> = emptyList(),
  val userAgent: String? = null,
  val maxRedirects: Int? = null,
  val convertPostToGetOn301And302: Boolean? = null,
  val maxPrefixBytes: Int? = null,
  val allowAuthoritativeHead: Boolean? = null,
  val cacheTtlMs: Long? = null,
  val maxConcurrentRequestsPerHost: Int? = null,
  val minRequestIntervalMs: Long? = null,
  val defaultRetryAfterMs: Long? = null,
  val maxRetryAfterMs: Long? = null,
  val respectRetryAfter: Boolean? = null,
)

/**
 * Resolved configuration for a single HTTP request after applying the 3-tier precedence chain:
 * `per-request override > matched HostRule > AdmEngineDefaults`.
 */
data class EffectiveRequestConfig(
  val matchedRuleId: String?,
  val ruleVersion: Long,
  val headers: List<Pair<String, String>>,
  val redirectConfig: AdmRedirectConfig,
  val probeConfig: AdmProbeConfig,
  val maxConcurrentRequestsPerHost: Int,
  val minRequestIntervalMs: Long,
  val defaultRetryAfterMs: Long,
  val maxRetryAfterMs: Long,
  val respectRetryAfter: Boolean,
)

/**
 * Resolves [EffectiveRequestConfig] with strict precedence:
 * `request override > matched HostRule > engine defaults`.
 */
object ConfigPrecedenceResolver {

  fun resolve(
    url: String,
    registry: HostRuleRegistry,
    defaults: AdmEngineDefaults = AdmEngineDefaults(),
    requestOverride: RequestConfigOverride = RequestConfigOverride(),
  ): EffectiveRequestConfig {
    val resolution = registry.resolveWithVersion(url)
    val rule = resolution.rule

    val mergedHeaders = mergeHeaders(
      defaultHeaders = defaults.headers,
      defaultUserAgent = defaults.userAgent,
      ruleHeaders = rule?.headers.orEmpty(),
      ruleUserAgent = rule?.userAgent,
      requestHeaders = requestOverride.headers,
      requestUserAgent = requestOverride.userAgent,
    )

    val redirectConfig = AdmRedirectConfig(
      maxRedirects = requestOverride.maxRedirects
        ?: rule?.maxRedirects
        ?: defaults.redirectConfig.maxRedirects,
      convertPostToGetOn301And302 = requestOverride.convertPostToGetOn301And302
        ?: rule?.convertPostToGetOn301And302
        ?: defaults.redirectConfig.convertPostToGetOn301And302,
    )

    val probeConfig = AdmProbeConfig(
      maxPrefixBytes = requestOverride.maxPrefixBytes
        ?: rule?.maxPrefixBytes
        ?: defaults.probeConfig.maxPrefixBytes,
      allowAuthoritativeHead = requestOverride.allowAuthoritativeHead
        ?: rule?.allowAuthoritativeHead
        ?: defaults.probeConfig.allowAuthoritativeHead,
      cacheTtlMs = requestOverride.cacheTtlMs
        ?: rule?.cacheTtlMs
        ?: defaults.probeConfig.cacheTtlMs,
    )

    val maxConcurrent = requestOverride.maxConcurrentRequestsPerHost
      ?: rule?.maxConcurrentRequestsPerHost
      ?: defaults.rateLimitConfig.maxConcurrentRequestsPerHost
    val minInterval = requestOverride.minRequestIntervalMs
      ?: rule?.minRequestIntervalMs
      ?: defaults.rateLimitConfig.minHostRequestIntervalMs
    val defaultRetryAfter = requestOverride.defaultRetryAfterMs
      ?: rule?.defaultRetryAfterMs
      ?: defaults.rateLimitConfig.defaultRetryAfterMs
    val maxRetryAfter = requestOverride.maxRetryAfterMs
      ?: rule?.maxRetryAfterMs
      ?: defaults.rateLimitConfig.maxRetryAfterMs
    val respectRetryAfter = requestOverride.respectRetryAfter
      ?: rule?.respectRetryAfter
      ?: defaults.rateLimitConfig.respectRetryAfter

    return EffectiveRequestConfig(
      matchedRuleId = rule?.id,
      ruleVersion = resolution.version,
      headers = mergedHeaders,
      redirectConfig = redirectConfig,
      probeConfig = probeConfig,
      maxConcurrentRequestsPerHost = maxConcurrent,
      minRequestIntervalMs = minInterval,
      defaultRetryAfterMs = defaultRetryAfter,
      maxRetryAfterMs = maxRetryAfter,
      respectRetryAfter = respectRetryAfter,
    )
  }

  /**
   * Merges headers case-insensitively with precedence:
   * `request headers/UA > rule headers/UA > default headers/UA`.
   *
   * Multiple caller headers with the same name (e.g. `Cookie`) are preserved verbatim.
   */
  internal fun mergeHeaders(
    defaultHeaders: Map<String, String>,
    defaultUserAgent: String?,
    ruleHeaders: Map<String, String>,
    ruleUserAgent: String?,
    requestHeaders: List<Pair<String, String>>,
    requestUserAgent: String?,
  ): List<Pair<String, String>> {
    val orderedByLower = LinkedHashMap<String, MutableList<Pair<String, String>>>()

    fun putSingle(name: String, value: String) {
      orderedByLower[name.lowercase()] = mutableListOf(name to value)
    }

    for ((k, v) in defaultHeaders) {
      putSingle(k, v)
    }
    if (defaultUserAgent != null) {
      putSingle("User-Agent", defaultUserAgent)
    }

    for ((k, v) in ruleHeaders) {
      putSingle(k, v)
    }
    if (ruleUserAgent != null) {
      putSingle("User-Agent", ruleUserAgent)
    }

    // Group request headers by lowercase name so caller multi-headers (like Cookie) are preserved
    // while completely replacing any lower-precedence value for that header name.
    val requestGrouped = LinkedHashMap<String, MutableList<Pair<String, String>>>()
    for ((k, v) in requestHeaders) {
      requestGrouped.getOrPut(k.lowercase()) { mutableListOf() }.add(k to v)
    }
    for ((lower, pairs) in requestGrouped) {
      orderedByLower[lower] = pairs
    }
    if (requestUserAgent != null) {
      putSingle("User-Agent", requestUserAgent)
    }

    val result = ArrayList<Pair<String, String>>()
    for (pairs in orderedByLower.values) {
      result.addAll(pairs)
    }
    return result
  }
}
