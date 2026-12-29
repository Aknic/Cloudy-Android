package com.cloudy.player.ui

import android.app.Activity
import com.cloudy.player.ui.visual.RequestRefreshRate
import com.cloudy.player.ui.visual.motionMillis
import com.cloudy.player.ui.visual.atSpeed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch
import com.cloudy.player.ui.visual.ExpandEase
import com.cloudy.player.ui.visual.RetreatEase
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import com.cloudy.player.ui.catalog.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import com.cloudy.player.ui.visual.FloatingGlassSheet
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.cloudy.player.ui.visual.MenuSearch
import androidx.compose.material3.Text
import com.cloudy.player.ui.mochi.LocalMochiToastState
import com.cloudy.player.ui.mochi.cloudyNotice
import ui.feice.mochi.effect.content.MochiBlurText
import ui.feice.mochi.effect.symbol.MochiSymbol
import com.cloudy.player.ui.mochi.HorizontalScrollTouchSlop
import com.cloudy.player.ui.mochi.RestoreTouchSlop
import com.cloudy.player.ui.mochi.canScrollAny
import com.cloudy.player.ui.mochi.cloudyShortListBounce
import com.cloudy.player.ui.mochi.mochiListBehavior
import com.cloudy.player.ui.mochi.preferVerticalScrollOverHorizontal
import com.cloudy.player.ui.mochi.rememberCloudyHorizontalOverscrollEffect
import com.cloudy.player.ui.mochi.rememberCloudyOverscrollEffect
import ui.feice.mochi.anim.MochiMotionTokens
import ui.feice.mochi.anim.MochiSprings
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import com.cloudy.player.CloudyApplication
import com.cloudy.player.data.netease.AppPreferences
import com.cloudy.player.data.netease.MotionLevel
import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.data.netease.Playlist
import com.cloudy.player.data.netease.ThemePreference
import com.cloudy.player.data.netease.Track
import com.cloudy.player.player.PlaybackUiState
import com.cloudy.player.ui.components.TrackRow
import com.cloudy.player.ui.home.HomeFeed
import com.cloudy.player.ui.home.HomeScreen
import com.cloudy.player.ui.library.LibraryScreen
import com.cloudy.player.ui.login.LoginDialog
import com.cloudy.player.ui.nowplaying.NowPlayingScreen
import com.cloudy.player.ui.playlist.PlaylistDetailScreen
import com.cloudy.player.ui.search.SearchScreen
import com.cloudy.player.ui.search.SearchState
import com.cloudy.player.ui.settings.SettingsScreen
import com.cloudy.player.ui.theme.CloudyTheme
import com.cloudy.player.ui.theme.rememberThemeReveal
import com.cloudy.player.ui.visual.BoundsRef
import com.cloudy.player.ui.visual.CloudyEase
import com.cloudy.player.ui.visual.CloudyGrowDialog
import com.cloudy.player.ui.visual.FloatingNavigation
import com.cloudy.player.ui.visual.SideNavigationRail
import com.cloudy.player.ui.visual.LocalAdaptiveMetrics
import com.cloudy.player.ui.visual.computeAdaptiveMetrics
import com.cloudy.player.ui.visual.EdgeBar
import com.cloudy.player.ui.visual.GlassBackdrop
import com.cloudy.player.ui.visual.GlassPlace
import com.cloudy.player.ui.visual.GlassSource
import com.cloudy.player.ui.visual.GlassStyle
import com.cloudy.player.ui.visual.GlassSurface
import com.cloudy.player.ui.visual.GrowPanelOverlay
import com.cloudy.player.ui.visual.LocalBackdrop
import com.cloudy.player.ui.visual.LocalBottomContentPadding
import com.cloudy.player.ui.visual.LocalGlassStyle
import com.cloudy.player.ui.visual.LocalWindowGlassDemand
import com.cloudy.player.ui.visual.LocalWindowScene
import com.cloudy.player.ui.visual.MovingPage
import com.cloudy.player.ui.visual.PANEL
import com.cloudy.player.ui.visual.canShareBar
import com.cloudy.player.ui.visual.fadePage
import com.cloudy.player.ui.visual.PlayerGlassElevation
import com.cloudy.player.data.netease.GlassKind
import com.cloudy.player.ui.visual.lerpFloat
import com.cloudy.player.ui.visual.lerpRect
import com.cloudy.player.ui.visual.recordGlass
import com.cloudy.player.ui.visual.rememberGlassSource
import com.cloudy.player.ui.visual.smoothstep
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

// Keep downloaded tracks in memory across rotations without putting a whole
// playlist into Android's saved instance state.
internal class PlaylistNavigation : androidx.lifecycle.ViewModel() {
  val current = mutableStateOf<Playlist?>(null)
  val pages = mutableStateListOf<CatalogPage>()
}

