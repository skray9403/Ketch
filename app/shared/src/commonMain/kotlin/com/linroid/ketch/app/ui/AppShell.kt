package com.linroid.ketch.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.NavigationEventState
import androidx.navigationevent.compose.rememberNavigationEventState
import com.linroid.ketch.app.log.FileLogger
import com.linroid.ketch.app.platform.LocalDesktopHooks
import com.linroid.ketch.app.platform.isMobilePlatform
import com.linroid.ketch.app.platform.rememberSystemClipboard
import com.linroid.ketch.app.state.AppDestination
import com.linroid.ketch.app.state.AppState
import com.linroid.ketch.app.state.LocalAppState
import com.linroid.ketch.app.state.LocalClock
import com.linroid.ketch.app.state.LocalTimeSource
import com.linroid.ketch.app.state.StatusFilter
import com.linroid.ketch.app.theme.KetchDensity
import com.linroid.ketch.app.theme.KetchTheme
import com.linroid.ketch.app.ui.browser.BrowserScreen
import com.linroid.ketch.app.ui.common.predictiveBackTransform
import com.linroid.ketch.app.ui.connections.ConnectionsScreen
import com.linroid.ketch.app.ui.downloads.DownloadsScreen
import com.linroid.ketch.app.ui.downloads.actions.compactSelectionBarHeight
import com.linroid.ketch.app.ui.downloads.actions.isSelectionMode
import com.linroid.ketch.app.ui.feedback.BannerHost
import com.linroid.ketch.app.ui.feedback.ToastHost
import com.linroid.ketch.app.ui.intake.IntakeHost
import com.linroid.ketch.app.ui.pulse.PulseBar
import com.linroid.ketch.app.ui.pulse.PulseSheet
import com.linroid.ketch.app.ui.settings.LocalFileLogger
import com.linroid.ketch.app.ui.settings.SettingsHost
import com.linroid.ketch.app.ui.shell.AddFab
import com.linroid.ketch.app.ui.shell.BOTTOM_BAR_MIN_DESTINATIONS
import com.linroid.ketch.app.ui.shell.BottomChrome
import com.linroid.ketch.app.ui.shell.KetchLayout
import com.linroid.ketch.app.ui.shell.LocalBottomChrome
import com.linroid.ketch.app.ui.shell.LocalKetchLayout
import com.linroid.ketch.app.ui.shell.LocalPhoneChrome
import com.linroid.ketch.app.ui.shell.NavRail
import com.linroid.ketch.app.ui.shell.PhoneBottomBar
import com.linroid.ketch.app.ui.shell.PhoneScaffold
import com.linroid.ketch.app.ui.shell.PhoneTopBar
import com.linroid.ketch.app.ui.shell.ShellNavigation
import com.linroid.ketch.app.ui.shell.ShellScaffold
import com.linroid.ketch.app.ui.shell.ShellState
import com.linroid.ketch.app.ui.shell.navBadges
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

@Composable
fun AppShell(
  appState: AppState,
  openSettingsRequests: Flow<Unit> = emptyFlow(),
  fileLogger: FileLogger? = null,
) {
  CompositionLocalProvider(
    LocalAppState provides appState,
    LocalClock provides appState.clock,
    LocalTimeSource provides appState.timeSource,
    LocalFileLogger provides fileLogger,
  ) {
    ShellContent(appState, openSettingsRequests)
  }
}

@Composable
private fun ShellContent(appState: AppState, openSettingsRequests: Flow<Unit>) {
  RestoreListState(appState)

  var savedDestination by rememberSaveable { mutableStateOf(AppDestination.Downloads.name) }
  var savedSettingsOpen by rememberSaveable { mutableStateOf(false) }
  val shell = remember(appState) {
    ShellState(
      app = appState,
      destination = AppDestination.entries.firstOrNull { it.name == savedDestination }
        ?: AppDestination.Downloads,
      settingsOpen = savedSettingsOpen,
    )
  }
  LaunchedEffect(shell) {
    snapshotFlow { shell.destination to shell.settingsOpen }.collect { (destination, open) ->
      savedDestination = destination.name
      savedSettingsOpen = open
    }
  }

  val destinations = AppDestination.visible()
  val windowInfo = LocalWindowInfo.current
  val windowWidth = with(LocalDensity.current) { windowInfo.containerSize.width.toDp() }
  val layout = KetchLayout.of(windowWidth, sidebarCollapsed = true)
  SideEffect {
    shell.destinations = destinations
    shell.layout = layout
  }
  LaunchedEffect(destinations) {
    if (shell.destination !in destinations) shell.show(AppDestination.Downloads)
  }
  ShellRequests(appState, shell, openSettingsRequests)
  val backLeadsHome = isMobilePlatform || layout.navigation == ShellNavigation.Phone
  val backState = rememberNavigationEventState(NavigationEventInfo.None)
  if (backLeadsHome && shell.destination != AppDestination.Downloads && !shell.settingsOpen) {
    NavigationBackHandler(
      state = backState,
      onBackCompleted = { shell.show(AppDestination.Downloads) },
    )
  }
  LaunchedEffect(windowInfo, appState) {
    snapshotFlow { windowInfo.isWindowFocused }
      .drop(1)
      .filter { it }
      .collect { appState.onWindowFocused() }
  }

  val bottomChrome = remember { BottomChrome() }
  val windowDrop = remember { DropHoverState() }
  FileDropTarget(
    onDrop = { dropped -> appState.addDroppedFiles(dropped) },
    onDropText = { text -> appState.addDroppedText(text) },
    hover = windowDrop,
    modifier = Modifier.fillMaxSize(),
  ) {
    CompositionLocalProvider(
      LocalKetchLayout provides layout,
      LocalPhoneChrome provides shell.chrome.takeIf {
        layout.navigation == ShellNavigation.Phone
      },
      LocalWindowDrop provides windowDrop,
      LocalBottomChrome provides bottomChrome,
    ) {
      if (layout.navigation == ShellNavigation.Phone) {
        PhoneShell(shell, destinations, backState)
      } else {
        WideShell(shell, destinations, layout, backState)
      }
    }
  }

  IntakeHost(appState)
  if (shell.pulseSheetOpen) {
    PulseSheet(
      state = appState,
      onDismissRequest = { shell.pulseSheetOpen = false },
    )
  }
}

