package com.cloudy.player.player

import android.os.SystemClock.elapsedRealtime
import com.cloudy.player.CloudyApplication
import com.cloudy.player.data.netease.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.*

internal data class TogetherState(
  val me: UserProfile? = null, val peer: UserProfile? = null,
  val contacts: List<UserProfile> = emptyList(), val room: String = "",
  val invited: Set<Long> = emptySet(),
  val busy: Boolean = false, val synced: Boolean = false,
  val minutes: Long = 0, val songs: Int = 0, val size: Int = 0,
  val notice: String = "", val issue: String = "",
) {
  val active get() = room.isNotEmpty()
  val label get() = peer?.nickname ?: if (active) "等待好友" else ""
}

internal fun Track.canShareRoom() = !isLocal && platform == MusicPlatform.NETEASE && id > 0

internal class Together(private val app: CloudyApplication) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private val player get() = app.playerController
  private val api get() = app.neteaseApi
  private val ui = MutableStateFlow(TogetherState())
  val state = ui.asStateFlow()
  private var loop: Job? = null
  private var action: Job? = null
  private var session: Session? = null

  init {
    scope.launch {
      combine(app.sessionStore.profile, app.sessionStore.cookies, app.multiAccountStore.config) { profile, cookies, config ->
        profile?.takeIf { cookies.hasSession && config.isEnabled(MusicPlatform.NETEASE) }
      }.collect { me ->
        if (me?.userId != ui.value.me?.userId) {
          action?.cancel()
          loop?.cancel()
          session = null
          ui.value = TogetherState(me)
        }
      }
    }
  }

  private suspend fun request(path: String, build: JsonObjectBuilder.() -> Unit = {}): JsonObject =
    api.togetherRequest(path, buildJsonObject(build)).roomData()

  private fun runAction(block: suspend (Long) -> Unit) {
    if (ui.value.busy) return
    val me = ui.value.me?.userId ?: return
    action = scope.launch {
      ui.update { it.copy(busy = true, notice = "") }
      try {
        block(me)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        if (e is RoomFailure && e.ended) reset()
        ui.update { it.copy(notice = (e as? RoomFailure)?.message ?: "请求失败，请检查网络后重试") }
      } finally {
        ui.update { it.copy(busy = false) }
      }
    }
  }

  private fun reset() {
    loop?.cancel()
    session = null
    ui.value = TogetherState(ui.value.me, contacts = ui.value.contacts)
  }

  fun open() = runAction { me ->
    if (session == null) {
      val info = request("status/get").obj("roomInfo")
      if (info.str("roomId").isNotBlank()) attach(info, me, false)
    }
    if (ui.value.peer == null) {
      val reply = api.togetherRequest("contacts", buildJsonObject {})
      reply.roomData()
      val contacts = reply.rows("msgs").mapNotNull { row ->
        listOfNotNull(row.obj("fromUser").person(), row.obj("toUser").person()).firstOrNull { it.userId != me }
      }.distinctBy { it.userId }
      ui.update { it.copy(contacts = contacts) }
    }
  }

  fun invite(friend: UserProfile?, copy: (String) -> Unit) = runAction { me ->
    val track = player.state.value.currentTrack?.takeIf { it.canShareRoom() } ?: throw RoomFailure("请先选择网易云歌曲")
    if (session == null) {
      val existing = request("status/get").obj("roomInfo")
      if (existing.str("roomId").isNotBlank()) {
        attach(existing, me, false)
        return@runAction
      }
      val info = request("room/create") { put("refer", "songplay_more") }.obj("roomInfo")
      attach(info, me, true)
    }
    val id = ui.value.room
    if (ui.value.peer != null) return@runAction
    if (friend == null) {
      copy(Invitation(id, me).link(track.id))
      ui.update { it.copy(notice = "邀请链接已复制") }
    } else {
      val data = request("invite/message/send") {
        put("roomId", id); put("acceptorId", friend.userId.toString())
      }
      if (data.str("result") != "true") throw RoomFailure("邀请未发送，请重试")
      ui.update { it.copy(notice = "已邀请 " + friend.nickname, invited = it.invited + friend.userId) }
    }
  }

  fun join(text: String) = runAction { me ->
    if (session != null) return@runAction
    val link = Invitation.parse(text) ?: throw RoomFailure("请粘贴有效的网易云双人邀请链接")
    if (link.inviter == me) throw RoomFailure("不能加入自己的邀请")
    val existing = request("status/get").obj("roomInfo")
    if (existing.str("roomId").isNotBlank()) {
      attach(existing, me, false)
      if (ui.value.room != link.room) throw RoomFailure("请先退出当前房间")
      return@runAction
    }
    val info = request("play/invitation/accept") {
      put("refer", "inbox_invite"); put("roomId", link.room); put("inviterId", link.inviter.toString())
    }.obj("roomInfo")
    // Some clients receive a successful accept without the roomId echoed back.
    val accepted = if (info.str("roomId").isBlank()) JsonObject(info + ("roomId" to JsonPrimitive(link.room))) else info
    attach(accepted, me, false)
  }

  fun leave() = runAction {
    val room = ui.value.room
    request("end/v2") { put("roomId", room) }
    reset()
  }

  private suspend fun attach(info: JsonObject, me: Long, create: Boolean) {
    val id = info.str("roomId").ifBlank { throw RoomFailure("未获取到房间信息") }
    val current = Session(id, me, create)
    session = current
    ui.update { it.copy(room = id) }
    current.members(info)
    try {
      if (create) current.tick()
    } finally {
      if (session === current) loop = scope.launch { current.poll() }
    }
  }

  // One serial loop owns all versions and cursors. Closing a popup does not close the room.
  private inner class Session(val id: String, val me: Long, var ready: Boolean) {
    var last: Cursor? = null
    var shared: RoomList? = null
    var versions = emptyMap<Long, Long>()
    var clientSeq = 0L
    var newest = 0L
    var nextBeat = 0L
    var nextStatus = 0L
    var nextPoll = 0L
    var serverOffset = 0L
    var connectedAt = 0L
    val heard = mutableSetOf<Long>()

    fun members(info: JsonObject) {
      val peer = info.rows("roomUsers").mapNotNull { it.person() }.firstOrNull { it.userId != me }
      if (peer != null && connectedAt == 0L) connectedAt = elapsedRealtime()
      ui.update { it.copy(peer = peer) }
    }

    suspend fun poll() {
      var retry = 500L
      while (currentCoroutineContext().isActive) {
        try {
          tick()
          retry = 500L
          delay(350)
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          if (e is RoomFailure && e.ended) {
            reset()
            ui.update { it.copy(notice = e.message.orEmpty()) }
            return
          }
          ui.update { it.copy(synced = false, issue = (e as? RoomFailure)?.message ?: "连接中断，正在重试") }
          delay(retry)
          retry = (retry * 2).coerceAtMost(10000)
        }
      }
    }

    suspend fun tick() {
      val state = player.state.value
      val track = state.currentTrack?.takeIf { it.canShareRoom() }
      val now = elapsedRealtime()
      if (now >= nextStatus && (!ready || last != null || track == null)) {
        val info = request("status/get").obj("roomInfo")
        if (info.str("roomId") != id) throw RoomFailure("一起听已结束", true)
        members(info)
        nextStatus = now + if (ui.value.peer == null) 3000 else 9000
      }
      if (track == null && ready) {
        ui.update { it.copy(synced = false, issue = "请切回网易云歌曲继续同步") }
        return
      }
      val local = Cursor(track?.id ?: 0L, state.isPlaying, player.positionMs.value, now)
      if (now >= nextBeat && track != null) {
        val beat = request("heartbeat") {
          put("roomId", id); put("songId", local.song.toString()); put("playStatus", local.status)
          put("progress", local.ms.toString())
        }
        if (beat.num("time") > 0) serverOffset = beat.num("time") - elapsedRealtime()
        nextBeat = now + ((beat.str("timeSpan").toDoubleOrNull() ?: 10.0) * 1000).toLong().coerceIn(3000, 30000)
      }
      if (state.isBuffering || state.currentTrack != player.state.value.currentTrack) {
        ui.update { it.copy(synced = false) }
        return
      }
      if (ready && state.errorMessage == null) {
        val kind = local.command(last)
        if (kind != null || state.queue !== previousQueue || state.playMode != previousMode) {
          val list = RoomList(state.queue.filter { it.canShareRoom() }.map { it.id }, when (state.playMode) {
            PlayMode.SHUFFLE -> "RANDOM"
            PlayMode.REPEAT_ONE -> "SINGLE_LOOP"
            else -> "ORDER_LOOP"
          })
          if (list != shared) {
            val updated = versions + (me to ((versions[me] ?: 0L) + 1L))
            request("sync/list/command/report") {
              put("roomId", id); put("playlistParam", list.replacement(updated).toString())
            }
            versions = updated
            shared = list
          }
          previousQueue = state.queue
          previousMode = state.playMode
        }
        if (kind != null) {
          val command = buildJsonObject {
            put("commandType", kind); put("progress", local.ms); put("playStatus", local.status)
            put("formerSongId", (last?.song ?: -1L).toString()); put("targetSongId", local.song.toString())
            put("clientSeq", ++clientSeq)
          }
          request("play/command/report") { put("roomId", id); put("commandInfo", command.toString()) }
          nextPoll = elapsedRealtime() + 850
        }
        last = local
      } else if (ready && last == null) {
        throw RoomFailure("当前歌曲不可用，请切换歌曲")
      }
      if (now >= nextPoll) {
        val snapshot = request("sync/playlist/get") { put("roomId", id) }
        follow(snapshot, state)
        nextPoll = elapsedRealtime() + 1500
      }
      if (ui.value.peer != null && local.playing && local.song == last?.song) heard.add(local.song)
      val error = player.state.value.errorMessage
      ui.update { it.copy(synced = ready && it.peer != null && !player.state.value.isBuffering && error == null,
        issue = error.orEmpty(),
        minutes = if (connectedAt > 0) (now - connectedAt).coerceAtLeast(0) / 60000 else 0,
        songs = heard.size, size = shared?.songs?.size ?: 0) }
    }

    var previousQueue: List<Track>? = null
    var previousMode: PlayMode? = null

    suspend fun follow(snapshot: JsonObject, state: PlaybackUiState) {
      val list = snapshot.obj("playlist")
      val incoming = list.rows("version").associate { it.num("userId") to it.num("version") }
      val cmd = snapshot.obj("playCommand")
      val seq = cmd.num("serverSeq")
      val own = cmd.num("userId") == me
      if (own) clientSeq = maxOf(clientSeq, cmd.num("clientSeq"))
      val change = !ready || (!own && seq > newest)
      val ids = list.songIds()
      val fresh = ids.isNotEmpty() && (incoming.any { (uid, version) -> uid != me && version > (versions[uid] ?: 0L) } ||
        (incoming.isEmpty() && ids != shared?.songs))
      if (!change && !fresh) {
        newest = maxOf(seq, newest)
        return
      }
      val target = if (change) cmd.num("targetSongId") else last?.song ?: 0L
      if (target <= 0) return
      val order = ids.ifEmpty { shared?.songs.orEmpty() }.let { if (target in it) it else it + target }
      val known = state.queue.filter { it.canShareRoom() }.associateBy { it.id }.toMutableMap()
      val missing = order.filterNot { it in known }
      if (missing.isNotEmpty()) known.putAll(api.getSongDetails(missing).associateBy { it.id })
      if (target !in known) throw RoomFailure("该歌曲暂不可用")
      val latest = player.state.value
      if (latest.currentTrack != state.currentTrack || latest.isBuffering || latest.queue !== state.queue ||
        latest.isPlaying != state.isPlaying) return
      val now = elapsedRealtime()
      val cursor = if (change) Cursor.remote(cmd, now, if (serverOffset == 0L) System.currentTimeMillis() else now + serverOffset)
        else Cursor(target, latest.isPlaying, player.positionMs.value, now)
      val wireMode = list.str("playMode").ifBlank { shared?.mode ?: "ORDER_LOOP" }
      val mode = when (wireMode) {
        "RANDOM" -> PlayMode.SHUFFLE
        "SINGLE_LOOP" -> PlayMode.REPEAT_ONE
        else -> PlayMode.REPEAT_ALL
      }
      val queue = order.mapNotNull { known[it] }
      player.followTogether(queue, target, cursor.ms, cursor.playing, mode)
      previousQueue = queue
      previousMode = mode
      shared = RoomList(queue.map { it.id }, wireMode)
      versions = versions + incoming
      newest = maxOf(seq, newest)
      last = cursor
      ready = true
    }
  }
}
