package com.cloudy.player.player

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.cloudy.player.data.multi.MultiSourceRepository
import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.data.netease.NeteaseApi
import com.cloudy.player.data.netease.AudioQuality
import com.cloudy.player.data.netease.SearchKind
import com.cloudy.player.data.netease.SessionStore
import com.cloudy.player.data.netease.Track
import com.cloudy.player.lyrics.LyricLine
import com.cloudy.player.lyrics.LyricParser
import com.cloudy.player.ui.visual.CoverPalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.random.Random

enum class PlayMode(val label: String) {
  ORDER("顺序播放"),
  REPEAT_ALL("列表循环"),
  REPEAT_ONE("单曲循环"),
  SHUFFLE("随机播放"),
  ;

  fun next(): PlayMode = entries[(ordinal + 1) % entries.size]

  /** System media notification cycle matching 顺序 -> 列表循环 -> 随机. */
  fun nextNotificationMode(): PlayMode = when (this) {
    ORDER -> REPEAT_ALL
    REPEAT_ALL -> SHUFFLE
    REPEAT_ONE -> SHUFFLE
    SHUFFLE -> ORDER
  }
}

const val SLEEP_TIMER_OFF = 0
const val SLEEP_TIMER_AFTER_SONG = -1

data class SleepTimerChoice(
  val label: String,
  val minutes: Int,
)

// Exact sleep timer presets matching `nya-owo/cloudy/internal/app/keys.go`.
val SleepTimerChoices: List<SleepTimerChoice> = listOf(
  SleepTimerChoice("不定时", SLEEP_TIMER_OFF),
  SleepTimerChoice("15 分钟后", 15),
  SleepTimerChoice("30 分钟后", 30),
  SleepTimerChoice("45 分钟后", 45),
  SleepTimerChoice("60 分钟后", 60),
  SleepTimerChoice("90 分钟后", 90),
  SleepTimerChoice("播完当前歌曲", SLEEP_TIMER_AFTER_SONG),
)

internal fun formatSleepTimerStatus(
  minutes: Int,
  endElapsedMs: Long,
  nowElapsedMs: Long,
): String = when {
  minutes == SLEEP_TIMER_AFTER_SONG -> "播完当前歌曲"
  minutes > 0 && endElapsedMs > 0L -> {
    val remainMs = (endElapsedMs - nowElapsedMs).coerceAtLeast(0L)
    val totalSec = (remainMs + 999L) / 1000L
    if (totalSec <= 0L) "即将暂停"
    else if (totalSec < 60L) "剩余 ${totalSec} 秒"
    else {
      val remMin = (totalSec + 59L) / 60L
      "剩余 $remMin 分钟"
    }
  }
  else -> "不定时"
}

data class PlaybackUiState(
  val queue: List<Track> = emptyList(),
  val currentIndex: Int = -1,
  val queueSource: String? = null,
  val nextRequested: Boolean = false,
  val currentTrack: Track? = null,
  val isCurrentTrackLiked: Boolean = false,
  val likeStateSyncTick: Int = 0,
  val isPlaying: Boolean = false,
  val isBuffering: Boolean = false,
  val streamLevel: String? = null,
  val positionMs: Long = 0L,
  val durationMs: Long = 0L,
  val playMode: PlayMode = PlayMode.REPEAT_ALL,
  val sleepTimerMinutes: Int = SLEEP_TIMER_OFF,
  val sleepTimerEndElapsedMs: Long = 0L,
  val lyrics: List<LyricLine> = emptyList(),
  val lyricsLoading: Boolean = false,
  val coverPalette: List<Color> = emptyList(),
  val errorMessage: String? = null,
)

internal fun PlaybackUiState.removeQueued(index: Int): PlaybackUiState {
  if (index !in queue.indices || index == currentIndex) return this
  return copy(
    nextRequested = nextRequested && index != currentIndex + 1,
    queue = queue.toMutableList().apply { removeAt(index) },
    currentIndex = if (index < currentIndex) currentIndex - 1 else currentIndex,
  )
}

