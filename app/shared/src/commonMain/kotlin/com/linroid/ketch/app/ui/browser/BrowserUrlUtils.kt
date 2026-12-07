package com.linroid.ketch.app.ui.browser

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Minimum size threshold (50 MiB) used when "Only capture > 50 MB" mode is active. */
internal const val AUTO_REDIRECT_MIN_BYTES: Long = 50L * 1024L * 1024L

/**
 * A downloadable link intercepted by the in-app browser, including any session cookies,
 * referrer, and user-agent needed by the HTTP download engine.
 */
data class BrowserDownloadCapture(
  val url: String,
  val fileName: String? = null,
  val mimeType: String? = null,
  val contentLength: Long = -1L,
  val headers: Map<String, String> = emptyMap(),
  val subfolder: String? = null,
  val posterUrl: String? = null,
)

/** Kind of media element detected on the current web page. */
internal enum class BrowserMediaKind {
  Video,
  Image,
}

/** A picture or video discovered on the active page for one-tap download. */
internal data class BrowserMediaItem(
  val url: String,
  val kind: BrowserMediaKind,
  val fileName: String? = null,
  val posterUrl: String? = null,
)

/** A single tab in the Chrome-style multi-tab browser. */
internal data class BrowserTab(
  val id: Int,
  val url: String = "",
  val title: String = "",
)

/** One-shot navigation command dispatched from [BrowserController] to the platform WebView. */
internal sealed interface BrowserCommand {
  data class Load(val url: String) : BrowserCommand
  data object Back : BrowserCommand
  data object Forward : BrowserCommand
  data object Reload : BrowserCommand
  data object Stop : BrowserCommand
  data class SetDesktopMode(val enabled: Boolean) : BrowserCommand
  data class SetTapMediaMode(val enabled: Boolean) : BrowserCommand
  data object ScanPageMedia : BrowserCommand
}

/**
 * Lightweight state holder for the Chrome-style in-app browser. Holds multi-tab state,
 * desktop-site preference, optional 50 MB interception threshold, one-tap picture/video
 * download mode, detected page media, and a monotonic command counter so platform WebView
 * instances never leak into common Compose code.
 */
@Stable
internal class BrowserController(initialUrl: String = "") {
  private var nextTabId: Int = 2

  var tabs: List<BrowserTab> by mutableStateOf(listOf(BrowserTab(id = 1, url = initialUrl)))
    private set
  var activeTabId: Int by mutableIntStateOf(1)
    private set

  var currentUrl: String by mutableStateOf(initialUrl)
  var pageTitle: String by mutableStateOf("")
  var isLoading: Boolean by mutableStateOf(false)
  var isPageVisible: Boolean by mutableStateOf(initialUrl.isEmpty())
  var progress: Float by mutableFloatStateOf(0f)
  var canGoBack: Boolean by mutableStateOf(false)
  var canGoForward: Boolean by mutableStateOf(false)
  var desktopMode: Boolean by mutableStateOf(false)
    private set
  var onlyLargeDownloads: Boolean by mutableStateOf(false)
    private set
  var tapMediaToDownload: Boolean by mutableStateOf(true)
    private set
  /** Default mode for 30s stories/videos: save as high-res image (poster/frame) instead of MP4. */
  var videoAsImageDefault: Boolean by mutableStateOf(true)
  /** Opened when user long-presses media or the Media badge for bulk selection. */
  var bulkSheetRequested: Boolean by mutableStateOf(false)
  /** Video tapped while in image-default mode: offers 1-tap Image vs Video choice. */
  var pendingVideoChoice: BrowserMediaItem? by mutableStateOf(null)
  var detectedMedia: List<BrowserMediaItem> by mutableStateOf(emptyList())

  /** Active minimum byte size for automatic download interception (`0L` captures all). */
  val minInterceptBytes: Long
    get() = if (onlyLargeDownloads) AUTO_REDIRECT_MIN_BYTES else 0L

  var pendingCommand: BrowserCommand? by mutableStateOf(null)
    private set
  var commandSequence: Int by mutableIntStateOf(0)
    private set

  fun loadUrl(rawInput: String) {
    val normalized = normalizeBrowserInput(rawInput)
    if (normalized.isEmpty()) return
    currentUrl = normalized
    isLoading = true
    isPageVisible = false
    progress = 0.08f
    detectedMedia = emptyList()
    updateActiveTab(url = normalized, title = pageTitle)
    dispatch(BrowserCommand.Load(normalized))
  }

