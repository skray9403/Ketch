package com.linroid.ketch.app.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.linroid.ketch.api.DownloadConfig
import com.linroid.ketch.api.NetworkInterfaces
import com.linroid.ketch.app.components.KetchEyebrow
import com.linroid.ketch.app.components.ExpressiveTonalIconButton
import com.linroid.ketch.app.components.KetchHueTile
import com.linroid.ketch.app.components.SegmentedPosition
import com.linroid.ketch.app.components.expressivePressScale
import com.linroid.ketch.app.components.rememberExpressiveSegmentedShape
import com.linroid.ketch.app.components.KetchHueTileDefaults
import com.linroid.ketch.app.components.KetchIconButton
import com.linroid.ketch.app.components.focusRing
import com.linroid.ketch.app.components.ketchClickable
import com.linroid.ketch.app.components.rememberFocusVisibility
import com.linroid.ketch.app.components.rememberInteractionOverlay
import com.linroid.ketch.app.components.trackFocusVisibility
import com.linroid.ketch.app.i18n.UiText
import com.linroid.ketch.app.i18n.joinText
import com.linroid.ketch.app.i18n.resolve
import com.linroid.ketch.app.i18n.text
import com.linroid.ketch.app.i18n.verbatim
import com.linroid.ketch.app.icons.KetchIcon
import com.linroid.ketch.app.icons.KetchIconImage
import com.linroid.ketch.app.instance.EmbeddedInstance
import com.linroid.ketch.app.instance.InstanceEntry
import com.linroid.ketch.app.state.AppState
import com.linroid.ketch.app.state.SettingsCategory
import com.linroid.ketch.app.state.SettingsSection
import com.linroid.ketch.app.state.deviceId
import com.linroid.ketch.app.state.folderNameText
import com.linroid.ketch.app.state.homeShortened
import com.linroid.ketch.app.state.isDocumentTree
import com.linroid.ketch.app.theme.FileTypeHue
import com.linroid.ketch.app.theme.KetchAccent
import com.linroid.ketch.app.theme.KetchTheme
import com.linroid.ketch.app.theme.isDynamicColorActive
import com.linroid.ketch.config.ClipboardMode
import com.linroid.ketch.config.NotificationMode
import com.linroid.ketch.config.NotificationSettings
import com.linroid.ketch.config.ThemeMode
import ketch.app.shared.generated.resources.Res
import ketch.app.shared.generated.resources.device_target_choose
import ketch.app.shared.generated.resources.device_target_connecting
import ketch.app.shared.generated.resources.device_target_offline
import ketch.app.shared.generated.resources.settings_back
import ketch.app.shared.generated.resources.settings_changes_apply
import ketch.app.shared.generated.resources.settings_close
import ketch.app.shared.generated.resources.settings_device_menu_title
import ketch.app.shared.generated.resources.settings_device_unauthorized
import ketch.app.shared.generated.resources.settings_downloads_folder
import ketch.app.shared.generated.resources.settings_network_system_default
import ketch.app.shared.generated.resources.settings_search_count
import ketch.app.shared.generated.resources.settings_search_no_match
import ketch.app.shared.generated.resources.settings_speed_mode_full
import ketch.app.shared.generated.resources.settings_summary_clipboard_fill
import ketch.app.shared.generated.resources.settings_summary_clipboard_off
import ketch.app.shared.generated.resources.settings_summary_clipboard_suggest
import ketch.app.shared.generated.resources.settings_summary_discover_search
import ketch.app.shared.generated.resources.settings_summary_downloads_all
import ketch.app.shared.generated.resources.settings_summary_downloads_count
import ketch.app.shared.generated.resources.settings_summary_extension
import ketch.app.shared.generated.resources.settings_summary_extension_in
import ketch.app.shared.generated.resources.settings_summary_extension_in_more
import ketch.app.shared.generated.resources.settings_summary_extension_missing
import ketch.app.shared.generated.resources.settings_summary_limit
import ketch.app.shared.generated.resources.settings_summary_no_limit
import ketch.app.shared.generated.resources.settings_summary_not_set_up
import ketch.app.shared.generated.resources.settings_summary_notifications_on
import ketch.app.shared.generated.resources.settings_summary_off
import ketch.app.shared.generated.resources.settings_summary_sharing_local
import ketch.app.shared.generated.resources.settings_summary_sharing_on
import ketch.app.shared.generated.resources.settings_summary_sharing_port
import ketch.app.shared.generated.resources.settings_summary_speed_auto_full
import ketch.app.shared.generated.resources.settings_summary_speed_auto_slow_lane
import ketch.app.shared.generated.resources.settings_summary_speed_capped
import ketch.app.shared.generated.resources.settings_summary_speed_slow_lane
import ketch.app.shared.generated.resources.settings_summary_trackers
import ketch.app.shared.generated.resources.settings_summary_version
import ketch.app.shared.generated.resources.settings_theme_dark
import ketch.app.shared.generated.resources.settings_theme_light
import ketch.app.shared.generated.resources.settings_theme_system
import ketch.app.shared.generated.resources.settings_title
import ketch.app.shared.generated.resources.settings_torrent_no_trackers
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * The settings of one [category]. Every layout of Settings shows its pages through this.
 *
 * Changes are applied as they are made, so there is nothing to save.
 *
 * @param state the app, whose device pages edit [device].
 * @param device device whose download, speed, network, torrent and sharing settings are shown;
 *   `null` while none is connected.
 * @param systemDeviceName name this device goes by when none is set, or `null` when the app has
 *   no device of its own (the web app).
 */
