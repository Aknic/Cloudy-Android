package com.cloudy.player.ui.catalog

import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cloudy.player.data.netease.*
import com.cloudy.player.player.PlayMode
import com.cloudy.player.ui.components.TrackRow
import com.cloudy.player.ui.playlist.ThreadSheet
import com.cloudy.player.ui.playlist.countLabel
import com.cloudy.player.ui.visual.*
import com.cloudy.player.ui.mochi.canScrollAny
import com.cloudy.player.ui.mochi.cloudyShortListBounce
import com.cloudy.player.ui.mochi.mochiListBehavior
import com.cloudy.player.ui.mochi.rememberCloudyOverscrollEffect
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

// Each entry owns the scroll position and fetched data of one screen in the back stack.
internal class CatalogPage(val entry: SearchEntry, val depth: Int, val fromPlayer: Boolean) {
  val artist = entry.kind == SearchKind.ARTIST
  val list = LazyListState()
  var profile by mutableStateOf<CatalogProfile?>(null)
  var counts by mutableStateOf<NeteaseApi.AlbumCounts?>(null)
  var tab by mutableIntStateOf(0)
  var expanded by mutableStateOf(false)
  var latest by mutableStateOf<List<Track>?>(null)
  var events by mutableStateOf<List<Pair<Long, String>>?>(null)
  var albums by mutableStateOf<List<SearchEntry>?>(null)
  var more by mutableStateOf(false)
  var offset by mutableIntStateOf(0)
}

private fun date(time: Long) = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate().toString()