  fun goHome() {
    currentUrl = ""
    pageTitle = ""
    isLoading = false
    isPageVisible = true
    progress = 0f
    canGoBack = false
    canGoForward = false
    detectedMedia = emptyList()
    updateActiveTab(url = "", title = "")
    dispatch(BrowserCommand.Stop)
  }

  fun addDetectedMedia(item: BrowserMediaItem) {
    if (detectedMedia.any { it.url == item.url }) return
    detectedMedia = (listOf(item) + detectedMedia).take(40)
  }

  fun goBack() {
    if (canGoBack) dispatch(BrowserCommand.Back)
  }

  fun goForward() {
    if (canGoForward) dispatch(BrowserCommand.Forward)
  }

  fun reload() {
    if (currentUrl.isNotEmpty()) dispatch(BrowserCommand.Reload)
  }

  fun stop() {
    dispatch(BrowserCommand.Stop)
  }

  fun toggleDesktopMode() {
    desktopMode = !desktopMode
    dispatch(BrowserCommand.SetDesktopMode(desktopMode))
  }

  fun toggleOnlyLargeDownloads() {
    onlyLargeDownloads = !onlyLargeDownloads
  }

  fun toggleTapMediaToDownload() {
    tapMediaToDownload = !tapMediaToDownload
    dispatch(BrowserCommand.SetTapMediaMode(tapMediaToDownload))
  }

  fun scanPageMedia() {
    if (currentUrl.isNotEmpty()) dispatch(BrowserCommand.ScanPageMedia)
  }

  fun newTab(initialUrl: String = "") {
    val normalized = if (initialUrl.isBlank()) "" else normalizeBrowserInput(initialUrl)
    val tab = BrowserTab(id = nextTabId++, url = normalized)
    tabs = tabs + tab
    selectTab(tab.id)
  }

  fun selectTab(tabId: Int) {
    val tab = tabs.firstOrNull { it.id == tabId } ?: return
    activeTabId = tab.id
    currentUrl = tab.url
    pageTitle = tab.title
    isLoading = tab.url.isNotEmpty()
    isPageVisible = tab.url.isEmpty()
    progress = if (tab.url.isNotEmpty()) 0.08f else 0f
    canGoBack = false
    canGoForward = false
    detectedMedia = emptyList()
    if (tab.url.isNotEmpty()) {
      dispatch(BrowserCommand.Load(tab.url))
    } else {
      dispatch(BrowserCommand.Stop)
    }
  }

  fun closeTab(tabId: Int) {
    if (tabs.size <= 1) {
      goHome()
      return
    }
    val idx = tabs.indexOfFirst { it.id == tabId }
    if (idx < 0) return
    val remaining = tabs.filterNot { it.id == tabId }
    tabs = remaining
    if (activeTabId == tabId) {
      val fallback = remaining[idx.coerceAtMost(remaining.lastIndex)]
      selectTab(fallback.id)
    }
  }

  fun updateActiveTab(url: String = currentUrl, title: String = pageTitle) {
    tabs = tabs.map { tab ->
      if (tab.id == activeTabId) tab.copy(url = url, title = title) else tab
    }
  }

  private fun dispatch(command: BrowserCommand) {
    pendingCommand = command
    commandSequence++
  }
}

/**
 * Returns true when a browser download of [contentLength] bytes should be routed into Ketch
 * given [minInterceptBytes]. Unknown lengths (`<= 0`) are always captured so file hosts that
 * omit `Content-Length` still route into Ketch.
 */
internal fun shouldInterceptDownload(contentLength: Long, minInterceptBytes: Long): Boolean {
  if (minInterceptBytes <= 0L) return true
  if (contentLength <= 0L) return true
  return contentLength >= minInterceptBytes
}

/**
 * Formats [url] the way Chrome displays it in an unfocused omnibar: strips `https://`, `http://`,
 * `www.`, and a bare trailing slash while keeping meaningful paths visible.
 */
internal fun displayHostOrUrl(url: String): String {
  val trimmed = url.trim()
  if (trimmed.isEmpty()) return ""
  val noScheme = trimmed
    .removePrefix("https://")
    .removePrefix("http://")
    .removePrefix("www.")
  return if (noScheme.count { it == '/' } == 1 && noScheme.endsWith('/')) {
    noScheme.dropLast(1)
  } else {
    noScheme
  }
}

