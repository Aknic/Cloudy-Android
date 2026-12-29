package com.cloudy.player.ui.visual

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import kotlin.math.roundToInt
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import ui.feice.mochi.anim.MochiMotionTokens
import ui.feice.mochi.anim.MochiSprings
import ui.feice.mochi.shape.MochiRoundedRectangle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cloudy.player.data.netease.MotionLevel
import kotlin.math.max

internal const val PANEL = 100

private fun safeSpeed(speed: Float) = if (speed.isFinite()) speed.coerceIn(0.5f, 2f) else 1f

internal fun motionMillis(base: Int, speed: Float) = (base / safeSpeed(speed)).roundToInt()

// Angular frequency is proportional to sqrt(stiffness). Scaling frequency
// keeps the original Mochi damping and overshoot even at a custom speed.
internal fun FiniteAnimationSpec<Float>.atSpeed(speed: Float): FiniteAnimationSpec<Float> {
  val factor = safeSpeed(speed)
  if (factor == 1f || this !is SpringSpec<Float>) return this
  return SpringSpec(dampingRatio, stiffness * factor * factor, visibilityThreshold)
}

// Slow start avoids a large first-frame jump while a new screen is mounting.
internal val ExpandEase = CubicBezierEasing(0.18f, 0.62f, 0.18f, 1f)
internal val RetreatEase = CubicBezierEasing(0.35f, 0f, 0.55f, 1f)

/**
 * Plain non-State holder for click/animation anchor rects so `onGloballyPositioned`
 * never triggers spurious Compose recompositions during scrolling or layout passes.
 */
internal class BoundsRef(var rect: Rect? = null)

/**
 * Exact Cloudy motion ease curve from `internal/app/ui_expand.go`:
 * lands smoothly at rest without trailing creep or harsh stop.
 */
internal val CloudyEase = CubicBezierEasing(0.22f, 0.8f, 0.24f, 1f)

internal fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
  if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
  val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
  return t * t * (3f - 2f * t)
}

internal fun lerpFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

internal fun lerpRect(a: Rect, b: Rect, t: Float): Rect = Rect(
  left = lerpFloat(a.left, b.left, t),
  top = lerpFloat(a.top, b.top, t),
  right = lerpFloat(a.right, b.right, t),
  bottom = lerpFloat(a.bottom, b.bottom, t),
)

// Short directional drift with an early fade-out to avoid overlapping text.
@Composable
internal fun <T> MovingPage(
  page: T,
  modifier: Modifier = Modifier,
  order: (T) -> Int,
  content: @Composable (T) -> Unit,
) {
  val prefs = LocalGlassStyle.current.prefs
  fun ms(base: Int) = motionMillis(base, prefs.motionSpeed)
  val motion = if (prefs.powerSaver) MotionLevel.OFF else prefs.motionLevel
  val density = LocalDensity.current

  AnimatedContent(
    targetState = page,
    modifier = modifier,
    transitionSpec = {
      if (motion == MotionLevel.OFF) {
        (EnterTransition.None togetherWith ExitTransition.None).using(null)
      } else {
        val fromOrder = order(initialState)
        val toOrder = order(targetState)
        val direction = if (toOrder >= fromOrder) 1 else -1
        val enteringPanel = toOrder >= PANEL && fromOrder < PANEL
        val leavingPanel = fromOrder >= PANEL && toOrder < PANEL

        if (motion == MotionLevel.LITE) {
          val enter = fadeIn(MochiSprings.smooth(ms(180)))
          val exit = fadeOut(tween(ms(110), easing = FastOutLinearInEasing))
          (enter togetherWith exit).using(null)
        } else {
          val enterShiftPx = with(density) {
            when {
              enteringPanel -> 28.dp.roundToPx()
              leavingPanel -> (-20).dp.roundToPx()
              else -> (direction * 21).dp.roundToPx()
            }
          }
          val exitShiftPx = with(density) {
            when {
              enteringPanel -> (-12).dp.roundToPx()
              leavingPanel -> 22.dp.roundToPx()
              else -> (-direction * 10).dp.roundToPx()
            }
          }
          val pageSpring = MochiSprings.smooth<androidx.compose.ui.unit.IntOffset>(
            durationMillis = ms(if (enteringPanel || leavingPanel) 350 else 280),
          )
          val enterDuration = ms(if (enteringPanel || leavingPanel) 320 else 235)
          val exitDuration = ms(if (enteringPanel || leavingPanel) 145 else 112)

          val enter = slideInHorizontally(pageSpring) { enterShiftPx } +
            fadeIn(tween((enterDuration * 0.65f).toInt(), delayMillis = exitDuration / 3, easing = ExpandEase)) +
            if (enteringPanel) {
              scaleIn(MochiMotionTokens.Present.atSpeed(prefs.motionSpeed), initialScale = 0.97f)
            } else {
              EnterTransition.None
            }

          val exit = slideOutHorizontally(pageSpring) { exitShiftPx } +
            fadeOut(tween(exitDuration, easing = FastOutLinearInEasing)) +
            if (leavingPanel) {
              scaleOut(MochiMotionTokens.Settle.atSpeed(prefs.motionSpeed), targetScale = 0.97f)
            } else {
              ExitTransition.None
            }

          (enter togetherWith exit).using(null)
        }
      }
    },
    label = "page",
  ) { screen ->
    content(screen)
  }
}

