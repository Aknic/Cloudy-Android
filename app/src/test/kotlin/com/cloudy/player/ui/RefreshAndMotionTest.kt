package com.cloudy.player.ui

import com.cloudy.player.data.netease.*
import com.cloudy.player.ui.visual.motionMillis
import com.cloudy.player.ui.visual.preferredRate
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class RefreshAndMotionTest {
  @Test fun native90OrMaximum() {
    assertEquals(60f, preferredRate(listOf(60f), true), 0f)
    assertEquals(89.98f, preferredRate(listOf(120f, 60f, 89.98f), true), 0f)
    assertEquals(144f, preferredRate(listOf(60f, 90f, 144f), false), 0f)
    assertEquals(120f, preferredRate(listOf(15f, 120f), true), 0f)
  }

  @Test fun unavailableModesFallBackToSystem() {
    assertEquals(0f, preferredRate(listOf(0f, -1f, Float.NaN), true), 0f)
    assertEquals(0f, preferredRate(emptyList(), false), 0f)
  }

  @Test fun timeScaleIsInverseAndBounded() {
    assertEquals(920, motionMillis(460, 0.5f))
    assertEquals(230, motionMillis(460, 2f))
    assertEquals(920, motionMillis(460, 0f))
    assertEquals(460, motionMillis(460, Float.NaN))
    assertEquals(0, motionMillis(0, 1.5f))
  }

  @Test fun detailArtworkKeepsRecommendationAndAlbumIdentity() {
    val original = Track(id = 5, album = Album(42, "Album", "old"), reason = "daily")
    val art = Track(id = 5, album = Album(42, picUrl = "new"))
    val list = listOf(original, Track(id = 9))
    assertEquals(listOf(original.copy(album = original.album.copy(picUrl = "new")), list[1]), list.withDetails(listOf(art)))
    assertEquals(list, list.withDetails(listOf(art.copy(album = Album(11, picUrl = "other")))))
  }

  @Test fun previousSettingsMigrateWithoutReplacingUserChoices() {
    val old = Json.decodeFromString<AppPreferences>("""{"glassRefraction":0.72,"barSpin":false}""")
    assertEquals(1f, old.motionSpeed, 0f)
    assertTrue(old.prefer90Hz)
    assertFalse(old.barSpin)
    val changed = old.copy(prefer90Hz = false, motionSpeed = 1.5f)
    assertEquals(changed, Json.decodeFromString<AppPreferences>(Json.encodeToString(changed)))
  }
}
