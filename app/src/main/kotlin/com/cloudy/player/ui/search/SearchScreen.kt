package com.cloudy.player.ui.search

import androidx.activity.compose.BackHandler
import com.cloudy.player.ui.catalog.LocalCatalog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cloudy.player.data.multi.MultiSourceRepository
import com.cloudy.player.data.netease.*
import com.cloudy.player.ui.visual.*
import com.cloudy.player.ui.mochi.canScrollAny
import com.cloudy.player.ui.mochi.cloudyShortListBounce
import com.cloudy.player.ui.mochi.mochiListBehavior
import com.cloudy.player.ui.mochi.rememberCloudyOverscrollEffect
import androidx.compose.foundation.lazy.rememberLazyListState
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

@Composable
internal fun SearchScreen(
  state: SearchState,
  session: SessionStore,
  userId: Long?,
  active: Boolean,
  api: NeteaseApi,
  multiSource: MultiSourceRepository,
  currentTrackId: Long?,
  onPlayNext: (Track) -> Unit,
  onPlayTracks: (List<Track>, Int) -> Unit,
  onOpenPlaylist: (Playlist) -> Unit,
) {
  val catalog = LocalCatalog.current
  val focus = LocalFocusManager.current
  val q = state.field.text.trim()
  var history by remember(userId) { mutableStateOf(session.searchHistory(userId)) }
  fun save(entries: List<String>) {
    history = entries
    session.saveSearchHistory(userId, entries)
  }
  fun submit(query: String) {
    if (query.isBlank()) return
    focus.clearFocus()
    save(recentQueries(history, query))
    state.submit(query)
  }
  fun open(entry: SearchEntry) {
    focus.clearFocus()
    if (state.submitted.isEmpty()) save(recentQueries(history, q))
    when {
      entry.kind == SearchKind.SONG && entry.id == 0L -> submit(entry.title)
      entry.kind == SearchKind.ALBUM || entry.kind == SearchKind.ARTIST -> catalog.open(entry)
      entry.kind == SearchKind.PLAYLIST -> entry.playlist?.let(onOpenPlaylist)
      else -> state.show(entry)
    }
  }
  val showingResults = state.submitted.isNotEmpty() || state.detail != null
  fun back() {
    if (state.detail != null) state.detail = null else state.edit(TextFieldValue())
    focus.clearFocus()
  }
  BackHandler(enabled = active && (showingResults || q.isNotEmpty())) { back() }

  Column(Modifier.fillMaxSize().imePadding().padding(top = 4.dp)) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
      if (showingResults) MochiIconButton(onClick = ::back, size = 36.dp, style = MochiButtonStyle.Text) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", Modifier.size(21.dp))
      }
      GlassSurface(Modifier.weight(1f), corner = 20.dp, elevation = 0.dp) {
        val colors = MaterialTheme.colorScheme
        BasicTextField(
          value = state.field, onValueChange = state::edit,
          textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
          cursorBrush = SolidColor(colors.primary), singleLine = true,
          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
          keyboardActions = KeyboardActions(onSearch = { submit(q) }),
          modifier = Modifier.fillMaxWidth(),
          decorationBox = { field ->
            Row(Modifier.fillMaxWidth().heightIn(min = 38.dp).padding(start = 4.dp, end = 4.dp),
              verticalAlignment = Alignment.CenterVertically) {
              MochiIconButton(onClick = { submit(q) }, size = 34.dp, style = MochiButtonStyle.Text) {
                Icon(Icons.Rounded.Search, "搜索", Modifier.size(19.dp), tint = colors.onSurfaceVariant)
              }
              Box(Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 5.dp)) {
                if (state.field.text.isEmpty()) Text("歌曲、歌手、专辑或歌单", maxLines = 1,
                  overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                  color = colors.onSurfaceVariant)
                field()
              }
              if (state.field.text.isNotEmpty()) MochiIconButton(size = 34.dp, style = MochiButtonStyle.Text,
                onClick = { state.edit(TextFieldValue()) }) {
                Icon(Icons.Rounded.Clear, "清空输入", Modifier.size(18.dp))
              }
            }
          },
        )
      }
    }
    Spacer(Modifier.height(8.dp))
    when {
      showingResults -> SearchResults(state, api, multiSource, userId, active, currentTrackId, onPlayNext, onPlayTracks, ::open)
      q.isEmpty() -> SearchHistory(history, ::save, ::submit)
      else -> Suggestions(q, api, multiSource, { submit(q) }, ::open) { songs, index ->
        focus.clearFocus()
        save(recentQueries(history, q))
        onPlayTracks(songs, index)
      }
    }
  }
}