@Composable
internal fun CatalogScreen(page: CatalogPage, currentTrackId: Long?, back: () -> Unit) {
  val state = LocalCatalog.current
  val entry = page.entry
  val artist = page.artist
  val tab = page.tab
  val api = state.api
  val prefs by state.app.sessionStore.preferences.collectAsState()
  var retry by remember { mutableIntStateOf(0) }
  var failed by remember { mutableStateOf(false) }
  var comments by remember { mutableStateOf(false) }
  var downloads by remember { mutableStateOf(false) }
  val isNetease = entry.platform == MusicPlatform.NETEASE
  LaunchedEffect(page, state) { if (isNetease) runCatching { state.refresh(entry.kind) } }
  LaunchedEffect(page, retry) {
    if (isNetease && !artist && page.counts == null) page.counts = runCatching { api.albumCounts(entry.id) }.getOrNull()
  }
  LaunchedEffect(page, tab, retry, page.offset) {
    failed = false
    try {
      if (page.profile == null) page.profile = state.app.multiSource.getCatalogProfile(entry)
      if (entry.platform == MusicPlatform.QQ) {
        if (tab == 1 && page.latest == null) page.latest = state.app.qqMusicApi.getArtistDetail(entry.sourceId,entry,true).songs
        if (tab == 2 && (page.albums == null || page.albums?.size == page.offset)) {
          val next = state.app.qqMusicApi.artistAlbums(entry.sourceId,page.offset)
          page.albums = (page.albums.orEmpty() + next).distinctBy { it.id }
          page.more = next.size == 40 && page.albums.orEmpty().size > page.offset
        }
      }
      if (isNetease && tab == 1 && page.latest == null) page.latest = api.latestSongs(entry.id)
      if (isNetease && tab == 2 && (page.albums == null || page.albums?.size == page.offset)) {
        val next = api.artistAlbums(entry.id, page.offset)
        page.albums = page.albums.orEmpty() + next
        page.more = next.size == 40
      }
      if (isNetease && tab == 3 && page.events == null) page.events = page.profile?.accountId?.takeIf { it > 0 }
        ?.let { api.artistEvents(it) }.orEmpty()
    } catch (e: kotlinx.coroutines.CancellationException) {
      throw e
    } catch (_: Exception) {
      failed = true
    }
  }
  val profile = page.profile
  val all = if (tab == 1) page.latest.orEmpty() else profile?.songs.orEmpty()
  val songs = remember(all, prefs.hiddenAlbumSongs) {
    if (artist) all else all.filterNot { it.id in prefs.hiddenAlbumSongs }
  }
  fun play(index: Int, shuffle: Boolean = false) {
    if (index !in songs.indices) return
    state.app.playerController.playQueue(songs, index, if (shuffle) PlayMode.SHUFFLE else PlayMode.ORDER)
  }

  if (comments && entry.platform == MusicPlatform.QQ) QqComments(profile?.qqAlbumId ?: 0) { comments = false }
  else if (comments) ThreadSheet(api, "R_AL_3_${entry.id}", { comments = false }) {
    Text("专辑评论", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 12.dp))
  }
  CloudyGrowDialog(visible = downloads, onDismiss = { downloads = false }) {
    AlbumDownload(all) { downloads = false }
  }
  val inset = LocalBottomContentPadding.current
  Column(Modifier.fillMaxSize().statusBarsPadding()) {
    EdgeBar {
      Row(verticalAlignment = Alignment.CenterVertically) {
        MochiIconButton(onClick = back, style = MochiButtonStyle.Text) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") }
        Text(if (page.list.firstVisibleItemIndex > 0) entry.title else if (artist) "歌手主页" else "专辑详情",
          modifier = Modifier.padding(end = 18.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
          style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
      }
    }
    val fullMotion = !prefs.powerSaver && prefs.motionLevel == MotionLevel.FULL
    val catOverscroll = rememberCloudyOverscrollEffect()
    LazyColumn(
      Modifier
        .fillMaxSize()
        .fadePage(top = 0.dp)
        .cloudyShortListBounce(catOverscroll, page.list::canScrollAny)
        .mochiListBehavior(page.list, velocityBlur = fullMotion),
      state = page.list,
      overscrollEffect = catOverscroll,
      flingBehavior = MochiScrollDefaults.flingBehavior(),
      contentPadding = PaddingValues(bottom = inset + 24.dp),
    ) {
      item {
        CatalogHeader(page, songs, play = { play(0) }, shuffle = { play(songs.indices.random(), true) },
          comments = { comments = true }, download = { downloads = true })
        if (!artist && songs.size < all.size) MochiButton({
          state.app.sessionStore.updatePreferences { it.copy(hiddenAlbumSongs = it.hiddenAlbumSongs - all.map { s -> s.id }.toSet()) }
        }, style = MochiButtonStyle.Text) { Text("恢复隐藏的 ${all.size - songs.size} 首歌") }
        if (artist) SingleChoiceChips(
          labels = if (isNetease) listOf("热门", "最新", "专辑", "动态") else listOf("热门", "最新", "专辑"),
          selected = tab,
          modifier = Modifier.fillMaxWidth(),
          contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
          spacing = 8.dp,
        ) { page.tab = it }
        else if (all.isNotEmpty()) {
          val minutes = all.sumOf { it.durationMs } / 60000L
          Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("共 ${all.size} 首" + if (minutes > 0) "  ·  $minutes 分钟" else "",
              Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            MochiIconButton({ play(songs.indices.random(), true) }, enabled = songs.isNotEmpty(), style = MochiButtonStyle.Text) {
              Icon(Icons.Rounded.Shuffle, "随机播放", Modifier.size(20.dp))
            }
          }
        }
      }
      when {
        failed -> item { MochiButton({ retry++ }, style = MochiButtonStyle.Text) { Text("加载失败，点击重试") } }
        profile == null || tab == 1 && page.latest == null || tab == 2 && page.albums == null ||
          tab == 3 && page.events == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(18.dp)) }
        tab == 3 -> {
          if (page.events.isNullOrEmpty()) item { Text("暂无公开文字动态", Modifier.padding(18.dp)) }
          items(page.events.orEmpty()) { (time, text) ->
            Column(Modifier.padding(18.dp)) {
              Text(date(time), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
              Text(text, Modifier.padding(top = 6.dp))
            }
          }
        }
        tab == 2 -> {
          if (page.albums.isNullOrEmpty()) item { Text("暂无专辑", Modifier.padding(18.dp)) }
          items(page.albums.orEmpty()) { album ->
            Row(Modifier.fillMaxWidth().clickable { state.open(album) }.padding(horizontal = 16.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically) {
              AsyncImage(sizedCoverUrl(album.image,180), null, Modifier.size(54.dp).clip(RoundedCornerShape(9.dp)))
              Text(album.title, Modifier.padding(start = 14.dp), fontWeight = FontWeight.SemiBold)
            }
          }
          if (page.more) item { MochiButton({ page.offset = page.albums.orEmpty().size }, style = MochiButtonStyle.Tonal) { Text("加载更多专辑") } }
        }
        else -> {
          if (songs.isEmpty()) item { Text("暂无曲目", Modifier.padding(20.dp)) }
          itemsIndexed(songs) { index, song ->
            TrackRow(song, index + 1, isCurrent = currentTrackId == song.id,
              onPlayNext = state.app.playerController::playNextInQueue, onClick = { play(index) })
          }
        }
      }
    }
  }
}

@Composable
private fun CatalogHeader(page: CatalogPage, songs: List<Track>, play: () -> Unit, shuffle: () -> Unit,
  comments: () -> Unit, download: () -> Unit) {
  val state = LocalCatalog.current
  val context = LocalContext.current
  val profile = page.profile
  val artist = page.artist
  val item = profile?.entry ?: page.entry
  val colors = MaterialTheme.colorScheme
  val counts = page.counts
  val info: @Composable (Boolean) -> Unit = { wide ->
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
      Text(item.kind.label, style = MaterialTheme.typography.labelLarge, color = colors.primary, fontWeight = FontWeight.Bold)
      Text(item.title, style = if (wide) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 25.sp), fontWeight = FontWeight.ExtraBold,
        maxLines = 3, overflow = TextOverflow.Ellipsis)
      val subtitle = item.subtitle.ifBlank { page.entry.subtitle }
      if (subtitle.isNotBlank()) Text(subtitle,
        Modifier.clickable(enabled = !artist && profile != null) {
          if (item.platform == MusicPlatform.QQ) {
            val track = profile?.songs?.firstOrNull()
            val mid = track?.sourceArtistIds?.firstOrNull()
            if (!mid.isNullOrBlank()) state.open(SearchEntry(SearchKind.ARTIST, syntheticSourceId(MusicPlatform.QQ,"ar:$mid"),
              track.artists.firstOrNull()?.name ?: subtitle, platform = MusicPlatform.QQ, sourceId = mid))
          } else state.artists(profile!!.creators)
        },
        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
      if (!artist && profile != null) Text(listOfNotNull(profile.published.takeIf { it > 0 }?.let(::date),
        "${profile.songs.size} 首").joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
  }
  val bio: @Composable () -> Unit = {
    if (!profile?.bio.isNullOrBlank()) {
      var truncated by remember(profile.bio) { mutableStateOf(false) }
      Row(Modifier.fillMaxWidth().clickable { page.expanded = !page.expanded }, verticalAlignment = Alignment.Bottom) {
        Text(profile.bio.trim(), Modifier.weight(1f), maxLines = if (page.expanded) Int.MAX_VALUE else 2,
          onTextLayout = { if (!page.expanded) truncated = it.hasVisualOverflow },
          overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        if (page.expanded || truncated) Text(if (page.expanded) "收起" else "全部 ›",
          Modifier.padding(start = 6.dp), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)
      }
    }
  }
  val actions: @Composable (Boolean) -> Unit = { compact ->
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      ActionPill(
        icon = Icons.Rounded.PlayArrow,
        label = "播放",
        modifier = Modifier.weight(1f),
        compact = compact,
        emphasized = true,
        enabled = songs.isNotEmpty(),
        onClick = play,
      )
      if (artist) {
        ActionPill(
          icon = Icons.Rounded.Shuffle,
          label = "随机",
          modifier = Modifier.weight(1f),
          compact = compact,
          enabled = songs.isNotEmpty(),
          onClick = shuffle,
        )
      }
      if (item.platform == MusicPlatform.NETEASE) Favorite(
        kind = item.kind,
        id = item.id,
        initial = profile?.saved == true,
        count = counts?.subCount,
        compact = compact,
        entry = profile?.entry ?: item,
        modifier = Modifier.weight(1f),
      )
      if (item.platform == MusicPlatform.QQ) {
        val scope = rememberCoroutineScope()
        val account by state.app.multiAccountStore.qqAccount.collectAsState()
        var saved by remember(item.id,account) { mutableStateOf<Boolean?>(null) }
        var busy by remember(item.id) { mutableStateOf(false) }
        LaunchedEffect(item.id,account,state.revision) {
          if (account != null) runCatching { state.app.qqMusicApi.getCollection(item.kind,true) }
            .onSuccess { list -> saved = list.any { it.sourceId == item.sourceId } }
        }
        val active = saved == true
        val label = if (artist) (if (active) "已关注" else "关注") else (if (active) "已收藏" else "收藏")
        ActionPill(if (artist) (if (active) Icons.Rounded.Check else Icons.Rounded.Add)
          else if (active) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
          if (compact && active) "收藏" else label,Modifier.weight(1f),description=label,compact=compact,marked=active,heart=active && !artist,
          enabled = !busy && (artist || (profile?.qqAlbumId ?: 0)>0)) {
          when {
            account == null -> state.toast("请先登录 QQ 音乐")
            saved == null -> state.toast("暂时无法确认收藏状态")
            else -> {
              busy = true
              scope.launch {
                try {
                  state.app.qqMusicApi.changeCollection(item,profile?.qqAlbumId ?: 0,!active)
                  saved = !active
                  state.revision++
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { state.toast("QQ 音乐操作失败，请稍后重试") }
                finally { busy = false }
              }
            }
          }
        }
      }
      if (!artist) {
        ActionPill(
          enabled = item.platform == MusicPlatform.NETEASE || (profile?.qqAlbumId ?: 0) > 0,
          icon = Icons.Rounded.ChatBubbleOutline,
          label = counts?.commentCount?.let(::countLabel) ?: "评论",
          modifier = Modifier.weight(1f),
          description = "专辑评论",
          compact = compact,
          onClick = comments,
        )
        ActionPill(
          icon = Icons.Rounded.Share,
          label = counts?.shareCount?.let(::countLabel) ?: "分享",
          modifier = Modifier.weight(1f),
          description = "分享专辑",
          compact = compact,
        ) {
          val url = if (item.platform == MusicPlatform.QQ) "https://y.qq.com/n/ryqq/albumDetail/${item.sourceId}"
            else "https://music.163.com/album?id=${item.id}"
          val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "《${item.title}》 · ${item.subtitle}  $url")
          context.startActivity(Intent.createChooser(intent, "分享专辑"))
        }
        ActionPill(
          icon = Icons.Rounded.Download,
          label = "下载",
          modifier = Modifier.weight(1f),
          description = "下载专辑",
          compact = compact,
          enabled = !profile?.songs.isNullOrEmpty(),
          onClick = download,
        )
      }
    }
  }
  BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
    val wide = maxWidth >= 590.dp
    val compact = !artist && maxWidth < 430.dp
    val side = if (wide) (maxWidth * 0.29f).coerceIn(168.dp, 224.dp) else (maxWidth * 0.34f).coerceIn(94.dp, 148.dp)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (wide) 24.dp else 16.dp)) {
        AsyncImage(sizedCoverUrl(item.image.ifBlank { page.entry.image }, 640), item.title,
          Modifier.size(side).clip(if (artist) CircleShape else RoundedCornerShape(16.dp)).background(colors.surfaceVariant),
          contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          info(wide)
          if (wide) { bio(); actions(false) }
        }
      }
      if (!wide) { bio(); actions(compact) }
    }
  }
}

