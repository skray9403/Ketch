package com.linroid.ketch.app.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.linroid.ketch.app.icons.KetchIcon
import com.linroid.ketch.app.icons.KetchIconImage
import com.linroid.ketch.app.theme.FileTypeHue
import com.linroid.ketch.app.theme.KetchTheme

/** Sizes of a [KetchHueTile]. */
object KetchHueTileDefaults {
  /** Items in a sidebar, such as the list of Settings pages beside the open one. */
  val XSmall: Dp = 24.dp

  /** Rows of a full-width list, such as the phone's list of Settings pages. */
  val Small: Dp = 32.dp

  /** Device types and setting group headers. */
  val Medium: Dp = 40.dp

  /** Discover results and empty states. */
  val Large: Dp = 48.dp
}

/**
 * Android 16 Material 3 Expressive opaque pastel icon circle: solid desaturated pastel container
 * with a deep, high-contrast opaque glyph (zero glass transparency, zero neon stroke).
 */
@Composable
fun KetchHueTile(
  icon: KetchIcon,
  hue: FileTypeHue,
  modifier: Modifier = Modifier,
  size: Dp = KetchHueTileDefaults.Medium,
) {
  val colors = KetchTheme.colors
  val base = if (colors.isDark) hue.dark else hue.light
  val pastelContainer = if (colors.isDark) {
    lerp(base, Color.White, 0.56f)
  } else {
    lerp(base, Color.White, 0.74f)
  }
  val glyphColor = if (colors.isDark) {
    lerp(base, Color.Black, 0.78f)
  } else {
    lerp(base, Color.Black, 0.56f)
  }
  val shape = KetchTheme.shapes.full
  Box(
    contentAlignment = Alignment.Center,
    modifier = modifier
      .size(size)
      .clip(shape)
      .background(pastelContainer),
  ) {
    KetchIconImage(icon, size = (size * GLYPH_SHARE).coerceAtLeast(MinGlyph), tint = glyphColor)
  }
}

/** The rounded square of a tile [size] wide, whose corners round at 28% of it. */
@Composable
internal fun rememberTileShape(size: Dp): RoundedCornerShape =
  remember(size) { RoundedCornerShape(size * 0.28f) }

private const val GLYPH_SHARE = 0.5f

/** Smallest glyph a tile draws, which its strokes stay legible at. */
private val MinGlyph = 14.dp