@Composable
fun SettingsCategoryContent(
  category: SettingsCategory,
  state: AppState,
  device: InstanceEntry?,
  systemDeviceName: String?,
) {
  when (category) {
    SettingsCategory.General -> GeneralSettings(state, systemDeviceName)
    SettingsCategory.Notifications -> NotificationSettingsPage(state)
    SettingsCategory.Downloads -> device?.let { DownloadSettings(state, it) } ?: NoDeviceNotice()
    SettingsCategory.Network -> device?.let { NetworkSettings(state, it) } ?: NoDeviceNotice()
    SettingsCategory.BitTorrent -> device?.let { BitTorrentSettings(state, it) } ?: NoDeviceNotice()
  }
}

/**
 * One page of Settings: its title, with [actions] such as the device chip at the end, over its
 * scrolling content, which ends with a note that changes apply as they are made.
 *
 * @param inset space at the sides of the page.
 * @param onBack returns to the list of pages; `null` when the list is on screen beside it.
 * @param jump scrolls to a row and flashes it, as a search result asks.
 * @param actions controls at the end of the title line.
 */
@Composable
internal fun SettingsCategoryPage(
  category: SettingsCategory,
  inset: Dp,
  onBack: (() -> Unit)?,
  content: @Composable (SettingsCategory) -> Unit,
  modifier: Modifier = Modifier,
  actions: (@Composable RowScope.() -> Unit)? = null,
) {
  val colors = KetchTheme.colors
  val spacing = KetchTheme.spacing
  key(category) {
    val scroll = rememberScrollState()
    Column(modifier.fillMaxSize()) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s2),
        modifier = Modifier.fillMaxWidth()
          .heightIn(min = KetchTheme.density.iconButtonTarget)
          .padding(
            start = if (onBack != null) inset - spacing.s2 else inset,
            end = inset,
            top = spacing.s4,
            bottom = spacing.s3,
          ),
      ) {
        if (onBack != null) {
          ExpressiveTonalIconButton(
            icon = KetchIcon.ChevronLeft,
            onClick = onBack,
          )
        }
        Text(
          text = category.titleText.resolve(),
          style = KetchTheme.typography.largeTitle,
          color = colors.textPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        actions?.invoke(this)
      }
      Column(
        modifier = Modifier.weight(1f)
          .fillMaxWidth()
          .verticalScroll(scroll)
          .padding(start = inset, end = inset, top = spacing.s1, bottom = spacing.s4),
      ) {
        Column(
          modifier = Modifier.widthIn(max = PageMaxWidth).fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(spacing.sectionGap),
        ) {
          content(category)
          Text(
            text = stringResource(Res.string.settings_changes_apply),
            style = KetchTheme.typography.caption,
            color = colors.textTertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }
    }
  }
}

/**
 * The column of pages beside the open one, in two groups, with search at the top. While a query
 * is typed it lists what matches instead. Each page is one line, as in the app's sidebar.
 *
 * @param summaries the live one-line state of each page, which screen readers announce as the
 *   state of its item.
 * @param deviceChip the chip that picks the device the device pages edit; `null` hides it.
 * @param search the search field.
 * @param results the search results, shown in place of the pages while a query is typed.
 * @param onSurface whether the column sits on a surface rather than on the canvas, which decides
 *   how the open page is marked.
 */