@Composable
private fun AlbumDownload(tracks: List<Track>, dismiss: () -> Unit) {
  val state = LocalCatalog.current
  val ids = remember(tracks) { tracks.map { it.id }.toSet() }
  var selected by remember(ids) { mutableStateOf(ids) }
  GlassSurface(Modifier.fillMaxWidth(0.9f).widthIn(max = 510.dp).heightIn(max = 520.dp),
    place = GlassPlace.DIALOG, corner = 24.dp, source = LocalWindowScene.current, elevation = 0.dp) {
    Column(Modifier.padding(16.dp)) {
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("下载专辑", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        MochiIconButton(dismiss, style = MochiButtonStyle.Text) { Icon(Icons.Rounded.Close, "关闭") }
      }
      val dlState = rememberLazyListState()
      val dlOverscroll = rememberCloudyOverscrollEffect()
      LazyColumn(
        Modifier.weight(1f, fill = false).cloudyShortListBounce(dlOverscroll, dlState::canScrollAny),
        state = dlState,
        overscrollEffect = dlOverscroll,
        flingBehavior = MochiScrollDefaults.flingBehavior(),
      ) {
        items(tracks) { song ->
          val checked = song.id in selected
          Row(Modifier.fillMaxWidth().clickable { selected = if (checked) selected - song.id else selected + song.id },
            verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked, onCheckedChange = null, modifier = Modifier.padding(12.dp))
            Text(song.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
          }
        }
      }
      Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        MochiButton({ selected = if (selected == ids) emptySet() else ids }, style = MochiButtonStyle.Text) {
          Text(if (selected == ids) "取消全选" else "全选")
        }
        ActionPill(Icons.Rounded.Download, "下载 ${selected.size} 首", emphasized = true, enabled = selected.isNotEmpty()) {
          state.app.musicStorage.downloadAlbum(tracks.filter { it.id in selected })
          dismiss()
        }
      }
    }
  }
}