@Composable
private fun RestoreListState(appState: AppState) {
  var savedFilter by rememberSaveable { mutableStateOf(appState.statusFilter.name) }
  var savedQuery by rememberSaveable { mutableStateOf(appState.searchQuery) }
  LaunchedEffect(appState) {
    appState.statusFilter = StatusFilter.entries.firstOrNull { it.name == savedFilter }
      ?: appState.statusFilter
    appState.searchQuery = savedQuery
    snapshotFlow { appState.statusFilter to appState.searchQuery }.collect { (filter, query) ->
      savedFilter = filter.name
      savedQuery = query
    }
  }
}

@Composable
private fun ShellRequests(appState: AppState, shell: ShellState, openSettingsRequests: Flow<Unit>) {
  val settingsRequest = appState.settingsRequest
  val settingsInWindow = LocalDesktopHooks.current.isSupported
  LaunchedEffect(settingsRequest, settingsInWindow) {
    if (settingsRequest != null && !settingsInWindow) shell.openSettings()
  }
  LaunchedEffect(openSettingsRequests) {
    openSettingsRequests.collect { appState.openSettings() }
  }
  LaunchedEffect(appState) {
    appState.downloadsRequests.collect { shell.show(AppDestination.Downloads) }
  }
  LaunchedEffect(appState) {
    appState.focusSearchRequests.collect { shell.focusSearch() }
  }
  val searchFocus = shell.searchFocusRequests
  LaunchedEffect(searchFocus) {
    if (searchFocus == 0) return@LaunchedEffect
    withFrameNanos {}
    appState.requestSearchFocus()
  }
}

@Composable
private fun WideShell(
  shell: ShellState,
  destinations: List<AppDestination>,
  layout: KetchLayout,
  backState: NavigationEventState<*>,
) {
  val appState = shell.app
  val spacing = KetchTheme.spacing
  ShellScaffold(
    layout = layout,
    navigation = {
      NavRail(shell, destinations, showSidebarToggle = false)
    },
    top = { BannerHost(appState) },
    bottom = {
      PulseBar(state = appState, barState = shell.pulseBar)
    },
    overlay = {
      val clearance = LocalBottomChrome.current?.height ?: 0.dp
      ToastHost(
        messages = appState.messages,
        modifier = Modifier
          .align(Alignment.BottomEnd)
          .padding(horizontal = spacing.s4)
          .padding(bottom = clearance + spacing.s2),
        horizontalAlignment = Alignment.End,
      )
    },
    cover = {},
  ) {
    val motion = KetchTheme.motion
    val contentModifier = Modifier.fillMaxSize().predictiveBackTransform(
      transitionStateProvider = { backState.transitionState },
      shape = KetchTheme.shapes.dialog,
      reduced = motion.reduced,
    )
    AnimatedContent(
      targetState = shell.settingsOpen to shell.destination,
      modifier = contentModifier,
      transitionSpec = {
        fadeIn(motion.expressiveEffects) togetherWith fadeOut(motion.expressiveFastEffects)
      },
      label = "wide_shell_content",
    ) { (settingsOpen, destination) ->
      if (settingsOpen) {
        SettingsHost(appState, appState.settingsRequest, onClose = shell::closeSettings)
      } else {
        Destination(destination, appState, layout)
      }
    }
  }
}

