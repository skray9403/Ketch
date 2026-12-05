package com.linroid.ketch.app.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * Text styles tuned to 1st-party Google Material 3 Expressive display hierarchy.
 * Inter for text, Inter Display for expressive titles and large numerals, JetBrains Mono for
 * URLs, paths and hashes, never for speeds or sizes. Every `numeral*` style uses tabular
 * figures, so digits do not jitter as progress ticks.
 */
@Immutable
data class KetchTypography(
  val pageTitle: TextStyle,
  val largeTitle: TextStyle,
  val titleL: TextStyle,
  val titleM: TextStyle,
  val bodyStrong: TextStyle,
  val body: TextStyle,
  val bodyS: TextStyle,
  val cell: TextStyle,
  val cellStrong: TextStyle,
  val caption: TextStyle,
  val label: TextStyle,
  val labelS: TextStyle,
  val eyebrow: TextStyle,
  val numeralXL: TextStyle,
  val numeralL: TextStyle,
  val numeral: TextStyle,
  val numeralS: TextStyle,
  val mono: TextStyle,
  val monoS: TextStyle,
)

/**
 * [text] as an eyebrow label shows it, in uppercase. Text styles cannot change case, so
 * labels set in [KetchTypography.eyebrow] go through this instead of uppercasing by hand.
 */
fun eyebrowText(text: String): String = text.uppercase()

/**
 * Builds the text styles from [sans] (Inter), [display] (Inter Display) and [mono]. At
 * [KetchDensity.Comfortable] row names and captions are a step larger.
 */
fun ketchTypography(
  sans: FontFamily = FontFamily.SansSerif,
  display: FontFamily = sans,
  mono: FontFamily = FontFamily.Monospace,
  density: KetchDensity = KetchDensity.Compact,
): KetchTypography {
  val comfortable = density == KetchDensity.Comfortable
  fun style(
    family: FontFamily,
    weight: FontWeight,
    size: Int,
    lineHeight: Int,
    tracking: TextUnit = 0.sp,
    tabular: Boolean = false,
  ) = TextStyle(
    fontFamily = family,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    letterSpacing = tracking,
    fontFeatureSettings = if (tabular) "tnum" else null,
  )
  return KetchTypography(
    pageTitle = style(display, FontWeight.Bold, 26, 32, (-0.4).sp),
    largeTitle = style(display, FontWeight.Bold, 32, 38, (-0.6).sp),
    titleL = style(display, FontWeight.SemiBold, 22, 28, (-0.3).sp),
    titleM = style(sans, FontWeight.SemiBold, 16, 22, (-0.1).sp),
    bodyStrong = style(sans, FontWeight.SemiBold, if (comfortable) 15 else 14, 20),
    body = style(sans, FontWeight.Normal, 14, 20),
    bodyS = style(sans, FontWeight.Normal, 13, 18),
    cell = style(sans, FontWeight.Normal, 13, 18),
    cellStrong = style(sans, FontWeight.Medium, 13, 18),
    caption = if (comfortable) {
      style(sans, FontWeight.Normal, 13, 18)
    } else {
      style(sans, FontWeight.Normal, 12, 16)
    },
    label = style(sans, FontWeight.SemiBold, 14, 18),
    labelS = style(sans, FontWeight.SemiBold, 12, 16),
    eyebrow = style(sans, FontWeight.Bold, 11, 14, 0.8.sp),
    numeralXL = style(display, FontWeight.Bold, 42, 46, (-1.1).sp, tabular = true),
    numeralL = style(display, FontWeight.Bold, 22, 26, (-0.4).sp, tabular = true),
    numeral = style(sans, FontWeight.SemiBold, 13, 18, tabular = true),
    numeralS = style(sans, FontWeight.Medium, 11, 14, tabular = true),
    mono = style(mono, FontWeight.Normal, 12, 18),
    monoS = style(mono, FontWeight.Normal, 11, 16),
  )
}
