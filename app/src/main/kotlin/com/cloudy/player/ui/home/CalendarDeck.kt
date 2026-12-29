package com.cloudy.player.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import ui.feice.mochi.effect.elastic.mochiPressDeform
import ui.feice.mochi.effect.glow.mochiPressGlow
import ui.feice.mochi.effect.glow.rememberMochiGlowState
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import coil.imageLoader
import coil.request.ImageRequest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.cloudy.player.data.netease.*
import com.cloudy.player.ui.components.RecordSleeve
import com.cloudy.player.ui.components.SLEEVE_RATIO
import com.cloudy.player.ui.visual.BoundsRef
import com.cloudy.player.ui.visual.GlassMenu
import com.cloudy.player.ui.visual.GlassSurface
import com.cloudy.player.ui.visual.LocalAdaptiveMetrics
import com.cloudy.player.ui.visual.LocalGlassStyle
import com.cloudy.player.ui.visual.motionMillis
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos

// The projected height decreases linearly as the sheet rotates around its binding.
fun deckLiftDegrees(progress: Float): Float =
  (acos(1.0 - progress.coerceIn(0f, 1f)) * 180.0 / PI).toFloat()

internal const val DECK_ASPECT_RATIO = 3f / 2f

internal fun deckMinHeight(pageCount: Int, fontScale: Float): Dp =
  maxOf((156 * fontScale.coerceAtLeast(1f)).dp, (20 * (pageCount + 1) + 12).dp)

internal fun deckHeight(
  pageCount: Int,
  fontScale: Float,
  sheetWidth: Dp = 305.dp,
  aspectRatio: Float = DECK_ASPECT_RATIO,
): Dp {
  val ratioHeight = if (sheetWidth > 0.dp) sheetWidth / aspectRatio.coerceAtLeast(1.1f) else 0.dp
  return maxOf(ratioHeight, deckMinHeight(pageCount, fontScale))
}

internal fun deckScale(width: Int, height: Int, pages: Int, fontScale: Float, landscapeRail: Boolean = false): Float {
  if (landscapeRail) return 1f
  if (minOf(width, height) < 600) return 1f
  // Keep a generous 3:2 hero presence on tablets while leaving room below for recommendations.
  val target = height * if (width > height) .34f else .28f
  val base = deckHeight(pages, fontScale).value + if (pages > 1) 8f else 0f
  return minOf(target / base, width / 360f, 1.8f).coerceAtLeast(1f)
}

@Composable
internal fun CalendarFrame(pages: Int, content: @Composable () -> Unit) {
  val window = androidx.compose.ui.platform.LocalConfiguration.current
  val adaptive = LocalAdaptiveMetrics.current
  val density = LocalDensity.current
  val factor = deckScale(window.screenWidthDp, window.screenHeightDp, pages, density.fontScale, adaptive.isLandscapeRail)
  val scaled = remember(density, factor) {
    if (factor == 1f) density else androidx.compose.ui.unit.Density(density.density * factor, density.fontScale)
  }
  CompositionLocalProvider(LocalDensity provides scaled, content = content)
}

internal fun deckFan(lift: Float): Float = (4f * lift * (1f - lift)).coerceIn(0f, 1f)

/** Next (upward swipe) or previous (downward swipe) page in the visible desk calendar, wrapping smoothly. */
internal fun deckSwipeTarget(pages: List<DeckPageId>, front: DeckPageId, down: Boolean): DeckPageId? {
  if (pages.size < 2) return null
  val index = pages.indexOf(front)
  if (index < 0) return null
  val step = if (down) -1 else 1
  return pages[(index + step + pages.size) % pages.size]
}

internal data class DeckTurn(val page: DeckPageId, val backwards: Boolean, val millis: Int)

// A departing graphics layer can still draw before Compose installs its successor.
// Keep its final angle intact, even when several turns are chained in one frame.
internal class DeckLift(val backwards: Boolean = false) {
  var fraction by mutableFloatStateOf(0f)
  val progress get() = if (backwards) 1f - fraction else fraction
}

