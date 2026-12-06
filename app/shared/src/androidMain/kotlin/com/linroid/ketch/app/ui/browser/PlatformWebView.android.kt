package com.linroid.ketch.app.ui.browser

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.media.MediaScannerConnection
import android.os.Environment
import android.util.Base64
import android.webkit.JavascriptInterface
import android.widget.Toast
import java.io.File
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import com.linroid.ketch.app.theme.KetchTheme

private const val DESKTOP_CHROME_UA =
  "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

private const val JS_BRIDGE_NAME = "KetchMediaBridge"

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal actual fun PlatformWebView(
  controller: BrowserController,
  onDownloadCaptured: (BrowserDownloadCapture) -> Unit,
  modifier: Modifier,
) {
  val latestOnCapture by rememberUpdatedState(onDownloadCaptured)
  var lastHandledSeq by remember(controller) { mutableIntStateOf(controller.commandSequence) }
  val mobileUaHolder = remember { arrayOf<String?>(null) }
  val canvasArgb = KetchTheme.colors.canvas.toArgb()

  AndroidView(
    modifier = modifier,
    factory = { context ->
      WebView(context).apply {
        setBackgroundColor(canvasArgb)
        mobileUaHolder[0] = settings.userAgentString
        settings.apply {
          javaScriptEnabled = true
          domStorageEnabled = true
          useWideViewPort = true
          loadWithOverviewMode = true
          setSupportZoom(true)
          builtInZoomControls = true
          displayZoomControls = false
          cacheMode = WebSettings.LOAD_DEFAULT
          mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
          mediaPlaybackRequiresUserGesture = true
          setGeolocationEnabled(false)
          if (controller.desktopMode) {
            userAgentString = DESKTOP_CHROME_UA
          }
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

        val webViewRef = this
        addJavascriptInterface(
          object {
            @JavascriptInterface
            fun onMediaTapped(url: String?, kind: String?, posterUrl: String?) {
              val clean = url?.trim().orEmpty()
              val cleanPoster = posterUrl?.trim()?.takeIf {
                it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
              }
              val isVideo = kind == "video"
              val useImage = isVideo && controller.videoAsImageDefault && cleanPoster != null
              val targetUrl = if (useImage) cleanPoster!! else clean
              if (!targetUrl.startsWith("http://", ignoreCase = true) &&
                !targetUrl.startsWith("https://", ignoreCase = true)
              ) {
                return
              }
              webViewRef.post {
                val username = PikoMediaNamer.extractUsername(webViewRef.url, webViewRef.title)
                val mediaId = PikoMediaNamer.extractMediaId(targetUrl, webViewRef.url)
                val ext = if (useImage || !isVideo) "jpg" else "mp4"
                val pikoName = PikoMediaNamer.formatFileName(username, mediaId, ext)
                val subfolder = PikoMediaNamer.subfolderName(username)
                val mime = if (ext == "jpg") "image/jpeg" else "video/mp4"
                latestOnCapture(
                  buildCapture(
                    url = targetUrl,
                    referer = webViewRef.url,
                    userAgent = webViewRef.settings.userAgentString,
                    contentDisposition = null,
                    mimeType = mime,
                    contentLength = -1L,
                  ).copy(
                    fileName = pikoName,
                    subfolder = subfolder,
                    posterUrl = cleanPoster,
                  ),
                )
              }
            }

            @JavascriptInterface
            fun onVideoFrameCaptured(dataUrl: String?) {
              val raw = dataUrl?.substringAfter("base64,", "").orEmpty()
              if (raw.isBlank()) return
              webViewRef.post {
                runCatching {
                  val bytes = Base64.decode(raw, Base64.DEFAULT)
                  val username = PikoMediaNamer.extractUsername(webViewRef.url, webViewRef.title)
                  val mediaId = PikoMediaNamer.extractMediaId(webViewRef.url.orEmpty(), webViewRef.url)
                  val fileName = PikoMediaNamer.formatFileName(username, mediaId, "jpg")
                  val subfolder = PikoMediaNamer.subfolderName(username)
                  val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "Ketch/$subfolder",
                  ).apply { mkdirs() }
                  val outFile = File(dir, fileName)
                  outFile.writeBytes(bytes)
                  MediaScannerConnection.scanFile(webViewRef.context, arrayOf(outFile.absolutePath), arrayOf("image/jpeg"), null)
                  Toast.makeText(webViewRef.context, "Saved $subfolder/$fileName", Toast.LENGTH_SHORT).show()
                }
              }
            }

            @JavascriptInterface
            fun onMediaScanned(serialized: String?) {
              val raw = serialized.orEmpty()
              val items = raw.lineSequence()
                .mapNotNull { line ->
                  val parts = line.split('|')
                  if (parts.size < 2) return@mapNotNull null
                  val kindToken = parts[0]
                  val url = parts[1].trim()
                  val poster = parts.getOrNull(2)?.trim()?.takeIf {
                    it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
                  }
                  if (!url.startsWith("http://", ignoreCase = true) &&
                    !url.startsWith("https://", ignoreCase = true)
                  ) {
                    return@mapNotNull null
                  }
                  val kind = if (kindToken == "video") BrowserMediaKind.Video else BrowserMediaKind.Image
                  BrowserMediaItem(
                    url = url,
                    kind = kind,
                    fileName = guessDownloadFileName(url),
                    posterUrl = poster,
                  )
                }
                .distinctBy { it.url }
                .take(40)
                .toList()
              webViewRef.post {
                val merged = (controller.detectedMedia.filter { it.url.contains("cdninstagram") || it.url.contains("fbcdn") } + items)
                  .distinctBy { it.url }
                  .take(40)
                controller.detectedMedia = merged
              }
            }
          },
          JS_BRIDGE_NAME,
        )

        // Long-pressing any media opens Bulk Download when multiple items exist on the page,
        // or directly captures the single image/video with Piko naming.
        setOnLongClickListener {
          if (controller.detectedMedia.size >= 2) {
            controller.bulkSheetRequested = true
            return@setOnLongClickListener true
          }
          val hit = hitTestResult
          val hitUrl = hit.extra?.trim().orEmpty()
          val isImageHit = hit.type == WebView.HitTestResult.IMAGE_TYPE ||
            hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
          if (isImageHit && (hitUrl.startsWith("http://", true) || hitUrl.startsWith("https://", true))) {
            latestOnCapture(
              buildCapture(
                url = hitUrl,
                referer = url,
                userAgent = settings.userAgentString,
                contentDisposition = null,
                mimeType = "image/*",
                contentLength = -1L,
              ),
            )
            true
          } else {
            false
          }
        }

        webViewClient = object : WebViewClient() {
          override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?,
          ): Boolean {
            val targetUrl = request?.url?.toString() ?: return false
            if (isDirectDownloadUrl(targetUrl)) {
              latestOnCapture(
                buildCapture(
                  url = targetUrl,
                  referer = view?.url,
                  userAgent = view?.settings?.userAgentString,
                  contentDisposition = null,
                  mimeType = null,
                  contentLength = -1L,
                ),
              )
              return true
            }
            return false
          }

          override fun shouldInterceptRequest(
            view: WebView?,
            request: WebResourceRequest?,
          ): WebResourceResponse? {
            val reqUrl = request?.url?.toString()
            if (!reqUrl.isNullOrBlank()) {
              sniffNetworkMediaItem(reqUrl)?.let { item ->
                webViewRef.post { controller.addDetectedMedia(item) }
              }
            }
            return null
          }

          override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            if (!url.isNullOrBlank()) {
              controller.currentUrl = url
              controller.updateActiveTab(url = url)
            }
            controller.detectedMedia = emptyList()
            controller.isLoading = true
            controller.isPageVisible = false
            controller.canGoBack = view?.canGoBack() == true
            controller.canGoForward = view?.canGoForward() == true
          }

          override fun onPageCommitVisible(view: WebView?, url: String?) {
            controller.isPageVisible = true
          }

          override fun onPageFinished(view: WebView?, url: String?) {
            if (!url.isNullOrBlank()) {
              controller.currentUrl = url
              controller.updateActiveTab(url = url)
            }
            controller.isLoading = false
            controller.isPageVisible = true
            controller.progress = 1f
            controller.canGoBack = view?.canGoBack() == true
            controller.canGoForward = view?.canGoForward() == true
            view?.injectMediaGrabber(controller.tapMediaToDownload)
          }
        }

        webChromeClient = object : WebChromeClient() {
          override fun onProgressChanged(view: WebView?, newProgress: Int) {
            controller.progress = (newProgress / 100f).coerceIn(0f, 1f)
            controller.isLoading = newProgress < 100
            if (newProgress >= 35) {
              controller.isPageVisible = true
            }
          }

          override fun onReceivedTitle(view: WebView?, title: String?) {
            val resolved = title.orEmpty()
            controller.pageTitle = resolved
            controller.updateActiveTab(title = resolved)
          }
        }

        setDownloadListener { url, userAgent, contentDisposition, mimetype, contentLength ->
          if (shouldInterceptDownload(contentLength, controller.minInterceptBytes)) {
            latestOnCapture(
              buildCapture(
                url = url,
                referer = this.url,
                userAgent = userAgent ?: settings.userAgentString,
                contentDisposition = contentDisposition,
                mimeType = mimetype,
                contentLength = contentLength,
              ),
            )
          }
        }

        if (controller.currentUrl.isNotEmpty()) {
          loadUrl(controller.currentUrl)
        }
      }
    },
    update = { webView ->
      webView.setBackgroundColor(canvasArgb)
      val seq = controller.commandSequence
      if (seq != lastHandledSeq) {
        lastHandledSeq = seq
        when (val cmd = controller.pendingCommand) {
          is BrowserCommand.Load -> webView.loadUrl(cmd.url)
          BrowserCommand.Back -> if (webView.canGoBack()) webView.goBack()
          BrowserCommand.Forward -> if (webView.canGoForward()) webView.goForward()
          BrowserCommand.Reload -> webView.reload()
          BrowserCommand.Stop -> webView.stopLoading()
          is BrowserCommand.SetDesktopMode -> {
            webView.settings.userAgentString = if (cmd.enabled) {
              DESKTOP_CHROME_UA
            } else {
              mobileUaHolder[0] ?: WebSettings.getDefaultUserAgent(webView.context)
            }
            webView.settings.useWideViewPort = true
            webView.settings.loadWithOverviewMode = true
            if (controller.currentUrl.isNotEmpty()) {
              webView.reload()
            }
          }
          is BrowserCommand.SetTapMediaMode -> {
            webView.evaluateJavascript("window.__ketchTapMedia = ${cmd.enabled};", null)
          }
          BrowserCommand.ScanPageMedia -> {
            webView.injectMediaGrabber(controller.tapMediaToDownload)
          }
          null -> Unit
        }
      }
    },
    onRelease = { webView ->
      webView.removeJavascriptInterface(JS_BRIDGE_NAME)
      webView.stopLoading()
      webView.loadUrl("about:blank")
      webView.destroy()
    },
  )
}

