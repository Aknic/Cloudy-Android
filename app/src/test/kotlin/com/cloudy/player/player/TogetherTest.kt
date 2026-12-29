package com.cloudy.player.player

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class TogetherTest {
  @Test fun inviteRoundTrip() {
    val invite = Invitation("ab-12", 42)
    val link = invite.link(7)
    assertEquals(invite, Invitation.parse("快来一起听 " + link + " （来自网易云音乐）"))
    assertNull(Invitation.parse(link.replace("share/", "multishare/")))
    assertNull(Invitation.parse(link.replace("163.com", "163.com.example.org")))
    assertNull(Invitation.parse(link.replace("ab-12", "bad%20id")))
  }

  @Test fun playlistShapesAndVersions() {
    val data = Json.parseToJsonElement("""{"displayList":{"result":["42",{"songId":"24"},{"id":6},0]}}""").jsonObject
    assertEquals(listOf(42L,24L,6L), data.songIds())
    val report = RoomList(data.songIds(), "ORDER_LOOP").replacement(mapOf(2L to 7L, 3L to 8L))
    assertEquals(data.songIds(), report.songIds())
    assertEquals(8L, report.rows("version").last().num("version"))
    assertEquals(report["displayList"], report["randomList"])
  }

  @Test fun noEchoOnNormalProgress() {
    val start = Cursor(12,true,1200,100)
    assertNull(Cursor(12,true,1690,600).command(start))
    assertEquals("GOTO", start.copy(song=13).command(start))
    assertEquals("PROGRESS", start.copy(ms=9000).command(start))
    assertEquals("PAUSE", start.copy(playing=false).command(start))
    assertEquals("PLAY", start.command(start.copy(playing=false)))
  }

  @Test fun serverClockCompensation() {
    val cmd = Json.parseToJsonElement("""{"playStatus":"PLAY","targetSongId":"9","progress":2100,"serverSeq":5000}""").jsonObject
    assertEquals(2500L, Cursor.remote(cmd, 100, 5400).ms)
    assertEquals(2100L, Cursor.remote(cmd, 100, 1000000).ms)
    assertEquals(2100L, Cursor.remote(JsonObject(cmd + ("playStatus" to JsonPrimitive("PAUSE"))), 100, 5400).ms)
  }

  @Test(expected = RoomFailure::class) fun rejectedRoomIsNotSuccess() {
    Json.parseToJsonElement("""{"code":200,"data":{"success":false}}""").jsonObject.roomData()
  }
}