private val OverlayRoundedShape = MochiRoundedRectangle(24.dp)

/**
 * Overlay panel that grows directly out of [anchorBounds] (e.g. top-right Settings gear)
 * and shrinks smoothly back into it on dismiss, faithfully porting Cloudy's `flyPanel` (`ui_expand.go`).
 *
 * All per-frame animation reads are strictly deferred to the Draw / `graphicsLayer` phase so the
 * heavy inner panel (e.g. SettingsScreen) experiences ZERO recompositions while animating.
 */
@Composable
internal fun GrowPanelOverlay(
  visible: Boolean,
  anchorBounds: Rect?,
  modifier: Modifier = Modifier,
  content: @Composable BoxScope.(progressProvider: () -> Float) -> Unit,
) {
  val prefs = LocalGlassStyle.current.prefs
  fun ms(base: Int) = motionMillis(base, prefs.motionSpeed)
  val motion = if (prefs.powerSaver) MotionLevel.OFF else prefs.motionLevel
  val progress = remember { Animatable(if (visible) 1f else 0f) }
  var keepMounted by remember { mutableStateOf(visible) }
  val containerRef = remember { BoundsRef() }

  LaunchedEffect(visible, motion) {
    if (visible) {
      keepMounted = true
      when (motion) {
        MotionLevel.OFF -> progress.snapTo(1f)
        MotionLevel.LITE -> progress.animateTo(1f, MochiSprings.smooth(ms(210)))
        MotionLevel.FULL -> progress.animateTo(1f, MochiMotionTokens.Present.atSpeed(prefs.motionSpeed))
      }
    } else if (keepMounted) {
      when (motion) {
        MotionLevel.OFF -> progress.snapTo(0f)
        MotionLevel.LITE -> progress.animateTo(0f, MochiSprings.smooth(ms(160)))
        MotionLevel.FULL -> progress.animateTo(0f, MochiMotionTokens.Settle.atSpeed(prefs.motionSpeed))
      }
      keepMounted = false
    }
  }

  if (!keepMounted && !visible) return

  Box(
    modifier = modifier
      .fillMaxSize()
      .onGloballyPositioned { containerRef.rect = it.boundsInWindow() }
      .pointerInput(Unit) {},
  ) {
    // Soft backdrop scrim drawn in draw phase (zero recomposition per frame)
    Box(
      Modifier
        .fillMaxSize()
        .drawBehind {
          val k = progress.value.coerceIn(0f, 1f)
          if (k > 0.002f) drawRect(Color.Black.copy(alpha = 0.28f * k))
        },
    )

    Box(
      modifier = Modifier
        .fillMaxSize()
        .graphicsLayer {
          val k = progress.value
          val clampedK = k.coerceIn(0f, 1f)
          val full = containerRef.rect
          alpha = when {
            motion == MotionLevel.OFF -> 1f
            motion == MotionLevel.LITE -> clampedK
            else -> smoothstep(0f, 0.29f, clampedK)
          }
          if (motion == MotionLevel.FULL && full != null && full.width > 0f && full.height > 0f && clampedK < 1f) {
            val anchor = anchorBounds ?: Rect(
              left = full.right - 56.dp.toPx(),
              top = full.top + 36.dp.toPx(),
              right = full.right - 16.dp.toPx(),
              bottom = full.top + 76.dp.toPx(),
            )
            val s0 = max(max(anchor.width / full.width, anchor.height / full.height), 0.09f).coerceAtMost(1f)
            val s = lerpFloat(s0, 1f, k).coerceAtLeast(0.05f)
            val rem = 1f - k
            transformOrigin = TransformOrigin.Center
            scaleX = s
            scaleY = s
            translationX = (anchor.center.x - full.center.x) * rem
            translationY = (anchor.center.y - full.center.y) * rem
            shape = OverlayRoundedShape
            clip = true
          } else {
            shape = RectangleShape
            clip = false
          }
        },
    ) {
      content { progress.value.coerceIn(0f, 1f) }
    }
  }
}

/**
 * Bidirectional Cloudy glass dialog matching `dialogProgress` (`ui_expand.go`) & reference video:
 * smoothly opens with scrim fade-in and shrinks cleanly out before unmounting on dismiss.
 * All per-frame progress reads stay strictly in Draw / `graphicsLayer` phase (0 recompositions).
 */
