package com.cloudy.player.data.multi

import com.cloudy.player.data.netease.DeckPageId
import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.data.netease.Playlist
import com.cloudy.player.data.netease.Track

/** Stable multi-source cache key for a playlist across navigation and reloads. */
fun playlistCacheKey(playlist: Playlist): String = when {
  playlist.deckPage == DeckPageId.STYLE -> "deck:STYLE"
  else -> playlist.sourceKey
}

/** Single page (or initial load) returned by a platform playlist loader. */
data class PlaylistPageBatch(
  val detail: Playlist,
  val songs: List<Track> = detail.tracks,
  val nextPage: Int = 1,
  val hasMore: Boolean = false,
  val remainingTrackIds: List<Long> = emptyList(),
) {
  val playlistWithSongs: Playlist
    get() = if (detail.tracks === songs) detail else detail.copy(tracks = songs)
}

/** Cached snapshot of a playlist's metadata, accumulated pages, pagination cursor, and TTL stamp. */
data class PlaylistCacheEntry(
  val key: String,
  val detail: Playlist,
  val songs: List<Track>,
  val nextPage: Int = 1,
  val hasMore: Boolean = false,
  val remainingTrackIds: List<Long> = emptyList(),
  val updatedAtMillis: Long,
) {
  val playlistWithSongs: Playlist
    get() = if (detail.tracks === songs) detail else detail.copy(tracks = songs)
}

/**
 * Thread-safe in-memory LRU cache for playlist details & accumulated pagination state.
 * Supports synchronous reads on Compose frame 1, TTL freshness checks for SWR refresh,
 * page merging, and targeted invalidation on mutations or account switches.
 */
class PlaylistMemoryCache(
  private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
  private val ttlMillis: Long = DEFAULT_TTL_MILLIS,
  private val clock: () -> Long = System::currentTimeMillis,
) {
  init {
    require(maxEntries > 0) { "maxEntries must be positive" }
    require(ttlMillis >= 0L) { "ttlMillis must be non-negative" }
  }

  private val map = object : LinkedHashMap<String, PlaylistCacheEntry>(maxEntries + 1, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PlaylistCacheEntry>?): Boolean =
      size > maxEntries
  }

  @Synchronized
  fun get(key: String): PlaylistCacheEntry? = map[key]

  fun isFresh(entry: PlaylistCacheEntry, nowMillis: Long = clock()): Boolean {
    val age = nowMillis - entry.updatedAtMillis
    return age in 0L..ttlMillis
  }

  @Synchronized
  fun put(
    key: String,
    detail: Playlist,
    songs: List<Track> = detail.tracks,
    nextPage: Int = 1,
    hasMore: Boolean = false,
    remainingTrackIds: List<Long> = emptyList(),
    nowMillis: Long = clock(),
  ): PlaylistCacheEntry {
    val normalizedDetail = detail.copy(tracks = songs)
    val entry = PlaylistCacheEntry(
      key = key,
      detail = normalizedDetail,
      songs = songs,
      nextPage = nextPage,
      hasMore = hasMore,
      remainingTrackIds = remainingTrackIds,
      updatedAtMillis = nowMillis,
    )
    map[key] = entry
    return entry
  }

  @Synchronized
  fun appendPage(
    key: String,
    newSongs: List<Track>,
    nextPage: Int,
    hasMore: Boolean,
    remainingTrackIds: List<Long> = emptyList(),
    updatedDetail: Playlist? = null,
    nowMillis: Long = clock(),
  ): PlaylistCacheEntry? {
    val existing = map[key] ?: return null
    val merged = if (newSongs.isEmpty()) existing.songs else existing.songs + newSongs
    val base = updatedDetail ?: existing.detail
    val mergedDetail = base.copy(
      tracks = merged,
      trackCount = maxOf(base.trackCount, merged.size),
    )
    val updated = existing.copy(
      detail = mergedDetail,
      songs = merged,
      nextPage = nextPage,
      hasMore = hasMore,
      remainingTrackIds = remainingTrackIds,
      updatedAtMillis = nowMillis,
    )
    map[key] = updated
    return updated
  }

  @Synchronized
  fun update(
    key: String,
    transform: (PlaylistCacheEntry) -> PlaylistCacheEntry,
  ): PlaylistCacheEntry? {
    val existing = map[key] ?: return null
    val next = transform(existing)
    val normalized = next.copy(
      key = key,
      detail = next.detail.copy(tracks = next.songs),
    )
    map[key] = normalized
    return normalized
  }

  @Synchronized
  fun invalidate(key: String) {
    map.remove(key)
  }

  @Synchronized
  fun invalidateWhere(predicate: (String, PlaylistCacheEntry) -> Boolean) {
    val it = map.entries.iterator()
    while (it.hasNext()) {
      val (k, v) = it.next()
      if (predicate(k, v)) it.remove()
    }
  }

  @Synchronized
  fun invalidatePlatform(platform: MusicPlatform) {
    invalidateWhere { _, entry -> entry.detail.platform == platform }
  }

  @Synchronized
  fun invalidateLiked(platform: MusicPlatform) {
    invalidateWhere { _, entry -> entry.detail.platform == platform && entry.detail.specialType == 5 }
  }

  @Synchronized
  fun clear() {
    map.clear()
  }

  @Synchronized
  fun size(): Int = map.size

  companion object {
    const val DEFAULT_MAX_ENTRIES = 24
    const val DEFAULT_TTL_MILLIS = 8 * 60 * 1000L
  }
}
