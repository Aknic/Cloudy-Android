package com.cloudy.player.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material3.Icon
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.cloudy.player.data.netease.MotionLevel
import com.cloudy.player.data.netease.Track

// Leave narrow reveals for the backing sleeves and the rotating record.
internal const val SLEEVE_RATIO = 1.22f

@Composable
internal fun RecordSleeve(track: Track, spinning: Boolean, modifier: Modifier,
  stack: List<Track> = emptyList(), motion: MotionLevel = MotionLevel.OFF,
) {
  var angle by remember(track) { mutableFloatStateOf(0f) }
  LaunchedEffect(spinning, track) {
    if (spinning) {
      var last = withFrameNanos { it }
      while (true) withFrameNanos { now ->
        angle = (angle + (now - last).coerceAtMost(100_000_000L) * 5e-8f) % 360f
        last = now
      }
    }
  }
  val spread = remember(track) { androidx.compose.animation.core.Animatable(if (motion == MotionLevel.FULL && !spinning) .66f else 1f) }
  LaunchedEffect(track, spinning, motion) {
    if (motion == MotionLevel.FULL) spread.animateTo(if (spinning) 1f else 0.66f,
      androidx.compose.animation.core.spring(0.76f, 175f))
    else spread.snapTo(1f)
  }
  BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
    val ratio = SLEEVE_RATIO
    val side = minOf(maxHeight, maxWidth / ratio)
    val shape = RoundedCornerShape((side * .085f).coerceIn(9.dp, 18.dp))
    Box(Modifier.size(side * ratio, side)) {
      val sleeve = Modifier.align(Alignment.CenterStart).offset(x = side * .08f).size(side)
      stack.take(2).forEachIndexed { i, back ->
        val depth = 2 - i
        AsyncImage(back.coverUrl(240), null, sleeve.graphicsLayer {
          translationX = -size.width * depth * (0.047f + 0.018f * spread.value)
          rotationZ = -depth * (2f + 1.5f * spread.value)
          scaleX = 1f - depth * 0.065f
          scaleY = scaleX
        }.shadow(4.dp, shape).clip(shape), contentScale = ContentScale.Crop)
      }
      Box(Modifier.align(Alignment.CenterEnd).size(side * 0.94f).graphicsLayer {
        translationX = -size.width * 0.12f * (1f - spread.value)
      }.shadow(6.dp, CircleShape)
        .background(Brush.sweepGradient(listOf(Color(0xFF101014), Color(0xFF50505A),
          Color.Black, Color(0xFF17171B), Color(0xFF6C6C70), Color(0xFF101014))), CircleShape),
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().graphicsLayer { rotationZ = angle }) {
          for (a in 0..3) drawArc(Color.White.copy(0.09f), a * 90f, 15f, true)
          for (i in 1..17) drawCircle(Color.White.copy(0.09f), size.width * (0.48f - i * 0.015f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(0.5.dp.toPx()))
          drawArc(Color.White.copy(0.30f), 15f, 34f, false, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
        }
        AsyncImage(track.coverUrl(120), null, Modifier.fillMaxSize(0.44f).clip(CircleShape)
          .graphicsLayer { rotationZ = angle }, contentScale = ContentScale.Crop)
        Box(Modifier.size(4.dp).background(Color.Black, CircleShape))
      }
      Box(sleeve.shadow(7.dp, shape).clip(shape).border(0.7.dp, Color.White.copy(.20f), shape).background(Brush.linearGradient(
        listOf(Color(0xFF526684), Color(0xFF202336)))), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Album, null, Modifier.fillMaxSize(0.56f), tint = Color.White.copy(0.50f))
        AsyncImage(track.coverUrl(480), track.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
      }
    }
  }
}
