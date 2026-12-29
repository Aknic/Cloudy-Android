package com.cloudy.player.player

import com.cloudy.player.data.netease.UserProfile
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

// NetEase two-person protocol, following nya-owo/cloudy internal/netease/listen_together.go.
private const val SHARE = "https://st.music.163.com/listen-together/share/"
internal data class Invitation(val room: String, val inviter: Long) {
  fun link(song: Long) = SHARE + "?roomId=" + room + "&inviterId=" + inviter + "&songId=" + song

  companion object {
    fun parse(text: String): Invitation? {
      val uri = Regex("""https://[^\s]+""").find(text)?.value?.toHttpUrlOrNull() ?: return null
      if (uri.host != "st.music.163.com" || uri.encodedPath.trimEnd('/') != "/listen-together/share") return null
      val room = uri.queryParameter("roomId")?.takeIf { it.matches(Regex("[a-zA-Z0-9_-]{1,128}")) } ?: return null
      val uid = uri.queryParameter("inviterId")?.toLongOrNull()?.takeIf { it > 0 } ?: return null
      return Invitation(room, uid)
    }
  }
}

internal fun JsonObject.str(k: String) = (get(k) as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonObject.num(k: String) = str(k).toLongOrNull() ?: 0L
internal fun JsonObject.obj(k: String) = get(k) as? JsonObject ?: JsonObject(emptyMap())
internal fun JsonObject.rows(k: String) = (get(k) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
internal fun JsonObject.person() = num("userId").takeIf { it > 0 }?.let {
  UserProfile(it, str("nickname").ifBlank { "好友" }, str("avatarUrl"))
}
internal fun JsonObject.songIds(): List<Long> {
  val display = get("displayList")
  val list = if (display is JsonObject) display["result"] else display
  return (list as? JsonArray).orEmpty().mapNotNull {
    when (it) {
      is JsonObject -> it.num("songId").takeIf { id -> id > 0 } ?: it.num("id")
      is JsonPrimitive -> it.longOrNull
      else -> null
    }
  }.filter { it > 0 }
}

internal class RoomFailure(message: String, val ended: Boolean = false) : Exception(message)

internal fun JsonObject.roomData(): JsonObject {
  val data = obj("data")
  val code = num("code")
  if (code != 200L || data.str("success") == "false") {
    throw RoomFailure(when (code) {
      301L -> "请重新登录网易云音乐"
      488L -> "一起听已结束"
      else -> data.str("failedMessage").ifBlank { str("message") }.ifBlank { str("msg") }
        .ifBlank { "网易云暂时无法完成请求（" + code + "）" }
    }, code == 301L || code == 488L)
  }
  return data
}

internal data class RoomList(val songs: List<Long>, val mode: String) {
  fun replacement(versions: Map<Long, Long>) = buildJsonObject {
    put("commandType", "REPLACE")
    put("anchorSongId", "")
    put("anchorPosition", -1)
    put("playMode", mode)
    put("displayList", JsonArray(songs.map { JsonPrimitive(it.toString()) }))
    val random = if (mode == "RANDOM") songs.shuffled() else songs
    put("randomList", JsonArray(random.map { JsonPrimitive(it.toString()) }))
    put("version", buildJsonArray {
      versions.forEach { (uid, v) -> addJsonObject { put("userId", uid); put("version", v) } }
    })
  }
}

internal data class Cursor(val song: Long, val playing: Boolean, val ms: Long, val at: Long) {
  val status get() = if (playing) "PLAY" else "PAUSE"
  fun command(previous: Cursor?): String? = when {
    previous?.song != song -> "GOTO"
    previous.playing != playing -> status
    kotlin.math.abs(ms - previous.ms - (if (playing) at - previous.at else 0L)) > 1250L -> "PROGRESS"
    else -> null
  }

  companion object {
    fun remote(cmd: JsonObject, now: Long, serverNow: Long): Cursor {
      val playing = cmd.str("playStatus") == "PLAY"
      val elapsed = serverNow - cmd.num("serverSeq")
      val advance = if (playing && elapsed in 1L until 600000L) elapsed else 0L
      return Cursor(cmd.num("targetSongId"), playing, cmd.num("progress").coerceAtLeast(0) + advance, now)
    }
  }
}
