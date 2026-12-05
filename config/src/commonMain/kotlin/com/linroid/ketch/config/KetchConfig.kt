package com.linroid.ketch.config

import com.linroid.ketch.api.DownloadConfig
import com.linroid.ketch.api.Proxy
import com.linroid.ketch.api.ProxyAddress
import com.linroid.ketch.api.SpeedSettings
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Shared configuration for Ketch apps and CLI.
 *
 * @property name user-visible name for this instance.
 *   When `null`, the app falls back to the platform default
 *   (e.g. device model on Android, hostname on desktop).
 * @property server server-mode settings (host, port, auth).
 * @property download download engine settings.
 * @property remotes pre-configured remote server connections.
 * @property ai AI resource discovery settings.
 * @property appearance app look and feel settings.
 * @property torrent BitTorrent engine settings.
 * @property speed speed modes and rules of the engine that runs this directory's downloads.
 * @property ui app UI state remembered between launches.
 * @property desktop desktop app window and startup behavior.
 * @property notifications which activity the apps report.
 * @property integration operating system integration of the desktop app.
 * @property power whether the apps keep the system awake while downloading.
 * @property hooks commands and webhooks run on download events, only ever read from this file.
 */

/**
 * HTTP engine implementation used for downloads.
 *
 * Unknown values fall back to [Ktor] for forward-compatible config loading.
 */
@Serializable(with = HttpEngineBackendSerializer::class)
enum class HttpEngineBackend(val id: String) {
  Ktor(id = "ktor"),
  Adm(id = "adm"),
}

internal object HttpEngineBackendSerializer : KSerializer<HttpEngineBackend> {
  override val descriptor: SerialDescriptor =
    PrimitiveSerialDescriptor("com.linroid.ketch.config.HttpEngineBackend", PrimitiveKind.STRING)

  override fun serialize(encoder: Encoder, value: HttpEngineBackend) {
    encoder.encodeString(value.id)
  }

  override fun deserialize(decoder: Decoder): HttpEngineBackend {
    val id = decoder.decodeString().trim().lowercase()
    return HttpEngineBackend.entries.firstOrNull { it.id == id } ?: HttpEngineBackend.Ktor
  }
}

@Serializable
data class KetchConfig(
  val name: String? = null,
  val server: ServerConfig = ServerConfig(),
  val download: DownloadConfig = DownloadConfig(),
  val remotes: List<RemoteConfig> = emptyList(),
  val ai: AiSettings = AiSettings(),
  val appearance: AppearanceConfig = AppearanceConfig(),
  val torrent: TorrentSettings = TorrentSettings(),
  val speed: SpeedSettings = SpeedSettings(),
  val ui: UiPreferences = UiPreferences(),
  val desktop: DesktopSettings = DesktopSettings(),
  val notifications: NotificationSettings = NotificationSettings(),
  val integration: IntegrationSettings = IntegrationSettings(),
  val power: PowerSettings = PowerSettings(),
  val hooks: List<HookConfig> = emptyList(),
  val httpEngine: HttpEngineBackend = HttpEngineBackend.Ktor,
) {
  /**
   * The proxy torrents go through: the manual one of `[download.proxy]` while
   * `[torrent] useProxy` is on, else `null`, for direct connections.
   */
  val torrentProxy: ProxyAddress?
    get() = (download.proxy as? Proxy.Manual)?.address?.takeIf { torrent.useProxy }

  companion object {
    /**
     * What runs in place of a config file that cannot be read: the defaults, except that
     * torrents upload nothing, as the file may have turned uploading off and the defaults turn
     * it on. The user turns it on again in the settings, which saves a readable file.
     */
    val Unreadable: KetchConfig = KetchConfig(
      torrent = TorrentSettings(upload = TorrentUploadMode.Off),
    )
  }
}
