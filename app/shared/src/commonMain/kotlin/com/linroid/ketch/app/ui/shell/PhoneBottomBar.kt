package com.linroid.ketch.app.ui.shell

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.linroid.ketch.app.components.KetchGlyphBadge
import com.linroid.ketch.app.i18n.resolve
import com.linroid.ketch.app.icons.KetchIconImage
import com.linroid.ketch.app.state.AppDestination
import com.linroid.ketch.app.theme.KetchTheme

/** Fewest destinations for which phones show a bottom bar; with fewer the top bar's menu does. */
internal const val BOTTOM_BAR_MIN_DESTINATIONS: Int = 3

/**
 * The phone's bottom bar of [destinations], shown only with [BOTTOM_BAR_MIN_DESTINATIONS] or
 * more. Settings is never a tab; it lives in the top bar's menu.
 *
 * @param selected the destination shown, or `null` while a page such as Settings covers them.
 * @param badges the counts destinations show over their glyphs, such as Discover's requests
 *   that wait for an OK.
 */
@Composable
internal fun PhoneBottomBar(
  destinations: List<AppDestination>,
  selected: AppDestination?,
  onSelect: (AppDestination) -> Unit,
  modifier: Modifier = Modifier,
  badges: Map<AppDestination, NavBadge> = emptyMap(),
) {
  val colors = KetchTheme.colors
  val motion = KetchTheme.motion
  val itemColors = NavigationBarItemDefaults.colors(
    selectedIconColor = colors.accentText,
    selectedTextColor = colors.textPrimary,
    indicatorColor = colors.accentSoft,
    unselectedIconColor = colors.textSecondary,
    unselectedTextColor = colors.textSecondary,
  )
  Column(modifier.fillMaxWidth()) {
    NavigationBar(
      containerColor = colors.surface,
      contentColor = colors.textPrimary,
      tonalElevation = 0.dp,
    ) {
      for (entry in destinations) {
        val isSelected = entry == selected
        val interactions = remember(entry) { MutableInteractionSource() }
        val pressed by interactions.collectIsPressedAsState()
        val iconScale by animateFloatAsState(
          targetValue = when {
            motion.reduced -> 1f
            pressed -> 0.88f
            isSelected -> 1.10f
            else -> 1f
          },
          animationSpec = motion.expressiveFastSpatial,
          label = "nav_icon_scale_${entry.name}",
        )
        val iconTint by animateColorAsState(
          targetValue = if (isSelected) colors.accentText else colors.textSecondary,
          animationSpec = motion.expressiveColor,
          label = "nav_icon_tint_${entry.name}",
        )
        NavigationBarItem(
          selected = isSelected,
          onClick = { onSelect(entry) },
          interactionSource = interactions,
          icon = {
            val count = badges[entry]
            Box(
              modifier = Modifier.graphicsLayer {
                scaleX = iconScale
                scaleY = iconScale
              },
            ) {
              KetchIconImage(
                icon = entry.icon,
                size = KetchTheme.density.navGlyph,
                tint = iconTint,
              )
              if (count != null) {
                KetchGlyphBadge(
                  count = count.count,
                  modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = BadgeShift, y = -BadgeRise)
                    .clearAndSetSemantics { contentDescription = count.countDescription },
                )
              }
            }
          },
          label = { Text(entry.label.resolve(), style = KetchTheme.typography.labelS) },
          colors = itemColors,
        )
      }
    }
  }
}

// Moves a count onto the corner of its destination's glyph.
private val BadgeShift: Dp = 8.dp
private val BadgeRise: Dp = 4.dp
