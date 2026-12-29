package com.cloudy.player.player

import com.cloudy.player.data.netease.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class PlaybackReportsTest {
  private var tick = 0L
  private val events = mutableListOf<PlayReport>()
  private val timer = ListenClock({ tick }, { 1700000000000L + tick }, events::add)
  private val song = ReportSong.from(Track(17, durationMs = 230000, fee = 8), "lossless", "playlist:33")!!
  private fun PlayReport.fields() = Json.parseToJsonElement(body().decodeToString().substringAfterLast('\u0001')).jsonObject

  @Test fun disabledByDefaultAndIgnoresLocalFiles() {
    assertNull(AppPreferences().scrobbleUserId)
    assertNull(ReportSong.from(Track(1, localUri = "content://audio/1"), null, null))
    assertNull(ReportSong.from(Track(-1), null, null))
    timer.playing(null)
    timer.finish(false)
    assertTrue(events.isEmpty())
  }

  @Test fun excludesPausedAndBufferingTimeAndIgnoresRepeatedStarts() {
    timer.playing(song)
    tick = 5200
    timer.playing(song)
    timer.pause()
    tick = 40000
    timer.pause()
    timer.playing(song.copy(quality = "standard"))
    tick = 43100
    timer.finish(false)
    timer.finish(false)
    assertEquals(2, events.size)
    assertEquals(8, events.last().seconds)
    assertEquals("ui", events.last().fields()["end"]?.jsonPrimitive?.content)
    assertEquals(JsonPrimitive(8), events.last().fields()["realtime"])
    assertEquals(song, events.last().song)
  }

  @Test fun repeatAndSkipHaveMatchedPairs() {
    timer.playing(song)
    tick = 230000
    timer.finish(true)
    timer.playing(song)
    tick += 3100
    timer.playing(song.copy(id = 22))
    timer.pause()
    timer.finish(false)
    assertEquals(listOf(17L,17L,17L,17L,22L,22L), events.map { it.song.id })
    assertEquals(listOf(null,230,null,3,null,0), events.map { it.seconds })
    assertEquals(JsonPrimitive("playend"), events[1].fields()["end"])
    assertEquals(JsonPrimitive("ui"), events[3].fields()["end"])
  }

  @Test fun pluginRecordCarriesTheActualPlaylistAndStream() {
    timer.playing(song)
    val event = events.single()
    val fields = event.fields()
    assertTrue(event.body().decodeToString().startsWith("1700000000\u0001_plv\u0001"))
    assertEquals(JsonPrimitive("17"), fields["id"])
    assertEquals(JsonPrimitive("33"), fields["sourceId"])
    assertEquals(JsonPrimitive("list"), fields["sourcetype"])
    assertEquals(JsonPrimitive("lossless"), fields["bitrate_level"])
    assertEquals(JsonPrimitive(230), fields["resource_time"])
    assertEquals(JsonPrimitive(8), fields["fee"])
    assertFalse("time" in fields)
    assertEquals(fields.keys.sorted(), fields.keys.toList())
    val track = ReportSong.from(Track(20), "higher", "deck:STYLE:14,15")!!
    val end = PlayReport(track, 12000, 21)
    assertTrue(end.body().decodeToString().startsWith("12\u0001_pld\u0001"))
    assertEquals(JsonPrimitive("20"), end.fields()["sourceId"])
    assertEquals(JsonPrimitive("track"), end.fields()["sourcetype"])
    assertEquals(JsonPrimitive(192), end.fields()["bitrate"])
  }
}