// Bookmarks follow the visible rail without wrapping. Only a manual swipe loops.
internal fun deckTurns(
  pages: List<DeckPageId>, from: DeckPageId, to: DeckPageId, motion: MotionLevel, speed: Float,
): List<DeckTurn> {
  val start = pages.indexOf(from)
  val end = pages.indexOf(to)
  if (start < 0 || end < 0 || start == end || motion == MotionLevel.OFF) return emptyList()
  val count = abs(end - start)
  val direction = if (end > start) 1 else -1
  val base = when (count) {
    1 -> 310
    2 -> 220
    3 -> 175
    else -> 145
  }
  return (1..count).map { step ->
    // Ease into the run, then give the landing sheet time to settle.
    val ms = base + when {
      count == 1 -> 0
      step == count -> 50
      step == 1 -> 20
      else -> 0
    }
    DeckTurn(pages[start + direction * step], direction < 0,
      motionMillis(if (motion == MotionLevel.LITE) ms * 2 / 3 else ms, speed))
  }
}

internal fun deckList(page: DeckPageId, tracks: List<Track>) = Playlist(
  id = 0L, name = page.label, coverUrl = tracks.firstOrNull()?.album?.picUrl.orEmpty(),
  description = when (page) {
    DeckPageId.DAILY -> "根据你的听歌口味生成，每天早上 6 点更新。"
    DeckPageId.STYLE -> "来自你在网易云音乐选择的音乐风格，每天更新。"
    DeckPageId.FM -> "根据偏好连续推荐，支持熟悉和探索模式。"
    DeckPageId.WEEK -> "本机所有平台的实际听歌记录。"
    else -> page.desc
  },
  tracks = tracks, trackCount = tracks.size, deckPage = page,
)

private val radars = listOf(
  3136952023L to "私人雷达", 5320167908L to "时光雷达", 5362359247L to "宝藏雷达",
  5300458264L to "新歌雷达", 5327906368L to "乐迷雷达", 5341776086L to "神秘雷达",
).map { (id, name) -> Playlist(id, name, "") }

private val shape = MochiRoundedRectangle(18.dp)

