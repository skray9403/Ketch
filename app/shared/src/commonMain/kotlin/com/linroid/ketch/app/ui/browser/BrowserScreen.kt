package com.linroid.ketch.app.ui.browser

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.linroid.ketch.app.components.KetchButton
import com.linroid.ketch.app.components.KetchButtonSize
import com.linroid.ketch.app.components.KetchButtonVariant
import com.linroid.ketch.app.components.KetchIconButton
import com.linroid.ketch.app.components.KetchTextField
import com.linroid.ketch.app.icons.KetchIcon
import com.linroid.ketch.app.icons.KetchIconImage
import com.linroid.ketch.app.state.AppState
import com.linroid.ketch.app.state.IntakeRequest
import com.linroid.ketch.app.state.IntakeSeed
import com.linroid.ketch.app.theme.KetchTheme
import ketch.app.shared.generated.resources.Res
import ketch.app.shared.generated.resources.browser_address_placeholder
import ketch.app.shared.generated.resources.browser_back
import ketch.app.shared.generated.resources.browser_download_url
import ketch.app.shared.generated.resources.browser_empty_body
import ketch.app.shared.generated.resources.browser_empty_title
import ketch.app.shared.generated.resources.browser_forward
import ketch.app.shared.generated.resources.browser_reload
import ketch.app.shared.generated.resources.browser_stop
import org.jetbrains.compose.resources.stringResource

private data class QuickSite(val label: String, val url: String)

private val QUICK_SITES = listOf(
  QuickSite("DuckDuckGo", "https://duckduckgo.com"),
  QuickSite("GitHub", "https://github.com"),
  QuickSite("F-Droid", "https://f-droid.org"),
  QuickSite("Archive.org", "https://archive.org"),
)

/**
 * Lightweight built-in browser for navigating download pages, signing in to file hosts, and
 * handing captured links (with cookies and referrer) straight into Ketch's download intake.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BrowserScreen(
  appState: AppState,
  modifier: Modifier = Modifier,
) {
  var savedUrl by rememberSaveable { mutableStateOf("") }
  val controller = remember { BrowserController(savedUrl) }
  var addressInput by rememberSaveable { mutableStateOf(savedUrl) }

  LaunchedEffect(controller.currentUrl) {
    if (controller.currentUrl.isNotEmpty()) {
      savedUrl = controller.currentUrl
      addressInput = controller.currentUrl
    }
  }

  val submitAddress = {
    val target = normalizeBrowserInput(addressInput)
    if (target.isNotEmpty()) {
      addressInput = target
      controller.loadUrl(target)
    }
  }

  val openCapture: (BrowserDownloadCapture) -> Unit = { capture ->
    appState.openIntake(
      IntakeRequest(
        text = capture.url,
        seeds = listOf(
          IntakeSeed(
            url = capture.url,
            fileName = capture.fileName,
            headers = capture.headers,
          ),
        ),
      ),
    )
  }

  if (controller.canGoBack) {
    NavigationBackHandler(
      state = rememberNavigationEventState(NavigationEventInfo.None),
      onBackCompleted = { controller.goBack() },
    )
  }

  val colors = KetchTheme.colors
  val spacing = KetchTheme.spacing
  val typography = KetchTheme.typography
  val motion = KetchTheme.motion

  Column(modifier.fillMaxSize().background(colors.canvas)) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = spacing.s3, vertical = spacing.s2)
        .background(colors.surface, KetchTheme.shapes.card)
        .padding(horizontal = spacing.s2, vertical = spacing.s2),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(spacing.s1),
    ) {
      KetchIconButton(
        icon = KetchIcon.ChevronLeft,
        contentDescription = stringResource(Res.string.browser_back),
        enabled = controller.canGoBack,
        onClick = { controller.goBack() },
      )
      KetchIconButton(
        icon = KetchIcon.Chevron,
        contentDescription = stringResource(Res.string.browser_forward),
        enabled = controller.canGoForward,
        onClick = { controller.goForward() },
      )
      KetchTextField(
        value = addressInput,
        onValueChange = { addressInput = it },
        placeholder = stringResource(Res.string.browser_address_placeholder),
        mono = true,
        clearable = true,
        keyboardOptions = KeyboardOptions(
          keyboardType = KeyboardType.Uri,
          imeAction = ImeAction.Go,
        ),
        keyboardActions = KeyboardActions(onGo = { submitAddress() }),
        modifier = Modifier.weight(1f),
      )
      KetchIconButton(
        icon = if (controller.isLoading) KetchIcon.Close else KetchIcon.Retry,
        contentDescription = stringResource(
          if (controller.isLoading) Res.string.browser_stop else Res.string.browser_reload,
        ),
        enabled = controller.currentUrl.isNotEmpty(),
        onClick = { if (controller.isLoading) controller.stop() else controller.reload() },
      )
      KetchIconButton(
        icon = KetchIcon.Active,
        contentDescription = stringResource(Res.string.browser_download_url),
        enabled = addressInput.isNotBlank(),
        onClick = {
          val url = normalizeBrowserInput(addressInput)
          if (url.isNotEmpty()) {
            openCapture(
              BrowserDownloadCapture(
                url = url,
                fileName = guessDownloadFileName(url),
              ),
            )
          }
        },
      )
    }

    AnimatedVisibility(
      visible = controller.isLoading,
      enter = fadeIn(motion.expressiveEffects),
      exit = fadeOut(motion.expressiveFastEffects),
    ) {
      Box(
        Modifier
          .fillMaxWidth()
          .padding(horizontal = spacing.s4)
          .height(3.dp)
          .background(colors.surfaceSunken, KetchTheme.shapes.progressBar),
      ) {
        Box(
          Modifier
            .fillMaxWidth(controller.progress.coerceIn(0.08f, 1f))
            .height(3.dp)
            .background(colors.accent, KetchTheme.shapes.progressBar),
        )
      }
    }


    if (controller.currentUrl.isEmpty()) {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(spacing.s6),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.s4, Alignment.CenterVertically),
      ) {
        Box(
          modifier = Modifier
            .background(colors.accentSoft, KetchTheme.shapes.lg)
            .padding(spacing.s4),
        ) {
          KetchIconImage(
            icon = KetchIcon.Globe,
            size = 28.dp,
            tint = colors.accentText,
          )
        }
        Text(
          text = stringResource(Res.string.browser_empty_title),
          style = typography.titleM,
          color = colors.textPrimary,
          textAlign = TextAlign.Center,
        )
        Text(
          text = stringResource(Res.string.browser_empty_body),
          style = typography.bodyS,
          color = colors.textSecondary,
          textAlign = TextAlign.Center,
          modifier = Modifier.widthIn(max = 360.dp),
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(spacing.s2, Alignment.CenterHorizontally),
          verticalArrangement = Arrangement.spacedBy(spacing.s2),
        ) {
          for (site in QUICK_SITES) {
            KetchButton(
              text = site.label,
              variant = KetchButtonVariant.Tonal,
              size = KetchButtonSize.Small,
              onClick = {
                addressInput = site.url
                controller.loadUrl(site.url)
              },
            )
          }
        }
      }
    } else {
      PlatformWebView(
        controller = controller,
        onDownloadCaptured = openCapture,
        modifier = Modifier.fillMaxSize(),
      )
    }
  }
}