private data class MainScreen(val playlist: Playlist?, val catalog: CatalogPage?)
private class PanelCoordinates {
  var layout: androidx.compose.ui.layout.LayoutCoordinates? = null
}
private val NowPlayingRoundedShape = MochiRoundedRectangle(28.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudyApp(app: CloudyApplication) {
  val prefs by app.sessionStore.preferences.collectAsState()
  val plugins by app.multiAccountStore.config.collectAsState()
  val profile = app.sessionStore.profile.collectAsState().value.takeIf { plugins.isEnabled(MusicPlatform.NETEASE) }
  val cookies by app.sessionStore.cookies.collectAsState()
  val playback by app.playerController.state.collectAsState()
  val positionFlow = app.playerController.positionMs

  val pager = rememberPagerState(initialPage = prefs.startTab.tabIndex) { 3 }
  val selectedTab = pager.currentPage
  val navigationState = androidx.lifecycle.viewmodel.compose.viewModel<PlaylistNavigation>()
  var openPlaylist by navigationState.current
  var showSettings by rememberSaveable { mutableStateOf(false) }
  var settingsInitialTab by rememberSaveable { mutableIntStateOf(0) }
  var settingsAnchor by remember { mutableStateOf<Rect?>(null) }
  var showNowPlaying by rememberSaveable { mutableStateOf(false) }
  var showQueue by remember { mutableStateOf(false) }
  var confirmClearQueue by remember { mutableStateOf(false) }
  var showLogin by remember { mutableStateOf(false) }
  var loginPlatform by remember { mutableStateOf(MusicPlatform.NETEASE) }
  var npFlyingCover by remember { mutableStateOf(false) }
  val openLoginFor: (MusicPlatform) -> Unit = { target ->
    loginPlatform = target
    showLogin = true
  }

  // Non-State refs for layout geometry -> zero recomposition on layout/scroll!
  val rootRef = remember { BoundsRef() }
  val miniBarRef = remember { BoundsRef() }
  val miniCoverRef = remember { BoundsRef() }
  val npCoverRef = remember { BoundsRef() }
  val barSpinAngle = remember(playback.currentTrack?.id) { mutableFloatStateOf(0f) }

  // On-demand glass capture counter: window FBO only records when a sheet/menu/dialog is open.
  val windowGlassDemand = remember { mutableIntStateOf(0) }

  val mochiToastState = rememberMochiToastState()
  val catalogScope = androidx.compose.runtime.rememberCoroutineScope()
  val catalog = remember(profile?.userId, plugins.enabledPlatforms) {
    CatalogState(app, profile?.userId, navigationState.pages, catalogScope, mochiToastState::cloudyNotice) {
      val fromPlayer = showNowPlaying
      showNowPlaying = false
      fromPlayer
    }
  }
  val currentPage = catalog.pages.lastOrNull()
  val backFromCatalog: () -> Unit = {
    if (catalog.pages.removeLastOrNull()?.fromPlayer == true && playback.currentTrack != null) {
      showNowPlaying = true
    }
  }
  val feed = remember(profile?.userId, plugins.enabledPlatforms) { HomeFeed() }
  val searchState = remember(profile?.userId, plugins.enabledPlatforms) { SearchState() }
  val tabs = rememberSaveableStateHolder()

  LaunchedEffect(plugins.enabledPlatforms) {
    catalog.pages.removeAll { !plugins.isEnabled(it.entry.platform) }
    MusicPlatform.entries.filterNot { plugins.isEnabled(it) }.forEach { disabled ->
      app.multiSource.playlistCache.invalidatePlatform(disabled)
      app.playlistScrollStore.clearWhere { key ->
        if (disabled == MusicPlatform.NETEASE) key.startsWith("playlist:") || key.startsWith("deck:")
        else key.startsWith("${disabled.id}:")
      }
    }
    openPlaylist?.let { list ->
      if (list.deckPage != com.cloudy.player.data.netease.DeckPageId.WEEK && !plugins.isEnabled(list.platform)) openPlaylist = null
      else if (list.platform == MusicPlatform.LOCAL) {
        val tracks = list.tracks.filter { plugins.isEnabled(it.effectivePlatform) }
        if (tracks.size != list.tracks.size) openPlaylist = list.copy(tracks = tracks, trackCount = tracks.size)
      }
    }
    if (playback.currentTrack?.let { !plugins.isEnabled(it.effectivePlatform) } == true) {
      showNowPlaying = false
      showQueue = false
      app.playerController.clearQueue()
    } else {
      playback.queue.indices.reversed().forEach { i ->
        if (!plugins.isEnabled(playback.queue[i].effectivePlatform)) app.playerController.removeQueued(i)
      }
    }
  }

  val qqAccountId = app.multiAccountStore.qqAccount.collectAsState().value?.accountId
  val biliAccountId = app.multiAccountStore.bilibiliAccount.collectAsState().value?.accountId
  var lastNeteaseUid by remember { mutableStateOf(profile?.userId) }
  var lastQqAccountId by remember { mutableStateOf(qqAccountId) }
  var lastBiliAccountId by remember { mutableStateOf(biliAccountId) }
  LaunchedEffect(profile?.userId, qqAccountId, biliAccountId) {
    if (profile?.userId != lastNeteaseUid) {
      app.multiSource.playlistCache.invalidatePlatform(MusicPlatform.NETEASE)
      lastNeteaseUid = profile?.userId
    }
    if (qqAccountId != lastQqAccountId) {
      app.multiSource.playlistCache.invalidatePlatform(MusicPlatform.QQ)
      lastQqAccountId = qqAccountId
    }
    if (biliAccountId != lastBiliAccountId) {
      app.multiSource.playlistCache.invalidatePlatform(MusicPlatform.BILIBILI)
      lastBiliAccountId = biliAccountId
    }
  }

  LaunchedEffect(cookies.hasSession, plugins.isEnabled(MusicPlatform.NETEASE)) {
    if (plugins.isEnabled(MusicPlatform.NETEASE) && cookies.hasSession && profile == null) {
      runCatching { app.neteaseApi.getCurrentAccount() }
    }
  }

  // Background preload of created playlists & saved albums (mirroring nya-owo/cloudy's
  // post-login library warmup) so opening「我的」renders warm data immediately.
  LaunchedEffect(catalog, profile?.userId, qqAccountId, biliAccountId, plugins.enabledPlatforms) {
    if (plugins.isEnabled(MusicPlatform.NETEASE) && profile != null) {
      launch { runCatching { catalog.refresh(com.cloudy.player.data.netease.SearchKind.PLAYLIST) } }
      launch { runCatching { catalog.refresh(com.cloudy.player.data.netease.SearchKind.ALBUM) } }
    }
    if (plugins.isEnabled(MusicPlatform.QQ) && !qqAccountId.isNullOrBlank()) {
      launch(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
          val mine = app.multiSource.getQqCollection(com.cloudy.player.data.netease.SearchKind.PLAYLIST, saved = false)
          app.libraryDiskCache.write(
            com.cloudy.player.data.multi.LibraryDiskCache.qqKey(qqAccountId, com.cloudy.player.data.netease.SearchKind.PLAYLIST, saved = false),
            mine,
          )
        }
        runCatching {
          val albums = app.multiSource.getQqCollection(com.cloudy.player.data.netease.SearchKind.ALBUM, saved = true)
          app.libraryDiskCache.write(
            com.cloudy.player.data.multi.LibraryDiskCache.qqKey(qqAccountId, com.cloudy.player.data.netease.SearchKind.ALBUM, saved = true),
            albums,
          )
        }
      }
    }
    if (plugins.isEnabled(MusicPlatform.BILIBILI) && !biliAccountId.isNullOrBlank()) {
      launch(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
          val created = app.multiSource.getBilibiliFolders(collected = false)
          app.libraryDiskCache.writePlaylists(
            com.cloudy.player.data.multi.LibraryDiskCache.bilibiliKey(biliAccountId, collected = false),
            created,
          )
        }
      }
    }
  }

  LaunchedEffect(playback.likeStateSyncTick) {
    if (playback.likeStateSyncTick <= 0) return@LaunchedEffect
    val tr = playback.currentTrack ?: return@LaunchedEffect
    if (!tr.isLocal && tr.platform == MusicPlatform.NETEASE) {
      catalog.changes[com.cloudy.player.data.netease.SearchKind.SONG to tr.id] = playback.isCurrentTrackLiked
      catalog.revision++
    }
  }

  LaunchedEffect(playback.errorMessage) {
    val msg = playback.errorMessage ?: return@LaunchedEffect
    mochiToastState.cloudyNotice(msg)
    app.playerController.clearError()
  }

  BackHandler(enabled = showNowPlaying || showSettings || currentPage != null || openPlaylist != null) {
    when {
      showNowPlaying -> showNowPlaying = false
      showSettings -> showSettings = false
      currentPage != null -> backFromCatalog()
      openPlaylist != null -> openPlaylist = null
    }
  }

  val systemDark = isSystemInDarkTheme()
  val isDark = when (prefs.theme) {
    ThemePreference.SYSTEM -> systemDark
    ThemePreference.DARK -> true
    ThemePreference.LIGHT -> false
  }

  val view = LocalView.current
  if (!view.isInEditMode) {
    (view.context as? Activity)?.window?.let { RequestRefreshRate(it, view, prefs.prefer90Hz, prefs.powerSaver) }
    SideEffect {
      val window = (view.context as? Activity)?.window
      if (window != null) {
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars =
          if (showNowPlaying) false else !isDark
      }
    }
  }

  val npMotion = if (prefs.powerSaver) MotionLevel.OFF else prefs.motionLevel

  CloudyTheme(prefs = prefs, coverPalette = playback.coverPalette) {
    val reveal = rememberThemeReveal(showSettings && !showNowPlaying && !prefs.powerSaver, prefs.motionLevel)
    val style = GlassStyle(prefs, isDark)
    val background = rememberGlassSource(style = style, retainWallpaper = true).takeIf { style.enabled }
    val pageScene = rememberGlassSource(hasText = true, style = style).takeIf { style.enabled }
    val window = rememberGlassSource(hasText = true, style = style).takeIf { style.enabled }
    val needsWindowGlass = window != null &&
      (showQueue || showLogin || confirmClearQueue || windowGlassDemand.intValue > 0)
    val sampleBar = pageScene != null && style.kind(GlassPlace.BAR) != GlassKind.PLAIN &&
      playback.currentTrack != null
    val needsPageScene = sampleBar &&
      !showNowPlaying &&
      !showSettings

    val openSettingsAt: (Int, Rect?) -> Unit = { tab, anchor ->
      settingsInitialTab = tab
      settingsAnchor = anchor
      showSettings = true
    }

    CompositionLocalProvider(
      LocalCatalog provides catalog,
      LocalGlassStyle provides style,
      LocalBackdrop provides background,
      LocalWindowScene provides if (needsWindowGlass) window else background,
      LocalWindowGlassDemand provides windowGlassDemand,
      LocalMochiToastState provides mochiToastState,
    ) {
      val playNext: (Track) -> Unit = { track ->
        app.playerController.playNextInQueue(track)
        showQueue = true
      }

      Box(
        Modifier
          .fillMaxSize()
          .onGloballyPositioned { rootRef.rect = it.boundsInWindow() }
          .then(reveal.modifier)
          .recordGlass(if (needsWindowGlass) window else null),
      ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
          val density = LocalDensity.current
          val adaptive = remember(maxWidth, maxHeight) { computeAdaptiveMetrics(maxWidth, maxHeight) }
          val currentTrack = playback.currentTrack
          val useSideRail = adaptive.isLandscapeRail
          val sharedBar = !useSideRail && currentTrack != null && canShareBar(maxWidth, density.fontScale)
          var navBarHeightPx by remember { mutableIntStateOf(with(density) { 64.dp.roundToPx() }) }
          var miniBarHeightPx by remember { mutableIntStateOf(with(density) { 54.dp.roundToPx() }) }

          val navBarHeightDp = with(density) { navBarHeightPx.toDp() }
          val miniBarHeightDp = with(density) { miniBarHeightPx.toDp() }
          val statusTopDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
          val navBottomInsetDp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
          val bottomScrollInset = when {
            useSideRail -> navBottomInsetDp + if (currentTrack != null) miniBarHeightDp + 22.dp else 12.dp
            else -> navBarHeightDp + if (currentTrack != null && !sharedBar) miniBarHeightDp + 6.dp else 0.dp
          }

          val selectMainTab: (Int) -> Unit = { tab ->
            if (openPlaylist != null || currentPage != null || prefs.powerSaver || prefs.motionLevel == MotionLevel.OFF) {
              pager.requestScrollToPage(tab)
            } else {
              catalogScope.launch {
                val spec = if (prefs.motionLevel == MotionLevel.LITE) MochiSprings.smooth<Float>(motionMillis(180, prefs.motionSpeed))
                else MochiMotionTokens.Page.atSpeed(prefs.motionSpeed)
                pager.animateScrollToPage(tab, animationSpec = spec)
              }
            }
            catalog.pages.clear()
            openPlaylist = null
            showSettings = false
          }

          // Layer 1 + 2: Wallpaper + (optional Left Side Rail) + Full-height scrolling pages
          // (recorded into pageScene when MiniPlayer is visible for pixel-accurate refraction).
          CompositionLocalProvider(
            LocalAdaptiveMetrics provides adaptive,
            LocalBottomContentPadding provides bottomScrollInset,
          ) {
            Box(Modifier.fillMaxSize().recordGlass(if (needsPageScene) pageScene else null)) {
              GlassBackdrop(background, playback.currentTrack?.coverUrl(600), playback.coverPalette)

              Row(Modifier.fillMaxSize()) {
                if (useSideRail) {
                  SideNavigationRail(
                    selected = if (showSettings || currentPage != null || openPlaylist != null) -1 else selectedTab,
                    settingsSelected = showSettings,
                    railWidth = adaptive.sideRailWidth,
                    onSelectTab = selectMainTab,
                    onOpenSettings = { anchor -> openSettingsAt(0, anchor) },
                  )
                }

                // Single combined Offscreen fade layer: gently feathers scrolling pages into
                // the borderless docked bottom navigation bar (portrait) or bottom inset (rail).
                val bottomTransparentBand = if (useSideRail) {
                  (navBottomInsetDp - 4.dp).coerceAtLeast(0.dp)
                } else {
                  (navBarHeightDp - 12.dp).coerceAtLeast(0.dp)
                }
                val bottomFeatherSpan = when {
                  useSideRail -> if (currentTrack != null) 28.dp else 20.dp
                  currentTrack != null && !sharedBar -> 46.dp
                  else -> 52.dp
                }
                val topFadeOffset = if (openPlaylist == null && currentPage == null) statusTopDp else null
                MovingPage(
                  page = MainScreen(openPlaylist, currentPage),
                  modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .fadePage(
                      top = topFadeOffset,
                      bottom = bottomTransparentBand,
                      span = 12.dp,
                      bottomSpan = bottomFeatherSpan,
                    ),
                  order = { it.catalog?.let { page -> PANEL + page.depth } ?: if (it.playlist != null) PANEL else 0 },
                ) { screen ->
                if (screen.catalog != null) {
                  CatalogScreen(screen.catalog, playback.currentTrack?.id, backFromCatalog)
                } else if (screen.playlist != null) {
                  val styles = feed.styles.takeIf { screen.playlist.deckPage == com.cloudy.player.data.netease.DeckPageId.STYLE }
                  if (screen.playlist.deckPage == com.cloudy.player.data.netease.DeckPageId.WEEK)
                    com.cloudy.player.ui.home.WeekReport(app.playerController) { openPlaylist = null }
                  else PlaylistDetailScreen(
                    playlistSummary = screen.playlist,
                    styles = styles,
                    api = app.neteaseApi,
                    currentTrackId = playback.currentTrack?.id,
                    onBack = { openPlaylist = null },
                    onPlayNext = playNext,
                    onPlayTracks = { tracks, idx, mode ->
                      app.playerController.playQueue(tracks, idx, mode, (styles?.playlist ?: screen.playlist).sourceKey)
                    },
                  )
                } else {
                  tabs.SaveableStateProvider("mainTabs") {
                    val pagerOverscroll = rememberCloudyHorizontalOverscrollEffect()
                    HorizontalScrollTouchSlop(multiplier = 2.5f) {
                      HorizontalPager(
                        state = pager,
                        overscrollEffect = pagerOverscroll,
                        modifier = Modifier.fillMaxSize().testTag("mainPager"),
                        userScrollEnabled = !showSettings && !showNowPlaying && !showLogin && !showQueue &&
                          openPlaylist == null && currentPage == null,
                      ) { tab ->
                        RestoreTouchSlop {
                          Box(
                            Modifier
                              .fillMaxSize()
                              .statusBarsPadding()
                              .preferVerticalScrollOverHorizontal(
                                key = tab,
                                pagerSlopMultiplier = 2.5f,
                                isEdgeDrag = { dx -> (tab == 0 && dx > 0f) || (tab == 2 && dx < 0f) },
                              ),
                          ) {
                        when (tab) {
                          0 -> {
                            HomeScreen(
                              feed = feed,
                              playingSource = playback.queueSource,
                              onPlayDeck = { list, idx ->
                                val fm = list.deckPage == com.cloudy.player.data.netease.DeckPageId.FM
                                app.playerController.playQueue(list.tracks, idx, source = if (fm) "fm:${feed.fmMode}" else list.sourceKey)
                                if (fm) showNowPlaying = true
                              },
                              playing = playback.isPlaying && !showNowPlaying,
                              weekDays = app.playerController.weekDays.collectAsState().value,
                              api = app.neteaseApi,
                              prefs = prefs,
                              profile = profile,
                              currentTrackId = playback.currentTrack?.id,
                              onQqLogin = { openLoginFor(MusicPlatform.QQ) },
                              onOpenPlaylist = { if (it.deckPage == com.cloudy.player.data.netease.DeckPageId.FM) showNowPlaying = true else openPlaylist = it },
                              onPlayNext = playNext,
                              onPlayTracks = { tracks, idx -> app.playerController.playQueue(tracks, idx) },
                              onOpenLogin = { openLoginFor(MusicPlatform.NETEASE) },
                              onOpenHomeCustomize = { anchor -> openSettingsAt(2, anchor) },
                              onOpenSettings = { anchor -> openSettingsAt(0, anchor) },
                            )
                          }
                          1 -> {
                            SearchScreen(
                              state = searchState,
                              session = app.sessionStore,
                              userId = profile?.userId,
                              active = selectedTab == 1 && currentPage == null && openPlaylist == null && !showSettings && !showNowPlaying,
                              api = app.neteaseApi,
                              multiSource = app.multiSource,
                              currentTrackId = playback.currentTrack?.id,
                              onPlayNext = playNext,
                              onPlayTracks = { tracks, idx -> app.playerController.playQueue(tracks, idx) },
                              onOpenPlaylist = { openPlaylist = it },
                            )
                          }
                          else -> {
                            LibraryScreen(
                              api = app.neteaseApi,
                              localRepo = app.localMusicRepository,
                              multiSource = app.multiSource,
                              multiAccountStore = app.multiAccountStore,
                              prefs = prefs,
                              profile = profile,
                              currentTrackId = playback.currentTrack?.id,
                              onOpenLogin = openLoginFor,
                              onOpenAccountManager = { anchor -> openSettingsAt(3, anchor) },
                              onOpenLibraryCustomize = { anchor -> openSettingsAt(2, anchor) },
                              onOpenSettings = { anchor -> openSettingsAt(0, anchor) },
                              onOpenPlaylist = { openPlaylist = it },
                              onPlayNext = playNext,
                              onPlayTracks = { tracks, idx -> app.playerController.playQueue(tracks, idx) },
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
            }
          }

          // Layer 3: Translucent floating mini-player (+ borderless bottom nav in portrait mode)
          val playerBar: @Composable (Track) -> Unit = { track ->
            MiniPlayerBar(
              source = if (sampleBar) pageScene else background,
              spinAngleState = barSpinAngle,
              hideCoverForFlight = npFlyingCover,
              onBarPositioned = {
                miniBarRef.rect = it
                val h = it.height.roundToInt().coerceAtLeast(1)
                if (h != miniBarHeightPx) miniBarHeightPx = h
              },
              onCoverPositioned = { miniCoverRef.rect = it },
              onOpenQueue = { showQueue = true },
              onPrevious = { app.playerController.playPrevious() },
              track = track,
              isPlaying = playback.isPlaying,
              isBuffering = playback.isBuffering,
              positionFlow = positionFlow,
              durationMs = playback.durationMs,
              prefs = if (useSideRail) prefs.copy(barFloating = true) else prefs,
              onClick = { showNowPlaying = true },
              onTogglePlayPause = { app.playerController.togglePlayPause() },
              onNext = { app.playerController.playNext() },
            )
          }

          val navigation: @Composable (Modifier) -> Unit = { bounds ->
            FloatingNavigation(
              selected = if (showSettings || currentPage != null || openPlaylist != null) -1 else selectedTab,
              modifier = bounds,
              select = selectMainTab,
            )
          }

          if (useSideRail) {
            if (currentTrack != null) {
              Row(Modifier.fillMaxSize()) {
                Spacer(Modifier.width(adaptive.sideRailWidth))
                Box(Modifier.weight(1f).fillMaxHeight()) {
                  Box(
                    Modifier
                      .align(Alignment.BottomCenter)
                      .navigationBarsPadding()
                      .padding(horizontal = 16.dp, vertical = 10.dp)
                      .widthIn(max = adaptive.miniPlayerMaxWidth)
                      .fillMaxWidth(),
                  ) {
                    playerBar(currentTrack)
                  }
                }
              }
            }
          } else if (sharedBar) {
            Box(
              Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .onGloballyPositioned {
                  if (it.size.height != navBarHeightPx) navBarHeightPx = it.size.height
                },
            ) {
              EdgeBar {
                Row(
                  Modifier.fillMaxWidth().navigationBarsPadding(),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Box(Modifier.weight(1f)) { playerBar(currentTrack) }
                  navigation(Modifier.width(252.dp).padding(end = 6.dp))
                }
              }
            }
          } else {
            Column(Modifier.fillMaxWidth().align(Alignment.BottomCenter)) {
              if (currentTrack != null) {
                playerBar(currentTrack)
              }
              Box(
                Modifier
                  .fillMaxWidth()
                  .onGloballyPositioned {
                    if (it.size.height != navBarHeightPx) navBarHeightPx = it.size.height
                  },
              ) {
                EdgeBar {
                  navigation(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp))
                }
              }
            }
          }
          }

        }

        // Layer 4: Settings overlay springing out of the top-right gear / customize button.
        // Reuses the already-rendered wallpaper GraphicsLayer (zero duplicate GlassBackdrop work!)
        // and reads animation progress strictly in Draw/graphicsLayer phase (0 recompositions).
        GrowPanelOverlay(
          visible = showSettings,
          anchorBounds = settingsAnchor,
          modifier = Modifier.zIndex(5f),
        ) { progressProvider ->
          val baseColor = MaterialTheme.colorScheme.background
          Box(
            Modifier
              .fillMaxSize()
              .background(baseColor)
              .drawBehind {
                background?.let { drawLayer(it.layer) }
              },
          ) {
            if (background == null && prefs.customBgPath.isNotBlank()) {
              GlassBackdrop(null, playback.currentTrack?.coverUrl(600), playback.coverPalette)
            }
            Box(
              Modifier
                .fillMaxSize()
                .graphicsLayer {
                  alpha = if (npMotion == MotionLevel.FULL) smoothstep(0.14f, 0.58f, progressProvider()) else 1f
                },
            ) {
              SettingsScreen(
                reportStatus = app.playerController.reports.status.collectAsState().value,
                qqReportStatus = app.playerController.reports.qqStatus.collectAsState().value,
                prefs = prefs,
                profile = profile,
                coverPalette = playback.coverPalette,
                sessionStore = app.sessionStore,
                multiAccountStore = app.multiAccountStore,
                qqApi = app.qqMusicApi,
                bilibiliApi = app.bilibiliMusicApi,
                initialTab = settingsInitialTab,
                onChooseTheme = { next ->
                  val dark = when (next) {
                    ThemePreference.DARK -> true
                    ThemePreference.LIGHT -> false
                    ThemePreference.SYSTEM -> systemDark
                  }
                  if (isDark == dark) app.sessionStore.setTheme(next)
                  else reveal.change { app.sessionStore.setTheme(next) }
                },
                onOpenLogin = openLoginFor,
                onLogout = { target ->
                  when (target) {
                    MusicPlatform.NETEASE -> app.sessionStore.clearSession()
                    else -> app.multiAccountStore.clearPlatform(target)
                  }
                },
                onBack = { showSettings = false },
              )
            }
          }
        }

        // Layer 5: Isolated Now Playing overlay host -> zero root recompositions during expand/collapse!
        NowPlayingOverlayHost(
          visible = showNowPlaying && playback.currentTrack != null,
          motion = npMotion,
          api = app.neteaseApi,
          playback = playback,
          positionFlow = positionFlow,
          prefs = prefs,
          queueOpen = showQueue,
          rootRef = rootRef,
          miniBarRef = miniBarRef,
          miniCoverRef = miniCoverRef,
          npCoverRef = npCoverRef,
          barSpinAngle = barSpinAngle,
          onFlyingCoverChanged = { npFlyingCover = it },
          onSelectTrack = app.playerController::playTrackAt,
          onPlayTrack = { similar ->
            app.playerController.playNextInQueue(similar)
            app.playerController.playNext()
          },
          onOpenPlaylist = { pl -> catalog.pages.clear(); openPlaylist = pl },
          onQuality = app.playerController::changeQuality,
          onCycleBackdrop = {
            if (prefs.powerSaver) {
              app.sessionStore.setPowerSaver(false)
            } else {
              app.sessionStore.setBackdropMode(prefs.backdropMode.next())
            }
          },
          onToggleTranslation = { app.sessionStore.setShowTranslation(!prefs.showTranslation) },
          onToggleRoman = { app.sessionStore.setShowRoman(!prefs.showRoman) },
          onTogglePlayPause = { app.playerController.togglePlayPause() },
          onNext = { app.playerController.playNext() },
          onPrevious = { app.playerController.playPrevious() },
          onSeekTo = { app.playerController.seekTo(it) },
          onCyclePlayMode = { app.playerController.cyclePlayMode() },
          onOpenQueue = { showQueue = true },
          onDismiss = { showNowPlaying = false },
        )

        // Keep one host alive across page transitions so an in-flight notice isn't restarted.
        MochiToastHost(mochiToastState, Modifier.zIndex(10f))
      }

      profile?.userId?.let { owner ->
        key(owner) { com.cloudy.player.ui.home.StylePicker(feed.styles, app.neteaseApi, owner) }
      }
      ArtistChooser(catalog)
      if (showQueue) {
        var query by remember { mutableStateOf("") }
        val listState = rememberLazyListState()
        val rows = remember(query, playback.queue) {
          playback.queue.withIndex().filter { (_, song) ->
            query.isBlank() || song.name.contains(query, true) || song.artistNames().contains(query, true)
          }
        }
        LaunchedEffect(query, playback.currentIndex) {
          listState.scrollToItem(if (query.isBlank()) playback.currentIndex.coerceAtLeast(0) else 0)
        }
        val sheet = rememberGlassSource(hasText = true, underlay = window).takeIf { style.enabled }
        FloatingGlassSheet(onDismiss = { showQueue = false }, record = sheet) {
          CompositionLocalProvider(LocalWindowScene provides sheet) {
            Column {
              Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                  "待播清单  ${playback.queue.size}",
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                  modifier = Modifier.weight(1f),
                )
                MochiButton(onClick = { confirmClearQueue = true }, style = MochiButtonStyle.Text) { Text("清空待播") }
              }
              MenuSearch(query, "搜索歌曲或歌手") { query = it }
              val queueOverscroll = rememberCloudyOverscrollEffect()
              LazyColumn(
                state = listState,
                overscrollEffect = queueOverscroll,
                flingBehavior = MochiScrollDefaults.flingBehavior(),
                modifier = Modifier
                  .fillMaxWidth()
                  .height(380.dp)
                  .cloudyShortListBounce(queueOverscroll, listState::canScrollAny, allowPositive = false)
                  .mochiListBehavior(listState, velocityBlur = false),
              ) {
                if (rows.isEmpty()) item { Text("没有匹配的歌曲", Modifier.padding(20.dp)) }
                itemsIndexed(rows, key = { _, row -> row.index }) { _, row ->
                  val idx = row.index
                  TrackRow(
                    track = row.value,
                    index = idx + 1,
                    isCurrent = idx == playback.currentIndex,
                    onPlayNext = { query = ""; playNext(it) },
                    onRemove = if (idx == playback.currentIndex) null else ({ app.playerController.removeQueued(idx) }),
                    onClick = {
                      app.playerController.playTrackAt(idx)
                      showQueue = false
                    },
                  )
                }
              }
            }
          }
        }
      }

      // Bidirectional animated confirm dialog for clearing queue
      CloudyGrowDialog(
        visible = confirmClearQueue,
        onDismiss = { confirmClearQueue = false },
      ) {
        GlassSurface(
          Modifier.fillMaxWidth(0.86f),
          place = GlassPlace.DIALOG,
          source = window,
          corner = 24.dp,
        ) {
          Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("清空待播清单？", style = MaterialTheme.typography.titleLarge)
            Text("将停止当前播放，保留原有歌单和本地文件。")
            Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              MochiButton(onClick = { confirmClearQueue = false }, style = MochiButtonStyle.Text) { Text("取消") }
              MochiButton(
                onClick = {
                  confirmClearQueue = false
                  showQueue = false
                  showNowPlaying = false
                  app.playerController.clearQueue()
                },
                style = MochiButtonStyle.Tonal,
              ) { Text("清空") }
            }
          }
        }
      }

      LoginDialog(
        visible = showLogin,
        api = app.neteaseApi,
        qqApi = app.qqMusicApi,
        bilibiliApi = app.bilibiliMusicApi,
        initialPlatform = loginPlatform,
        enabledPlatforms = plugins.enabledPlatforms,
        onLoginSuccess = { prof ->
          app.sessionStore.setProfile(prof)
          catalog.revision++
          showLogin = false
        },
        onPlatformLoginSuccess = { acct ->
          catalog.toast("已登录 ${acct.platform.displayName}：${acct.nickname}")
          showLogin = false
        },
        onDismiss = { showLogin = false },
      )
    }
  }
}

/**
 * Isolated host for Now Playing expansion and shared cover flight.
 * Reads `npProgress.value` strictly inside `graphicsLayer` blocks so neither
 * `CloudyApp` nor `NowPlayingScreen` recomposes during expansion.
 */
@Composable
private fun NowPlayingOverlayHost(
  visible: Boolean,
  motion: MotionLevel,
  api: com.cloudy.player.data.netease.NeteaseApi,
  playback: PlaybackUiState,
  positionFlow: StateFlow<Long>,
  prefs: AppPreferences,
  queueOpen: Boolean,
  rootRef: BoundsRef,
  miniBarRef: BoundsRef,
  miniCoverRef: BoundsRef,
  npCoverRef: BoundsRef,
  barSpinAngle: MutableFloatState,
  onFlyingCoverChanged: (Boolean) -> Unit,
  onSelectTrack: (Int) -> Unit,
  onPlayTrack: (Track) -> Unit,
  onOpenPlaylist: (Playlist) -> Unit,
  onQuality: (com.cloudy.player.data.netease.AudioQuality) -> Unit,
  onCycleBackdrop: () -> Unit,
  onToggleTranslation: () -> Unit,
  onToggleRoman: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onNext: () -> Unit,
  onPrevious: () -> Unit,
  onSeekTo: (Long) -> Unit,
  onCyclePlayMode: () -> Unit,
  onOpenQueue: () -> Unit,
  onDismiss: () -> Unit,
) {
  fun ms(base: Int) = motionMillis(base, prefs.motionSpeed)
  val npProgress = remember { Animatable(if (visible) 1f else 0f) }
  var mounted by remember { mutableStateOf(visible) }

  LaunchedEffect(visible, motion) {
    if (visible) {
      mounted = true
      when (motion) {
        MotionLevel.OFF -> npProgress.snapTo(1f)
        MotionLevel.LITE -> npProgress.animateTo(1f, MochiSprings.smooth(ms(210)))
        MotionLevel.FULL -> npProgress.animateTo(1f, MochiMotionTokens.Present.atSpeed(prefs.motionSpeed))
      }
    } else if (mounted) {
      when (motion) {
        MotionLevel.OFF -> npProgress.snapTo(0f)
        MotionLevel.LITE -> npProgress.animateTo(0f, MochiSprings.smooth(ms(160)))
        MotionLevel.FULL -> npProgress.animateTo(0f, MochiMotionTokens.Settle.atSpeed(prefs.motionSpeed))
      }
      mounted = false
    }
  }

  val flying by remember(motion) {
    derivedStateOf {
      motion == MotionLevel.FULL &&
        npProgress.value in 0.01f..0.99f &&
        miniCoverRef.rect != null &&
        npCoverRef.rect != null &&
        rootRef.rect != null
    }
  }

  LaunchedEffect(flying) {
    onFlyingCoverChanged(flying)
  }

  val track = playback.currentTrack
  val playerState = rememberSaveableStateHolder()
  if ((!mounted && !visible) || track == null) return

  val contentAlphaProvider = remember(motion) {
    {
      val k = npProgress.value.coerceIn(0f, 1f)
      when (motion) {
        MotionLevel.OFF -> 1f
        MotionLevel.LITE -> k
        MotionLevel.FULL -> smoothstep(0.18f, 0.80f, k)
      }
    }
  }

  val host = remember { PanelCoordinates() }
  Box(
    modifier = Modifier
      .fillMaxSize()
      .zIndex(8f)
      .pointerInput(Unit) {}
      .graphicsLayer {
        val k = npProgress.value.coerceIn(0f, 1f)
        val full = rootRef.rect
        alpha = when (motion) {
          MotionLevel.OFF -> 1f
          MotionLevel.LITE -> k
          MotionLevel.FULL -> smoothstep(0f, 0.34f, k)
        }
        if (motion == MotionLevel.FULL && full != null && full.width > 0f && k < 1f) {
          val startCenterY = miniBarRef.rect?.center?.y ?: (full.bottom - 80.dp.toPx())
          val rem = 1f - k
          scaleX = lerpFloat(0.86f, 1f, k)
          scaleY = lerpFloat(0.80f, 1f, k)
          translationY = (startCenterY - full.center.y + full.height * 0.37f) * rem
          shape = NowPlayingRoundedShape
          clip = true
        } else {
          shape = RectangleShape
          clip = false
        }
      }
      .onGloballyPositioned { host.layout = it },
  ) {
    playerState.SaveableStateProvider("now-playing") {
      NowPlayingScreen(
        api = api,
        playback = playback,
        positionFlow = positionFlow,
        prefs = prefs,
        onSelectTrack = onSelectTrack,
        onPlayTrack = onPlayTrack,
        onOpenPlaylist = onOpenPlaylist,
        queueOpen = queueOpen,
        onQuality = onQuality,
        onCycleBackdrop = onCycleBackdrop,
        onToggleTranslation = onToggleTranslation,
        onToggleRoman = onToggleRoman,
        onTogglePlayPause = onTogglePlayPause,
        onNext = onNext,
        onPrevious = onPrevious,
        onSeekTo = onSeekTo,
        onCyclePlayMode = onCyclePlayMode,
        onOpenQueue = onOpenQueue,
        onDismiss = onDismiss,
        hideCoverForFlight = flying,
        // Measure in the panel's own space. Window bounds would include its in-flight translation.
        onCoverPositioned = { art ->
          val panel = host.layout
          val root = rootRef.rect
          if (panel != null && panel.isAttached && root != null) {
            npCoverRef.rect = panel.localBoundingBoxOf(art, clipBounds = false).translate(root.topLeft)
          }
        },
        contentAlphaProvider = contentAlphaProvider,
      )
    }
  }

  // GPU-only flying cover: positioned and scaled strictly inside graphicsLayer (0 recompositions!)
  if (flying) {
    val startRect = miniCoverRef.rect
    val endRect = npCoverRef.rect
    val full = rootRef.rect
    if (startRect != null && endRect != null && full != null && endRect.width > 0f && endRect.height > 0f) {
      val density = LocalDensity.current
      val targetW = with(density) { endRect.width.toDp() }
      val targetH = with(density) { endRect.height.toDp() }
      val coverShape = MochiRoundedRectangle(12.dp)
      Box(
        modifier = Modifier
          .zIndex(9f)
          .size(targetW, targetH)
          .graphicsLayer {
            val k = npProgress.value.coerceIn(0f, 1f)
            val rect = lerpRect(startRect, endRect, k)
            val arc = 4f * k * (1f - k)
            transformOrigin = TransformOrigin.Center
            translationX = rect.center.x - full.left - size.width / 2f + 10.dp.toPx() * arc
            translationY = rect.center.y - full.top - size.height / 2f
            scaleX = (rect.width / endRect.width).coerceAtLeast(0.05f)
            scaleY = (rect.height / endRect.height).coerceAtLeast(0.05f)
            if (prefs.barSpin) {
              val raw = barSpinAngle.floatValue % 360f
              val shortest = if (raw > 180f) raw - 360f else raw
              rotationZ = shortest * (1f - k) - 15f * arc
            }
            shadowElevation = lerpFloat(4f, 16f, k) * density.density
            shape = coverShape
            clip = true
          }
          .background(Color.White.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
      ) {
        val cover = track.coverUrl(160)
        Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = 0.5f))
        if (cover.isNotBlank()) {
          AsyncImage(
            model = coil.request.ImageRequest.Builder(androidx.compose.ui.platform.LocalContext.current)
              .data(cover).size(160).build(),
            contentDescription = track.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
          )
        }
      }
    }
  }
}

@Composable
internal fun MiniPlayerBar(
  source: GlassSource?,
  spinAngleState: MutableFloatState,
  hideCoverForFlight: Boolean,
  onBarPositioned: (Rect) -> Unit,
  onCoverPositioned: (Rect) -> Unit,
  onOpenQueue: () -> Unit,
  onPrevious: () -> Unit,
  track: Track,
  isPlaying: Boolean,
  isBuffering: Boolean,
  positionFlow: StateFlow<Long>,
  durationMs: Long,
  prefs: AppPreferences,
  onClick: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onNext: () -> Unit,
) {
  val liquidBar = LocalGlassStyle.current.kind(GlassPlace.BAR) == GlassKind.LIQUID
  val spinActive = prefs.barSpin && isPlaying && !prefs.powerSaver && prefs.motionLevel != MotionLevel.OFF
  LaunchedEffect(spinActive, track.id) {
    if (spinActive) {
      var previous = withFrameNanos { it }
      while (true) {
        withFrameNanos { now ->
          spinAngleState.floatValue = (spinAngleState.floatValue + (now - previous).coerceAtMost(100_000_000) * 3e-8f) % 360f
          previous = now
        }
      }
    }
  }

  val outerPadding = if (prefs.barFloating) PaddingValues(start = 12.dp, top = 4.dp, end = 12.dp, bottom = 4.dp) else PaddingValues(0.dp)

  Box(
    Modifier
      .fillMaxWidth()
      .zIndex(1f)
      .padding(outerPadding)
      .onGloballyPositioned { onBarPositioned(it.boundsInWindow()) }
      .pointerInput(track.id) {
        var travel = 0f
        detectVerticalDragGestures(onDragStart = { travel = 0f }, onDragEnd = {
          if (travel < -32.dp.toPx()) onClick()
        }) { _, dy -> travel += dy }
      }
      .pointerInput(track.id) {
        var x = 0f
        detectHorizontalDragGestures(
          onDragStart = { x = 0f },
          onDragEnd = {
            if (x > 56.dp.toPx()) onPrevious() else if (x < -56.dp.toPx()) onNext()
          },
        ) { _, dx -> x += dx }
      },
  ) {
    GlassSurface(
      source = source,
      place = GlassPlace.BAR,
      corner = if (prefs.barFloating) 100.dp else 0.dp,
      elevation = when {
        !prefs.barFloating -> 0.dp
        liquidBar -> PlayerGlassElevation
        else -> 6.dp
      },
      modifier = Modifier.fillMaxWidth(),
    ) {
      // A clickable parent merges Mochi's icon labels into "expand". Keep the
      // empty-area target behind the controls so each action retains its identity.
      Box(Modifier.matchParentSize().clickable(onClickLabel = "展开播放页", onClick = onClick))
      Column(modifier = Modifier.fillMaxWidth()) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Box(
            modifier = Modifier
              .size(36.dp)
              .onGloballyPositioned { onCoverPositioned(it.boundsInWindow()) }
              .graphicsLayer {
                rotationZ = if (prefs.barSpin) spinAngleState.floatValue else 0f
                alpha = if (hideCoverForFlight) 0f else 1f
              }
              .clip(if (prefs.barSpin) CircleShape else RoundedCornerShape(10.dp))
              .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Rounded.MusicNote,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val cover = track.coverUrl(160)
            if (cover.isNotBlank()) {
              AsyncImage(
                model = cover,
                contentDescription = track.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
              )
            }
          }
          Spacer(Modifier.width(8.dp))
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            MochiBlurText(
              text = track.name,
              style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            MochiBlurText(
              text = track.artistNames(),
              style = MaterialTheme.typography.bodySmall,
              color = if (liquidBar) MaterialTheme.colorScheme.onSurface.copy(alpha = .87f)
                else MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          MochiIconButton(onClick = onTogglePlayPause, modifier = Modifier.semantics(mergeDescendants = true) {},
            style = MochiButtonStyle.Text) {
            if (isBuffering) {
              CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            } else {
              MochiSymbol(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "暂停" else "播放",
              )
            }
          }
          MochiIconButton(onClick = onNext, modifier = Modifier.semantics(mergeDescendants = true) {},
            style = MochiButtonStyle.Text) {
            Icon(Icons.Rounded.SkipNext, contentDescription = "下一首")
          }
          MochiIconButton(onClick = onOpenQueue, modifier = Modifier.semantics(mergeDescendants = true) {},
            style = MochiButtonStyle.Text) {
            Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = "待播清单")
          }
        }
        MiniPlayerProgressBar(
          positionFlow = positionFlow,
          durationMs = durationMs,
          floating = prefs.barFloating,
        )
      }
    }
  }
}

@Composable
private fun MiniPlayerProgressBar(
  positionFlow: StateFlow<Long>,
  durationMs: Long,
  floating: Boolean,
) {
  val positionState = positionFlow.collectAsState()
  val activeColor = MaterialTheme.colorScheme.primary
  Box(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = if (floating) 26.dp else 0.dp)
      .height(2.dp)
      .drawBehind {
        if (durationMs <= 0L) return@drawBehind
        val progress = (positionState.value.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        val activeWidth = size.width * progress
        if (activeWidth > 0.5f) {
          val radius = CornerRadius(size.height / 2f, size.height / 2f)
          drawRoundRect(
            color = activeColor,
            size = Size(activeWidth.coerceAtLeast(size.height), size.height),
            cornerRadius = radius,
          )
        }
      },
  )
}
