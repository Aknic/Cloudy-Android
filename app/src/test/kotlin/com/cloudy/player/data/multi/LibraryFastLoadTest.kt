package com.cloudy.player.data.multi

import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.data.netease.NeteaseException
import com.cloudy.player.data.netease.Playlist
import com.cloudy.player.data.netease.PlaylistCreator
import com.cloudy.player.data.netease.SearchEntry
import com.cloudy.player.data.netease.SearchKind
import com.cloudy.player.data.netease.Track
import com.cloudy.player.data.netease.libraryPages
import com.cloudy.player.data.netease.searchEntry
import com.cloudy.player.ui.catalog.applyOptimisticCatalogChange
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.IOException

class LibraryFastLoadTest {

  @Test
  fun diskCacheRoundTripStripsHeavyTracksAndIsolatesByAccount() {
    val dir = File(System.getProperty("java.io.tmpdir"), "cloudy_lib_disk_${System.nanoTime()}")
    try {
      val cache1 = LibraryDiskCache(dir)
      val pl = Playlist(
        id = 1001L,
        name = "我的最爱",
        coverUrl = "https://p1.music.126.net/cover.jpg",
        trackCount = 42,
        creator = PlaylistCreator(userId = 888L, nickname = "Rien"),
        subscribed = false,
        tracks = listOf(Track(id = 1L, name = "Song 1")),
      )
      val album = SearchEntry(
        kind = SearchKind.ALBUM,
        id = 2002L,
        title = "Test Album",
        subtitle = "Artist A",
        image = "https://p1.music.126.net/alb.jpg",
      )
      val plKey = LibraryDiskCache.neteaseKey(888L, SearchKind.PLAYLIST)
      val albKey = LibraryDiskCache.neteaseKey(888L, SearchKind.ALBUM)
      cache1.write(plKey, listOf(pl.searchEntry()))
      cache1.write(albKey, listOf(album))

      // Fresh instance simulating cold start reads directly from disk.
      val cache2 = LibraryDiskCache(dir)
      val restoredPl = cache2.read(plKey)!!
      assertEquals(1, restoredPl.size)
      assertEquals("我的最爱", restoredPl.first().playlist?.name)
      assertEquals(42, restoredPl.first().playlist?.trackCount)
      assertTrue(restoredPl.first().playlist?.tracks.orEmpty().isEmpty())

      val restoredAlb = cache2.read(albKey)!!
      assertEquals(listOf(2002L), restoredAlb.map { it.id })
      assertEquals("Test Album", restoredAlb.first().title)

      // Different account key does not collide.
      assertNull(cache2.read(LibraryDiskCache.neteaseKey(999L, SearchKind.ALBUM)))

      cache2.clearPrefix("ncm_888_")
      assertNull(cache2.read(albKey))
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test
  fun libraryPagesStreamsProgressivelyRetriesTransientErrorsAndPreservesPartialPages() = runTest {
    val streamedSizes = mutableListOf<Int>()
    var page1Attempts = 0
    val loaded = libraryPages(
      limit = 2,
      id = { it },
      retryDelaysMs = longArrayOf(0L, 0L),
      onProgress = { partial -> streamedSizes += partial.size },
    ) { offset ->
      when (offset) {
        0 -> listOf(10L, 20L) to true
        2 -> {
          page1Attempts++
          if (page1Attempts == 1) throw IOException("transient glitch")
          listOf(30L, 40L) to true
        }
        else -> throw IOException("late page permanently unreachable")
      }
    }
    assertEquals(listOf(10L, 20L, 30L, 40L), loaded)
    assertEquals(2, page1Attempts)
    assertEquals(listOf(2, 4), streamedSizes)
  }

  @Test
  fun libraryPagesFailsFastOnAuthError301() = runTest {
    var attempts = 0
    try {
      libraryPages<Long>(
        limit = 100,
        id = { it },
        retryDelaysMs = longArrayOf(0L, 0L),
      ) {
        attempts++
        throw NeteaseException("请先登录", 301)
      }
      fail("Expected NeteaseException(301)")
    } catch (e: NeteaseException) {
      assertEquals(301, e.code)
      assertEquals(1, attempts)
    }
  }

  @Test
  fun optimisticCatalogUpdatesInsertAndRemoveImmediately() {
    val a1 = SearchEntry(SearchKind.ALBUM, 1L, "Album 1")
    val a2 = SearchEntry(SearchKind.ALBUM, 2L, "Album 2")
    val a3 = SearchEntry(SearchKind.ALBUM, 3L, "Album 3")

    // Saving a new album prepends it immediately without duplicating.
    val added = applyOptimisticCatalogChange(listOf(a1, a2), SearchKind.ALBUM, 3L, saved = true, entry = a3)
    assertEquals(listOf(3L, 1L, 2L), added.map { it.id })
    val deduped = applyOptimisticCatalogChange(added, SearchKind.ALBUM, 3L, saved = true, entry = a3)
    assertEquals(listOf(3L, 1L, 2L), deduped.map { it.id })

    // Unsaving removes it immediately.
    val removed = applyOptimisticCatalogChange(added, SearchKind.ALBUM, 2L, saved = false, entry = null)
    assertEquals(listOf(3L, 1L), removed.map { it.id })

    // Unsubscribing a playlist only removes subscribed playlists, never user-created ones.
    val created = Playlist(id = 10L, name = "自建", coverUrl = "", subscribed = false, platform = MusicPlatform.NETEASE).searchEntry()
    val subbed = Playlist(id = 20L, name = "收藏", coverUrl = "", subscribed = true, platform = MusicPlatform.NETEASE).searchEntry()
    val afterUnsub = applyOptimisticCatalogChange(listOf(created, subbed), SearchKind.PLAYLIST, 20L, saved = false, entry = null)
    assertEquals(listOf(10L), afterUnsub.map { it.id })
    val afterKeepCreated = applyOptimisticCatalogChange(listOf(created, subbed), SearchKind.PLAYLIST, 10L, saved = false, entry = null)
    assertEquals(listOf(10L, 20L), afterKeepCreated.map { it.id })
  }
}
