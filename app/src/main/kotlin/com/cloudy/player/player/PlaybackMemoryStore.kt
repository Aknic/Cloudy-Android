package com.cloudy.player.player

import com.cloudy.player.data.netease.Track
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

internal const val MAX_PERSISTED_QUEUE = 400
internal const val MAX_TRACK_POSITIONS = 200
internal const val LONG_TRACK_RESUME_MIN_DURATION_MS = 8 * 60_000L
internal const val NEAR_END_RESET_THRESHOLD_MS = 2_500L

@Serializable
data class SavedTrackProgress(
  val positionMs: Long = 0L,
  val durationMs: Long = 0L,
  val updatedAtMs: Long = 0L,
)

@Serializable
data class PlaybackMemorySnapshot(
  val version: Int = 1,
  val queue: List<Track> = emptyList(),
  val currentIndex: Int = -1,
  val queueSource: String? = null,
  val positionMs: Long = 0L,
  val durationMs: Long = 0L,
  val playMode: String = PlayMode.REPEAT_ALL.name,
  val nextRequested: Boolean = false,
  val trackPositions: Map<String, SavedTrackProgress> = emptyMap(),
  val updatedAtMs: Long = 0L,
) {
  fun resolvedPlayMode(): PlayMode =
    PlayMode.entries.firstOrNull { it.name == playMode } ?: PlayMode.REPEAT_ALL
}

/**
 * Slices a large queue into a contiguous window centered around [currentIndex] so huge
 * playlists persist instantaneously without losing the surrounding context.
 */
internal fun trimQueueWindow(
  queue: List<Track>,
  currentIndex: Int,
  maxSize: Int = MAX_PERSISTED_QUEUE,
): Pair<List<Track>, Int> {
  if (queue.isEmpty() || currentIndex !in queue.indices) return emptyList<Track>() to -1
  if (queue.size <= maxSize) return queue to currentIndex
  val half = maxSize / 2
  val start = (currentIndex - half).coerceIn(0, queue.size - maxSize)
  return queue.subList(start, start + maxSize).toList() to (currentIndex - start)
}

/**
 * Sanitizes a persisted playback position so finished tracks reset cleanly to 0 while
 * mid-track positions stay exact to the millisecond.
 */
internal fun sanitizeSavedPosition(positionMs: Long, durationMs: Long): Long {
  val clamped = positionMs.coerceAtLeast(0L)
  if (durationMs > 10_000L && clamped >= durationMs - NEAR_END_RESET_THRESHOLD_MS) return 0L
  return if (durationMs > 0L) clamped.coerceAtMost(durationMs) else clamped
}

/**
 * Maintains an LRU map of recently heard tracks and their playback positions.
 * Clears a track's entry once it finishes naturally so replaying starts from 0:00.
 */
internal fun updateTrackPositions(
  existing: Map<String, SavedTrackProgress>,
  trackKey: String,
  positionMs: Long,
  durationMs: Long,
  ended: Boolean,
  nowMs: Long,
  maxEntries: Int = MAX_TRACK_POSITIONS,
): Map<String, SavedTrackProgress> {
  if (trackKey.isBlank()) return existing
  val nearEnd = durationMs > 10_000L && positionMs >= durationMs - 5_000L
  if (ended || nearEnd) {
    if (trackKey !in existing) return existing
    return LinkedHashMap(existing).apply { remove(trackKey) }
  }
  if (positionMs < 5_000L) return existing
  val next = LinkedHashMap<String, SavedTrackProgress>(existing.size + 1)
  existing.forEach { (k, v) -> if (k != trackKey) next[k] = v }
  next[trackKey] = SavedTrackProgress(
    positionMs = if (durationMs > 0L) positionMs.coerceIn(0L, durationMs) else positionMs,
    durationMs = durationMs.coerceAtLeast(0L),
    updatedAtMs = nowMs,
  )
  while (next.size > maxEntries) {
    val oldest = next.entries.minByOrNull { it.value.updatedAtMs }?.key ?: break
    next.remove(oldest)
  }
  return next
}

/**
 * For long-form audio (e.g. podcasts / Bilibili mixes >= 8 minutes), automatically resumes
 * from the remembered mid-track position when selected again in a later session.
 */
internal fun resolveLongTrackResumePosition(
  trackKey: String,
  durationMs: Long,
  trackPositions: Map<String, SavedTrackProgress>,
): Long {
  val saved = trackPositions[trackKey] ?: return 0L
  val effectiveDur = durationMs.takeIf { it > 0L } ?: saved.durationMs
  if (effectiveDur < LONG_TRACK_RESUME_MIN_DURATION_MS) return 0L
  val pos = saved.positionMs
  if (pos < 15_000L || pos >= effectiveDur - 15_000L) return 0L
  return pos
}

/**
 * Atomic JSON store for playback queue, active track, exact progress, play mode,
 * and per-track resume positions across app restarts and process kills.
 */
internal class PlaybackMemoryStore(private val file: File) {
  private val lock = Any()
  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    coerceInputValues = true
  }

  fun load(): PlaybackMemorySnapshot? = synchronized(lock) {
    if (!file.isFile) return@synchronized null
    val raw = runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
      ?: return@synchronized null
    val parsed = runCatching { json.decodeFromString<PlaybackMemorySnapshot>(raw) }.getOrNull()
      ?: return@synchronized null
    val validIdx = parsed.currentIndex.takeIf { it in parsed.queue.indices } ?: -1
    if (validIdx < 0) {
      return@synchronized parsed.copy(
        queue = emptyList(),
        currentIndex = -1,
        positionMs = 0L,
        durationMs = 0L,
        nextRequested = false,
      )
    }
    val track = parsed.queue[validIdx]
    val effectiveDur = parsed.durationMs.takeIf { it > 0L } ?: track.durationMs.coerceAtLeast(0L)
    parsed.copy(
      currentIndex = validIdx,
      positionMs = sanitizeSavedPosition(parsed.positionMs, effectiveDur),
      durationMs = effectiveDur,
    )
  }

  fun save(snapshot: PlaybackMemorySnapshot) = synchronized(lock) {
    runCatching {
      file.parentFile?.mkdirs()
      val (trimmedQueue, trimmedIndex) = trimQueueWindow(snapshot.queue, snapshot.currentIndex)
      val payload = snapshot.copy(
        queue = trimmedQueue,
        currentIndex = trimmedIndex,
      )
      val encoded = json.encodeToString(PlaybackMemorySnapshot.serializer(), payload)
      val tmp = File(file.parentFile, "${file.name}.tmp")
      tmp.writeText(encoded)
      if (!tmp.renameTo(file)) {
        file.writeText(encoded)
        tmp.delete()
      }
    }
  }
}
