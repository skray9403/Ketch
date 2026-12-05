package com.linroid.ketch.app.ui.browser

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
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

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal actual fun PlatformWebView(
  controller: BrowserController,
  onDownloadCaptured: (BrowserDownloadCapture) -> Unit,
  modifier: Modifier,
) {
  val latestOnCapture by rememberUpdatedState(onDownloadCaptured)
  var lastHandledSeq by remember(controller) { mutableIntStateOf(controller.commandSequence) }
  var defaultUserAgent by remember { mutableIntStateOf(0) }
  val mobileUaHolder = remember { arrayOf<String?>(null) }

  AndroidView(
    modifier = modifier,
    factory = { context ->
      WebView(context).apply {
        mobileUaHolder[0] = settings.userAgentString
        defaultUserAgent++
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
          null -> Unit
        }
      }
    },
    onRelease = { webView ->
      webView.stopLoading()
      webView.loadUrl("about:blank")
      webView.destroy()
    },
  )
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
