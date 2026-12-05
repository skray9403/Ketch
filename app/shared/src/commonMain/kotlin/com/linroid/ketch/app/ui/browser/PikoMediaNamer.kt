package com.linroid.ketch.app.ui.browser

/**
 * Exact `crimera/piko` (`DownloadFileNameFormatter` + `getSubfolderName`) naming, numbering,
 * and folder location formatter for Instagram/social and web media downloads.
 *
 * - Default template: `{username}_{media_id}_{variant_suffix}` (drops trailing `_` when single)
 * - Bulk/carousel numbering: `{username}_{media_id}_1.jpg`, `{username}_{media_id}_2.jpg`, ...
 * - Folder location: `<DownloadDir>/<username>/` (exact match to Piko's username subfolder)
 */
internal object PikoMediaNamer {
  private val INVALID_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F]""")
  private val TRAILING_DOTS_SPACES = Regex("""[. ]+$""")
  private val HANDLE_IN_TITLE = Regex("""@([A-Za-z0-9._]{1,30})""")
  private val IG_STORY_URL = Regex("""instagram\.com/stories/([A-Za-z0-9._]+)/(\d+)""", RegexOption.IGNORE_CASE)
  private val IG_POST_URL = Regex("""instagram\.com/(?:p|reel|reels|tv)/([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)
  private val IG_PROFILE_URL = Regex("""instagram\.com/([A-Za-z0-9._]+)/?(?:\?|$)""", RegexOption.IGNORE_CASE)
  private val X_STATUS_URL = Regex("""(?:x|twitter)\.com/([A-Za-z0-9_]+)/status/(\d+)""", RegexOption.IGNORE_CASE)

  private val IG_RESERVED_PATHS = setOf(
    "p", "reel", "reels", "tv", "stories", "explore", "direct", "accounts", "about", "legal",
  )

  fun extractUsername(pageUrl: String?, pageTitle: String? = null): String {
    val url = pageUrl.orEmpty()
    IG_STORY_URL.find(url)?.groupValues?.getOrNull(1)?.let { return sanitizeSegment(it) }
    X_STATUS_URL.find(url)?.groupValues?.getOrNull(1)?.let { return sanitizeSegment(it) }
    IG_PROFILE_URL.find(url)?.groupValues?.getOrNull(1)?.let { candidate ->
      if (candidate.lowercase() !in IG_RESERVED_PATHS) return sanitizeSegment(candidate)
    }
    HANDLE_IN_TITLE.find(pageTitle.orEmpty())?.groupValues?.getOrNull(1)?.let {
      return sanitizeSegment(it)
    }
    val host = url
      .substringAfter("://", "")
      .substringBefore('/')
      .substringBefore(':')
      .removePrefix("www.")
      .removePrefix("m.")
      .substringBefore('.')
    return sanitizeSegment(host).ifBlank { "downloads" }
  }

  fun extractMediaId(mediaUrl: String, pageUrl: String? = null): String {
    val page = pageUrl.orEmpty()
    IG_STORY_URL.find(page)?.groupValues?.getOrNull(2)?.let { return sanitizeSegment(it) }
    IG_POST_URL.find(page)?.groupValues?.getOrNull(1)?.let { return sanitizeSegment(it) }
    X_STATUS_URL.find(page)?.groupValues?.getOrNull(2)?.let { return sanitizeSegment(it) }
    val baseName = mediaUrl
      .substringBefore('#')
      .substringBefore('?')
      .substringAfterLast('/')
      .substringBeforeLast('.')
    val cleaned = sanitizeSegment(baseName).take(32)
    return cleaned.ifBlank { mediaUrl.hashCode().toUInt().toString(16) }
  }

  /** Piko's `getSubfolderName(username)` — saves directly under `<DownloadDir>/<username>/`. */
  fun subfolderName(username: String): String = sanitizeSegment(username).ifBlank { "downloads" }

  /**
   * Formats a filename matching Piko's `DEFAULT_TEMPLATE = "{username}_{media_id}_{variant_suffix}"`.
   * When [index] is provided (1-based, for bulk/carousel items), appends `_{index}`.
   */
  fun formatFileName(
    username: String,
    mediaId: String,
    extension: String,
    index: Int? = null,
  ): String {
    val cleanUser = sanitizeSegment(username).ifBlank { "download" }
    val cleanId = sanitizeSegment(mediaId).ifBlank { "media" }
    val suffix = index?.let { "_$it" }.orEmpty()
    val ext = extension.trim().trimStart('.').lowercase().ifBlank { "jpg" }
    val stem = "${cleanUser}_${cleanId}${suffix}".take(180)
    return "$stem.$ext"
  }

  private fun sanitizeSegment(raw: String): String = raw
    .trim()
    .replace(INVALID_CHARS, "_")
    .replace(TRAILING_DOTS_SPACES, "")
    .trim('_')
}
