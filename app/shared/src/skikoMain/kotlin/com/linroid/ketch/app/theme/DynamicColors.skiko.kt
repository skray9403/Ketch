package com.linroid.ketch.app.theme

import androidx.compose.runtime.Composable

@Composable
internal actual fun platformDynamicKetchColors(
  darkTheme: Boolean,
  fallback: KetchColors,
): KetchColors = fallback

internal actual fun isDynamicColorActive(): Boolean = false
