package com.cloudy.player.player

import android.os.SystemClock
import com.cloudy.player.data.multi.MultiAccountStore
import com.cloudy.player.data.netease.*
import com.cloudy.player.data.qq.QqMusicApi
import com.cloudy.player.data.qq.QqPlayReportUpload
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import java.util.concurrent.ConcurrentHashMap

// The playback clock runs only while Media3 reports isPlaying. Positions can
// jump on seek or stream replacement, so never derive listening time from them.
internal class ListenClock(
  private val elapsed: () -> Long,
  private val now: () -> Long,
  private val emit: (PlayReport) -> Unit,
) {
  private var song: ReportSong? = null
  private var since: Long? = null
  private var played = 0L

  fun playing(next: ReportSong?) {
    if (song?.id != next?.id) finish(false)
    if (next == null || since != null) return
    if (song == null) {
      song = next
      emit(PlayReport(next, now()))
    }
    since = elapsed()
  }

  fun pause() {
    val start = since ?: return
    played += (elapsed() - start).coerceAtLeast(0)
    since = null
  }

  fun finish(ended: Boolean) {
    val current = song ?: return
    pause()
    emit(PlayReport(current, now(), (played / 1000).toInt(), ended))
    song = null
    played = 0L
  }
}

// Each signed-in, opted-in session owns one ordered stream. Discard pending
// events on logout or opt-out, even if the same account signs back in later.
internal class PlaybackReports(
  private val store: SessionStore,
  scope: CoroutineScope,
  private val multiAccountStore: MultiAccountStore? = null,
  private val qqApi: QqMusicApi? = null,
) {
  private val uploader by lazy { PlayLogUpload() }
  private val qqUploader by lazy { QqPlayReportUpload() }
  private val qqTrackById = ConcurrentHashMap<Long, Track>()
  private val qqNumericIdCache = ConcurrentHashMap<Long, Long>()
  private val state = MutableStateFlow("")
  val status = state.asStateFlow()
  private val qqState = MutableStateFlow("")
  val qqStatus = qqState.asStateFlow()
  private var clock: ListenClock? = null
  private var qqClock: ListenClock? = null
  private var qqStartedAtSec = 0L

  init {
    scope.launch {
      combine(store.preferences, store.profile, store.cookies) { prefs, profile, cookies ->
        val uid = profile?.userId
        if (uid != null && uid > 0 && prefs.scrobbleUserId == uid && cookies.hasSession)
          uid to cookies.musicU else null
      }.distinctUntilChanged().collectLatest { account ->
        state.value = ""
        if (account == null) return@collectLatest
        val (uid, token) = account
        val job = currentCoroutineContext().job
        fun active() = job.isActive && store.preferences.value.scrobbleUserId == uid &&
          store.profile.value?.userId == uid && store.cookies.value.musicU == token
        val queue = Channel<PlayReport>(64)
        val timer = ListenClock(SystemClock::elapsedRealtime, System::currentTimeMillis) {
          if (active() && !queue.trySend(it).isSuccess) state.value = "上报队列已满，已跳过本次记录"
        }
        clock = timer
        try {
          for (report in queue) {
            if (!active()) break
            val cookies = store.cookies.value
            if (cookies.musicU != token) break
            val result = withContext(Dispatchers.IO) {
              try {
                uploader.send(report, cookies, store.deviceId, ::active)
              } catch (cancelled: CancellationException) {
                throw cancelled
              } catch (_: Exception) {
                UploadResult.ERROR
              }
            }
            if (!active()) break
            state.value = when (result) {
              UploadResult.ACCEPTED -> if (report.seconds == null) "开始播放记录已接收"
                else "结束记录已接收 · 实听 ${report.seconds} 秒"
              UploadResult.NETWORK -> "网络异常，未确认接收"
              UploadResult.REFUSED -> "网易云未确认接收，请检查登录状态"
              UploadResult.ERROR -> "本次上报失败"
              UploadResult.CANCELLED -> ""
            }
          }
        } finally {
          queue.cancel()
          clock = null
        }
      }
    }

    if (multiAccountStore != null) {
      scope.launch {
        combine(
          store.preferences,
          multiAccountStore.qqAccount,
          multiAccountStore.config,
        ) { prefs, acct, cfg ->
          if (prefs.qqScrobbleEnabled && cfg.isEnabled(MusicPlatform.QQ) && acct != null && acct.isLoggedIn) {
            acct.accountId to acct.cookie
          } else null
        }.distinctUntilChanged().collectLatest { account ->
          qqState.value = ""
          if (account == null) return@collectLatest
          val (accountId, cookie) = account
          val job = currentCoroutineContext().job
          fun active(): Boolean {
            val cur = multiAccountStore.qqAccount.value
            return job.isActive &&
              store.preferences.value.qqScrobbleEnabled &&
              multiAccountStore.config.value.isEnabled(MusicPlatform.QQ) &&
              cur?.accountId == accountId &&
              cur.cookie == cookie
          }
          val queue = Channel<PlayReport>(64)
          val timer = ListenClock(SystemClock::elapsedRealtime, System::currentTimeMillis) { report ->
            if (report.seconds == null) {
              qqStartedAtSec = report.timestamp / 1000L
            }
            if (active() && !queue.trySend(report).isSuccess) {
              qqState.value = "QQ 上报队列已满，已跳过本次记录"
            }
          }
          qqClock = timer
          try {
            var currentStartSec = 0L
            for (report in queue) {
              if (!active()) break
              val track = qqTrackById[report.song.id] ?: continue
              val resolvedSongId = qqNumericIdCache[report.song.id]
                ?: track.qqSongId.takeIf { it > 0L }
                ?: runCatching { qqApi?.songNumericId(track) }.getOrNull()?.takeIf { it > 0L }
                ?: 0L
              if (resolvedSongId <= 0L) {
                qqState.value = "当前 QQ 歌曲缺少数字 ID，已跳过上报"
                continue
              }
              qqNumericIdCache[report.song.id] = resolvedSongId
              val songMid = track.effectiveSourceId.substringBefore('|')
              val result = withContext(Dispatchers.IO) {
                try {
                  if (report.seconds == null) {
                    currentStartSec = (report.timestamp / 1000L).coerceAtLeast(1L)
                    qqUploader.sendStart(
                      songId = resolvedSongId,
                      cookie = cookie,
                      fallbackAccountId = accountId,
                      operTimeSec = currentStartSec,
                      active = ::active,
                    )
                  } else {
                    val startSec = if (currentStartSec > 0L) currentStartSec else qqStartedAtSec.coerceAtLeast(report.timestamp / 1000L - report.seconds)
                    qqUploader.sendEnd(
                      songId = resolvedSongId,
                      songMid = songMid,
                      playSeconds = report.seconds,
                      startTimeSec = startSec,
                      cookie = cookie,
                      fallbackAccountId = accountId,
                      active = ::active,
                    )
                  }
                } catch (cancelled: CancellationException) {
                  throw cancelled
                } catch (_: Exception) {
                  UploadResult.ERROR
                }
              }
              if (!active()) break
              qqState.value = when (result) {
                UploadResult.ACCEPTED -> if (report.seconds == null) "开始播放计数已上报"
                  else "时长信标已上报 · 实听 ${report.seconds} 秒"
                UploadResult.NETWORK -> "网络异常，QQ 上报未确认"
                UploadResult.REFUSED -> "QQ 音乐未确认接收，请稍后重试"
                UploadResult.ERROR -> "本次 QQ 上报失败"
                UploadResult.CANCELLED -> ""
              }
            }
          } finally {
            queue.cancel()
            qqClock = null
          }
        }
      }
    }
  }

  fun playing(playback: PlaybackUiState, mediaId: String?) {
    val track = playback.currentTrack ?: return
    if (track.id.toString() != mediaId) return
    when (track.platform) {
      MusicPlatform.NETEASE -> {
        qqClock?.finish(false)
        clock?.playing(ReportSong.from(track, playback.streamLevel, playback.queueSource))
      }
      MusicPlatform.QQ -> {
        clock?.finish(false)
        val timer = qqClock ?: return
        qqTrackById[track.id] = track
        if (qqTrackById.size > 64) qqTrackById.keys.take(32).forEach { if (it != track.id) qqTrackById.remove(it) }
        val song = ReportSong(
          id = track.id,
          durationMs = track.durationMs,
          quality = playback.streamLevel?.takeIf { it.isNotBlank() } ?: "exhigh",
          fee = track.fee,
          playlistId = null,
        )
        timer.playing(song)
      }
      else -> {
        clock?.finish(false)
        qqClock?.finish(false)
      }
    }
  }

  fun pause() {
    clock?.pause()
    qqClock?.pause()
  }

  fun finish(ended: Boolean = false) {
    clock?.finish(ended)
    qqClock?.finish(ended)
  }
}
