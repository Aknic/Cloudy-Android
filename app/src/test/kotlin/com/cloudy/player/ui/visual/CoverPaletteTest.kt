package com.cloudy.player.ui.visual

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverPaletteTest {

  @Test
  fun extractFromPixels_singleColorReturnsSingleGroundColor() {
    val blue = (0xFF shl 24) or (30 shl 16) or (90 shl 8) or 180
    val pixels = IntArray(64) { blue }
    val palette = CoverPalette.extractFromPixels(pixels)
    assertEquals(1, palette.size)
  }

  @Test
  fun extractFromPixels_multiColorExtractsGroundAndDistinctAccents() {
    val darkTeal = (0xFF shl 24) or (20 shl 16) or (48 shl 8) or 64
    val coral = (0xFF shl 24) or (230 shl 16) or (80 shl 8) or 96
    val gold = (0xFF shl 24) or (240 shl 16) or (200 shl 8) or 60

    val pixels = IntArray(100) { idx ->
      when {
        idx < 60 -> darkTeal
        idx < 85 -> coral
        else -> gold
      }
    }
    val palette = CoverPalette.extractFromPixels(pixels)
    assertTrue(palette.size >= 3)
    // Ground color should be closest to the majority darkTeal cluster
    assertTrue(palette[0].blue > palette[0].red)
  }
}
