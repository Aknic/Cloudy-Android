package com.cloudy.player

import androidx.test.platform.app.InstrumentationRegistry
import com.cloudy.player.data.netease.*
import com.cloudy.player.ui.catalog.CatalogState
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assume.assumeTrue

/** Opt-in test against a connected account. Never resolve audio or edit a collection. */
class QqReadOnlyTest {
  @Test fun likedTrackMetadata() {
    assumeTrue(InstrumentationRegistry.getArguments().getString("qqReadOnly") == "true")
    val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as CloudyApplication
    val owner = checkNotNull(app.multiAccountStore.qqAccount.value).accountId
    runBlocking {
      val list = app.multiSource.getQqCollection(SearchKind.PLAYLIST, false).first { it.playlist?.specialType == 5 }
      val track = app.multiSource.getPlaylistDetail(checkNotNull(list.playlist)).tracks.first { it.sourceArtistIds.size == 1 }
      check(app.qqMusicApi.isLiked(track, owner) == true)
      val catalog = CatalogState(app, null, mutableListOf(), this) { false }
      catalog.artists(track)
      val artist = catalog.pages.single().entry
      check(artist.platform == MusicPlatform.QQ && artist.sourceId == track.sourceArtistIds.single())
      check(app.multiSource.getCatalogProfile(artist).songs.isNotEmpty())
      val number = app.qqMusicApi.songNumericId(track)
      val hot = app.qqMusicApi.comments(number, true, 1, 0, "")
      val latest = app.qqMusicApi.comments(number, false, 1, 0, "")
      check(hot.rows.isNotEmpty() || latest.rows.isNotEmpty())
      if (latest.cursor.isNotBlank()) {
        val next = app.qqMusicApi.comments(number, false, 1, 1, latest.cursor)
        check(next.rows != latest.rows)
      }
    }
  }
}