@Composable
private fun SearchHistory(history: List<String>, save: (List<String>) -> Unit, submit: (String) -> Unit) {
  var confirm by remember { mutableStateOf(false) }
  val bottom = LocalBottomContentPadding.current
  val listState = rememberLazyListState()
  val overscroll = rememberCloudyOverscrollEffect()
  LazyColumn(
    state = listState,
    overscrollEffect = overscroll,
    flingBehavior = MochiScrollDefaults.flingBehavior(),
    modifier = Modifier
      .fillMaxSize()
      .padding(horizontal = 14.dp)
      .cloudyShortListBounce(overscroll, listState::canScrollAny)
      .mochiListBehavior(listState, velocityBlur = false),
    contentPadding = PaddingValues(bottom = bottom + 20.dp),
  ) {
    item {
      Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("搜索历史", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (history.isNotEmpty()) MochiButton(onClick = { confirm = true }, style = MochiButtonStyle.Text) {
          Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(17.dp))
          Text(" 清空")
        }
      }
    }
    if (history.isEmpty()) item {
      Text("暂无搜索记录", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    items(history, key = { it }) { word ->
      Row(Modifier.fillMaxWidth().clickable { submit(word) }.heightIn(min = 45.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.History, null, Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(word, Modifier.weight(1f).padding(horizontal = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        MochiIconButton(onClick = { save(history - word) }, size = 38.dp, style = MochiButtonStyle.Text) {
          Icon(Icons.Rounded.Close, "删除记录 $word", Modifier.size(16.dp))
        }
      }
    }
  }
  CloudyGrowDialog(confirm, { confirm = false }) {
    GlassSurface(Modifier.fillMaxWidth(0.86f), place = GlassPlace.DIALOG, source = LocalWindowScene.current) {
      Column(Modifier.padding(20.dp)) {
        Text("清空搜索历史？", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          MochiButton(onClick = { confirm = false }, style = MochiButtonStyle.Text) { Text("取消") }
          MochiButton(onClick = { confirm = false; save(emptyList()) }, style = MochiButtonStyle.Tonal) { Text("清空") }
        }
      }
    }
  }
}

@Composable
private fun Suggestions(
  q: String,
  api: NeteaseApi,
  multiSource: MultiSourceRepository,
  submit: () -> Unit,
  open: (SearchEntry) -> Unit,
  play: (List<Track>, Int) -> Unit,
) {
  var suggestions by remember(q) { mutableStateOf(SearchPage()) }
  val bottom = LocalBottomContentPadding.current
  LaunchedEffect(q) {
    delay(225)
    val page = runCatching { multiSource.getSuggestions(q) }.getOrDefault(SearchPage())
    ensureActive()
    suggestions = page
    if (page.entries.none { it.kind == SearchKind.ARTIST }) {
      val artist = runCatching { multiSource.search(q, SearchKind.ARTIST, com.cloudy.player.data.multi.SearchSourceFilter.ALL, limit = 3) }.getOrNull()
      ensureActive()
      if (artist != null) suggestions = page.copy(entries = artist.entries.take(1) + page.entries)
    }
  }
  val sugState = rememberLazyListState()
  val sugOverscroll = rememberCloudyOverscrollEffect()
  LazyColumn(
    state = sugState,
    overscrollEffect = sugOverscroll,
    flingBehavior = MochiScrollDefaults.flingBehavior(),
    modifier = Modifier
      .fillMaxSize()
      .padding(horizontal = 10.dp)
      .cloudyShortListBounce(sugOverscroll, sugState::canScrollAny),
    contentPadding = PaddingValues(bottom = bottom + 16.dp),
  ) {
    item {
      GlassSurface(Modifier.fillMaxWidth().popIn(fromTop = true), corner = 20.dp, elevation = 2.dp) {
        Column(Modifier.padding(6.dp)) {
          Row(Modifier.fillMaxWidth().clip(CircleShape)
            .background(MaterialTheme.colorScheme.onSurface.copy(0.065f)).clickable(onClick = submit)
            .padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, null, Modifier.size(18.dp))
            Text("搜索 “$q”", Modifier.padding(start = 10.dp), fontWeight = FontWeight.Bold,
              maxLines = 1, overflow = TextOverflow.Ellipsis)
          }
          val songs = suggestions.songs
          songs.take(5).forEachIndexed { index, track ->
            SuggestionRow(track.name, track.artistNames(), SearchKind.SONG) { play(songs, index) }
          }
          suggestions.entries.take(8).forEach { item ->
            val subtitle = if (item.kind == SearchKind.ALBUM) item.subtitle else ""
            SuggestionRow(item.title, subtitle, item.kind) { open(item) }
          }
        }
      }
    }
  }
}

@Composable
private fun SuggestionRow(title: String, subtitle: String, kind: SearchKind, onClick: () -> Unit) {
  val muted = MaterialTheme.colorScheme.onSurfaceVariant
  Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 42.dp)
    .padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) {
      Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
      if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = muted,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Text(kind.label, color = muted.copy(alpha = 0.78f), style = MaterialTheme.typography.labelMedium)
  }
}
