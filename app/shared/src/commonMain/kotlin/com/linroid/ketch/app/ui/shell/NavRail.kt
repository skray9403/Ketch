package com.linroid.ketch.app.ui.shell

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.linroid.ketch.api.DownloadState
import com.linroid.ketch.app.components.KetchButtonSize
import com.linroid.ketch.app.components.KetchGlyphBadge
import com.linroid.ketch.app.components.KetchIconButton
import com.linroid.ketch.app.components.KetchTooltip
import com.linroid.ketch.app.components.focusRing
import com.linroid.ketch.app.components.rememberFocusVisibility
import com.linroid.ketch.app.components.trackFocusVisibility
import com.linroid.ketch.app.i18n.joinText
import com.linroid.ketch.app.i18n.resolve
import com.linroid.ketch.app.i18n.verbatim
import com.linroid.ketch.app.icons.KetchIcon
import com.linroid.ketch.app.icons.KetchIconImage
import com.linroid.ketch.app.state.AppDestination
import com.linroid.ketch.app.state.AppState
import com.linroid.ketch.app.state.TaskRow
import com.linroid.ketch.app.state.deviceId
import com.linroid.ketch.app.theme.KetchTheme
import com.linroid.ketch.app.ui.devices.systemName
import ketch.app.shared.generated.resources.Res
import ketch.app.shared.generated.resources.shell_device_described
import ketch.app.shared.generated.resources.shell_rail_downloading
import ketch.app.shared.generated.resources.shell_settings
import ketch.app.shared.generated.resources.shell_show_sidebar
import ketch.app.shared.generated.resources.sidebar_device_menu
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * The 72 dp rail of medium windows, and of wide ones with the sidebar collapsed: the
 * [AppearanceToggle], the destinations with Downloads' downloading count, the device stack, and
 * Settings at the bottom. On macOS it starts below the traffic lights.
 *
 * The stack shows from two devices on, starting with All devices, ringed by the progress of
 * everything downloading. Each device's pennant switches to it, opens its menu on a right click or
 * a long press, and takes links, files and rows dragged onto it.
 *
 * The destination [shell] shows, or Settings while it shows, is selected.
 *
 * @param showSidebarToggle whether the window is wide enough to expand the sidebar again.
 */
@Composable
internal fun NavRail(
  shell: ShellState,
  destinations: List<AppDestination>,
  showSidebarToggle: Boolean,
  modifier: Modifier = Modifier,
) {
  val state = shell.app
  val spacing = KetchTheme.spacing
  val chrome = KetchTheme.windowChrome
  val pulse by state.pulse.state.collectAsState()
  val badges = navBadges(state)
  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    modifier = modifier
      .width(spacing.railWidth)
      .fillMaxHeight()
      .padding(top = if (chrome.top > 0.dp) chrome.top + spacing.s3 else spacing.s3),
  ) {
    AppearanceToggle(state.appSettings, Modifier.padding(bottom = spacing.s4))
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(spacing.s1),
    ) {
      val downloading = pulse.counts.downloading
      for (entry in destinations) {
        val badge = if (entry == AppDestination.Downloads && downloading > 0) {
          NavBadge(
            count = downloading,
            description = pluralStringResource(
              Res.plurals.shell_rail_downloading,
              downloading,
              entry.label.resolve(),
              downloading,
            ),
          )
        } else {
          badges[entry]
        }
        RailItem(
          label = entry.label.resolve(),
          icon = entry.icon,
          shortcut = null,
          selected = entry == shell.destination && !shell.settingsOpen,
          badge = badge,
          onClick = { shell.show(entry) },
        )
      }
    }
    Spacer(Modifier.weight(1f))
    RailItem(
      label = stringResource(Res.string.shell_settings),
      icon = KetchIcon.Settings,
      shortcut = null,
      selected = shell.settingsOpen,
      badge = null,
      onClick = { state.openSettings() },
      modifier = Modifier.padding(bottom = spacing.s3),
    )
  }
}

/**
 * A destination of the rail: its glyph on the selected pill, which lightens on hover, with the
 * label below.
 */
@Composable
private fun RailItem(
  label: String,
  icon: KetchIcon,
  shortcut: String?,
  selected: Boolean,
  badge: NavBadge?,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = KetchTheme.colors
  val interactions = remember { MutableInteractionSource() }
  val hovered by interactions.collectIsHoveredAsState()
  val focus = rememberFocusVisibility()
  val shape = KetchTheme.shapes.full
  val fill by animateColorAsState(
    targetValue = when {
      selected -> colors.sidebarItemSelected
      hovered -> colors.sidebarItemHover
      // Fades by alpha alone: Color.Transparent is transparent black, which flashes grey.
      else -> colors.sidebarItemHover.copy(alpha = 0f)
    },
    animationSpec = tween(KetchTheme.motion.micro),
  )
  val description = badge?.description ?: label
  KetchTooltip(text = label, shortcut = shortcut, modifier = modifier) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier
        .widthIn(min = CellWidth)
        .trackFocusVisibility(focus)
        .selectable(
          selected = selected,
          interactionSource = interactions,
          indication = null,
          role = Role.Tab,
          onClick = onClick,
        )
        // After selectable: a clear before it would drop its click and selected state too.
        .clearAndSetSemantics { contentDescription = description }
        .padding(vertical = KetchTheme.spacing.s1),
    ) {
      Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
          .focusRing(focus.visible, shape, colors.focusRing)
          .size(IndicatorWidth, IndicatorHeight)
          .background(fill, shape),
      ) {
        Box {
          KetchIconImage(
            icon = icon,
            size = RailGlyph,
            tint = if (selected) colors.accentText else colors.textSecondary,
          )
          if (badge != null) {
            KetchGlyphBadge(
              count = badge.count,
              modifier = Modifier.align(Alignment.TopEnd).offset(x = BadgeShift, y = -BadgeRise),
            )
          }
        }
      }
      Text(
        text = label,
        style = KetchTheme.typography.numeralS,
        color = if (selected) colors.textPrimary else colors.textSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = KetchTheme.spacing.s1),
      )
    }
  }
}

/**
 * A device in the rail's stack: its pennant with the health ring and unseen failures. Tapping it
 * switches to the device, a right click or a long press opens its menu, and links, files and
 * rows dragged onto it are added or sent there.
 *
 * @param number the device's place in the list, whose `⌥⌘` digit switches to it.
 */
private val RailGlyph: Dp = 24.dp
private val CellWidth: Dp = 56.dp
private val IndicatorWidth: Dp = 56.dp
private val IndicatorHeight: Dp = 32.dp
private val BadgeShift: Dp = 10.dp
private val BadgeRise: Dp = 4.dp
private val DividerWidth: Dp = 1.dp
private val DropOutline: Dp = 1.dp
private val RingGap: Dp = 2.dp
private val RingWidth: Dp = 2.dp
private const val FULL_TURN = 360f
private const val QUARTER_TURN = 90f
