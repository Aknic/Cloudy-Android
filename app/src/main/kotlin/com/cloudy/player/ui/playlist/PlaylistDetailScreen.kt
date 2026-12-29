package com.cloudy.player.ui.playlist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.cloudy.player.ui.mochi.canScrollAny
import com.cloudy.player.ui.mochi.cloudyShortListBounce
import com.cloudy.player.ui.mochi.mochiListBehavior
import com.cloudy.player.ui.mochi.rememberCloudyOverscrollEffect
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiRefreshIndicator
import ui.feice.mochi.basic.mochiRefreshHold
import ui.feice.mochi.basic.rememberMochiRefreshState
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import com.cloudy.player.data.bilibili.BilibiliLibraryData
import com.cloudy.player.data.multi.MultiAccountStore
import com.cloudy.player.data.multi.playlistCacheKey
import com.cloudy.player.data.multi.safeRestoreIndex
import com.cloudy.player.data.netease.*
import com.cloudy.player.player.PlayMode
import com.cloudy.player.ui.catalog.TrackMoreMenu
import com.cloudy.player.ui.components.TrackRow
import com.cloudy.player.ui.visual.*
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

private data class ReorderableTrackRow(
  val uid: String,
  val track: Track,
)

private fun buildReorderableRows(tracks: List<Track>): List<ReorderableTrackRow> {
  val seen = HashMap<String, Int>(tracks.size)
  return tracks.map { tr ->
    val n = (seen[tr.trackKey] ?: 0) + 1
    seen[tr.trackKey] = n
    ReorderableTrackRow(uid = "${tr.trackKey}#$n", track = tr)
  }
}

