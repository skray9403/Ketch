package com.linroid.ketch.app.android

import android.Manifest
import android.app.AlertDialog
import android.app.Application
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.content.Context.BIND_AUTO_CREATE
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import com.linroid.ketch.api.log.KetchLogger
import com.linroid.ketch.app.App
import com.linroid.ketch.app.feedback.AndroidNotifier
import com.linroid.ketch.app.feedback.MessageNotifications
import com.linroid.ketch.app.feedback.MessageTap
import com.linroid.ketch.app.feedback.NotificationLink
import com.linroid.ketch.app.feedback.open
import com.linroid.ketch.app.i18n.appLanguageContext
import com.linroid.ketch.app.instance.InstanceManager
import com.linroid.ketch.app.platform.AndroidSystemNotifications
import com.linroid.ketch.app.platform.LocalSystemNotifications
import com.linroid.ketch.app.state.AppController
import com.linroid.ketch.app.state.LinkSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.time.Clock

class MainActivity : ComponentActivity() {

  private val model: MainModel by viewModels()
  private var notificationLink: NotificationLink? by mutableStateOf(null)
  private var messageTap: MessageTap? by mutableStateOf(null)
  private var pendingBrowserUrl: String? by mutableStateOf(null)
  private val ketchApplication get() = application as KetchApplication
  private val requestNotificationPermission = registerForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { }
  private val requestExternalStoragePermission = registerForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { }
  private val permissionPrefs by lazy { getSharedPreferences(PERMISSION_PREFS, MODE_PRIVATE) }
  private var notificationOffer: Job? = null
  private var notificationRationale: AlertDialog? = null

  override fun attachBaseContext(newBase: Context) {
    super.attachBaseContext(appLanguageContext(newBase))
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    requestExternalStoragePermissionIfNeeded()
    model.connect()
    lifecycleScope.launch {
      snapshotFlow { model.service }.collect { connected ->
        notificationOffer?.cancel()
        if (connected == null) return@collect
        connected.setInFront(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        offerNotifications(connected.instanceManager)
      }
    }
    val launchedFromHistory = (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
    if (savedInstanceState == null && !launchedFromHistory) {
      handleIntent(intent)
    }
    setContent {
      ReportDrawnWhen { model.service != null && model.controller != null }
      val svc = model.service
      val controller = model.controller
      if (svc == null || controller == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          CircularProgressIndicator()
        }
        return@setContent
      }
      val link = notificationLink
      LaunchedEffect(controller, link) {
        if (link == null) return@LaunchedEffect
        controller.state.open(link)
        notificationLink = null
      }
      val tap = messageTap
      LaunchedEffect(controller, tap) {
        if (tap == null) return@LaunchedEffect
        MessageNotifications.open(controller.messages, tap.id, tap.postedAt)
        messageTap = null
      }
      val browserUrl = pendingBrowserUrl
      LaunchedEffect(controller, browserUrl) {
        if (browserUrl == null) return@LaunchedEffect
        controller.state.openInBrowser(browserUrl)
        pendingBrowserUrl = null
      }
      val systemNotifications = remember { AndroidSystemNotifications(this) }
      CompositionLocalProvider(
        LocalSystemNotifications provides systemNotifications,
      ) {
        App(
          controller,
          activityEvents = svc.activityEvents,
          fileLogger = ketchApplication.fileLogger,
        )
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    handleIntent(intent)
  }

  override fun onResume() {
    super.onResume()
    model.service?.setInFront(true)
  }

  override fun onPause() {
    model.service?.setInFront(false)
    super.onPause()
  }

  private fun handleIntent(intent: Intent?) {
    val tap = AndroidNotifier.messageTapOf(intent)
    if (tap != null) {
      messageTap = tap
      return
    }
    val link = AndroidNotifier.linkOf(intent)
    if (link != null) {
      if (link.retry) link.taskKey?.let { AndroidNotifier.cancel(this, it) }
      notificationLink = link
      return
    }
    val openInBrowserUrl = intent?.getStringExtra(EXTRA_OPEN_IN_BROWSER_URL)?.trim()
    if (!openInBrowserUrl.isNullOrEmpty()) {
      pendingBrowserUrl = openInBrowserUrl
      return
    }
    if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
      val shared = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
      if (shared.isNotEmpty()) {
        val url = Regex("https?://\\S+", RegexOption.IGNORE_CASE).find(shared)?.value ?: shared
        if (com.linroid.ketch.app.ui.browser.isDirectDownloadUrl(url)) {
          ketchApplication.incoming.offerLink(url, LinkSource.OpenUrl)
        } else {
          pendingBrowserUrl = url
        }
      }
      return
    }
    if (intent?.action != Intent.ACTION_VIEW) return
    val uri = intent.data ?: return
    when (uri.scheme?.lowercase()) {
      ContentResolver.SCHEME_CONTENT, ContentResolver.SCHEME_FILE -> ketchApplication.openFile(uri)
      else -> ketchApplication.incoming.offerLink(uri.toString(), LinkSource.OpenUrl)
    }
  }

  override fun onDestroy() {
    super.onDestroy()
    notificationRationale?.dismiss()
  }

  private fun offerNotifications(manager: InstanceManager) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !shouldOfferNotifications()) {
      return
    }
    val since = Clock.System.now()
    val added = manager.embedded?.tasks
      ?.filter { list -> list.any { it.createdAt >= since } } ?: return
    notificationOffer?.cancel()
    notificationOffer = lifecycleScope.launch {
      if (!permissionPrefs.getBoolean(KEY_NOTIFICATIONS_DUE, false)) {
        added.first()
        permissionPrefs.edit { putBoolean(KEY_NOTIFICATIONS_DUE, true) }
      }
      withStarted { showNotificationRationale() }
    }
  }

