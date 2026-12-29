package com.cloudy.player.player

import com.cloudy.player.data.netease.Track
import com.cloudy.player.lyrics.LyricLine
import com.cloudy.player.lyrics.LyricWord
import com.cloudy.player.ui.nowplaying.sungOffset
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class PlayerFeaturesTest {
  @Test fun publicLibraryClassifiesByOwnerWhenViewerIsLoggedOut() {
    val playlist = com.cloudy.player.data.netease.Playlist(123, "test", "",
      creator = com.cloudy.player.data.netease.PlaylistCreator(42, "creator"))
    assertTrue(playlist.forLibrary(13).subscribed)
    assertFalse(playlist.forLibrary(42).subscribed)
    assertFalse(playlist.copy(subscribed = true).forLibrary(42).subscribed)
    assertTrue(playlist.copy(creator = com.cloudy.player.data.netease.PlaylistCreator(), subscribed = true)
      .forLibrary(13).subscribed)
  }

  @Test fun signedUrlRotationOnlyReusesSameAudioAndAccount() {
    val song = com.cloudy.player.data.netease.SongStream(
      "https://example.com/1", 8192L, "mp3", "standard", "a123456789abcdef0123456789abcdef")
    val key = song.cacheKey(3, 8)
    assertNotNull(key)
    assertEquals(key, song.copy(url = "https://example.com/2").cacheKey(3, 8))
    assertNotEquals(key, song.cacheKey(4, 8))
    assertNotEquals(key, song.cacheKey(null, 8))
    assertNotEquals(key, song.cacheKey(3, 9))
    assertNotEquals(key, song.copy(level = "lossless").cacheKey(3, 8))
    assertNotEquals(key, song.copy(md5 = "f".repeat(32)).cacheKey(3, 8))
    assertNull(song.copy(md5 = "").cacheKey(3, 8))
    assertNull(song.copy(md5 = "z".repeat(32)).cacheKey(3, 8))
  }

  private val queue = List(5) { Track(id = it.toLong(), name = "song $it") }
  private val state = PlaybackUiState(queue = queue, currentIndex = 2, currentTrack = queue[2], positionMs = 13000)

  @Test fun queueEditsPreserveCurrentTrackAndPosition() {
    assertSame(state, state.removeQueued(2))
    assertSame(state, state.removeQueued(-1))
    assertEquals(1, state.removeQueued(0).currentIndex)
    assertEquals(2, state.removeQueued(4).currentIndex)
    val promoted = state.insertNext(queue[0])
    assertEquals(listOf(1L, 2L, 0L, 3L, 4L), promoted.queue.map { it.id })
    assertEquals(state.currentTrack, promoted.queue[promoted.currentIndex])
    assertEquals(state.positionMs, promoted.positionMs)
    assertTrue(promoted.nextRequested)
    assertFalse(promoted.removeQueued(promoted.currentIndex + 1).nextRequested)
    assertTrue(promoted.removeQueued(0).nextRequested)
    assertEquals(6, state.insertNext(Track(99)).queue.size)
    assertSame(state, state.insertNext(queue[2]))
  }

  @Test fun pcmTapPreservesSourceAndSeparatesStereo() {
    val sample = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
    repeat(1024) { i ->
      sample.putShort((16000 * sin(2 * PI * 10 * i / 1024)).toInt().toShort())
      sample.putShort((8000 * sin(2 * PI * 128 * i / 1024)).toInt().toShort())
    }
    sample.flip()
    var frame: SpectrumFrame? = null
    PcmSpectrum(48000, 2).read(sample) { frame = it }
    assertEquals(0, sample.position())
    val f = requireNotNull(frame)
    assertEquals(16000f / 32768, f.peak, 0.001f)
    assertEquals(0.273f, f.rms, 0.002f)
    assertEquals(12, f.left.indices.maxBy { f.left[it] })
    assertEquals(25, f.right.indices.maxBy { f.right[it] })
  }

  @Test fun silentMonoAndSplitBuffers() {
    val analyzer = PcmSpectrum(44100, 1)
    analyzer.read(ByteBuffer.allocate(500)) { fail("partial frame") }
    var count = 0
    analyzer.read(ByteBuffer.allocate(1548)) {
      count++
      assertTrue(it.left.all { v -> v == 0f })
      assertArrayEquals(it.left, it.right, 0f)
      assertEquals(0f, it.rms, 0f)
    }
    assertEquals(1, count)
  }

  @Test fun timedSweepHoldsDuringGaps() {
    val line = LyricLine(100, 1000, "风light", words = listOf(
      LyricWord("风", 100, 300), LyricWord("light", 500, 1000)))
    assertEquals(0f, sungOffset(line, 50), 0f)
    assertEquals(0.5f, sungOffset(line, 200), 0f)
    assertEquals(1f, sungOffset(line, 400), 0f)
    assertEquals(3.5f, sungOffset(line, 750), 0f)
    assertEquals(6f, sungOffset(line, 1200), 0f)
  }

  @Test fun weekStartsOnSunday() {
    val sunday = LocalDate.of(2026, 12, 13)
    assertEquals(sunday, weekStart(sunday))
    assertEquals(sunday, weekStart(sunday.plusDays(6)))
    assertEquals(sunday.plusDays(7), weekStart(sunday.plusDays(7)))
  }

  @Test fun notificationPlayModeCyclesOrderRepeatAllShuffle() {
    assertEquals(PlayMode.REPEAT_ALL, PlayMode.ORDER.nextNotificationMode())
    assertEquals(PlayMode.SHUFFLE, PlayMode.REPEAT_ALL.nextNotificationMode())
    assertEquals(PlayMode.ORDER, PlayMode.SHUFFLE.nextNotificationMode())
    assertEquals(PlayMode.SHUFFLE, PlayMode.REPEAT_ONE.nextNotificationMode())
  }

  @Test fun sleepTimerChoicesAndFormattingMatchCloudy() {
    assertEquals(
      listOf("不定时", "15 分钟后", "30 分钟后", "45 分钟后", "60 分钟后", "90 分钟后", "播完当前歌曲"),
      SleepTimerChoices.map { it.label },
    )
    assertEquals("不定时", formatSleepTimerStatus(SLEEP_TIMER_OFF, 0L, 1000L))
    assertEquals("播完当前歌曲", formatSleepTimerStatus(SLEEP_TIMER_AFTER_SONG, 0L, 1000L))
    assertEquals("剩余 15 分钟", formatSleepTimerStatus(15, 1_000L + 15 * 60_000L, 1_000L))
    assertEquals("剩余 45 秒", formatSleepTimerStatus(15, 1_000L + 45_000L, 1_000L))
  }
}
