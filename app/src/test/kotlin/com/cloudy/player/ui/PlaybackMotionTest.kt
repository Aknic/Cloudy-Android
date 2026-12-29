package com.cloudy.player.ui

import androidx.compose.ui.geometry.Offset
import com.cloudy.player.data.netease.Album
import com.cloudy.player.data.netease.AppPreferences
import com.cloudy.player.data.netease.Artist
import com.cloudy.player.data.netease.Track
import com.cloudy.player.player.PcmSpectrum
import com.cloudy.player.player.SpectrumFrame
import com.cloudy.player.ui.nowplaying.WallLayout
import com.cloudy.player.ui.nowplaying.rowShift
import com.cloudy.player.ui.nowplaying.wallPitch
import com.cloudy.player.ui.visual.menuOffset
import com.cloudy.player.ui.nowplaying.PLAYER_IDLE_MS
import com.cloudy.player.ui.nowplaying.canHidePlaybackControls
import com.cloudy.player.ui.nowplaying.drumPose
import com.cloudy.player.ui.nowplaying.wallMatches
import com.cloudy.player.ui.theme.revealRadius
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class PlaybackMotionTest {
  @Test fun idleControlsHideOnlyDuringUninterruptedPlayback() {
    assertEquals(5000L, PLAYER_IDLE_MS)
    for (page in 0..3) {
      assertEquals(page < 2, canHidePlaybackControls(page, enabled = true, playing = true, interacting = false))
      assertFalse(canHidePlaybackControls(page, enabled = true, playing = false, interacting = false))
      assertFalse(canHidePlaybackControls(page, enabled = true, playing = true, interacting = true))
      assertFalse(canHidePlaybackControls(page, enabled = false, playing = true, interacting = false))
    }
  }

  @Test fun coverWallKeepsOriginalQueueIndices() {
    val tracks = listOf(
      Track(80, "光年", album = Album(name = "Summer")),
      Track(30, "Summer Rain", artists = listOf(Artist(name = "云"))),
      Track(50, "云朵"),
    )
    assertEquals(listOf(0, 1), wallMatches(tracks, " SUMmer "))
    assertEquals(listOf(1, 2), wallMatches(tracks, "云"))
    assertTrue(wallMatches(tracks, "   ").isEmpty())
    assertTrue(wallMatches(tracks, "winter").isEmpty())
  }

  @Test fun panStaysBoundedAndRendersOnlyVisibleTiles() {
    val layout = WallLayout(103, 300f, 210f, 100f)
    for (index in 0 until layout.count) {
      val pan = layout.center(index)
      assertEquals(pan, layout.clamp(pan))
      val indices = layout.visible(pan)
      assertTrue(index in indices)
      assertTrue(indices.size <= 16)
      assertTrue(indices.all { it in 0 until layout.count })
    }
    assertEquals(Offset.Zero, layout.clamp(Offset(900f, 100f)))
    assertEquals(Offset(-1400f, -490f), layout.clamp(Offset(-2000f, -3000f)))
  }

  @Test fun smallAndEmptyQueuesAreCentered() {
    val layout = WallLayout(1, 300f, 400f, 100f)
    assertEquals(Offset(100f, 150f), layout.center(0))
    assertEquals(listOf(0), layout.visible(layout.center(0)))
    assertTrue(WallLayout(0, 10f, 10f, 20f).visible(Offset.Zero).isEmpty())
  }

  @Test fun wallSwayKeepsBothEdgesAndAlternatesRows() {
    val layout = WallLayout(100, 300f, 200f, 100f)
    assertEquals(24f, rowShift(0, 24f), 0f)
    assertEquals(-24f, rowShift(1, 24f), 0f)
    assertTrue(layout.shows(0, Offset.Zero, 0f))
    assertFalse(layout.shows(0, Offset(-50f, 0f), 0f))
    assertFalse(layout.shows(-1, Offset.Zero, 0f))
    val overscan = layout.visible(Offset(-100f, -100f), 48f, 24f)
    assertTrue(0 in overscan)
    assertTrue(3 * layout.columns + 4 in overscan)
    assertTrue(overscan.size <= 20)
  }

  @Test fun landscapeShowsTwoRowsWithoutShrinkingPhonePortrait() {
    val pitch = wallPitch(640f, 130f)
    assertTrue(pitch >= 56f && pitch * 2 <= 130f * .88f)
    assertTrue(wallPitch(640f, 123f) * 2 <= 123f * .88f)
    assertTrue(wallPitch(360f, 306f) in 90f..96f)
    assertTrue(wallPitch(640f, 0f) > 0f)
  }

  @Test fun menuFitsNearTriggerAndClampsAtEdges() {
    assertEquals(0, menuOffset(-22f, 320, 240, 24))
    assertEquals(42, menuOffset(66f, 320, 240, 24))
    assertEquals(80, menuOffset(319f, 320, 240, 24))
    assertEquals(0, menuOffset(400f, 180, 240, 24))
  }

  @Test fun drumIsSymmetricAndNeverInvertsGlyphs() {
    val center = drumPose(0f, 300f, 1100f)
    val top = drumPose(-200f, 300f, 1100f)
    val bottom = drumPose(200f, 300f, 1100f)
    assertEquals(1f, center.scale, 1e-5f)
    assertEquals(top.shift, -bottom.shift, 1e-5f)
    assertTrue(top.shift > 0 && top.scale < center.scale && top.light < center.light)
    assertTrue(drumPose(10000f, 300f, 1100f).squash > 0)
  }

  @Test fun revealReachesEveryCorner() {
    assertEquals(5f, revealRadius(3f, 4f, Offset.Zero), 0.001f)
    assertEquals(5f, revealRadius(6f, 8f, Offset(3f, 4f)), 0.001f)
    assertEquals(5f, revealRadius(5f, 5f, Offset(2f, 4f)), 0.001f)
  }

  @Test fun existingPreferencesMigrateAndOverridesRoundTrip() {
    val old = Json.decodeFromString<AppPreferences>("""{"lyricBlur":false}""")
    assertTrue(old.npCalm && !old.progressSmoke && old.stageSparks && old.lyricPerspective)
    assertFalse(old.lyricBlur)
    val changed = old.copy(npCalm = false, progressSmoke = true, stageSparks = false,
      lyricPerspective = false, lyricTilt = 0.23f)
    assertEquals(changed, Json.decodeFromString<AppPreferences>(Json.encodeToString(AppPreferences.serializer(), changed)))
  }

  private fun stereo(l: Int, r: Int): SpectrumFrame {
    val buffer = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
    repeat(1024) { i ->
      val v = sin(2 * PI * 1.5 * i / 1024)
      buffer.putShort((l * v).toInt().toShort()).putShort((r * v).toInt().toShort())
    }
    buffer.flip()
    var sample: SpectrumFrame? = null
    PcmSpectrum(48000, 2).read(buffer) { sample = it }
    return requireNotNull(sample)
  }

  @Test fun measuresStereoBalancePhaseAndSilence() {
    assertEquals(1f, stereo(10000, 10000).correlation, 0.0001f)
    assertEquals(-1f, stereo(-8000, 16000).correlation, 0.0001f)
    assertEquals(1f / 3, stereo(8000, 16000).balance, 0.0001f)
    assertEquals(-1f, stereo(8000, 0).balance, 0.0001f)
    val silent = stereo(0, 0)
    assertEquals(0f, silent.balance, 0f)
    assertEquals(0f, silent.correlation, 0f)
  }

  @Test fun subBinWidthsDoNotLeaveHolesInBassDisplay() {
    val f = stereo(12000, 0)
    assertTrue((0..4).all { f.left[it] > 0f })
    assertTrue(f.right.all { it == 0f })
  }
}
