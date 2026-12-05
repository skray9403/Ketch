package com.linroid.ketch.app.theme

import android.os.Build
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

internal actual fun isDynamicColorActive(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

@Composable
internal actual fun platformDynamicKetchColors(
  darkTheme: Boolean,
  fallback: KetchColors,
): KetchColors {
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return fallback
  val context = LocalContext.current
  val scheme = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
  return remember(scheme, fallback) {
    fallback.copy(
      canvas = scheme.surface,
      surface = scheme.surfaceContainerHigh,
      surfaceRaised = scheme.surfaceContainerHighest,
      surfaceSunken = scheme.surfaceContainer,
      surfaceHover = scheme.surfaceContainerHighest,
      surfacePressed = scheme.surfaceVariant,
      rowSelected = scheme.primaryContainer.copy(alpha = 0.42f),
      rowSelectedFocused = scheme.primaryContainer.copy(alpha = 0.58f),
      sidebarItemSelected = scheme.secondaryContainer,
      sidebarItemHover = scheme.surfaceContainerHigh,
      hairline = scheme.outlineVariant,
      borderStrong = scheme.outline,
      divider = scheme.outlineVariant,
      inverseSurface = scheme.inverseSurface,
      inverseOnSurface = scheme.inverseOnSurface,
      inverseAccent = scheme.inversePrimary,
      textPrimary = scheme.onSurface,
      textSecondary = scheme.onSurfaceVariant,
      textTertiary = scheme.onSurfaceVariant.copy(alpha = 0.72f),
      textDisabled = scheme.onSurface.copy(alpha = 0.38f),
      accent = scheme.primary,
      accentHover = scheme.primary.copy(alpha = 0.90f),
      accentSoft = scheme.primaryContainer,
      accentText = scheme.onPrimaryContainer,
      onAccent = scheme.onPrimary,
      lanes = fallback.laneRamp(scheme.primary),
    )
  }
}