@Composable
fun CalendarDeck(
  api: NeteaseApi,
  feed: HomeFeed,
  playingSource: String?,
  pages: List<DeckPageId>,
  motionLevel: MotionLevel,
  profile: UserProfile?,
  weekDays: List<Long>,
  onPlayDeck: (Playlist) -> Unit,
  onOpenPlaylist: (Playlist) -> Unit,
  onOpenLogin: () -> Unit,
  onQqLogin: () -> Unit,
  onRefreshFm: (String) -> Unit,
  onOpenHomeCustomize: (Rect?) -> Unit,
  modifier: Modifier = Modifier,
) {
  if (pages.isEmpty()) return
  val scope = key(pages, motionLevel) { rememberCoroutineScope() }
  val speed = LocalGlassStyle.current.prefs.motionSpeed
  val density = LocalDensity.current
  val window = androidx.compose.ui.platform.LocalConfiguration.current
  val animated = motionLevel != MotionLevel.OFF
  var selected by rememberSaveable { mutableStateOf(pages.first()) }
  val front = selected.takeIf { it in pages } ?: pages.first()
  var target by remember(pages, motionLevel) { mutableStateOf<DeckPageId?>(null) }
  var destination by remember(pages, motionLevel) { mutableStateOf<DeckPageId?>(null) }
  var lift by remember(pages, motionLevel) { mutableStateOf(DeckLift()) }
  suspend fun moveTo(end: Float, ms: Int) {
    val current = lift
    animate(current.fraction, end, animationSpec = tween(ms, easing = FastOutSlowInEasing)) { value, _ -> current.fraction = value }
  }
  val settling = destination != null
  var radarIndex by rememberSaveable { mutableIntStateOf(0) }
  val radar = radars[radarIndex]

  // Let the selected radar and its artwork finish loading across page changes.
  // Do not fetch other radars, or issue another personal FM request.
  val loadPage = destination ?: front
  val warmRadar = DeckPageId.RADAR in pages && !feed.loading && animated
  val needsRadar = (warmRadar || loadPage == DeckPageId.RADAR) && radar.id !in feed.radars
  LaunchedEffect(needsRadar, radar.id, profile?.userId) {
    if (profile == null || !needsRadar) return@LaunchedEffect
    val playlist = runCatching { api.getPlaylistDetail(radar.id) }.getOrNull() ?: return@LaunchedEffect
    ensureActive()
    feed.radars[radar.id] = playlist
  }

  // Decode only the covers that are visible in the stack.
  val context = LocalContext.current
  val covers = buildList {
    fun sleeve(tracks: List<Track>) {
      tracks.take(3).forEachIndexed { i, track ->
        val size = if (i == 0) 480 else 240
        val url = track.coverUrl(size)
        if (url.isNotBlank()) add(url to size)
      }
    }
    if (DeckPageId.QQ_DAILY in pages) sleeve(feed.qqDaily)
    if (DeckPageId.FM in pages) sleeve(feed.fmTracks)
    if (DeckPageId.STYLE in pages) sleeve(feed.styles.playlist.tracks)
    if (DeckPageId.RADAR in pages) sleeve(feed.radars[radar.id]?.tracks.orEmpty())
  }
  LaunchedEffect(covers, animated) {
    if (animated) covers.distinct().forEach { (url, size) ->
      context.imageLoader.enqueue(ImageRequest.Builder(context).data(url).size(size).build())
    }
  }

  fun settle(page: DeckPageId, fromDrag: Boolean = false) {
    if (!animated) {
      selected = page
      target = null
      lift = DeckLift()
      return
    }
    if (destination != null) {
      // Finish the current physical turn, then route from its landing page.
      destination = page
      return
    }
    if (!fromDrag && (page == front || target != null)) return
    destination = page
    scope.launch {
      var current = front
      try {
        if (fromDrag) {
          val ms = if (motionLevel == MotionLevel.LITE) 150 else 235
          moveTo(if (page == front) 0f else 1f, motionMillis(ms, speed))
          current = page
          selected = current
        }
        while (current != destination) {
          val goal = destination ?: break
          val turns = deckTurns(pages, current, goal, motionLevel, speed)
          if (turns.isEmpty()) break
          for (turn in turns) {
            target = turn.page
            lift = DeckLift(turn.backwards)
            moveTo(1f, turn.millis)
            current = turn.page
            selected = current
            if (destination != goal) break
          }
        }
      } finally {
        lift = DeckLift()
        target = null
        destination = null
      }
    }
  }

  val sheet: @Composable (DeckPageId, Boolean) -> Unit = { page, active ->
    val list = when (page) {
      DeckPageId.QQ_DAILY -> deckList(page, feed.qqDaily).copy(platform = com.cloudy.player.data.netease.MusicPlatform.QQ,sourceId = "daily")
      DeckPageId.DAILY -> deckList(page, feed.dailySongs)
      DeckPageId.STYLE -> feed.styles.playlist
      DeckPageId.FM -> deckList(page, feed.fmTracks)
      DeckPageId.WEEK -> deckList(page, emptyList())
      DeckPageId.RADAR -> feed.radars[radar.id] ?: radar
      DeckPageId.DISCOVERY -> feed.personalized.firstOrNull()
      DeckPageId.CHARTS -> feed.toplists.firstOrNull()
    }
    val login = when (page) {
      DeckPageId.QQ_DAILY -> !feed.qqSigned
      DeckPageId.WEEK, DeckPageId.CHARTS, DeckPageId.DISCOVERY -> false
      else -> profile == null
    }
    val playing = if (page == DeckPageId.FM) playingSource?.startsWith("fm:") == true else playingSource != null && playingSource == list?.sourceKey
    val open = {
      if (active) {
        when {
          login && page == DeckPageId.QQ_DAILY -> onQqLogin()
          login -> onOpenLogin()
          page == DeckPageId.FM && !playing -> onRefreshFm(feed.fmMode)
          list != null -> onOpenPlaylist(list)
        }
      }
    }
    Sheet(page, list, weekDays, login, playing, motionLevel, open,
      onAction = {
        if (active && !login && !playing && list != null && list.tracks.isNotEmpty()) onPlayDeck(list)
        else open()
      },
      onStyle = { if (active) feed.styles.open = true },
      onRadar = { radarIndex = it }, fmMode = feed.fmMode, onRefreshFm = onRefreshFm)
  }

  val adaptive = LocalAdaptiveMetrics.current
  val isRail = adaptive.isLandscapeRail
  BoxWithConstraints(
    modifier.fillMaxWidth().padding(horizontal = if (isRail) 16.dp else 12.dp),
    contentAlignment = Alignment.TopCenter,
  ) {
    val railWidth = if (isRail) 44.dp else 44.dp
    val railOverlap = if (isRail) 31.dp else 33.dp
    val frameScale = deckScale(window.screenWidthDp, window.screenHeightDp, pages.size, density.fontScale, isRail)
    val viewportHeight = window.screenHeightDp / frameScale
    val aspect = if (isRail) adaptive.deckAspectRatio else DECK_ASPECT_RATIO
    // In landscape rail mode, align flush left-to-right with the content cards below
    // and adopt an elongated panoramic banner proportion inspired by Cloudy desktop.
    val deckWidth = if (isRail) {
      maxWidth
    } else {
      val maxSheetHeight = (viewportHeight * if (window.screenWidthDp > window.screenHeightDp) 0.56f else 0.44f).dp
      minOf(maxWidth, maxSheetHeight * aspect + railOverlap)
    }
    val sheetWidth = (deckWidth - railOverlap).coerceAtLeast(180.dp)
    val rawHeight = deckHeight(pages.size, density.fontScale, sheetWidth, aspect)
    val height = if (isRail) {
      val minStrip = maxOf(deckMinHeight(pages.size, density.fontScale), 196.dp)
      val maxStrip = (viewportHeight * adaptive.deckMaxHeightFraction).coerceIn(210f, 246f).dp
      rawHeight.coerceIn(minStrip, maxOf(minStrip, maxStrip))
    } else {
      rawHeight
    }
    val drag = if (pages.size < 2) Modifier else Modifier.pointerInput(front, pages, height, motionLevel, speed) {
      awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        if (destination != null) return@awaitEachGesture
        var travel = Offset.Zero
        var captured = false
        var dragDown = false
        var dragTarget: DeckPageId? = null
        var progress = 0f
        try {
          while (true) {
            val change = awaitPointerEvent().changes.firstOrNull() ?: break
            if (!change.pressed) {
              if (captured) {
                val dest = if (progress >= 0.36f) dragTarget ?: front else front
                settle(dest, fromDrag = true)
              }
              break
            }
            travel += change.positionChange()
            if (!captured && travel.getDistance() > viewConfiguration.touchSlop) {
              if (abs(travel.y) <= abs(travel.x)) break
              val down = travel.y > 0f
              val candidate = deckSwipeTarget(pages, front, down) ?: break
              if (destination != null) break
              captured = true
              dragDown = down
              dragTarget = candidate
              lift = DeckLift(down)
              target = candidate
            }
            if (captured) {
              change.consume()
              val signed = if (dragDown) travel.y else -travel.y
              progress = (signed / (height.toPx() * 0.72f)).coerceIn(0f, 1f)
              if (animated) lift.fraction = progress
            }
          }
        } finally {
          if (captured && destination == null) {
            lift = DeckLift()
            target = null
          }
        }
      }
    }

    Box(Modifier.width(deckWidth).height(height + if (pages.size > 1) 8.dp else 0.dp)) {
      val bookmarkShape = MochiRoundedRectangle(6.dp)
      val inactiveTabWidth = railWidth - 4.dp
      val tabStartInset = (railWidth - railOverlap).coerceAtLeast(10.dp)
      Column(Modifier.align(Alignment.TopEnd).width(railWidth).height(height).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp), horizontalAlignment = Alignment.End) {
        pages.forEach { page ->
          val active = page == (target ?: front)
          val color by animateColorAsState(if (active) lerp(deckPageTint(page, MaterialTheme.colorScheme.primary), Color.Black, 0.15f)
            else MaterialTheme.colorScheme.onSurface.copy(0.09f), tween(if (animated) motionMillis(95, speed) else 0), label = "bookmark")
          val bookmarkGlow = rememberMochiGlowState()
          Box(Modifier.weight(1f).width(if (active) railWidth else inactiveTabWidth)
            .mochiPressDeform()
            .clip(bookmarkShape).background(color)
            .mochiPressGlow(bookmarkGlow, bookmarkShape)
            .clickable(role = Role.Tab, interactionSource = remember { MutableInteractionSource() }, indication = null) { settle(page) }
            .semantics { contentDescription = "翻到${page.label}" }.padding(start = tabStartInset, end = 2.dp),
            contentAlignment = Alignment.Center) {
            Text(page.shortLabel, color = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
              fontSize = if (isRail) 10.5.sp else 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
          }
        }
        val editBookmarkRef = remember { BoundsRef() }
        val editGlow = rememberMochiGlowState()
        Box(Modifier.weight(1f).width(inactiveTabWidth)
          .onGloballyPositioned { editBookmarkRef.rect = it.boundsInWindow() }
          .mochiPressDeform()
          .clip(bookmarkShape)
          .background(MaterialTheme.colorScheme.onSurface.copy(0.09f))
          .mochiPressGlow(editGlow, bookmarkShape)
          .clickable(role = Role.Button, interactionSource = remember { MutableInteractionSource() }, indication = null) {
            onOpenHomeCustomize(editBookmarkRef.rect)
          }
          .padding(start = tabStartInset, end = 2.dp), contentAlignment = Alignment.Center) {
          Icon(Icons.Rounded.Settings, "编辑台历", Modifier.size(14.dp))
        }
      }
      Box(Modifier.fillMaxWidth().padding(end = railOverlap).height(height).testTag("calendar_deck_sheet").then(drag)) {
        // A reverse turn lowers the preceding sheet over the current one.
        val frame = lift
        val under = if (frame.backwards) front else target
        val top = if (frame.backwards) target ?: front else front
        if (pages.size > 1) {
          // Only thin paper edges at rest. The next sheet fans out during the lift.
          for (i in 3 downTo 1) {
            Box(Modifier.matchParentSize().offset(y = (2.5f * i).dp)
              .shadow(1.dp, shape).background(lerp(MaterialTheme.colorScheme.surface,
                MaterialTheme.colorScheme.primary, 0.09f * (4 - i)), shape))
          }
        }
        // Move the actual composition between the two depths. Recreating the
        // incoming sleeve at landing resets Coil's painter and flashes its fallback.
        listOfNotNull(under, top).distinct().forEach { page ->
          key(page) {
            val above = page == top
            Box(Modifier.fillMaxSize().graphicsLayer {
              val p = frame.progress
              transformOrigin = TransformOrigin(0.5f, 10.dp.toPx() / size.height)
              cameraDistance = 14f * density.density
              rotationX = if (above && motionLevel == MotionLevel.FULL) deckLiftDegrees(p) else 0f
              translationY = when {
                !above -> (2.5f * (1f - p) + 5f * deckFan(p)).dp.toPx()
                motionLevel == MotionLevel.FULL -> 0f
                else -> -p * 28.dp.toPx()
              }
              alpha = when {
                !above -> 1f
                motionLevel == MotionLevel.FULL -> ((1f - p) * 7f).coerceIn(0f, 1f)
                else -> 1f - p
              }
            }.then(if (above) Modifier else Modifier.clearAndSetSemantics { })) {
              sheet(page, above && !settling)
              if (!above) Box(Modifier.matchParentSize().graphicsLayer { alpha = 1f - frame.progress }
                .background(Color.Black.copy(0.28f), shape))
            }
          }
        }
      }
    }
  }
}

