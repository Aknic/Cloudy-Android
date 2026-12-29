package com.cloudy.player.ui.nowplaying

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import com.cloudy.player.data.netease.MotionLevel
import com.cloudy.player.ui.visual.LocalGlassStyle
import com.cloudy.player.ui.visual.fadePage
import com.cloudy.player.ui.visual.motionMillis
import kotlinx.coroutines.isActive
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cloudy.player.data.netease.Track
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.*

internal fun wallMatches(queue: List<Track>, query: String): List<Int> {
  val q = query.trim()
  if (q.isEmpty()) return emptyList()
  return queue.indices.filter { i ->
    val song = queue[i]
    song.name.contains(q, true) || song.artistNames().contains(q, true) || song.album.name.contains(q, true)
  }
}

// Pixel coordinates, with a half-gap at each edge. Only visible cells are composed.
internal class WallLayout(val count: Int, val width: Float, val height: Float, val pitch: Float) {
  val columns = max((width / pitch).toInt(), ceil(sqrt(count * 2.5)).toInt())
    .coerceIn(1, count.coerceAtLeast(1))
  val rows = (count + columns - 1) / columns
  private fun bound(value: Float, space: Float) =
    if (space >= 0) space / 2 else value.coerceIn(space, 0f)

  fun clamp(p: Offset) = Offset(bound(p.x, width - columns * pitch), bound(p.y, height - rows * pitch))
  fun center(index: Int) = clamp(Offset(
    width / 2 - (index % columns + 0.5f) * pitch,
    height / 2 - (index / columns + 0.5f) * pitch,
  ))

  fun shows(index: Int, p: Offset, sway: Float): Boolean {
    if (index !in 0 until count) return false
    val x = p.x + (index % columns) * pitch + rowShift(index / columns, sway)
    val y = p.y + (index / columns) * pitch
    return x >= 0f && x + pitch <= width && y >= 0f && y + pitch <= height
  }

  fun visible(p: Offset, extraX: Float = 0f, extraY: Float = 0f): List<Int> = buildList {
    val x = floor((-p.x - extraX) / pitch).toInt().coerceAtLeast(0)
    val y = floor((-p.y - extraY) / pitch).toInt().coerceAtLeast(0)
    for (r in y until min(rows, ceil((height + extraY - p.y) / pitch).toInt())) {
      for (c in x until min(columns, ceil((width + extraX - p.x) / pitch).toInt())) {
        val i = r * columns + c
        if (i < count) add(i)
      }
    }
  }
}

internal fun wallPitch(width: Float, height: Float): Float {
  // Reserve the outer 6% at each end for the frosted bands.
  val usable = height * .88f
  val rows = if (width >= 480f && usable >= 96f) 2 else 1
  return (width / 3.85f).coerceIn(76f, 116f).coerceAtMost(usable / rows).coerceAtLeast(1f)
}

internal fun rowShift(row: Int, sway: Float) = if (row % 2 == 0) sway else -sway

