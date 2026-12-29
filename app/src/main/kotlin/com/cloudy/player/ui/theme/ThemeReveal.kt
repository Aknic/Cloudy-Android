package com.cloudy.player.ui.theme

import androidx.compose.animation.core.Animatable
import ui.feice.mochi.anim.MochiSprings
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.cloudy.player.data.netease.MotionLevel
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.max

internal fun revealRadius(width: Float, height: Float, origin: Offset) =
  hypot(max(origin.x, width - origin.x), max(origin.y, height - origin.y))

internal class ThemeReveal(val modifier: Modifier, val change: (() -> Unit) -> Unit)

// Record just the open settings page. Freeze one frame before changing the
// preference, so the reveal never needs a second settings tree or network load.
@Composable
internal fun rememberThemeReveal(enabled: Boolean, motion: MotionLevel): ThemeReveal {
  val layer = rememberGraphicsLayer()
  val progress = remember { Animatable(0f) }
  val scope = rememberCoroutineScope()
  var finger by remember { mutableStateOf(Offset.Unspecified) }
  var origin by remember { mutableStateOf(Offset.Zero) }
  var old by remember { mutableStateOf<ImageBitmap?>(null) }
  var busy by remember { mutableStateOf(false) }
  val active = enabled && motion != MotionLevel.OFF
  val modifier = if (!active) Modifier else Modifier.pointerInput(Unit) {
    awaitPointerEventScope {
      while (true) {
        val down = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.pressed && !it.previousPressed }
        if (down != null) finger = down.position
      }
    }
  }.drawWithContent {
    layer.record { this@drawWithContent.drawContent() }
    drawLayer(layer)
    val frame = old ?: return@drawWithContent
    if (frame.width != size.width.toInt() || frame.height != size.height.toInt()) return@drawWithContent
    if (motion == MotionLevel.LITE) {
      drawImage(frame, alpha = 1f - progress.value)
    } else {
      val radius = revealRadius(size.width, size.height, origin) * progress.value
      val circle = Path().apply { addOval(Rect(origin, radius)) }
      clipPath(circle, ClipOp.Difference) { drawImage(frame) }
    }
  }
  return ThemeReveal(modifier) { apply ->
    if (!active) apply()
    else if (!busy) {
      busy = true
      scope.launch {
        try {
          origin = if (finger == Offset.Unspecified) Offset.Zero else finger
          progress.snapTo(0f)
          old = runCatching { layer.toImageBitmap() }.getOrNull()
          apply()
          if (old != null) progress.animateTo(
            1f,
            if (motion == MotionLevel.LITE) tween(180) else MochiSprings.smooth(420),
          )
        } finally {
          old = null
          busy = false
        }
      }
    }
  }
}
