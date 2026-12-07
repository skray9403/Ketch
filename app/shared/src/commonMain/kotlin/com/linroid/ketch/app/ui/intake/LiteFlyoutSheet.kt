package com.linroid.ketch.app.ui.intake

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.linroid.ketch.api.DownloadPriority
import com.linroid.ketch.api.DownloadState
import com.linroid.ketch.api.DownloadTask
import com.linroid.ketch.app.components.KetchButton
import com.linroid.ketch.app.components.KetchButtonSize
import com.linroid.ketch.app.components.KetchButtonVariant
import com.linroid.ketch.app.components.KetchIconButton
import com.linroid.ketch.app.components.KetchMenu
import com.linroid.ketch.app.components.LaneStrip
import com.linroid.ketch.app.components.LaneStripDefaults
import com.linroid.ketch.app.i18n.UiText
import com.linroid.ketch.app.i18n.resolve
import com.linroid.ketch.app.i18n.sizeText
import com.linroid.ketch.app.i18n.speedText
import com.linroid.ketch.app.icons.KetchIcon
import com.linroid.ketch.app.platform.FileActions
import com.linroid.ketch.app.platform.SystemClipboard
import com.linroid.ketch.app.platform.rememberFileActions
import com.linroid.ketch.app.platform.rememberSystemClipboard
import com.linroid.ketch.app.state.AppState
import com.linroid.ketch.app.theme.KetchTheme
import com.linroid.ketch.app.util.displayName
import kotlinx.coroutines.launch

