package com.linroid.ketch.app.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val ExpressiveScheme: MotionScheme = MotionScheme.expressive()

/**
 * Durations, easings and springs. With [reduced] set, every duration is 0 and the springs
 * snap, so nothing moves.
 */
@Immutable
data class KetchMotion(
  val micro: Int = 90,
  val short: Int = 150,
  val medium: Int = 220,
  val long: Int = 320,
  val longExit: Int = 200,
  val xlong: Int = 480,
  val easeStandard: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f),
  val easeDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f),
  val easeAccelerate: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f),
  val progressSpring: FiniteAnimationSpec<Float> = spring(dampingRatio = 1f, stiffness = 200f),
  val placementSpring: FiniteAnimationSpec<IntOffset> = spring(stiffness = 400f),
  val headGlide: FiniteAnimationSpec<Float> = tween(200, easing = LinearEasing),
  val expressiveSpatial: FiniteAnimationSpec<Float> = ExpressiveScheme.defaultSpatialSpec(),
  val expressiveFastSpatial: FiniteAnimationSpec<Float> = ExpressiveScheme.fastSpatialSpec(),
  val expressiveEffects: FiniteAnimationSpec<Float> = ExpressiveScheme.defaultEffectsSpec(),
  val expressiveFastEffects: FiniteAnimationSpec<Float> = ExpressiveScheme.fastEffectsSpec(),
  val expressiveDp: FiniteAnimationSpec<Dp> = ExpressiveScheme.fastSpatialSpec(),
  val expressiveColor: FiniteAnimationSpec<Color> = ExpressiveScheme.fastEffectsSpec(),
  val expressiveIntSize: FiniteAnimationSpec<IntSize> = ExpressiveScheme.defaultSpatialSpec(),
  val expressiveIntOffset: FiniteAnimationSpec<IntOffset> = ExpressiveScheme.defaultSpatialSpec(),
  val pulse: Int = 1600,
  val pulseAlpha: Float = 0.28f,
  val pulseGrowth: Dp = 5.dp,
  val reduced: Boolean = false,
)

/** The motion tokens, or the still version when [reduceMotion] is set. */
fun ketchMotion(reduceMotion: Boolean = false): KetchMotion {
  if (!reduceMotion) return KetchMotion()
  return KetchMotion(
    micro = 0,
    short = 0,
    medium = 0,
    long = 0,
    longExit = 0,
    xlong = 0,
    progressSpring = snap(),
    placementSpring = snap(),
    headGlide = snap(),
    expressiveSpatial = snap(),
    expressiveFastSpatial = snap(),
    expressiveEffects = snap(),
    expressiveFastEffects = snap(),
    expressiveDp = snap(),
    expressiveColor = snap(),
    expressiveIntSize = snap(),
    expressiveIntOffset = snap(),
    pulse = 0,
    reduced = true,
  )
}