@Composable
private fun Sheet(
  page: DeckPageId, list: Playlist?, days: List<Long>, login: Boolean, playing: Boolean,
  motion: MotionLevel, open: () -> Unit, onAction: () -> Unit,
  onStyle: () -> Unit, onRadar: (Int) -> Unit, fmMode: String, onRefreshFm: (String) -> Unit,
) {
  val tint = deckPageTint(page, MaterialTheme.colorScheme.primary)
  val tracks = list?.tracks.orEmpty()
  val first = tracks.firstOrNull { it.album.picUrl.isNotBlank() } ?: list?.takeIf { it.coverUrl.isNotBlank() }?.let {
    Track(name = it.name, album = Album(picUrl = it.coverUrl))
  }
  val today = LocalDate.now()
  val date = remember(today) { today.format(DateTimeFormatter.ofPattern("M月d日 E", Locale.CHINA)) }
  val fullDate = remember(today) { today.format(DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA)) }
  val stamp = remember(today) { today.dayOfMonth.toString().padStart(2, '0') }
  val stampPaint = if (page == DeckPageId.DAILY || page == DeckPageId.QQ_DAILY) remember {
    android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
      typeface = android.graphics.Typeface.DEFAULT_BOLD
      color = 0x16FFFFFF
    }
  } else null
  val title = when (page) {
    DeckPageId.RADAR -> radars.firstOrNull { it.id == list?.id }?.name
    DeckPageId.STYLE -> list?.name?.takeUnless { login || it.isBlank() }
    else -> null
  } ?: page.label
  val count = tracks.size.takeIf { it > 0 } ?: list?.trackCount ?: 0
  val artistSummary = remember(tracks) {
    tracks.asSequence()
      .mapNotNull { it.artists.firstOrNull()?.name?.trim()?.takeIf(String::isNotEmpty) }
      .distinct()
      .take(3)
      .joinToString("、")
  }
  val caption = when {
    login -> "登录后查看"
    page == DeckPageId.WEEK -> "本周 ${days.sum() / 60000} 分钟"
    page == DeckPageId.FM -> "为你连续推荐"
    page == DeckPageId.CHARTS || page == DeckPageId.DISCOVERY -> list?.name ?: "加载中…"
    count > 0 -> "$count 首歌曲"
    else -> "每日更新"
  }
  val wideCaption = when {
    login || page == DeckPageId.WEEK || page == DeckPageId.FM ||
      page == DeckPageId.CHARTS || page == DeckPageId.DISCOVERY -> caption
    artistSummary.isNotEmpty() && count > 0 -> "$artistSummary 等 $count 首"
    else -> caption
  }
  val heading = if (page == DeckPageId.STYLE && title != page.label) page.label else date
  val wideHeading = when {
    page == DeckPageId.STYLE && title != page.label -> page.label
    page == DeckPageId.DAILY -> "$fullDate · 每天 6:00 更新"
    else -> fullDate
  }
  GlassSurface(Modifier.fillMaxSize().shadow(4.dp, shape).clip(shape).clickable(onClick = open),
    corner = 18.dp, elevation = 0.dp, darkGlass = true) {
    Canvas(Modifier.fillMaxSize()) {
      drawRect(Brush.horizontalGradient(listOf(lerp(Color(0xFF1A2032), tint, 0.28f).copy(0.88f),
        lerp(Color(0xFF354060), tint, 0.43f).copy(0.84f))))
      val panoramicCanvas = size.width >= size.height * 2.2f
      stampPaint?.let { paint ->
        paint.textSize = size.height * if (panoramicCanvas) .96f else .88f
        drawContext.canvas.nativeCanvas.drawText(
          stamp,
          size.width * if (panoramicCanvas) .39f else .19f,
          size.height * if (panoramicCanvas) 1.18f else 1.24f,
          paint,
        )
      }
      val center = Offset(size.width * 0.80f, size.height * 0.54f)
      for (i in 3..12) drawCircle(Color.White.copy(0.045f), size.height * i / 10, center,
        style = Stroke(0.5.dp.toPx()))
      val inset = 18.dp.toPx()
      val count = ((size.width - inset * 2) / 11.dp.toPx()).toInt().coerceAtLeast(1)
      for (i in 0..count) {
        val point = Offset(inset + (size.width - 2 * inset) * i / count, 10.dp.toPx())
        drawCircle(Color.White.copy(0.20f), 2.dp.toPx(), point + Offset(0f, 0.6.dp.toPx()))
        drawCircle(Color(0xFF101524).copy(0.82f), 2.dp.toPx(), point)
      }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
      val panoramic = maxWidth >= 460.dp
      val hStart = if (panoramic) 28.dp else 16.dp
      val hEnd = if (panoramic) 22.dp else 6.dp
      val vTop = if (panoramic) 24.dp else 20.dp
      val vBottom = if (panoramic) 14.dp else 10.dp
      val innerW = (maxWidth - hStart - hEnd).coerceAtLeast(120.dp)
      val innerH = (maxHeight - vTop - vBottom).coerceAtLeast(100.dp)
      val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
      val compact = innerW < 260.dp || scale > 1.15f
      val week = page == DeckPageId.WEEK
      val style = page == DeckPageId.STYLE && !login
      val fm = page == DeckPageId.FM && !login
      val radar = page == DeckPageId.RADAR && !login
      val minText = minOf(innerW * .50f, 104.dp * scale)
      val side = if (panoramic) {
        minOf(innerH * .86f, 168.dp, (innerW - 220.dp).coerceAtLeast(100.dp) / SLEEVE_RATIO)
      } else {
        minOf(innerH * .95f, (innerW - minText) / SLEEVE_RATIO, innerW * .51f)
      }
      val artWidth = side * SLEEVE_RATIO
      val textWidth = innerW - artWidth - if (panoramic) 20.dp else 6.dp
      val titleSize = when {
        page == DeckPageId.QQ_DAILY -> (textWidth.value / scale / 5.9f).coerceIn(15f, 28f).sp
        compact -> 18.sp
        panoramic -> 30.sp
        innerW >= 360.dp -> 24.sp
        else -> 21.sp
      }
      val textHeight = minOf(innerH, maxOf(side, 118.dp * scale))
      val action = when {
        login -> "登录"
        week -> "查看周报"
        playing -> "正在播放"
        fm -> "收听"
        tracks.isEmpty() -> if (page == DeckPageId.QQ_DAILY) "获取日推" else "查看"
        else -> "播放"
      }
      val symbol = when {
        login -> Icons.Rounded.Person
        week -> Icons.Rounded.BarChart
        playing -> Icons.Rounded.GraphicEq
        tracks.isEmpty() && !fm && !style -> Icons.Rounded.ChevronRight
        else -> Icons.Rounded.PlayArrow
      }
      Row(
        Modifier.fillMaxSize().padding(start = hStart, end = hEnd, top = vTop, bottom = vBottom),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(Modifier.weight(1f).height(textHeight).padding(end = if (panoramic) 20.dp else 6.dp),
          verticalArrangement = Arrangement.SpaceBetween) {
          Text(if (panoramic) wideHeading else heading, color = Color.White.copy(.74f),
            fontSize = if (panoramic) 12.sp else if (compact) 10.sp else 11.sp,
            lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
          Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold,
              fontSize = titleSize,
              lineHeight = if (panoramic) 34.sp else if (compact) 21.sp else 26.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (panoramic) wideCaption else caption, Modifier.padding(top = if (panoramic) 5.dp else 3.dp), color = Color.White.copy(.80f),
              fontSize = if (panoramic) 13.sp else 12.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
          }
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (panoramic) 8.dp else 5.dp)) {
            val iconOnly = !panoramic && (style || fm || radar || compact || (action.length > 2 && textWidth < 100.dp * scale))
            val playButton = !week && !login && (playing || style || fm || tracks.isNotEmpty())
            val ink = if (playButton) Color(0xFF1C1C20) else Color.White
            val actionGlow = rememberMochiGlowState()
            Row(Modifier.mochiPressDeform()
              .shadow(if (playButton) 3.dp else 0.dp, MochiCapsule)
              .clip(MochiCapsule).background(if (playButton) Color.White else Color.White.copy(.15f))
              .mochiPressGlow(actionGlow, MochiCapsule)
              .clickable(role = Role.Button, interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onAction)
              .height(if (panoramic) 38.dp else 36.dp)
              .then(if (iconOnly) Modifier.width(36.dp) else Modifier.padding(start = if (panoramic) 12.dp else 8.dp, end = if (panoramic) 18.dp else 12.dp)),
              verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
              Icon(symbol, if (iconOnly) action else null, Modifier.size(21.dp), ink)
              if (!iconOnly) Text(action, Modifier.padding(start = 4.dp), color = ink,
                fontSize = if (panoramic) 13.sp else 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            if (radar) {
              var menu by remember { mutableStateOf(false) }
              val radarGlow = rememberMochiGlowState()
              Box {
                Box(
                  Modifier.mochiPressDeform()
                    .clip(MochiCapsule)
                    .background(Color.White.copy(0.16f))
                    .mochiPressGlow(radarGlow, MochiCapsule)
                    .clickable(role = Role.Button, interactionSource = remember { MutableInteractionSource() }, indication = null) { menu = true }
                    .padding(6.dp),
                  contentAlignment = Alignment.Center,
                ) {
                  Icon(Icons.Rounded.ExpandMore, "切换雷达", Modifier.size(18.dp), Color.White)
                }
                GlassMenu(menu, { menu = false }) {
                  radars.forEachIndexed { index, item ->
                    DropdownMenuItem(text = { Text(item.name) }, onClick = { menu = false; onRadar(index) })
                  }
                }
              }
            }
            if (style || fm) {
              val modes = mapOf("DEFAULT" to "推荐","FAMILIAR" to "熟悉","EXPLORE" to "探索")
              var menu by remember { mutableStateOf(false) }
              val modeGlow = rememberMochiGlowState()
              Box {
                val label = if (style) "风格" else modes[fmMode] ?: "推荐"
                val toggle = Modifier.mochiPressDeform()
                  .clip(MochiCapsule)
                  .background(Color.White.copy(.15f))
                  .mochiPressGlow(modeGlow, MochiCapsule)
                  .clickable(role = Role.Button, interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    if (style) onStyle() else menu = true
                  }
                if (textWidth < 44.dp + 49.dp * scale) {
                  Icon(Icons.Rounded.Tune, if (style) label else "调频 · $label", toggle.size(36.dp).padding(8.dp), Color.White)
                } else Text("$label ▾", toggle.padding(horizontal = 8.dp, vertical = 8.dp),
                  color = Color.White, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1)
                if (fm) GlassMenu(menu,{ menu = false }) {
                  modes.forEach { (id,label) -> DropdownMenuItem({ Text(label) },{ menu = false; onRefreshFm(id) }) }
                }
              }
            }
          }
        }
        if (page == DeckPageId.WEEK) {
          val peak = days.maxOrNull()?.coerceAtLeast(1L) ?: 1L
          val barMax = (innerH * 0.56f).coerceIn(54.dp, 96.dp)
          Row(Modifier.width(if (panoramic) minOf(innerW * 0.44f, 320.dp) else innerW * 0.50f), horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.Bottom) {
            days.forEachIndexed { index, ms ->
              Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.width(11.dp).height(4.dp + barMax * (ms.toFloat() / peak))
                  .background(Color.White.copy(if (ms > 0) 0.92f else 0.24f), CircleShape))
                Text("日一二三四五六"[index].toString(), color = Color.White.copy(0.84f), fontSize = 11.sp)
              }
            }
          }
        } else if (first != null) {
          RecordSleeve(first, playing && motion == MotionLevel.FULL, Modifier.size(artWidth, side),
            stack = tracks.asSequence().filter { it !== first && it.album.picUrl.isNotBlank() }.take(2).toList().asReversed(), motion = motion)
        } else {
          Box(Modifier.size(artWidth, side), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Album, null, Modifier.size(side), Color.White.copy(0.24f))
          }
        }
      }
    }
  }
}

private fun deckPageTint(page: DeckPageId, primary: Color): Color = when (page) {
  DeckPageId.QQ_DAILY -> Color(0xFF117E65)
  DeckPageId.DAILY -> primary
  DeckPageId.STYLE -> Color(0xFFB66944)
  DeckPageId.RADAR -> Color(0xFF23836E)
  DeckPageId.WEEK -> Color(0xFF416BBA)
  DeckPageId.DISCOVERY -> Color(0xFF2E9191)
  DeckPageId.FM -> Color(0xFF7C5CD6)
  DeckPageId.CHARTS -> Color(0xFFD49A3A)
}
