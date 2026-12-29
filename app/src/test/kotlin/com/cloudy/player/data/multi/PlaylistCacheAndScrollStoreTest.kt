package com.cloudy.player.data.multi

import com.cloudy.player.data.netease.DeckPageId
import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.data.netease.Playlist
import com.cloudy.player.data.netease.Track
import org.junit.Assert.*
import org.junit.Test

class PlaylistCacheAndScrollStoreTest {

  private fun song(id: Long, platform: MusicPlatform = MusicPlatform.NETEASE): Track =
    Track(id = id, name = "Track #$id", platform = platform, sourceId = if (platform == MusicPlatform.NETEASE) "" else "src_$id")

  private fun playlist(
    id: Long,
    platform: MusicPlatform = MusicPlatform.NETEASE,
    sourceId: String = "",
    specialType: Int = 0,
    deckPage: DeckPageId? = null,
    tracks: List<Track> = emptyList(),
  ): Playlist = Playlist(
    id = id,
    name = "Playlist $id",
    coverUrl = "",
    trackCount = tracks.size,
    specialType = specialType,
    tracks = tracks,
    deckPage = deckPage,
    platform = platform,
    sourceId = sourceId,
  )

  @Test fun cacheKeyDistinguishesMultiSourceAndStabilizesStyleDeck() {
    val ncm = playlist(101L)
    val qq = playlist(-1L, platform = MusicPlatform.QQ, sourceId = "778899")
    val bili = playlist(-2L, platform = MusicPlatform.BILIBILI, sourceId = "fav:3344")
    val local = playlist(-3L, platform = MusicPlatform.LOCAL, sourceId = "agg_1")
    val styleEmpty = playlist(0L, deckPage = DeckPageId.STYLE)
    val styleFilled = playlist(0L, deckPage = DeckPageId.STYLE, tracks = listOf(song(1L), song(2L)))

    assertEquals("playlist:101", playlistCacheKey(ncm))
    assertEquals("qq:playlist:778899", playlistCacheKey(qq))
    assertEquals("bilibili:playlist:fav:3344", playlistCacheKey(bili))
    assertEquals("local:playlist:agg_1", playlistCacheKey(local))
    assertEquals("deck:STYLE", playlistCacheKey(styleEmpty))
    assertEquals(playlistCacheKey(styleEmpty), playlistCacheKey(styleFilled))
  }

  @Test fun playlistCacheEnforcesLruEvictionOrder() {
    var now = 1_000L
    val cache = PlaylistMemoryCache(maxEntries = 3, ttlMillis = 60_000L, clock = { now })

    cache.put("p1", playlist(1), listOf(song(1)))
    cache.put("p2", playlist(2), listOf(song(2)))
    cache.put("p3", playlist(3), listOf(song(3)))
    assertEquals(3, cache.size())

    // Touch p1 so p2 becomes least-recently-used.
    assertNotNull(cache.get("p1"))
    cache.put("p4", playlist(4), listOf(song(4)))

    assertEquals(3, cache.size())
    assertNotNull(cache.get("p1"))
    assertNull(cache.get("p2"))
    assertNotNull(cache.get("p3"))
    assertNotNull(cache.get("p4"))
  }

  @Test fun playlistCacheTtlFreshnessAndPaginationAppend() {
    var now = 10_000L
    val cache = PlaylistMemoryCache(maxEntries = 10, ttlMillis = 5_000L, clock = { now })

    val page1 = listOf(song(1), song(2))
    val initial = cache.put(
      key = "playlist:99",
      detail = playlist(99, tracks = page1).copy(trackCount = 6),
      songs = page1,
      nextPage = 2,
      hasMore = true,
      remainingTrackIds = listOf(3L, 4L, 5L, 6L),
    )
    assertTrue(cache.isFresh(initial))

    now += 4_999L
    assertTrue(cache.isFresh(initial))
    now += 2L
    assertFalse(cache.isFresh(initial))

    // Append page 2 (including a duplicate song ID to ensure intentional duplicates aren't dropped)
    val page2 = listOf(song(3), song(4))
    val afterPage2 = cache.appendPage(
      key = "playlist:99",
      newSongs = page2,
      nextPage = 3,
      hasMore = true,
      remainingTrackIds = listOf(5L, 6L),
    )
    assertNotNull(afterPage2)
    assertEquals(listOf(1L, 2L, 3L, 4L), afterPage2!!.songs.map { it.id })
    assertEquals(3, afterPage2.nextPage)
    assertTrue(afterPage2.hasMore)
    assertEquals(listOf(5L, 6L), afterPage2.remainingTrackIds)
    assertTrue(cache.isFresh(afterPage2))

    // Append final page 3
    val afterPage3 = cache.appendPage(
      key = "playlist:99",
      newSongs = listOf(song(5), song(6)),
      nextPage = 4,
      hasMore = false,
      remainingTrackIds = emptyList(),
    )
    assertNotNull(afterPage3)
    assertEquals(6, afterPage3!!.songs.size)
    assertFalse(afterPage3.hasMore)
    assertEquals(6, afterPage3.playlistWithSongs.tracks.size)
  }