internal fun countLabel(count: Long): String = when {
  count >= 100000000L -> String.format(Locale.ROOT, "%.1f亿", count / 1e8)
  count >= 10000L -> String.format(Locale.ROOT, "%.1f万", count / 1e4)
  else -> count.toString()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaylistDetailScreen(
  playlistSummary: Playlist,
  styles: com.cloudy.player.ui.home.DailyStyleState?,
  api: NeteaseApi,
  currentTrackId: Long?,
  onBack: () -> Unit,
  onPlayNext: (Track) -> Unit,
  onPlayTracks: (List<Track>, Int, PlayMode?) -> Unit,
) {
  val playlistKey = playlistCacheKey(playlistSummary)
  // Scope all playlist & scroll state strictly per playlistKey so switching A -> B never leaks state.
  key(playlistKey) {
    PlaylistDetailContent(
      playlistKey = playlistKey,
      playlistSummary = playlistSummary,
      styles = styles,
      api = api,
      currentTrackId = currentTrackId,
      onBack = onBack,
      onPlayNext = onPlayNext,
      onPlayTracks = onPlayTracks,
    )
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistDetailContent(
  playlistKey: String,
  playlistSummary: Playlist,
  styles: com.cloudy.player.ui.home.DailyStyleState?,
  api: NeteaseApi,
  currentTrackId: Long?,
  onBack: () -> Unit,
  onPlayNext: (Track) -> Unit,
  onPlayTracks: (List<Track>, Int, PlayMode?) -> Unit,
) {
  val catalog = com.cloudy.player.ui.catalog.LocalCatalog.current
  val store = catalog.app.multiAccountStore
  val multiSource = catalog.app.multiSource
  val playlistCache = multiSource.playlistCache
  val scrollStore = catalog.app.playlistScrollStore
  val scope = rememberCoroutineScope()
  val haptics = LocalHapticFeedback.current
  val density = LocalDensity.current
  val localPlaylists by store.localPlaylists.collectAsState()
  val metaOverrides by store.playlistMetaOverrides.collectAsState()
  val orderOverrides by store.playlistOrderOverrides.collectAsState()
  val qqAccount by store.qqAccount.collectAsState()
  val biliAccount by store.bilibiliAccount.collectAsState()

  // Layer 1 & 2 synchronous frame-1 reads (zero empty-list frame when cached).
  val initialCache = remember(playlistKey) {
    if (styles == null && playlistSummary.platform != MusicPlatform.LOCAL) {
      playlistCache.get(playlistKey)
    } else null
  }
  val savedPos = remember(playlistKey) { scrollStore.get(playlistKey) }

  var loaded by remember(playlistKey) {
    mutableStateOf(initialCache?.playlistWithSongs ?: playlistSummary)
  }
  var hasMore by remember(playlistKey) { mutableStateOf(initialCache?.hasMore ?: false) }
  var loadingMore by remember(playlistKey) { mutableStateOf(false) }
  var isPullRefreshing by remember(playlistKey) { mutableStateOf(false) }

  val liveLocal = if (playlistSummary.platform == MusicPlatform.LOCAL) {
    localPlaylists.firstOrNull { it.id == playlistSummary.sourceId }?.toPlaylist()
  } else null
  val rawDetail = styles?.playlist ?: liveLocal ?: loaded
  val detail = remember(rawDetail, metaOverrides, orderOverrides) {
    store.applyStoredOverrides(rawDetail)
  }

  val initialTracks = remember(playlistKey) { detail.tracks }
  var loading by remember(playlistKey) {
    mutableStateOf(initialTracks.isEmpty() && playlistSummary.platform != MusicPlatform.LOCAL)
  }
  var failure by remember(playlistKey) { mutableStateOf(false) }
  var reload by remember(playlistKey) { mutableIntStateOf(0) }
  var comments by remember { mutableStateOf(false) }
  var showIntroDialog by remember { mutableStateOf(false) }
  var showEditDialog by remember { mutableStateOf(false) }
  var editName by remember { mutableStateOf("") }
  var editDesc by remember { mutableStateOf("") }
  var editBusy by remember { mutableStateOf(false) }
  var editError by remember { mutableStateOf<String?>(null) }
  var moreTarget by remember { mutableStateOf<Pair<Track, Rect?>?>(null) }
  val introAnchorRef = remember { BoundsRef() }
  val editAnchorRef = remember { BoundsRef() }

  val isOwnedNetease = detail.platform == MusicPlatform.NETEASE &&
    detail.id > 0L &&
    catalog.uid != null &&
    detail.creator.userId == catalog.uid
  val isOwnedQq = detail.platform == MusicPlatform.QQ &&
    !detail.subscribed &&
    !playlistSummary.subscribed &&
    !detail.sourceId.startsWith("chart:") &&
    qqAccount != null
  val isOwnedBiliFolder = detail.platform == MusicPlatform.BILIBILI &&
    !detail.subscribed &&
    !playlistSummary.subscribed &&
    detail.sourceId.startsWith("fav:") &&
    biliAccount != null
  val isBiliWatchLater = detail.platform == MusicPlatform.BILIBILI &&
    detail.sourceId == BilibiliLibraryData.SOURCE_TOVIEW &&
    biliAccount != null

  val canEditMeta = styles == null && detail.deckPage == null && when (detail.platform) {
    MusicPlatform.LOCAL -> true
    MusicPlatform.NETEASE -> isOwnedNetease && detail.specialType != 5
    MusicPlatform.QQ -> isOwnedQq
    MusicPlatform.BILIBILI -> isOwnedBiliFolder
  }
  val canDeleteTracks = styles == null && detail.deckPage == null && when (detail.platform) {
    MusicPlatform.LOCAL -> true
    MusicPlatform.NETEASE -> isOwnedNetease
    MusicPlatform.QQ -> isOwnedQq
    MusicPlatform.BILIBILI -> isOwnedBiliFolder || isBiliWatchLater
  }
  val canReorderTracks = styles == null && detail.deckPage == null

  val qqLikes = playlistSummary.platform == MusicPlatform.QQ && playlistSummary.specialType == 5
  val initialCatalogRevision = remember(playlistKey) { catalog.revision }

  // Synchronously seeded working rows so frame-1 LazyColumn item count matches cached songs!
  val workingRows = remember(playlistKey) {
    mutableStateListOf<ReorderableTrackRow>().apply {
      addAll(buildReorderableRows(initialTracks))
    }
  }
  var draggingUid by remember(playlistKey) { mutableStateOf<String?>(null) }
  var dragOffsetY by remember(playlistKey) { mutableFloatStateOf(0f) }
  var dragStartIndex by remember(playlistKey) { mutableIntStateOf(-1) }
  val itemHeights = remember(playlistKey) { mutableStateMapOf<String, Float>() }
  val defaultRowHeightPx = with(density) { 68.dp.toPx() }

  // One-shot async restoration flag (true only when frame 1 had no songs yet, e.g. cache miss).
  var pendingRestore by remember(playlistKey) {
    mutableStateOf(initialTracks.isEmpty() && savedPos != null)
  }

  LaunchedEffect(playlistKey, reload, if (qqLikes) catalog.revision else 0) {
    if (styles != null) {
      if (reload != 0 || styles.playlist.tracks.isEmpty()) {
        styles.refresh(reload != 0, api::dailyStyle)
      }
      return@LaunchedEffect
    }
    if (playlistSummary.platform == MusicPlatform.LOCAL) {
      loading = false
      return@LaunchedEffect
    }
    val revisionChanged = qqLikes && catalog.revision != initialCatalogRevision
    val cached = playlistCache.get(playlistKey)

    if (reload == 0 && !revisionChanged) {
      if (cached != null) {
        if (loaded != cached.playlistWithSongs) {
          loaded = cached.playlistWithSongs
        }
        hasMore = cached.hasMore
        loading = false
        if (playlistCache.isFresh(cached)) return@LaunchedEffect

        // SWR: expired cache already rendered on frame 1 -> refresh silently without clearing list.
        val multiPageLoaded = cached.nextPage > 1 && cached.songs.isNotEmpty()
        runCatching { multiSource.loadPlaylistDetail(playlistSummary, forceRefresh = true) }
          .onSuccess { fresh ->
            if (multiPageLoaded && fresh.songs.size < cached.songs.size) {
              // Keep already-accumulated pages intact; restore pagination snapshot in cache.
              playlistCache.put(
                key = playlistKey,
                detail = fresh.detail.copy(tracks = cached.songs),
                songs = cached.songs,
                nextPage = cached.nextPage,
                hasMore = cached.hasMore,
                remainingTrackIds = cached.remainingTrackIds,
              )
            } else if (fresh.songs != cached.songs || fresh.detail.name != cached.detail.name ||
              fresh.detail.description != cached.detail.description
            ) {
              loaded = fresh.playlistWithSongs
              hasMore = fresh.hasMore
            }
          }
        return@LaunchedEffect
      }

      if (!qqLikes && playlistSummary.tracks.isNotEmpty()) {
        playlistCache.put(playlistKey, playlistSummary, songs = playlistSummary.tracks)
        loading = false
        return@LaunchedEffect
      }
    }

    val hadVisibleSongs = workingRows.isNotEmpty()
    if (!hadVisibleSongs) loading = true
    failure = false
    runCatching { multiSource.loadPlaylistDetail(playlistSummary, forceRefresh = true) }
      .onSuccess { entry ->
        loaded = entry.playlistWithSongs
        hasMore = entry.hasMore
      }
      .onFailure {
        if (!hadVisibleSongs) failure = true
      }
    loading = false
  }

  LaunchedEffect(detail.tracks, draggingUid) {
    if (draggingUid == null) {
      val currentTracks = workingRows.map { it.track }
      if (currentTracks != detail.tracks) {
        val rebuilt = buildReorderableRows(detail.tracks)
        workingRows.clear()
        workingRows.addAll(rebuilt)
      }
    }
  }

  val tracks = remember(workingRows.toList()) { workingRows.map { it.track } }
  val bottomInset = LocalBottomContentPadding.current

  fun syncCachedSongs(nextSongs: List<Track>, nextDetail: Playlist? = null) {
    playlistCache.update(playlistKey) { entry ->
      val updatedDetail = (nextDetail ?: entry.detail).copy(
        tracks = nextSongs,
        trackCount = maxOf((nextDetail ?: entry.detail).trackCount, nextSongs.size),
      )
      entry.copy(detail = updatedDetail, songs = nextSongs)
    }
  }

  fun persistTrackOrder(ordered: List<Track>, feedback: String? = null) {
    when (detail.platform) {
      MusicPlatform.LOCAL -> {
        store.reorderLocalPlaylistTracks(detail.sourceId, ordered)
        feedback?.let(catalog::toast)
      }
      MusicPlatform.NETEASE -> {
        store.setPlaylistOrderOverride(detail.sourceKey, ordered)
        loaded = loaded.copy(tracks = ordered)
        syncCachedSongs(ordered)
        if (isOwnedNetease && detail.id > 0L) {
          scope.launch {
            runCatching { api.reorderPlaylistTracks(detail.id, ordered.map { it.id }) }
              .onSuccess {
                catalog.revision++
                catalog.toast(feedback ?: "歌单顺序已同步至网易云")
              }
              .onFailure {
                catalog.toast(feedback ?: "已在本机保存歌单顺序")
              }
          }
        } else {
          feedback?.let(catalog::toast)
        }
      }
      MusicPlatform.QQ, MusicPlatform.BILIBILI -> {
        store.setPlaylistOrderOverride(detail.sourceKey, ordered)
        loaded = loaded.copy(tracks = ordered)
        syncCachedSongs(ordered)
        feedback?.let(catalog::toast)
      }
    }
  }

  fun pinTrackToTop(target: Track) {
    val idx = workingRows.indexOfFirst { it.track.trackKey == target.trackKey }
    if (idx <= 0) {
      catalog.toast("该歌曲已在歌单顶部")
      return
    }
    val reordered = MultiAccountStore.pinItemToTop(workingRows.toList(), idx)
    workingRows.clear()
    workingRows.addAll(reordered)
    persistTrackOrder(reordered.map { it.track }, feedback = "已置顶《${target.name}》")
  }

  fun deleteTrackFromCurrentPlaylist(target: Track) {
    when (detail.platform) {
      MusicPlatform.LOCAL -> {
        store.removeTrackFromLocalPlaylist(detail.sourceId, target)
        catalog.toast("已从聚合歌单移除《${target.name}》")
      }
      MusicPlatform.NETEASE -> {
        if (!isOwnedNetease) {
          catalog.toast("仅支持从本人创建的网易云歌单中删除")
          return
        }
        scope.launch {
          runCatching { api.removeFromPlaylist(detail.id, target.id) }
            .onSuccess {
              val next = loaded.tracks.filterNot { it.id == target.id }
              loaded = loaded.copy(tracks = next, trackCount = next.size)
              syncCachedSongs(next, loaded)
              catalog.revision++
              catalog.toast("已从歌单删除《${target.name}》")
            }
            .onFailure { catalog.toast(it.message ?: "删除失败") }
        }
      }
      MusicPlatform.QQ -> {
        if (!isOwnedQq) {
          catalog.toast("仅支持从本人创建的 QQ 歌单中删除")
          return
        }
        scope.launch {
          runCatching {
            val dirId = catalog.app.qqMusicApi.resolveDirId(
              detail.sourceId,
              detail.qqDirId.takeIf { it > 0L } ?: playlistSummary.qqDirId,
              detail.specialType == 5,
            )
            catalog.app.qqMusicApi.removeTrackFromPlaylist(dirId, target)
          }.onSuccess {
            val next = loaded.tracks.filterNot { it.trackKey == target.trackKey }
            loaded = loaded.copy(tracks = next, trackCount = next.size)
            syncCachedSongs(next, loaded)
            catalog.revision++
            catalog.toast("已从 QQ 歌单删除《${target.name}》")
          }.onFailure { catalog.toast(it.message ?: "从 QQ 歌单删除失败") }
        }
      }
      MusicPlatform.BILIBILI -> {
        if (!isOwnedBiliFolder && !isBiliWatchLater) {
          catalog.toast("仅支持从本人创建的 B 站收藏夹或稍后再看中删除")
          return
        }
        scope.launch {
          runCatching { catalog.app.bilibiliMusicApi.removeTrackFromFavoriteFolder(target, detail.sourceId) }
            .onSuccess {
              val next = loaded.tracks.filterNot { it.trackKey == target.trackKey }
              loaded = loaded.copy(tracks = next, trackCount = next.size)
              syncCachedSongs(next, loaded)
              catalog.revision++
              catalog.toast("已从 B 站列表删除《${target.name}》")
            }
            .onFailure { catalog.toast(it.message ?: "从 B 站列表删除失败") }
        }
      }
    }
  }

  if (comments) {
    CommentsSheet(detail, currentTrackId, api) { comments = false }
  }

  moreTarget?.let { (targetTrack, anchor) ->
    val idx = tracks.indexOfFirst { it.trackKey == targetTrack.trackKey }
    TrackMoreMenu(
      track = targetTrack,
      anchor = anchor,
      canPinTop = canReorderTracks && idx > 0,
      canDelete = canDeleteTracks,
      onPinTop = { pinTrackToTop(targetTrack) },
      onDelete = { deleteTrackFromCurrentPlaylist(targetTrack) },
      onDismiss = { moreTarget = null },
    )
  }

  // Multi-platform playlist name & description edit dialog (styled in Cloudy's existing glass dialog style)
  CloudyGrowDialog(
    visible = showEditDialog,
    onDismiss = { if (!editBusy) showEditDialog = false },
    anchorBounds = editAnchorRef.rect,
  ) {
    GlassSurface(
      place = GlassPlace.DIALOG,
      source = LocalWindowScene.current,
      corner = 24.dp,
      modifier = Modifier.fillMaxWidth(0.90f),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(Modifier.weight(1f)) {
            Text(
              text = "编辑歌单信息",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
            Text(
              text = when (detail.platform) {
                MusicPlatform.LOCAL -> "本地跨平台聚合歌单"
                MusicPlatform.NETEASE -> "网易云音乐 · 同步云端名称与简介"
                MusicPlatform.QQ -> "QQ 音乐 · 同步歌单名称与本地/云端简介"
                MusicPlatform.BILIBILI -> "哔哩哔哩 · 同步收藏夹标题与简介"
              },
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          MochiIconButton(onClick = { if (!editBusy) showEditDialog = false }, size = 32.dp, style = MochiButtonStyle.Text) {
            Icon(Icons.Rounded.Close, contentDescription = "关闭", modifier = Modifier.size(18.dp))
          }
        }
        OutlinedTextField(
          value = editName,
          onValueChange = { editName = it; editError = null },
          label = { Text("歌单名称") },
          singleLine = true,
          enabled = !editBusy,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = editDesc,
          onValueChange = { editDesc = it; editError = null },
          label = { Text("歌单简介") },
          placeholder = { Text("写一点关于这个歌单的介绍…") },
          minLines = 3,
          maxLines = 6,
          enabled = !editBusy,
          modifier = Modifier.fillMaxWidth(),
        )
        editError?.let {
          Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.End,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          MochiButton(onClick = { showEditDialog = false }, enabled = !editBusy, style = MochiButtonStyle.Text) { Text("取消") }
          Spacer(Modifier.width(6.dp))
          MochiButton(
            enabled = !editBusy && editName.trim().isNotEmpty(),
            onClick = {
              val nextName = editName.trim()
              val nextDesc = editDesc.trim()
              editBusy = true
              editError = null
              scope.launch {
                val res = runCatching {
                  when (detail.platform) {
                    MusicPlatform.LOCAL -> {
                      store.updateLocalPlaylistMeta(detail.sourceId, nextName, nextDesc)
                    }
                    MusicPlatform.NETEASE -> {
                      api.updatePlaylistMeta(detail.id, nextName, nextDesc)
                      loaded = loaded.copy(name = nextName, description = nextDesc)
                      syncCachedSongs(loaded.tracks, loaded)
                      store.setPlaylistMetaOverride(detail.sourceKey, nextName, nextDesc)
                      catalog.revision++
                    }
                    MusicPlatform.QQ -> {
                      val dirId = catalog.app.qqMusicApi.resolveDirId(
                        detail.sourceId,
                        detail.qqDirId.takeIf { it > 0L } ?: playlistSummary.qqDirId,
                        detail.specialType == 5,
                      )
                      if (dirId > 0L && dirId != 201L) {
                        catalog.app.qqMusicApi.editPlaylistMeta(detail.sourceId, dirId, false, nextName, nextDesc)
                      }
                      loaded = loaded.copy(name = nextName, description = nextDesc)
                      syncCachedSongs(loaded.tracks, loaded)
                      store.setPlaylistMetaOverride(detail.sourceKey, nextName, nextDesc)
                      catalog.revision++
                    }
                    MusicPlatform.BILIBILI -> {
                      catalog.app.bilibiliMusicApi.editFavoriteFolder(detail.sourceId, nextName, nextDesc)
                      loaded = loaded.copy(name = nextName, description = nextDesc)
                      syncCachedSongs(loaded.tracks, loaded)
                      store.setPlaylistMetaOverride(detail.sourceKey, nextName, nextDesc)
                      catalog.revision++
                    }
                  }
                }
                editBusy = false
                res.onSuccess {
                  catalog.toast("歌单信息已更新")
                  showEditDialog = false
                }.onFailure { err ->
                  editError = err.message ?: "修改歌单信息失败"
                }
              }
            },
          ) {
            if (editBusy) {
              CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp), color = MaterialTheme.colorScheme.onPrimary)
              Spacer(Modifier.width(6.dp))
            }
            Text(if (editBusy) "保存中…" else "保存")
          }
        }
      }
    }
  }

  // Bidirectional glass description popup matching reference video (00:30)
  CloudyGrowDialog(
    visible = showIntroDialog && detail.description.isNotBlank(),
    onDismiss = { showIntroDialog = false },
    anchorBounds = introAnchorRef.rect,
  ) {
    GlassSurface(
      place = GlassPlace.DIALOG,
      source = LocalWindowScene.current,
      corner = 24.dp,
      modifier = Modifier
        .fillMaxWidth(0.88f)
        .heightIn(max = 420.dp),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "歌单简介",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
          )
          MochiIconButton(onClick = { showIntroDialog = false }, size = 32.dp, style = MochiButtonStyle.Text) {
            Icon(Icons.Rounded.Close, contentDescription = "关闭", modifier = Modifier.size(18.dp))
          }
        }
        val introScroll = rememberScrollState()
        val introOverscroll = rememberCloudyOverscrollEffect()
        Text(
          text = detail.description,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          lineHeight = 22.sp,
          modifier = Modifier
            .fillMaxWidth()
            .cloudyShortListBounce(introOverscroll, introScroll::canScrollAny)
            .verticalScroll(
              introScroll,
              flingBehavior = MochiScrollDefaults.flingBehavior(),
              overscrollEffect = introOverscroll,
            ),
        )
      }
    }
  }

  Scaffold(
    containerColor = Color.Transparent,
    contentColor = MaterialTheme.colorScheme.onSurface,
    topBar = {
      EdgeBar {
        Row(Modifier.fillMaxWidth().statusBarsPadding(), verticalAlignment = Alignment.CenterVertically) {
          MochiIconButton(onClick = onBack, style = MochiButtonStyle.Text) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") }
          Text(if (styles != null) "风格推荐" else "歌单详情", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
          Spacer(Modifier.weight(1f))
          if (styles != null) {
            MochiButton({ styles.open = true }, Modifier.padding(end = 8.dp), style = MochiButtonStyle.Text) {
              Icon(Icons.Rounded.AutoFixHigh, null, Modifier.size(17.dp))
              Text("换风格", Modifier.padding(start = 5.dp))
            }
          }
          if (canEditMeta) {
            MochiIconButton(
              onClick = {
                editName = detail.name
                editDesc = detail.description
                editError = null
                showEditDialog = true
              },
              style = MochiButtonStyle.Text,
              modifier = Modifier.onGloballyPositioned { editAnchorRef.rect = it.boundsInWindow() },
            ) {
              Icon(Icons.Rounded.Edit, contentDescription = "编辑歌单信息")
            }
          }
          if (detail.id > 0 && detail.platform == MusicPlatform.NETEASE && (catalog.uid == null || detail.creator.userId != catalog.uid)) {
            com.cloudy.player.ui.catalog.Favorite(
              kind = com.cloudy.player.data.netease.SearchKind.PLAYLIST,
              id = detail.id,
              initial = detail.subscribed || playlistSummary.subscribed,
              entry = detail.copy(subscribed = true).searchEntry(),
            )
          }
        }
      }
    },
  ) { inner ->
    val initialHeaderCount = 1 + if (canReorderTracks && initialTracks.size > 1) 1 else 0
    val initialTotalCount = initialHeaderCount + initialTracks.size
    val initialIndex = if (initialTracks.isNotEmpty() && savedPos != null) {
      safeRestoreIndex(savedPos.firstVisibleItemIndex, initialTotalCount)
    } else 0
    val initialOffset = if (initialTracks.isNotEmpty() && savedPos != null && initialIndex == savedPos.firstVisibleItemIndex) {
      savedPos.firstVisibleItemScrollOffset
    } else 0
    val listState = rememberLazyListState(
      initialFirstVisibleItemIndex = initialIndex,
      initialFirstVisibleItemScrollOffset = initialOffset,
    )

    val headerCount = 1 + if (canReorderTracks && workingRows.size > 1) 1 else 0
    val totalItemCount = headerCount + workingRows.size
    val isBlockingLoading = (styles?.loading ?: loading) && workingRows.isEmpty()
    val latestBlockingLoading by rememberUpdatedState(isBlockingLoading)
    val latestPendingRestore by rememberUpdatedState(pendingRestore)

    // One-shot async catch-up restore when cache missed and data arrived asynchronously (no delay()).
    LaunchedEffect(playlistKey, totalItemCount, pendingRestore) {
      if (!pendingRestore || savedPos == null) return@LaunchedEffect
      if (workingRows.isEmpty() || totalItemCount <= headerCount) return@LaunchedEffect
      val safeIdx = safeRestoreIndex(savedPos.firstVisibleItemIndex, totalItemCount)
      val safeOffset = if (safeIdx == savedPos.firstVisibleItemIndex) savedPos.firstVisibleItemScrollOffset else 0
      listState.scrollToItem(safeIdx, safeOffset)
      pendingRestore = false
    }

    // Persist scroll anchor whenever scrolling settles (guarded against empty/loading/unrestored states).
    LaunchedEffect(playlistKey, listState) {
      snapshotFlow { listState.isScrollInProgress }
        .distinctUntilChanged()
        .collect { scrolling ->
          if (!scrolling && !latestPendingRestore) {
            scrollStore.saveIfReady(
              key = playlistKey,
              index = listState.firstVisibleItemIndex,
              offset = listState.firstVisibleItemScrollOffset,
              hasSongs = workingRows.isNotEmpty(),
              isLoading = latestBlockingLoading,
            )
          }
        }
    }

    // Persist exact scroll position on exit or push to sub-pages (Artist / Album / etc.).
    DisposableEffect(playlistKey) {
      onDispose {
        if (!latestPendingRestore) {
          scrollStore.saveIfReady(
            key = playlistKey,
            index = listState.firstVisibleItemIndex,
            offset = listState.firstVisibleItemScrollOffset,
            hasSongs = workingRows.isNotEmpty(),
            isLoading = latestBlockingLoading,
          )
        }
      }
    }

    // Seamless pagination load-more near the bottom of long playlists.
    LaunchedEffect(playlistKey, hasMore, loadingMore, isPullRefreshing, totalItemCount) {
      if (!hasMore || loadingMore || isPullRefreshing || workingRows.isEmpty()) return@LaunchedEffect
      snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
        .distinctUntilChanged()
        .collect { lastVisible ->
          if (hasMore && !loadingMore && lastVisible >= totalItemCount - 6) {
            loadingMore = true
            runCatching { multiSource.loadMorePlaylistPage(playlistSummary) }
              .onSuccess { updated ->
                if (updated != null) {
                  loaded = updated.playlistWithSongs
                  hasMore = updated.hasMore
                } else {
                  hasMore = false
                }
              }
            loadingMore = false
          }
        }
    }

    // Edge auto-scroll while dragging a track near the top or bottom of the viewport
    LaunchedEffect(draggingUid) {
      val uid = draggingUid ?: return@LaunchedEffect
      while (draggingUid == uid) {
        val curIdx = workingRows.indexOfFirst { it.uid == uid }
        if (curIdx >= 0) {
          val listItemIndex = curIdx + headerCount
          val info = listState.layoutInfo
          val visible = info.visibleItemsInfo.firstOrNull { it.index == listItemIndex }
          if (visible != null) {
            val topEdge = visible.offset + dragOffsetY
            val bottomEdge = topEdge + visible.size
            val viewportH = info.viewportEndOffset - info.viewportStartOffset
            val scrollStep = when {
              topEdge < viewportH * 0.14f -> -18f
              bottomEdge > viewportH * 0.86f -> 18f
              else -> 0f
            }
            if (scrollStep != 0f) {
              listState.scrollBy(scrollStep)
            }
          }
        }
        delay(16L)
      }
    }
    if (detail.platform == MusicPlatform.BILIBILI && tracks.isNotEmpty()) {
      val app = catalog.app
      LaunchedEffect(tracks, listState) {
        // Item 0 is the header. Warm just the next four covers and cancel on a fast fling.
        androidx.compose.runtime.snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
          .distinctUntilChanged().collectLatest { next ->
            if (next == 0) return@collectLatest
            kotlinx.coroutines.delay(90)
            coroutineScope {
              for (i in next until minOf(next + 4, tracks.size)) {
                val url = tracks[i].coverUrl(160)
                if (url.isNotBlank()) launch {
                  app.imageLoader.execute(ImageRequest.Builder(app).data(url).size(192).build())
                }
              }
            }
          }
      }
    }
    var lastStyleResult by remember(playlistKey) { mutableStateOf(styles?.result) }
    LaunchedEffect(styles?.result) {
      val nextStyle = styles?.result
      if (styles != null && lastStyleResult != null && nextStyle != lastStyleResult) {
        scrollStore.remove(playlistKey)
        listState.scrollToItem(0)
      }
      lastStyleResult = nextStyle
    }
    val overscroll = rememberCloudyOverscrollEffect()
    val fullMotion = !LocalGlassStyle.current.prefs.powerSaver &&
      LocalGlassStyle.current.prefs.motionLevel == MotionLevel.FULL
    val refreshState = rememberMochiRefreshState(overscroll = overscroll, listState = listState) {
      if (isPullRefreshing) return@rememberMochiRefreshState
      pendingRestore = false
      isPullRefreshing = true
      failure = false
      try {
        if (styles != null) {
          styles.refresh(true, api::dailyStyle)
        } else {
          val entry = multiSource.loadPlaylistDetail(playlistSummary, forceRefresh = true)
          loaded = entry.playlistWithSongs
          hasMore = entry.hasMore
        }
      } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
      } catch (_: Exception) {
        catalog.toast("刷新歌单失败，请稍后重试")
      } finally {
        isPullRefreshing = false
      }
    }
    Box(
      modifier = Modifier
        .fillMaxSize()
        .padding(top = inner.calculateTopPadding()),
    ) {
      LazyColumn(
        state = listState,
        overscrollEffect = overscroll,
        flingBehavior = MochiScrollDefaults.flingBehavior(),
        modifier = Modifier
          .fillMaxSize()
          .fadePage(top = 0.dp, span = 14.dp)
          .mochiRefreshHold(refreshState)
          .cloudyShortListBounce(overscroll, listState::canScrollAny)
          .mochiListBehavior(listState, velocityBlur = fullMotion),
        contentPadding = PaddingValues(
          top = 10.dp,
          bottom = bottomInset + 20.dp,
        ),
      ) {
        item(key = "playlist_header") {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
          val wide = maxWidth >= 505.dp
          val commentLabel = when {
            detail.id == 0L -> "评论"
            detail.commentCount > 0 -> "评论 ${countLabel(detail.commentCount.toLong())}"
            else -> "评论"
          }
          // Three equal-width, equal-height centered pill action buttons matching reference image 2
          val actions: @Composable () -> Unit = {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              ActionPill(
                icon = Icons.Rounded.PlayArrow,
                label = "播放",
                emphasized = true,
                enabled = tracks.isNotEmpty(),
                modifier = Modifier.weight(1f),
                onClick = { onPlayTracks(tracks, 0, PlayMode.ORDER) },
              )
              ActionPill(
                icon = Icons.Rounded.Shuffle,
                label = "随机",
                emphasized = false,
                enabled = tracks.isNotEmpty(),
                modifier = Modifier.weight(1f),
                onClick = { onPlayTracks(tracks, tracks.indices.random(), PlayMode.SHUFFLE) },
              )
              ActionPill(
                icon = Icons.Rounded.ChatBubbleOutline,
                label = commentLabel,
                emphasized = false,
                enabled = detail.commentsFor(tracks.firstOrNull()) != null,
                modifier = Modifier.weight(1f),
                onClick = { comments = true },
              )
            }
          }

          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
              AsyncImage(
                model = detail.cover(480),
                contentDescription = detail.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                  .size(if (wide) 148.dp else 104.dp)
                  .clip(MochiRoundedRectangle(14.dp))
                  .background(MaterialTheme.colorScheme.surfaceVariant),
              )
              Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val info = listOfNotNull(
                  detail.updateFrequency.ifBlank {
                    when {
                      detail.platform == MusicPlatform.LOCAL -> "聚合歌单"
                      detail.platform != MusicPlatform.NETEASE -> detail.platform.displayName
                      detail.deckPage != null -> "推荐"
                      else -> "歌单"
                    }
                  },
                  maxOf(detail.trackCount, tracks.size).takeIf { it > 0 }?.let { "$it 首" },
                  detail.playCount.takeIf { it > 0 }?.let { "${countLabel(it.toLong())}次播放" },
                )
                Text(
                  info.joinToString(" · "),
                  color = MaterialTheme.colorScheme.primary,
                  fontWeight = FontWeight.SemiBold,
                  style = MaterialTheme.typography.labelMedium,
                )
                Text(
                  detail.name,
                  fontWeight = FontWeight.Bold,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                  style = if (wide) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                )
                if (detail.creator.nickname.isNotBlank()) {
                  Text(
                    detail.creator.nickname,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { introAnchorRef.rect = it.boundsInWindow() }
                    .clickable(enabled = detail.description.isNotBlank()) { showIntroDialog = true },
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    detail.description.ifBlank { if (loading) "正在加载…" else "暂无简介" },
                    Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  if (detail.description.isNotBlank()) {
                    Icon(
                      Icons.Rounded.ChevronRight,
                      contentDescription = "查看完整简介",
                      tint = MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.size(18.dp),
                    )
                  }
                }
                if (wide) actions()
              }
            }
            if (!wide) actions()
          }
        }
      }

      when {
        isBlockingLoading -> item(key = "playlist_loading") {
          Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
          }
        }
        tracks.isEmpty() -> item(key = "playlist_empty") {
          Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
              when {
                failure -> "加载歌单失败"
                styles != null -> styles.error ?: "暂无风格推荐，试试换风格"
                detail.deckPage == DeckPageId.WEEK -> "最近一周暂无可用的听歌排行"
                else -> "暂无可用曲目"
              },
            )
            MochiButton(onClick = { reload++ }, style = MochiButtonStyle.Tonal) { Text("重新加载") }
          }
        }
        else -> {
          if (canReorderTracks && workingRows.size > 1) {
            item(key = "reorder_hint") {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = "共 ${workingRows.size} 首",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = if (draggingUid != null) "松开即可保存顺序" else "长按歌曲可上下拖动排序",
                  style = MaterialTheme.typography.labelSmall,
                  color = if (draggingUid != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                )
              }
            }
          }
          itemsIndexed(workingRows, key = { _, row -> row.uid }) { index, row ->
            val isDragging = draggingUid == row.uid
            val track = row.track
            val dragModifier = if (canReorderTracks && workingRows.size > 1) {
              Modifier
                .onSizeChanged { sz ->
                  if (sz.height > 0) itemHeights[row.uid] = sz.height.toFloat()
                }
                .zIndex(if (isDragging) 3f else 0f)
                .graphicsLayer {
                  if (isDragging) {
                    translationY = dragOffsetY
                    scaleX = 1.02f
                    scaleY = 1.02f
                    shadowElevation = 10.dp.toPx()
                  }
                }
                .pointerInput(row.uid) {
                  detectDragGesturesAfterLongPress(
                    onDragStart = {
                      val start = workingRows.indexOfFirst { it.uid == row.uid }
                      if (start >= 0) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        draggingUid = row.uid
                        dragStartIndex = start
                        dragOffsetY = 0f
                      }
                    },
                    onDrag = { change, dragAmount ->
                      change.consume()
                      if (draggingUid != row.uid) return@detectDragGesturesAfterLongPress
                      dragOffsetY += dragAmount.y
                      var curIdx = workingRows.indexOfFirst { it.uid == row.uid }
                      val rowH = itemHeights[row.uid] ?: defaultRowHeightPx
                      while (curIdx in 0 until workingRows.lastIndex && dragOffsetY > rowH * 0.55f) {
                        val moved = workingRows.removeAt(curIdx)
                        workingRows.add(curIdx + 1, moved)
                        dragOffsetY -= rowH
                        curIdx += 1
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                      }
                      while (curIdx > 0 && dragOffsetY < -rowH * 0.55f) {
                        val moved = workingRows.removeAt(curIdx)
                        workingRows.add(curIdx - 1, moved)
                        dragOffsetY += rowH
                        curIdx -= 1
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                      }
                    },
                    onDragEnd = {
                      val endIdx = workingRows.indexOfFirst { it.uid == row.uid }
                      val moved = dragStartIndex >= 0 && endIdx >= 0 && endIdx != dragStartIndex
                      draggingUid = null
                      dragOffsetY = 0f
                      dragStartIndex = -1
                      if (moved) {
                        persistTrackOrder(workingRows.map { it.track }, feedback = "已调整歌曲顺序")
                      }
                    },
                    onDragCancel = {
                      draggingUid = null
                      dragOffsetY = 0f
                      dragStartIndex = -1
                    },
                  )
                }
            } else Modifier

            TrackRow(
              track = track,
              index = index + 1,
              isCurrent = track.id == currentTrackId,
              onPlayNext = onPlayNext,
              onMoreClick = { anchor -> moreTarget = track to anchor },
              isDragging = isDragging,
              enableRowLongClick = !canReorderTracks,
              onClick = { onPlayTracks(tracks, index, null) },
              modifier = dragModifier,
            )
          }
          if (loadingMore || hasMore) {
            item(key = "load_more_footer") {
              Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                contentAlignment = Alignment.Center,
              ) {
                if (loadingMore) {
                  CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                } else {
                  Text(
                    text = "上滑加载更多歌曲…",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
        }
      }
      }
      MochiRefreshIndicator(
        state = refreshState,
        modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp),
      )
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommentsSheet(detail: Playlist, currentId: Long?, api: NeteaseApi, dismiss: () -> Unit) {
  val songs = detail.tracks
  var index by remember { mutableIntStateOf(songs.indexOfFirst { it.id == currentId }.coerceAtLeast(0)) }
  val thread = detail.commentsFor(songs.getOrNull(index)) ?: return
  ThreadSheet(api, thread, dismiss) {
    if (detail.id == 0L) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        MochiIconButton(onClick = { index = (index - 1 + songs.size) % songs.size }, style = MochiButtonStyle.Text) {
          Icon(Icons.Rounded.ChevronLeft, "上一首评论")
        }
        Text(songs[index].name, Modifier.weight(1f), fontWeight = FontWeight.Bold, maxLines = 1,
          overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        MochiIconButton(onClick = { index = (index + 1) % songs.size }, style = MochiButtonStyle.Text) {
          Icon(Icons.Rounded.ChevronRight, "下一首评论")
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThreadSheet(api: NeteaseApi, thread: String, dismiss: () -> Unit, header: @Composable () -> Unit) {
  FloatingGlassSheet(onDismiss = dismiss) {
    Column(Modifier.fillMaxWidth().heightIn(max = 500.dp).padding(horizontal = 18.dp)) {
      header()
      key(thread) { CommentList(api, thread) }
    }
  }
}

@Composable
private fun CommentList(api: NeteaseApi, thread: String) {
  var data by remember { mutableStateOf(ThreadComments()) }
  var offset by remember { mutableIntStateOf(0) }
  var retry by remember { mutableIntStateOf(0) }
  var failed by remember { mutableStateOf(false) }
  var loading by remember { mutableStateOf(true) }
  LaunchedEffect(offset, retry) {
    failed = false
    loading = true
    runCatching { api.comments(thread, offset) }.onSuccess { next ->
      data = next.copy(
        hotComments = if (offset == 0) next.hotComments else data.hotComments,
        comments = data.comments + next.comments,
        more = next.more && next.comments.isNotEmpty(),
      )
    }.onFailure { failed = true }
    loading = false
  }
  val commentListState = rememberLazyListState()
  val commentOverscroll = rememberCloudyOverscrollEffect()
  LazyColumn(
    Modifier
      .fillMaxWidth()
      .fillMaxHeight()
      .cloudyShortListBounce(commentOverscroll, commentListState::canScrollAny, allowPositive = false),
    state = commentListState,
    overscrollEffect = commentOverscroll,
    flingBehavior = MochiScrollDefaults.flingBehavior(),
    contentPadding = PaddingValues(bottom = 16.dp),
    verticalArrangement = Arrangement.spacedBy(13.dp),
  ) {
    if (data.hotComments.isNotEmpty()) {
      item { Text("精彩评论", fontWeight = FontWeight.Bold) }
      items(data.hotComments) { Comment(it) }
    }
    if (data.comments.isNotEmpty()) {
      item { Text("最新评论 · ${data.total}", fontWeight = FontWeight.Bold) }
      items(data.comments) { Comment(it) }
    }
    item {
      Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
        when {
          loading -> CircularProgressIndicator()
          failed -> MochiButton(onClick = { retry++ }, style = MochiButtonStyle.Text) { Text("评论加载失败，点击重试") }
          data.more -> MochiButton(onClick = { offset = data.comments.size }, style = MochiButtonStyle.Text) { Text("加载更多评论") }
          data.total == 0 -> Text("还没有评论")
        }
      }
    }
  }
}

@Composable
private fun Comment(entry: MusicComment) {
  Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
        entry.user.nickname,
        Modifier.weight(1f),
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        "${Instant.ofEpochMilli(entry.time).atZone(ZoneId.systemDefault()).toLocalDate()}  ·  ${entry.likedCount} 赞",
        style = MaterialTheme.typography.labelSmall,
      )
    }
    Text(entry.content, style = MaterialTheme.typography.bodyMedium)
  }
}
