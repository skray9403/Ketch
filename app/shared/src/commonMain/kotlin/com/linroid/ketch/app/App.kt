package com.linroid.ketch.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import com.linroid.ketch.app.feedback.ActivityEvent
import com.linroid.ketch.app.instance.InstanceManager
import com.linroid.ketch.app.log.FileLogger
import com.linroid.ketch.app.platform.SystemAppearance
import com.linroid.ketch.app.platform.rememberReduceMotion
import com.linroid.ketch.app.state.AppController
import com.linroid.ketch.app.state.IncomingDownloads
import com.linroid.ketch.app.state.rememberAppController
import com.linroid.ketch.app.theme.KetchTheme
import com.linroid.ketch.app.theme.isDark
import com.linroid.ketch.app.ui.AppShell
import com.linroid.ketch.config.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

@Composable
fun App(
  instanceManager: InstanceManager,
  openSettingsRequests: Flow<Unit> = emptyFlow(),
  incoming: IncomingDownloads? = null,
  fileLogger: FileLogger? = null,
  activityEvents: Flow<ActivityEvent> = emptyFlow(),
) {
  App(
    controller = rememberAppController(instanceManager, incoming),
    activityEvents = activityEvents,
    openSettingsRequests = openSettingsRequests,
    fileLogger = fileLogger,
  )
}

@Composable
fun App(
  controller: AppController,
  activityEvents: Flow<ActivityEvent> = emptyFlow(),
  openSettingsRequests: Flow<Unit> = emptyFlow(),
  fileLogger: FileLogger? = null,
) {
  LaunchedEffect(controller, activityEvents) {
    activityEvents.collect { controller.state.report(it) }
  }
  val appSettings = controller.appSettings
  val darkTheme = appSettings.themeMode.isDark()
  SystemAppearance(darkTheme.takeIf { appSettings.themeMode != ThemeMode.System })
  val systemReducesMotion = rememberReduceMotion()
  key(appSettings.language) {
    KetchTheme(
      darkTheme = darkTheme,
      accent = appSettings.accent,
      density = appSettings.ui.density,
      reduceMotion = appSettings.ui.reduceMotion || systemReducesMotion,
      zoom = appSettings.zoomScale,
      dynamicColor = appSettings.ui.dynamicColor,
    ) {
      AppShell(controller.state, openSettingsRequests, fileLogger)
    }
  }
}

@Composable
fun ServiceBindingPlaceholder() {
  KetchTheme(darkTheme = ThemeMode.System.isDark()) {
    Surface(modifier = Modifier.fillMaxSize()) {
      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
      }
    }
  }
}
