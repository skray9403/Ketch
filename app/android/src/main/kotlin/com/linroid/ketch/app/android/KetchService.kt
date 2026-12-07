package com.linroid.ketch.app.android

import android.annotation.SuppressLint
import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.os.Binder
import android.os.IBinder
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.ServiceCompat
import com.linroid.ketch.adm.http.AdmHttpEngine
import com.linroid.ketch.adm.http.withNetworkInterfaces
import com.linroid.ketch.api.KetchApi
import com.linroid.ketch.api.log.KetchLogger
import com.linroid.ketch.api.log.LogLevel
import com.linroid.ketch.api.log.Logger
import com.linroid.ketch.api.log.describeCauses
import com.linroid.ketch.app.feedback.ActivityEvent
import com.linroid.ketch.app.feedback.ActivityMonitor
import com.linroid.ketch.app.feedback.ActivityRouting
import com.linroid.ketch.app.feedback.ActivitySource
import com.linroid.ketch.app.feedback.AndroidFeedbackPlayer
import com.linroid.ketch.app.feedback.AndroidNotifier
import com.linroid.ketch.app.feedback.MessageNotifications
import com.linroid.ketch.app.feedback.NotificationCopy
import com.linroid.ketch.app.feedback.OngoingPresentation
import com.linroid.ketch.app.feedback.SuccessFeedback
import com.linroid.ketch.app.feedback.UnreadableFile
import com.linroid.ketch.app.instance.InstanceFactory
import com.linroid.ketch.app.instance.InstanceManager
import com.linroid.ketch.app.instance.TrackerListStatus
import com.linroid.ketch.app.instance.isUnmeteredNow
import com.linroid.ketch.app.instance.unmeteredNetworkChanges
import com.linroid.ketch.app.instance.uploadsPaused
import com.linroid.ketch.app.state.AppController
import com.linroid.ketch.app.state.ForegroundPolicy
import com.linroid.ketch.app.state.ForegroundStatus
import com.linroid.ketch.app.state.KeepAwake
import com.linroid.ketch.app.state.LOCAL_DEVICE_ID
import com.linroid.ketch.app.state.pauseActiveTasks
import com.linroid.ketch.app.state.toKetchAccent
import com.linroid.ketch.config.DEVICE_FILE_NAME
import com.linroid.ketch.config.DeviceStore
import com.linroid.ketch.config.KetchConfig
import com.linroid.ketch.core.Ketch
import com.linroid.ketch.core.geo.DbIpCountryDatabase
import com.linroid.ketch.dash.DashDownloadSource
import com.linroid.ketch.ftp.FtpDownloadSource
import com.linroid.ketch.hls.HlsDownloadSource
import com.linroid.ketch.metalink.MetalinkDownloadSource
import com.linroid.ketch.sqlite.DriverFactory
import com.linroid.ketch.sqlite.createSqliteTaskStore
import com.linroid.ketch.torrent.TorrentConfig
import com.linroid.ketch.torrent.TorrentDownloadSource
import com.linroid.ketch.torrent.withSettings
import com.linroid.ketch.webdav.WebDavDownloadSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

@SuppressLint("InlinedApi")
class KetchService : Service() {
  private val log = KetchLogger("KetchService")

  inner class LocalBinder : Binder() {
    val service: KetchService get() = this@KetchService
  }

  lateinit var instanceManager: InstanceManager
    private set

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
  private val binder = LocalBinder()
  private val toasts = Channel<ActivityEvent>(EVENT_BUFFER, BufferOverflow.DROP_OLDEST)

  private val keepAwake = MutableStateFlow(true)
  private val foreground = MutableStateFlow(false)
  private lateinit var notifier: AndroidNotifier
  private val successFeedback by lazy { SuccessFeedback(AndroidFeedbackPlayer(this)) }
  private var isForeground by foreground::value
  private var isBound = false
  private var isStarted = false
  private val inFront = MutableStateFlow(false)
  private var heldRecovery: ActivityEvent.Recovered? = null
  private var heldUntil: TimeMark? = null
  private var lastStartId = 0
  private var followed: AppController? = null
  private var latestStatus = ForegroundStatus()

  val activityEvents: Flow<ActivityEvent> = toasts.receiveAsFlow()

