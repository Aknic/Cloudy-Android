package com.cloudy.player.ui.visual

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal enum class WindowLayoutMode {
  /** Portrait phones & vertical windows: docked bottom navigation bar. */
  PORTRAIT_BOTTOM,
  /**
   * Unfolded foldables (~1.20:1, e.g. 2208x1840), dual-screen / 3:2 wide (~1.55:1, e.g. 2784x1800),
   * tablets (~1.60:1, e.g. 2560x1600), and wide landscape windows: left navigation rail
   * ("Cloudy" + 3 nav tabs + bottom Settings) beside the right content pane with a centered
   * floating capsule mini-player bar.
   */
  LANDSCAPE_RAIL,
}

internal data class AdaptiveMetrics(
  val mode: WindowLayoutMode = WindowLayoutMode.PORTRAIT_BOTTOM,
  val aspectRatio: Float = 0.56f,
  val sideRailWidth: Dp = 0.dp,
  val contentWidth: Dp = 360.dp,
  val miniPlayerMaxWidth: Dp = 560.dp,
  val deckAspectRatio: Float = 1.5f,
  val deckMaxHeightFraction: Float = 0.44f,
  val deckMaxWidth: Dp = 860.dp,
  val settingsContentMaxWidth: Dp = Dp.Unspecified,
) {
  val isLandscapeRail: Boolean get() = mode == WindowLayoutMode.LANDSCAPE_RAIL
}

internal val LocalAdaptiveMetrics = compositionLocalOf { AdaptiveMetrics() }

/**
 * Pure aspect-ratio & width responsive layout calculator covering foldables (~1.20:1),
 * dual-screen / 3:2 devices (~1.55:1), tablets (~1.60:1), and standard portrait phones.
 */
internal fun computeAdaptiveMetrics(width: Dp, height: Dp): AdaptiveMetrics {
  val w = width.value.coerceAtLeast(1f)
  val h = height.value.coerceAtLeast(1f)
  val ratio = w / h
  val useRail = ratio >= 1.12f && w >= 560f
  if (!useRail) {
    return AdaptiveMetrics(
      mode = WindowLayoutMode.PORTRAIT_BOTTOM,
      aspectRatio = ratio,
      sideRailWidth = 0.dp,
      contentWidth = width,
      miniPlayerMaxWidth = width,
      deckAspectRatio = 1.5f,
      deckMaxHeightFraction = 0.44f,
      deckMaxWidth = width,
      settingsContentMaxWidth = Dp.Unspecified,
    )
  }
  val railWidth = when {
    w >= 1080f -> 108.dp
    w >= 760f -> 96.dp
    else -> 84.dp
  }
  val rightW = (w - railWidth.value).coerceAtLeast(360f)
  val miniMax = (rightW * 0.78f).coerceIn(340f, 620f).dp
  val deckRatio = when {
    ratio >= 1.48f -> 2.15f
    ratio >= 1.30f -> 1.98f
    else -> 1.85f
  }
  val deckHeightFrac = when {
    h < 460f -> 0.56f
    ratio >= 1.48f -> 0.46f
    else -> 0.43f
  }
  val deckMaxW = (rightW - 24f).coerceAtMost(880f).dp
  return AdaptiveMetrics(
    mode = WindowLayoutMode.LANDSCAPE_RAIL,
    aspectRatio = ratio,
    sideRailWidth = railWidth,
    contentWidth = rightW.dp,
    miniPlayerMaxWidth = miniMax,
    deckAspectRatio = deckRatio,
    deckMaxHeightFraction = deckHeightFrac,
    deckMaxWidth = deckMaxW,
    settingsContentMaxWidth = 780.dp,
  )
}
