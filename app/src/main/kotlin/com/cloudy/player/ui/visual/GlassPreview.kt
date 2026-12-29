package com.cloudy.player.ui.visual

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloudy.player.data.netease.GlassKind
import com.cloudy.player.data.netease.MotionLevel
import kotlin.math.PI
import kotlin.math.sin

private data class Sea(val name: String, val sky: Color, val crest: Color, val deep: Color, val glow: Color)

// Frame timestamps are nanoseconds. Keep the phase bounded and ignore long pauses.
internal fun advanceWavePhase(phase: Float, elapsedNanos: Long): Float {
  val seconds = elapsedNanos.coerceIn(0L, 50_000_000L) / 1_000_000_000f
  return (phase + seconds * .65f) % (2f * PI.toFloat())
}

@Composable
internal fun GlassPreview(cover: Color) {
  val style = LocalGlassStyle.current
  val sample = rememberGlassSource()
  val palettes = remember(cover) {
    listOf(
      Sea("海湾", Color(0xFFDEE8F6), Color(0xFF468CF0), Color(0xFF0A34B2), Color(0xFFC4F0FF)),
      Sea("晚霞", Color(0xFFFFE2D0), Color(0xFFF67C70), Color(0xFF862668), Color(0xFFFFECC4)),
      Sea("青柠", Color(0xFFE4F6DE), Color(0xFF54C88C), Color(0xFF0C645C), Color(0xFFDCFFCE)),
      Sea("薰衣草", Color(0xFFECE6FA), Color(0xFF9680F0), Color(0xFF3E2698), Color(0xFFF2DCFF)),
      Sea("封面色", lerp(cover, Color.White, .82f), cover, lerp(cover, Color.Black, .55f), lerp(cover, Color.White, .6f)),
    )
  }
  var index by rememberSaveable { mutableIntStateOf(0) }
  var paused by rememberSaveable { mutableStateOf(false) }
  var visible by remember { mutableStateOf(false) }
  val motion = style.prefs.motionLevel == MotionLevel.FULL && !style.prefs.powerSaver
  val phase = remember { mutableFloatStateOf(0f) }
  LaunchedEffect(visible, paused, motion) {
    if (visible && !paused && motion) {
      var last = withFrameNanos { it }
      while (true) {
        val now = withFrameNanos { it }
        phase.floatValue = advanceWavePhase(phase.floatValue, now - last)
        last = now
      }
    }
  }
  val sea = palettes[index]
  val kind = style.previewKind
  BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
    .onGloballyPositioned { visible = !it.boundsInWindow().isEmpty }) {
    val wide = maxWidth >= 608.dp
    val cardWidth = minOf(292.dp, maxWidth * .80f)
    Box(Modifier.matchParentSize().recordGlass(if (kind != GlassKind.PLAIN) sample else null)
      .blur(1.4.dp).waves(sea, style.dark, phase))
    GlassSurface(
      modifier = Modifier.align(Alignment.Center)
        .padding(top = if (wide) 26.dp else 16.dp, bottom = if (wide) 26.dp else 38.dp)
        .width(cardWidth),
      source = sample, kind = kind, corner = 26.dp, elevation = PlayerGlassElevation,
      place = if (kind == GlassKind.LIQUID) GlassPlace.BAR else GlassPlace.MAIN,
    ) {
      Column(Modifier.padding(horizontal = 18.dp).padding(top = 14.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          val shape = RoundedCornerShape(14.dp)
          Box(Modifier.size(if (wide) 48.dp else 42.dp).shadow(7.dp, shape)
            .background(lerp(sea.crest, sea.deep, .6f), shape), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(22.dp), tint = Color.White)
          }
          Column(Modifier.padding(start = 12.dp)) {
            Text("玻璃时光", fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text("Cloudy", fontSize = 13.sp, lineHeight = 18.sp, color = LocalContentColor.current.copy(.68f))
          }
        }
        Spacer(Modifier.height(if (wide) 11.dp else 6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text("1:12", fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
          Text("-2:31", fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
        }
        val ink = LocalContentColor.current
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          Box(Modifier.weight(.36f).height(4.dp).background(ink, CircleShape))
          Box(Modifier.size(12.dp).background(Color.White, CircleShape))
          Box(Modifier.weight(.64f).height(4.dp).background(ink.copy(.20f), CircleShape))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
          verticalAlignment = Alignment.CenterVertically) {
          val button = Modifier.size(width = 50.dp, height = 36.dp).clip(CircleShape)
          Box(button.clickable { index = (index + palettes.lastIndex) % palettes.size }, Alignment.Center) {
            Icon(Icons.Rounded.SkipPrevious, "上一组配色", Modifier.size(20.dp))
          }
          Box(if (motion) button.clickable { paused = !paused } else button, Alignment.Center) {
            Icon(if (paused && motion) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
              when {
                !motion -> null
                paused -> "播放波浪动画"
                else -> "暂停波浪动画"
              }, Modifier.size(24.dp))
          }
          Box(button.clickable { index = (index + 1) % palettes.size }, Alignment.Center) {
            Icon(Icons.Rounded.SkipNext, "下一组配色", Modifier.size(20.dp))
          }
        }
      }
    }
    Row(Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 3.dp)) {
      palettes.forEachIndexed { i, palette ->
        val selected = i == index
        Box(Modifier.size(32.dp).clip(CircleShape).selectable(selected, role = Role.RadioButton) { index = i }
          .semantics { contentDescription = palette.name }, Alignment.Center) {
          Box(Modifier.size(18.dp).background(palette.crest, CircleShape)
            .border(2.dp, Color.White.copy(if (selected) 1f else .42f), CircleShape))
        }
      }
    }
  }
}

// Cache the curves. Move the wave layers only at draw time so the foreground
// labels, controls and settings list don't recompose on every frame.
private fun Modifier.waves(sea: Sea, dark: Boolean, phase: FloatState) = drawWithCache {
  val w = size.width
  val h = size.height
  val sky = Brush.linearGradient(listOf(lerp(sea.glow, Color.White, .76f), sea.sky, sea.crest))
  val curves = listOf(
    floatArrayOf(.34f, .62f, .04f, .20f),
    floatArrayOf(.50f, .59f, .13f, .43f),
    floatArrayOf(.63f, .51f, .37f, .74f),
    floatArrayOf(.70f, .52f, 1.15f, .79f),
  ).mapIndexed { i, y ->
    val path = Path().apply {
      moveTo(-.12f*w, y[0]*h)
      cubicTo(.36f*w, y[1]*h, .58f*w, y[2]*h, 1.12f*w, y[3]*h)
      lineTo(1.12f*w, 1.2f*h)
      lineTo(-.12f*w, 1.2f*h)
      close()
    }
    val fill = Brush.verticalGradient(listOf(
      lerp(sea.crest, sea.deep, i * .22f), lerp(sea.deep, Color.Black, .28f)),
      startY = (.24f + .12f*i)*h, endY = (.76f + .09f*i)*h)
    path to fill
  }
  val stroke = Stroke(2.dp.toPx())
  onDrawBehind {
    drawRect(sky)
    val t = phase.floatValue
    curves.forEachIndexed { i, (path, fill) ->
      translate(w * .065f * sin(t + i), h * .045f * sin(t + i * 1.7f)) {
        drawPath(path, fill)
        drawPath(path, sea.glow.copy(.48f), style = stroke)
      }
    }
    if (dark) drawRect(Color.Black.copy(.36f))
  }
}