@Composable
internal fun SettingsNav(
  categories: List<SettingsCategory>,
  selected: SettingsCategory,
  summaries: Map<SettingsCategory, UiText>,
  onOpen: (SettingsCategory) -> Unit,
  onSurface: Boolean,
  modifier: Modifier = Modifier,
) {
  val spacing = KetchTheme.spacing
  Column(modifier.fillMaxHeight()) {
    Column(
      modifier = Modifier.weight(1f)
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = spacing.s1, vertical = spacing.s3)
        .selectableGroup(),
    ) {
      for (section in SettingsSection.entries) {
        val pages = categories.filter { it.section == section }
        if (pages.isEmpty()) continue
        SectionHeader(
          title = section.title.resolve(),
          trailing = null,
          modifier = Modifier.padding(
            top = if (section == SettingsSection.App) 0.dp else spacing.s4,
          ),
        )
        pages.forEach { category ->
          SettingsNavItem(
            category = category,
            summary = summaries[category]?.resolve(),
            selected = category == selected,
            onSurface = onSurface,
            onClick = { onOpen(category) },
          )
        }
      }
    }
  }
}

/** The eyebrow over a group of pages, with an optional control at its end. */
@Composable
private fun SectionHeader(
  title: String,
  trailing: (@Composable () -> Unit)?,
  modifier: Modifier = Modifier,
) {
  val spacing = KetchTheme.spacing
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(spacing.s2),
    modifier = modifier.fillMaxWidth()
      .heightIn(min = KetchTheme.density.chip + spacing.s1)
      .padding(start = spacing.s3, end = spacing.s2, bottom = spacing.s1),
  ) {
    KetchEyebrow(title, color = KetchTheme.colors.textSecondary, maxLines = 1)
    if (trailing != null) {
      Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { trailing() }
    }
  }
}

/**
 * One page in [SettingsNav], as tall as a sidebar item: its hue tile and its name. Screen
 * readers announce its [summary] as its state.
 */
@Composable
private fun SettingsNavItem(
  category: SettingsCategory,
  summary: String?,
  selected: Boolean,
  onSurface: Boolean,
  onClick: () -> Unit,
) {
  val colors = KetchTheme.colors
  val spacing = KetchTheme.spacing
  val shape = KetchTheme.shapes.sidebarItem
  val interactions = remember { MutableInteractionSource() }
  val hovered by interactions.collectIsHoveredAsState()
  val focus = rememberFocusVisibility()
  val fill by animateColorAsState(
    targetValue = itemFill(selected, hovered, onSurface),
    animationSpec = tween(KetchTheme.motion.micro),
  )
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(spacing.iconLabelGap),
    modifier = Modifier.fillMaxWidth()
      .padding(horizontal = spacing.s2, vertical = spacing.s0_5)
      .focusRing(focus.visible, shape, colors.focusRing)
      .heightIn(min = KetchTheme.density.sidebarItem)
      .background(fill, shape)
      .trackFocusVisibility(focus)
      .selectable(
        selected = selected,
        interactionSource = interactions,
        indication = null,
        role = Role.Tab,
        onClick = onClick,
      )
      .semantics { if (!summary.isNullOrEmpty()) stateDescription = summary }
      .padding(horizontal = spacing.s1),
  ) {
    KetchHueTile(icon = category.icon, hue = category.hue, size = KetchHueTileDefaults.XSmall)
    Text(
      text = category.titleText.resolve(),
      style = KetchTheme.typography.label,
      fontWeight = if (selected) FontWeight.SemiBold else null,
      color = if (selected) colors.textPrimary else colors.textSecondary,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.weight(1f),
    )
  }
}

/**
 * Fill of a picked or hovered item in Settings' lists. The sidebar's translucent pills only show
 * on the canvas, so on a [surface][onSurface] the surface's own hover and pressed tones mark them.
 */
@Composable
private fun itemFill(selected: Boolean, hovered: Boolean, onSurface: Boolean): Color {
  val colors = KetchTheme.colors
  return when {
    selected -> if (onSurface) colors.surfacePressed else colors.sidebarItemSelected
    hovered -> if (onSurface) colors.surfaceHover else colors.sidebarItemHover
    // Fades by alpha alone: Color.Transparent is transparent black, which flashes grey.
    else -> (if (onSurface) colors.surfaceHover else colors.sidebarItemHover).copy(alpha = 0f)
  }
}

