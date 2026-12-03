package com.linroid.ketch.adm.http.ratelimit

import com.linroid.ketch.adm.http.AdmHttpEngine
import com.linroid.ketch.adm.http.AdmHttpTransport
import com.linroid.ketch.adm.http.AdmRequest
import com.linroid.ketch.adm.http.AdmResponse
import com.linroid.ketch.adm.http.rules.HostRule
import com.linroid.ketch.adm.http.rules.HostRuleRegistry
import com.linroid.ketch.core.engine.InactiveTaskEngineException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RateLimitGateTest {

  @Test
  fun hostCooldownFrom429DelaysOtherTasksOnSameHostOnly() = runTest {
    val now = AtomicLong(10_000L)
    val recordedDelays = mutableListOf<Long>()
    val firstCall = AtomicInteger(0)

    val transport = object : AdmHttpTransport {
      override suspend fun execute(request: AdmRequest): AdmResponse {
        val count = firstCall.incrementAndGet()
        return if (request.url.contains("cdn.example.com") && count == 1) {
          AdmResponse(
            status = 429,
            headers = AdmResponse.normalizeHeaders(listOf("Retry-After" to "5")),
            url = request.url,
          )
        } else {
          AdmResponse(status = 200, url = request.url)
        }
      }

      override suspend fun stream(
        request: AdmRequest,
        range: LongRange?,
        onData: suspend (ByteArray) -> Unit,
      ): AdmResponse = execute(request)
    }

    val engine = AdmHttpEngine(
      admTransport = transport,
      clock = { now.get() },
      delayFn = { ms ->
        recordedDelays.add(ms)
        now.addAndGet(ms)
      },
    )

    val taskA = engine.forTask("task-a") as AdmHttpEngine.TaskView
    val taskB = engine.forTask("task-b") as AdmHttpEngine.TaskView

    // Task A hits 429 Retry-After: 5 on cdn.example.com -> cooldown until 15_000ms.
    val respA = taskA.executeAdm(AdmRequest("GET", "https://cdn.example.com/a.bin"))
    assertEquals(429, respA.response.status)
    assertEquals(15_000L, engine.hostRateLimitGate.cooldownUntilMs("cdn.example.com"))

    // Task B targeting a DIFFERENT host proceeds immediately with zero delay.
    val respOther = taskB.executeAdm(AdmRequest("GET", "https://other.example.com/b.bin"))
    assertEquals(200, respOther.response.status)
    assertTrue(recordedDelays.isEmpty())

    // Task B targeting cdn.example.com waits the 5_000ms host cooldown.
    val respSame = taskB.executeAdm(AdmRequest("GET", "https://cdn.example.com/c.bin"))
    assertEquals(200, respSame.response.status)
    assertEquals(listOf(5_000L), recordedDelays)
    assertEquals(15_000L, now.get())

    taskA.close()
    taskB.close()
    engine.close()
  }

  @Test
  fun shorterCooldownNeverShortensExistingLongerCooldown() {
    val gate = HostRateLimitGate(clock = { 1_000L }, delayFn = {})
    gate.recordCooldown("cdn.example.com", 20_000L)
    gate.recordCooldown("cdn.example.com", 5_000L)
    assertEquals(20_000L, gate.cooldownUntilMs("cdn.example.com"))
    gate.close()
  }

  @Test
  fun perHostAndPerTaskConcurrencyCapsAreEnforcedAndReleased() = runTest {
    val activeHost = AtomicInteger(0)
    val maxObservedHost = AtomicInteger(0)
    val gateStarted = CompletableDeferred<Unit>()
    val releaseFirst = CompletableDeferred<Unit>()

    val transport = object : AdmHttpTransport {
      override suspend fun execute(request: AdmRequest): AdmResponse {
        val current = activeHost.incrementAndGet()
        maxObservedHost.accumulateAndGet(current, ::maxOf)
        if (!gateStarted.isCompleted) {
          gateStarted.complete(Unit)
          releaseFirst.await()
        } else {
          delay(10)
        }
        activeHost.decrementAndGet()
        return AdmResponse(status = 200, url = request.url)
      }

      override suspend fun stream(
        request: AdmRequest,
        range: LongRange?,
        onData: suspend (ByteArray) -> Unit,
      ): AdmResponse = execute(request)
    }

    val registry = HostRuleRegistry(
      listOf(
        HostRule(
          id = "strict-host",
          hostPattern = "strict.example.com",
          maxConcurrentRequestsPerHost = 1,
        ),
      ),
    )

    val engine = AdmHttpEngine(
      admTransport = transport,
      hostRuleRegistry = registry,
      rateLimitConfig = AdmRateLimitConfig(maxConcurrentRequestsPerTask = 2),
      delayFn = { delay(it) },
    )

    val taskA = engine.forTask("task-a") as AdmHttpEngine.TaskView
    val taskB = engine.forTask("task-b") as AdmHttpEngine.TaskView

    val jobA = async { taskA.executeAdm(AdmRequest("GET", "https://strict.example.com/1")) }
    gateStarted.await()
    val jobB = async { taskB.executeAdm(AdmRequest("GET", "https://strict.example.com/2")) }

    // Give jobB a chance to attempt acquiring the host gate while jobA holds it.
    delay(30)
    assertEquals(1, engine.hostRateLimitGate.inFlightCount("strict.example.com"))
    assertEquals(1, maxObservedHost.get())

    releaseFirst.complete(Unit)
    val results = awaitAll(jobA, jobB)
    assertEquals(listOf(200, 200), results.map { it.response.status })
    assertEquals(1, maxObservedHost.get())
    assertEquals(0, engine.hostRateLimitGate.inFlightCount("strict.example.com"))
    assertEquals(0, engine.taskRateLimitGate("task-a")?.inFlightCount())
    assertEquals(0, engine.taskRateLimitGate("task-b")?.inFlightCount())

    taskA.close()
    taskB.close()
    engine.close()
  }

  @Test
  fun perHostAndPerTaskPacingIntervalsSpaceDispatchesDeterministically() = runTest {
    val now = AtomicLong(1_000L)
    val dispatchTimes = mutableListOf<Long>()

    val transport = object : AdmHttpTransport {
      override suspend fun execute(request: AdmRequest): AdmResponse {
        dispatchTimes.add(now.get())
        return AdmResponse(status = 200, url = request.url)
      }

      override suspend fun stream(
        request: AdmRequest,
        range: LongRange?,
        onData: suspend (ByteArray) -> Unit,
      ): AdmResponse = execute(request)
    }

    val registry = HostRuleRegistry(
      listOf(
        HostRule(
          id = "paced",
          hostPattern = "paced.example.com",
          minRequestIntervalMs = 200L,
        ),
      ),
    )

    val engine = AdmHttpEngine(
      admTransport = transport,
      hostRuleRegistry = registry,
      clock = { now.get() },
      delayFn = { ms -> now.addAndGet(ms) },
    )

    val view = engine.forTask("paced-task") as AdmHttpEngine.TaskView
    repeat(3) { i ->
      view.executeAdm(AdmRequest("GET", "https://paced.example.com/$i"))
    }

    assertEquals(listOf(1_000L, 1_200L, 1_400L), dispatchTimes)

    view.close()
    engine.close()
  }

  @Test
  fun closingTaskWhileWaitingOnCooldownFailsFastWithoutLeakingPermits() = runTest {
    val now = AtomicLong(1_000L)
    val transport = object : AdmHttpTransport {
      override suspend fun execute(request: AdmRequest): AdmResponse = AdmResponse(status = 200, url = request.url)
      override suspend fun stream(
        request: AdmRequest,
        range: LongRange?,
        onData: suspend (ByteArray) -> Unit,
      ): AdmResponse = execute(request)
    }

    lateinit var viewRef: AdmHttpEngine.TaskView
    val engine = AdmHttpEngine(
      admTransport = transport,
      clock = { now.get() },
      delayFn = {
        // Simulate task closing while suspended in cooldown wait.
        viewRef.close()
      },
    )

    engine.hostRateLimitGate.recordCooldown("slow.example.com", 50_000L)
    viewRef = engine.forTask("closing-task") as AdmHttpEngine.TaskView

    assertFailsWith<InactiveTaskEngineException> {
      viewRef.executeAdm(AdmRequest("GET", "https://slow.example.com/item"))
    }
    assertEquals(0, engine.hostRateLimitGate.inFlightCount("slow.example.com"))

    engine.close()
  }
}
