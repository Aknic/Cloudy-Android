package com.cloudy.player.ui

import androidx.compose.ui.unit.dp
import com.cloudy.player.data.netease.*
import com.cloudy.player.ui.home.deckFan
import com.cloudy.player.ui.home.deckHeight
import com.cloudy.player.ui.home.deckList
import com.cloudy.player.ui.home.deckSwipeTarget
import com.cloudy.player.ui.home.deckTurns
import com.cloudy.player.ui.playlist.countLabel
import com.cloudy.player.ui.visual.playerGlassTransmission
import com.cloudy.player.ui.visual.advanceWavePhase
import com.cloudy.player.ui.visual.liquidBevelDp
import com.cloudy.player.ui.visual.GlassStyle
import org.junit.Assert.*
import org.junit.Test

class DeckAndGlassTest {
  @Test fun freshInstallDefaultsAndLegacyBackground() {
    val prefs = AppPreferences()
    assertEquals(AccentSource.COVER, prefs.accentSource)
    assertEquals(MaterialPreset.LIQUID_GLASS, prefs.activeMaterialPreset())
    assertTrue(prefs.sceneCover)
    assertFalse(prefs.progressSmoke)
    assertEquals(com.cloudy.player.ui.visual.BackdropMode.STATIC, prefs.backdropMode)
    assertEquals(prefs.backdropMode, com.cloudy.player.ui.visual.BackdropMode.fromName(null))
    assertEquals(com.cloudy.player.ui.visual.BackdropMode.SILK, com.cloudy.player.ui.visual.BackdropMode.fromName("SILK"))
  }

  @Test fun tabletDeckScalesWithWindowHeight() {
    fun scale(w: Int, h: Int) = com.cloudy.player.ui.home.deckScale(w, h, 6, 1f)
    val base = deckHeight(6, 1f).value + 8f
    assertEquals(1f, scale(360, 640), .001f)
    assertEquals(1f, scale(800, 400), .001f)
    assertEquals(.28f, scale(800, 1280) * base / 1280, .005f)
    assertEquals(.34f, scale(1280, 800) * base / 800, .005f)
  }

  @Test fun previewReflectsVisibleSurfacesAndHonorsPowerSaver() {
    val prefs = AppPreferences(panelGlassKind = GlassKind.PLAIN, barGlassKind = GlassKind.PLAIN,
      menuGlassKind = GlassKind.PLAIN, dialogGlassKind = GlassKind.PLAIN, analysisGlassKind = GlassKind.LIQUID)
    fun preview(p: AppPreferences) = GlassStyle(p, dark = false).previewKind
    assertEquals(GlassKind.PLAIN, preview(prefs))
    val frosted = prefs.copy(menuGlassKind = GlassKind.FROSTED)
    assertEquals(GlassKind.FROSTED, preview(frosted))
    val liquid = frosted.copy(barGlassKind = GlassKind.LIQUID)
    assertEquals(GlassKind.LIQUID, preview(liquid))
    assertEquals(GlassKind.PLAIN, preview(liquid.copy(powerSaver = true)))
  }

  @Test fun refractionStaysInsideTheRoundedEdge() {
    assertEquals(0f, liquidBevelDp(60f, 0f), 0f)
    assertEquals(0f, liquidBevelDp(0f, 22f), 0f)
    assertEquals(7f, liquidBevelDp(144f, 26f), .001f)
    assertEquals(7f, liquidBevelDp(58f, 100f), .001f)
    assertTrue(liquidBevelDp(24f, 12f) in 3f..4f)
    assertTrue(liquidBevelDp(58f, 4f) < 4f)
  }

  @Test fun landscapeThreeToTwoDeckHeightRespectsRatioAndFontScale() {
    assertEquals(200.dp.value, deckHeight(5, 1f, sheetWidth = 300.dp).value, .01f)
    assertEquals(240.dp.value, deckHeight(6, 1f, sheetWidth = 360.dp).value, .01f)
    assertTrue(deckHeight(5, 1.5f, sheetWidth = 300.dp) > deckHeight(5, 1f, sheetWidth = 300.dp))
    assertTrue(deckHeight(10, 1f, sheetWidth = 240.dp) > deckHeight(5, 1f, sheetWidth = 240.dp))
  }

  @Test fun spreadOnlyDuringTurn() {
    assertEquals(0f, deckFan(0f), 0f)
    assertEquals(1f, deckFan(0.5f), 0f)
    assertEquals(0f, deckFan(1f), 0f)
  }

