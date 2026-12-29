package com.cloudy.player.ui.catalog

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ui.feice.mochi.effect.symbol.*
import coil.compose.AsyncImage
import com.cloudy.player.data.multi.LibraryDiskCache
import com.cloudy.player.data.netease.*
import com.cloudy.player.ui.visual.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

import com.cloudy.player.CloudyApplication
import com.cloudy.player.ui.playlist.countLabel

internal fun MutableList<CatalogPage>.openCatalogPage(entry: SearchEntry, fromPlayer: Boolean) {
  val last = lastOrNull()?.entry
  if (!fromPlayer && last?.kind == entry.kind && last.id == entry.id) return
  add(CatalogPage(entry, size + 1, fromPlayer))
}

internal class CatalogState(
  val app: CloudyApplication,
  val uid: Long?,
  val pages: MutableList<CatalogPage>,
  val mutationScope: kotlinx.coroutines.CoroutineScope,
  private val notify: (String) -> Unit,
  private val leavePlayer: () -> Boolean,
) {
  val api = app.neteaseApi
  var choices by mutableStateOf(emptyList<SearchEntry>())
  var revision by mutableIntStateOf(0)
  val changes = mutableStateMapOf<Pair<SearchKind,Long>, Boolean>()
  private data class Snapshot(val rows: List<SearchEntry>, val ids: Set<Long>, val revision: Int, val time: Long)
  private val snapshots = mutableStateMapOf<SearchKind, Snapshot>()
  private val syncing = mutableStateMapOf<SearchKind, Boolean>()
  private val locks = SearchKind.entries.associateWith { Mutex() }

  init {
    if (uid != null) {
      val cache = app.libraryDiskCache
      listOf(SearchKind.PLAYLIST, SearchKind.ALBUM, SearchKind.ARTIST).forEach { kind ->
        val cached = cache.read(LibraryDiskCache.neteaseKey(uid, kind))
        if (!cached.isNullOrEmpty()) {
          val ids = if (kind == SearchKind.PLAYLIST) {
            cached.filter { it.playlist?.subscribed == true }.mapTo(mutableSetOf()) { it.id }
          } else {
            cached.mapTo(mutableSetOf()) { it.id }
          }
          // time = 0L lets Frame 1 render immediately while still running one SWR refresh.
          snapshots[kind] = Snapshot(cached, ids, revision, 0L)
        }
      }
    }
  }

  fun rows(kind: SearchKind) = snapshots[kind]?.rows.orEmpty()
  fun isSyncing(kind: SearchKind): Boolean = syncing[kind] == true
  fun favorite(kind: SearchKind, id: Long, initial: Boolean = false): Boolean {
    changes[kind to id]?.let { return it }
    val known = snapshots[kind]?.ids ?: return initial
    return id in known
  }

  fun applyFavoriteOptimistic(kind: SearchKind, id: Long, saved: Boolean, entry: SearchEntry? = null) {
    val owner = uid ?: return
    changes[kind to id] = saved
    val previous = snapshots[kind] ?: return
    val updatedRows = applyOptimisticCatalogChange(previous.rows, kind, id, saved, entry)
    val updatedIds = previous.ids.toMutableSet().apply {
      if (saved) add(id) else remove(id)
    }
    snapshots[kind] = previous.copy(rows = updatedRows, ids = updatedIds, revision = revision + 1)
    if (kind in listOf(SearchKind.PLAYLIST, SearchKind.ALBUM, SearchKind.ARTIST)) {
      mutationScope.launch(Dispatchers.IO) {
        app.libraryDiskCache.write(LibraryDiskCache.neteaseKey(owner, kind), updatedRows)
      }
    }
  }

  // One account per CatalogState. Keep the last complete page set visible during sync,
  // streaming progressive pages onto the UI as soon as page 1 arrives.
  suspend fun refresh(kind: SearchKind, force: Boolean = false) {
    val owner = uid ?: return
    locks.getValue(kind).withLock {
      val previous = snapshots[kind]
      val version = revision
      if (!force && previous != null && previous.time > 0L && previous.revision == version &&
        android.os.SystemClock.elapsedRealtime() - previous.time < 5000L) return
      syncing[kind] = true
      try {
        val publishPartial: (List<SearchEntry>) -> Unit = { partial ->
          mutationScope.launch(Dispatchers.Main.immediate) {
            if (app.sessionStore.profile.value?.userId != owner || revision != version) return@launch
            val current = snapshots[kind]
            // Avoid shrinking a complete cached list mid-refresh; publish immediately on first load
            // or as soon as streaming overtakes the cached length.
            if (current == null || current.time == 0L || partial.size >= current.rows.size) {
              val ids = if (kind == SearchKind.PLAYLIST) {
                partial.filter { it.playlist?.subscribed == true }.mapTo(mutableSetOf()) { it.id }
              } else {
                partial.mapTo(mutableSetOf()) { it.id }
              }
              snapshots[kind] = Snapshot(partial, ids, version, current?.time ?: 0L)
            }
          }
        }
        val rows = when (kind) {
          SearchKind.PLAYLIST -> api.getUserPlaylists(owner) { partial ->
            publishPartial(partial.map { it.searchEntry() })
          }.map { it.searchEntry() }
          SearchKind.ALBUM, SearchKind.ARTIST -> api.savedCatalog(kind, onProgress = publishPartial)
          else -> emptyList()
        }
        val ids = when (kind) {
          SearchKind.SONG -> api.getLikedIds(owner)
          SearchKind.PLAYLIST -> rows.filter { it.playlist?.subscribed == true }.mapTo(mutableSetOf()) { it.id }
          else -> rows.mapTo(mutableSetOf()) { it.id }
        }
        if (app.sessionStore.profile.value?.userId != owner || revision != version) return
        snapshots[kind] = Snapshot(rows, ids, version, android.os.SystemClock.elapsedRealtime())
        changes.keys.filter { it.first == kind && changes[it] == (it.second in ids) }.forEach { changes.remove(it) }
        if (kind in listOf(SearchKind.PLAYLIST, SearchKind.ALBUM, SearchKind.ARTIST)) {
          withContext(Dispatchers.IO) {
            app.libraryDiskCache.write(LibraryDiskCache.neteaseKey(owner, kind), rows)
          }
        }
      } finally {
        syncing[kind] = false
      }
    }
  }

  fun open(entry: SearchEntry) {
    choices = emptyList()
    val hasValidId = entry.id > 0 || (entry.platform != MusicPlatform.NETEASE && entry.sourceId.isNotBlank())
    if (!hasValidId) return toast("暂无可用的在线资料")
    pages.openCatalogPage(entry, leavePlayer())
  }
  fun artists(track: Track) {
    if (track.platform != MusicPlatform.QQ) return artists(track.artists)
    val entries = track.sourceArtistIds.filter(String::isNotBlank).distinct().map { mid ->
      val id = syntheticSourceId(MusicPlatform.QQ, "ar:$mid")
      val name = track.artists.firstOrNull { it.id == id }?.name ?: track.artistNames()
      SearchEntry(SearchKind.ARTIST, id, name, platform = MusicPlatform.QQ, sourceId = mid)
    }
    when (entries.size) {
      0 -> toast("暂无 QQ 歌手资料")
      1 -> open(entries.first())
      else -> choices = entries
    }
  }

  fun artists(list: List<Artist>) {
    val valid = list.filter { it.id > 0 }.distinctBy { it.id }
    if (valid.size > 1) choices = valid.map { SearchEntry(SearchKind.ARTIST,it.id,it.name) }
    else valid.firstOrNull()?.let { open(SearchEntry(SearchKind.ARTIST,it.id,it.name)) } ?: toast("暂无歌手资料")
  }
  fun toast(message: String) = notify(message)
}

