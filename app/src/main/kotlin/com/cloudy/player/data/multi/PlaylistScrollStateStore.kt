package com.cloudy.player.data.multi

/** Scroll anchor captured from a playlist LazyColumn (global index including headers + pixel offset). */
data class PlaylistScrollPosition(
  val firstVisibleItemIndex: Int,
  val firstVisibleItemScrollOffset: Int,
)

/**
 * Safely clamps a saved global LazyColumn index against the current total item count
 * (headers + song rows), preventing IndexOutOfBounds when a playlist shrinks.
 */
fun safeRestoreIndex(savedIndex: Int, totalItemCount: Int): Int {
  if (totalItemCount <= 0) return 0
  return savedIndex.coerceIn(0, totalItemCount - 1)
}

/**
 * App-scoped LRU store holding per-playlist scroll anchors across sub-page navigation,
 * playlist exit/re-entry, and configuration changes.
 */
class PlaylistScrollStateStore(
  private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {
  init {
    require(maxEntries > 0) { "maxEntries must be positive" }
  }

  private val positions = object : LinkedHashMap<String, PlaylistScrollPosition>(maxEntries + 1, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PlaylistScrollPosition>?): Boolean =
      size > maxEntries
  }

  @Synchronized
  fun get(key: String): PlaylistScrollPosition? = positions[key]

  /**
   * Saves a scroll position ONLY when the playlist is ready and unfiltered.
   * Refuses writes while empty, loading, or filtered so a previously valid anchor is never
   * overwritten with (0, 0).
   */
  @Synchronized
  fun saveIfReady(
    key: String,
    index: Int,
    offset: Int,
    hasSongs: Boolean,
    isLoading: Boolean,
    isFiltered: Boolean = false,
  ): Boolean {
    if (key.isBlank() || !hasSongs || isLoading || isFiltered) return false
    if (index < 0 || offset < 0) return false
    positions[key] = PlaylistScrollPosition(
      firstVisibleItemIndex = index,
      firstVisibleItemScrollOffset = offset,
    )
    return true
  }

  @Synchronized
  fun remove(key: String) {
    positions.remove(key)
  }

  @Synchronized
  fun clearWhere(predicate: (String) -> Boolean) {
    val it = positions.entries.iterator()
    while (it.hasNext()) {
      if (predicate(it.next().key)) it.remove()
    }
  }

  @Synchronized
  fun clear() {
    positions.clear()
  }

  @Synchronized
  fun size(): Int = positions.size

  companion object {
    const val DEFAULT_MAX_ENTRIES = 48
  }
}
