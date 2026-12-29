package com.cloudy.player.ui.nowplaying

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import com.cloudy.player.ui.mochi.HorizontalScrollTouchSlop
import com.cloudy.player.ui.mochi.RestoreTouchSlop
import com.cloudy.player.ui.mochi.canScrollAny
import com.cloudy.player.ui.mochi.cloudyShortListBounce
import com.cloudy.player.ui.mochi.rememberCloudyHorizontalOverscrollEffect
import com.cloudy.player.ui.mochi.rememberCloudyOverscrollEffect
import ui.feice.mochi.effect.elastic.mochiPressDeform
import ui.feice.mochi.effect.mask.mochiScrollFadeMask
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.effect.scroll.mochiScrollIndicator
import ui.feice.mochi.shape.MochiRoundedRectangle
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cloudy.player.data.netease.NeteaseApi
import com.cloudy.player.data.netease.Playlist
import com.cloudy.player.data.netease.SongWiki
import com.cloudy.player.data.netease.Track
import com.cloudy.player.data.netease.WikiArtist
import com.cloudy.player.data.netease.WikiCredit
import com.cloudy.player.data.netease.WikiFact
import com.cloudy.player.data.netease.WikiLine
import com.cloudy.player.data.netease.WikiPlaylist
import com.cloudy.player.data.netease.WikiSong
import com.cloudy.player.ui.visual.fadePage
import kotlinx.coroutines.launch

