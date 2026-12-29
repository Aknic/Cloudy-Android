package com.cloudy.player.ui.nowplaying

import com.cloudy.player.ui.catalog.*
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.runtime.derivedStateOf
import com.cloudy.player.ui.visual.BoundsRef
import com.cloudy.player.lyrics.LyricParser
import com.cloudy.player.lyrics.LyricLine
import androidx.compose.animation.Crossfade
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import com.cloudy.player.ui.visual.motionMillis
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.sp
import androidx.compose.material3.ExperimentalMaterial3Api
import com.cloudy.player.ui.visual.GlassMenu
import androidx.compose.material3.DropdownMenuItem
import com.cloudy.player.data.netease.AudioQuality
import com.cloudy.player.ui.visual.BackdropMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import com.cloudy.player.data.netease.Track
import com.cloudy.player.player.LiveSpectrum
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.cloudy.player.data.netease.AppPreferences
import com.cloudy.player.data.netease.MotionLevel
import com.cloudy.player.data.netease.NeteaseApi
import com.cloudy.player.data.netease.Playlist
import com.cloudy.player.data.netease.SongWiki
import com.cloudy.player.player.PlayMode
import com.cloudy.player.player.PlaybackUiState
import com.cloudy.player.ui.components.RecordSleeve
import com.cloudy.player.ui.components.formatDuration
import com.cloudy.player.ui.visual.CloudyBackdrop

