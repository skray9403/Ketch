package com.linroid.ketch.app.ui.browser

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.Checkbox
import com.linroid.ketch.app.components.ExpressiveTonalIconButton
import com.linroid.ketch.app.components.KetchSegmented
import com.linroid.ketch.app.components.KetchSpinner
import com.linroid.ketch.app.components.expressivePressScale
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.linroid.ketch.app.icons.KetchIcon
import com.linroid.ketch.app.icons.KetchIconImage
import com.linroid.ketch.app.state.AppState
import com.linroid.ketch.app.state.IntakeRequest
import com.linroid.ketch.app.state.IntakeSeed
import com.linroid.ketch.app.theme.KetchTheme
import ketch.app.shared.generated.resources.Res
import ketch.app.shared.generated.resources.browser_clear_url
import ketch.app.shared.generated.resources.browser_close_tab
import ketch.app.shared.generated.resources.browser_desktop_site
import ketch.app.shared.generated.resources.browser_download_url
import ketch.app.shared.generated.resources.browser_forward
import ketch.app.shared.generated.resources.browser_home
import ketch.app.shared.generated.resources.browser_intercept_50mb_only
import ketch.app.shared.generated.resources.browser_menu
import ketch.app.shared.generated.resources.browser_new_tab
import ketch.app.shared.generated.resources.browser_ntp_search_hint
import ketch.app.shared.generated.resources.browser_open_external
import ketch.app.shared.generated.resources.browser_reload
import ketch.app.shared.generated.resources.browser_stop
import ketch.app.shared.generated.resources.browser_tab_untitled
import ketch.app.shared.generated.resources.browser_tabs
import ketch.app.shared.generated.resources.browser_tap_media_download
import ketch.app.shared.generated.resources.browser_page_media
import ketch.app.shared.generated.resources.browser_page_media_empty
import ketch.app.shared.generated.resources.browser_media_video
import ketch.app.shared.generated.resources.browser_media_image
import org.jetbrains.compose.resources.stringResource

private data class ChromeShortcut(val label: String, val badge: String, val url: String)

private val CHROME_SHORTCUTS = listOf(
  ChromeShortcut("Google", "G", "https://www.google.com"),
  ChromeShortcut("DuckDuckGo", "D", "https://duckduckgo.com"),
  ChromeShortcut("GitHub", "GH", "https://github.com"),
  ChromeShortcut("F-Droid", "FD", "https://f-droid.org"),
  ChromeShortcut("Archive", "IA", "https://archive.org"),
  ChromeShortcut("APKMirror", "AM", "https://www.apkmirror.com"),
  ChromeShortcut("MediaFire", "MF", "https://www.mediafire.com"),
  ChromeShortcut("Mega", "M", "https://mega.nz"),
)

