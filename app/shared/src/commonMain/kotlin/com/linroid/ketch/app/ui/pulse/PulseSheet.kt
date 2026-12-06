package com.linroid.ketch.app.ui.pulse

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linroid.ketch.api.SpeedLimit
import com.linroid.ketch.app.components.KetchBottomSheet
import com.linroid.ketch.app.components.KetchEyebrow
import com.linroid.ketch.app.components.SpeedLimitPicker
import com.linroid.ketch.app.components.focusRing
import com.linroid.ketch.app.components.ketchClickable
import com.linroid.ketch.app.components.rememberFocusVisibility
import com.linroid.ketch.app.components.rememberInteractionOverlay
import com.linroid.ketch.app.i18n.UiText
import com.linroid.ketch.app.i18n.joinText
import com.linroid.ketch.app.i18n.resolve
import com.linroid.ketch.app.i18n.sizeText
import com.linroid.ketch.app.i18n.speedText
import com.linroid.ketch.app.i18n.text
import com.linroid.ketch.app.icons.KetchIcon
import com.linroid.ketch.app.icons.KetchIconImage
import com.linroid.ketch.app.state.AppState
import com.linroid.ketch.app.state.PulseState
import com.linroid.ketch.app.state.StatusFilter
import com.linroid.ketch.app.theme.KetchTheme
import com.linroid.ketch.app.ui.inspector.FirstThatFits
import ketch.app.shared.generated.resources.Res
import ketch.app.shared.generated.resources.pulse_active
import ketch.app.shared.generated.resources.pulse_idle
import ketch.app.shared.generated.resources.pulse_subtitle_description
import ketch.app.shared.generated.resources.pulse_subtitle_speed
import org.jetbrains.compose.resources.stringResource

/**
 * The phone's summary line under the "Downloads" title; tapping it opens the [PulseSheet].
 */