@Composable
fun NowPlayingScreen(
  api: NeteaseApi,
  playback: PlaybackUiState,
  positionFlow: StateFlow<Long>,
  prefs: AppPreferences,
  onSelectTrack: (Int) -> Unit,
  onPlayTrack: (Track) -> Unit,
  onOpenPlaylist: (Playlist) -> Unit,
  queueOpen: Boolean,
  onQuality: (AudioQuality) -> Unit,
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
  hideCoverForFlight: Boolean = false,
  onCoverPositioned: (LayoutCoordinates) -> Unit = {},
  contentAlphaProvider: () -> Float = { 1f },
) {
  val track = playback.currentTrack ?: return
  var pane by rememberSaveable { mutableIntStateOf(0) }
  var expanded by rememberSaveable { mutableStateOf(false) }
  val page = if (expanded) 1 else pane
  var menu by remember(track.id) { mutableStateOf("") }
  var searching by rememberSaveable { mutableStateOf(false) }
  val moreButton = remember { BoundsRef() }
  val menuAnchor = remember { BoundsRef() }
  fun selectPage(index: Int) {
    if (index != 2) searching = false
    expanded = index == 1
    if (!expanded) pane = index
  }
  val catalog = LocalCatalog.current
  LaunchedEffect(catalog) { runCatching { catalog.refresh(com.cloudy.player.data.netease.SearchKind.SONG) } }
  PlayerMenu(menu, { menu = it }, menuAnchor.rect, playback, positionFlow, prefs, onCycleBackdrop, onToggleTranslation, onOpenQueue, onQuality)
  val wikiCache = remember { mutableStateMapOf<Long, SongWiki>() }
  val animated = prefs.motionLevel != MotionLevel.OFF && !prefs.powerSaver
  val accent = playback.coverPalette.getOrNull(1) ?: playback.coverPalette.firstOrNull() ?: Color.White
  val motion = if (prefs.powerSaver) MotionLevel.OFF else prefs.motionLevel
  val smoke = motion == MotionLevel.FULL && prefs.progressSmoke && playback.isPlaying
  // Read LiveSpectrum.frames.value directly inside frame/draw lambdas without triggering
  // 30-46Hz recompositions of the entire NowPlayingScreen tree!
  val bass = remember { { LiveSpectrum.frames.value?.bass ?: 0f } }
  var calm by remember { mutableStateOf(false) }
  var holding by remember { mutableStateOf(false) }
  var choosing by remember { mutableStateOf(false) }
  var interaction by remember { mutableIntStateOf(0) }
  val idle = canHidePlaybackControls(page, prefs.npCalm, playback.isPlaying,
    interacting = holding || choosing || queueOpen || menu.isNotEmpty() || catalog.choices.isNotEmpty())
  val accessibility = LocalAccessibilityManager.current
  LaunchedEffect(idle, page, track, interaction) {
    calm = false
    if (idle) {
      delay(accessibility?.calculateRecommendedTimeoutMillis(PLAYER_IDLE_MS, containsControls = true) ?: PLAYER_IDLE_MS)
      calm = true
    }
  }
  val foldTime = when (motion) {
    MotionLevel.FULL -> if (calm) 1100 else 800
    MotionLevel.LITE -> 180
    MotionLevel.OFF -> 0
  }
  val fold by animateFloatAsState(if (calm) 1f else 0f, tween(foldTime), label = "idle")
  val calmNow by rememberUpdatedState(calm)
  val fade = if (animated) motionMillis(220, prefs.motionSpeed) else 0

  val interactions = Modifier.fillMaxSize().background(Color(0xFF16171C)).pointerInput(Unit) {
    // Observe without stealing scrolling, scrubbing or a cover drag.
    awaitEachGesture {
      val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
      if (calmNow) down.consume()
      holding = true
      calm = false
      do {
        val event = awaitPointerEvent(PointerEventPass.Initial)
      } while (event.changes.any { it.pressed })
      holding = false
      interaction++
    }
  }
  CloudyBackdrop(
      palette = playback.coverPalette, mode = prefs.backdropMode, isPlaying = playback.isPlaying,
      powerSaver = prefs.powerSaver, motionLevel = prefs.motionLevel, sceneCover = prefs.sceneCover,
      recordForGlass = !calm && !prefs.powerSaver && prefs.barGlassKind != com.cloudy.player.data.netease.GlassKind.PLAIN,
      bass = bass, modifier = interactions,
  ) {
    Column(
      Modifier.fillMaxSize()
        .background(Brush.verticalGradient(
          0f to Color.Black.copy(0.32f), 0.17f to Color.Black.copy(0.13f),
          0.72f to Color.Black.copy(0.10f), 1f to Color.Black.copy(0.41f),
        ))
        .safeDrawingPadding(),
    ) {
      AnimatedVisibility(!calm,
        enter = expandVertically(tween(foldTime)) + fadeIn(tween(foldTime / 2)),
        exit = shrinkVertically(tween(foldTime)) + fadeOut(tween(foldTime / 2))) {
        Row(
          Modifier.fillMaxWidth().height(48.dp).pointerInput(Unit) {
            var drag = 0f
            detectVerticalDragGestures(onDragStart = { drag = 0f }, onDragEnd = {
              if (drag > 36.dp.toPx()) onDismiss()
            }) { _, dy -> drag += dy }
          },
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          IconButton(onClick = onDismiss) {
            Icon(Icons.Rounded.KeyboardArrowDown, "收起", tint = Color.White, modifier = Modifier.size(30.dp))
          }
          com.cloudy.player.ui.visual.CompactTabs(
            listOf("歌词", "封面", "选歌", "百科"), page,
            Modifier.weight(1f, fill = false).widthIn(max = 328.dp).fillMaxWidth(),
            place = com.cloudy.player.ui.visual.GlassPlace.BAR, onPlayer = true,
          ) {
            selectPage(it)
          }
          if (page == 2) IconButton({ searching = !searching }, Modifier.size(40.dp)) {
            Icon(if (searching) Icons.Rounded.Close else Icons.Rounded.Search,
              if (searching) "关闭选歌搜索" else "搜索播放队列", tint = Color.White, modifier = Modifier.size(21.dp))
          }
          IconButton({ menuAnchor.rect = moreButton.rect; menu = "more" },
            Modifier.onGloballyPositioned { moreButton.rect = it.boundsInWindow() }) {
            Icon(Icons.Rounded.MoreHoriz, "更多", tint = Color.White)
          }
        }
      }

      BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).pointerInput(page) {
        var dx = 0f
        detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = {
          if (kotlin.math.abs(dx) > 38.dp.toPx()) selectPage((page + if (dx < 0f) 1 else -1).coerceIn(0, 3))
        }) { _, x -> dx += x }
      }) {
        val wide = maxWidth > maxHeight * 1.15f && maxWidth > 480.dp
        val compact = maxHeight < 420.dp
        val roomForArt = maxHeight > 260.dp
        val portraitArt = if (compact) 58.dp else (maxWidth * 0.26f).coerceAtMost(144.dp)
        val cover: @Composable (Modifier) -> Unit = { bounds ->
          AlbumArt(
            track = track,
            playing = playback.isPlaying,
            animated = animated,
            bounds = bounds,
            onClick = { expanded = !expanded },
            hideForFlight = hideCoverForFlight,
            onPositioned = onCoverPositioned,
          )
        }
        val info: @Composable () -> Unit = {
          Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(track.name, Modifier.weight(1f).then(if (page == 2 && animated)
                Modifier.basicMarquee(initialDelayMillis = 1800) else Modifier),
                style = if (page == 2 && !wide) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
              if (page != 2 && !calm && !track.isLocal && playback.streamLevel != null) {
                QualityMenu(playback.streamLevel, onQuality) { choosing = it }
              }
            }
            ArtistLinks(track)
          }
        }
        val seek: @Composable () -> Unit = {
          SeekBar(playback, positionFlow, onSeekTo, smoke && !calm, accent, bass)
        }
        val controls: @Composable () -> Unit = {
          androidx.compose.animation.AnimatedVisibility(
            visible = !calm,
            enter = expandVertically(tween(foldTime / 2)) + fadeIn(tween(foldTime / 2)),
            exit = shrinkVertically(tween(foldTime / 2)) + fadeOut(tween(foldTime / 3)),
          ) {
            Column(Modifier.fillMaxWidth()) {
              PlayerActions(track) { name, anchor -> menuAnchor.rect = anchor; menu = name }
              ControlsRow(playback, prefs.npGlow && !prefs.powerSaver, prefs.glowLevel, accent,
                onTogglePlayPause, onNext, onPrevious, onCyclePlayMode, onOpenQueue)
            }
          }
        }
        val transport: @Composable () -> Unit = {
          seek()
          controls()
        }
        val body: @Composable (Int, Modifier) -> Unit = { index, bounds ->
          com.cloudy.player.ui.visual.MovingPage(index, bounds, order = { it }) { tab ->
            when (tab) {
              1 -> cover(Modifier.fillMaxSize().padding(16.dp))
              2 -> CoverWall(playback.queue, playback.currentIndex, playback.isPlaying, searching,
                { searching = false }, onSelectTrack)
              3 -> WikiPane(
                track = track,
                api = api,
                cachedWiki = wikiCache[track.id],
                onCacheWiki = { id, data -> wikiCache[id] = data },
                onPlayTrack = onPlayTrack,
                onOpenPlaylist = { pl ->
                  onOpenPlaylist(pl)
                  onDismiss()
                },
              )
              else -> LyricsView(
                lines = playback.lyrics,
                positionFlow = positionFlow,
                loading = playback.lyricsLoading,
                prefs = prefs,
                glowAccent = accent,
                onToggleTranslation = onToggleTranslation,
                onToggleRoman = onToggleRoman,
                onSeekTo = onSeekTo,
                calm = calm,
                modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                  // Do not seek when a tap wakes the controls.
                  awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (calmNow) down.consume()
                  }
                },
              )
            }
          }
        }
        val fadeLayer = Modifier.graphicsLayer { alpha = contentAlphaProvider() }
        if (wide && page == 2 && maxHeight >= 230.dp) {
          val wallHeight = maxHeight
          // Wide screens leave the whole width to the moving rows, even on a short phone.
          Column(Modifier.fillMaxSize().then(fadeLayer), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 5.dp),
              verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
              cover(Modifier.size((wallHeight * .28f).coerceIn(64.dp, 184.dp)))
              Column(Modifier.weight(1f)) {
                info()
                if (wallHeight > 285.dp) WallLyrics(playback.lyrics, positionFlow, fade)
              }
              if (compact) Column(Modifier.weight(1.15f)) {
                PlayerActions(track) { name, anchor -> menuAnchor.rect = anchor; menu = name }
                seek()
              }
            }
            Box(Modifier.weight(1f)) { body(page, Modifier.fillMaxSize()) }
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 22.dp)) {
              if (compact) ControlsRow(playback, prefs.npGlow && !prefs.powerSaver, prefs.glowLevel, accent,
                onTogglePlayPause, onNext, onPrevious, onCyclePlayMode, onOpenQueue)
              else transport()
            }
          }
        } else if (wide) {
          Row(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(0.45f).padding(horizontal = 10.dp),
              horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
              if (roomForArt && page != 1) {
                val art = Modifier.weight(1f).padding(bottom = 10.dp)
                cover(art)
              }
              Box(fadeLayer) { info() }
              Column(fadeLayer) { transport() }
            }
            Box(Modifier.weight(0.55f).fillMaxSize().then(fadeLayer)) {
              body(page, Modifier.fillMaxSize())
            }
          }
        } else {
          SharedTransitionLayout(Modifier.fillMaxSize()) {
            AnimatedContent(expanded, transitionSpec = {
              fadeIn(tween(fade)) togetherWith fadeOut(tween(fade))
            }, label = "expandArtwork") { large ->
              val shared = if (motion == MotionLevel.FULL) Modifier.sharedElement(
                rememberSharedContentState(track.id), animatedVisibilityScope = this,
                boundsTransform = { _, _ -> spring(dampingRatio = 0.88f, stiffness = 310f * prefs.motionSpeed.coerceIn(0.5f, 2f).let { it * it }) },
              ) else Modifier
              Column(Modifier.fillMaxSize().padding(bottom = 3.dp)) {
                if (large) {
                  AlbumArt(
                    track = track,
                    playing = playback.isPlaying,
                    animated = animated,
                    bounds = Modifier.weight(1f).fillMaxWidth().padding(16.dp),
                    onClick = { expanded = false },
                    shared = shared,
                    hideForFlight = hideCoverForFlight,
                    onPositioned = onCoverPositioned,
                  )
                  Column(Modifier.padding(horizontal = 26.dp).then(fadeLayer)) {
                    info()
                    transport()
                  }
                } else {
                  Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    AlbumArt(
                      track = track,
                      playing = playback.isPlaying,
                      animated = animated,
                      bounds = Modifier.size(portraitArt * (1f + fold * 0.14f)),
                      onClick = { expanded = true },
                      shared = shared,
                      hideForFlight = hideCoverForFlight,
                      onPositioned = onCoverPositioned,
                    )
                    Column(Modifier.weight(1f).then(fadeLayer)) {
                      info()
                      if (page == 2 && !compact) {
                        WallLyrics(playback.lyrics, positionFlow, fade)
                      } else if (!compact) seek()
                    }
                  }
                  if (compact) Box(Modifier.padding(horizontal = 22.dp).then(fadeLayer)) { seek() }
                  Box(Modifier.weight(1f).fillMaxWidth().then(fadeLayer)) {
                    body(pane, Modifier.fillMaxSize())
                  }
                  Column(Modifier.padding(horizontal = 22.dp).then(fadeLayer)) {
                    if (page == 2 && !compact) seek()
                    controls()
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

@Composable
private fun WallLyrics(lines: List<LyricLine>, position: StateFlow<Long>, fade: Int) {
  val clock = position.collectAsState()
  val index by remember(lines, clock) { derivedStateOf { LyricParser.activeIndex(lines, clock.value) } }
  Crossfade(index, animationSpec = tween(fade), label = "wall-lyrics") { i ->
    Column(Modifier.fillMaxWidth()) {
      Text(lines.getOrNull(i)?.text.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = Color.White)
      Text(lines.getOrNull(i + 1)?.text.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodySmall, color = Color.White.copy(.56f))
    }
  }
}

@Composable
private fun AlbumArt(
  track: Track,
  playing: Boolean,
  animated: Boolean,
  bounds: Modifier,
  onClick: () -> Unit,
  shared: Modifier = Modifier,
  hideForFlight: Boolean = false,
  onPositioned: (LayoutCoordinates) -> Unit = {},
) {
  val scale by animateFloatAsState(if (playing || !animated) 1f else 0.93f,
    animationSpec = if (animated) spring(0.78f, 260f) else tween(0), label = "cover")
  Box(bounds, contentAlignment = Alignment.Center) {
    Box(
      Modifier.aspectRatio(1f).then(shared)
        .onGloballyPositioned { onPositioned(it) }
        .scale(scale).graphicsLayer {
          alpha = if (hideForFlight) 0f else 1f
        }
        .shadow(if (playing) 16.dp else 6.dp, RoundedCornerShape(12.dp))
        .clip(RoundedCornerShape(12.dp)).background(Color.White.copy(0.12f))
        .clickable(onClick = onClick),
      contentAlignment = Alignment.Center,
    ) {
      Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(0.42f), modifier = Modifier.size(40.dp))
      Crossfade(track, animationSpec = tween(if (animated) 360 else 0), label = "album") { item ->
        AsyncImage(item.coverUrl(800), item.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
      }
    }
  }
}

@Composable
private fun QualityMenu(level: String, onQuality: (AudioQuality) -> Unit, onExpanded: (Boolean) -> Unit) {
  var open by remember { mutableStateOf(false) }
  androidx.compose.runtime.DisposableEffect(open) {
    onExpanded(open)
    onDispose { onExpanded(false) }
  }
  val label = AudioQuality.entries.find { it.level == level }?.label?.substringBefore(" ") ?: level
  Box {
    Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall,
      modifier = Modifier.clip(RoundedCornerShape(7.dp)).background(Color.White.copy(0.15f))
        .semantics { contentDescription = "切换音质" }.clickable { open = true }
        .padding(horizontal = 7.dp, vertical = 4.dp))
    GlassMenu(expanded = open, onDismissRequest = { open = false }) {
      AudioQuality.entries.forEach { quality ->
        DropdownMenuItem(
          text = { Text(quality.label + if (quality.level == level) "  ✓" else "") },
          onClick = { open = false; onQuality(quality) },
        )
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeekBar(
  playback: PlaybackUiState,
  positionFlow: StateFlow<Long>,
  onSeekTo: (Long) -> Unit,
  smoke: Boolean,
  accent: Color,
  bass: () -> Float,
) {
  val positionMs by positionFlow.collectAsState()
  var drag by remember(playback.currentTrack) { mutableStateOf<Float?>(null) }
  val duration = playback.durationMs
  val value = drag ?: (positionMs.toFloat() / duration.coerceAtLeast(1L)).coerceIn(0f, 1f)
  Column(Modifier.fillMaxWidth()) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
      val bubbleX = (maxWidth * value - 30.dp).coerceIn(0.dp, (maxWidth - 60.dp).coerceAtLeast(0.dp))
      Slider(
        value, { drag = it }, enabled = duration > 0 && !playback.isBuffering,
        onValueChangeFinished = {
          drag?.let { onSeekTo((it * duration).toLong()) }
          drag = null
        },
        modifier = Modifier.height(32.dp),
        thumb = { Box(Modifier.size(10.dp)) },
        track = {
          Canvas(Modifier.fillMaxWidth().height(3.dp)) {
            drawRoundRect(Color.White.copy(0.26f), cornerRadius = CornerRadius(size.height))
            val head = Offset(size.width * value, size.height / 2)
            val comet = smoke && drag == null
            if (comet) {
              drawRoundRect(Brush.horizontalGradient(listOf(Color.White.copy(0.3f), Color.White), endX = head.x.coerceAtLeast(1f)),
                size = Size(head.x, size.height), cornerRadius = CornerRadius(size.height))
              drawComet(head, positionMs, bass(), accent)
            } else drawRoundRect(Color.White, size = Size(head.x, size.height), cornerRadius = CornerRadius(size.height))
            drawCircle(Color.White, (if (drag == null) 4.dp else 6.dp).toPx(), Offset(size.width * value, size.height / 2))
          }
        },
      )
      if (drag != null) {
        Box(Modifier.offset(x = bubbleX, y = (-20).dp).width(60.dp)
          .background(Color(0xEB18181C), CircleShape).padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
          Text(formatDuration((value * duration).toLong()), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
      }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
      for (ms in listOf(drag?.let { (it * duration).toLong() } ?: positionMs, duration)) {
        Text(formatDuration(ms), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(0.72f))
      }
    }
  }
}

@Composable
private fun ControlsRow(
  playback: PlaybackUiState,
  glowEnabled: Boolean,
  glowLevel: Float,
  glowColor: Color,
  onTogglePlayPause: () -> Unit,
  onNext: () -> Unit,
  onPrevious: () -> Unit,
  onCyclePlayMode: () -> Unit,
  onOpenQueue: () -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    IconButton(onClick = onCyclePlayMode, modifier = Modifier.size(48.dp)) {
      Icon(
        imageVector = when (playback.playMode) {
          PlayMode.ORDER -> Icons.AutoMirrored.Rounded.PlaylistPlay
          PlayMode.REPEAT_ONE -> Icons.Rounded.RepeatOne
          PlayMode.SHUFFLE -> Icons.Rounded.Shuffle
          else -> Icons.Rounded.Repeat
        },
        contentDescription = playback.playMode.label,
        tint = Color.White.copy(alpha = 0.85f),
      )
    }

    IconButton(onClick = onPrevious, modifier = Modifier.size(48.dp)) {
      Icon(
        imageVector = Icons.Rounded.SkipPrevious,
        contentDescription = "上一首",
        tint = Color.White,
        modifier = Modifier.size(36.dp),
      )
    }

    Box(
      contentAlignment = Alignment.Center,
      modifier = Modifier
        .size(58.dp)
        .then(
          if (glowEnabled && glowLevel > 0.02f) {
            Modifier.drawBehind {
              drawCircle(
                brush = Brush.radialGradient(
                  colors = listOf(
                    glowColor.copy(alpha = (0.48f * glowLevel).coerceIn(0f, 0.65f)),
                    Color.Transparent,
                  ),
                  radius = size.maxDimension * 0.56f,
                ),
                radius = size.maxDimension * 0.56f,
              )
            }
          } else {
            Modifier
          },
        ),
    ) {
      Surface(
        shape = CircleShape,
        color = Color.White,
        modifier = Modifier
          .size(50.dp)
          .clickable(onClick = onTogglePlayPause),
      ) {
        Box(contentAlignment = Alignment.Center) {
          if (playback.isBuffering) {
            CircularProgressIndicator(
              color = Color(0xFF15181E),
              strokeWidth = 2.5.dp,
              modifier = Modifier.size(28.dp),
            )
          } else {
            Icon(
              imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
              contentDescription = if (playback.isPlaying) "暂停" else "播放",
              tint = Color(0xFF15181E),
              modifier = Modifier.size(36.dp),
            )
          }
        }
      }
    }

    IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
      Icon(
        imageVector = Icons.Rounded.SkipNext,
        contentDescription = "下一首",
        tint = Color.White,
        modifier = Modifier.size(36.dp),
      )
    }

    IconButton(onClick = onOpenQueue, modifier = Modifier.size(48.dp)) {
      Icon(
        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
        contentDescription = "播放列表",
        tint = Color.White.copy(alpha = 0.85f),
      )
    }
  }
}
