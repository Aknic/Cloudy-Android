package com.cloudy.player.ui.home

import com.cloudy.player.data.multi.includes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.cloudy.player.ui.visual.BoundsRef
import com.cloudy.player.ui.visual.GlassSurface
import com.cloudy.player.ui.visual.LocalBottomContentPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cloudy.player.data.netease.AppPreferences
import com.cloudy.player.data.netease.HomeSectionId
import com.cloudy.player.data.netease.DeckPageId
import com.cloudy.player.data.netease.NeteaseApi
import com.cloudy.player.data.netease.Playlist
import com.cloudy.player.data.netease.Track
import com.cloudy.player.data.netease.UserProfile
import com.cloudy.player.ui.components.TrackRow
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import com.cloudy.player.data.netease.MotionLevel
import com.cloudy.player.ui.mochi.HorizontalScrollTouchSlop
import com.cloudy.player.ui.mochi.RestoreTouchSlop
import com.cloudy.player.ui.mochi.canScrollAny
import com.cloudy.player.ui.mochi.cloudyShortListBounce
import com.cloudy.player.ui.mochi.mochiListBehavior
import com.cloudy.player.ui.mochi.rememberCloudyHorizontalOverscrollEffect
import com.cloudy.player.ui.mochi.rememberCloudyOverscrollEffect
import kotlinx.coroutines.isActive
import androidx.compose.foundation.lazy.rememberLazyListState
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiRefreshIndicator
import ui.feice.mochi.basic.mochiRefreshHold
import ui.feice.mochi.basic.rememberMochiRefreshState
import ui.feice.mochi.effect.elastic.mochiPressDeform
import ui.feice.mochi.effect.mask.mochiScrollFadeMask
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults

class HomeFeed {
  var loading by mutableStateOf(true)
  var errorText by mutableStateOf<String?>(null)
  var personalized by mutableStateOf<List<Playlist>>(emptyList())
  var highQuality by mutableStateOf<List<Playlist>>(emptyList())
  var toplists by mutableStateOf<List<Playlist>>(emptyList())
  var dailySongs by mutableStateOf<List<Track>>(emptyList())
  var guestPickedSongs by mutableStateOf<List<Track>>(emptyList())
  internal val styles = DailyStyleState()
  var fmTracks by mutableStateOf<List<Track>>(emptyList())
  val radars = androidx.compose.runtime.mutableStateMapOf<Long, Playlist>()
  var qqDaily by mutableStateOf<List<Track>>(emptyList())
  var qqLists by mutableStateOf<List<Playlist>>(emptyList())
  var qqCharts by mutableStateOf<List<Playlist>>(emptyList())
  var qqSigned by mutableStateOf(false)
  var qqOwner: String? = null
  var qqDate: java.time.LocalDate? = null
  var fmMode by mutableStateOf("DEFAULT")
  var refreshedOn by mutableStateOf<java.time.LocalDate?>(null)
}

