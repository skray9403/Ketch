package com.linroid.ketch.adm.http

import com.linroid.ketch.adm.http.probe.AdmProbeConfig
import com.linroid.ketch.adm.http.ratelimit.AdmRateLimitConfig
import com.linroid.ketch.adm.http.rules.HostRule
import com.linroid.ketch.adm.http.rules.HostRuleRegistry
import com.linroid.ketch.api.KetchError
import com.linroid.ketch.api.UnsatisfiedRangeResponse
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UrlConnectionAdmTransportIntegrationTest {

  private lateinit var server: HttpServer
  private lateinit var baseUrl: String

  @BeforeTest
  fun setUp() {
    server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.start()
    baseUrl = "http://127.0.0.1:${server.address.port}"
  }

  @AfterTest
  fun tearDown() {
    server.stop(0)
  }

  @Test
  fun preservesMultiValuedSetCookiesAcrossRedirectsAndAppliesHostRuleUserAgent() = runTest {
    val observedCookies = mutableListOf<String?>()
    val observedUserAgents = mutableListOf<String?>()

    server.createContext("/start") { ex ->
      ex.responseHeaders.add("Set-Cookie", "a=1; Path=/")
      ex.responseHeaders.add("Set-Cookie", "b=2; Path=/; HttpOnly")
      ex.responseHeaders.add("Location", "/final")
      ex.sendResponseHeaders(302, -1)
      ex.close()
    }
    server.createContext("/final") { ex ->
      observedCookies.add(ex.requestHeaders.getFirst("Cookie"))
      observedUserAgents.add(ex.requestHeaders.getFirst("User-Agent"))
      val body = "hello-final".toByteArray()
      ex.sendResponseHeaders(200, body.size.toLong())
      ex.responseBody.use { it.write(body) }
    }

    val registry = HostRuleRegistry(
      listOf(
        HostRule(id = "local", hostPattern = "127.0.0.1", userAgent = "KetchAdm/1.0"),
      ),
    )
    val engine = AdmHttpEngine(
      admTransport = UrlConnectionAdmTransport(),
      hostRuleRegistry = registry,
    )
    val view = engine.forTask("redirect-task")

    val reply = view.request("GET", "$baseUrl/start")
    assertEquals(200, reply.status)
    assertEquals("$baseUrl/final", reply.url)
    assertEquals("hello-final", reply.body.decodeToString())
    assertEquals(listOf<String?>("a=1; b=2"), observedCookies)
    assertEquals(listOf<String?>("KetchAdm/1.0"), observedUserAgents)

    view.close()
    engine.close()
  }

  @Test
  fun probes206RangeStreamsAndCachesMetadataUntilRuleMutation() = runTest {
    val payload = ByteArray(1024) { (it % 251).toByte() }
    val hits = AtomicInteger(0)

    server.createContext("/range.bin") { ex ->
      hits.incrementAndGet()
      val rangeHeader = ex.requestHeaders.getFirst("Range")
      assertNotNull(rangeHeader)
      val match = Regex("""bytes=(\d+)-(\d+)""").matchEntire(rangeHeader)
      assertNotNull(match)
      val start = match.groupValues[1].toInt()
      val end = minOf(match.groupValues[2].toInt(), payload.size - 1)
      val slice = payload.copyOfRange(start, end + 1)
      ex.responseHeaders.add("Content-Range", "bytes $start-$end/${payload.size}")
      ex.responseHeaders.add("ETag", "\"etag-1\"")
      ex.sendResponseHeaders(206, slice.size.toLong())
      ex.responseBody.use { it.write(slice) }
    }

    val registry = HostRuleRegistry()
    val engine = AdmHttpEngine(
      admTransport = UrlConnectionAdmTransport(),
      probeConfig = AdmProbeConfig(maxPrefixBytes = 64, cacheTtlMs = 60_000L),
      hostRuleRegistry = registry,
    )
    val view = engine.forTask("probe-206") as AdmHttpEngine.TaskView

    val first = view.probeAdm("$baseUrl/range.bin")
    assertFalse(first.fromCache)
    assertNull(first.webPageProbe)
    assertTrue(first.metadata.supportsRanges)
    assertEquals(1024L, first.metadata.totalBytes)
    assertEquals(1, hits.get())

    val second = view.probeAdm("$baseUrl/range.bin")
    assertTrue(second.fromCache)
    assertEquals(1, hits.get())

    // Mutate host rules -> ProbeCache invalidates automatically.
    registry.register(HostRule(id = "bump", hostPattern = "127.0.0.1", headers = mapOf("X-Test" to "1")))
    val third = view.probeAdm("$baseUrl/range.bin")
    assertFalse(third.fromCache)
    assertEquals(2, hits.get())

    // Verify ranged download streams exact byte range.
    val downloaded = ByteArrayOutputStream()
    view.download("$baseUrl/range.bin", 100L..199L) { chunk -> downloaded.write(chunk) }
    assertContentEquals(payload.copyOfRange(100, 200), downloaded.toByteArray())

    view.close()
    engine.close()
  }

  @Test
  fun probes200RangeIgnoredAndStreamsPrefixPlusRemainderViaWebPageProbe() = runTest {
    val payload = ByteArray(2048) { ((it * 7) % 256).toByte() }
    val hits = AtomicInteger(0)

    server.createContext("/norange.html") { ex ->
      hits.incrementAndGet()
      ex.responseHeaders.add("Content-Type", "text/html")
      ex.sendResponseHeaders(200, payload.size.toLong())
      ex.responseBody.use { it.write(payload) }
    }

    val engine = AdmHttpEngine(
      admTransport = UrlConnectionAdmTransport(),
      probeConfig = AdmProbeConfig(maxPrefixBytes = 128, cacheTtlMs = 60_000L),
    )
    val view = engine.forTask("probe-200") as AdmHttpEngine.TaskView

    val result = view.probeAdm("$baseUrl/norange.html")
    assertFalse(result.metadata.supportsRanges)
    assertEquals(2048L, result.metadata.totalBytes)
    val handoff = assertNotNull(result.webPageProbe)

    val answer = handoff.readAnswer()
    assertContentEquals(payload, answer.body)
    assertEquals(1, hits.get()) // single HTTP request for both probe and full body

    view.close()
    engine.close()
  }

  @Test
  fun surfaces416UnsatisfiedRangeAnd429RetryAfterWithHostCooldown() = runTest {
    val now = AtomicLong(100_000L)
    val recordedDelays = mutableListOf<Long>()
    val rateLimitHits = AtomicInteger(0)

    server.createContext("/unsatisfied") { ex ->
      ex.responseHeaders.add("Content-Range", "bytes */512")
      ex.responseHeaders.add("ETag", "\"e416\"")
      ex.sendResponseHeaders(416, -1)
      ex.close()
    }
    server.createContext("/throttled") { ex ->
      if (rateLimitHits.incrementAndGet() == 1) {
        ex.responseHeaders.add("Retry-After", "3")
        ex.responseHeaders.add("X-RateLimit-Remaining", "0")
        ex.sendResponseHeaders(429, -1)
        ex.close()
      } else {
        val body = "ok-after-cooldown".toByteArray()
        ex.sendResponseHeaders(200, body.size.toLong())
        ex.responseBody.use { it.write(body) }
      }
    }

    val engine = AdmHttpEngine(
      admTransport = UrlConnectionAdmTransport(),
      clock = { now.get() },
      rateLimitConfig = AdmRateLimitConfig(respectRetryAfter = true),
      delayFn = { ms ->
        recordedDelays.add(ms)
        now.addAndGet(ms)
      },
    )
    val taskA = engine.forTask("t-err-a")
    val taskB = engine.forTask("t-err-b")

    val err416 = assertFailsWith<KetchError.Http> {
      taskA.download("$baseUrl/unsatisfied", 1000L..2000L) {}
    }
    assertEquals(416, err416.code)
    val cause = err416.cause as? UnsatisfiedRangeResponse
    assertNotNull(cause)
    assertEquals(512L, cause.totalBytes)
    assertEquals("\"e416\"", cause.etag)

    val err429 = assertFailsWith<KetchError.Http> {
      taskA.download("$baseUrl/throttled", null) {}
    }
    assertEquals(429, err429.code)
    assertEquals(3L, err429.retryAfterSeconds)
    assertEquals(0L, err429.rateLimitRemaining)

    // Task B targeting the same host waits the 3s cooldown before succeeding.
    val out = ByteArrayOutputStream()
    taskB.download("$baseUrl/throttled", null) { out.write(it) }
    assertEquals("ok-after-cooldown", out.toByteArray().decodeToString())
    assertEquals(listOf(3_000L), recordedDelays)

    taskA.close()
    taskB.close()
    engine.close()
  }
}
