package com.linroid.ketch.app.android

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.res.Configuration
import android.os.Bundle
import android.os.IBinder
import android.os.Build
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import com.linroid.ketch.app.feedback.AndroidNotifier
import com.linroid.ketch.app.feedback.AppMessage
import com.linroid.ketch.app.feedback.MessageLevel
import com.linroid.ketch.app.feedback.MessagePlacement
import com.linroid.ketch.app.i18n.appLanguageContext
import com.linroid.ketch.app.i18n.load
import com.linroid.ketch.app.platform.SystemAppearance
import com.linroid.ketch.app.platform.rememberReduceMotion
import com.linroid.ketch.app.state.AppController
import com.linroid.ketch.app.state.IncomingDownloads
import com.linroid.ketch.app.state.LinkSource
import com.linroid.ketch.app.state.LocalAppState
import com.linroid.ketch.app.theme.KetchTheme
import com.linroid.ketch.app.ui.intake.IntakeHost
import com.linroid.ketch.app.ui.intake.LiteFlyoutSheet
import com.linroid.ketch.config.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

/**
 * Adds links shared from another app, text sent from a selection with "Download with Ketch", or a
 * file link chosen to download with Ketch from a browser's "Download file with" chooser, without
 * leaving that app: a translucent window that shows only the add sheet and finishes
 * once the sheet closes. The sheet's adds run on after that, and their outcome shows as a system
 * toast.
 */
class QuickAddActivity : ComponentActivity() {

  private val model: QuickAddModel by viewModels()

  override fun attachBaseContext(newBase: Context) {
    super.attachBaseContext(appLanguageContext(newBase))
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    val action = intent?.action
    if (action == AndroidNotifier.ACTION_LITE_FLYOUT) {
      model.connect()
      setContent {
        val controller = model.controller ?: return@setContent
        LiteFlyoutHost(
          controller = controller,
          onOpenFullApp = {
            startActivity(
              Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                  Intent.FLAG_ACTIVITY_SINGLE_TOP or
                  Intent.FLAG_ACTIVITY_CLEAR_TOP,
              ),
            )
            finish()
          },
          onClosed = ::finish,
        )
      }
      return
    }
    // Lite Mode for external download intents (e.g. Firefox, Titanium, or direct download links):
    // immediately enqueue in the background so the live activity notification starts without
    // opening the full app or blocking with an intake dialog.
    val externalHeaders = extractDownloaderHeaders(intent)
    val externalFileName = extractDownloaderFileName(intent)
    val hasDownloaderExtras = externalHeaders.isNotEmpty() || externalFileName != null
    val liteUrl = when (action) {
      Intent.ACTION_VIEW -> viewedLink(intent)
      Intent.ACTION_SEND, Intent.ACTION_PROCESS_TEXT -> {
        val rawShared = sharedText(intent)
        val urls = rawShared?.let {
          Regex("https?://\\S+", RegexOption.IGNORE_CASE).findAll(it).map { m -> m.value }.toList()
        }.orEmpty()
        if (urls.size == 1 && !hasDownloaderExtras && !com.linroid.ketch.app.ui.browser.isDirectDownloadUrl(urls.first())) {
          val open = Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_IN_BROWSER_URL, urls.first())
            .addFlags(
              Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
          startActivity(open)
          finish()
          return
        }
        urls.singleOrNull()?.takeIf {
          hasDownloaderExtras || com.linroid.ketch.app.ui.browser.isDirectDownloadUrl(it)
        }
      }
      else -> null
    }
    if (liteUrl != null) {
      model.connect()
      model.startLiteDownload(liteUrl, externalHeaders, externalFileName) { started ->
        if (started) {
          val feedback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
          } else {
            HapticFeedbackConstants.VIRTUAL_KEY
          }
          runCatching { window.decorView.performHapticFeedback(feedback) }
        }
        Toast.makeText(
          this,
          if (started) "Download started" else getString(R.string.quick_add_no_link),
          Toast.LENGTH_SHORT,
        ).show()
        finish()
      }
      return
    }
    // Once per share: a window recreated on rotation keeps the model and its sheet.
    if (!model.offered) {
      model.offered = true
      val incoming = model.incoming
      val offered = when (action) {
        Intent.ACTION_VIEW -> viewedLink(intent)?.let { incoming.offerLink(it, LinkSource.OpenUrl) }
        else -> sharedText(intent)?.let { incoming.offerText(it, LinkSource.Share) }
      } == true
      if (incoming.pendingLinks.value.isEmpty()) {
        if (!offered) Toast.makeText(this, R.string.quick_add_no_link, Toast.LENGTH_SHORT).show()
        finish()
        return
      }
    }
    model.connect()
    setContent {
      val controller = model.controller ?: return@setContent
      QuickAddSheet(controller, onClosed = ::finish)
    }
  }

  /** The text of a share, or the selection sent with "Download with Ketch". */
  private fun sharedText(intent: Intent?): String? = when (intent?.action) {
    Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
    Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
    else -> null
  }?.toString()?.takeIf { it.isNotBlank() }

  /**
   * The link a browser's "Download file with" chooser handed over: an `http(s)` link viewed
   * with the file's type (`null` for links of other schemes, which the main activity opens).
   */
  private fun viewedLink(intent: Intent): String? = intent.data
    ?.takeIf { it.scheme?.lowercase() in setOf("http", "https") }
    ?.toString()

  /** Reads optional Cookie/Referer/User-Agent extras forwarded by Titanium Extension / 1DM / ADM. */
  private fun extractDownloaderHeaders(intent: Intent?): Map<String, String> {
    if (intent == null) return emptyMap()
    return buildMap {
      intent.getStringExtra("extra_useragent")?.trim()?.takeIf { it.isNotEmpty() }?.let {
        put("User-Agent", it)
      }
      intent.getStringExtra("extra_referer")?.trim()?.takeIf { it.isNotEmpty() }?.let {
        put("Referer", it)
      }
      intent.getStringExtra("extra_cookies")?.trim()?.takeIf { it.isNotEmpty() }?.let {
        put("Cookie", it)
      }
    }
  }

  /** Reads an optional suggested filename forwarded by external browser extensions. */
  private fun extractDownloaderFileName(intent: Intent?): String? =
    intent?.getStringExtra("extra_filename")?.trim()?.takeIf { it.isNotEmpty() }
      ?: intent?.getStringExtra(Intent.EXTRA_TITLE)?.trim()?.takeIf { '.' in it }
}