@Composable
private fun PhoneShell(
  shell: ShellState,
  destinations: List<AppDestination>,
  backState: NavigationEventState<*>,
) {
  val appState = shell.app
  val motion = KetchTheme.motion
  AnimatedContent(
    targetState = shell.settingsOpen,
    transitionSpec = {
      if (targetState) {
        (slideInHorizontally(motion.expressiveIntOffset) { it / 4 } +
          fadeIn(motion.expressiveEffects)) togetherWith fadeOut(motion.expressiveFastEffects)
      } else {
        fadeIn(motion.expressiveEffects) togetherWith
          (slideOutHorizontally(motion.expressiveIntOffset) { it / 4 } +
            fadeOut(motion.expressiveFastEffects))
      }
    },
    label = "phone_settings_shell",
  ) { settingsOpen ->
    if (settingsOpen) {
      Box(
        Modifier
          .fillMaxSize()
          .background(KetchTheme.colors.surface)
          .windowInsetsPadding(WindowInsets.safeDrawing),
      ) {
        SettingsHost(appState, appState.settingsRequest, onClose = shell::closeSettings)
      }
    } else {
      PhoneMainShell(shell, destinations, backState)
    }
  }
}

@Composable
private fun PhoneMainShell(
  shell: ShellState,
  destinations: List<AppDestination>,
  backState: NavigationEventState<*>,
) {
  val appState = shell.app
  val spacing = KetchTheme.spacing
  val scope = rememberCoroutineScope()
  val clipboard = rememberSystemClipboard()
  LaunchedEffect(shell) {
    snapshotFlow {
      appState.searchQuery.isNotEmpty() && shell.destination == AppDestination.Downloads
    }.collect { searching -> if (searching) shell.searchOpen = true }
  }
  val showsBottomBar = destinations.size >= BOTTOM_BAR_MIN_DESTINATIONS
  val downloads = shell.destination == AppDestination.Downloads
  val pointer = KetchTheme.density == KetchDensity.Compact
  val selecting = isSelectionMode(appState.selectedKeys.size, pointer)
  val clearance = with(LocalDensity.current) { KetchLayout.FabClearance.toPx() }
  val fabExpanded by remember(shell, clearance) {
    derivedStateOf { shell.chrome.contentOffset < clearance }
  }
  val fabShown by remember(shell) {
    derivedStateOf { shell.chrome.collapsedFraction < FAB_HIDE_FRACTION }
  }
  LaunchedEffect(appState.pendingBrowserUrl) {
    if (appState.pendingBrowserUrl != null) {
      shell.show(AppDestination.Browser)
    }
  }
  PhoneScaffold(
    chrome = shell.chrome,
    topBar = {
      PhoneTopBar(
        shell = shell,
        showsBottomBar = showsBottomBar,
      )
    },
    banners = { BannerHost(appState) },
    bottomBar = if (showsBottomBar && !(downloads && selecting)) {
      {
        PhoneBottomBar(
          destinations = destinations,
          selected = shell.destination,
          onSelect = { shell.show(it) },
          badges = navBadges(appState),
        )
      }
    } else {
      null
    },
    floating = {
      val bottomClearance = LocalBottomChrome.current?.height ?: 0.dp
      ToastHost(
        messages = appState.messages,
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .padding(horizontal = spacing.s4)
          .padding(
            bottom = when {
              !downloads -> bottomClearance + spacing.s2
              selecting -> compactSelectionBarHeight + spacing.s3
              else -> KetchLayout.FabClearance + spacing.s4
            },
          ),
      )
      val motion = KetchTheme.motion
      AnimatedVisibility(
        visible = downloads && !selecting && fabShown,
        enter = slideInVertically(motion.expressiveIntOffset) { it } +
          scaleIn(motion.expressiveFastSpatial, initialScale = 0.85f) +
          fadeIn(motion.expressiveEffects),
        exit = slideOutVertically(motion.expressiveIntOffset) { it } +
          scaleOut(motion.expressiveFastSpatial, targetScale = 0.85f) +
          fadeOut(motion.expressiveFastEffects),
        modifier = Modifier.align(Alignment.BottomEnd).padding(spacing.s4),
      ) {
        AddFab(
          expanded = fabExpanded,
          onClick = { appState.openIntake() },
          onLongClick = {
            scope.launch {
              val text = clipboard.readText()?.trim()
              if (!text.isNullOrEmpty()) appState.addDroppedText(text)
              else appState.openIntake()
            }
          },
        )
      }
    },
  ) {
    val motion = KetchTheme.motion
    val layout = LocalKetchLayout.current
    AnimatedContent(
      targetState = shell.destination,
      modifier = Modifier.fillMaxSize().predictiveBackTransform(
        transitionStateProvider = { backState.transitionState },
        shape = KetchTheme.shapes.dialog,
        reduced = motion.reduced,
      ),
      transitionSpec = {
        fadeIn(tween(durationMillis = 180, delayMillis = 60)) togetherWith
          fadeOut(tween(durationMillis = 90))
      },
      label = "phone_destination",
    ) { destination ->
      Destination(destination, appState, layout)
    }
  }
}

@Composable
private fun Destination(
  destination: AppDestination,
  appState: AppState,
  layout: KetchLayout,
) {
  when (destination) {
    AppDestination.Downloads -> DownloadsScreen(appState, layout.info, Modifier.fillMaxSize())
    AppDestination.Browser -> BrowserScreen(appState)
    AppDestination.Connections -> ConnectionsScreen(appState)
  }
}

private const val FAB_HIDE_FRACTION = 0.5f
