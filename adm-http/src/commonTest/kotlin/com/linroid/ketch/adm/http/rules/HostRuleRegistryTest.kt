package com.linroid.ketch.adm.http.rules

import com.linroid.ketch.adm.http.AdmHttpEngine
import com.linroid.ketch.adm.http.AdmHttpTransport
import com.linroid.ketch.adm.http.AdmRedirectConfig
import com.linroid.ketch.adm.http.AdmRequest
import com.linroid.ketch.adm.http.AdmResponse
import com.linroid.ketch.adm.http.probe.AdmProbeConfig
import com.linroid.ketch.adm.http.ratelimit.AdmRateLimitConfig
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HostRuleRegistryTest {

  @Test
  fun specificityPrefersExactHostThenLongerWildcardThenPathPrefixThenPriority() {
    val registry = HostRuleRegistry(
      listOf(
        HostRule(id = "wild-short", hostPattern = "*.example.com", priority = 100),
        HostRule(id = "wild-long", hostPattern = "*.cdn.example.com", priority = 1),
        HostRule(id = "exact-root", hostPattern = "edge.cdn.example.com", priority = 0),
        HostRule(id = "exact-path", hostPattern = "edge.cdn.example.com", pathPrefix = "/files", priority = 0),
        HostRule(id = "exact-path-deep", hostPattern = "edge.cdn.example.com", pathPrefix = "/files/v2", priority = 0),
      ),
    )

    assertEquals("wild-short", registry.resolve("https://media.example.com/a.bin")?.id)
    assertNull(registry.resolve("https://example.com/a.bin")) // *.example.com does not match apex
    assertEquals("wild-long", registry.resolve("https://eu.cdn.example.com/a.bin")?.id)
    assertEquals("exact-root", registry.resolve("https://edge.cdn.example.com/other")?.id)
    // Segment-aware path matching: /files must not match /files2
    assertEquals("exact-root", registry.resolve("https://edge.cdn.example.com/files2/a.bin")?.id)
    assertEquals("exact-path", registry.resolve("https://edge.cdn.example.com/files/a.bin")?.id)
    assertEquals("exact-path-deep", registry.resolve("https://edge.cdn.example.com/files/v2/a.bin")?.id)
  }

  @Test
  fun priorityAndRegistrationOrderBreakExactTies() {
    val registry = HostRuleRegistry()
    registry.register(HostRule(id = "low", hostPattern = "dl.example.com", priority = 1))
    registry.register(HostRule(id = "high", hostPattern = "dl.example.com", priority = 10))
    assertEquals("high", registry.resolve("https://dl.example.com/file.zip")?.id)

    registry.register(HostRule(id = "newer-same-priority", hostPattern = "dl.example.com", priority = 10))
    assertEquals("newer-same-priority", registry.resolve("https://dl.example.com/file.zip")?.id)
  }

  @Test
  fun versionIncrementsMonotonicallyOnlyOnMutations() {
    val registry = HostRuleRegistry()
    assertEquals(0L, registry.version)

    val v1 = registry.register(HostRule(id = "r1", hostPattern = "a.example.com"))
    assertEquals(1L, v1)
    assertEquals(1L, registry.version)

    assertFalse(registry.remove("non-existent"))
    assertEquals(1L, registry.version)

    assertTrue(registry.remove("r1"))
    assertEquals(2L, registry.version)

    registry.clear() // already empty -> no bump
    assertEquals(2L, registry.version)

    val v3 = registry.registerAll(
      listOf(
        HostRule(id = "r2", hostPattern = "b.example.com"),
        HostRule(id = "r3", hostPattern = "c.example.com"),
      ),
    )
    assertEquals(3L, v3)
    assertEquals(2, registry.snapshot().size)

    registry.clear()
    assertEquals(4L, registry.version)
    assertTrue(registry.snapshot().isEmpty())
  }

  @Test
  fun precedenceAppliesRequestOverRuleOverEngineDefaults() {
    val registry = HostRuleRegistry(
      listOf(
        HostRule(
          id = "cdn",
          hostPattern = "cdn.example.com",
          headers = mapOf(
            "X-Shared" to "from-rule",
            "X-Rule-Only" to "rule-val",
          ),
          userAgent = "RuleAgent/2.0",
          maxRedirects = 4,
          allowAuthoritativeHead = true,
          maxConcurrentRequestsPerHost = 2,
          minRequestIntervalMs = 250L,
        ),
      ),
    )

    val defaults = AdmEngineDefaults(
      headers = mapOf(
        "X-Shared" to "from-default",
        "X-Default-Only" to "default-val",
      ),
      userAgent = "DefaultAgent/1.0",
      redirectConfig = AdmRedirectConfig(maxRedirects = 10),
      probeConfig = AdmProbeConfig(allowAuthoritativeHead = false, cacheTtlMs = 60_000L),
      rateLimitConfig = AdmRateLimitConfig(maxConcurrentRequestsPerHost = 8, minHostRequestIntervalMs = 50L),
    )

    val resolved = ConfigPrecedenceResolver.resolve(
      url = "https://cdn.example.com/pkg.tar.gz",
      registry = registry,
      defaults = defaults,
      requestOverride = RequestConfigOverride(
        headers = listOf(
          "x-shared" to "from-request",
          "X-Req-Only" to "req-val",
        ),
        maxRedirects = 2,
      ),
    )

    assertEquals("cdn", resolved.matchedRuleId)
    assertEquals(2, resolved.redirectConfig.maxRedirects) // request override wins
    assertTrue(resolved.probeConfig.allowAuthoritativeHead) // rule overrides default
    assertEquals(60_000L, resolved.probeConfig.cacheTtlMs) // default fallback
    assertEquals(2, resolved.maxConcurrentRequestsPerHost) // rule overrides default
    assertEquals(250L, resolved.minRequestIntervalMs) // rule overrides default

    val headerMap = resolved.headers.associate { it.first.lowercase() to it.second }
    assertEquals("from-request", headerMap["x-shared"])
    assertEquals("rule-val", headerMap["x-rule-only"])
    assertEquals("default-val", headerMap["x-default-only"])
    assertEquals("req-val", headerMap["x-req-only"])
    assertEquals("RuleAgent/2.0", headerMap["user-agent"])
  }

  @Test
  fun registryMutationInvalidatesProbeCacheAutomatically() = runTest {
    var probeCalls = 0
    val seenUserAgents = mutableListOf<String?>()
    val transport = object : AdmHttpTransport {
      override suspend fun execute(request: AdmRequest): AdmResponse = openStream(request)
      override suspend fun openStream(request: AdmRequest): AdmResponse {
        probeCalls++
        seenUserAgents.add(request.header("user-agent"))
        return AdmResponse(
          status = 206,
          headers = AdmResponse.normalizeHeaders(
            listOf(
              "Content-Range" to "bytes 0-3/100",
              "ETag" to "\"v1\"",
            ),
          ),
          body = byteArrayOf(1, 2, 3, 4),
          url = request.url,
        )
      }

      override suspend fun stream(
        request: AdmRequest,
        range: LongRange?,
        onData: suspend (ByteArray) -> Unit,
      ): AdmResponse = AdmResponse(status = 200, url = request.url)
    }

    val registry = HostRuleRegistry()
    val engine = AdmHttpEngine(
      admTransport = transport,
      probeConfig = AdmProbeConfig(maxPrefixBytes = 4, cacheTtlMs = 60_000L),
      hostRuleRegistry = registry,
    )

    val view = engine.forTask("t1") as AdmHttpEngine.TaskView
    val r1 = view.probeAdm("https://cdn.example.com/file.bin")
    assertFalse(r1.fromCache)
    assertEquals(1, probeCalls)

    val r2 = view.probeAdm("https://cdn.example.com/file.bin")
    assertTrue(r2.fromCache)
    assertEquals(1, probeCalls)

    // Mutating HostRuleRegistry bumps ruleVersion -> automatic ProbeCache miss.
    registry.register(HostRule(id = "ua", hostPattern = "cdn.example.com", userAgent = "CustomUA/9"))
    val r3 = view.probeAdm("https://cdn.example.com/file.bin")
    assertFalse(r3.fromCache)
    assertEquals(2, probeCalls)
    assertEquals("CustomUA/9", seenUserAgents.last())
    assertNotNull(r3.metadata)

    view.close()
    engine.close()
  }
}