/**
 * Port of Cloudy's `ui_wiki.go` (百科 pane) adapted for mobile Now Playing:
 * displays 歌曲详情 (album + genre/language/release/version/BPM chips), 创作信息 (intro +
 * credits table), 获奖成就, 乐评, 关于艺人, 回忆坐标, 相似歌曲, 更多版本, and 相关歌单.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WikiPane(
  track: Track,
  api: NeteaseApi,
  cachedWiki: SongWiki?,
  onCacheWiki: (Long, SongWiki) -> Unit,
  onPlayTrack: (Track) -> Unit,
  onOpenPlaylist: (Playlist) -> Unit,
  modifier: Modifier = Modifier,
) {
  if (track.isLocal || track.platform != com.cloudy.player.data.netease.MusicPlatform.NETEASE || track.id <= 0L) {
    WikiEmptyState(
      if (track.isLocal) "本地歌曲暂无百科" else "${track.platform.displayName}曲目暂无网易云百科",
      modifier,
    )
    return
  }

  val scope = rememberCoroutineScope()
  var wiki by remember(track.id) { mutableStateOf(cachedWiki) }
  var loading by remember(track.id) { mutableStateOf(cachedWiki == null) }
  var failed by remember(track.id) { mutableStateOf(false) }
  var retry by remember(track.id) { mutableIntStateOf(0) }
  var openingSongId by remember(track.id) { mutableStateOf<Long?>(null) }
  var introExpanded by remember(track.id) { mutableStateOf(false) }
  val artistExpanded = remember(track.id) { mutableStateMapOf<Long, Boolean>() }

  LaunchedEffect(track.id, retry) {
    if (cachedWiki != null && retry == 0) {
      wiki = cachedWiki
      loading = false
      failed = false
      return@LaunchedEffect
    }
    loading = true
    failed = false
    runCatching { api.getSongWiki(track.id) }
      .onSuccess { fetched ->
        wiki = fetched
        onCacheWiki(track.id, fetched)
      }
      .onFailure {
        failed = true
      }
    loading = false
  }

  fun openSimilarSong(song: WikiSong) {
    if (openingSongId != null || song.id <= 0L) return
    openingSongId = song.id
    scope.launch {
      val detailed = runCatching { api.getSongDetails(listOf(song.id)).firstOrNull() }.getOrNull()
      openingSongId = null
      if (detailed != null) onPlayTrack(detailed)
    }
  }

  when {
    loading && wiki == null -> {
      Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = Color.White.copy(alpha = 0.85f), strokeWidth = 2.5.dp)
      }
    }
    failed && wiki == null -> {
      Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
      ) {
        Icon(Icons.Rounded.Info, null, tint = Color.White.copy(alpha = 0.42f), modifier = Modifier.size(34.dp))
        Spacer(Modifier.height(10.dp))
        Text("百科加载失败", color = Color.White.copy(alpha = 0.72f), fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(12.dp))
        Box(
          modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.14f))
            .clickable { retry++ }
            .padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
          Text("重试", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
      }
    }
    else -> {
      val data = wiki ?: SongWiki()
      val effectiveAlbum = data.album ?: track.album.takeIf { it.name.isNotBlank() }?.let {
        WikiSong(id = it.id, name = it.name, coverUrl = it.picUrl)
      }
      if (data.isEmpty && effectiveAlbum == null) {
        WikiEmptyState("这首歌还没有百科", modifier)
        return
      }

      val wikiListState = rememberLazyListState()
      val wikiOverscroll = rememberCloudyOverscrollEffect()
      LazyColumn(
        state = wikiListState,
        overscrollEffect = wikiOverscroll,
        flingBehavior = MochiScrollDefaults.flingBehavior(),
        modifier = modifier
          .fillMaxSize()
          .fadePage(top = 0.dp, bottom = 0.dp, span = 14.dp, bottomSpan = 16.dp)
          .cloudyShortListBounce(wikiOverscroll, wikiListState::canScrollAny)
          .mochiScrollIndicator(wikiListState),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        // 1. 回忆坐标 (listener history, when logged in)
        if (data.memory.isNotEmpty()) {
          item(key = "memory_hdr") { WikiHeading("回忆坐标") }
          item(key = "memory_grid") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              data.memory.chunked(2).forEach { pair ->
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  pair.forEach { line ->
                    WikiMemoryTile(line, Modifier.weight(1f))
                  }
                  if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
              }
            }
          }
        }

        // 2. 歌曲详情 (Album row + 曲风/语种/发行时间/发行版本/BPM/影视节目 chips)
        if (effectiveAlbum != null || data.facts.isNotEmpty() || data.shows.isNotEmpty()) {
          item(key = "detail_hdr") { WikiHeading("歌曲详情") }
          if (effectiveAlbum != null) {
            item(key = "detail_album") {
              WikiAlbumRow(album = if (track.album.id > 0) effectiveAlbum.copy(id = track.album.id) else effectiveAlbum)
            }
          }
          items(data.facts, key = { "fact_${it.label}" }) { fact ->
            WikiFactRow(fact = fact)
          }
          if (data.shows.isNotEmpty()) {
            item(key = "detail_shows") {
              WikiFactRow(fact = WikiFact(label = "影视节目", values = data.shows))
            }
          }
        }

        // 3. 创作信息 (Intro + Credits table card)
        if (data.intro.isNotBlank() || data.credits.isNotEmpty()) {
          item(key = "credits_hdr") { WikiHeading("创作信息") }
          if (data.intro.isNotBlank()) {
            item(key = "credits_intro") {
              WikiExpandableText(
                text = data.intro,
                collapsedLines = 4,
                expanded = introExpanded,
                onToggle = { introExpanded = !introExpanded },
              )
            }
          }
          if (data.credits.isNotEmpty()) {
            item(key = "credits_card") {
              WikiCreditsCard(credits = data.credits)
            }
          }
        }

        // 4. 获奖成就
        if (data.awards.isNotEmpty() || data.albumAwards.isNotEmpty()) {
          item(key = "awards_hdr") { WikiHeading("获奖成就") }
          item(key = "awards_card") {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = 0.08f))
                .padding(horizontal = 14.dp, vertical = 10.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              data.awards.forEach { line ->
                WikiAwardRow(title = line.title, detail = line.detail)
              }
              data.albumAwards.forEach { line ->
                val detail = if (line.detail.isNotBlank()) "专辑 · ${line.detail}" else "专辑"
                WikiAwardRow(title = line.title, detail = detail)
              }
            }
          }
        }

        // 5. 乐评
        data.review?.let { review ->
          item(key = "review_hdr") { WikiHeading("乐评") }
          item(key = "review_card") {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = 0.08f))
                .padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = review.text,
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 13.5.sp,
                lineHeight = 21.sp,
              )
              if (review.by.isNotBlank()) {
                Text(
                  text = "—— ${review.by}",
                  color = Color.White.copy(alpha = 0.56f),
                  fontSize = 12.sp,
                  modifier = Modifier.align(Alignment.End),
                )
              }
            }
          }
        }

        // 6. 关于艺人 (Artist cards matching reference image 3)
        if (data.artists.isNotEmpty()) {
          item(key = "artists_hdr") { WikiHeading("关于艺人") }
          items(data.artists, key = { "artist_${it.id}_${it.name}" }) { artist ->
            val open = artistExpanded[artist.id] == true
            WikiArtistCard(
              artist = artist,
              expanded = open,
              onToggle = { artistExpanded[artist.id] = !open },
            )
          }
        }

        // 7. 相似歌曲
        if (data.similar.isNotEmpty()) {
          item(key = "similar_hdr") { WikiHeading("相似歌曲") }
          item(key = "similar_row") {
            val simState = rememberLazyListState()
            val simOverscroll = rememberCloudyHorizontalOverscrollEffect()
            HorizontalScrollTouchSlop(multiplier = 1.9f) {
              LazyRow(
                state = simState,
                overscrollEffect = simOverscroll,
                flingBehavior = MochiScrollDefaults.flingBehavior(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                  .cloudyShortListBounce(simOverscroll, simState::canScrollAny, vertical = false)
                  .mochiScrollFadeMask(simState, extent = 14.dp, vertical = false),
              ) {
                items(data.similar, key = { "sim_${it.id}" }) { song ->
                  RestoreTouchSlop {
                    WikiSongCard(
                      song = song,
                      opening = openingSongId == song.id,
                      onClick = { openSimilarSong(song) },
                    )
                  }
                }
              }
            }
          }
        }

        // 8. 更多版本
        if (data.versions.isNotEmpty()) {
          item(key = "versions_hdr") { WikiHeading("更多版本") }
          items(data.versions, key = { "ver_${it.id}" }) { version ->
            WikiVersionRow(
              song = version,
              opening = openingSongId == version.id,
              onClick = { openSimilarSong(version) },
            )
          }
        }

        // 9. 相关歌单
        if (data.playlists.isNotEmpty()) {
          item(key = "playlists_hdr") { WikiHeading("相关歌单") }
          item(key = "playlists_row") {
            val plState = rememberLazyListState()
            val plOverscroll = rememberCloudyHorizontalOverscrollEffect()
            HorizontalScrollTouchSlop(multiplier = 1.9f) {
              LazyRow(
                state = plState,
                overscrollEffect = plOverscroll,
                flingBehavior = MochiScrollDefaults.flingBehavior(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                  .cloudyShortListBounce(plOverscroll, plState::canScrollAny, vertical = false)
                  .mochiScrollFadeMask(plState, extent = 14.dp, vertical = false),
              ) {
                items(data.playlists, key = { "wpl_${it.id}" }) { pl ->
                  RestoreTouchSlop {
                    WikiPlaylistCard(
                      playlist = pl,
                      onClick = {
                        onOpenPlaylist(Playlist(id = pl.id, name = pl.name, coverUrl = pl.coverUrl))
                      },
                    )
                  }
                }
              }
            }
          }
        }

        item { Spacer(Modifier.height(10.dp)) }
      }
    }
  }
}

@Composable
private fun WikiEmptyState(message: String, modifier: Modifier = Modifier) {
  Column(
    modifier = modifier.fillMaxSize().padding(24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Icon(Icons.Rounded.Info, null, tint = Color.White.copy(alpha = 0.34f), modifier = Modifier.size(36.dp))
    Spacer(Modifier.height(10.dp))
    Text(message, color = Color.White.copy(alpha = 0.60f), fontSize = 15.sp, fontWeight = FontWeight.Medium)
  }
}

@Composable
private fun WikiHeading(text: String) {
  Text(
    text = text,
    color = Color.White.copy(alpha = 0.88f),
    fontSize = 13.5.sp,
    fontWeight = FontWeight.Bold,
    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
  )
}

@Composable
private fun WikiMemoryTile(line: WikiLine, modifier: Modifier = Modifier) {
  Column(
    modifier = modifier
      .clip(RoundedCornerShape(14.dp))
      .background(Color.White.copy(alpha = 0.08f))
      .padding(horizontal = 12.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Text(line.title, color = Color.White.copy(alpha = 0.58f), fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(line.detail, color = Color.White.copy(alpha = 0.92f), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
  }
}

@Composable
private fun WikiAlbumRow(album: WikiSong) {
  val catalog = com.cloudy.player.ui.catalog.LocalCatalog.current
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(14.dp))
      .background(Color.White.copy(alpha = 0.07f))
      .clickable { catalog.open(com.cloudy.player.data.netease.SearchEntry(com.cloudy.player.data.netease.SearchKind.ALBUM,album.id,album.name,image = album.coverUrl)) }
      .padding(horizontal = 10.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Box(
      modifier = Modifier
        .size(44.dp)
        .clip(RoundedCornerShape(8.dp))
        .background(Color.White.copy(alpha = 0.12f)),
      contentAlignment = Alignment.Center,
    ) {
      Icon(Icons.Rounded.Album, null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(22.dp))
      val cover = album.cover(160)
      if (cover.isNotBlank()) {
        AsyncImage(
          model = cover,
          contentDescription = album.name,
          contentScale = ContentScale.Crop,
          modifier = Modifier.fillMaxSize(),
        )
      }
    }
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Text("专辑", color = Color.White.copy(alpha = 0.56f), fontSize = 11.5.sp)
      Text(
        text = album.name,
        color = Color.White.copy(alpha = 0.94f),
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
    Icon(
      imageVector = Icons.Rounded.ChevronRight,
      contentDescription = null,
      tint = Color.White.copy(alpha = 0.45f),
      modifier = Modifier.size(18.dp),
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WikiFactRow(fact: WikiFact) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 2.dp),
    verticalAlignment = Alignment.Top,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Text(
      text = fact.label,
      color = Color.White.copy(alpha = 0.56f),
      fontSize = 12.5.sp,
      modifier = Modifier.width(68.dp).padding(top = 4.dp),
    )
    FlowRow(
      modifier = Modifier.weight(1f),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      fact.values.forEach { value ->
        Box(
          modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.12f))
            .padding(horizontal = 11.dp, vertical = 4.dp),
        ) {
          Text(
            text = value,
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
          )
        }
      }
    }
  }
}

@Composable
private fun WikiCreditsCard(credits: List<WikiCredit>) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .mochiPressDeform()
      .clip(MochiRoundedRectangle(14.dp))
      .background(Color.White.copy(alpha = 0.08f))
      .padding(horizontal = 14.dp, vertical = 4.dp),
  ) {
    credits.forEachIndexed { idx, credit ->
      if (idx > 0) {
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.7.dp)
      }
      Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
      ) {
        Text(
          text = credit.role,
          color = Color.White.copy(alpha = 0.56f),
          fontSize = 12.5.sp,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.width(68.dp),
        )
        Text(
          text = credit.people.joinToString("  ·  ") { it.name },
          color = Color.White.copy(alpha = 0.92f),
          fontSize = 13.sp,
          fontWeight = FontWeight.SemiBold,
          lineHeight = 19.sp,
          modifier = Modifier.weight(1f),
        )
      }
    }
  }
}

@Composable
private fun WikiAwardRow(title: String, detail: String) {
  Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Text(title, color = Color.White.copy(alpha = 0.92f), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
    if (detail.isNotBlank()) {
      Text(detail, color = Color.White.copy(alpha = 0.58f), fontSize = 12.sp)
    }
  }
}

@Composable
private fun WikiArtistCard(
  artist: WikiArtist,
  expanded: Boolean,
  onToggle: () -> Unit,
) {
  val catalog = com.cloudy.player.ui.catalog.LocalCatalog.current
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .mochiPressDeform()
      .clip(MochiRoundedRectangle(14.dp))
      .background(Color.White.copy(alpha = 0.08f))
      .animateContentSize()
      .padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().clickable { catalog.open(com.cloudy.player.data.netease.SearchEntry(com.cloudy.player.data.netease.SearchKind.ARTIST,artist.id,artist.name,image = artist.avatarUrl)) },
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Box(
        modifier = Modifier
          .size(42.dp)
          .clip(CircleShape)
          .background(Color.White.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
      ) {
        Icon(Icons.Rounded.Person, null, tint = Color.White.copy(alpha = 0.65f), modifier = Modifier.size(22.dp))
        val avatar = com.cloudy.player.data.netease.sizedCoverUrl(artist.avatarUrl, 160)
        if (avatar.isNotBlank()) {
          AsyncImage(
            model = avatar,
            contentDescription = artist.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
          )
        }
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = artist.name,
          color = Color.White.copy(alpha = 0.94f),
          fontSize = 14.5.sp,
          fontWeight = FontWeight.Bold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        if (artist.roles.isNotEmpty()) {
          Text(
            text = artist.roles.joinToString(" · "),
            color = Color.White.copy(alpha = 0.58f),
            fontSize = 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      Icon(
        imageVector = Icons.Rounded.ChevronRight,
        contentDescription = null,
        tint = Color.White.copy(alpha = 0.42f),
        modifier = Modifier.size(18.dp),
      )
    }
    if (artist.brief.isNotBlank()) {
      WikiExpandableText(
        text = artist.brief,
        collapsedLines = 3,
        expanded = expanded,
        onToggle = onToggle,
      )
    }
  }
}

@Composable
private fun WikiExpandableText(
  text: String,
  collapsedLines: Int,
  expanded: Boolean,
  onToggle: () -> Unit,
) {
  Column(modifier = Modifier.fillMaxWidth().animateContentSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(
      text = text,
      color = Color.White.copy(alpha = 0.80f),
      fontSize = 12.5.sp,
      lineHeight = 19.sp,
      maxLines = if (expanded) Int.MAX_VALUE else collapsedLines,
      overflow = TextOverflow.Ellipsis,
    )
    if (text.length > collapsedLines * 26) {
      Text(
        text = if (expanded) "收起" else "展开",
        color = Color.White.copy(alpha = 0.62f),
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.align(Alignment.End).clickable(onClick = onToggle).padding(vertical = 2.dp),
      )
    }
  }
}

@Composable
private fun WikiSongCard(song: WikiSong, opening: Boolean, onClick: () -> Unit) {
  Column(
    modifier = Modifier.width(108.dp).clickable(onClick = onClick),
    verticalArrangement = Arrangement.spacedBy(5.dp),
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .aspectRatio(1f)
        .clip(MochiRoundedRectangle(12.dp))
        .background(Color.White.copy(alpha = 0.10f)),
      contentAlignment = Alignment.Center,
    ) {
      Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = 0.42f), modifier = Modifier.size(28.dp))
      val cover = song.cover(240)
      if (cover.isNotBlank()) {
        AsyncImage(model = cover, contentDescription = song.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
      }
      if (opening) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
          CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
        }
      }
    }
    Text(song.name, color = Color.White.copy(alpha = 0.92f), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (song.artist.isNotBlank()) {
      Text(song.artist, color = Color.White.copy(alpha = 0.56f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
  }
}

@Composable
private fun WikiVersionRow(song: WikiSong, opening: Boolean, onClick: () -> Unit) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(12.dp))
      .background(Color.White.copy(alpha = 0.08f))
      .clickable(onClick = onClick)
      .padding(horizontal = 12.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (opening) {
      CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
    } else {
      Icon(Icons.Rounded.PlayArrow, null, tint = Color.White.copy(alpha = 0.72f), modifier = Modifier.size(18.dp))
    }
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Text(song.name, color = Color.White.copy(alpha = 0.92f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
      if (song.artist.isNotBlank()) {
        Text(song.artist, color = Color.White.copy(alpha = 0.56f), fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
    }
  }
}

@Composable
private fun WikiPlaylistCard(playlist: WikiPlaylist, onClick: () -> Unit) {
  Column(
    modifier = Modifier.width(108.dp).clickable(onClick = onClick),
    verticalArrangement = Arrangement.spacedBy(5.dp),
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .aspectRatio(1f)
        .clip(MochiRoundedRectangle(12.dp))
        .background(Color.White.copy(alpha = 0.10f)),
      contentAlignment = Alignment.Center,
    ) {
      val cover = playlist.cover(240)
      if (cover.isNotBlank()) {
        AsyncImage(model = cover, contentDescription = playlist.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
      }
    }
    Text(
      text = playlist.name,
      color = Color.White.copy(alpha = 0.92f),
      fontSize = 12.sp,
      fontWeight = FontWeight.Medium,
      lineHeight = 16.sp,
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
    )
  }
}
