package com.cloudy.player.player

import android.os.SystemClock
import com.cloudy.player.data.netease.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*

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
internal class PlaybackReports(private val store: SessionStore, scope: CoroutineScope) {
  private val uploader by lazy { PlayLogUpload() }
  private val state = MutableStateFlow("")
  val status = state.asStateFlow()
  private var clock: ListenClock? = null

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
  }

  fun playing(playback: PlaybackUiState, mediaId: String?) {
    val timer = clock ?: return
    val track = playback.currentTrack ?: return
    if (track.platform != MusicPlatform.NETEASE || track.id.toString() != mediaId) return
    timer.playing(ReportSong.from(track, playback.streamLevel, playback.queueSource))
  }
  fun pause() { clock?.pause() }
  fun finish(ended: Boolean = false) { clock?.finish(ended) }
}
