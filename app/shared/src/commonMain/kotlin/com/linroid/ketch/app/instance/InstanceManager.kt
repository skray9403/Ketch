package com.linroid.ketch.app.instance

import com.linroid.ketch.api.DownloadConfig
import com.linroid.ketch.api.DownloadRequest
import com.linroid.ketch.api.DownloadTask
import com.linroid.ketch.api.KetchApi
import com.linroid.ketch.api.KetchFeatures
import com.linroid.ketch.api.KetchStatus
import com.linroid.ketch.api.ResolveInput
import com.linroid.ketch.api.ResolvedSource
import com.linroid.ketch.api.log.KetchLogger
import com.linroid.ketch.api.log.describeCauses
import com.linroid.ketch.config.ConfigStore
import com.linroid.ketch.config.TorrentSettings
import com.linroid.ketch.torrent.api.TorrentEngineSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext

/**
 * Manages the single local [LocalInstanceEntry] bound directly to the embedded [KetchApi].
 */
class InstanceManager(
  private val factory: InstanceFactory,
  val configStore: ConfigStore? = null,
  context: CoroutineContext = Dispatchers.Default,
) {
  private val log = KetchLogger("InstanceManager")
  private val scope = CoroutineScope(context + SupervisorJob(context[Job]))

  val localEntry: LocalInstanceEntry? =
    if (factory.hasEmbedded) factory.createEmbedded() else null

  val embedded: KetchApi? get() = localEntry?.instance

  val instanceId: String? get() = factory.instanceId

  private val _activeInstance = MutableStateFlow<InstanceEntry?>(localEntry)
  val activeInstance: StateFlow<InstanceEntry?> = _activeInstance.asStateFlow()

  private val _activeApi = MutableStateFlow(localEntry?.instance ?: DisconnectedApi)
  val activeApi: StateFlow<KetchApi> = _activeApi.asStateFlow()

  val followsUploadNetwork: Boolean =
    localEntry != null && factory.uploadNetwork != null && factory.pauseUploads != null

  private val torrentSettings = MutableStateFlow(TorrentSettings())

  val trackerList: Flow<List<TrackerListStatus>>?
    get() = factory.trackerList

  val torrentEngineSettings: StateFlow<TorrentEngineSettings>?
    get() = factory.torrentEngineSettings

  init {
    if (configStore != null) {
      try {
        torrentSettings.value = configStore.load().torrent
      } catch (e: Exception) {
        log.w { "Couldn't read initial torrent settings: ${e.describeCauses()}" }
      }
    }
    if (followsUploadNetwork) {
      val uploadNetwork = checkNotNull(factory.uploadNetwork)
      val pauseUploads = checkNotNull(factory.pauseUploads)
      scope.launch {
        combine(torrentSettings, uploadNetwork) { settings, unmetered ->
          uploadsPaused(settings, unmetered)
        }.collectLatest { paused ->
          try {
            pauseUploads(paused)
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            log.w { "Couldn't update torrent upload state: ${e.describeCauses()}" }
          }
        }
      }
    }
  }

  fun refreshTrackerList() {
    factory.refreshTrackerList()
  }

  suspend fun applyTorrentSettings(settings: TorrentSettings) {
    torrentSettings.value = settings
    factory.applyTorrentSettings?.invoke(settings)
  }

  suspend fun saveDownloadConfig(config: DownloadConfig) {
    val store = configStore ?: return
    try {
      store.save(store.load().copy(download = config))
    } catch (e: Exception) {
      log.w { "Couldn't save download config: ${e.describeCauses()}" }
    }
  }

  fun close() {
    scope.cancel()
    localEntry?.instance?.close()
  }
}

private object DisconnectedApi : KetchApi {
  override val tasks: StateFlow<List<DownloadTask>> = MutableStateFlow(emptyList())
  override val status: StateFlow<KetchStatus> = MutableStateFlow(KetchStatus())
  override suspend fun add(request: DownloadRequest): DownloadTask =
    throw UnsupportedOperationException("No local engine available")
  override suspend fun pause(taskId: String) {}
  override suspend fun resume(taskId: String) {}
  override suspend fun cancel(taskId: String) {}
  override suspend fun remove(taskId: String, deleteFiles: Boolean) {}
  override suspend fun retry(taskId: String) {}
  override suspend fun rename(taskId: String, fileName: String) {}
  override suspend fun resolve(input: ResolveInput): ResolvedSource =
    throw UnsupportedOperationException("No local engine available")
  override suspend fun getConfig(): DownloadConfig = DownloadConfig()
  override suspend fun updateConfig(config: DownloadConfig) {}
  override suspend fun features(): KetchFeatures = KetchFeatures()
  override fun close() {}
}