private fun WebView.injectMediaGrabber(tapEnabled: Boolean) {
  val js = """
    (function() {
      window.__ketchTapMedia = $tapEnabled;
      function resolveVideoUrl(v) {
        if (!v) return '';
        if (v.currentSrc && /^https?:/i.test(v.currentSrc)) return v.currentSrc;
        if (v.src && /^https?:/i.test(v.src)) return v.src;
        var s = v.querySelector('source[src]');
        if (s && s.src && /^https?:/i.test(s.src)) return s.src;
        return '';
      }
      function resolveImageUrl(img) {
        if (!img) return '';
        var u = img.currentSrc || img.src || '';
        return /^https?:/i.test(u) ? u : '';
      }
      function scan() {
        var out = [];
        var seen = {};
        document.querySelectorAll('video').forEach(function(v) {
          var u = resolveVideoUrl(v);
          var p = (v.poster && /^https?:/i.test(v.poster)) ? v.poster : '';
          if (u && !seen[u]) { seen[u] = 1; out.push('video|' + u + '|' + p); }
        });
        document.querySelectorAll('img').forEach(function(img) {
          var w = img.naturalWidth || img.width || 0;
          var h = img.naturalHeight || img.height || 0;
          if (w >= 96 && h >= 96) {
            var u = resolveImageUrl(img);
            if (u && !seen[u]) { seen[u] = 1; out.push('image|' + u); }
          }
        });
        if (window.$JS_BRIDGE_NAME) {
          window.$JS_BRIDGE_NAME.onMediaScanned(out.join('\n'));
        }
      }
      if (!window.__ketchMediaHooked) {
        window.__ketchMediaHooked = true;
        document.addEventListener('click', function(ev) {
          if (!window.__ketchTapMedia || !window.$JS_BRIDGE_NAME) return;
          var el = ev.target;
          var video = el && el.closest ? el.closest('video') : null;
          if (video) {
            var vu = resolveVideoUrl(video);
            var vp = (video.poster && /^https?:/i.test(video.poster)) ? video.poster : '';
            if (vu || vp) {
              ev.preventDefault();
              ev.stopPropagation();
              if (!vp && video.videoWidth > 0 && video.videoHeight > 0) {
                try {
                  var c = document.createElement('canvas');
                  c.width = video.videoWidth;
                  c.height = video.videoHeight;
                  c.getContext('2d').drawImage(video, 0, 0, c.width, c.height);
                  window.$JS_BRIDGE_NAME.onVideoFrameCaptured(c.toDataURL('image/jpeg', 0.95));
                } catch (e) {}
              }
              window.$JS_BRIDGE_NAME.onMediaTapped(vu || vp, 'video', vp);
              return;
            }
          }
          var img = (el && el.tagName === 'IMG') ? el : (el && el.closest ? el.closest('img') : null);
          if (img) {
            var w = img.naturalWidth || img.width || 0;
            var h = img.naturalHeight || img.height || 0;
            if (w >= 64 && h >= 64) {
              var iu = resolveImageUrl(img);
              if (iu) {
                ev.preventDefault();
                ev.stopPropagation();
                window.$JS_BRIDGE_NAME.onMediaTapped(iu, 'image', '');
                return;
              }
            }
          }
        }, true);
      }
      scan();
    })();
  """.trimIndent()
  evaluateJavascript(js, null)
}

