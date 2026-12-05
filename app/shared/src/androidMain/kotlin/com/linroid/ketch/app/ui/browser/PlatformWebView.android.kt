package com.linroid.ketch.app.ui.browser

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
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
import androidx.compose.ui.viewinterop.AndroidView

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

  AndroidView(
    modifier = modifier,
    factory = { context ->
      WebView(context).apply {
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
            fun onMediaTapped(url: String?, kind: String?) {
              val clean = url?.trim().orEmpty()
              if (!clean.startsWith("http://", ignoreCase = true) &&
                !clean.startsWith("https://", ignoreCase = true)
              ) {
                return
              }
              webViewRef.post {
                val mime = if (kind == "video") "video/*" else "image/*"
                latestOnCapture(
                  buildCapture(
                    url = clean,
                    referer = webViewRef.url,
                    userAgent = webViewRef.settings.userAgentString,
                    contentDisposition = null,
                    mimeType = mime,
                    contentLength = -1L,
                  ),
                )
              }
            }

            @JavascriptInterface
            fun onMediaScanned(serialized: String?) {
              val raw = serialized.orEmpty()
              val items = raw.lineSequence()
                .mapNotNull { line ->
                  val sep = line.indexOf('|')
                  if (sep <= 0) return@mapNotNull null
                  val kindToken = line.substring(0, sep)
                  val url = line.substring(sep + 1).trim()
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
                  )
                }
                .distinctBy { it.url }
                .take(40)
                .toList()
              webViewRef.post {
                controller.detectedMedia = items
              }
            }
          },
          JS_BRIDGE_NAME,
        )

        // Long-pressing any image or linked image directly captures it into Ketch.
        setOnLongClickListener {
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

          override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            if (!url.isNullOrBlank()) {
              controller.currentUrl = url
              controller.updateActiveTab(url = url)
            }
            controller.detectedMedia = emptyList()
            controller.isLoading = true
            controller.canGoBack = view?.canGoBack() == true
            controller.canGoForward = view?.canGoForward() == true
          }

          override fun onPageFinished(view: WebView?, url: String?) {
            if (!url.isNullOrBlank()) {
              controller.currentUrl = url
              controller.updateActiveTab(url = url)
            }
            controller.isLoading = false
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
          if (u && !seen[u]) { seen[u] = 1; out.push('video|' + u); }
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
            if (vu) {
              ev.preventDefault();
              ev.stopPropagation();
              window.$JS_BRIDGE_NAME.onMediaTapped(vu, 'video');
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
                window.$JS_BRIDGE_NAME.onMediaTapped(iu, 'image');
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