/**
 * The add sheet alone, in the app's theme, for the links [controller] was handed. Calls
 * [onClosed] once the sheet has opened and closed again.
 */
@Composable
private fun LiteFlyoutHost(
  controller: AppController,
  onOpenFullApp: () -> Unit,
  onClosed: () -> Unit,
) {
  val state = controller.state
  val settings = controller.appSettings
  val nightMode = LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK
  val darkTheme = when (settings.themeMode) {
    ThemeMode.System -> nightMode == Configuration.UI_MODE_NIGHT_YES
    ThemeMode.Light -> false
    ThemeMode.Dark -> true
  }
  SystemAppearance(darkTheme.takeIf { settings.themeMode != ThemeMode.System })
  KetchTheme(
    darkTheme = darkTheme,
    accent = settings.accent,
    density = settings.ui.density,
    reduceMotion = settings.ui.reduceMotion || rememberReduceMotion(),
    dynamicColor = settings.ui.dynamicColor,
  ) {
    CompositionLocalProvider(LocalAppState provides state) {
      LiteFlyoutSheet(
        state = state,
        onOpenFullApp = onOpenFullApp,
        onDismiss = onClosed,
      )
    }
  }
}

@Composable
private fun QuickAddSheet(controller: AppController, onClosed: () -> Unit) {
  val state = controller.state
  val settings = controller.appSettings
  val currentOnClosed by rememberUpdatedState(onClosed)
  LaunchedEffect(state) {
    snapshotFlow { state.showAddDialog }.dropWhile { !it }.first { !it }
    currentOnClosed()
  }
  val nightMode = LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK
  val darkTheme = when (settings.themeMode) {
    ThemeMode.System -> nightMode == Configuration.UI_MODE_NIGHT_YES
    ThemeMode.Light -> false
    ThemeMode.Dark -> true
  }
  SystemAppearance(darkTheme.takeIf { settings.themeMode != ThemeMode.System })
  KetchTheme(
    darkTheme = darkTheme,
    accent = settings.accent,
    density = settings.ui.density,
    reduceMotion = settings.ui.reduceMotion || rememberReduceMotion(),
    dynamicColor = settings.ui.dynamicColor,
  ) {
    CompositionLocalProvider(LocalAppState provides state) {
      // The window and its sheet go together, so nothing is left to finish in the background.
      IntakeHost(state, canFinishInBackground = false)
    }
  }
}

