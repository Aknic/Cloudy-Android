package com.cloudy.player.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import com.cloudy.player.ui.visual.canShareBar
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
}