/**
 * The phone's Settings: the pages in two groups, each with its summary, and search above them.
 *
 * @param onClose leaves Settings; `null` leaves that to the platform's back.
 */
@Composable
internal fun SettingsList(
  categories: List<SettingsCategory>,
  summaries: Map<SettingsCategory, UiText>,
  inset: Dp,
  onOpen: (SettingsCategory) -> Unit,
  onClose: (() -> Unit)?,
) {
  val colors = KetchTheme.colors
  val spacing = KetchTheme.spacing
  Column(
    modifier = Modifier.fillMaxSize()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = inset, vertical = spacing.s4),
    verticalArrangement = Arrangement.spacedBy(spacing.s4),
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(spacing.s3)) {
      if (onClose != null) {
        ExpressiveTonalIconButton(
          icon = KetchIcon.ChevronLeft,
          onClick = onClose,
        )
      }
      Text(
        text = stringResource(Res.string.settings_title),
        style = KetchTheme.typography.largeTitle,
        color = colors.textPrimary,
        modifier = Modifier.padding(start = spacing.s1),
      )
    }
    for (section in SettingsSection.entries) {
      val pages = categories.filter { it.section == section }
      if (pages.isEmpty()) continue
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing.s2),
      ) {
        KetchEyebrow(
          text = section.title.resolve(),
          color = colors.accentText,
          modifier = Modifier.padding(start = spacing.s2),
        )
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
          pages.forEachIndexed { index, category ->
            val position = when {
              pages.size == 1 -> SegmentedPosition.Single
              index == 0 -> SegmentedPosition.Top
              index == pages.lastIndex -> SegmentedPosition.Bottom
              else -> SegmentedPosition.Middle
            }
            val interactions = remember(category) { MutableInteractionSource() }
            val itemShape = rememberExpressiveSegmentedShape(position, interactions)
            Surface(
              onClick = { onOpen(category) },
              shape = itemShape,
              color = colors.surface,
              contentColor = colors.textPrimary,
              interactionSource = interactions,
              modifier = Modifier
                .fillMaxWidth()
                .expressivePressScale(interactions, pressedScale = 0.98f),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s3),
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = spacing.s4, vertical = spacing.s3),
              ) {
                KetchHueTile(
                  icon = category.icon,
                  hue = category.hue,
                  size = KetchHueTileDefaults.Medium,
                )
                Column(
                  modifier = Modifier.weight(1f),
                  verticalArrangement = Arrangement.spacedBy(spacing.s0_5),
                ) {
                  Text(
                    text = category.titleText.resolve(),
                    style = KetchTheme.typography.bodyStrong,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = (summaries[category] ?: category.descriptionText).resolve(),
                    style = KetchTheme.typography.caption,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                Chevron()
              }
            }
          }
        }
      }
    }
    Text(
      text = stringResource(Res.string.settings_changes_apply),
      style = KetchTheme.typography.caption,
      color = colors.textTertiary,
      textAlign = TextAlign.Center,
      modifier = Modifier.fillMaxWidth(),
    )
  }
}

/**
 * Search results: each setting with the matching words highlighted and the page it is on. The
 * [selected] one is what Enter opens.
 *
 * @param inGroup draws the results as the rows of a group, as on phones, rather than as
 *   navigation items.
 * @param onSurface whether navigation items sit on a surface rather than on the canvas.
 */
@Composable
internal val SettingsCategory.hue: FileTypeHue
  get() = when (this) {
    SettingsCategory.General -> FileTypeHue.Slate
    SettingsCategory.Notifications -> FileTypeHue.Amber
    SettingsCategory.Downloads -> FileTypeHue.Blue
    SettingsCategory.Network -> FileTypeHue.Teal
    SettingsCategory.BitTorrent -> FileTypeHue.Jade
  }

