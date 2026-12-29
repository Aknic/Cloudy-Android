package com.cloudy.player.ui

import androidx.compose.ui.text.input.TextFieldValue
import com.cloudy.player.data.netease.*
import com.cloudy.player.ui.search.*
import com.cloudy.player.ui.visual.preferredRate
import org.junit.Assert.*
import org.junit.Test

class SearchAndRateTest {
  @Test fun historyUsesTrimmedLatestFirstAndCapsAtTwenty() {
    val history = (1..22).fold(listOf<String>()) { h, i -> recentQueries(h, "song $i") }
    assertEquals(20, history.size)
    assertEquals("song 3", history.last())
    val moved = recentQueries(history, "  Song 5 ")
    assertEquals("Song 5", moved.first())
    assertFalse("song 5" in moved)
    assertEquals(moved, recentQueries(moved, " "))
    assertEquals("塞壬", recentQueries(moved, " 塞壬 ").first())
  }

  @Test fun editingDoesNotReuseSubmittedResults() {
    val state = SearchState()
    state.submit("塞壬")
    state.kind = SearchKind.ALBUM
    state.results[state.sourceFilter to state.kind] = ResultList()
    state.show(SearchEntry(SearchKind.ALBUM, 12, "OST"))
    state.edit(TextFieldValue("塞壬唱片"))
    assertTrue(state.submitted.isEmpty())
    assertTrue(state.results.isEmpty())
    assertNull(state.detail)
    state.submit("塞壬唱片")
    assertEquals(SearchKind.SONG, state.kind)
    assertEquals("塞壬唱片", state.submitted)
  }

  @Test fun pagesKeepServerTotalAndRejectWrongOffsets() {
    val list = ResultList()
    list.receive(0, SearchPage(songs = listOf(Track(1)), total = 2))
    assertFalse(list.ended)
    list.receive(0, SearchPage(songs = listOf(Track(4))))
    list.receive(1, SearchPage(songs = listOf(Track(2))))
    assertTrue(list.ended)
    assertEquals(2, list.page?.total)
    assertEquals(listOf(1L, 2L), list.page?.songs?.map { it.id })
  }

  @Test fun sixSearchCategoriesMatchCloudyOrder() {
    assertEquals(listOf(1, 100, 10, 1000, 1002, 1009), SearchKind.entries.map { it.code })
    val playlist = Playlist(15, "OST", "", trackCount = 42)
    assertEquals(playlist, playlist.searchEntry().playlist)
  }

  @Test fun flexibleVoteAndFallbackUseNativeRatesWhenAvailable() {
    val modes = listOf(15f, 120f)
    assertEquals(90f, preferredRate(modes, true, flexible = true), 0f)
    assertEquals(120f, preferredRate(modes, true, flexible = false), 0f)
    assertEquals(89.97f, preferredRate(modes + 89.97f, true, flexible = true), 0f)
    assertEquals(60f, preferredRate(listOf(60f), true, flexible = true), 0f)
    assertEquals(120f, preferredRate(modes, false, flexible = true), 0f)
  }
}
