package com.linroid.ketch.app.components

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.linroid.ketch.app.icons.KetchIcon
import com.linroid.ketch.app.icons.KetchIconImage
import com.linroid.ketch.app.theme.KetchMotion
import com.linroid.ketch.app.theme.KetchTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Position of an item inside an Android 16 Material 3 Expressive segmented card group. */
internal enum class SegmentedPosition {
  Single,
  Top,
  Middle,
  Bottom,
}

/**
 * Material 3 Expressive corner-morphing shape for segmented list cards: rests at
 * `24 dp` outer / `4 dp` inner corners and springs to a softer `14 dp / 10 dp` tactile
 * squeeze while pressed, driven by `MotionScheme.expressive().fastSpatialSpec()`.
 */
@Composable
internal fun rememberExpressiveSegmentedShape(
  position: SegmentedPosition,
  interactions: MutableInteractionSource,
): Shape {
  val pressed by interactions.collectIsPressedAsState()
  val spec = KetchTheme.motion.expressiveDp
  val topRest = when (position) {
    SegmentedPosition.Single, SegmentedPosition.Top -> 24.dp
    SegmentedPosition.Middle, SegmentedPosition.Bottom -> 4.dp
  }
  val bottomRest = when (position) {
    SegmentedPosition.Single, SegmentedPosition.Bottom -> 24.dp
    SegmentedPosition.Top, SegmentedPosition.Middle -> 4.dp
  }
  val topTarget = if (pressed) {
    if (topRest >= 20.dp) 14.dp else 10.dp
  } else {
    topRest
  }
  val bottomTarget = if (pressed) {
    if (bottomRest >= 20.dp) 14.dp else 10.dp
  } else {
    bottomRest
  }
  val top by animateDpAsState(targetValue = topTarget, animationSpec = spec, label = "seg_top")
  val bottom by animateDpAsState(targetValue = bottomTarget, animationSpec = spec, label = "seg_bottom")
  return RoundedCornerShape(
    topStart = top,
    topEnd = top,
    bottomEnd = bottom,
    bottomStart = bottom,
  )
}

/**
 * Material 3 Expressive shape-morphing helper for buttons, icon circles, and pill FABs:
 * springs between [defaultRadius] at rest and [pressedRadius] while pressed.
 */
@Composable
internal fun rememberExpressiveButtonShape(
  interactions: MutableInteractionSource,
  defaultRadius: Dp = 28.dp,
  pressedRadius: Dp = 12.dp,
): Shape {
  val pressed by interactions.collectIsPressedAsState()
  val radius by animateDpAsState(
    targetValue = if (pressed) pressedRadius else defaultRadius,
    animationSpec = KetchTheme.motion.expressiveDp,
    label = "btn_morph_radius",
  )
  return RoundedCornerShape(radius)
}

/**
 * Tactile Material 3 Expressive spring scale on press implemented as a zero-recomposition
 * [Modifier.Node] (`LayoutModifierNode` + `placeWithLayer`), deferring animation reads purely
 * into the graphics layer phase.
 */
internal fun Modifier.expressivePressScale(
  interactions: MutableInteractionSource,
  pressedScale: Float = 0.97f,
): Modifier = this then ExpressivePressScaleElement(interactions, pressedScale)

private data class ExpressivePressScaleElement(
  val interactions: MutableInteractionSource,
  val pressedScale: Float,
) : ModifierNodeElement<ExpressivePressScaleNode>() {
  override fun create(): ExpressivePressScaleNode =
    ExpressivePressScaleNode(interactions, pressedScale)

  override fun update(node: ExpressivePressScaleNode) {
    node.update(interactions, pressedScale)
  }

  override fun InspectorInfo.inspectableProperties() {
    name = "expressivePressScale"
    properties["pressedScale"] = pressedScale
  }
}

private class ExpressivePressScaleNode(
  private var interactions: MutableInteractionSource,
  private var pressedScale: Float,
) : Modifier.Node(), LayoutModifierNode {
  private val scale = Animatable(1f)
  private var collectJob: Job? = null
  private val pressSpring = spring<Float>(dampingRatio = 0.8f, stiffness = 800f)

  override fun onAttach() {
    startCollecting()
  }

  override fun onDetach() {
    collectJob?.cancel()
    collectJob = null
  }

  fun update(newInteractions: MutableInteractionSource, newPressedScale: Float) {
    pressedScale = newPressedScale
    if (interactions !== newInteractions) {
      interactions = newInteractions
      if (isAttached) {
        startCollecting()
      }
    }
  }

  private fun startCollecting() {
    collectJob?.cancel()
    collectJob = coroutineScope.launch {
      var activePresses = 0
      interactions.interactions.collect { interaction ->
        when (interaction) {
          is PressInteraction.Press -> activePresses++
          is PressInteraction.Release, is PressInteraction.Cancel -> {
            activePresses = (activePresses - 1).coerceAtLeast(0)
          }
        }
        val target = if (activePresses > 0) pressedScale else 1f
        launch { scale.animateTo(target, pressSpring) }
      }
    }
  }

  override fun MeasureScope.measure(
    measurable: Measurable,
    constraints: Constraints,
  ): MeasureResult {
    val placeable = measurable.measure(constraints)
    return layout(placeable.width, placeable.height) {
      placeable.placeWithLayer(0, 0) {
        val s = scale.value
        scaleX = s
        scaleY = s
      }
    }
  }
}

/**
 * Material 3 Expressive tonal circular icon button that morphs from a circle (`24 dp`)
 * into a soft squircle (`12 dp`) and springs inward (`0.93f`) while pressed.
 */
@Composable
internal fun ExpressiveTonalIconButton(
  icon: KetchIcon,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  iconSize: Dp = 20.dp,
  containerColor: Color = KetchTheme.colors.surfaceRaised,
  contentColor: Color = KetchTheme.colors.textPrimary,
) {
  val interactions = remember { MutableInteractionSource() }
  val shape = rememberExpressiveButtonShape(
    interactions = interactions,
    defaultRadius = 24.dp,
    pressedRadius = 12.dp,
  )
  FilledTonalIconButton(
    onClick = onClick,
    enabled = enabled,
    shape = shape,
    interactionSource = interactions,
    colors = IconButtonDefaults.filledTonalIconButtonColors(
      containerColor = containerColor,
      contentColor = contentColor,
    ),
    modifier = modifier.expressivePressScale(interactions, pressedScale = 0.93f),
  ) {
    KetchIconImage(icon = icon, size = iconSize, tint = contentColor)
  }
}

/**
 * Expressive spatial fade + subtle scale transition for `AnimatedContent` state swaps
 * (empty ↔ list, title ↔ search bar, tab bars, etc.).
 */
internal fun expressiveFadeScale(motion: KetchMotion): ContentTransform =
  (fadeIn(motion.expressiveEffects) +
    scaleIn(initialScale = 0.96f, animationSpec = motion.expressiveFastSpatial)) togetherWith
    (fadeOut(motion.expressiveFastEffects) +
      scaleOut(targetScale = 0.98f, animationSpec = motion.expressiveFastEffects))