/**
 * Lightweight download flyout shown when tapping the live activity notification in Lite Mode.
 * Mirrors the in-app detail flyout with pill actions, overflow menu (copy link, connections,
 * priority, remove), segmented progress bar, and compact Details rows, plus a Full Screen button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiteFlyoutSheet(
  state: AppState,
  onOpenFullApp: () -> Unit,
  onDismiss: () -> Unit,
) {
  val colors = KetchTheme.colors
  val spacing = KetchTheme.spacing
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  val fileActions = rememberFileActions()
  val clipboard = rememberSystemClipboard()
  val tasksFlow = state.instanceManager.localEntry?.instance?.tasks
  val allTasks by (tasksFlow?.collectAsState() ?: remember {
    mutableStateOf(emptyList())
  })
  val activeTasks = allTasks.filter { task ->
    val s = task.state.value
    s is DownloadState.Downloading ||
      s is DownloadState.Paused ||
      s is DownloadState.Queued ||
      s is DownloadState.Scheduled
  }
  val displayTasks = if (activeTasks.size >= 3) {
    activeTasks.take(5)
  } else {
    val activeIds = activeTasks.mapTo(mutableSetOf()) { it.taskId }
    val recent = allTasks.filter { it.taskId !in activeIds }.take(4 - activeTasks.size)
    activeTasks + recent
  }
  var expandedTaskId by remember(displayTasks.map { it.taskId }) {
    mutableStateOf(displayTasks.firstOrNull()?.taskId)
  }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = colors.surface,
    contentColor = colors.textPrimary,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = spacing.s4, vertical = spacing.s2)
        .padding(bottom = spacing.s6),
      verticalArrangement = Arrangement.spacedBy(spacing.s3),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = "Downloads",
          style = KetchTheme.typography.titleM,
          color = colors.textPrimary,
        )
        KetchButton(
          text = "Full Screen",
          onClick = onOpenFullApp,
          variant = KetchButtonVariant.Tonal,
          size = KetchButtonSize.Small,
          leadingIcon = KetchIcon.Open,
        )
      }

      if (displayTasks.isEmpty()) {
        Text(
          text = "No downloads yet",
          style = KetchTheme.typography.body,
          color = colors.textSecondary,
          modifier = Modifier.padding(vertical = spacing.s2),
        )
      } else {
        displayTasks.forEachIndexed { index, task ->
          if (index > 0) {
            HorizontalDivider(color = colors.divider)
          }
          val isExpanded = displayTasks.size == 1 || expandedTaskId == task.taskId
          LiteFlyoutRow(
            task = task,
            expanded = isExpanded,
            onToggleExpand = {
              if (displayTasks.size > 1) {
                expandedTaskId = if (expandedTaskId == task.taskId) null else task.taskId
              }
            },
            fileActions = fileActions,
            clipboard = clipboard,
          )
        }
      }
    }
  }
}

@Composable
private fun LiteFlyoutRow(
  task: DownloadTask,
  expanded: Boolean,
  onToggleExpand: () -> Unit,
  fileActions: FileActions?,
  clipboard: SystemClipboard,
) {
  val colors = KetchTheme.colors
  val spacing = KetchTheme.spacing
  val scope = rememberCoroutineScope()
  val dlState by task.state.collectAsState()
  val segments by task.segments.collectAsState()
  val req by task.requestState.collectAsState()
  var menuOpen by remember { mutableStateOf(false) }
  var showFullLink by remember { mutableStateOf(false) }
  var copiedNotice by remember { mutableStateOf(false) }

  val host = remember(req.url) { extractHost(req.url) }
  val scheme = remember(req.url) { req.url.substringBefore("://", "").uppercase() }
  val hasCookies = remember(req.headers) {
    req.headers.keys.any { it.equals("cookie", ignoreCase = true) }
  }

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = spacing.s1),
    verticalArrangement = Arrangement.spacedBy(spacing.s2),
  ) {
    // Header: filename + live status/speed/ETA + quick collapse/expand
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .clickable(onClick = onToggleExpand),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(spacing.s2),
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = displayName(req),
          style = KetchTheme.typography.bodyStrong,
          color = colors.textPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        val subtitle = formatStatusLine(dlState, host)
        if (subtitle.isNotEmpty()) {
          Text(
            text = subtitle,
            style = KetchTheme.typography.caption.copy(fontFeatureSettings = "tnum"),
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      if (!expanded) {
        val isPaused = dlState is DownloadState.Paused
        if (dlState is DownloadState.Downloading || isPaused) {
          KetchIconButton(
            icon = if (isPaused) KetchIcon.Play else KetchIcon.Pause,
            contentDescription = if (isPaused) "Resume" else "Pause",
            onClick = {
              scope.launch { if (isPaused) task.resume() else task.pause() }
            },
            size = KetchButtonSize.Small,
          )
        }
      }
    }

    LaneStrip(
      state = dlState,
      segments = segments,
      height = LaneStripDefaults.CellHeight,
      modifier = Modifier.fillMaxWidth(),
    )

    if (expanded) {
      // Action pill row matching the in-app inspector flyout
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s2),
      ) {
        when (val s = dlState) {
          is DownloadState.Downloading, is DownloadState.Queued, is DownloadState.Scheduled -> {
            KetchButton(
              text = "Pause",
              onClick = { scope.launch { task.pause() } },
              variant = KetchButtonVariant.Primary,
              size = KetchButtonSize.Small,
              leadingIcon = KetchIcon.Pause,
            )
            KetchButton(
              text = "Cancel",
              onClick = { scope.launch { task.cancel() } },
              variant = KetchButtonVariant.Secondary,
              size = KetchButtonSize.Small,
              leadingIcon = KetchIcon.Close,
            )
          }
          is DownloadState.Paused -> {
            KetchButton(
              text = "Resume",
              onClick = { scope.launch { task.resume() } },
              variant = KetchButtonVariant.Primary,
              size = KetchButtonSize.Small,
              leadingIcon = KetchIcon.Play,
            )
            KetchButton(
              text = "Cancel",
              onClick = { scope.launch { task.cancel() } },
              variant = KetchButtonVariant.Secondary,
              size = KetchButtonSize.Small,
              leadingIcon = KetchIcon.Close,
            )
          }
          is DownloadState.Completed -> {
            if (fileActions != null) {
              KetchButton(
                text = "Open",
                onClick = { scope.launch { runCatching { fileActions.open(s.outputPath) } } },
                variant = KetchButtonVariant.Primary,
                size = KetchButtonSize.Small,
                leadingIcon = KetchIcon.Open,
              )
              if (fileActions.canShare) {
                KetchButton(
                  text = "Share",
                  onClick = { scope.launch { runCatching { fileActions.share(s.outputPath) } } },
                  variant = KetchButtonVariant.Secondary,
                  size = KetchButtonSize.Small,
                  leadingIcon = KetchIcon.Open,
                )
              }
            }
          }
          is DownloadState.Failed, DownloadState.Canceled -> {
            KetchButton(
              text = "Download again",
              onClick = { scope.launch { task.resume() } },
              variant = KetchButtonVariant.Primary,
              size = KetchButtonSize.Small,
              leadingIcon = KetchIcon.Retry,
            )
          }
        }

        Box {
          KetchIconButton(
            icon = KetchIcon.More,
            contentDescription = "More options",
            onClick = { menuOpen = true },
            size = KetchButtonSize.Small,
          )
          KetchMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            title = displayName(req),
          ) {
            item(
              label = UiText.Verbatim(if (copiedNotice) "Link copied" else "Copy link"),
              icon = KetchIcon.Copy,
              onClick = {
                menuOpen = false
                scope.launch {
                  runCatching { clipboard.writeText(req.url) }
                  copiedNotice = true
                }
              },
            )
            if (!dlState.isTerminal) {
              val nextConn = when (req.connections) {
                0 -> 8
                8 -> 16
                16 -> 4
                else -> 0
              }
              val nextLabel = if (nextConn == 0) "Auto" else "$nextConn"
              item(
                label = UiText.Verbatim("Connections: switch to $nextLabel"),
                icon = KetchIcon.All,
                onClick = {
                  menuOpen = false
                  scope.launch { task.setConnections(nextConn) }
                },
              )
              val nextPriority = when (req.priority) {
                DownloadPriority.NORMAL -> DownloadPriority.HIGH
                DownloadPriority.HIGH -> DownloadPriority.URGENT
                DownloadPriority.URGENT -> DownloadPriority.LOW
                DownloadPriority.LOW -> DownloadPriority.NORMAL
              }
              item(
                label = UiText.Verbatim("Priority: ${nextPriority.name.lowercase().replaceFirstChar { it.uppercase() }}"),
                icon = KetchIcon.Active,
                onClick = {
                  menuOpen = false
                  scope.launch { task.setPriority(nextPriority) }
                },
              )
            } else {
              item(
                label = UiText.Verbatim("Download again"),
                icon = KetchIcon.Retry,
                onClick = {
                  menuOpen = false
                  scope.launch { task.resume() }
                },
              )
            }
            item(
              label = UiText.Verbatim("Remove from list"),
              icon = KetchIcon.Trash,
              destructive = true,
              onClick = {
                menuOpen = false
                scope.launch { task.remove(deleteFiles = false) }
              },
            )
            item(
              label = UiText.Verbatim("Remove with file"),
              icon = KetchIcon.Trash,
              destructive = true,
              onClick = {
                menuOpen = false
                scope.launch { task.remove(deleteFiles = true) }
              },
            )
          }
        }
      }

      // Compact DETAILS section matching the in-app detail flyout
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(top = spacing.s1),
        verticalArrangement = Arrangement.spacedBy(spacing.s1),
      ) {
        Text(
          text = "DETAILS",
          style = KetchTheme.typography.caption,
          color = colors.textSecondary,
        )
        if (host.isNotEmpty()) {
          DetailRow(
            label = "Source",
            value = if (scheme.isNotEmpty()) "$scheme · $host" else host,
          )
        }
        DetailRow(
          label = "Link",
          value = if (showFullLink) req.url else compactLink(req.url),
          maxLines = if (showFullLink) 4 else 1,
          onClick = { showFullLink = !showFullLink },
        )
        val connText = when {
          req.connections == 0 && segments.isNotEmpty() -> "Auto (${segments.size})"
          req.connections == 0 -> "Auto"
          segments.isNotEmpty() -> "${req.connections} (${segments.size} active)"
          else -> "${req.connections}"
        }
        DetailRow(label = "Connections", value = connText)
        if (hasCookies) {
          DetailRow(label = "Captured", value = "With cookies")
        }
        val savedPath = (dlState as? DownloadState.Completed)?.outputPath ?: req.destination?.value
        if (!savedPath.isNullOrBlank()) {
          DetailRow(label = "Saved to", value = savedPath, maxLines = 1)
        }
      }
    }
  }
}

@Composable
private fun DetailRow(
  label: String,
  value: String,
  maxLines: Int = 1,
  onClick: (() -> Unit)? = null,
) {
  val colors = KetchTheme.colors
  val spacing = KetchTheme.spacing
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    horizontalArrangement = Arrangement.spacedBy(spacing.s2),
    verticalAlignment = Alignment.Top,
  ) {
    Text(
      text = label,
      style = KetchTheme.typography.caption,
      color = colors.textSecondary,
      modifier = Modifier.width(84.dp),
    )
    Text(
      text = value,
      style = KetchTheme.typography.caption,
      color = colors.textPrimary,
      maxLines = maxLines,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.weight(1f),
    )
  }
}

@Composable
private fun formatStatusLine(state: DownloadState, host: String): String = when (state) {
  is DownloadState.Downloading -> buildString {
    append(sizeText(state.progress.downloadedBytes).resolve())
    if (state.progress.totalBytes > 0L) {
      append(" / ")
      append(sizeText(state.progress.totalBytes).resolve())
    }
    if (state.progress.bytesPerSecond > 0L) {
      append(" · ")
      append(speedText(state.progress.bytesPerSecond).resolve())
      val remaining = state.progress.totalBytes - state.progress.downloadedBytes
      if (state.progress.totalBytes > 0L && remaining > 0L) {
        val etaSec = remaining / state.progress.bytesPerSecond
        append(" · ")
        append(formatEta(etaSec))
      }
    }
  }
  is DownloadState.Paused -> buildString {
    append("Paused")
    if (state.progress.totalBytes > 0L) {
      append(" · ")
      append(sizeText(state.progress.downloadedBytes).resolve())
      append(" / ")
      append(sizeText(state.progress.totalBytes).resolve())
    }
  }
  is DownloadState.Completed -> buildString {
    state.totalBytes?.let { append(sizeText(it).resolve()) }
    if (host.isNotEmpty()) {
      if (isNotEmpty()) append(" · ")
      append(host)
    }
  }
  is DownloadState.Queued -> "Waiting"
  is DownloadState.Scheduled -> "Scheduled"
  is DownloadState.Failed -> "Failed · ${state.error.message ?: host}"
  DownloadState.Canceled -> if (host.isNotEmpty()) "Canceled · $host" else "Canceled"
}

private fun formatEta(seconds: Long): String = when {
  seconds < 60L -> "${seconds}s left"
  seconds < 3600L -> "${seconds / 60L}m ${seconds % 60L}s left"
  else -> "${seconds / 3600L}h ${(seconds % 3600L) / 60L}m left"
}

private fun extractHost(url: String): String =
  url.substringAfter("://", url).substringBefore('/').substringBefore('?')

private fun compactLink(url: String): String =
  url.substringAfter("://", url).substringBefore('?')