  @Test fun playlistCacheInvalidationAndInPlaceUpdate() {
    val cache = PlaylistMemoryCache(maxEntries = 10)
    cache.put("playlist:1", playlist(1, specialType = 5), listOf(song(1), song(2)), nextPage = 2, hasMore = true)
    cache.put("playlist:2", playlist(2, specialType = 0), listOf(song(3)))
    cache.put("qq:playlist:9", playlist(-9, platform = MusicPlatform.QQ, sourceId = "9", specialType = 5), listOf(song(9, MusicPlatform.QQ)))

    // In-place update preserves pagination state.
    val edited = cache.update("playlist:1") { entry ->
      val remaining = entry.songs.filterNot { it.id == 1L }
      entry.copy(songs = remaining, detail = entry.detail.copy(name = "Renamed"))
    }
    assertEquals("Renamed", edited?.detail?.name)
    assertEquals(listOf(2L), edited?.songs?.map { it.id })
    assertEquals(2, edited?.nextPage)
    assertTrue(edited?.hasMore == true)

    // Invalidating liked playlist only drops specialType == 5 on the matching platform.
    cache.invalidateLiked(MusicPlatform.NETEASE)
    assertNull(cache.get("playlist:1"))
    assertNotNull(cache.get("playlist:2"))
    assertNotNull(cache.get("qq:playlist:9"))

    cache.invalidatePlatform(MusicPlatform.QQ)
    assertNull(cache.get("qq:playlist:9"))
    assertNotNull(cache.get("playlist:2"))
  }

  @Test fun scrollStoreGuardsAgainstEmptyLoadingAndFilteredOverwrites() {
    val store = PlaylistScrollStateStore(maxEntries = 4)

    // Valid write succeeds
    assertTrue(store.saveIfReady("playlist:10", index = 42, offset = 128, hasSongs = true, isLoading = false))
    assertEquals(PlaylistScrollPosition(42, 128), store.get("playlist:10"))

    // Fast back during empty list, loading, or filtered search must NOT overwrite saved (42, 128) with (0, 0).
    assertFalse(store.saveIfReady("playlist:10", index = 0, offset = 0, hasSongs = false, isLoading = false))
    assertFalse(store.saveIfReady("playlist:10", index = 0, offset = 0, hasSongs = true, isLoading = true))
    assertFalse(store.saveIfReady("playlist:10", index = 3, offset = 10, hasSongs = true, isLoading = false, isFiltered = true))
    assertFalse(store.saveIfReady("playlist:10", index = -1, offset = 0, hasSongs = true, isLoading = false))
    assertEquals(PlaylistScrollPosition(42, 128), store.get("playlist:10"))

    // Explicit remove (e.g. sort order switched) clears the saved anchor cleanly.
    store.remove("playlist:10")
    assertNull(store.get("playlist:10"))
  }

  @Test fun scrollStoreEnforcesLruAndSafeRestoreClamping() {
    val store = PlaylistScrollStateStore(maxEntries = 3)
    store.saveIfReady("a", 10, 5, hasSongs = true, isLoading = false)
    store.saveIfReady("b", 20, 15, hasSongs = true, isLoading = false)
    store.saveIfReady("c", 30, 25, hasSongs = true, isLoading = false)

    // Promote "a" so "b" is evicted next.
    assertEquals(PlaylistScrollPosition(10, 5), store.get("a"))
    store.saveIfReady("d", 40, 35, hasSongs = true, isLoading = false)

    assertEquals(3, store.size())
    assertNotNull(store.get("a"))
    assertNull(store.get("b"))
    assertNotNull(store.get("c"))
    assertNotNull(store.get("d"))

    // Playlist shrank from 120 songs (+2 headers = 122) to 80 songs (+2 headers = 82):
    assertEquals(81, safeRestoreIndex(savedIndex = 120, totalItemCount = 82))
    assertEquals(42, safeRestoreIndex(savedIndex = 42, totalItemCount = 82))
    assertEquals(0, safeRestoreIndex(savedIndex = -5, totalItemCount = 82))
    assertEquals(0, safeRestoreIndex(savedIndex = 50, totalItemCount = 0))
  }
}
