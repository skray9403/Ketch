package com.linroid.ketch.app.state

import com.linroid.ketch.api.DownloadState
import com.linroid.ketch.api.DownloadTask
import com.linroid.ketch.api.KetchFeatures
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.sample
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * What keeps the Android download service in the foreground, and what its ongoing
 * notification reports.
 */
data class ForegroundStatus(
  val downloading: Int = 0,
  val queued: Int = 0,
  val starting: Int = 0,
) {
  val isRequired: Boolean
    get() = downloading > 0 || queued > 0 || starting > 0

  val keepsAwake: Boolean
    get() = downloading > 0 || queued > 0 || starting > 0
}

object ForegroundPolicy {
  val samplePeriod: Duration = 1.seconds

  fun evaluate(
    states: List<DownloadState>,
    starting: Int = 0,
  ): ForegroundStatus = ForegroundStatus(
    downloading = states.count { it is DownloadState.Downloading },
    queued = states.count { it.waitsInQueue } - starting,
    starting = starting,
  )

  @OptIn(FlowPreview::class)
  fun observe(
    tasks: Flow<List<DownloadTask>>,
    features: Set<String> = KetchFeatures.ALL,
  ): Flow<ForegroundStatus> = statuses(tasks, features)
    .sample(samplePeriod)
    .distinctUntilChanged()

  @OptIn(ExperimentalCoroutinesApi::class)
  fun statuses(
    tasks: Flow<List<DownloadTask>>,
    features: Set<String> = KetchFeatures.ALL,
  ): Flow<ForegroundStatus> {
    val samples = tasks.flatMapLatest { list ->
      if (list.isEmpty()) {
        flowOf(emptyList())
      } else {
        combine(list.map { task -> combine(task.state, task.queuePosition, ::Pair) }) {
          it.toList()
        }
      }
    }
    return samples.map { taskSamples ->
      evaluate(
        states = taskSamples.map { it.first },
        starting = taskSamples.count { (state, position) -> state.isStarting(position, features) },
      )
    }.distinctUntilChanged()
  }
}