private fun sniffNetworkMediaItem(url: String): BrowserMediaItem? {
  val lower = url.lowercase()
  if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
  val path = lower.substringBefore('#').substringBefore('?')
  if (
    path.endsWith(".js") || path.endsWith(".css") || path.endsWith(".svg") ||
    path.endsWith(".woff") || path.endsWith(".woff2") || path.endsWith(".ico")
  ) {
    return null
  }
  val isVideoExt =
    path.endsWith(".mp4") || path.endsWith(".m4v") || path.endsWith(".webm") ||
      path.endsWith(".mkv") || path.endsWith(".mov") || path.endsWith(".m3u8") ||
      path.endsWith(".mpd")
  val isSocialCdn = lower.contains("cdninstagram.com") || lower.contains("fbcdn.net")
  val isSocialVideo = isSocialCdn && (
    lower.contains(".mp4") || lower.contains("bytestart=") || lower.contains("mime_type=video")
  )
  val isSocialPhoto = isSocialCdn && (path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".webp")) &&
    !lower.contains("s150x150") && !lower.contains("s320x320") && !lower.contains("p50x50")
  return when {
    isVideoExt || isSocialVideo -> BrowserMediaItem(
      url = url,
      kind = BrowserMediaKind.Video,
      fileName = guessDownloadFileName(url) ?: "video.mp4",
    )
    isSocialPhoto -> BrowserMediaItem(
      url = url,
      kind = BrowserMediaKind.Image,
      fileName = guessDownloadFileName(url) ?: "image.jpg",
    )
    else -> null
  }
}

private fun buildCapture(
  url: String,
  referer: String?,
  userAgent: String?,
  contentDisposition: String?,
  mimeType: String?,
  contentLength: Long,
): BrowserDownloadCapture {
  val headers = buildMap {
    val cookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
    if (!cookie.isNullOrBlank()) put("Cookie", cookie)
    if (!referer.isNullOrBlank()) put("Referer", referer)
    if (!userAgent.isNullOrBlank()) put("User-Agent", userAgent)
  }
  return BrowserDownloadCapture(
    url = url,
    fileName = guessDownloadFileName(url, contentDisposition),
    mimeType = mimeType,
    contentLength = contentLength,
    headers = headers,
  )
}
