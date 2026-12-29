package com.cloudy.player.data.netease

import com.cloudy.player.ui.home.deckLiftDegrees
import com.cloudy.player.ui.visual.BackdropMode
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomizationModelsTest {

  @Test
  fun homeSectionOrder_normalizesAndReordersCleanly() {
    val partial = listOf(HomeSectionId.CHARTS, HomeSectionId.DAILY)
    val norm = CustomizationOrder.normalize(partial, HomeSectionId.entries)
    assertEquals(
      listOf(HomeSectionId.CHARTS, HomeSectionId.DAILY, HomeSectionId.PLAYLISTS, HomeSectionId.QQ_PLAYLISTS, HomeSectionId.QQ_CHARTS, HomeSectionId.HIGH_QUALITY),
      norm,
    )

    val moved = CustomizationOrder.move(norm, HomeSectionId.entries, HomeSectionId.PLAYLISTS, -1)
    assertEquals(
      listOf(HomeSectionId.CHARTS, HomeSectionId.PLAYLISTS, HomeSectionId.DAILY, HomeSectionId.QQ_PLAYLISTS, HomeSectionId.QQ_CHARTS, HomeSectionId.HIGH_QUALITY),
      moved,
    )
  }

  @Test
  fun toggleHidden_neverHidesLastVisibleItem() {
    val all = listOf(DeckPageId.DAILY, DeckPageId.DISCOVERY, DeckPageId.FM, DeckPageId.CHARTS)
    var hidden = emptySet<DeckPageId>()
    hidden = CustomizationOrder.toggleHidden(all, hidden, all, DeckPageId.DAILY, show = false, minVisible = 1)
    hidden = CustomizationOrder.toggleHidden(all, hidden, all, DeckPageId.DISCOVERY, show = false, minVisible = 1)
    hidden = CustomizationOrder.toggleHidden(all, hidden, all, DeckPageId.FM, show = false, minVisible = 1)
    assertEquals(3, hidden.size)

    // Attempting to hide the final remaining page must be ignored
    val afterLastAttempt = CustomizationOrder.toggleHidden(all, hidden, all, DeckPageId.CHARTS, show = false, minVisible = 1)
    assertEquals(hidden, afterLastAttempt)
    assertFalse(DeckPageId.CHARTS in afterLastAttempt)

    // Re-showing works
    val reshown = CustomizationOrder.toggleHidden(all, afterLastAttempt, all, DeckPageId.DAILY, show = true, minVisible = 1)
    assertFalse(DeckPageId.DAILY in reshown)
  }

  @Test
  fun appPreferences_roundTripsThroughJsonWithAllCustomizationFields() {
    val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    val original = AppPreferences(
      showCalendarDeck = false,
      homeSectionOrder = listOf(HomeSectionId.HIGH_QUALITY, HomeSectionId.CHARTS, HomeSectionId.PLAYLISTS, HomeSectionId.DAILY),
      homeSectionHidden = setOf(HomeSectionId.DAILY),
      startTab = StartTab.LIBRARY,
      foldedLibraryGroups = setOf(LibraryEntryId.SAVED_PLAYLISTS),
      theme = ThemePreference.DARK,
      accentSource = AccentSource.COVER,
      accentPreset = AccentPreset.VIOLET,
      barFloating = false,
      barGlassKind = GlassKind.FROSTED,
      glassAlpha = 0.62f,
      glassRefraction = 0.8f,
      motionLevel = MotionLevel.LITE,
      barSpin = false,
      backdropMode = BackdropMode.LATENT,
      sceneCover = true,
      uiFont = FontChoice.WENKAI,
      lyricFontFollowUi = false,
      lyricFont = FontChoice.SERIF,
      uiFontScale = 1.1f,
      lyricFontScale = 1.25f,
      lyricAlign = LyricAlign.CENTER,
      lyricWholeLine = true,
    )

    val encoded = json.encodeToString(AppPreferences.serializer(), original)
    val decoded = json.decodeFromString(AppPreferences.serializer(), encoded)
    assertEquals(original, decoded)
    assertEquals(FontChoice.SERIF, decoded.effectiveLyricFont)
    assertTrue(LibraryEntryId.SAVED_PLAYLISTS in decoded.foldedLibraryGroups)
  }

  @Test
  fun defaultCalendarAndLegacyOrder() {
    assertEquals(listOf(DeckPageId.DAILY, DeckPageId.STYLE, DeckPageId.RADAR, DeckPageId.FM, DeckPageId.WEEK, DeckPageId.QQ_DAILY),
      AppPreferences().visibleDeckPages())
    val old = Json.decodeFromString<AppPreferences>(
      """{"deckOrder":["FM","DAILY","CHARTS","DISCOVERY"],"deckHidden":["CHARTS"],"backdropMode":"RIPPLE"}""")
    assertEquals(listOf(DeckPageId.FM, DeckPageId.DAILY, DeckPageId.DISCOVERY), old.visibleDeckPages().take(3))
    assertTrue(DeckPageId.QQ_DAILY in old.visibleDeckPages())
    assertFalse(DeckPageId.QQ_DAILY in old.copy(deckHidden = setOf(DeckPageId.QQ_DAILY)).visibleDeckPages())
    assertTrue(old.sceneCover)
    assertFalse(Json.decodeFromString<AppPreferences>("""{"sceneCover":false}""").sceneCover)
    assertEquals(BackdropMode.RIPPLE, old.backdropMode)
    assertEquals(10, generateSequence(BackdropMode.STATIC) { it.next() }.take(10).distinct().count())
    assertEquals(BackdropMode.STATIC, BackdropMode.MOON.next())
  }

  @Test
  fun calendarDeck_liftDegreesAndShortLabelsMatchCloudyDesign() {
    assertEquals(0f, deckLiftDegrees(0f), 0.001f)
    assertEquals(60f, deckLiftDegrees(0.5f), 0.01f)
    assertEquals(90f, deckLiftDegrees(1f), 0.001f)
    assertEquals(0f, deckLiftDegrees(-0.5f), 0.001f)
    assertEquals(90f, deckLiftDegrees(1.5f), 0.001f)

    assertEquals("日推", DeckPageId.DAILY.shortLabel)
    assertEquals("发现", DeckPageId.DISCOVERY.shortLabel)
    assertEquals("FM", DeckPageId.FM.shortLabel)
    assertEquals("榜单", DeckPageId.CHARTS.shortLabel)
  }
}
