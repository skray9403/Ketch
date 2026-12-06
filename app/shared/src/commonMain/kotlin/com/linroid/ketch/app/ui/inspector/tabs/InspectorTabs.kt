package com.linroid.ketch.app.ui.inspector.tabs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import com.linroid.ketch.api.DownloadState
import com.linroid.ketch.app.i18n.UiText
import com.linroid.ketch.app.i18n.text
import com.linroid.ketch.app.state.AppState
import com.linroid.ketch.app.state.TaskRow
import com.linroid.ketch.app.state.awaitsFileSelection
import com.linroid.ketch.app.state.catchingUnlessCancelled
import com.linroid.ketch.torrent.api.TorrentCapability
import com.linroid.ketch.torrent.api.TorrentFeatures
import ketch.app.shared.generated.resources.Res
import ketch.app.shared.generated.resources.inspector_tab_activity
import ketch.app.shared.generated.resources.inspector_tab_connections
import ketch.app.shared.generated.resources.inspector_tab_files
import ketch.app.shared.generated.resources.inspector_tab_overview
import ketch.app.shared.generated.resources.inspector_tab_trackers
import org.jetbrains.compose.resources.StringResource

/** A tab of the task inspector. */
enum class InspectorTab(private val resource: StringResource) {
  /** State, controls and details. */
  Overview(Res.string.inspector_tab_overview),

  /** Each connection of an HTTP or FTP download; see [ConnectionsTab]. */
  Connections(Res.string.inspector_tab_connections),

  /** Each file or variant of a task with several, such as a torrent; see [FilesTab]. */
  Files(Res.string.inspector_tab_files),

  /** A torrent's own trackers and how each answers; see [TrackersTab]. */
  Trackers(Res.string.inspector_tab_trackers),

  /** Speed over the last five minutes and the session's events; see [ActivityTab]. */
  Activity(Res.string.inspector_tab_activity);

  /** The tab's name. */
  val title: UiText get() = resource.text()
}

/**
 * The tabs the inspector offers for [row], in order, leaving out any with nothing to show:
 * Overview; for a torrent, Files once its files are known, or while it waits for them to be
 * chosen on a device that lists them ([TorrentFeatures.CONTROL] among its [features]);
 * for other tasks, Connections while an HTTP or FTP task has unfinished segments, and Files when
 * the source lists files or variants; for a torrent on a device that lists its [trackers],
 * Trackers; and Activity once the task has a speed [history] or a
 * [timeline].
 */
fun inspectorTabs(
  row: TaskRow,
  features: Set<String> = emptySet(),
  trackers: Boolean = false,
): List<InspectorTab> = buildList {
  add(InspectorTab.Overview)
  if (row.isTorrent) {
    val listsFiles = row.state.awaitsFileSelection && TorrentFeatures.CONTROL in features
    if (taskFileCount(row, filesSelectable(row, features)) > 0 || listsFiles) {
      add(InspectorTab.Files)
    }
  } else {
    if (connectionsCount(row) > 0) add(InspectorTab.Connections)
    if (taskFileCount(row, filesSelectable(row, features)) > 0) add(InspectorTab.Files)
  }
  if (row.isTorrent && trackers) add(InspectorTab.Trackers)
}

/**
 * The number after the tab's [InspectorTab.title] for [row] on a device that reports
 * [features], such as 8 in "Connections 8": the connections still downloading, or the task's
 * files; `null` for the other tabs and while there are none.
 */
fun InspectorTab.count(row: TaskRow, features: Set<String> = emptySet()): Int? = when (this) {
  InspectorTab.Connections -> connectionsCount(row)
  InspectorTab.Files -> taskFileCount(row, filesSelectable(row, features)).takeIf { it > 0 }
  InspectorTab.Overview, InspectorTab.Trackers, InspectorTab.Activity -> null
}

/** What the device of [row] reports in its features, as it changes. */
@Composable
fun rememberFeatures(state: AppState, row: TaskRow): Set<String> {
  val deviceId = row.key.deviceId
  return remember(deviceId) { state.featuresOf(deviceId) }
}

@Composable
fun rememberInspectorTabs(state: AppState, row: TaskRow): List<InspectorTab> {
  val features = rememberFeatures(state, row)
  val trackers = rememberListsTrackers(state, row, features)
  return remember(row, features, trackers) {
    inspectorTabs(row, features, trackers)
  }
}

/** Whether the device of the torrent [row] lists a torrent's trackers; false until it says so. */
@Composable
private fun rememberListsTrackers(state: AppState, row: TaskRow, features: Set<String>): Boolean {
  if (!row.isTorrent) return false
  val deviceId = row.key.deviceId
  val controller = remember(features, deviceId) { state.torrentControllerOf(deviceId) }
  val lists by produceState(false, controller) {
    value = controller != null && catchingUnlessCancelled {
      controller.capabilities().supports(TorrentCapability.TRACKERS)
    }.getOrDefault(false)
  }
  return lists
}

/** Unfinished segments of an HTTP or FTP task that has not completed or been canceled. */
private fun connectionsCount(row: TaskRow): Int = when (row.state) {
  is DownloadState.Completed, is DownloadState.Canceled -> 0
  else -> row.segments.count { !it.isComplete }
}
