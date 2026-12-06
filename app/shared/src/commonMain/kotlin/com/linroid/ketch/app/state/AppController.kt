package com.linroid.ketch.app.state

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import com.linroid.ketch.api.log.KetchLogger
import com.linroid.ketch.api.log.describeCauses
import com.linroid.ketch.app.feedback.MessageCenter
import com.linroid.ketch.app.feedback.UnreadableFiles
import com.linroid.ketch.app.instance.InstanceManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.coroutines.CoroutineContext
import kotlin.time.Clock
import kotlin.time.TimeSource

/**
 * Owns the app's state outside of any composition.
 */
class AppController(
  val instanceManager: InstanceManager,
  incoming: IncomingDownloads = IncomingDownloads(),
  context: CoroutineContext = Dispatchers.Main,
  clock: Clock = Clock.System,
  unreadableFiles: UnreadableFiles = UnreadableFiles(),
  listDispatcher: CoroutineDispatcher = Dispatchers.Default,
  timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) {
  private val log = KetchLogger("AppController")
  private var closed = false

  val scope: CoroutineScope = CoroutineScope(
    SupervisorJob() + context + CoroutineExceptionHandler { _, e ->
      log.e(e) { "Uncaught failure in the app scope: ${e.describeCauses()}" }
    },
  )

  val appSettings: AppSettingsController = AppSettingsController(instanceManager.configStore)

  val state: AppState = AppState(
    instanceManager = instanceManager,
    scope = scope,
    appSettings = appSettings,
    incoming = incoming,
    messages = MessageCenter(clock = clock),
    clock = clock,
    unreadableFiles = unreadableFiles,
    listDispatcher = listDispatcher,
    timeSource = timeSource,
  )

  val messages: MessageCenter get() = state.messages
  val taskList: TaskListModel get() = state.taskList
  val pulse: PulseModel get() = state.pulse

  fun close() {
    if (closed) return
    closed = true
    state.close()
    scope.cancel()
  }
}

@Composable
fun rememberAppController(
  instanceManager: InstanceManager,
  incoming: IncomingDownloads? = null,
  unreadableFiles: UnreadableFiles? = null,
): AppController {
  val controller = remember(
    instanceManager,
    incoming,
    unreadableFiles,
  ) {
    AppController(
      instanceManager = instanceManager,
      incoming = incoming ?: IncomingDownloads(),
      unreadableFiles = unreadableFiles ?: UnreadableFiles(),
    )
  }
  DisposableEffect(controller) {
    onDispose { controller.close() }
  }
  return controller
}