@Composable
fun PulseSubtitle(
  state: AppState,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  showConnections: Boolean = false,
) {
  val pulse by state.pulse.state.collectAsState()
  val colors = KetchTheme.colors
  val shape = KetchTheme.shapes.sm
  val interactions = remember { MutableInteractionSource() }
  val overlay = rememberInteractionOverlay(interactions)
  val focus = rememberFocusVisibility()
  val variants = pulseSubtitleVariants(pulse).map { it.resolve() }
  val description = stringResource(Res.string.pulse_subtitle_description, variants.first())
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(KetchTheme.spacing.s1),
    modifier = modifier
      .focusRing(focus.visible, shape, colors.focusRing)
      .clip(shape)
      .background(overlay)
      .semantics(mergeDescendants = true) { contentDescription = description }
      .ketchClickable(interactions, focus, onClick = onClick),
  ) {
    FirstThatFits(count = variants.size, modifier = Modifier.weight(1f, fill = false)) { variant ->
      Text(
        text = variants[variant],
        style = KetchTheme.typography.caption,
        color = colors.textSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
    KetchIconImage(icon = KetchIcon.ChevronDown, size = ChevronSize, tint = colors.textTertiary)
    if (showConnections) {
      BoxWithConstraints {
        if (maxWidth >= MiniStripMinRoom) {
          val grid by state.connectionGrid.state(PULSE_STRIP_LIMIT).collectAsStateWithLifecycle()
          ConnectionMiniStrip(grid, Modifier.padding(start = KetchTheme.spacing.s1))
        }
      }
    }
  }
}

internal fun pulseSubtitle(pulse: PulseState): UiText =
  pulseSubtitleVariants(pulse).first()

internal fun pulseSubtitleVariants(pulse: PulseState): List<UiText> {
  val parts = pulseParts(pulse)
  return listOfNotNull(
    parts.joinText(),
    parts.firstOrNull(),
  )
}

private fun pulseParts(pulse: PulseState): List<UiText> {
  return when {
    pulse.counts.downloading > 0 -> listOf(
      Res.string.pulse_subtitle_speed.text(speedText(pulse.totalSpeed)),
      Res.plurals.pulse_active.text(pulse.counts.downloading),
    )
    else -> listOf(Res.string.pulse_idle.text())
  }
}

/**
 * Lean status & speed-cap sheet: live total speed, 3 stat cards, straight 8.dp free-disk
 * storage bar, and single [SpeedLimitPicker] chip row wired directly to `DownloadConfig.speedLimit`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PulseSheet(state: AppState, onDismissRequest: () -> Unit, showConnections: Boolean = false) {
  KetchBottomSheet(onDismissRequest = onDismissRequest) {
    val pulse by state.pulse.state.collectAsState()
    val settings = state.instanceSettings
    val speedLimit = settings.download?.speedLimit ?: SpeedLimit.Unlimited
    val disk = pulse.diskDevice?.disk
    SimplePulseSheetContent(
      totalSpeedBytesPerSec = pulse.totalSpeed,
      downloadingCount = pulse.counts.downloading,
      waitingCount = pulse.counts.waiting,
      failedCount = pulse.counts.failed,
      freeDiskBytes = disk?.usableBytes ?: 0L,
      totalDiskBytes = disk?.totalBytes ?: 0L,
      speedLimit = speedLimit,
      onSpeedLimitChange = { limit ->
        settings.download?.let { settings.updateDownload(it.copy(speedLimit = limit)) }
      },
      onShowTab = { filter ->
        onDismissRequest()
        state.showDownloads(filter)
      },
      modifier = Modifier.padding(bottom = KetchTheme.spacing.s6),
    )
  }
}

@Composable
internal fun SimplePulseSheetContent(
  totalSpeedBytesPerSec: Long,
  downloadingCount: Int,
  waitingCount: Int,
  failedCount: Int,
  freeDiskBytes: Long,
  totalDiskBytes: Long,
  speedLimit: SpeedLimit,
  onSpeedLimitChange: (SpeedLimit) -> Unit,
  modifier: Modifier = Modifier,
  onShowTab: ((StatusFilter) -> Unit)? = null,
) {
  val colors = KetchTheme.colors
  val spacing = KetchTheme.spacing
  Column(
    modifier = modifier.fillMaxWidth().padding(horizontal = spacing.s4, vertical = spacing.s3),
    verticalArrangement = Arrangement.spacedBy(spacing.s4),
  ) {
    Text(
      text = speedText(totalSpeedBytesPerSec).resolve(),
      style = KetchTheme.typography.numeralXL,
      color = colors.textPrimary,
    )
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(spacing.s2),
    ) {
      PulseStatTile(
        label = "Downloading",
        count = downloadingCount,
        modifier = Modifier.weight(1f),
        onClick = onShowTab?.let { { it(StatusFilter.Downloading) } },
      )
      PulseStatTile(
        label = "Waiting",
        count = waitingCount,
        modifier = Modifier.weight(1f),
        onClick = onShowTab?.let { { it(StatusFilter.Waiting) } },
      )
      PulseStatTile(
        label = "Failed",
        count = failedCount,
        modifier = Modifier.weight(1f),
        alert = failedCount > 0,
        onClick = onShowTab?.let { { it(StatusFilter.Failed) } },
      )
    }
    if (totalDiskBytes > 0L) {
      val usedFraction = ((totalDiskBytes - freeDiskBytes).toFloat() / totalDiskBytes.toFloat())
        .coerceIn(0f, 1f)
      val freeText = sizeText(freeDiskBytes).resolve()
      val totalText = sizeText(totalDiskBytes).resolve()
      Column(verticalArrangement = Arrangement.spacedBy(spacing.s2)) {
        Text(
          text = "$freeText free of $totalText",
          style = KetchTheme.typography.caption,
          color = colors.textSecondary,
        )
        LinearProgressIndicator(
          progress = { usedFraction },
          color = colors.accent,
          trackColor = colors.surfaceSunken,
          drawStopIndicator = {},
          modifier = Modifier.fillMaxWidth().height(8.dp).clip(KetchTheme.shapes.full),
        )
      }
    }
    KetchEyebrow(text = "SPEED LIMIT")
    SpeedLimitPicker(
      value = speedLimit,
      onCommit = onSpeedLimitChange,
      chipContainerColor = colors.canvas,
    )
  }
}

@Composable
private fun PulseStatTile(
  label: String,
  count: Int,
  modifier: Modifier = Modifier,
  alert: Boolean = false,
  onClick: (() -> Unit)? = null,
) {
  val colors = KetchTheme.colors
  val shape = KetchTheme.shapes.md
  val interactions = remember { MutableInteractionSource() }
  val overlay = rememberInteractionOverlay(interactions)
  val focus = rememberFocusVisibility()
  val baseModifier = modifier
    .heightIn(min = TileHeight)
    .focusRing(focus.visible, shape, colors.focusRing)
    .clip(shape)
    .background(colors.surfaceSunken)
    .background(overlay)
  val clickableModifier = if (onClick != null) {
    baseModifier.ketchClickable(interactions, focus, onClick = onClick)
  } else {
    baseModifier
  }
  Column(
    modifier = clickableModifier.padding(horizontal = KetchTheme.spacing.s3, vertical = KetchTheme.spacing.s2),
  ) {
    Text(
      text = count.toString(),
      style = KetchTheme.typography.numeralL,
      color = if (alert && count > 0) colors.status.failed.color else colors.textPrimary,
    )
    Text(
      text = label,
      style = KetchTheme.typography.caption,
      color = colors.textSecondary,
    )
  }
}

private val TileHeight = 56.dp
private val ChevronSize = 12.dp
private val MiniStripMinRoom = 48.dp
private const val PULSE_STRIP_LIMIT = 48
