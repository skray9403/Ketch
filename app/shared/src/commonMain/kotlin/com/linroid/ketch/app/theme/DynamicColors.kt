package com.linroid.ketch.app.theme

import androidx.compose.runtime.Composable

/**
 * Returns Android 12+ Material You / Material 3 Expressive dynamic colors mapped onto
 * [KetchColors] when supported by the platform, or [fallback] otherwise.
 */
@Composable
internal expect fun platformDynamicKetchColors(
  darkTheme: Boolean,
  fallback: KetchColors,
): KetchColors

/** Whether the current platform actively uses system wallpaper Dynamic Color (Android 12+). */
internal expect fun isDynamicColorActive(): Boolean
