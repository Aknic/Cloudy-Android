package com.cloudy.player.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import com.cloudy.player.ui.visual.WindowLayoutMode
import com.cloudy.player.ui.visual.canShareBar
import com.cloudy.player.ui.visual.computeAdaptiveMetrics
import com.cloudy.player.ui.visual.tabWeight
import com.cloudy.player.ui.visual.lerpRect
import com.cloudy.player.ui.visual.showSettingsTitle
import com.cloudy.player.ui.visual.smoothFadeAlpha
import com.cloudy.player.ui.visual.smoothstep
import com.cloudy.player.ui.visual.stackSearchFilters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeBarTest {
  @Test fun sharedTabStripReservesSpaceForLongLibraryLabels() {
    val titles = listOf("创建的歌单", "收藏的歌单", "专辑", "歌手")
    val weights = titles.map { tabWeight(it, true) }
    val widths = weights.map { it * 340f / weights.sum() }
    assertEquals(widths[0], widths[1])
    assertEquals(widths[2], widths[3])
    assertTrue(widths[0] > widths[2])
    titles.forEachIndexed { i, title -> assertTrue(widths[i] >= title.length * 13 + 16) }
    assertEquals(1, titles.map { tabWeight(it, false) }.distinct().size)
  }

  @Test fun portraitRetainsFullPlayerAndSingleRowHeaders() {
    assertFalse(canShareBar(360.dp, 1f))
    assertTrue(showSettingsTitle(360.dp, 1f))
    assertFalse(stackSearchFilters(336.dp, 1f))
  }

  @Test fun widePlayerOnlyJoinsWhenSpacePermits() {
    assertFalse(canShareBar(599.dp, 1f))
    assertTrue(canShareBar(600.dp, 1f))
    assertTrue(canShareBar(640.dp, 1.25f))
    assertFalse(canShareBar(640.dp, 1.5f))
  }

  @Test fun smallWindowsAndLargeFontsGiveLabelsPriority() {
    assertFalse(showSettingsTitle(320.dp, 1f))
    assertFalse(showSettingsTitle(360.dp, 1.25f))
    assertTrue(stackSearchFilters(280.dp, 1f))
    assertTrue(stackSearchFilters(336.dp, 1.5f))
  }

  @Test fun smoothFadeAndMotionInterpolationAreMonotonicAndBounded() {
    assertEquals(0f, smoothFadeAlpha(0f), 1e-5f)
    assertEquals(0.5f, smoothFadeAlpha(0.5f), 1e-5f)
    assertEquals(1f, smoothFadeAlpha(1f), 1e-5f)
    var prev = -1f
    for (i in 0..20) {
      val v = smoothFadeAlpha(i / 20f)
      assertTrue(v >= prev)
      prev = v
    }

    assertEquals(0f, smoothstep(0.2f, 0.8f, 0.1f), 1e-5f)
    assertEquals(0.5f, smoothstep(0.2f, 0.8f, 0.5f), 1e-5f)
    assertEquals(1f, smoothstep(0.2f, 0.8f, 0.9f), 1e-5f)

    val mid = lerpRect(Rect(0f, 100f, 40f, 140f), Rect(100f, 0f, 300f, 200f), 0.5f)
    assertEquals(Rect(50f, 50f, 170f, 170f), mid)
  }

  @Test fun adaptiveLayoutCoversFoldableDualScreenTabletAndPortrait() {
    // Portrait phone (1080x1920 @ 480dpi = 360x640dp) stays docked bottom nav.
    val phone = computeAdaptiveMetrics(360.dp, 640.dp)
    assertEquals(WindowLayoutMode.PORTRAIT_BOTTOM, phone.mode)
    assertEquals(0.dp, phone.sideRailWidth)

    // Portrait foldable (1840x2208 @ 440dpi = 669x803dp, ratio 0.83) stays bottom nav.
    val portraitFold = computeAdaptiveMetrics(669.dp, 803.dp)
    assertEquals(WindowLayoutMode.PORTRAIT_BOTTOM, portraitFold.mode)

    // Unfolded foldable (2208x1840 @ 440dpi = 803x669dp, ratio 1.20:1) uses left rail & panoramic deck.
    val fold = computeAdaptiveMetrics(803.dp, 669.dp)
    assertEquals(WindowLayoutMode.LANDSCAPE_RAIL, fold.mode)
    assertEquals(126.dp, fold.sideRailWidth)
    assertTrue(fold.deckAspectRatio >= 2.8f)

    // Dual-screen (2784x1800 @ 440dpi = 1012x655dp, ratio 1.55:1) uses left rail with wider panoramic deck.
    val dual = computeAdaptiveMetrics(1012.dp, 655.dp)
    assertEquals(WindowLayoutMode.LANDSCAPE_RAIL, dual.mode)
    assertTrue(dual.deckAspectRatio > fold.deckAspectRatio)

    // Tablet (2560x1600 @ 320dpi = 1280x800dp, ratio 1.60:1) uses wide rail & capped mini-player.
    val tablet = computeAdaptiveMetrics(1280.dp, 800.dp)
    assertEquals(WindowLayoutMode.LANDSCAPE_RAIL, tablet.mode)
    assertEquals(140.dp, tablet.sideRailWidth)
    assertTrue(tablet.miniPlayerMaxWidth <= 620.dp)

    // Similar ratio at a smaller resolution (e.g. 640x533dp, 1.20:1) also adapts cleanly.
    val compactRatio = computeAdaptiveMetrics(640.dp, 533.dp)
    assertEquals(WindowLayoutMode.LANDSCAPE_RAIL, compactRatio.mode)
    assertEquals(104.dp, compactRatio.sideRailWidth)
  }
}
