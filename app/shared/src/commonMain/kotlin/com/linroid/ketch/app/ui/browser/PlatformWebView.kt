package com.linroid.ketch.app.ui.browser

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Lightweight embedded web view for browsing download pages and capturing links with session
 * cookies and referrer headers. Uses Android's system WebView on Android and a lightweight
 * system-browser handoff on other platforms.
 */
@Composable
internal expect fun PlatformWebView(
  controller: BrowserController,
  onDownloadCaptured: (BrowserDownloadCapture) -> Unit,
  modifier: Modifier = Modifier,
)
