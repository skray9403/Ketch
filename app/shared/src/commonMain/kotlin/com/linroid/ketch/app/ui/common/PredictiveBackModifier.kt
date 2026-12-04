package com.linroid.ketch.app.ui.common

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventTransitionState

/**
 * Applies a 1:1 predictive back scale, directional horizontal nudge, and rounded corner clip in
 * the draw phase so gesture progress never triggers recomposition.
 *
 * When [reduced] is true, the transform is skipped to respect reduced-motion preferences.
 */
internal fun Modifier.predictiveBackTransform(
  transitionStateProvider: () -> NavigationEventTransitionState,
  shape: Shape,
  reduced: Boolean,
): Modifier {
  if (reduced) return this
  return graphicsLayer {
    val state = transitionStateProvider()
    if (state is NavigationEventTransitionState.InProgress) {
      val progress = state.latestEvent.progress.coerceIn(0f, 1f)
      val scale = 1f - (progress * PREDICTIVE_BACK_SCALE_DELTA)
      scaleX = scale
      scaleY = scale
      val direction = when (state.latestEvent.swipeEdge) {
        NavigationEvent.EDGE_RIGHT -> -1f
        else -> 1f
      }
      translationX = direction * size.width * PREDICTIVE_BACK_SHIFT_FRACTION * progress
      this.shape = shape
      clip = progress > 0f
    }
  }
}

private const val PREDICTIVE_BACK_SCALE_DELTA = 0.08f
private const val PREDICTIVE_BACK_SHIFT_FRACTION = 0.05f
