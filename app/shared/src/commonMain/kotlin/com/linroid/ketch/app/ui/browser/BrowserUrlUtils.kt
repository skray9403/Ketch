package com.linroid.ketch.app.ui.browser

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * A downloadable link intercepted by the in-app browser, including any session cookies,
 * referrer, and user-agent needed by the HTTP download engine (ADM or Ktor).
 */
data class BrowserDownloadCapture(
  val url: String,
  val fileName: String? = null,
  val mimeType: String? = null,
  val contentLength: Long = -1L,
  val headers: Map<String, String> = emptyMap(),
)

/** One-shot navigation command dispatched from [BrowserController] to the platform WebView. */
internal sealed interface BrowserCommand {
  data class Load(val url: String) : BrowserCommand
  data object Back : BrowserCommand
  data object Forward : BrowserCommand
  data object Reload : BrowserCommand
  data object Stop : BrowserCommand
}

/**
 * Lightweight state holder for the in-app browser. Holds only plain state and a monotonic
 * command counter so platform WebView instances never leak into common Compose code.
 */
@Stable
internal class BrowserController(initialUrl: String = "") {
  var currentUrl: String by mutableStateOf(initialUrl)
  var pageTitle: String by mutableStateOf("")
  var isLoading: Boolean by mutableStateOf(false)
  var progress: Float by mutableFloatStateOf(0f)
  var canGoBack: Boolean by mutableStateOf(false)
  var canGoForward: Boolean by mutableStateOf(false)

  var pendingCommand: BrowserCommand? by mutableStateOf(null)
    private set
  var commandSequence: Int by mutableIntStateOf(0)
    private set

  fun loadUrl(rawInput: String) {
    val normalized = normalizeBrowserInput(rawInput)
    if (normalized.isEmpty()) return
    currentUrl = normalized
    dispatch(BrowserCommand.Load(normalized))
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

  private fun dispatch(command: BrowserCommand) {
    pendingCommand = command
    commandSequence++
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
internal fun isDirectDownloadUrl(url: String): Boolean {
  val trimmed = url.trim()
  val lower = trimmed.lowercase()
  if (lower.startsWith("magnet:")) return true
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
  ".torrent", ".mp4", ".mkv", ".webm", ".mp3", ".flac", ".pdf", ".bin",
)
