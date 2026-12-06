package com.linroid.ketch.app.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.linroid.ketch.app.icons.KetchIcon
import com.linroid.ketch.app.icons.KetchIconImage
import com.linroid.ketch.app.theme.KetchTheme
import ketch.app.shared.generated.resources.Res
import ketch.app.shared.generated.resources.component_chip_remove
import org.jetbrains.compose.resources.stringResource

/**
 * Off-the-shelf Material 3 Expressive [FilterChip] wrapper styled with Ketch theme tokens.
 */
@Composable
fun KetchChip(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  count: Int? = null,
  leadingIcon: KetchIcon? = null,
  checkWhenSelected: Boolean = true,
  trailingIcon: KetchIcon? = null,
  onRemove: (() -> Unit)? = null,
  containerColor: Color = KetchTheme.colors.surface,
) {
  val colors = KetchTheme.colors
  val density = KetchTheme.density
  val spacing = KetchTheme.spacing
  val interactions = remember { MutableInteractionSource() }
  val shape = rememberExpressiveMorphShape(
    interactions = interactions,
    defaultRadius = 24.dp,
    morphedRadius = 10.dp,
    selected = selected,
  )
  val checked = selected && (checkWhenSelected || leadingIcon == null)
  val glyph = if (checked) KetchIcon.Check else leadingIcon

  FilterChip(
    selected = selected,
    onClick = onClick,
    enabled = enabled,
    interactionSource = interactions,
    shape = shape,
    modifier = modifier.height(density.chip),
    colors = FilterChipDefaults.filterChipColors(
      containerColor = containerColor,
      labelColor = colors.textPrimary,
      iconColor = colors.textSecondary,
      selectedContainerColor = colors.accentSoft,
      selectedLabelColor = colors.accentText,
      selectedLeadingIconColor = colors.accentText,
      selectedTrailingIconColor = colors.accentText,
    ),
    border = null,
    leadingIcon = if (glyph != null) {
      {
        KetchIconImage(
          icon = glyph,
          size = if (checked) CheckSize else density.controlGlyph,
          tint = if (selected) colors.accentText else colors.textSecondary,
        )
      }
    } else {
      null
    },
    label = {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s1),
      ) {
        Text(
          text = label,
          style = KetchTheme.typography.labelS,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        if (count != null) {
          Text(
            text = count.toString(),
            style = KetchTheme.typography.numeralS,
            color = if (selected) colors.accentText else colors.textTertiary,
          )
        }
      }
    },
    trailingIcon = when {
      onRemove != null -> {
        { RemoveButton(label, onRemove, enabled) }
      }
      trailingIcon != null -> {
        { KetchIconImage(trailingIcon, size = CheckSize, tint = colors.textSecondary) }
      }
      else -> null
    },
  )
}

@Composable
private fun RemoveButton(label: String, onRemove: () -> Unit, enabled: Boolean) {
  val colors = KetchTheme.colors
  val interactions = remember { MutableInteractionSource() }
  val description = stringResource(Res.string.component_chip_remove, label)
  Box(
    contentAlignment = Alignment.Center,
    modifier = Modifier
      .size(RemoveTarget)
      .clip(KetchTheme.shapes.full)
      .semantics { contentDescription = description }
      .ketchClickable(interactions, enabled = enabled, onClick = onRemove),
  ) {
    KetchIconImage(KetchIcon.Close, size = RemoveGlyph, tint = colors.textSecondary)
  }
}

private val CheckSize = 12.dp
private val RemoveGlyph = 14.dp
private val RemoveTarget = 20.dp