@Composable
internal fun rememberSettingsSummaries(
  state: AppState,
  device: InstanceEntry?,
): Map<SettingsCategory, UiText> {
  val appSettings = state.appSettings
  val controller = device?.let(state::settingsFor)
  val download = controller?.download
  val networks = controller?.networks
  return buildMap {
    put(SettingsCategory.General, generalSummary(appSettings.themeMode, appSettings.accent))
    put(SettingsCategory.Notifications, notificationsSummary(appSettings.config.notifications))
    if (download != null) put(SettingsCategory.Downloads, downloadsSummary(download))
    networkSummary(networks)?.let { put(SettingsCategory.Network, it) }
    controller?.torrent?.let { put(SettingsCategory.BitTorrent, trackersSummary(it.trackers.size)) }
  }
}

/** "Light · Indigo": the theme and the accent. */
internal fun generalSummary(theme: ThemeMode, accent: KetchAccent): UiText =
  listOf(theme.label, if (isDynamicColorActive()) verbatim("Dynamic") else accent.displayName).joinText()

/**
 * "4 on": how many kinds of event are reported at all, or "Off" when none is. "All downloads
 * finished" is reported the way finished downloads are, so it counts only while they are.
 */
internal fun notificationsSummary(settings: NotificationSettings): UiText {
  val finished = settings.finished != NotificationMode.Off
  val on = listOf(
    finished,
    settings.failed != NotificationMode.Off,
    finished && settings.queueDrained,
    settings.deviceOffline,
  ).count { it }
  return if (on == 0) {
    Res.string.settings_summary_off.text()
  } else {
    Res.plurals.settings_summary_notifications_on.text(on)
  }
}

/**
 * "Chrome ✓" when the browser extension connected from Chrome; on desktop without it "Extension
 * not set up"; elsewhere what happens to copied links.
 */
internal fun downloadsSummary(config: DownloadConfig): UiText {
  val folder = config.defaultDirectory?.let(::shortFolder)
    ?: Res.string.settings_downloads_folder.text()
  val count = config.maxConcurrentDownloads
  return if (count == 0) {
    Res.string.settings_summary_downloads_all.text(folder)
  } else {
    Res.plurals.settings_summary_downloads_count.text(count, folder, count)
  }
}

/**
 * [path] for a one-line summary: "~/Downloads" for a folder right in the home folder (see
 * [shortPathText]), otherwise its name.
 */
internal fun shortFolder(path: String): UiText {
  if (isDocumentTree(path)) return folderNameText(path)
  val short = homeShortened(path.trimEnd('/', '\\'))
  val inHome = short.startsWith("~") && short.length > 2 &&
    short.substring(2).none { it == '/' || it == '\\' }
  return if (inHome) verbatim(short) else folderNameText(path)
}

/** "Slow lane · 1 MB/s": the mode of a device with speed modes, and the limit it applies. */
internal fun networkSummary(networks: NetworkInterfaces?): UiText? {
  if (networks == null) return null
  val selected = networks.config.interfaceIds
  if (!networks.supported || selected.isEmpty()) {
    return Res.string.settings_network_system_default.text()
  }
  val names = networks.available.associate { it.id to it.name }
  return verbatim(selected.joinToString(" + ") { names[it] ?: it })
}

/** "3 trackers", or "No extra trackers". */
internal fun trackersSummary(count: Int): UiText = if (count == 0) {
  Res.string.settings_torrent_no_trackers.text()
} else {
  Res.plurals.settings_summary_trackers.text(count)
}

/**
 * "On · 192.168.1.20:8642" while other devices can connect, "This device only" while only apps
 * here can, and "Off".
 *
 * @param interfaces the device's networks, for its address; `null` while they load.
 */
internal val ClipboardMode.summary: UiText
  get() = when (this) {
    ClipboardMode.Fill -> Res.string.settings_summary_clipboard_fill
    ClipboardMode.Suggest -> Res.string.settings_summary_clipboard_suggest
    ClipboardMode.Off -> Res.string.settings_summary_clipboard_off
  }.text()

/** How the theme reads in Settings. */
internal val ThemeMode.label: UiText
  get() = when (this) {
    ThemeMode.System -> Res.string.settings_theme_system
    ThemeMode.Light -> Res.string.settings_theme_light
    ThemeMode.Dark -> Res.string.settings_theme_dark
  }.text()

/** Home folders of macOS and Linux, which summaries shorten to "~". */

/** Widest the main pane of Settings lets its rows grow. */
private val PageMaxWidth = 640.dp

/** Widest a device name grows in the device chip before it is cut short. */
private val ChipNameMaxWidth = 160.dp

private const val HIGHLIGHT_ALPHA = 0.16f
