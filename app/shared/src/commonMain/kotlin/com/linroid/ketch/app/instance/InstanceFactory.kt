package com.linroid.ketch.app.instance

import com.linroid.ketch.api.KetchApi
import com.linroid.ketch.config.TorrentSettings
import com.linroid.ketch.torrent.api.TorrentEngineSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Creates the local embedded [KetchApi] instance and wires platform torrent/network hooks.
 */
class InstanceFactory(
  val deviceName: String = "Embedded",
  val instanceId: String? = null,
  private val embeddedFactory: (() -> KetchApi)? = null,
  internal val applyTorrentSettings: (suspend (TorrentSettings) -> Unit)? = null,
  internal val trackerList: Flow<List<TrackerListStatus>>? = null,
  internal val refreshTrackerList: () -> Unit = {},
  internal val torrentEngineSettings: StateFlow<TorrentEngineSettings>? = null,
  internal val uploadNetwork: Flow<Boolean>? = null,
  internal val pauseUploads: (suspend (Boolean) -> Unit)? = null,
) {
  val hasEmbedded: Boolean get() = embeddedFactory != null

  fun createEmbedded(): LocalInstanceEntry {
    val ketch = embeddedFactory?.invoke()
      ?: throw UnsupportedOperationException("No embedded instance available")
    return LocalInstanceEntry(
      instance = ketch,
      label = deviceName,
    )
  }
}