/**
 * What a [QuickAddActivity] keeps while it is recreated, such as on rotation: the shared links,
 * the service binding and the controller that adds them.
 *
 * The controller and the binding outlive the window by [ADD_GRACE]. An add sent as the sheet
 * closes can finish, and the service, which is destroyed once nothing binds it unless it runs
 * downloads in the foreground, stays until it has noticed the new downloads. Meanwhile the
 * controller's toasts show as system toasts, since no window shows them.
 */
internal class QuickAddModel(application: Application) : AndroidViewModel(application) {
  /** The links shared with the window, for its controller's add sheet. */
  val incoming = IncomingDownloads()

  /** Whether the window's intent has been offered to [incoming]. */
  var offered = false

  /** The controller of the service's devices, once [connect] has bound the service. */
  var controller: AppController? by mutableStateOf(null)
    private set

  private var bound = false

  private val connection = object : ServiceConnection {
    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
      if (controller != null) return
      val service = (binder as KetchService.LocalBinder).service
      controller = AppController(
        instanceManager = service.instanceManager,
        incoming = incoming,
      ).also(::relayToasts)
    }

    override fun onServiceDisconnected(name: ComponentName) = Unit
  }

  /** Binds the service once; a recreated window reuses the binding. */
  fun connect() {
    if (bound) return
    val app = getApplication<Application>()
    val intent = Intent(app, KetchService::class.java)
    bound = app.bindService(intent, connection, Context.BIND_AUTO_CREATE)
  }

  /** Starts a single external download in Lite Mode as soon as the service connects. */
  fun startLiteDownload(
    url: String,
    headers: Map<String, String> = emptyMap(),
    fileName: String? = null,
    onDone: (Boolean) -> Unit,
  ) {
    if (offered) return
    offered = true
    lingering.launch {
      val ready = snapshotFlow { controller }.filterNotNull().first()
      ready.state.quickAdd(listOf(url), headers = headers, fileName = fileName).join()
      onDone(true)
    }
  }

  override fun onCleared() {
    if (!bound) return
    bound = false
    val app = getApplication<Application>()
    val retiring = controller
    if (retiring == null) {
      app.unbindService(connection)
      return
    }
    lingering.launch {
      delay(ADD_GRACE)
      // The service closes its devices once unbound, so the controller goes first.
      retiring.close()
      app.unbindService(connection)
    }
  }

  private fun relayToasts(controller: AppController) {
    controller.scope.launch {
      controller.messages.active.collect { active ->
        for (message in active) {
          if (message.placement != MessagePlacement.Toast) continue
          controller.messages.dismiss(message.id)
          Toast.makeText(getApplication(), message.toastText(), message.toastLength()).show()
        }
      }
    }
  }

  private suspend fun AppMessage.toastText(): String = if (level == MessageLevel.Error) {
    listOfNotNull(title, detail).map { it.load() }.joinToString("\n")
  } else {
    title.load()
  }

  private fun AppMessage.toastLength(): Int =
    if (level == MessageLevel.Error) Toast.LENGTH_LONG else Toast.LENGTH_SHORT

  private companion object {
    /** How long a closed window's controller and binding last, for the adds it sent. */
    val ADD_GRACE = 30.seconds

    /** Runs the release of controllers and bindings whose window is gone. */
    val lingering = CoroutineScope(SupervisorJob() + Dispatchers.Main)
  }
}