  @Test fun swipeTargetWrapsBothUpAndDown() {
    val pages = listOf(DeckPageId.DAILY, DeckPageId.STYLE, DeckPageId.RADAR)
    assertEquals(DeckPageId.STYLE, deckSwipeTarget(pages, DeckPageId.DAILY, down = false))
    assertEquals(DeckPageId.RADAR, deckSwipeTarget(pages, DeckPageId.DAILY, down = true))
    assertEquals(DeckPageId.DAILY, deckSwipeTarget(pages, DeckPageId.STYLE, down = true))
    assertEquals(DeckPageId.DAILY, deckSwipeTarget(pages, DeckPageId.RADAR, down = false))
    assertNull(deckSwipeTarget(listOf(DeckPageId.DAILY), DeckPageId.DAILY, down = true))
    assertNull(deckSwipeTarget(pages, DeckPageId.WEEK, down = true))
  }

  @Test fun bookmarksTurnEveryVisibleSheetInBothDirections() {
    val pages = AppPreferences().visibleDeckPages()
    val forward = deckTurns(pages, DeckPageId.DAILY, DeckPageId.WEEK, MotionLevel.FULL, 1f)
    assertEquals(listOf(DeckPageId.STYLE, DeckPageId.RADAR, DeckPageId.FM, DeckPageId.WEEK), forward.map { it.page })
    assertTrue(forward.none { it.backwards })
    val back = deckTurns(pages, DeckPageId.WEEK, DeckPageId.STYLE, MotionLevel.FULL, 1f)
    assertEquals(listOf(DeckPageId.FM, DeckPageId.RADAR, DeckPageId.STYLE), back.map { it.page })
    assertTrue(back.all { it.backwards })
  }

  @Test fun bookmarkOrderHonorsCustomizationAndDoesNotWrap() {
    val pages = listOf(DeckPageId.WEEK, DeckPageId.CHARTS, DeckPageId.DAILY)
    fun route(to: DeckPageId) = deckTurns(pages, DeckPageId.WEEK, to, MotionLevel.FULL, 1f)
    assertEquals(pages.drop(1), route(DeckPageId.DAILY).map { it.page })
    assertTrue(route(DeckPageId.WEEK).isEmpty())
    assertTrue(route(DeckPageId.STYLE).isEmpty())
  }

  @Test fun longerRunsAccelerateAndRespectMotionPreferences() {
    val pages = AppPreferences().visibleDeckPages()
    fun route(index: Int, motion: MotionLevel = MotionLevel.FULL, speed: Float = 1f) =
      deckTurns(pages, pages.first(), pages[index], motion, speed)
    val single = route(1).single().millis
    val multi = route(4)
    assertTrue(multi.all { it.millis < single })
    assertTrue(multi.last().millis > multi[1].millis)
    assertTrue(route(4, speed = 2f).sumOf { it.millis } < multi.sumOf { it.millis })
    assertTrue(route(4, MotionLevel.LITE).sumOf { it.millis } < multi.sumOf { it.millis })
    assertTrue(route(4, MotionLevel.OFF).isEmpty())
  }

  @Test fun sameSongOnTwoPagesDoesNotImplySameSource() {
    val tracks = listOf(Track(id = 41))
    val daily = deckList(DeckPageId.DAILY, tracks)
    val fm = deckList(DeckPageId.FM, tracks)
    assertNotEquals(daily.sourceKey, fm.sourceKey)
    assertEquals(daily.sourceKey, daily.copy(name = "今天").sourceKey)
    assertEquals(tracks, daily.tracks)
    assertEquals("R_SO_4_41", fm.commentsFor(tracks.first()))
    assertNull(fm.commentsFor(null))
    assertNull(fm.commentsFor(Track(41, localUri = "content://media/41")))
  }

  @Test fun realPlaylistUsesItsOwnThread() {
    val radar = Playlist(3136952023, "私人雷达", "")
    assertEquals("A_PL_0_3136952023", radar.commentsFor(Track(123)))
    assertEquals("A_PL_0_3136952023", radar.commentsFor(null))
    assertEquals("256.5亿", countLabel(25650000000))
    assertEquals("117.5万", countLabel(1175000))
  }

  @Test fun playerUsesPreviewTransmissionWithoutBoostingMidtones() {
    assertEquals(0f, playerGlassTransmission(0f, true), 0f)
    assertEquals(.475f, playerGlassTransmission(.5f, true), .0001f)
    assertEquals(.684f, playerGlassTransmission(.72f, true), .0001f)
    assertEquals(.95f, playerGlassTransmission(1f, true), .0001f)
    assertEquals(.44f, playerGlassTransmission(1f, false), .0001f)
  }

  @Test fun wavesAdvanceAtTheSameSpeedAcrossRefreshRates() {
    for (fps in listOf(30, 60, 90, 120)) {
      var phase = 0f
      repeat(fps) { phase = advanceWavePhase(phase, 1_000_000_000L / fps) }
      assertEquals(.65f, phase, .0001f)
    }
    assertEquals(1f, advanceWavePhase(1f, 0L), 0f)
    assertTrue(advanceWavePhase(0f, 2_000_000_000L) < .04f)
    assertTrue(advanceWavePhase(6.28f, 16_666_667L) in 0f..0.01f)
  }
}
