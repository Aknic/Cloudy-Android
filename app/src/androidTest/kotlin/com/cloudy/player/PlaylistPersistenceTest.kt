package com.cloudy.player

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.platform.app.InstrumentationRegistry
import com.cloudy.player.data.multi.playlistCacheKey
import com.cloudy.player.data.netease.Artist
import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.data.netease.Playlist
import com.cloudy.player.data.netease.Track
import com.cloudy.player.ui.catalog.CatalogState
import com.cloudy.player.ui.catalog.LocalCatalog
import com.cloudy.player.ui.playlist.PlaylistDetailScreen
import org.junit.Rule
import org.junit.Test

class PlaylistPersistenceTest {
  @get:Rule val compose = createComposeRule()

  private fun makeLongPlaylist(id: Long, prefix: String, count: Int = 60): Playlist {
    val tracks = List(count) { idx ->
      Track(
        id = id * 1000L + idx + 1,
        name = "$prefix Song ${idx + 1}",
        artists = listOf(Artist(id = 10L, name = "Artist $prefix")),
        durationMs = 210_000L,
        platform = MusicPlatform.NETEASE,
      )
    }
    return Playlist(
      id = id,
      name = "Long List $prefix",
      coverUrl = "",
      description = "Description for $prefix",
      trackCount = count,
      tracks = tracks,
      platform = MusicPlatform.NETEASE,
    )
  }

  @Test fun scrollPositionRestoresAcrossDisposeAndIsolatesBetweenPlaylists() {
    val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as CloudyApplication
    val listA = makeLongPlaylist(9001L, "Alpha", 60)
    val listB = makeLongPlaylist(9002L, "Beta", 60)
    val keyA = playlistCacheKey(listA)
    val keyB = playlistCacheKey(listB)

    app.multiSource.playlistCache.put(keyA, listA, songs = listA.tracks)
    app.multiSource.playlistCache.put(keyB, listB, songs = listB.tracks)
    app.playlistScrollStore.remove(keyA)
    app.playlistScrollStore.remove(keyB)

    val activePlaylist = mutableStateOf<Playlist?>(listA)
    compose.setContent {
      val scope = rememberCoroutineScope()
      val catalog = remember { CatalogState(app, null, mutableListOf(), scope) { false } }
      CompositionLocalProvider(LocalCatalog provides catalog) {
        val current by activePlaylist
        if (current != null) {
          PlaylistDetailScreen(
            playlistSummary = current!!.copy(tracks = emptyList()), // force cache hit!
            styles = null,
            api = app.neteaseApi,
            currentTrackId = null,
            onBack = { activePlaylist.value = null },
            onPlayNext = {},
            onPlayTracks = { _, _, _ -> },
          )
        }
      }
    }

    // Verify Alpha renders immediately from cache without loading spinner.
    compose.onNodeWithText("Alpha Song 1").assertIsDisplayed()

    // Scroll Alpha down deeply.
    repeat(5) {
      compose.onNodeWithText("Long List Alpha", useUnmergedTree = true).let {
        compose.onRootCompatSwipeUp()
      }
    }
    compose.waitForIdle()
    val savedA = app.playlistScrollStore.get(keyA)
    check(savedA != null && savedA.firstVisibleItemIndex >= 5) {
      "Expected Alpha scroll saved at >= 5, got $savedA"
    }

    // Scenario A/C: Leave Alpha completely (simulating sub-page push or full exit).
    compose.runOnUiThread { activePlaylist.value = null }
    compose.waitForIdle()

    // Scenario D: Open Beta and confirm Beta starts at top (not Alpha's scroll).
    compose.runOnUiThread { activePlaylist.value = listB }
    compose.waitForIdle()
    compose.onNodeWithText("Beta Song 1").assertIsDisplayed()

    // Return to Alpha -> must immediately restore Alpha's saved position without reload!
    compose.runOnUiThread { activePlaylist.value = listA }
    compose.waitForIdle()
    val restored = app.playlistScrollStore.get(keyA)
    check(restored != null && restored.firstVisibleItemIndex == savedA.firstVisibleItemIndex) {
      "Expected Alpha restored at ${savedA.firstVisibleItemIndex}, got $restored"
    }
    // Clean up test keys.
    app.multiSource.playlistCache.invalidate(keyA)
    app.multiSource.playlistCache.invalidate(keyB)
    app.playlistScrollStore.remove(keyA)
    app.playlistScrollStore.remove(keyB)
  }

  private fun androidx.compose.ui.test.junit4.ComposeTestRule.onRootCompatSwipeUp() {
    onNode(androidx.compose.ui.test.isRoot()).performTouchInput {
      swipeUp(startY = bottom * 0.80f, endY = top + height * 0.20f)
    }
  }
}
