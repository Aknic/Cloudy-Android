package com.cloudy.player.ui

import com.cloudy.player.data.netease.AppPreferences
import com.cloudy.player.data.netease.GlassKind
import com.cloudy.player.data.netease.MaterialPreset
import com.cloudy.player.ui.visual.GlassPlace
import com.cloudy.player.ui.visual.GlassStyle
import com.cloudy.player.ui.visual.menuTransmission
import com.cloudy.player.ui.visual.fastBoxBlurPixels
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class GlassTest {
  @Test fun legacyAlphaAndPanelSelectionMigrate() {
    val old = Json.decodeFromString<AppPreferences>(
      """{"glassAlpha":0.52,"glassRefraction":0.67,"panelGlassKind":"LIQUID"}""")
    assertEquals(0.48f, old.glassClarity(false), 0.0001f)
    assertEquals(0.48f, old.glassClarity(true), 0.0001f)
    assertEquals(0.67f, old.glassRefraction, 0f)
    assertTrue(GlassPlace.entries.all { it.selected(old) == GlassKind.LIQUID })
    assertEquals(MaterialPreset.LIQUID_GLASS, old.activeMaterialPreset())
  }

  @Test fun transparentEndAndOpaqueEndAreReachable() {
    for (i in 0..100) {
      val level = i / 100f
      assertEquals(level, AppPreferences().withClarity(false, level).glassClarity(false), 1e-6f)
    }
    assertEquals(0f, AppPreferences().withClarity(false, -5f).glassClarity(false), 0f)
    assertEquals(1f, AppPreferences().withClarity(false, 2f).glassClarity(false), 0f)
  }

  @Test fun themeValuesRoundTripAndBendIsIndependent() {
    val settings = AppPreferences(glassRefraction = 0f).withClarity(true, 0.93f).withClarity(false, 0.25f)
    val saved = Json.decodeFromString<AppPreferences>(Json.encodeToString(AppPreferences.serializer(), settings))
    assertEquals(0.93f, saved.glassClarity(true), 1e-6f)
    assertEquals(0.25f, saved.glassClarity(false), 1e-6f)
    assertEquals(0f, saved.glassRefraction, 0f)
  }

  @Test fun presetsDoNotOverwriteUserOptics() {
    val start = AppPreferences(glassRefraction = 0.81f).withClarity(true, 0.2f).withClarity(false, 0.8f)
    for (preset in MaterialPreset.entries) {
      val p = start.withMaterial(preset)
      assertEquals(preset, p.activeMaterialPreset())
      assertEquals(start.glassAlpha, p.glassAlpha, 0f)
      assertEquals(start.glassAlphaDark, p.glassAlphaDark)
      assertEquals(start.glassRefraction, p.glassRefraction, 0f)
    }
  }

  @Test fun regionsAreIndependentAndPowerSaverBypassesAllEffects() {
    val flat = AppPreferences().withMaterial(MaterialPreset.FLAT)
    for (area in GlassPlace.entries) {
      val custom = area.select(flat, GlassKind.FROSTED)
      assertNull(custom.activeMaterialPreset())
      assertEquals(listOf(area), GlassPlace.entries.filter { it.selected(custom) != GlassKind.PLAIN })
      val off = GlassStyle(custom.copy(powerSaver = true), false)
      assertFalse(off.enabled)
      assertTrue(GlassPlace.entries.all { off.kind(it) == GlassKind.PLAIN })
      assertTrue(GlassStyle(area.select(off.prefs, GlassKind.LIQUID), false).enabled)
    }
  }

  @Test fun popupTransmissionKeepsTextLegibleAndUsesClarity() {
    for (dark in listOf(true, false)) {
      assertEquals(0f, menuTransmission(1f, dark, false), 0f)
      assertEquals(0f, menuTransmission(0f, dark, true), 0f)
      val normal = menuTransmission(.6f, dark, true)
      val max = menuTransmission(1f, dark, true)
      assertTrue(normal > .18f && normal < max)
      assertTrue(max < .5f)
    }
  }

  @Test fun fastBoxBlurSmoothsStepAndPreservesSolidColor() {
    val w = 16
    val h = 16
    val solidColor = 0xFF4A7BC8.toInt()
    val solid = IntArray(w * h) { solidColor }
    fastBoxBlurPixels(solid, w, h, radius = 4, passes = 3)
    assertTrue(solid.all { it == solidColor })

    // Left half black, right half white -> blurred center should transition smoothly
    val step = IntArray(w * h) { idx -> if (idx % w < w / 2) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    fastBoxBlurPixels(step, w, h, radius = 3, passes = 3)
    val leftEdgeR = (step[0] ushr 16) and 0xFF
    val midLeftR = (step[w / 2 - 1] ushr 16) and 0xFF
    val midRightR = (step[w / 2] ushr 16) and 0xFF
    val rightEdgeR = (step[w - 1] ushr 16) and 0xFF
    assertTrue("Expected monotonic gradient across edge: $leftEdgeR <= $midLeftR < $midRightR <= $rightEdgeR",
      leftEdgeR < midLeftR && midLeftR < midRightR && midRightR < rightEdgeR)
    assertTrue("Center should blend near mid-gray, got $midLeftR / $midRightR",
      midLeftR in 60..140 && midRightR in 115..195)
  }
}
