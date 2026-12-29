package com.cloudy.player.ui

import com.cloudy.player.data.netease.SearchEntry
import com.cloudy.player.data.netease.SearchKind
import com.cloudy.player.ui.catalog.CatalogPage
import com.cloudy.player.ui.catalog.openCatalogPage
import org.junit.Assert.*
import org.junit.Test

class CatalogNavigationTest {
  private val album = SearchEntry(SearchKind.ALBUM, 10, "Album")
  private val artist = SearchEntry(SearchKind.ARTIST, 10, "Artist")

  @Test fun nestedPagesPreserveTheArtistTabAndPlayerOrigin() {
    val stack = mutableListOf<CatalogPage>()
    stack.openCatalogPage(artist, true)
    stack.first().tab = 2
    stack.openCatalogPage(album, false)
    stack.openCatalogPage(album.copy(title = "Same album"), false)
    assertEquals(2, stack.size)
    assertEquals(2, stack.last().depth)
    assertFalse(requireNotNull(stack.removeLastOrNull()).fromPlayer)
    assertEquals(2, stack.last().tab)
    assertTrue(requireNotNull(stack.removeLastOrNull()).fromPlayer)
  }

  @Test fun playerCanReopenTheUnderlyingAlbum() {
    val stack = mutableListOf<CatalogPage>()
    stack.openCatalogPage(album, false)
    stack.first().expanded = true
    stack.openCatalogPage(album, true)
    assertTrue(requireNotNull(stack.removeLastOrNull()).fromPlayer)
    assertFalse(stack.last().fromPlayer)
    assertTrue(stack.last().expanded)
  }
}