@Composable
internal fun QqComments(album: Long, track: Track? = null, dismiss: () -> Unit) {
  val api = LocalCatalog.current.app.qqMusicApi
  var tab by remember { mutableIntStateOf(0) }
  var retry by remember { mutableIntStateOf(0) }
  var comments by remember(tab) { mutableStateOf<List<Pair<String,String>>?>(null) }
  var failed by remember(tab) { mutableStateOf(false) }
  var page by remember(tab) { mutableIntStateOf(0) }
  var cursor by remember(tab) { mutableStateOf("") }
  var total by remember(tab) { mutableStateOf<Int?>(null) }
  var loading by remember(tab) { mutableStateOf(false) }
  LaunchedEffect(album, track?.id, tab, retry, page) {
    loading = true
    failed = false
    try {
      val data = api.comments(if (track == null) album else api.songNumericId(track), tab == 0,
        if (track == null) 2 else 1, page, cursor)
      comments = comments.orEmpty() + data.rows
      cursor = data.cursor
      total = data.total ?: total
    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
    catch (_: Exception) { failed = true }
    finally { loading = false }
  }
  CloudyGrowDialog(visible = true,onDismiss = dismiss) {
    GlassSurface(Modifier.fillMaxWidth(.92f).heightIn(max=530.dp),place=GlassPlace.DIALOG,
      corner=24.dp,source=LocalWindowScene.current,elevation=0.dp) {
      Column(Modifier.padding(16.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(if (track == null) "专辑评论" else "歌曲评论",fontWeight=FontWeight.Bold)
          SingleChoiceChips(listOf("精彩","最新"), tab, Modifier.weight(1f), spacing = 6.dp) { tab = it }
          MochiIconButton(dismiss, style = MochiButtonStyle.Text) { Icon(Icons.Rounded.Close,"关闭") }
        }
        when {
          failed && comments == null -> MochiButton({ retry++ }, style = MochiButtonStyle.Text) { Text("加载失败，点击重试") }
          comments == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
          comments.isNullOrEmpty() -> Text("暂无评论")
          else -> {
            val commentState = rememberLazyListState()
            val commentOverscroll = rememberCloudyOverscrollEffect()
            LazyColumn(
              Modifier.cloudyShortListBounce(commentOverscroll, commentState::canScrollAny),
              state = commentState,
              overscrollEffect = commentOverscroll,
              flingBehavior = MochiScrollDefaults.flingBehavior(),
              verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
              if (track != null) item {
                Text(track.name + (total?.let { " · $it 条" } ?: ""), style = MaterialTheme.typography.labelMedium)
              }
              items(comments.orEmpty()) { (nick, body) ->
                Column {
                  Text(nick, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                  Text(body, style = MaterialTheme.typography.bodyMedium)
                }
              }
              if (cursor.isNotEmpty()) item {
                MochiButton({ if (failed) retry++ else page++ }, enabled = !loading, style = MochiButtonStyle.Text) {
                  Text(if (failed) "加载失败，重试" else if (loading) "加载中…" else "加载更多")
                }
              }
            }
          }
        }
      }
    }
  }
}
