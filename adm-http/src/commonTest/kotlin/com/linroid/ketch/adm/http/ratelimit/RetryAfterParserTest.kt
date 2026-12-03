package com.linroid.ketch.adm.http.ratelimit

import com.linroid.ketch.adm.http.AdmHttpEngine
import com.linroid.ketch.adm.http.AdmHttpTransport
import com.linroid.ketch.adm.http.AdmRequest
import com.linroid.ketch.adm.http.AdmResponse
import com.linroid.ketch.api.KetchError
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class RetryAfterParserTest {

  @Test
  fun parsesDeltaSecondsAndClampsToMax() {
    val now = 1_700_000_000_000L
    val d1 = RetryAfterParser.parseHeader(" 45 ", nowMs = now)
    assertNotNull(d1)
    assertEquals(45_000L, d1.delayMs)
    assertEquals(now + 45_000L, d1.retryAtMs)
    assertEquals(45L, d1.retryAfterSeconds)
    assertEquals(RetryAfterSource.RETRY_AFTER_SECONDS, d1.source)

    val dZero = RetryAfterParser.parseHeader("0", nowMs = now)
    assertNotNull(dZero)
    assertEquals(0L, dZero.delayMs)
    assertEquals(0L, dZero.retryAfterSeconds)

    val dClamped = RetryAfterParser.parseHeader("999999", nowMs = now, maxRetryAfterMs = 60_000L)
    assertNotNull(dClamped)
    assertEquals(60_000L, dClamped.delayMs)
    assertEquals(60L, dClamped.retryAfterSeconds)

    assertNull(RetryAfterParser.parseHeader("-5", nowMs = now))
    assertNull(RetryAfterParser.parseHeader("not-a-date", nowMs = now))
  }

  @Test
  fun parsesHttpDateFutureAndPast() {
    // Wed, 21 Oct 2015 07:28:00 GMT == 1445412480000L
    val targetEpochMs = 1_445_412_480_000L
    val future = RetryAfterParser.parseHeader(
      rawValue = "Wed, 21 Oct 2015 07:28:00 GMT",
      nowMs = targetEpochMs - 12_500L,
    )
    assertNotNull(future)
    assertEquals(12_500L, future.delayMs)
    assertEquals(13L, future.retryAfterSeconds) // rounded up
    assertEquals(RetryAfterSource.RETRY_AFTER_HTTP_DATE, future.source)

    val past = RetryAfterParser.parseHeader(
      rawValue = "Wed, 21 Oct 2015 07:28:00 GMT",
      nowMs = targetEpochMs + 5_000L,
    )
    assertNotNull(past)
    assertEquals(0L, past.delayMs)
    assertEquals(0L, past.retryAfterSeconds)
  }

  @Test
  fun parsesRateLimitResetDeltaAndEpochWithPrecedence() {
    val now = 1_700_000_000_000L // epoch seconds: 1700000000

    val deltaResp = AdmResponse(
      status = 429,
      headers = AdmResponse.normalizeHeaders(listOf("RateLimit-Reset" to "30")),
    )
    val delta = RetryAfterParser.parseResponse(deltaResp, nowMs = now, defaultRetryAfterMs = 5_000L)
    assertNotNull(delta)
    assertEquals(30_000L, delta.delayMs)
    assertEquals(RetryAfterSource.RATE_LIMIT_RESET_DELTA, delta.source)

    val epochResp = AdmResponse(
      status = 429,
      headers = AdmResponse.normalizeHeaders(listOf("X-RateLimit-Reset" to "1700000025")),
    )
    val epoch = RetryAfterParser.parseResponse(epochResp, nowMs = now, defaultRetryAfterMs = 5_000L)
    assertNotNull(epoch)
    assertEquals(25_000L, epoch.delayMs)
    assertEquals(RetryAfterSource.RATE_LIMIT_RESET_EPOCH, epoch.source)

    val fallbackResp = AdmResponse(status = 429)
    val fallback = RetryAfterParser.parseResponse(fallbackResp, nowMs = now, defaultRetryAfterMs = 2_000L)
    assertNotNull(fallback)
    assertEquals(2_000L, fallback.delayMs)
    assertEquals(RetryAfterSource.DEFAULT_FALLBACK, fallback.source)
  }

  @Test
  fun admProbe429SurfacesHttpDateRetryAfterAndRateLimitRemaining() = runTest {
    val targetEpochMs = 1_445_412_480_000L
    val fakeNow = targetEpochMs - 15_000L

    val transport = object : AdmHttpTransport {
      override suspend fun execute(request: AdmRequest): AdmResponse = openStream(request)
      override suspend fun openStream(request: AdmRequest): AdmResponse = AdmResponse(
        status = 429,
        headers = AdmResponse.normalizeHeaders(
          listOf(
            "Retry-After" to "Wed, 21 Oct 2015 07:28:00 GMT",
            "X-RateLimit-Remaining" to "0",
          ),
        ),
        url = request.url,
      )

      override suspend fun stream(
        request: AdmRequest,
        range: LongRange?,
        onData: suspend (ByteArray) -> Unit,
      ): AdmResponse = openStream(request)
    }

    val engine = AdmHttpEngine(
      admTransport = transport,
      clock = { fakeNow },
      delayFn = {},
    )
    val view = engine.forTask("t-429") as AdmHttpEngine.TaskView

    val err = assertFailsWith<KetchError.Http> {
      view.probeAdm("https://api.example.com/blob.bin")
    }
    assertEquals(429, err.code)
    assertEquals(15L, err.retryAfterSeconds)
    assertEquals(0L, err.rateLimitRemaining)
    assertEquals(targetEpochMs, engine.hostRateLimitGate.cooldownUntilMs("api.example.com"))

    view.close()
    engine.close()
  }
}