  @RequiresApi(Build.VERSION_CODES.TIRAMISU)
  private fun shouldOfferNotifications(): Boolean {
    val permission = Manifest.permission.POST_NOTIFICATIONS
    return checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED &&
      !permissionPrefs.getBoolean(KEY_NOTIFICATIONS_OFFERED, false)
  }

  @RequiresApi(Build.VERSION_CODES.TIRAMISU)
  private fun showNotificationRationale() {
    if (!shouldOfferNotifications()) return
    val answered = {
      permissionPrefs.edit {
        putBoolean(KEY_NOTIFICATIONS_OFFERED, true)
        remove(KEY_NOTIFICATIONS_DUE)
      }
    }
    notificationRationale = AlertDialog.Builder(this, dialogTheme())
      .setTitle(R.string.notifications_offer_title)
      .setMessage(R.string.notifications_offer_message)
      .setPositiveButton(R.string.notifications_offer_allow) { _, _ ->
        answered()
        requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
      }
      .setNegativeButton(R.string.notifications_offer_not_now) { _, _ -> answered() }
      .setOnCancelListener { answered() }
      .show()
  }

  private fun dialogTheme(): Int {
    val nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
    return if (nightMode == Configuration.UI_MODE_NIGHT_YES) {
      android.R.style.Theme_DeviceDefault_Dialog_Alert
    } else {
      android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
    }
  }

  private fun requestExternalStoragePermissionIfNeeded() {
    if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P) {
      return
    }
    val permission = Manifest.permission.WRITE_EXTERNAL_STORAGE
    if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
      return
    }
    requestExternalStoragePermission.launch(permission)
  }

  companion object {
    internal const val EXTRA_OPEN_IN_BROWSER_URL = "com.linroid.ketch.extra.OPEN_IN_BROWSER_URL"
    private const val PERMISSION_PREFS = "permissions"
    private const val KEY_NOTIFICATIONS_OFFERED = "notifications_offered"
    private const val KEY_NOTIFICATIONS_DUE = "notifications_due"
  }
}

internal class MainModel(application: Application) : AndroidViewModel(application) {
  private val log = KetchLogger("MainModel")

  var service: KetchService? by mutableStateOf(null)
    private set

  var controller: AppController? by mutableStateOf(null)
    private set

  private var bound = false

  private val connection = object : ServiceConnection {
    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
      val connected = (binder as KetchService.LocalBinder).service
      controller?.close()
      val app = getApplication<KetchApplication>()
      controller = AppController(
        instanceManager = connected.instanceManager,
        incoming = app.incoming,
        unreadableFiles = app.unreadableFiles,
      ).also(connected::follow)
      service = connected
    }

    override fun onServiceDisconnected(name: ComponentName) {
      service = null
      controller?.close()
      controller = null
    }
  }

  fun connect() {
    if (bound) return
    val app = getApplication<Application>()
    bound = app.bindService(Intent(app, KetchService::class.java), connection, BIND_AUTO_CREATE)
  }

  override fun onCleared() {
    controller?.close()
    controller = null
    service = null
    if (!bound) return
    bound = false
    getApplication<Application>().unbindService(connection)
  }
}
