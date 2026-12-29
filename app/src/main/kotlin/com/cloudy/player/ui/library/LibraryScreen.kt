package com.cloudy.player.ui.library

import com.cloudy.player.ui.catalog.*
import com.cloudy.player.data.netease.*
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.rounded.*
import com.cloudy.player.ui.visual.GlassMenu
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.ui.graphics.Color
import com.cloudy.player.ui.visual.HeartRed
import com.cloudy.player.ui.visual.LocalGlassStyle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import com.cloudy.player.ui.home.HeaderActionIcon
import com.cloudy.player.ui.visual.BoundsRef
import com.cloudy.player.ui.visual.GlassSurface
import com.cloudy.player.ui.visual.LocalBottomContentPadding
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.cloudy.player.data.local.LocalMusicRepository
import com.cloudy.player.data.bilibili.BilibiliLibraryData
import com.cloudy.player.data.multi.LibraryDiskCache
import com.cloudy.player.data.multi.MultiAccountStore
import com.cloudy.player.data.multi.MultiSourceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.cloudy.player.data.netease.AppPreferences
import com.cloudy.player.data.netease.LibraryEntryId
import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.data.netease.NeteaseApi
import com.cloudy.player.data.netease.Playlist
import com.cloudy.player.data.netease.Track
import com.cloudy.player.data.netease.UserProfile
import com.cloudy.player.ui.components.TrackRow
import com.cloudy.player.ui.visual.CloudyGrowDialog
import com.cloudy.player.ui.visual.GlassPlace
import com.cloudy.player.ui.visual.LocalWindowScene
import com.cloudy.player.ui.visual.SingleChoiceChips
import com.cloudy.player.ui.mochi.canScrollAny
import com.cloudy.player.ui.mochi.cloudyShortListBounce
import com.cloudy.player.ui.mochi.mochiListBehavior
import com.cloudy.player.ui.mochi.rememberCloudyOverscrollEffect
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiRefreshIndicator
import ui.feice.mochi.basic.MochiTabBarDefaults
import ui.feice.mochi.basic.MochiTabRow
import ui.feice.mochi.basic.mochiRefreshHold
import ui.feice.mochi.basic.rememberMochiRefreshState
import ui.feice.mochi.effect.elastic.mochiPressDeform
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle
import kotlinx.coroutines.launch