@Composable
internal fun CoverWall(
  queue: List<Track>, current: Int, playing: Boolean, searching: Boolean,
  onCloseSearch: () -> Unit, onSelect: (Int) -> Unit,
) {
  val prefs = LocalGlassStyle.current.prefs
  val animated = !prefs.powerSaver && prefs.motionLevel != MotionLevel.OFF
  val requester = remember { FocusRequester() }
  var query by rememberSaveable { mutableStateOf("") }
  val matches = remember(queue, query, searching) { if (searching) wallMatches(queue, query) else emptyList() }
  val hits = remember(matches) { matches.toHashSet() }
  LaunchedEffect(searching) {
    if (searching) requester.requestFocus() else query = ""
  }
  androidx.activity.compose.BackHandler(searching, onCloseSearch)
  var at by remember(matches) { mutableIntStateOf(0) }
  val aim = matches.getOrNull(at) ?: current
  val focus = LocalFocusManager.current
  var locate by remember { mutableIntStateOf(0) }
  fun play(index: Int) {
    focus.clearFocus()
    if (searching) onCloseSearch()
    if (index != current) onSelect(index)
  }
  Column(Modifier.fillMaxSize()) {
    if (searching) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically) {
      Row(Modifier.weight(1f).height(40.dp).clip(CircleShape).background(Color.White.copy(0.13f))
        .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Icon(Icons.Rounded.Search, null, tint = Color.White.copy(0.8f), modifier = Modifier.size(18.dp))
        BasicTextField(query, { query = it }, Modifier.weight(1f).focusRequester(requester), singleLine = true,
          textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
          cursorBrush = SolidColor(Color.White),
          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
          keyboardActions = KeyboardActions(onSearch = { matches.getOrNull(at)?.let { play(it) } }),
          decorationBox = { field ->
            Box {
              if (query.isEmpty()) Text("在 ${queue.size} 首中搜索", color = Color.White.copy(0.65f), fontSize = 13.sp)
              field()
            }
          })
        if (query.isNotEmpty()) {
          Text(if (matches.isEmpty()) "无匹配" else "${at + 1}/${matches.size}", color = Color.White, fontSize = 12.sp)
          Icon(Icons.Rounded.Close, "清除搜索", Modifier.size(22.dp).clickable { query = "" }, tint = Color.White)
        }
      }
      if (query.isBlank()) {
        IconButton(onClick = { focus.clearFocus(); locate++ }) { Icon(Icons.Rounded.MyLocation, "定位当前歌曲", tint = Color.White) }
      } else {
        IconButton(enabled = matches.isNotEmpty(), onClick = {
          at = (at + matches.size - 1) % matches.size
          locate++
        }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "上个匹配", tint = Color.White) }
        IconButton(enabled = matches.isNotEmpty(), onClick = {
          at = (at + 1) % matches.size
          locate++
        }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "下个匹配", tint = Color.White) }
      }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
      val pitchDp = wallPitch(maxWidth.value, maxHeight.value).dp
      val edgeDp = minOf(24.dp, maxHeight * .06f)
      val (pitch, edge) = with(LocalDensity.current) { pitchDp.toPx() to edgeDp.toPx() }
      val amplitude = if (queue.size > 1 && constraints.maxWidth > pitch) pitch * .24f else 0f
      val w = (constraints.maxWidth - 2 * amplitude).coerceAtLeast(0f)
      val h = constraints.maxHeight - 2 * edge
      val layout = remember(w, h, pitch, queue.size) { WallLayout(queue.size, w, h, pitch) }
      val pan = remember(layout) { Animatable(layout.center(aim), Offset.VectorConverter) }
      val scope = rememberCoroutineScope()
      var glide by remember(layout) { mutableStateOf<Job?>(null) }
      var dragging by remember(layout) { mutableStateOf(false) }
      val sway = remember(layout) { Animatable(0f) }
      var touching by remember(layout) { mutableStateOf(false) }
      val move = playing && !searching && animated && prefs.motionLevel == MotionLevel.FULL && amplitude > 0f
      LaunchedEffect(move, layout, prefs.motionSpeed, touching) {
        if (touching && move) return@LaunchedEffect
        if (!move) {
          if (animated) sway.animateTo(0f, tween(motionMillis(640, prefs.motionSpeed))) else sway.snapTo(0f)
        } else {
          var direction = if (sway.value > 0f) -1 else 1
          while (isActive) {
            val duration = if (sway.value == 0f) 3500 else 7000
            sway.animateTo(direction * amplitude, tween(motionMillis(duration, prefs.motionSpeed), easing = FastOutSlowInEasing))
            direction = -direction
          }
        }
      }
      // Don't pull a fully visible selection out from under the user's finger.
      var lastLocate by remember(layout) { mutableIntStateOf(0) }
      LaunchedEffect(layout, aim, locate, searching) {
        val explicit = locate != lastLocate
        lastLocate = locate
        if (dragging || touching || (!explicit && matches.isEmpty() && layout.shows(aim, pan.value, sway.value))) return@LaunchedEffect
        glide?.cancel()
        val target = layout.center(aim)
        glide = scope.launch {
          if (animated) pan.animateTo(target, tween(motionMillis(390, prefs.motionSpeed), easing = com.cloudy.player.ui.visual.CloudyEase))
          else pan.snapTo(target)
        }
      }
      Box(Modifier.fillMaxSize().fadePage(0.dp, 0.dp, edgeDp, edgeDp)
        .wallFrost(edgeDp, !prefs.powerSaver && prefs.motionLevel == MotionLevel.FULL)
        .pointerInput(layout) {
          awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            touching = true
            glide?.cancel()
            do {
              val event = awaitPointerEvent(PointerEventPass.Initial)
            } while (event.changes.any { it.pressed })
            touching = false
          }
        }
        .pointerInput(layout, animated, prefs.motionSpeed) {
          val velocity = VelocityTracker()
          var drag = Offset.Zero
          detectDragGestures(
            onDragStart = {
              dragging = true
              glide?.cancel()
              velocity.resetTracking()
              drag = pan.value
              focus.clearFocus()
            },
            onDragCancel = { dragging = false },
            onDragEnd = {
              dragging = false
              if (animated) {
                val v = velocity.calculateVelocity()
                val target = layout.clamp(drag + Offset(v.x, v.y) * 0.19f)
                glide = scope.launch {
                  pan.animateTo(target, tween(motionMillis(630, prefs.motionSpeed), easing = com.cloudy.player.ui.visual.CloudyEase))
                }
              }
            },
          ) { change, delta ->
            velocity.addPosition(change.uptimeMillis, change.position)
            drag = layout.clamp(drag + delta)
            val next = drag
            scope.launch { pan.snapTo(next) }
          }
        }) {
        val visible by remember(layout) { derivedStateOf { layout.visible(pan.value, 2 * amplitude, edge) } }
        visible.forEach { i ->
          key(i) {
            val row = i / layout.columns
            val hit = i in hits
            val found = hit && i == aim
            WallTile(queue[i], i == current, found, hit, searching && query.isNotBlank() && !hit,
              if (animated) motionMillis(160, prefs.motionSpeed) else 0,
              Modifier.offset {
                IntOffset((amplitude + pan.value.x + (i % layout.columns) * pitch + rowShift(row, sway.value)).roundToInt(),
                  (edge + pan.value.y + row * pitch).roundToInt())
              }.size(pitchDp).padding(pitchDp * .055f)
            ) { play(i) }
          }
        }
      }
    }
  }
}