  override fun onCreate() {
    super.onCreate()
    notifier = AndroidNotifier(
      context = this,
      activity = MainActivity::class.java,
      service = KetchService::class.java,
      smallIcon = R.drawable.ic_stat_ketch,
    )
    val app = application as KetchApplication
    val configStore = app.configStore
    val config = configStore.load()
    notifier.accent = config.appearance.accent.toKetchAccent()
    notifier.presentation = OngoingPresentation.of(config.notifications)
    val first = runBlocking {
      notifier.setUpChannels()
      notifier.ongoingNotification(emptyList())
    }
    enterForeground(first)
    notifier.withdrawMessages()

    keepAwake.value = config.power.keepAwake
    val driverFactory = DriverFactory(this) { unreadable ->
      app.unreadableFiles.report(UnreadableFile(UnreadableFile.Kind.Downloads, unreadable.movedTo))
    }
    val taskStore = createSqliteTaskStore(driverFactory)
    val instanceName = config.name ?: deviceName()
    val instanceId = DeviceStore(File(filesDir, DEVICE_FILE_NAME).path).instanceId()
    val torrentSource = TorrentDownloadSource(
      TorrentConfig(stateDirectory = filesDir.resolve("torrent-state").absolutePath)
        .withSettings(config.torrent.engineSettings)
        .copy(proxy = config.torrentProxy),
      uploadsPaused = uploadsPaused(config.torrent, isUnmeteredNow(this)),
    )
    instanceManager = InstanceManager(
      factory = InstanceFactory(
        deviceName = instanceName,
        instanceId = instanceId,
        embeddedFactory = {
          val connectivityManager = getSystemService(ConnectivityManager::class.java)
          val httpEngine = AdmHttpEngine.withNetworkInterfaces(connectivityManager)
          Ketch(
            httpEngine = httpEngine,
            taskStore = taskStore,
            config = config.download,
            name = instanceName,
            logger = Logger.combine(
              Logger.console(LogLevel.DEBUG),
              app.fileLogger
            ),
            additionalSources = listOf(
              FtpDownloadSource(), torrentSource,
              HlsDownloadSource(httpEngine), DashDownloadSource(httpEngine),
              MetalinkDownloadSource(httpEngine), WebDavDownloadSource(httpEngine),
            ),
            countries = DbIpCountryDatabase(File(noBackupFilesDir, COUNTRY_DATABASE_FILE)),
            instanceId = instanceId,
          )
        },
        applyTorrentSettings = { torrentSource.applySettings(it.engineSettings) },
        torrentEngineSettings = torrentSource.settings,
        trackerList = torrentSource.trackerLists.map { lists ->
          lists.map {
            TrackerListStatus(it.url.orEmpty(), it.trackers, it.updatedAt, it.failed, it.updating)
          }
        },
        refreshTrackerList = torrentSource::refreshTrackerLists,
        uploadNetwork = unmeteredNetworkChanges(this),
        pauseUploads = torrentSource::setUploadsPaused,
      ),
      configStore = configStore,
    )
    val embedded = checkNotNull(instanceManager.embedded) { "No embedded instance" }
    startForegroundMonitor(embedded)
    startActivityMonitor(embedded)
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    isStarted = true
    lastStartId = startId
    when (intent?.action) {
      AndroidNotifier.ACTION_REPOST_NOTIFICATION -> scope.launch {
        if (isForeground && latestStatus.isRequired) enterForeground(ongoing())
      }
      AndroidNotifier.ACTION_PAUSE_ALL -> pauseAll()
      AndroidNotifier.ACTION_CANCEL_ALL -> cancelAll()
      ACTION_TOGGLE_PAUSE_ALL -> togglePauseAll()
    }
    return START_STICKY
  }

  fun setInFront(inFront: Boolean) {
    this.inFront.value = inFront
    if (!inFront) return
    val held = heldRecovery ?: return
    heldRecovery = null
    if (heldUntil?.hasNotPassedNow() == true) toasts.trySend(held)
  }

  fun follow(controller: AppController) {
    followed = controller
    controller.scope.launch {
      MessageNotifications.follow(
        messages = controller.messages,
        notifier = notifier,
        settings = { controller.appSettings.config.notifications },
        inFront = inFront,
      )
    }
    controller.scope.launch {
      snapshotFlow { controller.appSettings.config.power.keepAwake }
        .collect { if (followed === controller) keepAwake.value = it }
    }
    controller.scope.launch {
      snapshotFlow { OngoingPresentation.of(controller.appSettings.config.notifications) }
        .collect { if (followed === controller) present(it) }
    }
  }

  override fun onBind(intent: Intent?): IBinder {
    isBound = true
    return binder
  }

  override fun onRebind(intent: Intent?) {
    isBound = true
  }

  override fun onUnbind(intent: Intent?): Boolean {
    isBound = false
    if (!isForeground) stop()
    return true
  }

  override fun onTimeout(startId: Int, fgsType: Int) {
    log.w { "Reached the time limit for data sync in the foreground, stopping" }
    leaveForeground()
    isStarted = false
    stopSelf()
  }

  override fun onDestroy() {
    super.onDestroy()
    instanceManager.close()
    scope.cancel()
  }

  private fun startForegroundMonitor(embedded: KetchApi) {
    val statuses = ForegroundPolicy
      .observe(embedded.tasks)
      .flowOn(Dispatchers.Default)
      .shareIn(scope, SharingStarted.Eagerly, replay = 1)
    scope.launch {
      KeepAwake.follow(
        inhibitor = WakeLockInhibitor(this@KetchService),
        statuses = combine(statuses, foreground) { status, inForeground ->
          if (inForeground) status else ForegroundStatus()
        },
        enabled = keepAwake,
      )
    }
    scope.launch {
      statuses.collectLatest { status ->
        latestStatus = status
        if (!status.isRequired) {
          if (isForeground) {
            log.i { "Leaving the foreground" }
            leaveForeground()
            if (!isBound) stop()
          }
          return@collectLatest
        }
        if (isForeground) {
          notifier.refreshOngoing(ongoing())
        } else {
          log.i { "Entering the foreground: $status" }
          enterForeground(ongoing())
        }
        keepStarted()
        while (status.downloading > 0) {
          delay(ForegroundPolicy.samplePeriod)
          if (!isForeground) break
          notifier.refreshOngoing(ongoing())
        }
      }
    }
  }