/**
 * Normalizes user input from the address bar into a navigable URL.
 *
 * Explicit `http://`, `https://`, `ftp://`, or `magnet:` inputs pass through unchanged.
 * Bare hostnames (such as `f-droid.org` or `localhost:8080`) receive `https://` (or `http://`
 * for `localhost`), and multi-word or non-host queries fall back to a lightweight DuckDuckGo
 * search URL.
 */
internal fun normalizeBrowserInput(raw: String): String {
  val trimmed = raw.trim()
  if (trimmed.isEmpty()) return ""
  val lower = trimmed.lowercase()
  if (
    lower.startsWith("https://") ||
    lower.startsWith("http://") ||
    lower.startsWith("ftp://") ||
    lower.startsWith("magnet:")
  ) {
    return trimmed
  }
  val hasSpace = trimmed.any { it.isWhitespace() }
  if (!hasSpace && (lower == "localhost" || lower.startsWith("localhost:") || lower.startsWith("localhost/"))) {
    return "http://$trimmed"
  }
  if (!hasSpace && '.' in trimmed && !trimmed.startsWith('.') && !trimmed.endsWith('.')) {
    return "https://$trimmed"
  }
  return "https://duckduckgo.com/?q=${percentEncodeQuery(trimmed)}"
}

/** Returns true when [url] points to a magnet link or a common downloadable file extension. */
fun isDirectDownloadUrl(url: String): Boolean {
  val trimmed = url.trim()
  val lower = trimmed.lowercase()
  if (lower.startsWith("magnet:")) return true
  val query = lower.substringAfter('?', "").substringBefore('#')
  if (query.contains("dl=1") || query.contains("download=1") || query.contains("export=download") ||
    query.contains("response-content-disposition=attachment")
  ) {
    return true
  }
  if (lower.contains("drive.usercontent.google.com/download")) return true
  val withoutFragment = lower.substringBefore('#').substringBefore('?')
  return DIRECT_DOWNLOAD_EXTENSIONS.any { ext -> withoutFragment.endsWith(ext) }
}

/** Extracts a suggested filename from a `Content-Disposition` header or the URL path. */
internal fun guessDownloadFileName(url: String, contentDisposition: String? = null): String? {
  if (!contentDisposition.isNullOrBlank()) {
    val quoted = CONTENT_DISPOSITION_QUOTED.find(contentDisposition)?.groupValues?.getOrNull(1)
    if (!quoted.isNullOrBlank()) return quoted.substringAfterLast('/').substringAfterLast('\\')
    val bare = CONTENT_DISPOSITION_BARE.find(contentDisposition)?.groupValues?.getOrNull(1)?.trim()
    if (!bare.isNullOrBlank()) return bare.substringAfterLast('/').substringAfterLast('\\')
  }
  val path = url.substringBefore('#').substringBefore('?').trimEnd('/')
  val candidate = path.substringAfterLast('/', "")
  if (candidate.isBlank() || '.' !in candidate) return null
  return candidate
}

private fun percentEncodeQuery(value: String): String {
  val sb = StringBuilder(value.length + 12)
  for (byte in value.encodeToByteArray()) {
    val c = byte.toInt() and 0xFF
    val isSafe =
      (c in 'a'.code..'z'.code) ||
        (c in 'A'.code..'Z'.code) ||
        (c in '0'.code..'9'.code) ||
        c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code
    when {
      isSafe -> sb.append(c.toChar())
      c == ' '.code -> sb.append('+')
      else -> {
        sb.append('%')
        sb.append(HEX_DIGITS[c ushr 4])
        sb.append(HEX_DIGITS[c and 0x0F])
      }
    }
  }
  return sb.toString()
}

private const val HEX_DIGITS = "0123456789ABCDEF"

private val CONTENT_DISPOSITION_QUOTED = Regex("""filename\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
private val CONTENT_DISPOSITION_BARE = Regex("""filename\s*=\s*([^;\r\n]+)""", RegexOption.IGNORE_CASE)

private val DIRECT_DOWNLOAD_EXTENSIONS = listOf(
  ".apk", ".apks", ".xapk", ".aab",
  ".zip", ".tar.gz", ".tar.xz", ".tar.zst", ".tar.bz2", ".tgz", ".7z", ".rar",
  ".iso", ".img", ".dmg", ".exe", ".msi", ".deb", ".rpm", ".appimage",
  ".torrent", ".mp4", ".mkv", ".webm", ".mov", ".m4v",
  ".jpg", ".jpeg", ".png", ".webp", ".gif", ".avif", ".heic",
  ".mp3", ".flac", ".m4a", ".wav", ".ogg", ".opus",
  ".pdf", ".epub", ".csv", ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx", ".bin",
)
