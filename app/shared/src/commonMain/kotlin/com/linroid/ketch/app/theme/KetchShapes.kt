package com.linroid.ketch.app.theme

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.dp

/**
 * Corner radii tuned to 1st-party Google Material 3 Expressive geometry (Android 16/17).
 *
 * @property xs 4 dp: segmented inner corners, progress tracks and the inner focus ring.
 * @property sm 12 dp: compact inputs, icon buttons, tooltips and sidebar items.
 * @property md 16 dp: menus, popovers, toasts, comfortable inputs and problem cards.
 * @property lg 24 dp: grouped cards, content cards, inspector, device cards and settings groups.
 * @property xl 28 dp: dialogs, the intake sheet and the command palette.
 * @property xxl 32 dp: the top corners of bottom sheets.
 * @property full pill: buttons, chips, segmented controls, tabs and pennants.
 * @property fab 18 dp: M3 Expressive squircle floating action button.
 * @property textField inputs: [sm] when compact, [md] when comfortable.
 */
@Immutable
data class KetchShapes(
  val xs: CornerBasedShape = RoundedCornerShape(4.dp),
  val sm: CornerBasedShape = RoundedCornerShape(12.dp),
  val md: CornerBasedShape = RoundedCornerShape(16.dp),
  val lg: CornerBasedShape = RoundedCornerShape(24.dp),
  val xl: CornerBasedShape = RoundedCornerShape(28.dp),
  val xxl: CornerBasedShape = RoundedCornerShape(32.dp),
  val full: CornerBasedShape = RoundedCornerShape(percent = 50),
  val fab: CornerBasedShape = RoundedCornerShape(18.dp),
  val textField: CornerBasedShape = sm,
) {
  /** Buttons. */
  val button: CornerBasedShape get() = full

  /** Cards. */
  val card: CornerBasedShape get() = lg

  /** First item in a grouped M3 Expressive card list. */
  val groupedTop: CornerBasedShape =
    RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 4.dp, bottomEnd = 4.dp)

  /** Middle item in a grouped M3 Expressive card list. */
  val groupedMiddle: CornerBasedShape get() = xs

  /** Last item in a grouped M3 Expressive card list. */
  val groupedBottom: CornerBasedShape =
    RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 24.dp, bottomEnd = 24.dp)

  /** Dialogs. */
  val dialog: CornerBasedShape get() = xl

  /** Menus and popovers. */
  val menu: CornerBasedShape get() = md

  /** Toasts. */
  val toast: CornerBasedShape get() = md

  /** Count badges. */
  val badge: CornerBasedShape get() = full

  /** Progress tracks and lanes. */
  val progressBar: CornerBasedShape get() = full

  /** Sidebar items. */
  val sidebarItem: CornerBasedShape get() = full

  /** Bottom sheets, rounded at the top only. */
  val sheetTop: CornerBasedShape =
    xxl.copy(bottomEnd = ZeroCornerSize, bottomStart = ZeroCornerSize)
}

/** The radius scale at [density]. */
fun ketchShapes(density: KetchDensity = KetchDensity.Compact): KetchShapes {
  val shapes = KetchShapes()
  return if (density == KetchDensity.Comfortable) shapes.copy(textField = shapes.md) else shapes
}
