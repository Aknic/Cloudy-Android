package com.cloudy.player.ui.search

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.cloudy.player.data.multi.SearchSourceFilter
import com.cloudy.player.data.netease.*

internal fun recentQueries(history: List<String>, raw: String): List<String> {
  val q = raw.trim()
  if (q.isEmpty()) return history
  return (listOf(q) + history.filterNot { it.equals(q, ignoreCase = true) }).take(20)
}

internal class ResultList {
  var page by mutableStateOf<SearchPage?>(null)
  val scroll = LazyListState()
  var ended by mutableStateOf(false)
  fun receive(offset: Int, data: SearchPage) {
    if (offset != (page?.size ?: 0)) return
    val combined = page?.append(data) ?: data
    page = combined
    ended = data.size == 0 || combined.size >= combined.total
  }
}

// Keep search results and scroll positions across the app's tab, source filter, and playlist transitions.
internal class SearchState {
  var field by mutableStateOf(TextFieldValue())
  var submitted by mutableStateOf("")
  var kind by mutableStateOf(SearchKind.SONG)
  var sourceFilter by mutableStateOf(SearchSourceFilter.ALL)
  var detail by mutableStateOf<SearchEntry?>(null)
  val results = mutableMapOf<Pair<SearchSourceFilter, SearchKind>, ResultList>()
  var detailResults by mutableStateOf(ResultList())

  fun edit(value: TextFieldValue) {
    if (field.text != value.text) {
      submitted = ""
      detail = null
      results.clear()
      detailResults = ResultList()
    }
    field = value
  }

  fun submit(query: String) {
    val q = query.trim()
    if (q.isEmpty()) return
    if (submitted != q) {
      results.clear()
      kind = SearchKind.SONG
    }
    field = TextFieldValue(q, TextRange(q.length))
    submitted = q
    detail = null
  }

  fun show(entry: SearchEntry) {
    detailResults = ResultList()
    detail = entry
  }
}
