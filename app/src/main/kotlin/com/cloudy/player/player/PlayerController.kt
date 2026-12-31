package com.cloudy.player.player

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.PowerManager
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
import com.cloudy.player.data.netease.AudioQuality
import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.data.netease.NeteaseApi
import com.cloudy.player.data.netease.SearchKind
import com.cloudy.player.data.netease.SessionStore
import com.cloudy.player.data.netease.SongStream
import com.cloudy.player.data.netease.Track
import com.cloudy.player.lyrics.LyricLine
import com.cloudy.player.lyrics.LyricParser
import com.cloudy.player.ui.visual.CoverPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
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

private const val MAX_CONSECUTIVE_AUTO_SKIPS = 5
private const val PREFETCH_WINDOW_MS = 28_000L
private const val PREFETCH_TTL_MS = 8 * 60_000L
private const val PERIODIC_PERSIST_INTERVAL_MS = 3_000L
private const val TRANSITION_WAKELOCK_TIMEOUT_MS = 45_000L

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

/**
 * True when ExoPlayer itself can natively loop the current track (`REPEAT_MODE_ONE`)
 * without crossing a `STATE_ENDED` boundary — keeping screen-off repeat 100% gapless.
 */
internal fun shouldUseNativeRepeatOne(state: PlaybackUiState): Boolean =
  state.queue.isNotEmpty() &&
    state.currentIndex in state.queue.indices &&
    state.sleepTimerMinutes != SLEEP_TIMER_AFTER_SONG &&
    !state.nextRequested &&
    state.queueSource?.startsWith("fm:") != true &&
    (state.playMode == PlayMode.REPEAT_ONE ||
      (state.queue.size == 1 && (state.playMode == PlayMode.REPEAT_ALL || state.playMode == PlayMode.SHUFFLE)))

/**
 * Pure next-track selector shared by native prefetch, `STATE_ENDED` auto-advance, and manual Next.
 */
internal fun resolveNextTrackIndex(
  state: PlaybackUiState,
  fromAutoEnd: Boolean,
  preselectedShuffleIndex: Int? = null,
  randomInt: (Int) -> Int = Random::nextInt,
): Int? {
  if (state.queue.isEmpty() || state.currentIndex !in state.queue.indices) return null
  if (state.queueSource?.startsWith("fm:") == true) {
    return if (state.currentIndex < state.queue.lastIndex) state.currentIndex + 1 else null
  }
  if (state.nextRequested && state.currentIndex < state.queue.lastIndex) {
    return state.currentIndex + 1
  }
  return when (state.playMode) {
    PlayMode.REPEAT_ONE -> if (fromAutoEnd) state.currentIndex else (state.currentIndex + 1) % state.queue.size
    PlayMode.SHUFFLE -> if (state.queue.size <= 1) {
      0
    } else if (preselectedShuffleIndex != null &&
      preselectedShuffleIndex in state.queue.indices &&
      preselectedShuffleIndex != state.currentIndex
    ) {
      preselectedShuffleIndex
    } else {
      var pick = randomInt(state.queue.size).coerceIn(0, state.queue.lastIndex)
      if (pick == state.currentIndex) pick = (pick + 1) % state.queue.size
      pick
    }
    PlayMode.ORDER -> {
      val next = state.currentIndex + 1
      if (next >= state.queue.size) {
        if (fromAutoEnd) null else 0
      } else next
    }
    PlayMode.REPEAT_ALL -> (state.currentIndex + 1) % state.queue.size
  }
}

/**
 * Media3 IO / HTTP errors (e.g. expired signed stream URL 403/410, background socket reset,
 * or transient WiFi↔5G handoff) that can recover cleanly by re-resolving a fresh stream URL.
 */
internal fun isRecoverableStreamError(errorCode: Int): Boolean = errorCode in 2000..2008