internal fun PlaybackUiState.insertNext(track: Track): PlaybackUiState {
  if (currentIndex !in queue.indices || track == currentTrack) return this
  val existing = queue.indices.firstOrNull { it != currentIndex && queue[it].id == track.id && queue[it].localUri == track.localUri }
  val base = if (existing != null) removeQueued(existing) else this
  return base.copy(nextRequested = true, queue = base.queue.toMutableList().apply { add(base.currentIndex + 1, track) })
}

class PlayerController(
  private val context: Context,
  private val api: NeteaseApi,
  private val sessionStore: SessionStore,
  private val multiSource: MultiSourceRepository? = null,
  multiAccountStore: com.cloudy.player.data.multi.MultiAccountStore? = null,
  qqApi: com.cloudy.player.data.qq.QqMusicApi? = null,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  internal val reports = PlaybackReports(sessionStore, scope, multiAccountStore, qqApi)
  internal val listeningWeek = ListeningWeek(context)
  private var radioJob: kotlinx.coroutines.Job? = null
  private var radioAdvance = false
  private var alternates = emptyList<String>()
  val weekDays = listeningWeek.days
  suspend fun recentPlayedTracks(limit: Int = 80): List<Track> = listeningWeek.recentTracks(limit)
  private val imageLoader get() = context.imageLoader

  private val _state = MutableStateFlow(PlaybackUiState())
  val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

  // High-frequency playback clock (50ms) kept separate from PlaybackUiState so
  // root screens (Home, Playlist, Settings, Wiki) never recompose at 20 Hz while playing.
  private val _positionMs = MutableStateFlow(0L)
  val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

  private var controller: MediaController? = null
  private var loadJob: Job? = null
  private var qualityJob: Job? = null
  private var metadataJob: Job? = null
  private var positionTickerJob: Job? = null
  private var sleepTimerJob: Job? = null
  private var likeCheckJob: Job? = null
  private var cachedNeteaseUid: Long? = null
  private var cachedNeteaseLikedIds: MutableSet<Long>? = null

  private val playerListener = object : Player.Listener {
    override fun onIsPlayingChanged(isPlaying: Boolean) {
      _state.update { it.copy(isPlaying = isPlaying) }
      if (isPlaying) reports.playing(_state.value, controller?.currentMediaItem?.mediaId)
      else reports.pause()
      listeningWeek.update(isPlaying)
      if (isPlaying) startTicker() else stopTicker()
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
      val mc = controller
      _state.update {
        it.copy(
          isBuffering = playbackState == Player.STATE_BUFFERING,
          durationMs = mc?.duration?.takeIf { d -> d > 0L } ?: it.currentTrack?.durationMs ?: it.durationMs,
        )
      }
      if (playbackState == Player.STATE_ENDED) {
        reports.finish(ended = true)
        onTrackEnded()
      }
    }

    override fun onPlayerError(error: PlaybackException) {
      val mc = controller
      val item = mc?.currentMediaItem
      if (error.errorCode in 2000..2008 && mc != null && item != null && alternates.isNotEmpty()
        && item.mediaId == _state.value.currentTrack?.id?.toString()) {
        val url = alternates.first()
        alternates = alternates.drop(1)
        val position = mc.currentPosition.coerceAtLeast(0)
        mc.setMediaItem(item.buildUpon().setUri(url).build(),position)
        mc.prepare()
        return
      }
      reports.finish()
      _state.update {
        it.copy(
          isBuffering = false,
          isPlaying = false,
          errorMessage = "播放出错：${error.message ?: "无法解码该音频"}",
        )
      }
    }
  }

  init {
    scope.launch {
      ensureController()
    }
  }

  private suspend fun ensureController(): MediaController? {
    controller?.let { return it }
    val token = SessionToken(context, ComponentName(context, CloudyPlaybackService::class.java))
    val future = MediaController.Builder(context, token).buildAsync()
    val mc = suspendCancellableCoroutine<MediaController?> { cont ->
      future.addListener(
        {
          val result = runCatching { future.get() }.getOrNull()
          if (cont.isActive) cont.resume(result)
        },
        ContextCompat.getMainExecutor(context),
      )
    }
    if (mc != null) {
      controller = mc
      mc.addListener(playerListener)
    }
    return mc
  }

  fun playQueue(tracks: List<Track>, startIndex: Int = 0, mode: PlayMode? = null, source: String? = null) {
    if (tracks.isEmpty()) return
    radioJob?.cancel()
    radioAdvance = false
    val idx = startIndex.coerceIn(0, tracks.lastIndex)
    if (source?.startsWith("playlist:") == true) {
      context.getSharedPreferences("library_view",0).edit().putLong(source, System.currentTimeMillis()).apply()
    }
    _state.update {
      it.copy(
        queue = tracks,
        queueSource = source,
        playMode = mode ?: it.playMode,
        nextRequested = false,
        currentIndex = idx,
        errorMessage = null,
      )
    }
    loadAndPlayAt(idx)
  }

  fun playTrackAt(index: Int) {
    val q = _state.value.queue
    if (index !in q.indices) return
    _state.update { it.copy(currentIndex = index, nextRequested = false, errorMessage = null) }
    loadAndPlayAt(index)
  }

  fun appendToQueue(track: Track) {
    _state.update { it.copy(queue = it.queue + track) }
  }

  fun playNextInQueue(track: Track) {
    if (_state.value.currentTrack == null) playQueue(listOf(track))
    else _state.update { it.insertNext(track) }
  }

  fun removeQueued(index: Int) = _state.update { it.removeQueued(index) }

  fun clearQueue() {
    radioJob?.cancel()
    listeningWeek.update(false)
    loadJob?.cancel()
    qualityJob?.cancel()
    metadataJob?.cancel()
    likeCheckJob?.cancel()
    setSleepTimer(SLEEP_TIMER_OFF)
    reports.finish()
    stopTicker()
    controller?.stop()
    controller?.clearMediaItems()
    _positionMs.value = 0L
    _state.update { PlaybackUiState(playMode = it.playMode) }
  }

  fun togglePlayPause() {
    if (loadJob?.isActive == true) return
    val mc = controller
    if (mc == null || _state.value.currentTrack == null) return
    if (mc.isPlaying) {
      mc.pause()
    } else {
      mc.volume = 1f
      if (mc.playbackState == Player.STATE_IDLE || mc.playbackState == Player.STATE_ENDED) {
        val idx = _state.value.currentIndex
        if (idx >= 0) loadAndPlayAt(idx)
      } else {
        mc.play()
      }
    }
  }

  fun seekTo(positionMs: Long) {
    val mc = controller ?: return
    if (loadJob?.isActive == true || mc.currentMediaItem == null) return
    val clamped = positionMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(0))
    mc.seekTo(clamped)
    _positionMs.value = clamped
    _state.update { it.copy(positionMs = clamped) }
  }

  private fun refillRadio() {
    val old = _state.value
    val source = old.queueSource?.takeIf { it.startsWith("fm:") } ?: return
    if (radioJob?.isActive == true) return
    radioJob = scope.launch {
      var fresh = emptyList<Track>()
      for (attempt in 1..2) {
        val result = try { api.getPersonalFm(source.substringAfter(':')) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { emptyList() }
        fresh = radioPicks(old.queue,result)
        if (fresh.isNotEmpty()) break
      }
      if (_state.value.queueSource != source) return@launch
      val advance = radioAdvance
      radioAdvance = false
      if (fresh.isEmpty()) {
        if (advance) _state.update { it.copy(errorMessage = "私人 FM 暂无新推荐，请重试下一首") }
        return@launch
      }
      _state.update { it.copy(queue = it.queue + fresh) }
      if (advance) playTrackAt(_state.value.currentIndex + 1)
    }
  }

  fun playNext(fromAutoEnd: Boolean = false) {
    val s = _state.value
    if (s.queue.isEmpty()) return
    if (s.queueSource?.startsWith("fm:") == true) {
      if (s.currentIndex < s.queue.lastIndex) playTrackAt(s.currentIndex + 1)
      else { radioAdvance = true; refillRadio() }
      return
    }
    if (s.nextRequested && s.currentIndex < s.queue.lastIndex) {
      playTrackAt(s.currentIndex + 1)
      return
    }
    val nextIdx = when (s.playMode) {
      PlayMode.REPEAT_ONE -> if (fromAutoEnd) s.currentIndex else (s.currentIndex + 1) % s.queue.size
      PlayMode.SHUFFLE -> if (s.queue.size <= 1) 0 else {
        var pick = Random.nextInt(s.queue.size)
        if (pick == s.currentIndex) pick = (pick + 1) % s.queue.size
        pick
      }
      PlayMode.ORDER -> {
        val next = s.currentIndex + 1
        if (next >= s.queue.size) {
          if (fromAutoEnd) return else 0
        } else next
      }
      PlayMode.REPEAT_ALL -> (s.currentIndex + 1) % s.queue.size
    }
    playTrackAt(nextIdx)
  }

  fun playPrevious() {
    val s = _state.value
    if (s.queue.isEmpty()) return
    val prevIdx = if (s.playMode == PlayMode.SHUFFLE && s.queue.size > 1) {
      (s.currentIndex + Random.nextInt(1, s.queue.size)) % s.queue.size
    } else {
      (s.currentIndex - 1 + s.queue.size) % s.queue.size
    }
    playTrackAt(prevIdx)
  }

  fun changeQuality(quality: AudioQuality) {
    val track = _state.value.currentTrack ?: return
    val mc = controller ?: return
    if (track.isLocal || mc.currentMediaItem == null || loadJob?.isActive == true) return
    qualityJob?.cancel()
    qualityJob = scope.launch {
      val stream = runCatching {
        if (multiSource != null) multiSource.resolveStream(track, quality, explicitQuality = true)
        else api.getSongStream(track.id, quality)
      }.getOrElse {
        currentCoroutineContext().ensureActive()
        _state.update { s -> s.copy(errorMessage = if (track.platform == MusicPlatform.QQ) it.message ?: "QQ 音乐音质切换失败" else "音质切换失败，已保留原音源") }
        return@launch
      }
      currentCoroutineContext().ensureActive()
      val item = mc.currentMediaItem ?: return@launch
      val position = mc.currentPosition.coerceAtLeast(0)
      alternates = stream.alternateUrls
      mc.setMediaItem(item.buildUpon().setUri(stream.url)
        .setCustomCacheKey(stream.cacheKey(sessionStore.profile.value?.userId, track.id)).build(), position)
      mc.prepare()
      when (track.platform) {
        MusicPlatform.QQ -> multiSource?.accountStore?.updateConfig { it.copy(qqQuality = quality) }
        MusicPlatform.BILIBILI -> multiSource?.accountStore?.updateConfig { it.copy(bilibiliQuality = quality) }
        else -> sessionStore.setAudioQuality(quality)
      }
      _positionMs.value = position
      _state.update { it.copy(streamLevel = stream.level, positionMs = position,
        errorMessage = if (stream.level != quality.level) "当前音源已按可用音质播放" else null) }
    }
  }

  fun cyclePlayMode() {
    _state.update { it.copy(playMode = it.playMode.next()) }
  }

  fun cycleNotificationPlayMode() {
    _state.update { it.copy(playMode = it.playMode.nextNotificationMode()) }
  }

  fun setSleepTimer(minutes: Int) {
    sleepTimerJob?.cancel()
    sleepTimerJob = null
    controller?.volume = 1f
    when {
      minutes == SLEEP_TIMER_OFF -> {
        _state.update { it.copy(sleepTimerMinutes = SLEEP_TIMER_OFF, sleepTimerEndElapsedMs = 0L) }
      }
      minutes == SLEEP_TIMER_AFTER_SONG -> {
        _state.update { it.copy(sleepTimerMinutes = SLEEP_TIMER_AFTER_SONG, sleepTimerEndElapsedMs = 0L) }
      }
      minutes > 0 -> {
        val durationMs = minutes.toLong() * 60_000L
        val endAt = SystemClock.elapsedRealtime() + durationMs
        _state.update { it.copy(sleepTimerMinutes = minutes, sleepTimerEndElapsedMs = endAt) }
        sleepTimerJob = scope.launch {
          delay(durationMs)
          finishTimedSleep()
        }
      }
    }
  }

  private suspend fun finishTimedSleep() {
    sleepTimerJob = null
    _state.update { it.copy(sleepTimerMinutes = SLEEP_TIMER_OFF, sleepTimerEndElapsedMs = 0L) }
    val mc = controller
    if (mc != null && mc.isPlaying) {
      // Smoothly fade out audio before pausing, matching `nya-owo/cloudy` (`sleepNow`).
      val steps = 15
      for (step in 1..steps) {
        if (!mc.isPlaying) break
        mc.volume = ((steps - step).toFloat() / steps.toFloat()).coerceIn(0f, 1f)
        delay(100L)
      }
      mc.pause()
      mc.volume = 1f
      _state.update { it.copy(errorMessage = "定时结束，已暂停播放") }
    }
  }

  fun notifyTrackLikeChanged(trackId: Long, liked: Boolean) {
    cachedNeteaseLikedIds?.let { set ->
      if (liked) set.add(trackId) else set.remove(trackId)
    }
    if (_state.value.currentTrack?.id == trackId) {
      _state.update { it.copy(isCurrentTrackLiked = liked) }
    }
  }

  fun toggleCurrentTrackLike() {
    val track = _state.value.currentTrack ?: return
    if (track.isLocal) {
      _state.update { it.copy(errorMessage = "本地歌曲暂不支持云端红心收藏") }
      return
    }
    val nextLiked = !_state.value.isCurrentTrackLiked
    when (track.platform) {
      MusicPlatform.NETEASE -> {
        if (sessionStore.profile.value?.userId == null || !sessionStore.cookies.value.hasSession) {
          _state.update { it.copy(errorMessage = "请先登录网易云音乐账号") }
          return
        }
        _state.update { it.copy(isCurrentTrackLiked = nextLiked, likeStateSyncTick = it.likeStateSyncTick + 1) }
        scope.launch {
          runCatching { api.setFavorite(SearchKind.SONG, track.id, nextLiked) }
            .onSuccess {
              cachedNeteaseLikedIds?.let { set -> if (nextLiked) set.add(track.id) else set.remove(track.id) }
            }
            .onFailure { err ->
              if (_state.value.currentTrack?.id == track.id) {
                _state.update {
                  it.copy(
                    isCurrentTrackLiked = !nextLiked,
                    likeStateSyncTick = it.likeStateSyncTick + 1,
                    errorMessage = err.message ?: "收藏操作失败",
                  )
                }
              }
            }
        }
      }
      MusicPlatform.QQ -> {
        val qqApi = multiSource?.qqApi ?: return
        val owner = multiSource.accountStore.qqAccount.value?.accountId
        if (owner.isNullOrBlank()) {
          _state.update { it.copy(errorMessage = "请先登录 QQ 音乐账号") }
          return
        }
        _state.update { it.copy(isCurrentTrackLiked = nextLiked) }
        scope.launch {
          runCatching { qqApi.setLiked(track, owner, nextLiked) }
            .onFailure { err ->
              if (_state.value.currentTrack?.id == track.id) {
                _state.update { it.copy(isCurrentTrackLiked = !nextLiked, errorMessage = err.message ?: "QQ 音乐喜欢操作失败") }
              }
            }
        }
      }
      else -> {
        _state.update { it.copy(errorMessage = "该平台暂不支持通知栏红心，可在应用内收藏到歌单") }
      }
    }
  }

  private fun refreshCurrentTrackLiked(track: Track) {
    likeCheckJob?.cancel()
    if (track.isLocal) {
      _state.update { it.copy(isCurrentTrackLiked = false) }
      return
    }
    likeCheckJob = scope.launch {
      val liked = when (track.platform) {
        MusicPlatform.NETEASE -> {
          val uid = sessionStore.profile.value?.userId
          if (uid == null || !sessionStore.cookies.value.hasSession) false
          else {
            val ids = if (cachedNeteaseUid == uid && cachedNeteaseLikedIds != null) {
              cachedNeteaseLikedIds!!
            } else {
              runCatching { api.getLikedIds(uid).toMutableSet() }.getOrNull()?.also {
                cachedNeteaseUid = uid
                cachedNeteaseLikedIds = it
              }
            }
            ids?.contains(track.id) == true
          }
        }
        MusicPlatform.QQ -> {
          val qqApi = multiSource?.qqApi
          val owner = multiSource?.accountStore?.qqAccount?.value?.accountId
          if (qqApi == null || owner.isNullOrBlank()) false
          else runCatching { qqApi.isLiked(track, owner) == true }.getOrDefault(false)
        }
        else -> false
      }
      currentCoroutineContext().ensureActive()
      if (_state.value.currentTrack?.id == track.id) {
        _state.update { it.copy(isCurrentTrackLiked = liked) }
      }
    }
  }

  fun clearError() {
    _state.update { it.copy(errorMessage = null) }
  }

  private fun onTrackEnded() {
    if (_state.value.sleepTimerMinutes == SLEEP_TIMER_AFTER_SONG) {
      setSleepTimer(SLEEP_TIMER_OFF)
      controller?.pause()
      _state.update { it.copy(isPlaying = false, errorMessage = "定时结束，本首播完后已暂停") }
      return
    }
    if (_state.value.queueSource?.startsWith("fm:") != true && _state.value.playMode == PlayMode.REPEAT_ONE && !_state.value.nextRequested) {
      seekTo(0L)
      controller?.play()
    } else {
      playNext(fromAutoEnd = true)
    }
  }

  internal fun followTogether(queue: List<Track>, song: Long, progress: Long, play: Boolean, mode: PlayMode) {
    val index = queue.indexOfFirst { it.id == song }
    if (index < 0) return
    radioJob?.cancel()
    radioAdvance = false
    val current = _state.value.currentTrack
    _state.update { it.copy(queue = queue, currentIndex = index, queueSource = "together", playMode = mode, nextRequested = false) }
    if (current?.id != song || current.platform != queue[index].platform || current.isLocal) {
      loadAndPlayAt(index, progress, play)
    } else {
      if (kotlin.math.abs(positionMs.value - progress) > 650L) seekTo(progress)
      controller?.playWhenReady = play
    }
  }

  private fun loadAndPlayAt(index: Int, startMs: Long = 0L, autoplay: Boolean = true) {
    val track = _state.value.queue.getOrNull(index) ?: return
    radioAdvance = false
    alternates = emptyList()
    listeningWeek.select(track)
    if (index >= _state.value.queue.lastIndex - 1) refillRadio()
    loadJob?.cancel()
    qualityJob?.cancel()
    metadataJob?.cancel()
    reports.finish()
    stopTicker()
    controller?.stop()
    controller?.clearMediaItems()

    _positionMs.value = startMs
    _state.update {
      it.copy(
        currentTrack = track,
        isCurrentTrackLiked = false,
        streamLevel = null,
        isPlaying = false,
        currentIndex = index,
        isBuffering = true,
        positionMs = startMs,
        durationMs = track.durationMs.coerceAtLeast(0L),
        lyrics = emptyList(),
        lyricsLoading = !track.isLocal,
        errorMessage = null,
      )
    }
    refreshCurrentTrackLiked(track)

    metadataJob = scope.launch {
      launch { loadCoverPalette(track) }
      launch { loadTrackLyrics(track) }
    }

    loadJob = scope.launch {
      val mc = ensureController()
      if (mc == null) {
        _state.update { it.copy(isBuffering = false, errorMessage = "音频服务初始化失败") }
        return@launch
      }

      var cacheKey: String? = null
      val mediaUri = if (track.isLocal) {
        track.localUri
      } else {
        val quality = sessionStore.preferences.value.audioQuality
        runCatching {
          if (multiSource != null) multiSource.resolveStream(track, quality)
          else api.getSongStream(track.id, quality)
        }
          .onSuccess { stream ->
            currentCoroutineContext().ensureActive()
            alternates = stream.alternateUrls
            cacheKey = stream.cacheKey(sessionStore.profile.value?.userId, track.id)
            val fallbackHint = if (stream.resolvedPlatform != track.platform) {
              "已通过 ${stream.resolvedPlatform.shortName} 音源自动补全播放"
            } else null
            _state.update { it.copy(streamLevel = stream.level, errorMessage = fallbackHint) }
          }
          .onFailure { err ->
            currentCoroutineContext().ensureActive()
            _state.update {
              it.copy(
                isBuffering = false,
                isPlaying = false,
                errorMessage = err.message ?: "无法获取播放地址",
              )
            }
          }
          .getOrNull()?.url
      } ?: return@launch

      currentCoroutineContext().ensureActive()
      val metadata = MediaMetadata.Builder()
        .setTitle(track.name)
        .setArtist(track.artistNames())
        .setAlbumTitle(track.album.name)
        .apply {
          val art = track.coverUrl(500)
          if (art.isNotBlank()) setArtworkUri(Uri.parse(art))
        }
        .build()

      val item = MediaItem.Builder()
        .setUri(mediaUri)
        .setCustomCacheKey(cacheKey)
        .setMediaId(track.id.toString())
        .setMediaMetadata(metadata)
        .build()

      mc.volume = 1f
      mc.setMediaItem(item, startMs)
      mc.prepare()
      mc.playWhenReady = autoplay
    }
  }

  private suspend fun loadTrackLyrics(track: Track) {
    if (track.isLocal) {
      _state.update { it.copy(lyrics = emptyList(), lyricsLoading = false) }
      return
    }
    val parsed = runCatching {
      if (multiSource != null) {
        multiSource.getBuiltLyrics(track)
      } else {
        val raw = api.getLyrics(track.id)
        LyricParser.enrichJapaneseRomaji(
          LyricParser.buildLyrics(
            lrc = raw.lrc,
            translation = raw.translation,
            yrc = raw.yrc,
            roman = raw.roman,
          ),
        )
      }
    }.getOrDefault(emptyList())
    currentCoroutineContext().ensureActive()
    if (_state.value.currentTrack == track) {
      _state.update { it.copy(lyrics = parsed, lyricsLoading = false) }
    }
  }

  private suspend fun loadCoverPalette(track: Track) {
    val cover = track.coverUrl(200)
    if (cover.isBlank()) {
      _state.update { it.copy(coverPalette = emptyList()) }
      return
    }
    val req = ImageRequest.Builder(context)
      .data(cover)
      .size(128)
      .allowHardware(false)
      .build()
    val res = runCatching { imageLoader.execute(req) }.getOrNull()
    val bitmap: Bitmap? = (res as? SuccessResult)?.drawable?.toBitmap()
    val palette = if (bitmap != null) withContext(Dispatchers.Default) { CoverPalette.extract(bitmap) } else emptyList()
    currentCoroutineContext().ensureActive()
    if (_state.value.currentTrack == track) {
      _state.update { it.copy(coverPalette = palette) }
    }
  }

  private fun startTicker() {
    positionTickerJob?.cancel()
    positionTickerJob = scope.launch {
      while (isActive) {
        val mc = controller
        if (mc != null && mc.isPlaying) {
          listeningWeek.update(true)
          val pos = mc.currentPosition.coerceAtLeast(0L)
          _positionMs.value = pos
          val dur = mc.duration.takeIf { d -> d > 0L }
          if (dur != null && dur != _state.value.durationMs) {
            _state.update { it.copy(durationMs = dur) }
          }
        }
        delay(50L)
      }
    }
  }

  private fun stopTicker() {
    positionTickerJob?.cancel()
    positionTickerJob = null
  }
}

internal fun radioPicks(queue: List<Track>, incoming: List<Track>): List<Track> {
  val recent = queue.takeLast(40).mapTo(mutableSetOf()) { it.id }
  return incoming.filter { recent.add(it.id) }
}