@Composable
private fun WallTile(track: Track, current: Boolean, found: Boolean, hit: Boolean,
  dim: Boolean, duration: Int, modifier: Modifier, select: () -> Unit) {
  val interaction = remember { MutableInteractionSource() }
  val pressed by interaction.collectIsPressedAsState()
  val hovered by interaction.collectIsHoveredAsState()
  val caption = found || pressed || hovered
  val lift by animateFloatAsState(when {
    pressed -> .96f
    current || found -> 1.075f
    hovered -> 1.04f
    else -> 1f
  }, tween(duration), label = "wall-lift")
  val opacity by animateFloatAsState(if (dim && !caption) .28f else 1f, tween(duration), label = "match")
  val shape = RoundedCornerShape(12.dp)
  Box(modifier.graphicsLayer { alpha = opacity; scaleX = lift; scaleY = lift }
    .clip(shape).background(Color.White.copy(.10f))
    .then(if (current || hit) Modifier.border(if (current || found) 2.dp else 1.dp,
      Color.White.copy(if (current || found) 1f else .5f), shape) else Modifier)
    .combinedClickable(interactionSource = interaction, indication = null, onClick = select,
      onLongClickLabel = "预览歌名与歌手", onLongClick = {})) {
    Icon(Icons.Rounded.MusicNote, null, Modifier.align(Alignment.Center), tint = Color.White.copy(.4f))
    AsyncImage(track.coverUrl(300), (if (current) "当前歌曲，" else "") + track.name + " · " + track.artistNames(),
      Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    if (caption) {
      Column(Modifier.fillMaxSize().background(Brush.verticalGradient(
        listOf(Color.Transparent, Color.Black.copy(.85f)))).padding(7.dp), verticalArrangement = Arrangement.Bottom) {
        Text(track.name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold,
          fontSize = 12.sp, lineHeight = 14.sp, color = Color.White)
        Text(track.artistNames(), maxLines = 1, overflow = TextOverflow.Ellipsis,
          fontSize = 10.sp, lineHeight = 13.sp, color = Color.White.copy(.78f))
      }
    }
  }
}

// Record the grid once. Only the two narrow strips near the header and the scrubber
// are filtered, leaving the visible middle and all player controls sharp.
@Composable
private fun Modifier.wallFrost(span: Dp, enabled: Boolean): Modifier {
  if (!enabled || android.os.Build.VERSION.SDK_INT < 31) return this
  val grid = rememberGraphicsLayer()
  val bands = listOf(rememberGraphicsLayer(), rememberGraphicsLayer())
  return drawWithCache {
    val height = span.roundToPx().coerceAtLeast(1)
    val strip = IntSize(size.width.roundToInt(), height)
    val radius = (height * .22f).coerceAtLeast(1f)
    val effect = BlurEffect(radius, radius, TileMode.Clamp)
    val masks = listOf(
      Brush.verticalGradient(listOf(Color.White, Color.Transparent), endY = height.toFloat()),
      Brush.verticalGradient(listOf(Color.Transparent, Color.White), endY = height.toFloat()),
    )
    onDrawWithContent {
      grid.record { this@onDrawWithContent.drawContent() }
      drawLayer(grid)
      bands.forEachIndexed { i, band ->
        val y = if (i == 0) 0f else size.height - height
        band.renderEffect = effect
        band.clip = true
        band.record(size = strip) {
          translate(top = -y) { drawLayer(grid) }
          drawRect(masks[i], blendMode = BlendMode.DstIn)
        }
        translate(top = y) { drawLayer(band) }
      }
    }
  }
}
