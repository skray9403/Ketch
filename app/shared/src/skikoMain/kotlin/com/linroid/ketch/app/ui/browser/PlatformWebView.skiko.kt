package com.linroid.ketch.app.ui.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.linroid.ketch.app.components.KetchButton
import com.linroid.ketch.app.components.KetchButtonVariant
import com.linroid.ketch.app.icons.KetchIcon
import com.linroid.ketch.app.theme.KetchTheme
import ketch.app.shared.generated.resources.Res
import ketch.app.shared.generated.resources.browser_download_url
import ketch.app.shared.generated.resources.browser_open_external
import org.jetbrains.compose.resources.stringResource

@Composable
internal actual fun PlatformWebView(
  controller: BrowserController,
  onDownloadCaptured: (BrowserDownloadCapture) -> Unit,
  modifier: Modifier,
) {
  val uriHandler = LocalUriHandler.current
  val colors = KetchTheme.colors
  val spacing = KetchTheme.spacing
  val typography = KetchTheme.typography

  Column(
    modifier = modifier
      .fillMaxSize()
      .background(colors.canvas)
      .padding(spacing.s6),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(spacing.s3, Alignment.CenterVertically),
  ) {
    Text(
      text = controller.currentUrl,
      style = typography.mono,
      color = colors.textPrimary,
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
      textAlign = TextAlign.Center,
      modifier = Modifier.widthIn(max = 520.dp),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(spacing.s3)) {
      KetchButton(
        text = stringResource(Res.string.browser_open_external),
        leadingIcon = KetchIcon.Open,
        variant = KetchButtonVariant.Secondary,
        onClick = { runCatching { uriHandler.openUri(controller.currentUrl) } },
      )
      KetchButton(
        text = stringResource(Res.string.browser_download_url),
        leadingIcon = KetchIcon.Active,
        variant = KetchButtonVariant.Primary,
        onClick = {
          onDownloadCaptured(
            BrowserDownloadCapture(
              url = controller.currentUrl,
              fileName = guessDownloadFileName(controller.currentUrl),
            ),
          )
        },
      )
    }
  }
}