@Composable
fun HomeScreen(
  feed: HomeFeed,
  playingSource: String?,
  onPlayDeck: (Playlist, Int) -> Unit,
  playing: Boolean,
  weekDays: List<Long>,
  api: NeteaseApi,
  prefs: AppPreferences,
  profile: UserProfile?,
  currentTrackId: Long?,
  onOpenPlaylist: (Playlist) -> Unit,
  onPlayNext: (Track) -> Unit,
  onPlayTracks: (List<Track>, Int) -> Unit,
  onOpenLogin: () -> Unit,
  onQqLogin: () -> Unit,
  onOpenHomeCustomize: (Rect?) -> Unit,
  onOpenSettings: (Rect?) -> Unit,
) {
  val scope = rememberCoroutineScope()
  val adaptive = com.cloudy.player.ui.visual.LocalAdaptiveMetrics.current
  val paneWidthDp = adaptive.contentWidth.value
  val columns = when {
    paneWidthDp >= 980f -> 3
    paneWidthDp >= 540f -> 2
    else -> 1
  }
  with(feed) {
    val catalog = com.cloudy.player.ui.catalog.LocalCatalog.current
    val app = catalog.app
    val config by app.multiAccountStore.config.collectAsState()
    val netEnabled = config.isEnabled(com.cloudy.player.data.netease.MusicPlatform.NETEASE)
    val visibleDeck = prefs.visibleDeckPages().filter(config::includes)
    var refresh by remember { mutableStateOf(0) }
    var fmRequest by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    LaunchedEffect(profile?.userId, visibleDeck, refresh, prefs.showCalendarDeck) {
      if (profile != null && prefs.showCalendarDeck && DeckPageId.STYLE in visibleDeck) {
        styles.refresh(refresh != 0, api::dailyStyle)
      }
    }

    suspend fun refreshHomeData() {
      if (!netEnabled) { loading = false; return }
      loading = true
      errorText = null
      coroutineScope {
        val persJob = async { runCatching { api.getPersonalizedPlaylists(16) }.getOrDefault(emptyList()) }
        val hqJob = async { runCatching { api.getHighQualityPlaylists(12) }.getOrDefault(emptyList()) }
        val topJob = async { runCatching { api.getToplists() }.getOrDefault(emptyList()) }
        val dailyJob = async {
          if (profile != null) runCatching { api.getDailyRecommendedSongs() }.getOrDefault(emptyList())
          else emptyList()
        }
        val initialMode = fmMode
        val fmJob = async {
          if (profile != null && DeckPageId.FM in visibleDeck && prefs.showCalendarDeck) runCatching { api.getPersonalFm(initialMode) }.getOrDefault(emptyList())
          else emptyList()
        }

        personalized = persJob.await()
        highQuality = hqJob.await()
        toplists = topJob.await()
        dailySongs = dailyJob.await()
        val preview = fmJob.await()
        if (initialMode == fmMode && fmRequest?.isActive != true) fmTracks = preview

        if (dailySongs.isEmpty() && toplists.isNotEmpty()) {
          guestPickedSongs = runCatching {
            api.getPlaylistDetail(toplists.first().id).tracks.take(6)
          }.getOrDefault(emptyList())
        }

        if (personalized.isEmpty() && toplists.isEmpty()) {
          errorText = "暂时无法连接网易云音乐服务，请检查网络后重试"
        }
        if (isActive) refreshedOn = java.time.LocalDate.now()
      }
      loading = false
    }

    fun refreshHome() {
      scope.launch { refreshHomeData() }
    }

    LaunchedEffect(feed, profile?.userId) {
      if (loading || refreshedOn != java.time.LocalDate.now()) refreshHome()
    }

    val visibleSections = prefs.visibleHomeSections().filter(config::includes)
    val account = app.multiAccountStore.qqAccount.collectAsState().value.takeIf { config.includes(DeckPageId.QQ_DAILY) }
    val date = java.time.LocalDate.now()
    LaunchedEffect(account, visibleDeck, visibleSections, refresh, prefs.showCalendarDeck, date) {
      qqSigned = account != null
      if (qqOwner != account?.accountId || qqDate != date) {
        qqDaily = emptyList()
        qqLists = emptyList()
        qqCharts = emptyList()
        qqOwner = account?.accountId
        qqDate = date
      }
      if ((refresh > 0 || qqDaily.isEmpty()) && qqSigned && prefs.showCalendarDeck && DeckPageId.QQ_DAILY in visibleDeck)
        launch { runCatching { app.qqMusicApi.daily() }.onSuccess { qqDaily = it } }
      if ((refresh > 0 || qqLists.isEmpty()) && HomeSectionId.QQ_PLAYLISTS in visibleSections)
        launch { runCatching { app.qqMusicApi.recommendations() }.onSuccess { qqLists = it } }
      if ((refresh > 0 || qqCharts.isEmpty()) && HomeSectionId.QQ_CHARTS in visibleSections)
        launch { runCatching { app.qqMusicApi.charts() }.onSuccess { qqCharts = it } }
    }
    val bottomInset = LocalBottomContentPadding.current
    val homeListState = rememberLazyListState()
    val fullMotion = !prefs.powerSaver && prefs.motionLevel == MotionLevel.FULL
    val overscroll = rememberCloudyOverscrollEffect()
    val refreshState = rememberMochiRefreshState(overscroll = overscroll, listState = homeListState) {
      refresh++
      radars.clear()
      refreshHomeData()
    }

    Box(Modifier.fillMaxSize()) {
      LazyColumn(
        state = homeListState,
        overscrollEffect = overscroll,
        flingBehavior = MochiScrollDefaults.flingBehavior(),
        modifier = Modifier
          .fillMaxSize()
          .mochiRefreshHold(refreshState)
          .cloudyShortListBounce(overscroll, homeListState::canScrollAny)
          .mochiListBehavior(homeListState, velocityBlur = fullMotion),
        contentPadding = PaddingValues(
          top = 4.dp,
          bottom = bottomInset + 20.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
      if (!adaptive.isLandscapeRail) {
        item {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
              com.cloudy.player.ui.visual.CloudyBrandLockup(
                iconSize = 27.dp,
                textSize = 30.sp,
                spacing = 8.dp,
              )
              Text(
                text = if (profile != null) "你好，${profile.nickname}" else "发现好音乐 · 轻盈聆听",
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            val settingsRef = remember { BoundsRef() }
            HeaderActionIcon(
              icon = Icons.Rounded.Settings,
              contentDescription = "设置",
              onPositioned = { settingsRef.rect = it },
              onClick = { onOpenSettings(settingsRef.rect) },
            )
          }
        }
      } else {
        item(key = "landscape_greeting") {
          val nowTime = remember { java.time.LocalDateTime.now() }
          val dateLabel = remember(nowTime.toLocalDate()) {
            nowTime.format(java.time.format.DateTimeFormatter.ofPattern("M月d日 EEEE", java.util.Locale.CHINA))
          }
          val dayPart = when (nowTime.hour) {
            in 5..8 -> "早上好"
            in 9..10 -> "上午好"
            in 11..13 -> "中午好"
            in 14..17 -> "下午好"
            else -> "晚上好"
          }
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
          ) {
            Text(
              text = dateLabel,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = if (profile != null) "$dayPart，${profile.nickname}" else "发现好音乐 · 轻盈聆听",
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              style = MaterialTheme.typography.headlineSmall,
              fontWeight = FontWeight.Bold,
            )
          }
        }
      }

      if (prefs.showCalendarDeck && visibleDeck.isNotEmpty()) {
        item(key = "calendar_deck") {
          CalendarFrame(visibleDeck.size) {
            CalendarDeck(
              pages = visibleDeck,
              weekDays = weekDays,
              motionLevel = if (prefs.powerSaver) MotionLevel.OFF else prefs.motionLevel,
              api = api,
              feed = feed,
              playingSource = if (playing) playingSource else null,
              profile = profile,
              onPlayDeck = { onPlayDeck(it, 0) },
              onOpenPlaylist = onOpenPlaylist,
              onOpenLogin = onOpenLogin,
              onQqLogin = onQqLogin,
              onRefreshFm = { mode ->
                fmRequest?.cancel()
                fmRequest = scope.launch {
                  val next = runCatching { api.getPersonalFm(mode) }.getOrDefault(emptyList())
                  if (!isActive) return@launch
                  if (next.isNotEmpty()) {
                    feed.fmMode = mode
                    fmTracks = next
                    onPlayDeck(deckList(DeckPageId.FM, next), 0)
                  } else catalog.toast("暂时无法调频，请稍后重试")
                }
              },
              onOpenHomeCustomize = onOpenHomeCustomize,
            )
          }
        }
      }

      if (loading && personalized.isEmpty() && toplists.isEmpty()) {
        item {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .padding(vertical = 40.dp),
            contentAlignment = Alignment.Center,
          ) {
            CircularProgressIndicator()
          }
        }
      } else if (errorText != null && personalized.isEmpty()) {
        item {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text(errorText.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            MochiButton(onClick = { refreshHome() }, style = MochiButtonStyle.Tonal) {
              Text("重新加载")
            }
          }
        }
      }

      if (visibleSections.isEmpty()) item {
        Text("当前没有可见的推荐模块，可在首页设置中调整。", Modifier.padding(16.dp),
          color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
      }
      visibleSections.forEach { section ->
        when (section) {
          HomeSectionId.QQ_PLAYLISTS, HomeSectionId.QQ_CHARTS -> {
            val entries = if (section == HomeSectionId.QQ_CHARTS) qqCharts else qqLists
            item(key = section.name) {
              Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(section.label)
                if (entries.isEmpty()) MochiButton({ refresh++ }, Modifier.padding(horizontal = 16.dp), style = MochiButtonStyle.Tonal) { Text("重新获取") }
                else {
                  val rowState = rememberLazyListState()
                  val rowOverscroll = rememberCloudyHorizontalOverscrollEffect()
                  HorizontalScrollTouchSlop(multiplier = 1.9f) {
                    LazyRow(
                      state = rowState,
                      overscrollEffect = rowOverscroll,
                      flingBehavior = MochiScrollDefaults.flingBehavior(),
                      contentPadding = PaddingValues(horizontal = 16.dp),
                      horizontalArrangement = Arrangement.spacedBy(12.dp),
                      modifier = Modifier
                        .mochiScrollFadeMask(rowState, extent = 16.dp, vertical = false),
                    ) {
                      items(entries, key = { it.id }) { list ->
                        RestoreTouchSlop {
                          PlaylistCard(playlist = list, onClick = { onOpenPlaylist(list) })
                        }
                      }
                    }
                  }
                }
              }
            }
          }
          HomeSectionId.DAILY -> {
            val songs = if (dailySongs.isNotEmpty()) dailySongs else guestPickedSongs
            if (songs.isNotEmpty()) {
              val playSong: (Int) -> Unit = { idx ->
                if (dailySongs.isEmpty()) onPlayTracks(songs, idx)
                else onPlayDeck(deckList(DeckPageId.DAILY, songs), idx)
              }
              item(key = "sec_daily") {
                GlassSurface(
                  Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (adaptive.isLandscapeRail) 16.dp else 12.dp),
                  corner = 22.dp,
                ) {
                  Column(Modifier.padding(top = 14.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                      modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                      horizontalArrangement = Arrangement.SpaceBetween,
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Text(
                        text = if (dailySongs.isNotEmpty()) "今日为你推荐" else "今日精选热曲",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                      )
                      Text(
                        text = "播放全部",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { playSong(0) },
                      )
                    }
                    val count = minOf(songs.size, if (columns == 1) 5 else columns * 3)
                    for (start in 0 until count step columns) {
                      Row(Modifier.fillMaxWidth()) {
                        repeat(columns) { column ->
                          val idx = start + column
                          Box(Modifier.weight(1f)) {
                            if (idx < count) TrackRow(
                              onPlayNext = onPlayNext,
                              track = songs[idx],
                              isCurrent = songs[idx].id == currentTrackId,
                              onClick = { playSong(idx) },
                            )
                          }
                        }
                      }
                    }
                  }
                }
              }
            }
          }

          HomeSectionId.PLAYLISTS -> {
            if (personalized.isNotEmpty()) {
              item(key = "sec_playlists") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                  SectionHeader("推荐歌单")
                  val persRowState = rememberLazyListState()
                  val persOverscroll = rememberCloudyHorizontalOverscrollEffect()
                  HorizontalScrollTouchSlop(multiplier = 1.9f) {
                    LazyRow(
                      state = persRowState,
                      overscrollEffect = persOverscroll,
                      flingBehavior = MochiScrollDefaults.flingBehavior(),
                      contentPadding = PaddingValues(horizontal = 16.dp),
                      horizontalArrangement = Arrangement.spacedBy(12.dp),
                      modifier = Modifier
                        .mochiScrollFadeMask(persRowState, extent = 16.dp, vertical = false),
                    ) {
                      items(personalized, key = { "pers_${it.id}" }) { pl ->
                        RestoreTouchSlop {
                          PlaylistCard(
                            playlist = pl,
                            onClick = { onOpenPlaylist(pl) },
                          )
                        }
                      }
                    }
                  }
                }
              }
            }
          }

          HomeSectionId.HIGH_QUALITY -> {
            if (highQuality.isNotEmpty()) {
              item(key = "sec_hq") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                  SectionHeader("精品歌单")
                  val hqRowState = rememberLazyListState()
                  val hqOverscroll = rememberCloudyHorizontalOverscrollEffect()
                  HorizontalScrollTouchSlop(multiplier = 1.9f) {
                    LazyRow(
                      state = hqRowState,
                      overscrollEffect = hqOverscroll,
                      flingBehavior = MochiScrollDefaults.flingBehavior(),
                      contentPadding = PaddingValues(horizontal = 16.dp),
                      horizontalArrangement = Arrangement.spacedBy(12.dp),
                      modifier = Modifier
                        .mochiScrollFadeMask(hqRowState, extent = 16.dp, vertical = false),
                    ) {
                      items(highQuality, key = { "hq_${it.id}" }) { pl ->
                        RestoreTouchSlop {
                          PlaylistCard(
                            playlist = pl,
                            onClick = { onOpenPlaylist(pl) },
                          )
                        }
                      }
                    }
                  }
                }
              }
            }
          }

          HomeSectionId.CHARTS -> {
            if (toplists.isNotEmpty()) {
              item(key = "sec_charts_hdr") {
                SectionHeader("官方榜单")
              }
              val charts = toplists.take(8)
              if (columns >= 2) {
                items(charts.chunked(2), key = { row -> "top_row_${row.first().id}" }) { row ->
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                  ) {
                    row.forEach { chart ->
                      Box(Modifier.weight(1f)) {
                        ToplistRow(
                          playlist = chart,
                          horizontalPadding = 0.dp,
                          onClick = { onOpenPlaylist(chart) },
                        )
                      }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                  }
                }
              } else {
                items(charts, key = { "top_${it.id}" }) { chart ->
                  ToplistRow(
                    playlist = chart,
                    onClick = { onOpenPlaylist(chart) },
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

@Composable
internal fun HeaderActionIcon(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  contentDescription: String,
  onPositioned: ((Rect) -> Unit)? = null,
  onClick: () -> Unit,
) {
  Box(
    modifier = Modifier
      .size(34.dp)
      .then(
        if (onPositioned != null) {
          Modifier.onGloballyPositioned { onPositioned(it.boundsInWindow()) }
        } else {
          Modifier
        },
      )
      .clip(CircleShape)
      .mochiPressDeform()
      .clickable(role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    Icon(
      imageVector = icon,
      contentDescription = contentDescription,
      tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
      modifier = Modifier.size(19.dp),
    )
  }
}

@Composable
private fun SectionHeader(title: String) {
  Text(
    text = title,
    style = MaterialTheme.typography.titleMedium,
    fontWeight = FontWeight.Bold,
    modifier = Modifier.padding(horizontal = 16.dp),
  )
}

@Composable
private fun PlaylistCard(
  playlist: Playlist,
  onClick: () -> Unit,
) {
  val paneWidth = com.cloudy.player.ui.visual.LocalAdaptiveMetrics.current.contentWidth.value
  Column(
    modifier = Modifier
      .width((paneWidth / 5f).coerceIn(136f, 176f).dp)
      .mochiPressDeform()
      .clickable(onClick = onClick),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    AsyncImage(
      model = playlist.cover(300),
      contentDescription = playlist.name,
      contentScale = ContentScale.Crop,
      modifier = Modifier
        .fillMaxWidth()
        .aspectRatio(1f)
        .clip(RoundedCornerShape(14.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant),
    )
    Text(
      text = playlist.name,
      style = MaterialTheme.typography.bodyMedium,
      fontWeight = FontWeight.Medium,
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
private fun ToplistRow(
  playlist: Playlist,
  horizontalPadding: androidx.compose.ui.unit.Dp = 16.dp,
  onClick: () -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .mochiPressDeform()
      .clickable(onClick = onClick)
      .padding(horizontal = horizontalPadding, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    AsyncImage(
      model = playlist.cover(240),
      contentDescription = playlist.name,
      contentScale = ContentScale.Crop,
      modifier = Modifier
        .size(72.dp)
        .clip(RoundedCornerShape(12.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant),
    )
    Spacer(Modifier.width(12.dp))
    Column(
      modifier = Modifier.weight(1f),
      verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = playlist.name,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        if (playlist.updateFrequency.isNotBlank()) {
          Text(
            text = playlist.updateFrequency,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
      if (playlist.preview.isNotEmpty()) {
        playlist.preview.take(3).forEachIndexed { idx, item ->
          Text(
            text = "${idx + 1}. ${item.first} - ${item.second}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      } else if (playlist.description.isNotBlank()) {
        Text(
          text = playlist.description,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}
