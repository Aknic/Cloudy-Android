package com.cloudy.player.data.netease

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class LibraryPagingTest {
  @Test fun albumsAndArtistsUseTheirOwnPageSize() = runTest {
    for ((kind, step) in listOf(SearchKind.ALBUM to 100, SearchKind.ARTIST to 50)) {
      val requested = mutableListOf<Int>()
      val rows = libraryPages<Long>(subscriptionLimit(kind), id = {it}) { offset ->
        requested += offset
        when (offset) {
          0 -> listOf(4L, 5L) to true
          step -> listOf(5L, 3L) to true
          else -> listOf(2L) to false
        }
      }
      assertEquals(listOf(0, step, step * 2), requested)
      assertEquals(listOf(4L, 5L, 3L, 2L), rows)
    }
  }
  @Test fun emptyOrRepeatedPagesTerminate() = runTest {
    for (last in listOf(emptyList(), listOf(9L))) {
      var calls = 0
      val rows = libraryPages<Long>(100, id = {it}) {
        check(++calls <= 2)
        (if (it == 0) listOf(9L) else last) to true
      }
      assertEquals(listOf(9L), rows)
    }
  }
  @Test fun playlistSafetyLimit() = runTest {
    val items = libraryPages<Long>(200, maxPages = 25, id = {it}) { listOf(it + 1L) to true }
    assertEquals(25, items.size)
    assertEquals(4801L,items.last())
  }
}
