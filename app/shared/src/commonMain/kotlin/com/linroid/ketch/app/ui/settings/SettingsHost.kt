package com.linroid.ketch.app.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.linroid.ketch.app.components.KetchIconButton
import com.linroid.ketch.app.icons.KetchIcon
import com.linroid.ketch.app.log.FileLogger
import com.linroid.ketch.app.state.AppState
import com.linroid.ketch.app.state.SettingsCategory
import com.linroid.ketch.app.state.SettingsTarget
import com.linroid.ketch.app.theme.KetchTheme
import com.linroid.ketch.app.ui.common.predictiveBackTransform
import ketch.app.shared.generated.resources.Res
import ketch.app.shared.generated.resources.settings_close
import org.jetbrains.compose.resources.stringResource

val LocalFileLogger = staticCompositionLocalOf<FileLogger?> { null }

@Composable
fun SettingsHost(state: AppState, target: SettingsTarget?, onClose: () -> Unit) {
  SettingsContent(state, target, onClose)
}

@Composable
internal fun SettingsContent(
  state: AppState,
  target: SettingsTarget?,
  onClose: () -> Unit,
) {
  val appSettings = state.appSettings
  val device by state.activeInstance.collectAsState()

  LaunchedEffect(Unit) { appSettings.reload() }

  val categories = SettingsCategory.visible(device)
  val controller = device?.let(state::settingsFor)
  LaunchedEffect(controller) {
    controller?.loadDownload()
    controller?.loadNetworks()
  }
  val summaries = rememberSettingsSummaries(state, device)

  BoxWithConstraints(Modifier.fillMaxSize()) {
    val twoPane = maxWidth >= TwoPaneMinWidth
    var pageName by rememberSaveable {
      val last = pageNamed(appSettings.ui.settingsPage)
      mutableStateOf(pageFor(target, current = null, last = last, list = !twoPane)?.name)
    }
    LaunchedEffect(target, state.settingsRequests) {
      val last = pageNamed(appSettings.ui.settingsPage)
      pageName = pageFor(target, pageNamed(pageName), last, list = !twoPane)?.name
    }
    val page = pageName?.let { name -> categories.firstOrNull { it.page.name == name } }
      ?: pageName?.let { fallbackPage(it, categories) }
    LaunchedEffect(page) {
      val name = page?.page?.name ?: return@LaunchedEffect
      if (name != appSettings.ui.settingsPage) appSettings.saveUi { it.copy(settingsPage = name) }
    }
    val open = { category: SettingsCategory ->
      pageName = category.page.name
    }
    val systemDeviceName = device?.label
    val content: @Composable (SettingsCategory) -> Unit = { category ->
      SettingsCategoryContent(
        category = category,
        state = state,
        device = device,
        systemDeviceName = systemDeviceName,
      )
    }
    val closeOrBack = {
      if (!twoPane && pageName != null) pageName = null else onClose()
    }
    val backState = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(
      state = backState,
      onBackCompleted = closeOrBack,
    )
    val motion = KetchTheme.motion
    val backTransform = Modifier.predictiveBackTransform(
      transitionStateProvider = { backState.transitionState },
      shape = KetchTheme.shapes.dialog,
      reduced = motion.reduced,
    )

    if (twoPane) {
      val selected = page ?: categories.first()
      Row(
        modifier = Modifier.fillMaxSize()
          .then(backTransform.background(KetchTheme.colors.surface)),
      ) {
        SettingsNav(
          categories = categories,
          selected = selected,
          summaries = summaries,
          onOpen = open,
          onSurface = true,
          modifier = Modifier.width(KetchTheme.spacing.sidebarWidth),
        )
        Box(
          Modifier.width(HairlineWidth).fillMaxHeight().background(KetchTheme.colors.hairline),
        )
        AnimatedContent(
          targetState = selected,
          modifier = Modifier.weight(1f).fillMaxHeight(),
          transitionSpec = {
            fadeIn(motion.expressiveEffects) togetherWith fadeOut(motion.expressiveFastEffects)
          },
          label = "settings_two_pane_page",
        ) { activeCategory ->
          SettingsCategoryPage(
            category = activeCategory,
            inset = KetchTheme.density.pagePadding,
            onBack = null,
            content = content,
            modifier = Modifier.fillMaxSize(),
            actions = {
              KetchIconButton(
                icon = KetchIcon.Close,
                onClick = onClose,
                contentDescription = stringResource(Res.string.settings_close),
              )
            },
          )
        }
      }
    } else {
      Box(Modifier.fillMaxSize().then(backTransform).background(KetchTheme.colors.canvas)) {
        AnimatedContent(
          targetState = page,
          transitionSpec = {
            when {
              initialState == null && targetState != null ->
                (slideInHorizontally(motion.expressiveIntOffset) { it / 4 } +
                  fadeIn(motion.expressiveEffects)) togetherWith
                  (slideOutHorizontally(motion.expressiveIntOffset) { -it / 6 } +
                    fadeOut(motion.expressiveFastEffects))
              initialState != null && targetState == null ->
                (slideInHorizontally(motion.expressiveIntOffset) { -it / 6 } +
                  fadeIn(motion.expressiveEffects)) togetherWith
                  (slideOutHorizontally(motion.expressiveIntOffset) { it / 4 } +
                    fadeOut(motion.expressiveFastEffects))
              else ->
                fadeIn(motion.expressiveEffects) togetherWith fadeOut(motion.expressiveFastEffects)
            }
          },
          label = "settings_single_pane_page",
        ) { activePage ->
          if (activePage == null) {
            SettingsList(
              categories = categories,
              summaries = summaries,
              inset = KetchTheme.density.pagePadding,
              onOpen = open,
              onClose = onClose,
            )
          } else {
            SettingsCategoryPage(
              category = activePage,
              inset = KetchTheme.density.pagePadding,
              onBack = { pageName = null },
              content = content,
            )
          }
        }
      }
    }
  }
}

internal fun pageFor(
  target: SettingsTarget?,
  current: SettingsTarget.Page?,
  last: SettingsTarget.Page?,
  list: Boolean,
): SettingsTarget.Page? {
  val generic = target == null ||
    target.page == SettingsTarget.Page.General && target.deviceId == null
  return when {
    !generic -> target.page
    current != null -> current
    list -> null
    else -> last ?: SettingsTarget.Page.General
  }
}

internal fun pageNamed(name: String?): SettingsTarget.Page? =
  name?.let { SettingsTarget.Page.entries.firstOrNull { page -> page.name == it } }

internal fun fallbackPage(name: String, categories: List<SettingsCategory>): SettingsCategory? {
  val page = pageNamed(name) ?: return null
  val preferred = if (page.isDevicePage) SettingsCategory.Downloads else SettingsCategory.General
  return preferred.takeIf { it in categories } ?: categories.firstOrNull()
}

private val TwoPaneMinWidth = 600.dp