private data class PrefetchedTrack(
  val index: Int,
  val track: Track,
  val mediaItem: MediaItem,
  val streamLevel: String?,
  val alternates: List<String>,
  val fallbackHint: String?,
  val resolvedAtElapsedMs: Long,
) {
  fun isFresh(nowElapsedMs: Long): Boolean = (nowElapsedMs - resolvedAtElapsedMs) < PREFETCH_TTL_MS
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
  private val persistDispatcher = Dispatchers.IO.limitedParallelism(1)
  private val persistScope = CoroutineScope(SupervisorJob() + persistDispatcher)
  private val memoryStore = PlaybackMemoryStore(File(context.filesDir, "playback_memory.json"))

  internal val reports = PlaybackReports(sessionStore, scope, multiAccountStore, qqApi)
  internal val listeningWeek = ListeningWeek(context)
  private var radioJob: Job? = null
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

  @Volatile
  internal var isTransitioning: Boolean = false
    private set

  private val transitionWakeLock: PowerManager.WakeLock? by lazy {
    runCatching {
      val pm = context.getSystemService(PowerManager::class.java)
      pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cloudy:playback_transition")?.apply {
        setReferenceCounted(false)
      }
    }.getOrNull()
  }

  private var controller: MediaController? = null
  private var loadJob: Job? = null
  private var prefetchJob: Job? = null
  private var qualityJob: Job? = null
  private var metadataJob: Job? = null
  private var positionTickerJob: Job? = null
  private var sleepTimerJob: Job? = null
  private var likeCheckJob: Job? = null
  private var cachedNeteaseUid: Long? = null
  private var cachedNeteaseLikedIds: MutableSet<Long>? = null

  private var prefetchedNext: PrefetchedTrack? = null
  private var pendingShuffleNextIndex: Int? = null
  private var streamRefreshAttempts: Int = 0
  private var consecutiveAutoSkipCount: Int = 0
  private var hasPendingRestoredTrack: Boolean = false
  private var trackPositions: Map<String, SavedTrackProgress> = emptyMap()
  private var lastPersistElapsedMs: Long = 0L

  private fun acquireTransitionWakeLock() {
    isTransitioning = true
    runCatching {
      transitionWakeLock?.acquire(TRANSITION_WAKELOCK_TIMEOUT_MS)
    }
  }

  private fun releaseTransitionWakeLock() {
    isTransitioning = false
    runCatching {
      val wl = transitionWakeLock
      if (wl != null && wl.isHeld) wl.release()
    }
  }

  internal fun hasRestoredTrack(): Boolean =
    hasPendingRestoredTrack &&
      _state.value.currentTrack != null &&
      _state.value.currentIndex in _state.value.queue.indices

  internal fun resumeRestoredOrPlay() {
    val s = _state.value
    val idx = s.currentIndex
    if (idx !in s.queue.indices) return
    val resumePos = _positionMs.value.coerceAtLeast(0L)
    hasPendingRestoredTrack = false
    loadAndPlayAt(index = idx, startMs = resumePos, autoplay = true, autoAdvancing = false)
  }

  private fun syncRepeatMode(mc: MediaController? = controller) {
    val active = mc?.takeIf { it.isConnected } ?: return
    val desired = if (shouldUseNativeRepeatOne(_state.value)) {
      Player.REPEAT_MODE_ONE
    } else {
      Player.REPEAT_MODE_OFF
    }
    if (active.repeatMode != desired) {
      active.repeatMode = desired
    }
  }

  private fun invalidatePrefetchedNext(keepInMemory: Boolean = false) {
    prefetchJob?.cancel()
    prefetchJob = null
    if (!keepInMemory) {
      prefetchedNext = null
      pendingShuffleNextIndex = null
    }
    val mc = controller?.takeIf { it.isConnected } ?: return
    if (mc.mediaItemCount > 1 && mc.currentMediaItemIndex == 0) {
      runCatching { mc.removeMediaItems(1, mc.mediaItemCount) }
    }
  }

  private fun buildMediaItem(track: Track, mediaUri: String, cacheKey: String?): MediaItem {
    val metadata = MediaMetadata.Builder()
      .setTitle(track.name)
      .setArtist(track.artistNames())
      .setAlbumTitle(track.album.name)
      .apply {
        val art = track.coverUrl(500)
        if (art.isNotBlank()) setArtworkUri(Uri.parse(art))
      }
      .build()
    return MediaItem.Builder()
      .setUri(mediaUri)
      .setCustomCacheKey(cacheKey)
      .setMediaId(track.id.toString())
      .setMediaMetadata(metadata)
      .build()
  }

  private suspend fun resolveStreamWithRetry(track: Track, attempts: Int): SongStream {
    val quality = sessionStore.preferences.value.audioQuality
    var lastError: Throwable? = null
    for (attempt in 1..attempts.coerceAtLeast(1)) {
      currentCoroutineContext().ensureActive()
      val result = runCatching {
        if (multiSource != null) multiSource.resolveStream(track, quality)
        else api.getSongStream(track.id, quality)
      }
      if (result.isSuccess) return result.getOrThrow()
      val err = result.exceptionOrNull()
      if (err is CancellationException) throw err
      lastError = err
      if (attempt < attempts) {
        delay(if (attempt == 1) 800L else 1_800L)
      }
    }
    throw (lastError ?: IllegalStateException("无法获取播放地址"))
  }

  private fun prefetchNextIfNeeded() {
    val mc = controller?.takeIf { it.isConnected } ?: return
    val s = _state.value
    if (s.queue.isEmpty() || s.currentIndex !in s.queue.indices) return
    if (s.sleepTimerMinutes == SLEEP_TIMER_AFTER_SONG) return
    if (shouldUseNativeRepeatOne(s)) return
    if (loadJob?.isActive == true || prefetchJob?.isActive == true) return

    val nextIdx = resolveNextTrackIndex(s, fromAutoEnd = true, preselectedShuffleIndex = pendingShuffleNextIndex)
    if (nextIdx == null) {
      if (s.queueSource?.startsWith("fm:") == true) refillRadio()
      return
    }
    if (nextIdx == s.currentIndex) return
    val nextTrack = s.queue.getOrNull(nextIdx) ?: return
    if (s.playMode == PlayMode.SHUFFLE) {
      pendingShuffleNextIndex = nextIdx
    }

    val existing = prefetchedNext
    val nowElapsed = SystemClock.elapsedRealtime()
    if (existing != null && existing.index == nextIdx && existing.track.trackKey == nextTrack.trackKey && existing.isFresh(nowElapsed)) {
      if (mc.mediaItemCount == 1 && mc.currentMediaItemIndex == 0 && mc.currentMediaItem?.mediaId == s.currentTrack?.id?.toString()) {
        runCatching { mc.addMediaItem(existing.mediaItem) }
      }
      return
    }

    val expectedCurrentIndex = s.currentIndex
    val expectedCurrentTrackKey = s.currentTrack?.trackKey
    prefetchJob = scope.launch {
      var cacheKey: String? = null
      var streamLevel: String? = null
      var nextAlternates = emptyList<String>()
      var fallbackHint: String? = null
      val mediaUri = if (nextTrack.isLocal) {
        nextTrack.localUri
      } else {
        val stream = runCatching { resolveStreamWithRetry(nextTrack, attempts = 2) }.getOrNull() ?: return@launch
        currentCoroutineContext().ensureActive()
        streamLevel = stream.level
        nextAlternates = stream.alternateUrls
        cacheKey = stream.cacheKey(sessionStore.profile.value?.userId, nextTrack.id)
        fallbackHint = if (stream.resolvedPlatform != nextTrack.platform) {
          "已通过 ${stream.resolvedPlatform.shortName} 音源自动补全播放"
        } else null
        stream.url
      }
      currentCoroutineContext().ensureActive()
      val current = _state.value
      if (current.currentIndex != expectedCurrentIndex ||
        current.currentTrack?.trackKey != expectedCurrentTrackKey ||
        current.sleepTimerMinutes == SLEEP_TIMER_AFTER_SONG ||
        shouldUseNativeRepeatOne(current)
      ) {
        return@launch
      }
      val item = buildMediaItem(nextTrack, mediaUri, cacheKey)
      val prepared = PrefetchedTrack(
        index = nextIdx,
        track = nextTrack,
        mediaItem = item,
        streamLevel = streamLevel,
        alternates = nextAlternates,
        fallbackHint = fallbackHint,
        resolvedAtElapsedMs = SystemClock.elapsedRealtime(),
      )
      prefetchedNext = prepared
      val activeMc = controller?.takeIf { it.isConnected } ?: return@launch
      if (activeMc.currentMediaItemIndex == 0 && activeMc.currentMediaItem?.mediaId == current.currentTrack?.id?.toString()) {
        if (activeMc.mediaItemCount > 1) {
          runCatching { activeMc.removeMediaItems(1, activeMc.mediaItemCount) }
        }
        runCatching { activeMc.addMediaItem(item) }
      }
    }
  }

  private fun handleNativeAutoTransition(mediaItem: MediaItem?, reason: Int) {
    val mc = controller?.takeIf { it.isConnected } ?: return
    val s = _state.value

    if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
      val current = s.currentTrack ?: return
      reports.finish(ended = true)
      trackPositions = updateTrackPositions(
        existing = trackPositions,
        trackKey = current.trackKey,
        positionMs = s.durationMs,
        durationMs = s.durationMs,
        ended = true,
        nowMs = System.currentTimeMillis(),
      )
      if (s.sleepTimerMinutes > 0 && s.sleepTimerEndElapsedMs > 0L &&
        SystemClock.elapsedRealtime() >= s.sleepTimerEndElapsedMs
      ) {
        scope.launch { finishTimedSleep() }
        return
      }
      listeningWeek.select(current)
      _positionMs.value = 0L
      _state.update { it.copy(positionMs = 0L) }
      reports.playing(_state.value, mediaItem?.mediaId)
      persistPlaybackSnapshotAsync()
      return
    }

    if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) return
    val transitionedIdx = mc.currentMediaItemIndex
    val prefetched = prefetchedNext
    if (transitionedIdx <= 0 || prefetched == null) return

    prefetchedNext = null
    pendingShuffleNextIndex = null
    prefetchJob?.cancel()
    prefetchJob = null

    val finishedTrack = s.currentTrack
    if (finishedTrack != null) {
      reports.finish(ended = true)
      trackPositions = updateTrackPositions(
        existing = trackPositions,
        trackKey = finishedTrack.trackKey,
        positionMs = s.durationMs,
        durationMs = s.durationMs,
        ended = true,
        nowMs = System.currentTimeMillis(),
      )
    }

    // Drop the completed previous item(s) cleanly so the now-playing track sits at index 0.
    runCatching { mc.removeMediaItems(0, transitionedIdx) }

    val nextTrack = prefetched.track
    alternates = prefetched.alternates
    streamRefreshAttempts = 0
    consecutiveAutoSkipCount = 0
    hasPendingRestoredTrack = false
    releaseTransitionWakeLock()

    listeningWeek.select(nextTrack)
    if (prefetched.index >= s.queue.lastIndex - 1) refillRadio()

    val nextDuration = mc.duration.takeIf { it > 0L } ?: nextTrack.durationMs.coerceAtLeast(0L)
    _positionMs.value = 0L
    _state.update {
      it.copy(
        currentIndex = prefetched.index,
        currentTrack = nextTrack,
        nextRequested = false,
        isCurrentTrackLiked = false,
        streamLevel = prefetched.streamLevel,
        isPlaying = mc.isPlaying,
        isBuffering = mc.playbackState == Player.STATE_BUFFERING,
        positionMs = 0L,
        durationMs = nextDuration,
        lyrics = emptyList(),
        lyricsLoading = !nextTrack.isLocal,
        errorMessage = prefetched.fallbackHint,
      )
    }
    syncRepeatMode(mc)
    refreshCurrentTrackLiked(nextTrack)
    metadataJob?.cancel()
    metadataJob = scope.launch {
      launch { loadCoverPalette(nextTrack) }
      launch { loadTrackLyrics(nextTrack) }
    }
    reports.playing(_state.value, mediaItem?.mediaId ?: nextTrack.id.toString())
    persistPlaybackSnapshotAsync()

    if (s.sleepTimerMinutes > 0 && s.sleepTimerEndElapsedMs > 0L &&
      SystemClock.elapsedRealtime() >= s.sleepTimerEndElapsedMs
    ) {
      scope.launch { finishTimedSleep() }
    }
  }

  private fun recoverFromStreamError(track: Track, resumePositionMs: Long, wasPlaying: Boolean) {
    acquireTransitionWakeLock()
    loadJob?.cancel()
    loadJob = scope.launch {
      val mc = ensureController()
      if (mc == null) {
        releaseTransitionWakeLock()
        return@launch
      }
      val stream = runCatching { resolveStreamWithRetry(track, attempts = 2) }.getOrNull()
      currentCoroutineContext().ensureActive()
      if (stream != null && _state.value.currentTrack?.trackKey == track.trackKey) {
        alternates = stream.alternateUrls
        val cacheKey = stream.cacheKey(sessionStore.profile.value?.userId, track.id)
        val item = buildMediaItem(track, stream.url, cacheKey)
        invalidatePrefetchedNext()
        syncRepeatMode(mc)
        mc.volume = 1f
        mc.setMediaItem(item, resumePositionMs.coerceAtLeast(0L))
        mc.prepare()
        mc.playWhenReady = wasPlaying
        _state.update { it.copy(streamLevel = stream.level, isBuffering = true, errorMessage = null) }
        return@launch
      }
      // Fresh URL resolution also failed: auto-skip to next playable track if in an active queue.
      val s = _state.value
      val skipCap = minOf((s.queue.size - 1).coerceAtLeast(0), MAX_CONSECUTIVE_AUTO_SKIPS)
      if (wasPlaying && skipCap > 0 && consecutiveAutoSkipCount < skipCap) {
        consecutiveAutoSkipCount++
        _state.update { it.copy(errorMessage = "《${track.name}》暂时无法播放，已自动切换下一首") }
        playNext(fromAutoEnd = true)
        return@launch
      }
      releaseTransitionWakeLock()
      reports.finish()
      _state.update {
        it.copy(
          isBuffering = false,
          isPlaying = false,
          errorMessage = "网络波动或音频链接已失效，请点击重试",
        )
      }
      persistPlaybackSnapshotAsync()
    }
  }

  private val playerListener = object : Player.Listener {
    override fun onIsPlayingChanged(isPlaying: Boolean) {
      _state.update { it.copy(isPlaying = isPlaying) }
      if (isPlaying) {
        streamRefreshAttempts = 0
        consecutiveAutoSkipCount = 0
        releaseTransitionWakeLock()
        reports.playing(_state.value, controller?.currentMediaItem?.mediaId)
        startTicker()
      } else {
        reports.pause()
        stopTicker()
        val mc = controller
        if (mc != null && mc.playbackState == Player.STATE_READY && !mc.playWhenReady) {
          releaseTransitionWakeLock()
        }
        persistPlaybackSnapshotAsync()
      }
      listeningWeek.update(isPlaying)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
      handleNativeAutoTransition(mediaItem, reason)
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
      val mc = controller
      val resolvedDur = mc?.duration?.takeIf { d -> d > 0L }
      _state.update {
        it.copy(
          isBuffering = playbackState == Player.STATE_BUFFERING,
          durationMs = resolvedDur ?: it.currentTrack?.durationMs ?: it.durationMs,
        )
      }
      when (playbackState) {
        Player.STATE_READY -> {
          releaseTransitionWakeLock()
          if (mc?.isPlaying == true) {
            val dur = resolvedDur ?: _state.value.durationMs
            val pos = mc.currentPosition.coerceAtLeast(0L)
            if (dur in 1L..32_000L || (dur > 0L && dur - pos <= PREFETCH_WINDOW_MS)) {
              prefetchNextIfNeeded()
            }
          }
        }
        Player.STATE_ENDED -> {
          reports.finish(ended = true)
          onTrackEnded()
        }
        Player.STATE_IDLE -> {
          if (loadJob?.isActive != true) releaseTransitionWakeLock()
        }
      }
    }

    override fun onPlayerError(error: PlaybackException) {
      val mc = controller
      val item = mc?.currentMediaItem
      val currentTrack = _state.value.currentTrack
      val resumePos = mc?.currentPosition?.takeIf { it > 0L } ?: _positionMs.value.coerceAtLeast(0L)
      val wasActive = mc?.playWhenReady == true || isTransitioning

      if (isRecoverableStreamError(error.errorCode) &&
        mc != null &&
        item != null &&
        alternates.isNotEmpty() &&
        item.mediaId == currentTrack?.id?.toString()
      ) {
        val url = alternates.first()
        alternates = alternates.drop(1)
        acquireTransitionWakeLock()
        mc.setMediaItem(item.buildUpon().setUri(url).build(), resumePos)
        mc.prepare()
        mc.playWhenReady = wasActive
        return
      }

      if (isRecoverableStreamError(error.errorCode) &&
        currentTrack != null &&
        !currentTrack.isLocal &&
        streamRefreshAttempts < 2
      ) {
        streamRefreshAttempts++
        recoverFromStreamError(currentTrack, resumePos, wasActive)
        return
      }

      val s = _state.value
      val skipCap = minOf((s.queue.size - 1).coerceAtLeast(0), MAX_CONSECUTIVE_AUTO_SKIPS)
      if (wasActive && currentTrack != null && skipCap > 0 && consecutiveAutoSkipCount < skipCap) {
        consecutiveAutoSkipCount++
        _state.update { it.copy(errorMessage = "《${currentTrack.name}》播放出错，已自动切换下一首") }
        playNext(fromAutoEnd = true)
        return
      }

      releaseTransitionWakeLock()
      reports.finish()
      _state.update {
        it.copy(
          isBuffering = false,
          isPlaying = false,
          errorMessage = "播放出错：${error.message ?: "无法解码该音频"}",
        )
      }
      persistPlaybackSnapshotAsync()
    }
  }

  init {
    restorePlaybackMemory()
    scope.launch {
      val mc = ensureController()
      if (mc != null) {
        syncRepeatMode(mc)
      }
    }
  }

  private fun restorePlaybackMemory() {
    val snapshot = memoryStore.load() ?: return
    trackPositions = snapshot.trackPositions
    val mode = snapshot.resolvedPlayMode()
    if (snapshot.queue.isEmpty() || snapshot.currentIndex !in snapshot.queue.indices) {
      _state.update { it.copy(playMode = mode) }
      return
    }
    val track = snapshot.queue[snapshot.currentIndex]
    val restoredPos = sanitizeSavedPosition(snapshot.positionMs, snapshot.durationMs)
    val duration = snapshot.durationMs.takeIf { it > 0L } ?: track.durationMs.coerceAtLeast(0L)
    hasPendingRestoredTrack = true
    _positionMs.value = restoredPos
    _state.value = PlaybackUiState(
      queue = snapshot.queue,
      currentIndex = snapshot.currentIndex,
      queueSource = snapshot.queueSource,
      nextRequested = snapshot.nextRequested,
      currentTrack = track,
      isPlaying = false,
      isBuffering = false,
      positionMs = restoredPos,
      durationMs = duration,
      playMode = mode,
      lyrics = emptyList(),
      lyricsLoading = !track.isLocal,
    )
    refreshCurrentTrackLiked(track)
    metadataJob?.cancel()
    metadataJob = scope.launch {
      launch { loadCoverPalette(track) }
      launch { loadTrackLyrics(track) }
    }
  }

  private fun buildMemorySnapshot(markEnded: Boolean = false): PlaybackMemorySnapshot {
    val s = _state.value
    val mc = controller?.takeIf { it.isConnected }
    val livePos = if (mc != null && mc.currentMediaItem != null && !hasPendingRestoredTrack) {
      mc.currentPosition.coerceAtLeast(0L)
    } else {
      _positionMs.value.coerceAtLeast(0L)
    }
    val liveDur = if (mc != null && mc.currentMediaItem != null && mc.duration > 0L) {
      mc.duration
    } else {
      s.durationMs.takeIf { it > 0L } ?: s.currentTrack?.durationMs?.coerceAtLeast(0L) ?: 0L
    }
    val nowMs = System.currentTimeMillis()
    val current = s.currentTrack
    if (current != null) {
      trackPositions = updateTrackPositions(
        existing = trackPositions,
        trackKey = current.trackKey,
        positionMs = livePos,
        durationMs = liveDur,
        ended = markEnded,
        nowMs = nowMs,
      )
    }
    return PlaybackMemorySnapshot(
      version = 1,
      queue = s.queue,
      currentIndex = s.currentIndex,
      queueSource = s.queueSource,
      positionMs = sanitizeSavedPosition(livePos, liveDur),
      durationMs = liveDur,
      playMode = s.playMode.name,
      nextRequested = s.nextRequested,
      trackPositions = trackPositions,
      updatedAtMs = nowMs,
    )
  }

  internal fun persistPlaybackSnapshotAsync(markEnded: Boolean = false) {
    lastPersistElapsedMs = SystemClock.elapsedRealtime()
    val snapshot = buildMemorySnapshot(markEnded)
    persistScope.launch {
      memoryStore.save(snapshot)
    }
  }

  internal fun persistPlaybackSnapshotSync(markEnded: Boolean = false) {
    lastPersistElapsedMs = SystemClock.elapsedRealtime()
    val snapshot = buildMemorySnapshot(markEnded)
    memoryStore.save(snapshot)
  }

  private suspend fun ensureController(): MediaController? {
    controller?.takeIf { it.isConnected }?.let { return it }
    controller?.let { stale ->
      runCatching { stale.removeListener(playerListener) }
      controller = null
    }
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
    invalidatePrefetchedNext()
    val idx = startIndex.coerceIn(0, tracks.lastIndex)
    if (source?.startsWith("playlist:") == true) {
      context.getSharedPreferences("library_view", 0).edit().putLong(source, System.currentTimeMillis()).apply()
    }
    val target = tracks[idx]
    val longResumePos = resolveLongTrackResumePosition(target.trackKey, target.durationMs, trackPositions)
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
    syncRepeatMode()
    loadAndPlayAt(index = idx, startMs = longResumePos, autoplay = true, autoAdvancing = false)
  }

  fun playTrackAt(index: Int, autoAdvancing: Boolean = false) {
    val q = _state.value.queue
    if (index !in q.indices) return
    val target = q[index]
    val startMs = if (autoAdvancing) 0L else resolveLongTrackResumePosition(target.trackKey, target.durationMs, trackPositions)
    _state.update { it.copy(currentIndex = index, nextRequested = false, errorMessage = null) }
    loadAndPlayAt(index = index, startMs = startMs, autoplay = true, autoAdvancing = autoAdvancing)
  }

  fun appendToQueue(track: Track) {
    _state.update { it.copy(queue = it.queue + track) }
    invalidatePrefetchedNext()
    syncRepeatMode()
    persistPlaybackSnapshotAsync()
  }

  fun playNextInQueue(track: Track) {
    if (_state.value.currentTrack == null) {
      playQueue(listOf(track))
    } else {
      _state.update { it.insertNext(track) }
      invalidatePrefetchedNext()
      syncRepeatMode()
      persistPlaybackSnapshotAsync()
    }
  }

  fun removeQueued(index: Int) {
    _state.update { it.removeQueued(index) }
    invalidatePrefetchedNext()
    syncRepeatMode()
    persistPlaybackSnapshotAsync()
  }

  fun clearQueue() {
    radioJob?.cancel()
    listeningWeek.update(false)
    loadJob?.cancel()
    invalidatePrefetchedNext()
    qualityJob?.cancel()
    metadataJob?.cancel()
    likeCheckJob?.cancel()
    setSleepTimer(SLEEP_TIMER_OFF)
    reports.finish()
    stopTicker()
    releaseTransitionWakeLock()
    hasPendingRestoredTrack = false
    controller?.takeIf { it.isConnected }?.let { mc ->
      mc.repeatMode = Player.REPEAT_MODE_OFF
      mc.stop()
      mc.clearMediaItems()
    }
    _positionMs.value = 0L
    _state.update { PlaybackUiState(playMode = it.playMode) }
    persistPlaybackSnapshotAsync()
  }

  fun togglePlayPause() {
    if (loadJob?.isActive == true) return
    val s = _state.value
    if (s.currentTrack == null) return
    val mc = controller?.takeIf { it.isConnected }
    if (mc == null || hasPendingRestoredTrack || mc.currentMediaItem == null || mc.playbackState == Player.STATE_IDLE) {
      resumeRestoredOrPlay()
      return
    }
    if (mc.isPlaying) {
      mc.pause()
    } else {
      mc.volume = 1f
      if (mc.playbackState == Player.STATE_ENDED) {
        val idx = s.currentIndex
        if (idx in s.queue.indices) loadAndPlayAt(idx, startMs = 0L, autoplay = true, autoAdvancing = false)
      } else {
        mc.play()
      }
    }
  }

  fun seekTo(positionMs: Long) {
    if (loadJob?.isActive == true) return
    val clamped = positionMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(0L))
    val mc = controller?.takeIf { it.isConnected }
    if (mc != null && mc.currentMediaItem != null && !hasPendingRestoredTrack) {
      mc.seekTo(clamped)
    }
    _positionMs.value = clamped
    _state.update { it.copy(positionMs = clamped) }
    persistPlaybackSnapshotAsync()
  }

  private fun refillRadio() {
    val old = _state.value
    val source = old.queueSource?.takeIf { it.startsWith("fm:") } ?: return
    if (radioJob?.isActive == true) return
    radioJob = scope.launch {
      var fresh = emptyList<Track>()
      for (attempt in 1..2) {
        val result = try { api.getPersonalFm(source.substringAfter(':')) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { emptyList() }
        fresh = radioPicks(old.queue, result)
        if (fresh.isNotEmpty()) break
      }
      if (_state.value.queueSource != source) return@launch
      val advance = radioAdvance
      radioAdvance = false
      if (fresh.isEmpty()) {
        if (advance) {
          releaseTransitionWakeLock()
          _state.update { it.copy(errorMessage = "私人 FM 暂无新推荐，请重试下一首") }
        }
        return@launch
      }
      _state.update { it.copy(queue = it.queue + fresh) }
      persistPlaybackSnapshotAsync()
      if (advance) playTrackAt(_state.value.currentIndex + 1, autoAdvancing = true)
    }
  }

  fun playNext(fromAutoEnd: Boolean = false) {
    val s = _state.value
    if (s.queue.isEmpty()) return
    if (s.queueSource?.startsWith("fm:") == true) {
      if (s.currentIndex < s.queue.lastIndex) playTrackAt(s.currentIndex + 1, autoAdvancing = fromAutoEnd)
      else {
        if (fromAutoEnd) acquireTransitionWakeLock()
        radioAdvance = true
        refillRadio()
      }
      return
    }
    val nextIdx = resolveNextTrackIndex(s, fromAutoEnd = fromAutoEnd, preselectedShuffleIndex = pendingShuffleNextIndex)
    pendingShuffleNextIndex = null
    if (nextIdx == null) {
      releaseTransitionWakeLock()
      return
    }
    playTrackAt(nextIdx, autoAdvancing = fromAutoEnd)
  }

  fun playPrevious() {
    val s = _state.value
    if (s.queue.isEmpty()) return
    pendingShuffleNextIndex = null
    val prevIdx = if (s.playMode == PlayMode.SHUFFLE && s.queue.size > 1) {
      (s.currentIndex + Random.nextInt(1, s.queue.size)) % s.queue.size
    } else {
      (s.currentIndex - 1 + s.queue.size) % s.queue.size
    }
    playTrackAt(prevIdx, autoAdvancing = false)
  }

  fun changeQuality(quality: AudioQuality) {
    val track = _state.value.currentTrack ?: return
    val mc = controller?.takeIf { it.isConnected } ?: return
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
      val position = mc.currentPosition.coerceAtLeast(0L)
      val wasPlaying = mc.playWhenReady
      alternates = stream.alternateUrls
      invalidatePrefetchedNext()
      mc.setMediaItem(
        item.buildUpon().setUri(stream.url)
          .setCustomCacheKey(stream.cacheKey(sessionStore.profile.value?.userId, track.id)).build(),
        position,
      )
      mc.prepare()
      mc.playWhenReady = wasPlaying
      when (track.platform) {
        MusicPlatform.QQ -> multiSource?.accountStore?.updateConfig { it.copy(qqQuality = quality) }
        MusicPlatform.BILIBILI -> multiSource?.accountStore?.updateConfig { it.copy(bilibiliQuality = quality) }
        else -> sessionStore.setAudioQuality(quality)
      }
      _positionMs.value = position
      _state.update {
        it.copy(
          streamLevel = stream.level,
          positionMs = position,
          errorMessage = if (stream.level != quality.level) "当前音源已按可用音质播放" else null,
        )
      }
    }
  }

  fun cyclePlayMode() {
    _state.update { it.copy(playMode = it.playMode.next()) }
    invalidatePrefetchedNext()
    syncRepeatMode()
    persistPlaybackSnapshotAsync()
  }

  fun cycleNotificationPlayMode() {
    _state.update { it.copy(playMode = it.playMode.nextNotificationMode()) }
    invalidatePrefetchedNext()
    syncRepeatMode()
    persistPlaybackSnapshotAsync()
  }

  fun setSleepTimer(minutes: Int) {
    sleepTimerJob?.cancel()
    sleepTimerJob = null
    controller?.takeIf { it.isConnected }?.volume = 1f
    when {
      minutes == SLEEP_TIMER_OFF -> {
        _state.update { it.copy(sleepTimerMinutes = SLEEP_TIMER_OFF, sleepTimerEndElapsedMs = 0L) }
      }
      minutes == SLEEP_TIMER_AFTER_SONG -> {
        _state.update { it.copy(sleepTimerMinutes = SLEEP_TIMER_AFTER_SONG, sleepTimerEndElapsedMs = 0L) }
        invalidatePrefetchedNext()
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
    syncRepeatMode()
  }

  private suspend fun finishTimedSleep() {
    sleepTimerJob?.cancel()
    sleepTimerJob = null
    _state.update { it.copy(sleepTimerMinutes = SLEEP_TIMER_OFF, sleepTimerEndElapsedMs = 0L) }
    val mc = controller?.takeIf { it.isConnected }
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
      persistPlaybackSnapshotAsync()
    }
    syncRepeatMode()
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
    val s = _state.value
    s.currentTrack?.let { finished ->
      trackPositions = updateTrackPositions(
        existing = trackPositions,
        trackKey = finished.trackKey,
        positionMs = s.durationMs,
        durationMs = s.durationMs,
        ended = true,
        nowMs = System.currentTimeMillis(),
      )
    }
    if (s.sleepTimerMinutes == SLEEP_TIMER_AFTER_SONG) {
      setSleepTimer(SLEEP_TIMER_OFF)
      controller?.takeIf { it.isConnected }?.pause()
      releaseTransitionWakeLock()
      _state.update { it.copy(isPlaying = false, errorMessage = "定时结束，本首播完后已暂停") }
      persistPlaybackSnapshotAsync(markEnded = true)
      return
    }
    if (s.sleepTimerMinutes > 0 && s.sleepTimerEndElapsedMs > 0L &&
      SystemClock.elapsedRealtime() >= s.sleepTimerEndElapsedMs
    ) {
      scope.launch { finishTimedSleep() }
      return
    }
    if (shouldUseNativeRepeatOne(s)) {
      val mc = controller?.takeIf { it.isConnected }
      if (mc != null) {
        acquireTransitionWakeLock()
        syncRepeatMode(mc)
        mc.seekTo(0L)
        mc.playWhenReady = true
        mc.play()
        _positionMs.value = 0L
        _state.update { it.copy(positionMs = 0L) }
        return
      }
    }
    acquireTransitionWakeLock()
    playNext(fromAutoEnd = true)
  }

  internal fun followTogether(queue: List<Track>, song: Long, progress: Long, play: Boolean, mode: PlayMode) {
    val index = queue.indexOfFirst { it.id == song }
    if (index < 0) return
    radioJob?.cancel()
    radioAdvance = false
    invalidatePrefetchedNext()
    val current = _state.value.currentTrack
    _state.update { it.copy(queue = queue, currentIndex = index, queueSource = "together", playMode = mode, nextRequested = false) }
    syncRepeatMode()
    if (current?.id != song || current.platform != queue[index].platform || current.isLocal || hasPendingRestoredTrack) {
      loadAndPlayAt(index, progress, play, autoAdvancing = false)
    } else {
      if (kotlin.math.abs(positionMs.value - progress) > 650L) seekTo(progress)
      controller?.takeIf { it.isConnected }?.playWhenReady = play
    }
  }

  private fun loadAndPlayAt(
    index: Int,
    startMs: Long = 0L,
    autoplay: Boolean = true,
    autoAdvancing: Boolean = false,
  ) {
    val track = _state.value.queue.getOrNull(index) ?: return
    // Save previous track's mid-track progress before switching away.
    val prevTrack = _state.value.currentTrack
    if (prevTrack != null && prevTrack.trackKey != track.trackKey && !autoAdvancing) {
      val prevPos = _positionMs.value.coerceAtLeast(0L)
      val prevDur = _state.value.durationMs.coerceAtLeast(0L)
      trackPositions = updateTrackPositions(
        existing = trackPositions,
        trackKey = prevTrack.trackKey,
        positionMs = prevPos,
        durationMs = prevDur,
        ended = false,
        nowMs = System.currentTimeMillis(),
      )
    }

    val reusablePrefetch = prefetchedNext?.takeIf {
      it.index == index &&
        it.track.trackKey == track.trackKey &&
        it.isFresh(SystemClock.elapsedRealtime())
    }
    invalidatePrefetchedNext()
    radioAdvance = false
    alternates = emptyList()
    streamRefreshAttempts = 0
    if (!autoAdvancing) consecutiveAutoSkipCount = 0
    hasPendingRestoredTrack = false
    if (autoplay) acquireTransitionWakeLock()

    listeningWeek.select(track)
    if (index >= _state.value.queue.lastIndex - 1) refillRadio()
    loadJob?.cancel()
    qualityJob?.cancel()
    metadataJob?.cancel()
    reports.finish()
    stopTicker()

    // IMPORTANT: Never call stop() + clearMediaItems() when switching tracks with autoplay=true;
    // dropping to STATE_IDLE with 0 items causes MediaSessionService to drop foreground status
    // and lose WakeLock mid-transition during screen-off playback.
    if (!autoplay) {
      controller?.takeIf { it.isConnected }?.pause()
    }

    _positionMs.value = startMs
    _state.update {
      it.copy(
        currentTrack = track,
        isCurrentTrackLiked = false,
        streamLevel = reusablePrefetch?.streamLevel,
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
    persistPlaybackSnapshotAsync()

    metadataJob = scope.launch {
      launch { loadCoverPalette(track) }
      launch { loadTrackLyrics(track) }
    }

    loadJob = scope.launch {
      val mc = ensureController()
      if (mc == null) {
        releaseTransitionWakeLock()
        _state.update { it.copy(isBuffering = false, errorMessage = "音频服务初始化失败") }
        return@launch
      }

      if (reusablePrefetch != null) {
        alternates = reusablePrefetch.alternates
        _state.update { it.copy(streamLevel = reusablePrefetch.streamLevel, errorMessage = reusablePrefetch.fallbackHint) }
        syncRepeatMode(mc)
        mc.volume = 1f
        mc.setMediaItem(reusablePrefetch.mediaItem, startMs)
        mc.prepare()
        mc.playWhenReady = autoplay
        return@launch
      }

      var cacheKey: String? = null
      val mediaUri = if (track.isLocal) {
        track.localUri
      } else {
        runCatching { resolveStreamWithRetry(track, attempts = if (autoAdvancing) 3 else 2) }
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
            if (err is CancellationException) throw err
            currentCoroutineContext().ensureActive()
            val s = _state.value
            val skipCap = minOf((s.queue.size - 1).coerceAtLeast(0), MAX_CONSECUTIVE_AUTO_SKIPS)
            if (autoAdvancing && skipCap > 0 && consecutiveAutoSkipCount < skipCap) {
              consecutiveAutoSkipCount++
              _state.update { it.copy(errorMessage = "《${track.name}》无法播放，已自动切换下一首") }
              playNext(fromAutoEnd = true)
            } else {
              releaseTransitionWakeLock()
              _state.update {
                it.copy(
                  isBuffering = false,
                  isPlaying = false,
                  errorMessage = err.message ?: "无法获取播放地址",
                )
              }
              persistPlaybackSnapshotAsync()
            }
          }
          .getOrNull()?.url
      } ?: return@launch

      currentCoroutineContext().ensureActive()
      val item = buildMediaItem(track, mediaUri, cacheKey)
      syncRepeatMode(mc)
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
        val mc = controller?.takeIf { it.isConnected }
        if (mc != null && mc.isPlaying) {
          listeningWeek.update(true)
          val pos = mc.currentPosition.coerceAtLeast(0L)
          _positionMs.value = pos
          val dur = mc.duration.takeIf { d -> d > 0L }
          if (dur != null && dur != _state.value.durationMs) {
            _state.update { it.copy(durationMs = dur) }
          }
          val effectiveDur = dur ?: _state.value.durationMs
          if (effectiveDur > 0L && (effectiveDur - pos <= PREFETCH_WINDOW_MS || (effectiveDur <= 32_000L && pos >= 2_500L))) {
            prefetchNextIfNeeded()
          }
          val nowElapsed = SystemClock.elapsedRealtime()
          val s = _state.value
          if (s.sleepTimerMinutes > 0 && s.sleepTimerEndElapsedMs > 0L && nowElapsed >= s.sleepTimerEndElapsedMs) {
            finishTimedSleep()
            break
          }
          if (nowElapsed - lastPersistElapsedMs >= PERIODIC_PERSIST_INTERVAL_MS) {
            persistPlaybackSnapshotAsync()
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