@Composable
internal fun CloudyGrowDialog(
  visible: Boolean,
  onDismiss: () -> Unit,
  anchorBounds: Rect? = null,
  scrimAlpha: Float = 0.34f,
  content: @Composable BoxScope.() -> Unit,
) {
  val prefs = LocalGlassStyle.current.prefs
  fun ms(base: Int) = motionMillis(base, prefs.motionSpeed)
  val motion = if (prefs.powerSaver) MotionLevel.OFF else prefs.motionLevel
  val progress = remember { Animatable(0f) }
  var keepMounted by remember { mutableStateOf(visible) }
  val windowRef = remember { BoundsRef() }

  LaunchedEffect(visible, motion) {
    if (visible) {
      keepMounted = true
      when (motion) {
        MotionLevel.OFF -> progress.snapTo(1f)
        MotionLevel.LITE -> progress.animateTo(1f, MochiSprings.smooth(ms(175)))
        MotionLevel.FULL -> progress.animateTo(1f, MochiMotionTokens.Pop.atSpeed(prefs.motionSpeed))
      }
    } else if (keepMounted) {
      when (motion) {
        MotionLevel.OFF -> progress.snapTo(0f)
        MotionLevel.LITE -> progress.animateTo(0f, MochiSprings.smooth(ms(135)))
        MotionLevel.FULL -> progress.animateTo(0f, MochiMotionTokens.QuickSettle.atSpeed(prefs.motionSpeed))
      }
      keepMounted = false
    }
  }

  if (!keepMounted && !visible) return

  DemandWindowGlass(active = true)
  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(
      usePlatformDefaultWidth = false,
      decorFitsSystemWindows = false,
    ),
  ) {
    // The animated scrim below already dims the background.
    val dialogWindow = (androidx.compose.ui.platform.LocalView.current.parent as?
      androidx.compose.ui.window.DialogWindowProvider)?.window
    androidx.compose.runtime.SideEffect { dialogWindow?.setDimAmount(0f) }
    Box(
      modifier = Modifier
        .fillMaxSize()
        .onGloballyPositioned { windowRef.rect = it.boundsInWindow() }
        .drawBehind {
          val k = progress.value.coerceIn(0f, 1f)
          if (k > 0.002f) drawRect(Color.Black.copy(alpha = scrimAlpha * k))
        }
        .clickable(
          interactionSource = remember { MutableInteractionSource() },
          indication = null,
          onClick = onDismiss,
        ),
      contentAlignment = Alignment.Center,
    ) {
      Box(
        modifier = Modifier
          .graphicsLayer {
            val k = progress.value
            val clampedK = k.coerceIn(0f, 1f)
            val full = windowRef.rect
            alpha = when (motion) {
              MotionLevel.OFF -> 1f
              MotionLevel.LITE -> clampedK
              MotionLevel.FULL -> smoothstep(0f, 0.87f, clampedK)
            }
            if (motion == MotionLevel.FULL) {
              val rem = 1f - k
              val s = lerpFloat(0.92f, 1f, k).coerceAtLeast(0.5f)
              scaleX = s
              scaleY = s
              if (anchorBounds != null && full != null && full.width > 0f) {
                translationX = (anchorBounds.center.x - full.center.x) * 0.35f * rem
                translationY = (anchorBounds.center.y - full.center.y) * 0.35f * rem
              } else {
                translationY = 9.dp.toPx() * rem
              }
            }
          }
          .clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = {},
          ),
        content = content,
      )
    }
  }
}

/**
 * Timed reveal for anchored dropdown menus (`fromTop = true`) and modal sheet content.
 */
@Composable
internal fun Modifier.popIn(fromTop: Boolean = false): Modifier {
  val prefs = LocalGlassStyle.current.prefs
  fun ms(base: Int) = motionMillis(base, prefs.motionSpeed)
  val motion = if (prefs.powerSaver) MotionLevel.OFF else prefs.motionLevel
  if (motion == MotionLevel.OFF) return this
  val reveal = remember { Animatable(0f) }
  LaunchedEffect(motion) {
    when (motion) {
      MotionLevel.LITE -> reveal.animateTo(1f, MochiSprings.smooth(ms(160)))
      MotionLevel.FULL -> reveal.animateTo(1f, MochiMotionTokens.Pop.atSpeed(prefs.motionSpeed))
      MotionLevel.OFF -> reveal.snapTo(1f)
    }
  }
  return graphicsLayer {
    val k = reveal.value
    val remaining = 1f - k
    transformOrigin = TransformOrigin(0.5f, if (fromTop) 0f else 0.6f)
    alpha = smoothstep(0f, 0.45f, k.coerceIn(0f, 1f))
    if (motion == MotionLevel.FULL) {
      scaleX = (1f - (if (fromTop) 0.08f else 0.06f) * remaining).coerceAtLeast(0.7f)
      scaleY = (1f - (if (fromTop) 0.14f else 0.04f) * remaining).coerceAtLeast(0.7f)
      translationY = (if (fromTop) -6f else 16f) * density * remaining
    }
  }
}
