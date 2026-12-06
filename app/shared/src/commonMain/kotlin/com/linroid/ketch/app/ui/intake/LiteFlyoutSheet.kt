package com.linroid.ketch.app.ui.intake

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.linroid.ketch.api.DownloadState
import com.linroid.ketch.api.DownloadTask
import com.linroid.ketch.app.components.KetchButton
import com.linroid.ketch.app.components.KetchButtonSize
import com.linroid.ketch.app.components.KetchButtonVariant
import com.linroid.ketch.app.components.KetchIconButton
import com.linroid.ketch.app.components.LaneStrip
import com.linroid.ketch.app.components.LaneStripDefaults
import com.linroid.ketch.app.i18n.resolve
import com.linroid.ketch.app.icons.KetchIcon
import com.linroid.ketch.app.state.AppState
import com.linroid.ketch.app.state.sizeText
import com.linroid.ketch.app.state.speedText
import com.linroid.ketch.app.theme.KetchTheme
import com.linroid.ketch.app.util.displayName
import kotlinx.coroutines.launch

/**
 * Lightweight download flyout shown when tapping the live activity notification in Lite Mode.
 * Shows active/paused downloads with segmented progress bars, Pause/Resume/Cancel controls, and a
 * Full Screen button that opens the main app.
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
  val tasksFlow = state.instanceManager.localEntry?.instance?.tasks
  val allTasks by (tasksFlow?.collectAsState() ?: androidx.compose.runtime.remember {
    androidx.compose.runtime.mutableStateOf(emptyList())
  })
  val activeTasks = allTasks.filter { task ->
    val s = task.state.value
    s is DownloadState.Downloading ||
      s is DownloadState.Paused ||
      s is DownloadState.Queued ||
      s is DownloadState.Scheduled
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

      if (activeTasks.isEmpty()) {
        Text(
          text = "No active downloads",
          style = KetchTheme.typography.body,
          color = colors.textSecondary,
          modifier = Modifier.padding(vertical = spacing.s2),
        )
      } else {
        activeTasks.take(5).forEach { task ->
          LiteFlyoutRow(task = task)
        }
      }
    }
  }
}

@Composable
private fun LiteFlyoutRow(task: DownloadTask) {
  val colors = KetchTheme.colors
  val spacing = KetchTheme.spacing
  val scope = rememberCoroutineScope()
  val dlState by task.state.collectAsState()
  val segments by task.segments.collectAsState()
  val req by task.requestState.collectAsState()

  Column(
    modifier = Modifier.fillMaxWidth().padding(vertical = spacing.s1),
    verticalArrangement = Arrangement.spacedBy(spacing.s1),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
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
        val statusText = when (val s = dlState) {
          is DownloadState.Downloading -> buildString {
            append(sizeText(s.progress.downloadedBytes).resolve())
            if (s.progress.totalBytes > 0L) {
              append(" / ")
              append(sizeText(s.progress.totalBytes).resolve())
            }
            if (s.progress.bytesPerSecond > 0L) {
              append(" · ")
              append(speedText(s.progress.bytesPerSecond).resolve())
            }
          }
          is DownloadState.Paused -> "Paused"
          is DownloadState.Queued -> "Waiting"
          is DownloadState.Scheduled -> "Scheduled"
          else -> ""
        }
        if (statusText.isNotEmpty()) {
          Text(
            text = statusText,
            style = KetchTheme.typography.caption,
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      val isPaused = dlState is DownloadState.Paused
      KetchIconButton(
        icon = if (isPaused) KetchIcon.Play else KetchIcon.Pause,
        contentDescription = if (isPaused) "Resume" else "Pause",
        onClick = {
          scope.launch {
            if (isPaused) task.resume() else task.pause()
          }
        },
        size = KetchButtonSize.Small,
      )
      KetchIconButton(
        icon = KetchIcon.Close,
        contentDescription = "Cancel",
        onClick = { scope.launch { task.cancel() } },
        size = KetchButtonSize.Small,
      )
    }

    LaneStrip(
      state = dlState,
      segments = segments,
      height = LaneStripDefaults.CellHeight,
      modifier = Modifier.fillMaxWidth(),
    )
  }
}
