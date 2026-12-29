// SPDX-FileCopyrightText: 2026 Cloudy contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// Event fields and ordering adapted from nya-owo/cloudy-netease src/ncbl.ts.
package com.cloudy.player.data.netease

import kotlinx.serialization.json.*

internal data class ReportSong(
  val id: Long, val durationMs: Long, val quality: String, val fee: Int, val playlistId: Long?,
) {
  companion object {
    fun from(track: Track, level: String?, source: String?): ReportSong? {
      if (track.isLocal || track.id <= 0) return null
      val playlist = source?.takeIf { it.startsWith("playlist:") }
        ?.substringAfter(':')?.toLongOrNull()?.takeIf { it > 0 }
      return ReportSong(track.id, track.durationMs, level?.takeIf { it.isNotBlank() } ?: "exhigh", track.fee, playlist)
    }
  }
}

internal data class PlayReport(
  val song: ReportSong, val timestamp: Long, val seconds: Int? = null, val ended: Boolean = false,
) {
  fun body(): ByteArray {
    val start = seconds == null
    val action = if (start) "_plv" else "_pld"
    val id = song.id.toString()
    val source = song.playlistId?.toString() ?: id
    val ref = "[F:63][$timestamp#${if (start) 933 else 616}#3.1.17#204416#c9156c3][e][2]"
    val refs = if (start) listOf(18, 12, 0, 5, 0) else listOf(87, 81, 75, 69, 63)
    val path = if (start) "[23][cell_pc_songlist_song:2|page_pc_songlist_songflow|page_mine_like_music]["
      else "[92][btn_pc_cover_play|cell_pc_songlist_song:6|page_pc_songlist_songflow|page_mine_like_music][:::|"
    val data = buildJsonObject {
      put("mode", "circulation")
      put("download", 0)
      put("alg", "")
      put("status", "front")
      put("id", id)
      put("bitrate", when (song.quality) {
        "standard" -> 128
        "higher" -> 192
        "exhigh" -> 320
        else -> 999
      })
      put("type", "song")
      put("is_listentogether", 0)
      put("source", "list")
      put("is_heart", 0)
      put("resource_ratio", "")
      put("resource_time", song.durationMs.coerceAtLeast(0) / 1000)
      put("musiceffect_id", if (start) "" else "1001")
      put("app_mode", if (start) 2 else 1)
      put("bitrate_level", song.quality)
      put("_addrefer", "$ref$path$id:song:x:x|:::|$source:list::]")
      putJsonArray("_multirefers") {
        refs.forEachIndexed { index, i ->
          add(if (start && index == 2) "$ref[8][cell_pc_main_tab_entrance:6|page_pc_main_tab][我喜欢的音乐:spm::|:::]"
            else "[F:26][s][$i][_ai]")
        }
      }
      put("vipType", "")
      put("fee", song.fee)
      put("file", 4)
      put("rightSource", 0)
      put("sourceId", source)
      put("sourcetype", if (song.playlistId != null) "list" else "track")
      put("libra_abt", "")
      put("channel", "netease")
      put("curStartChannel", "")
      if (seconds != null) {
        put("time", seconds.coerceAtLeast(0))
        put("realtime", seconds.coerceAtLeast(0))
        put("end", if (ended) "playend" else "ui")
        put("lyriceffect", "default")
        put("displayMode", "classic")
      }
    }
    return "${timestamp / 1000}\u0001$action\u0001${JsonObject(data.toSortedMap())}\n".toByteArray()
  }
}
