package com.cloudy.player.ui.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.cloudy.player.data.multi.MultiSourceRepository
import com.cloudy.player.data.multi.SearchSourceFilter
import com.cloudy.player.data.netease.*
import com.cloudy.player.ui.components.BadgeTag
import com.cloudy.player.ui.components.TrackRow
import com.cloudy.player.ui.visual.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive

@Composable
internal fun SearchResults(
  state: SearchState,
  api: NeteaseApi,
  multiSource: MultiSourceRepository,
  userId: Long?,
  active: Boolean,
  currentTrackId: Long?,
  onPlayNext: (Track) -> Unit,
  onPlayTracks: (List<Track>, Int) -> Unit,
  open: (SearchEntry) -> Unit,
) {
  val detail = state.detail
  val filters = SearchSourceFilter.entries.filter { multiSource.active(it.platform).isNotEmpty() }
  val sourceFilter = state.sourceFilter.takeIf { it in filters } ?: SearchSourceFilter.ALL
  val kinds = multiSource.active(sourceFilter.platform).flatMap { it.kinds }.distinct()
  val kind = state.kind.takeIf { it in kinds } ?: SearchKind.SONG
  val query = state.submitted
  val results = if (detail != null) state.detailResults else state.results.getOrPut(sourceFilter to kind) { ResultList() }
  val page = results.page
  val songs = page?.songs.orEmpty()
  var batch by remember(results) { mutableStateOf(false) }
  var selected by remember(results) { mutableStateOf(emptySet<Long>()) }
  var error by remember(results) { mutableStateOf<String?>(null) }
  var request by remember(results) { mutableIntStateOf(if (page == null) 0 else -1) }
  val catalog = com.cloudy.player.ui.catalog.LocalCatalog.current
  LaunchedEffect(catalog, active) {
    if (userId != null && active) runCatching { catalog.refresh(SearchKind.SONG) }
  }
  LaunchedEffect(results, request) {
    if (request < 0) return@LaunchedEffect
    val offset = request
    try {
      val next = if (detail == null) {
        multiSource.search(query, kind, sourceFilter, offset)
      } else {
        api.searchDetail(detail, offset)
      }
      ensureActive()
      results.receive(offset, next)
    } catch (cancel: CancellationException) {
      throw cancel
    } catch (failure: Exception) {
      error = (failure as? NeteaseException)?.message ?: failure.message ?: "加载失败，请检查网络后重试"
    }
    request = -1
  }
  BackHandler(enabled = active && batch) { batch = false }
  val info = when {
    detail != null -> when (detail.kind) {
      SearchKind.ARTIST -> "歌手 · 热门歌曲"
      SearchKind.USER -> "用户 · 公开歌单"
      SearchKind.PODCAST -> "播客 · 节目"
      else -> "专辑 · ${detail.subtitle}"
    }
    page != null -> "${sourceFilter.label}音源  ·  找到 ${page.total} ${kind.unit}"
    error != null -> "搜索失败"
    else -> "正在搜索 ${sourceFilter.label}…"
  }
  Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
      Text(info, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
      Text(detail?.title ?: "“$query”", style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (songs.isNotEmpty()) {
      ActionPill(if (batch) Icons.Rounded.Close else Icons.Rounded.Done, if (batch) "退出批量" else "批量操作") {
        batch = !batch
        selected = emptySet()
      }
    }
  }
  if (detail == null) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      // Multi-platform source filter strip (全部 / 网易云 / QQ / B站)
      Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
          .background(MaterialTheme.colorScheme.onSurface.copy(0.055f)),
      ) {
        CompactTabs(
          labels = filters.map { it.label },
          selected = filters.indexOf(sourceFilter),
          modifier = Modifier.fillMaxWidth().padding(horizontal = 3.dp), inset = true,
        ) { idx ->
          state.sourceFilter = filters[idx]
        }
      }
      BoxWithConstraints(Modifier.fillMaxWidth()) {
        val labels = kinds.map { it.label }
        val split = stackSearchFilters(maxWidth, LocalDensity.current.fontScale)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
          .background(MaterialTheme.colorScheme.onSurface.copy(0.065f))) {
          labels.chunked(if (split) 3 else 6).forEachIndexed { row, group ->
            CompactTabs(group, kinds.indexOf(kind) - row * 3, Modifier.fillMaxWidth().padding(horizontal = 3.dp), inset = true) {
              state.kind = kinds[it + row * 3]
            }
          }
        }
      }
    }
  }
  if (batch) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
      val all = songs.map { it.id }.toSet()
      TextButton(onClick = { selected = if (selected == all) emptySet() else all }) {
        Text(if (selected == all) "取消全选" else "全选已加载")
      }
      Spacer(Modifier.weight(1f))
      fun play(shuffle: Boolean) {
        val tracks = songs.filter { it.id in selected }
        if (tracks.isNotEmpty()) onPlayTracks(if (shuffle) tracks.shuffled() else tracks, 0)
        batch = false
      }
      TextButton(enabled = selected.isNotEmpty(), onClick = { play(false) }) { Text("播放 (${selected.size})") }
      IconButton(enabled = selected.isNotEmpty(), onClick = { play(true) }) {
        Icon(Icons.Rounded.Shuffle, "随机播放所选歌曲")
      }
    }
  }
  val bottom = LocalBottomContentPadding.current
  BoxWithConstraints(Modifier.fillMaxSize()) {
    val wide = canShareBar(maxWidth, LocalDensity.current.fontScale)
    val reveal = key(results) { Modifier.popIn(fromTop = true) }
    LazyColumn(Modifier.fillMaxSize().then(reveal), state = results.scroll,
      contentPadding = PaddingValues(top = 6.dp, bottom = bottom + 20.dp)) {
      itemsIndexed(songs, key = { index, track -> "song_${track.id}_$index" }) { index, song ->
        TrackRow(track = song, index = index + 1, isCurrent = song.id == currentTrackId,
          liked = catalog.favorite(SearchKind.SONG, song.id), albumColumn = wide, checked = if (batch) song.id in selected else null,
          onPlayNext = if (batch) null else onPlayNext,
          onClick = {
            if (!batch) onPlayTracks(songs, index)
            else selected = if (song.id in selected) selected - song.id else selected + song.id
          })
      }
      itemsIndexed(page?.entries.orEmpty(), key = { index, item -> "${item.kind}_${item.id}_$index" }) { _, item ->
        CatalogRow(item) { open(item) }
      }
      item {
        Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
          when {
            error != null -> TextButton(onClick = { error = null; request = page?.size ?: 0 }) {
              Text("${error.orEmpty()} · 重试")
            }
            request >= 0 -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            page == null || page.size == 0 -> Text("暂无相关内容")
            !results.ended -> TextButton(onClick = { request = page.size }) { Text("加载更多") }
          }
        }
      }
    }
  }
}

@Composable
private fun CatalogRow(item: SearchEntry, open: () -> Unit) {
  val colors = MaterialTheme.colorScheme
  val round = item.kind == SearchKind.ARTIST || item.kind == SearchKind.USER
  Row(Modifier.fillMaxWidth().clickable(onClick = open).padding(horizontal = 16.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(48.dp).clip(if (round) CircleShape else RoundedCornerShape(10.dp))
      .background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
      Icon(if (round) Icons.Rounded.Person else Icons.Rounded.Album, null, tint = colors.onSurfaceVariant)
      if (item.image.isNotBlank()) AsyncImage(sizedCoverUrl(item.image, 160), null,
        Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    }
    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
          item.title,
          style = MaterialTheme.typography.bodyLarge,
          fontWeight = FontWeight.Medium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f, fill = false),
        )
        if (item.platform == MusicPlatform.QQ || item.platform == MusicPlatform.BILIBILI) {
          BadgeTag(item.platform.shortName, androidx.compose.ui.graphics.Color(item.platform.brandColor))
        }
      }
      if (item.subtitle.isNotBlank()) Text(item.subtitle, color = colors.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
  }
}