internal val LocalCatalog = staticCompositionLocalOf<CatalogState> { error("Missing catalog") }
internal fun Track.albumEntry() = SearchEntry(
  kind = SearchKind.ALBUM,
  id = album.id,
  title = album.name,
  subtitle = artistNames(),
  image = album.picUrl,
  platform = platform,
  sourceId = sourceAlbumId,
)

internal fun applyOptimisticCatalogChange(
  rows: List<SearchEntry>,
  kind: SearchKind,
  id: Long,
  saved: Boolean,
  entry: SearchEntry?,
): List<SearchEntry> {
  if (kind == SearchKind.SONG || id <= 0L) return rows
  return if (!saved) {
    rows.filterNot { it.id == id && (kind != SearchKind.PLAYLIST || it.playlist?.subscribed == true) }
  } else {
    if (entry == null || rows.any { it.id == id }) rows
    else {
      val prepared = if (kind == SearchKind.PLAYLIST && entry.playlist != null) {
        entry.copy(playlist = entry.playlist.copy(subscribed = true))
      } else entry
      listOf(prepared) + rows
    }
  }
}

@Composable
internal fun Favorite(
  kind: SearchKind,
  id: Long,
  initial: Boolean,
  tint: Color = LocalContentColor.current,
  count: Long? = null,
  compact: Boolean = false,
  entry: SearchEntry? = null,
  modifier: Modifier = Modifier,
) {
  val state = LocalCatalog.current
  val scope = rememberCoroutineScope()
  var busy by remember(kind,id) { mutableStateOf(false) }
  val saved = state.favorite(kind,id,initial)
  var change by remember(kind,id,count) { mutableIntStateOf(0) }
  val action = {
    if (state.uid == null) state.toast("请在我的页面登录")
    else {
      busy = true
      scope.launch {
        runCatching { state.api.setFavorite(kind,id,!saved) }
          .onSuccess {
            change += if (saved) -1 else 1
            state.applyFavoriteOptimistic(kind, id, !saved, entry)
            if (kind == SearchKind.SONG) {
              state.app.multiSource.playlistCache.invalidateLiked(MusicPlatform.NETEASE)
              state.app.playerController.notifyTrackLikeChanged(id, !saved)
            }
            state.revision++
          }.onFailure { state.toast(it.message ?: "操作失败") }
        busy = false
      }
      Unit
    }
  }
  if (kind == SearchKind.ARTIST) {
    ActionPill(if (saved) Icons.Rounded.Check else Icons.Rounded.Add, if (saved) "已关注" else "关注",
      modifier = modifier, enabled = !busy, marked = saved, compact = compact, onClick = action)
  } else if (kind == SearchKind.ALBUM) {
    ActionPill(if (saved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
      count?.let { countLabel((it + change).coerceAtLeast(0)) } ?: "收藏",
      modifier = modifier, description = if (saved) "取消收藏专辑" else "收藏专辑", compact = compact, enabled = !busy, heart = saved, onClick = action)
  } else IconButton(action, modifier = modifier, enabled = !busy) {
    MochiSymbol(if (saved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
      if (saved) "取消喜欢" else "喜欢",
      modifier = Modifier.mochiSymbolEffect(MochiSymbolEffect.Bounce(), trigger = saved),
      tint = if (saved) HeartRed else tint)
  }
}

@Composable
internal fun ArtistLinks(track: Track) {
  val state = LocalCatalog.current
  Row(verticalAlignment = Alignment.CenterVertically) {
    Text(track.artistNames(), Modifier.weight(1f, fill = false).clickable { state.artists(track) }.padding(vertical = 4.dp),
      color = Color.White.copy(0.84f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
    if (track.album.name.isNotBlank()) {
      Text(" · ", color = Color.White.copy(0.65f))
      Text(track.album.name, Modifier.weight(1f, fill = false).clickable { state.open(track.albumEntry()) }.padding(vertical = 4.dp),
        color = Color.White.copy(0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
    }
  }
}

@Composable
internal fun ArtistChooser(state: CatalogState) {
  if (state.choices.isNotEmpty()) FloatingGlassSheet(onDismiss = { state.choices = emptyList() }) {
    Text("选择歌手", Modifier.padding(18.dp), style = MaterialTheme.typography.titleLarge)
    LazyColumn {
      items(state.choices) { artist ->
        var profile by remember(artist) { mutableStateOf<SearchEntry?>(null) }
        LaunchedEffect(artist) {
          profile = runCatching { state.app.multiSource.active(artist.platform).single().search(artist.title, SearchKind.ARTIST, 0, 5).entries.firstOrNull { it.id == artist.id } }.getOrNull()
        }
        Row(Modifier.fillMaxWidth().clickable { state.open(artist) }.padding(16.dp),
          verticalAlignment = Alignment.CenterVertically) {
          AsyncImage(profile?.image, null, Modifier.size(46.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentScale = ContentScale.Crop)
          Text(artist.title, Modifier.weight(1f).padding(horizontal = 14.dp))
          Icon(Icons.Rounded.ChevronRight,null)
        }
      }
    }
  }
}
