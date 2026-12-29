package com.cloudy.player.ui.visual

import androidx.compose.animation.core.Animatable
import ui.feice.mochi.anim.MochiMotionTokens
import ui.feice.mochi.anim.MochiSprings
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.cloudy.player.data.netease.GlassKind
import com.cloudy.player.data.netease.MotionLevel
import kotlin.math.roundToInt

// Keep the trigger inside the opening card even when the keyboard reduces the usable area.
internal fun menuOffset(anchor: Float, available: Int, extent: Int, inset: Int): Int =
  (anchor.roundToInt() - inset).coerceIn(0, (available - extent).coerceAtLeast(0))

// Reveal the final-size glass in place. Scaling the capture would move the sampled
// backdrop with the menu and expose the edge of the captured window on close.
private class MenuOutline(val fraction: Float, val x: Float, val y: Float) : Shape {
  override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
    val radius = with(density) { 18.dp.toPx() }
    val start = Rect(x - radius, y - radius, x + radius, y + radius)
    return Outline.Rounded(RoundRect(lerpRect(start, Rect(0f, 0f, size.width, size.height), fraction),
      CornerRadius(radius * (1f + fraction / 6f))))
  }
}

@Composable
internal fun AnchoredGlassMenu(
  anchor: Rect?,
  onDismiss: () -> Unit,
  onBack: (() -> Unit)? = null,
  width: Dp = 286.dp,
  widthFraction: Float = .87f,
  content: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
  val style = LocalGlassStyle.current
  val motion = if (style.prefs.powerSaver) MotionLevel.OFF else style.prefs.motionLevel
  val progress = remember { Animatable(if (motion == MotionLevel.OFF) 1f else 0f) }
  var closing by remember { mutableStateOf(false) }
  val dismiss by rememberUpdatedState(onDismiss)
  val close = { closing = true }
  DemandWindowGlass(style.kind(GlassPlace.MENU) != GlassKind.PLAIN)
  val scene = LocalWindowScene.current ?: LocalBackdrop.current

  Dialog(onDismissRequest = onBack ?: close,
    properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    val plainMenu = style.kind(GlassPlace.MENU) == GlassKind.PLAIN
    SideEffect { window?.setDimAmount(if (plainMenu) 0.26f else 0f) }
    LaunchedEffect(closing, motion) {
      when (motion) {
        MotionLevel.OFF -> progress.snapTo(if (closing) 0f else 1f)
        MotionLevel.LITE -> progress.animateTo(
          if (closing) 0f else 1f,
          MochiSprings.smooth(motionMillis(if (closing) 110 else 150, style.prefs.motionSpeed)),
        )
        MotionLevel.FULL -> progress.animateTo(
          if (closing) 0f else 1f,
          (if (closing) MochiMotionTokens.QuickSettle else MochiMotionTokens.Pop).atSpeed(style.prefs.motionSpeed),
        )
      }
      if (closing) dismiss()
    }
    // A separate outside target consumes the dismiss tap without passing it to the player.
    Box(Modifier.fillMaxSize()) {
      Box(Modifier.matchParentSize().clickable(remember { MutableInteractionSource() }, null, onClick = close))
      var area by remember { mutableStateOf(Rect.Zero) }
      BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp)
        .onGloballyPositioned { area = it.boundsInWindow() }) {
        val point = (anchor?.center ?: area.center) - area.topLeft
        val available = constraints
        val inset = 24.dp
        GlassSurface(Modifier
          .layout { measurable, limits ->
            val child = measurable.measure(limits)
            layout(available.maxWidth, available.maxHeight) {
              child.place(menuOffset(point.x, available.maxWidth, child.width, inset.roundToPx()),
                menuOffset(point.y, available.maxHeight, child.height, inset.roundToPx()))
            }
          }
          .width(minOf(width, maxWidth * widthFraction)).heightIn(max = maxHeight * .94f)
          .graphicsLayer {
            val k = progress.value.coerceIn(0f, 1f)
            alpha = if (area.isEmpty) 0f else if (motion == MotionLevel.FULL) smoothstep(0f, .38f, k) else k
            if (!size.isEmpty()) {
              val x = menuOffset(point.x, available.maxWidth, size.width.roundToInt(), inset.roundToPx())
              val y = menuOffset(point.y, available.maxHeight, size.height.roundToInt(), inset.roundToPx())
              val margin = minOf(18.dp.toPx(), size.minDimension / 2f)
              shape = MenuOutline(if (motion == MotionLevel.FULL) k else 1f,
                (point.x - x).coerceIn(margin, size.width - margin),
                (point.y - y).coerceIn(margin, size.height - margin))
              clip = true
              shadowElevation = 12.dp.toPx() * k
            }
          }
          .pointerInput(closing) {
            awaitPointerEventScope {
              while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (closing || progress.value < .90f) event.changes.forEach { it.consume() }
              }
            }
          },
          place = GlassPlace.MENU, source = scene, corner = 21.dp, elevation = 0.dp,
        ) {
          Column(Modifier.fillMaxWidth().padding(vertical = 7.dp).graphicsLayer {
            alpha = if (motion == MotionLevel.FULL) smoothstep(.46f, .94f, progress.value) else 1f
          }) { content(close) }
        }
      }
    }
  }
}