/**
 * Built-in browser modeled 1:1 on Google Chrome for Android using off-the-shelf Material 3
 * components: Home button, pill omnibar with lock/search indicator, square `[N]` tab switcher
 * badge with a bottom-sheet tab manager, Chrome 3-dot overflow menu (with 4-icon header row,
 * New Tab, Desktop Site, and > 50 MB capture toggle), straight thin loading bar, and Chrome
 * New Tab Page with centered pill search and circular site shortcuts.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun BrowserScreen(
  appState: AppState,
  modifier: Modifier = Modifier,
) {
  var savedUrl by rememberSaveable { mutableStateOf("") }
  val controller = remember { BrowserController(savedUrl) }
  var addressInput by rememberSaveable { mutableStateOf(savedUrl) }
  var omnibarFocused by remember { mutableStateOf(false) }
  var tabSwitcherOpen by remember { mutableStateOf(false) }
  var menuOpen by remember { mutableStateOf(false) }
  var mediaSheetOpen by remember { mutableStateOf(false) }

  val focusManager = LocalFocusManager.current
  val uriHandler = LocalUriHandler.current

  LaunchedEffect(controller.currentUrl) {
    savedUrl = controller.currentUrl
    if (!omnibarFocused) {
      addressInput = controller.currentUrl
    }
  }

  LaunchedEffect(appState.pendingBrowserUrl) {
    val incoming = appState.pendingBrowserUrl
    if (!incoming.isNullOrBlank()) {
      appState.pendingBrowserUrl = null
      addressInput = incoming
      controller.loadUrl(incoming)
    }
  }

  LaunchedEffect(controller.bulkSheetRequested) {
    if (controller.bulkSheetRequested) {
      controller.bulkSheetRequested = false
      mediaSheetOpen = true
    }
  }

  val submitAddress: (String) -> Unit = { raw ->
    val target = normalizeBrowserInput(raw)
    if (target.isNotEmpty()) {
      addressInput = target
      focusManager.clearFocus()
      controller.loadUrl(target)
    }
  }

  val openCapture: (BrowserDownloadCapture) -> Unit = { capture ->
    val props = buildMap {
      capture.subfolder?.let { put("piko.subfolder", it) }
    }
    appState.openIntake(
      IntakeRequest(
        text = capture.url,
        seeds = listOf(
          IntakeSeed(
            url = capture.url,
            fileName = capture.fileName,
            headers = capture.headers,
            properties = props,
          ),
        ),
      ),
    )
  }

  val openBulkCapture: (List<BrowserDownloadCapture>) -> Unit = { captures ->
    if (captures.isNotEmpty()) {
      appState.openIntake(
        IntakeRequest(
          text = captures.joinToString("\n") { it.url },
          seeds = captures.map { c ->
            IntakeSeed(
              url = c.url,
              fileName = c.fileName,
              headers = c.headers,
              properties = buildMap { c.subfolder?.let { put("piko.subfolder", it) } },
            )
          },
        ),
      )
    }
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
  val shapes = KetchTheme.shapes
  val motion = KetchTheme.motion

  Column(modifier.fillMaxSize().background(colors.canvas)) {
    // Main page viewport (NTP or WebView) with themed anti-white-flash loading veil
    Box(modifier = Modifier.weight(1f).fillMaxWidth().background(colors.canvas)) {
      if (controller.currentUrl.isEmpty()) {
        ChromeNewTabPage(
          onSubmit = submitAddress,
          modifier = Modifier.fillMaxSize(),
        )
      } else {
        PlatformWebView(
          controller = controller,
          onDownloadCaptured = openCapture,
          modifier = Modifier.fillMaxSize(),
        )
        androidx.compose.animation.AnimatedVisibility(
          visible = !controller.isPageVisible,
          enter = fadeIn(motion.expressiveFastEffects),
          exit = fadeOut(motion.expressiveEffects),
          modifier = Modifier.fillMaxSize(),
        ) {
          Box(
            modifier = Modifier.fillMaxSize().background(colors.canvas),
            contentAlignment = Alignment.Center,
          ) {
            KetchSpinner()
          }
        }
      }

      // Thin straight M3 LinearProgressIndicator (never squiggly)
      androidx.compose.animation.AnimatedVisibility(
        visible = controller.isLoading,
        enter = fadeIn(motion.expressiveEffects),
        exit = fadeOut(motion.expressiveFastEffects),
        modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
      ) {
        LinearProgressIndicator(
          progress = { controller.progress.coerceIn(0.05f, 1f) },
          color = colors.accent,
          trackColor = colors.surfaceSunken,
          drawStopIndicator = {},
          modifier = Modifier.fillMaxWidth().height(2.5.dp),
        )
      }
    }

    // Material 3 Expressive Bottom Omnibar Toolbar (right above PhoneBottomBar)
    Surface(
      color = colors.canvas,
      contentColor = colors.textPrimary,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = spacing.s3, vertical = spacing.s2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s2),
      ) {
        // 1. Tonal circular Home button
        val homeDesc = stringResource(Res.string.browser_home)
        ExpressiveTonalIconButton(
          icon = KetchIcon.Home,
          onClick = {
            focusManager.clearFocus()
            addressInput = ""
            controller.goHome()
          },
          modifier = Modifier.semantics { contentDescription = homeDesc },
        )

        // 2. High-contrast 48dp Pill Omnibar
        Surface(
          color = colors.surfaceRaised,
          shape = shapes.full,
          modifier = Modifier
            .weight(1f)
            .height(48.dp),
        ) {
          Row(
            modifier = Modifier
              .fillMaxSize()
              .padding(start = spacing.s4, end = spacing.s2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s2),
          ) {
            val leadingIcon = when {
              omnibarFocused || controller.currentUrl.isEmpty() -> KetchIcon.Search
              controller.currentUrl.startsWith("https://", ignoreCase = true) -> KetchIcon.Lock
              else -> KetchIcon.Globe
            }
            KetchIconImage(
              icon = leadingIcon,
              size = 18.dp,
              tint = if (leadingIcon == KetchIcon.Lock) colors.accentText else colors.textSecondary,
            )

            Box(
              modifier = Modifier.weight(1f),
              contentAlignment = Alignment.CenterStart,
            ) {
              val shownValue = if (omnibarFocused) {
                addressInput
              } else {
                displayHostOrUrl(controller.currentUrl)
              }
              BasicTextField(
                value = shownValue,
                onValueChange = { addressInput = it },
                singleLine = true,
                textStyle = typography.body.copy(color = colors.textPrimary),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(
                  keyboardType = KeyboardType.Uri,
                  imeAction = ImeAction.Go,
                ),
                keyboardActions = KeyboardActions(onGo = { submitAddress(addressInput) }),
                modifier = Modifier
                  .fillMaxWidth()
                  .onFocusChanged { state ->
                    if (state.isFocused && !omnibarFocused) {
                      addressInput = controller.currentUrl
                    }
                    omnibarFocused = state.isFocused
                  },
                decorationBox = { innerTextField ->
                  if (shownValue.isEmpty()) {
                    Text(
                      text = stringResource(Res.string.browser_ntp_search_hint),
                      style = typography.body,
                      color = colors.textSecondary,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                  innerTextField()
                },
              )
            }

            if (omnibarFocused && addressInput.isNotEmpty()) {
              IconButton(
                onClick = { addressInput = "" },
                modifier = Modifier.size(32.dp),
              ) {
                KetchIconImage(
                  icon = KetchIcon.Close,
                  size = 16.dp,
                  tint = colors.textSecondary,
                )
              }
            } else if (controller.currentUrl.isNotEmpty()) {
              IconButton(
                onClick = {
                  controller.scanPageMedia()
                  mediaSheetOpen = true
                },
                modifier = Modifier.size(36.dp),
              ) {
                KetchIconImage(
                  icon = KetchIcon.Active,
                  size = 18.dp,
                  tint = colors.accent,
                )
              }
            }
          }
        }

        // 3. Tonal circular [N] Tab Switcher Badge
        val tabsDesc = stringResource(Res.string.browser_tabs)
        Surface(
          color = colors.surface,
          shape = shapes.full,
          modifier = Modifier
            .size(40.dp)
            .clip(shapes.full)
            .semantics { contentDescription = tabsDesc }
            .clickable(role = Role.Button) { tabSwitcherOpen = true },
        ) {
          Box(contentAlignment = Alignment.Center) {
            Text(
              text = if (controller.tabs.size > 99) ":D" else controller.tabs.size.toString(),
              style = typography.label,
              color = colors.textPrimary,
              maxLines = 1,
            )
          }
        }

        // 4. Tonal circular 3-Dot Overflow Menu
        Box {
          val menuDesc = stringResource(Res.string.browser_menu)
          ExpressiveTonalIconButton(
            icon = KetchIcon.More,
            onClick = { menuOpen = true },
            modifier = Modifier.semantics { contentDescription = menuDesc },
          )
          DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            containerColor = colors.surface,
          ) {
            // Chrome's iconic 4-icon header row: Forward, Send to Ketch, Open External, Reload/Stop
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s2, vertical = spacing.s1),
              horizontalArrangement = Arrangement.SpaceEvenly,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              IconButton(
                enabled = controller.canGoForward,
                onClick = {
                  menuOpen = false
                  controller.goForward()
                },
              ) {
                KetchIconImage(
                  icon = KetchIcon.Chevron,
                  size = 20.dp,
                  tint = if (controller.canGoForward) colors.textPrimary else colors.textTertiary,
                )
              }
              IconButton(
                enabled = controller.currentUrl.isNotEmpty(),
                onClick = {
                  menuOpen = false
                  if (controller.currentUrl.isNotEmpty()) {
                    openCapture(
                      BrowserDownloadCapture(
                        url = controller.currentUrl,
                        fileName = guessDownloadFileName(controller.currentUrl),
                      ),
                    )
                  }
                },
              ) {
                KetchIconImage(
                  icon = KetchIcon.Active,
                  size = 20.dp,
                  tint = if (controller.currentUrl.isNotEmpty()) colors.accent else colors.textTertiary,
                )
              }
              IconButton(
                enabled = controller.currentUrl.isNotEmpty(),
                onClick = {
                  menuOpen = false
                  if (controller.currentUrl.isNotEmpty()) {
                    runCatching { uriHandler.openUri(controller.currentUrl) }
                  }
                },
              ) {
                KetchIconImage(
                  icon = KetchIcon.Open,
                  size = 20.dp,
                  tint = if (controller.currentUrl.isNotEmpty()) colors.textPrimary else colors.textTertiary,
                )
              }
              IconButton(
                enabled = controller.currentUrl.isNotEmpty(),
                onClick = {
                  menuOpen = false
                  if (controller.isLoading) controller.stop() else controller.reload()
                },
              ) {
                KetchIconImage(
                  icon = if (controller.isLoading) KetchIcon.Close else KetchIcon.Retry,
                  size = 20.dp,
                  tint = if (controller.currentUrl.isNotEmpty()) colors.textPrimary else colors.textTertiary,
                )
              }
            }

            HorizontalDivider(color = colors.hairline)

            DropdownMenuItem(
              text = {
                Text(
                  text = stringResource(Res.string.browser_new_tab),
                  style = typography.body,
                  color = colors.textPrimary,
                )
              },
              leadingIcon = {
                KetchIconImage(KetchIcon.Plus, size = 18.dp, tint = colors.textSecondary)
              },
              onClick = {
                menuOpen = false
                addressInput = ""
                controller.newTab()
              },
            )

            DropdownMenuItem(
              text = {
                Text(
                  text = stringResource(Res.string.browser_desktop_site),
                  style = typography.body,
                  color = colors.textPrimary,
                )
              },
              leadingIcon = {
                KetchIconImage(KetchIcon.Desktop, size = 18.dp, tint = colors.textSecondary)
              },
              trailingIcon = {
                Checkbox(
                  checked = controller.desktopMode,
                  onCheckedChange = null,
                  colors = CheckboxDefaults.colors(
                    checkedColor = colors.accent,
                    uncheckedColor = colors.borderStrong,
                    checkmarkColor = colors.onAccent,
                  ),
                )
              },
              onClick = {
                menuOpen = false
                controller.toggleDesktopMode()
              },
            )

            DropdownMenuItem(
              text = {
                Text(
                  text = stringResource(Res.string.browser_intercept_50mb_only),
                  style = typography.body,
                  color = colors.textPrimary,
                )
              },
              leadingIcon = {
                KetchIconImage(KetchIcon.Filter, size = 18.dp, tint = colors.textSecondary)
              },
              trailingIcon = {
                Checkbox(
                  checked = controller.onlyLargeDownloads,
                  onCheckedChange = null,
                  colors = CheckboxDefaults.colors(
                    checkedColor = colors.accent,
                    uncheckedColor = colors.borderStrong,
                    checkmarkColor = colors.onAccent,
                  ),
                )
              },
              onClick = {
                menuOpen = false
                controller.toggleOnlyLargeDownloads()
              },
            )

            DropdownMenuItem(
              text = {
                Text(
                  text = stringResource(Res.string.browser_tap_media_download),
                  style = typography.body,
                  color = colors.textPrimary,
                )
              },
              leadingIcon = {
                KetchIconImage(KetchIcon.Active, size = 18.dp, tint = colors.textSecondary)
              },
              trailingIcon = {
                Checkbox(
                  checked = controller.tapMediaToDownload,
                  onCheckedChange = null,
                  colors = CheckboxDefaults.colors(
                    checkedColor = colors.accent,
                    uncheckedColor = colors.borderStrong,
                    checkmarkColor = colors.onAccent,
                  ),
                )
              },
              onClick = {
                menuOpen = false
                controller.toggleTapMediaToDownload()
              },
            )
          }
        }
      }
    }


  }

  // Material 3 ModalBottomSheet Page Media Grabber (Pictures & Videos)
  if (mediaSheetOpen) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
      onDismissRequest = { mediaSheetOpen = false },
      sheetState = sheetState,
      containerColor = colors.canvas,
      contentColor = colors.textPrimary,
      shape = shapes.dialog,
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = spacing.s4)
          .padding(bottom = spacing.s6),
        verticalArrangement = Arrangement.spacedBy(spacing.s3),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = stringResource(Res.string.browser_page_media),
            style = typography.titleM,
            color = colors.textPrimary,
          )
          FilledTonalButton(
            onClick = {
              mediaSheetOpen = false
              if (controller.currentUrl.isNotEmpty()) {
                openCapture(
                  BrowserDownloadCapture(
                    url = controller.currentUrl,
                    fileName = guessDownloadFileName(controller.currentUrl),
                  ),
                )
              }
            },
          ) {
            Text(
              text = stringResource(Res.string.browser_download_url),
              style = typography.label,
              color = colors.accentText,
            )
          }
        }

        if (controller.detectedMedia.isEmpty()) {
          Text(
            text = stringResource(Res.string.browser_page_media_empty),
            style = typography.body,
            color = colors.textSecondary,
            modifier = Modifier.padding(vertical = spacing.s4),
          )
        } else {
          val username = remember(controller.currentUrl, controller.pageTitle) {
            PikoMediaNamer.extractUsername(controller.currentUrl, controller.pageTitle)
          }
          val subfolder = remember(username) { PikoMediaNamer.subfolderName(username) }
          var bulkMode by remember { mutableStateOf(if (controller.videoAsImageDefault) "As Images" else "Original") }
          var selectedUrls by remember(controller.detectedMedia) {
            mutableStateOf(controller.detectedMedia.map { it.url }.toSet())
          }

          KetchSegmented(
            selected = bulkMode,
            options = listOf("As Images", "As Videos", "Original"),
            label = { it },
            onSelect = {
              bulkMode = it
              controller.videoAsImageDefault = (it == "As Images")
            },
            fill = true,
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = "Folder: $subfolder/ (${selectedUrls.size}/${controller.detectedMedia.size})",
              style = typography.caption,
              color = colors.textSecondary,
            )
            FilledTonalButton(
              enabled = selectedUrls.isNotEmpty(),
              onClick = {
                val chosen = controller.detectedMedia.filter { it.url in selectedUrls }
                val baseId = PikoMediaNamer.extractMediaId(chosen.first().url, controller.currentUrl)
                val captures = chosen.mapIndexed { idx, media ->
                  val saveAsImage = when (bulkMode) {
                    "As Images" -> true
                    "As Videos" -> false
                    else -> media.kind == BrowserMediaKind.Image
                  }
                  val targetUrl = if (saveAsImage && !media.posterUrl.isNullOrBlank()) media.posterUrl else media.url
                  val ext = if (saveAsImage && (!media.posterUrl.isNullOrBlank() || media.kind == BrowserMediaKind.Image)) "jpg" else "mp4"
                  val fileName = PikoMediaNamer.formatFileName(
                    username = username,
                    mediaId = baseId,
                    extension = ext,
                    index = if (chosen.size > 1) idx + 1 else null,
                  )
                  BrowserDownloadCapture(
                    url = targetUrl,
                    fileName = fileName,
                    mimeType = if (ext == "jpg") "image/jpeg" else "video/mp4",
                    subfolder = subfolder,
                    posterUrl = media.posterUrl,
                  )
                }
                mediaSheetOpen = false
                openBulkCapture(captures)
              },
            ) {
              Text(
                text = "Download (${selectedUrls.size})",
                style = typography.label,
                color = colors.accentText,
              )
            }
          }

          LazyColumn(
            verticalArrangement = Arrangement.spacedBy(spacing.s2),
            modifier = Modifier.fillMaxWidth(),
          ) {
            items(controller.detectedMedia, key = { it.url }, contentType = { it.kind }) { media ->
              val isChecked = media.url in selectedUrls
              Card(
                onClick = {
                  selectedUrls = if (isChecked) selectedUrls - media.url else selectedUrls + media.url
                },
                shape = shapes.card,
                colors = CardDefaults.cardColors(
                  containerColor = if (isChecked) colors.accentSoft else colors.surface,
                ),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.s3, vertical = spacing.s2),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(spacing.s2),
                ) {
                  Checkbox(
                    checked = isChecked,
                    onCheckedChange = { checked ->
                      selectedUrls = if (checked) selectedUrls + media.url else selectedUrls - media.url
                    },
                  )
                  KetchIconImage(
                    icon = if (media.kind == BrowserMediaKind.Video) KetchIcon.Play else KetchIcon.Active,
                    size = 18.dp,
                    tint = colors.accent,
                  )
                  Column(Modifier.weight(1f)) {
                    Text(
                      text = media.fileName ?: displayHostOrUrl(media.url),
                      style = typography.label,
                      color = colors.textPrimary,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      text = stringResource(
                        if (media.kind == BrowserMediaKind.Video) {
                          Res.string.browser_media_video
                        } else {
                          Res.string.browser_media_image
                        },
                      ) + (if (!media.posterUrl.isNullOrBlank()) " · Image cover ready" else "") +
                        " · " + displayHostOrUrl(media.url),
                      style = typography.caption,
                      color = colors.textSecondary,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
              }
            }
          }
        }
      }
    }
  }

  // Material 3 ModalBottomSheet Tab Switcher
  if (tabSwitcherOpen) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
      onDismissRequest = { tabSwitcherOpen = false },
      sheetState = sheetState,
      containerColor = colors.canvas,
      contentColor = colors.textPrimary,
      shape = shapes.dialog,
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = spacing.s4)
          .padding(bottom = spacing.s6),
        verticalArrangement = Arrangement.spacedBy(spacing.s3),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = "${controller.tabs.size} ${if (controller.tabs.size == 1) "tab" else "tabs"}",
            style = typography.titleM,
            color = colors.textPrimary,
          )
          FilledTonalButton(
            onClick = {
              tabSwitcherOpen = false
              addressInput = ""
              controller.newTab()
            },
          ) {
            KetchIconImage(KetchIcon.Plus, size = 18.dp, tint = colors.accentText)
            Spacer(Modifier.width(spacing.s2))
            Text(
              text = stringResource(Res.string.browser_new_tab),
              style = typography.label,
              color = colors.accentText,
            )
          }
        }

        LazyColumn(
          verticalArrangement = Arrangement.spacedBy(spacing.s2),
          modifier = Modifier.fillMaxWidth(),
        ) {
          items(controller.tabs, key = { it.id }, contentType = { "tab" }) { tab ->
            val isActive = tab.id == controller.activeTabId
            val title = tab.title.ifBlank {
              if (tab.url.isNotBlank()) displayHostOrUrl(tab.url)
              else stringResource(Res.string.browser_tab_untitled)
            }
            Card(
              onClick = {
                tabSwitcherOpen = false
                controller.selectTab(tab.id)
                addressInput = tab.url
              },
              shape = shapes.card,
              colors = CardDefaults.cardColors(
                containerColor = if (isActive) colors.accentSoft else colors.surface,
              ),
              border = if (isActive) BorderStroke(1.5.dp, colors.accent) else null,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(start = spacing.s4, end = spacing.s2, top = spacing.s3, bottom = spacing.s3),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s3),
              ) {
                KetchIconImage(
                  icon = if (tab.url.isBlank()) KetchIcon.Home else KetchIcon.Globe,
                  size = 18.dp,
                  tint = if (isActive) colors.accentText else colors.textSecondary,
                )
                Column(Modifier.weight(1f)) {
                  Text(
                    text = title,
                    style = typography.label,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  if (tab.url.isNotBlank()) {
                    Text(
                      text = displayHostOrUrl(tab.url),
                      style = typography.caption,
                      color = colors.textSecondary,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
                IconButton(
                  onClick = {
                    controller.closeTab(tab.id)
                    addressInput = controller.currentUrl
                  },
                ) {
                  KetchIconImage(
                    icon = KetchIcon.Close,
                    size = 18.dp,
                    tint = colors.textSecondary,
                  )
                }
              }
            }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChromeNewTabPage(
  onSubmit: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = KetchTheme.colors
  val spacing = KetchTheme.spacing
  val typography = KetchTheme.typography
  val shapes = KetchTheme.shapes
  var ntpQuery by rememberSaveable { mutableStateOf("") }

  Column(
    modifier = modifier
      .verticalScroll(rememberScrollState())
      .padding(horizontal = spacing.s5, vertical = spacing.s8),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(spacing.s6),
  ) {
    Spacer(Modifier.height(spacing.s4))

    // Minimal Chrome-style wordmark
    Text(
      text = "Ketch",
      style = typography.largeTitle,
      color = colors.textPrimary,
      textAlign = TextAlign.Center,
    )

    // Single omnibar lives in the top Chrome bar; keep NTP clean with wordmark + quick shortcuts

    // Chrome-style 4-column circular quick-site shortcuts
    FlowRow(
      maxItemsInEachRow = 4,
      horizontalArrangement = Arrangement.spacedBy(spacing.s4, Alignment.CenterHorizontally),
      verticalArrangement = Arrangement.spacedBy(spacing.s5),
      modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
    ) {
      for (site in CHROME_SHORTCUTS) {
        val tileInteractions = remember(site.url) { MutableInteractionSource() }
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(spacing.s2),
          modifier = Modifier
            .width(72.dp)
            .expressivePressScale(tileInteractions, pressedScale = 0.92f)
            .clip(shapes.md)
            .clickable(
              interactionSource = tileInteractions,
              indication = null,
              role = Role.Button,
            ) { onSubmit(site.url) }
            .padding(vertical = spacing.s1),
        ) {
          Surface(
            color = colors.surface,
            shape = shapes.full,
            modifier = Modifier.size(52.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Text(
                text = site.badge,
                style = typography.label,
                color = colors.accentText,
              )
            }
          }
          Text(
            text = site.label,
            style = typography.caption,
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
          )
        }
      }
    }
  }
}