  private fun startActivityMonitor(embedded: KetchApi) {
    val source = ActivitySource(LOCAL_DEVICE_ID, embedded.tasks)
    val monitor = ActivityMonitor(flowOf(listOf(source)), scope)
    scope.launch {
      monitor.events.collect { event ->
        val copy = route(event) ?: return@collect
        withContext(Dispatchers.IO) { notifier.notify(event, copy) }
      }
    }
  }

  private suspend fun route(event: ActivityEvent): NotificationCopy? {
    val config = loadConfig()
    notifier.accent = config.appearance.accent.toKetchAccent()
    val settings = config.notifications
    val delivery = ActivityRouting.deliveryOf(event, settings, inFront.value)
    successFeedback.reported(event, delivery, settings, notificationsAlert = true)
    if (delivery.toast) {
      toasts.trySend(event)
    } else if (event is ActivityEvent.Recovered &&
      ActivityRouting.deliveryOf(event, settings, inFront = true).toast
    ) {
      heldRecovery = event
      heldUntil = TimeSource.Monotonic.markNow() + RECOVERY_HOLD
    }
    return if (delivery.notify) ActivityRouting.copyOf(event) else null
  }

  private fun togglePauseAll() {
    val embedded = instanceManager.embedded ?: return
    scope.launch {
      val tasks = embedded.tasks.value
      val hasActive = tasks.any {
        val s = it.state.value
        s is com.linroid.ketch.api.DownloadState.Downloading || s is com.linroid.ketch.api.DownloadState.Queued
      }
      if (hasActive) {
        pauseAll()
      } else {
        tasks.filter { it.state.value is com.linroid.ketch.api.DownloadState.Paused }
          .forEach { runCatching { it.resume() } }
      }
      KetchDownloadsWidget.requestUpdate(this@KetchService)
    }
  }

  private fun pauseAll() {
    val embedded = instanceManager.embedded ?: return
    scope.launch {
      log.i { "Pausing all downloads from the notification" }
      pauseActiveTasks({ embedded.tasks.value }).failures.forEach { (task, e) ->
        log.w { "Couldn't pause taskId=${task.taskId}: ${e.describeCauses()}" }
      }
    }
  }

  private fun cancelAll() {
    val embedded = instanceManager.embedded ?: return
    scope.launch {
      log.i { "Cancelling all downloads from the notification" }
      embedded.tasks.value.filter { task ->
        val s = task.state.value
        s is com.linroid.ketch.api.DownloadState.Downloading ||
          s is com.linroid.ketch.api.DownloadState.Queued ||
          s is com.linroid.ketch.api.DownloadState.Paused ||
          s is com.linroid.ketch.api.DownloadState.Scheduled
      }.forEach { task ->
        runCatching { task.cancel() }.onFailure { e ->
          log.w { "Couldn't cancel taskId=${task.taskId}: ${e.describeCauses()}" }
        }
      }
    }
  }

  private fun loadConfig(): KetchConfig = try {
    instanceManager.configStore?.load() ?: KetchConfig()
  } catch (e: Exception) {
    log.w { "Couldn't read config.toml: ${e.describeCauses()}" }
    KetchConfig()
  }

  private suspend fun ongoing(): Notification =
    notifier.ongoingNotification(
      tasks = instanceManager.embedded?.tasks?.value.orEmpty(),
    )

  private suspend fun present(presentation: OngoingPresentation) {
    if (notifier.presentation == presentation) return
    log.i { "Showing the ongoing notification as $presentation" }
    notifier.presentation = presentation
    notifier.setUpChannels()
    if (isForeground && latestStatus.isRequired) enterForeground(ongoing())
    notifier.removeUnusedChannel()
  }

  private fun enterForeground(notification: Notification) {
    try {
      ServiceCompat.startForeground(
        this,
        AndroidNotifier.ONGOING_ID,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
      )
      isForeground = true
    } catch (e: IllegalStateException) {
      log.w { "Could not enter the foreground: ${e.describeCauses()}" }
    }
  }

  private fun leaveForeground() {
    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    isForeground = false
  }

  private fun keepStarted() {
    if (isStarted || !isForeground) return
    try {
      startService(Intent(this, KetchService::class.java))
      isStarted = true
    } catch (e: IllegalStateException) {
      log.w { "Could not start the service: ${e.describeCauses()}" }
    }
  }

  private fun stop() {
    if (stopSelfResult(lastStartId)) isStarted = false
  }

  companion object {
    const val ACTION_TOGGLE_PAUSE_ALL = "com.linroid.ketch.app.ACTION_TOGGLE_PAUSE_ALL"
    private const val EVENT_BUFFER = 64
    private val RECOVERY_HOLD = 30.seconds
  }
}

private const val COUNTRY_DATABASE_FILE = "dbip-country-lite.csv.gz"