@Composable
fun LibraryScreen(
  api: NeteaseApi,
  localRepo: LocalMusicRepository,
  multiSource: MultiSourceRepository,
  multiAccountStore: MultiAccountStore,
  prefs: AppPreferences,
  profile: UserProfile?,
  currentTrackId: Long?,
  onOpenLogin: (MusicPlatform) -> Unit,
  onOpenAccountManager: (Rect?) -> Unit,
  onOpenLibraryCustomize: (Rect?) -> Unit,
  onOpenSettings: (Rect?) -> Unit,
  onOpenPlaylist: (Playlist) -> Unit,
  onPlayNext: (Track) -> Unit,
  onPlayTracks: (List<Track>, Int) -> Unit,
) {
  val context = LocalContext.current
  val adaptive = com.cloudy.player.ui.visual.LocalAdaptiveMetrics.current
  val gridColumns = (adaptive.contentWidth.value / 154f).toInt().coerceIn(3, 8)
  val scope = rememberCoroutineScope()

  val config by multiAccountStore.config.collectAsState()
  val qqAccount = multiAccountStore.qqAccount.collectAsState().value.takeIf { config.isEnabled(MusicPlatform.QQ) }
  val biliAccount = multiAccountStore.bilibiliAccount.collectAsState().value.takeIf { config.isEnabled(MusicPlatform.BILIBILI) }
  val localAggPlaylists by multiAccountStore.localPlaylists.collectAsState()
  val playlistMetaOverrides by multiAccountStore.playlistMetaOverrides.collectAsState()
  val qqCollections = remember(qqAccount, LocalCatalog.current.revision) { androidx.compose.runtime.mutableStateMapOf<String, List<com.cloudy.player.data.netease.SearchEntry>>() }
  val biliCollections = remember(biliAccount) { androidx.compose.runtime.mutableStateMapOf<String, List<Playlist>>() }
  val folderCovers = remember(biliAccount) { androidx.compose.runtime.mutableStateMapOf<String, String>() }
  var showCreateAggDialog by remember { mutableStateOf(false) }
  var newAggName by remember { mutableStateOf("") }

  var recentTracks by remember(config.enabledPlatforms) { mutableStateOf<List<Track>>(emptyList()) }
  var localTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
  var activeSubList by remember { mutableStateOf("playlists") } // playlists | recent | local
  var loading by remember { mutableStateOf(false) }

  val catalog = LocalCatalog.current
  var summary by remember(profile) { mutableStateOf("") }
  val options = remember { context.getSharedPreferences("library_view",0) }
  var grid by remember { mutableStateOf(options.getBoolean("grid",true)) }
  var sort by remember { mutableIntStateOf(options.getInt("sort",0)) }
  var picker by remember { mutableStateOf(false) }
  var selectedPlatform by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(MusicPlatform.NETEASE) }
  val platform = selectedPlatform.takeIf(config::isEnabled) ?: config.enabledPlatforms.first()
  val musicTabs = buildList {
    prefs.visibleLibraryEntries().forEach {
      if (it == LibraryEntryId.MY_PLAYLISTS) add("创建的歌单")
      if (it == LibraryEntryId.SAVED_PLAYLISTS) add("收藏的歌单")
    }
    add("专辑")
    add("歌手")
  }
  val biliTabs = listOf("我的收藏夹", "收藏的合集")
  val categories = if (platform == MusicPlatform.BILIBILI) biliTabs else musicTabs
  var chosen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
  val category = chosen.takeIf { it == "聚合歌单" || it in categories } ?: categories.first()
  var reload by remember { mutableIntStateOf(0) }
  fun selectPlatform(target: MusicPlatform, signed: Boolean) {
    if (target == platform && chosen.isEmpty()) {
      if (target == MusicPlatform.QQ) qqCollections.clear()
      if (target == MusicPlatform.BILIBILI) biliCollections.clear()
      reload++
    }
    selectedPlatform = target
    chosen = ""
    activeSubList = "playlists"
    if (!signed) onOpenLogin(target)
  }
  val kind = when (category) {
    "专辑" -> SearchKind.ALBUM
    "歌手" -> SearchKind.ARTIST
    else -> SearchKind.PLAYLIST
  }
  val rows = catalog.rows(kind)
  val collection = when {
    category == "聚合歌单" -> localAggPlaylists.map { list -> list.copy(tracks = list.tracks.filter { config.isEnabled(it.effectivePlatform) }).toPlaylist().searchEntry() }
    platform == MusicPlatform.QQ -> qqCollections[category].orEmpty()
    platform == MusicPlatform.BILIBILI -> biliCollections[category].orEmpty().map { it.searchEntry() }
    kind == SearchKind.PLAYLIST -> rows.filter { it.playlist?.subscribed == (category == "收藏的歌单") }
    else -> rows
  }
  var needsLogin by remember(platform,category,profile) { mutableStateOf(false) }
  var failure by remember(platform,category,profile) { mutableStateOf("") }
  val sorts = listOf(if (kind == SearchKind.ALBUM) "收藏时间" else "默认顺序", "名称升序", "名称降序", "最近播放", when (kind) {
    SearchKind.PLAYLIST -> "按创建者"
    SearchKind.ARTIST -> "最早关注"
    else -> "按歌手"
  })
  var recent by remember(profile) { mutableStateOf<List<Track>>(emptyList()) }
  LaunchedEffect(profile, sort, category, platform) {
    if (platform == MusicPlatform.NETEASE && profile != null && sort == 3 && category in listOf("专辑","歌手")) recent = runCatching { api.getRecentPlays(100) }.getOrDefault(emptyList())
  }
  LaunchedEffect(profile) {
    if (profile != null) summary = runCatching { api.profileSummary(profile.userId) }.getOrDefault("")
  }
  val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
    Manifest.permission.READ_MEDIA_AUDIO
  } else {
    Manifest.permission.READ_EXTERNAL_STORAGE
  }

  val permissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { granted ->
    if (granted) {
      scope.launch {
        loading = true
        localTracks = localRepo.scanLocalTracks()
        activeSubList = "local"
        loading = false
      }
    }
  }

  LaunchedEffect(catalog, platform, category, catalog.revision, reload, qqAccount, biliAccount) {
    failure = ""
    needsLogin = false
    when {
      category == "聚合歌单" -> loading = false
      platform == MusicPlatform.QQ || platform == MusicPlatform.BILIBILI -> {
        val qq = platform == MusicPlatform.QQ
        needsLogin = if (qq) qqAccount == null else biliAccount == null
        if (!needsLogin) {
          val diskCache = catalog.app.libraryDiskCache
          val diskKey = if (qq) {
            LibraryDiskCache.qqKey(qqAccount!!.accountId, kind, category == "收藏的歌单")
          } else {
            LibraryDiskCache.bilibiliKey(biliAccount!!.accountId, category == biliTabs.last())
          }
          // Hydrate disk snapshot immediately on Frame 1 before triggering network sync.
          if (qq && category !in qqCollections) {
            diskCache.read(diskKey)?.let { qqCollections[category] = it }
          } else if (!qq && category !in biliCollections) {
            diskCache.readPlaylists(diskKey)?.let { biliCollections[category] = it }
          }
          val hasCached = if (qq) qqCollections[category]?.isNotEmpty() == true else biliCollections[category]?.isNotEmpty() == true
          val shouldFetch = reload > 0 || !hasCached || (qq && category !in qqCollections) || (!qq && category !in biliCollections)
          loading = !hasCached && shouldFetch
          if (shouldFetch) try {
            if (qq) {
              val fresh = multiSource.getQqCollection(kind, category == "收藏的歌单")
              qqCollections[category] = fresh
              withContext(Dispatchers.IO) { diskCache.write(diskKey, fresh) }
            } else {
              val fresh = multiSource.getBilibiliFolders(category == biliTabs.last())
              biliCollections[category] = fresh
              withContext(Dispatchers.IO) { diskCache.writePlaylists(diskKey, fresh) }
            }
          } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
          } catch (e: Exception) {
            needsLogin = e is SecurityException
            failure = "${platform.shortName} 暂时无法加载"
          }
        }
        loading = false
      }
      else -> {
        if (profile != null) {
          loading = rows.isEmpty()
          runCatching { catalog.refresh(kind, force = reload > 0) }.onFailure {
            if (it is kotlinx.coroutines.CancellationException) throw it
            needsLogin = it is NeteaseException && it.code == 301
            failure = when (it) {
              is NeteaseException -> it.message ?: "服务暂时不可用"
              is kotlinx.serialization.SerializationException -> "返回数据格式异常"
              else -> "暂时无法加载"
            }
          }
          loading = false
        } else {
          loading = false
        }
      }
    }
  }

  suspend fun loadRecentPlays(): List<Track> {
    val localRecent = catalog.app.playerController.recentPlayedTracks(80)
    return multiSource.getRecentPlays(
      neteaseSignedIn = profile != null,
      qqSignedIn = qqAccount != null,
      biliSignedIn = biliAccount != null,
      localRecent = localRecent,
    )
  }
  val quickEntries = prefs.visibleLibraryEntries().filterNot { it.isGroup }
  val ordered = remember(collection, sort, recent) {
    when(sort) {
      1 -> collection.sortedBy { it.title.lowercase() }
      2 -> collection.sortedByDescending { it.title.lowercase() }
      3 -> if (collection.firstOrNull()?.playlist != null) collection.sortedByDescending { options.getLong("playlist:${it.id}",0L) }
      else collection.sortedBy { item -> recent.indexOfFirst { track ->
        when(item.kind) {
          SearchKind.ALBUM -> track.album.id == item.id
          SearchKind.ARTIST -> track.artists.any { it.id == item.id }
          else -> false
        }
      }.takeIf { it >= 0 } ?: Int.MAX_VALUE }
      4 -> if (kind == SearchKind.ARTIST) collection.asReversed() else collection.sortedBy { it.playlist?.creator?.nickname ?: it.subtitle }
      else -> collection
    }
  }
  val count = if (grid) gridColumns else 1
  val chunked = remember(ordered, count) { ordered.chunked(count) }
  val bottomInset = LocalBottomContentPadding.current
  val libListState = rememberLazyListState()
  val fullMotion = !prefs.powerSaver && prefs.motionLevel == MotionLevel.FULL
  val overscroll = rememberCloudyOverscrollEffect()
  val refreshState = rememberMochiRefreshState(overscroll = overscroll, listState = libListState) {
    when (activeSubList) {
      "recent" -> {
        recentTracks = loadRecentPlays()
      }
      "local" -> {
        if (ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED) {
          localTracks = localRepo.scanLocalTracks()
        }
      }
      else -> {
        when (platform) {
          MusicPlatform.QQ -> {
            qqCollections.remove(category)
            if (qqAccount != null && category != "聚合歌单") {
              runCatching { multiSource.getQqCollection(kind, category == "收藏的歌单") }
                .onSuccess { fresh ->
                  qqCollections[category] = fresh
                  withContext(Dispatchers.IO) {
                    catalog.app.libraryDiskCache.write(
                      LibraryDiskCache.qqKey(qqAccount.accountId, kind, category == "收藏的歌单"),
                      fresh,
                    )
                  }
                }
            }
          }
          MusicPlatform.BILIBILI -> {
            biliCollections.remove(category)
            if (biliAccount != null && category != "聚合歌单") {
              runCatching { multiSource.getBilibiliFolders(category == biliTabs.last()) }
                .onSuccess { fresh ->
                  biliCollections[category] = fresh
                  withContext(Dispatchers.IO) {
                    catalog.app.libraryDiskCache.writePlaylists(
                      LibraryDiskCache.bilibiliKey(biliAccount.accountId, category == biliTabs.last()),
                      fresh,
                    )
                  }
                }
            }
          }
          else -> {
            if (profile != null && category != "聚合歌单") {
              runCatching { catalog.refresh(kind, force = true) }
            }
          }
        }
        reload++
      }
    }
  }

  Box(Modifier.fillMaxSize()) {
  LazyColumn(
    state = libListState,
    overscrollEffect = overscroll,
    flingBehavior = MochiScrollDefaults.flingBehavior(),
    modifier = Modifier
      .fillMaxSize()
      .mochiRefreshHold(refreshState)
      .cloudyShortListBounce(overscroll, libListState::canScrollAny)
      .mochiListBehavior(libListState, velocityBlur = fullMotion),
    contentPadding = PaddingValues(
      top = 4.dp,
      bottom = bottomInset + 20.dp,
    ),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    item {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "我的音乐",
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
          modifier = Modifier.weight(1f),
        )
        if (!adaptive.isLandscapeRail) {
          val settingsRef = remember { BoundsRef() }
          HeaderActionIcon(
            icon = Icons.Rounded.Settings,
            contentDescription = "设置",
            onPositioned = { settingsRef.rect = it },
            onClick = { onOpenSettings(settingsRef.rect) },
          )
        }
      }
    }

    item {
      val accountCardRef = remember { BoundsRef() }
      GlassSurface(
        corner = 18.dp,
        plain = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp)
          .onGloballyPositioned { accountCardRef.rect = it.boundsInWindow() },
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          val signedCount = listOfNotNull(profile, qqAccount, biliAccount).size
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(
              modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
              contentAlignment = Alignment.Center,
            ) {
              val primaryAvatar = profile?.avatarUrl?.takeIf { it.isNotBlank() }
                ?: qqAccount?.avatarUrl?.takeIf { it.isNotBlank() }
                ?: biliAccount?.avatarUrl.orEmpty()
              if (primaryAvatar.isNotBlank()) {
                AsyncImage(
                  model = primaryAvatar,
                  contentDescription = null,
                  contentScale = ContentScale.Crop,
                  modifier = Modifier.matchParentSize(),
                )
              } else {
                Icon(Icons.Rounded.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = profile?.nickname
                  ?: qqAccount?.nickname
                  ?: biliAccount?.nickname
                  ?: "未登录任何音乐平台",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = when {
                  signedCount > 1 -> "已关联 $signedCount 个平台账号 · 多音源聚合就绪"
                  profile != null -> summary.ifBlank { "网易云音乐" }
                  qqAccount != null -> "QQ 音乐 · 可继续绑定网易云 / B站"
                  biliAccount != null -> "哔哩哔哩 · 可继续绑定网易云 / QQ"
                  else -> "支持同时登录网易云、QQ 音乐与哔哩哔哩"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            MochiButton(
              onClick = { onOpenAccountManager(accountCardRef.rect) },
              style = MochiButtonStyle.Text,
              contentPadding = PaddingValues(horizontal = 10.dp),
            ) {
              Text("管理")
            }
          }

          val enabledPlatforms = remember(config.enabledPlatforms) {
            listOf(MusicPlatform.NETEASE, MusicPlatform.QQ, MusicPlatform.BILIBILI).filter(config::isEnabled)
          }
          if (enabledPlatforms.isNotEmpty()) {
            val platformTabs = remember(enabledPlatforms, profile != null, qqAccount != null, biliAccount != null) {
              enabledPlatforms.map { target ->
                val signed = when (target) {
                  MusicPlatform.NETEASE -> profile != null
                  MusicPlatform.QQ -> qqAccount != null
                  MusicPlatform.BILIBILI -> biliAccount != null
                  MusicPlatform.LOCAL -> true
                }
                if (signed) target.shortName else "登${target.shortName}"
              }.toImmutableList()
            }
            val activePlatformIdx = enabledPlatforms.indexOf(platform).coerceAtLeast(0)
            val platformHighlighted = category != "聚合歌单" && activeSubList == "playlists"
            val targetBrand = Color(platform.brandColor)
            val brandColor by animateColorAsState(
              targetValue = if (platformHighlighted) targetBrand else targetBrand.copy(alpha = 0.65f),
              label = "libraryPlatformBrand",
            )
            MochiTabRow(
              tabs = platformTabs,
              selectedIndex = activePlatformIdx,
              onSelect = { idx ->
                val target = enabledPlatforms[idx]
                val signed = when (target) {
                  MusicPlatform.NETEASE -> profile != null
                  MusicPlatform.QQ -> qqAccount != null
                  MusicPlatform.BILIBILI -> biliAccount != null
                  MusicPlatform.LOCAL -> true
                }
                selectPlatform(target, signed)
              },
              modifier = Modifier.fillMaxWidth(),
              scrollable = false,
              colors = MochiTabBarDefaults.colors(
                container = Color.Transparent,
                selectedContent = brandColor,
                content = MaterialTheme.colorScheme.onSurfaceVariant,
                indicator = brandColor,
              ),
            )
          }
        }
      }
    }

    if (quickEntries.isNotEmpty()) {
      item {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          quickEntries.forEach { entry ->
            when (entry) {
              LibraryEntryId.LIKED -> QuickTile(
                icon = Icons.Rounded.LibraryMusic,
                title = "聚合歌单",
                selected = activeSubList == "playlists" && category == "聚合歌单",
                modifier = Modifier.weight(1f),
                onClick = { activeSubList = "playlists"; chosen = "聚合歌单" },
              )
              LibraryEntryId.RECENT -> QuickTile(
                icon = Icons.Rounded.History,
                title = "最近播放",
                selected = activeSubList == "recent",
                modifier = Modifier.weight(1f),
                onClick = {
                  val anySignedIn = profile != null || qqAccount != null || biliAccount != null
                  scope.launch {
                    loading = true
                    val fetched = loadRecentPlays()
                    if (!anySignedIn && fetched.isEmpty()) {
                      loading = false
                      onOpenLogin(platform)
                    } else {
                      recentTracks = fetched
                      activeSubList = "recent"
                      loading = false
                    }
                  }
                },
              )
              LibraryEntryId.LOCAL -> QuickTile(
                icon = Icons.Rounded.Folder,
                title = "本地音乐",
                selected = activeSubList == "local",
                modifier = Modifier.weight(1f),
                onClick = {
                  val granted = ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
                  if (granted) {
                    scope.launch {
                      loading = true
                      localTracks = localRepo.scanLocalTracks()
                      activeSubList = "local"
                      loading = false
                    }
                  } else {
                    permissionLauncher.launch(audioPermission)
                  }
                },
              )
              else -> Unit
            }
          }
        }
      }
    }

    item {
      SingleChoiceChips(
        labels = categories,
        selected = if (activeSubList == "playlists") categories.indexOf(category) else -1,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 12.dp),
        spacing = 8.dp,
        onSelect = { index ->
          chosen = categories[index]
          activeSubList = "playlists"
        },
      )
      if (activeSubList == "playlists") Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box {
          Row(
            Modifier
              .heightIn(min = 40.dp)
              .mochiPressDeform()
              .clip(CircleShape)
              .clickable { picker = true }
              .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
          ) {
            Icon(Icons.AutoMirrored.Rounded.Sort, null, Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurface)
            Text(
              "${sorts[sort]}  ·  ${ordered.size}",
              color = MaterialTheme.colorScheme.onSurface,
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = FontWeight.Medium,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          GlassMenu(picker, { picker = false }) {
            sorts.forEachIndexed { index, name ->
              DropdownMenuItem({ Text(name) }, { sort = index; options.edit().putInt("sort", index).apply(); picker = false })
            }
          }
        }
        Spacer(Modifier.weight(1f))
        MochiIconButton({ grid = !grid; options.edit().putBoolean("grid", grid).apply() }, style = MochiButtonStyle.Text) {
          Icon(
            if (grid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
            "切换列表与网格",
            tint = MaterialTheme.colorScheme.onSurface,
          )
        }
      }
    }
    val showBlockingSpinner = loading && (
      (activeSubList == "playlists" && ordered.isEmpty()) ||
        (activeSubList == "recent" && recentTracks.isEmpty()) ||
        (activeSubList == "local" && localTracks.isEmpty())
      )
    if (showBlockingSpinner) {
      item(key = "lib_loading") {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp),
          contentAlignment = Alignment.Center,
        ) {
          CircularProgressIndicator()
        }
      }
    } else when (activeSubList) {
      "recent" -> {
        if (recentTracks.isEmpty()) {
          item { EmptyHint("暂无最近播放记录") }
        } else {
          itemsIndexed(recentTracks, key = { i, t -> "rec_${t.id}_$i" }) { idx, tr ->
            TrackRow(
              onPlayNext = onPlayNext,
              track = tr,
              index = idx + 1,
              isCurrent = tr.id == currentTrackId,
              onClick = { onPlayTracks(recentTracks, idx) },
            )
          }
        }
      }
      "local" -> {
        if (localTracks.isEmpty()) {
          item { EmptyHint("设备中未扫描到本地音频文件（可把音频放入 MuMu 共享文件夹）") }
        } else {
          itemsIndexed(localTracks, key = { i, t -> "loc_${t.id}_$i" }) { idx, tr ->
            TrackRow(
              onPlayNext = onPlayNext,
              track = tr,
              index = idx + 1,
              isCurrent = tr.id == currentTrackId,
              onClick = { onPlayTracks(localTracks, idx) },
            )
          }
        }
      }
      else -> {
        if (category == "聚合歌单") {
          item {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                "支持混合收藏已启用平台的歌曲",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              MochiButton(
                onClick = { newAggName = ""; showCreateAggDialog = true },
                style = MochiButtonStyle.Tonal,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
              ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("新建歌单")
              }
            }
          }
        }
        if (platform == MusicPlatform.BILIBILI && category != "聚合歌单" && biliAccount != null) {
          val lib = BilibiliLibraryData()
          val nick = biliAccount.nickname
          item {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              BiliSpecialCard(
                icon = Icons.Rounded.WatchLater,
                title = "稍后再看",
                subtitle = "查看全部",
                modifier = Modifier.weight(1f),
                onClick = { onOpenPlaylist(lib.watchLaterPlaylist(nick)) },
              )
              BiliSpecialCard(
                icon = Icons.Rounded.History,
                title = "历史记录",
                subtitle = "最近播放与观看",
                modifier = Modifier.weight(1f),
                onClick = { onOpenPlaylist(lib.historyPlaylist(nick)) },
              )
            }
          }
        }
        if (needsLogin) item(key = "lib_need_login") { MochiButton({ onOpenLogin(platform) }, style = MochiButtonStyle.Text) { Text("点此登录或重新授权 ${platform.shortName}") } }
        else {
          if (failure.isNotEmpty()) {
            item(key = "lib_retry_banner") {
              MochiButton({ reload++ }, style = MochiButtonStyle.Text) { Text("$failure · 点击重试") }
            }
          }
          if (ordered.isEmpty() && failure.isEmpty()) item(key = "lib_empty_hint") {
            EmptyHint(when {
              category == "聚合歌单" -> "还没有聚合歌单，点击「新建歌单」或在播放页点「+」创建"
              platform == MusicPlatform.NETEASE && profile == null -> "登录后查看$category"
              else -> "暂无$category"
            })
          }
        }
        items(
          items = chunked,
          key = { row ->
            val first = row.firstOrNull()
            if (first == null) "lib_empty_row"
            else "${category}_${grid}_${first.platform.id}_${first.kind.name}_${first.id}_${first.sourceId}"
          },
          contentType = { if (grid) "lib_grid_row" else "lib_list_row" },
        ) { row ->
          Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(count) { index ->
              val item = row.getOrNull(index)
              if (item == null) Spacer(Modifier.weight(1f))
              else Box(Modifier.weight(1f).mochiPressDeform().clickable {
                if (item.playlist != null) onOpenPlaylist(item.playlist) else catalog.open(item)
              }) {
                val image: @Composable (Modifier) -> Unit = { bounds ->
                  val cover = if (item.platform == MusicPlatform.BILIBILI && item.image.isBlank() &&
                    item.sourceId.startsWith("fav:") && (item.playlist?.trackCount ?: 0) > 0) {
                    LaunchedEffect(item.sourceId, biliAccount) {
                      if (item.sourceId !in folderCovers) {
                        try {
                          folderCovers[item.sourceId] = multiSource.bilibiliApi.folderCover(item.sourceId)
                        } catch (e: kotlinx.coroutines.CancellationException) {
                          throw e
                        } catch (_: Exception) { /* Keep the placeholder until the folder is revisited. */ }
                      }
                    }
                    folderCovers[item.sourceId].orEmpty()
                  } else item.image
                  AsyncImage(sizedCoverUrl(cover, if (grid) 360 else 168),item.title,bounds.clip(if (item.kind == SearchKind.ARTIST) CircleShape else RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant), contentScale = ContentScale.Crop)
                }
                val displayTitle = item.playlist?.let { pl ->
                  playlistMetaOverrides[pl.sourceKey]?.name?.takeIf { it.isNotBlank() }
                } ?: item.title
                val label: @Composable () -> Unit = {
                  Text(displayTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                  Text(item.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (grid) Column { image(Modifier.fillMaxWidth().aspectRatio(1f)); Spacer(Modifier.height(6.dp)); label() }
                else Row(verticalAlignment = Alignment.CenterVertically) {
                  image(Modifier.size(56.dp))
                  Column(Modifier.padding(start = 12.dp)) { label() }
                }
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

  CloudyGrowDialog(
    visible = showCreateAggDialog,
    onDismiss = { showCreateAggDialog = false },
  ) {
    GlassSurface(
      place = GlassPlace.DIALOG,
      source = LocalWindowScene.current,
      corner = 24.dp,
      modifier = Modifier.fillMaxWidth(0.88f),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text("新建聚合歌单", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        OutlinedTextField(
          value = newAggName,
          onValueChange = { newAggName = it },
          label = { Text("歌单名称") },
          placeholder = { Text("例如：跨平台常听") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(modifier = Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          MochiButton(onClick = { showCreateAggDialog = false }, style = MochiButtonStyle.Text) { Text("取消") }
          MochiButton(
            enabled = newAggName.isNotBlank(),
            onClick = {
              val created = multiAccountStore.createLocalPlaylist(newAggName)
              showCreateAggDialog = false
              onOpenPlaylist(created.toPlaylist())
            },
          ) { Text("创建") }
        }
      }
    }
  }
}

@Composable
private fun QuickTile(
  icon: ImageVector,
  title: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  // Keep a full touch target around the half-height glass capsule.
  Box(modifier.heightIn(min = 48.dp).mochiPressDeform().clip(CircleShape)
    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
    contentAlignment = Alignment.Center) {
    Box(Modifier.fillMaxWidth().heightIn(min = 34.dp).clip(CircleShape)
      .background(MaterialTheme.colorScheme.onSurface.copy(if (selected) .14f else .065f)), contentAlignment = Alignment.Center) {
      Row(Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(17.dp), tint = if (icon == Icons.Rounded.Favorite) HeartRed else MaterialTheme.colorScheme.onSurface)
        Text(
          title,
          color = MaterialTheme.colorScheme.onSurface,
          style = MaterialTheme.typography.labelMedium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
      }
    }
  }
}

@Composable
private fun EmptyHint(text: String) {
  Box(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 24.dp, vertical = 32.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun BiliSpecialCard(
  icon: ImageVector,
  title: String,
  subtitle: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val brand = Color(MusicPlatform.BILIBILI.brandColor)
  GlassSurface(
    corner = 16.dp,
    plain = MaterialTheme.colorScheme.surfaceContainerHigh,
    modifier = modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Box(
        modifier = Modifier
          .size(36.dp)
          .clip(RoundedCornerShape(10.dp))
          .background(brand.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
      ) {
        Icon(icon, contentDescription = null, tint = brand, modifier = Modifier.size(20.dp))
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
          text = title,
          style = MaterialTheme.typography.bodyMedium,
          fontWeight = FontWeight.Bold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}
