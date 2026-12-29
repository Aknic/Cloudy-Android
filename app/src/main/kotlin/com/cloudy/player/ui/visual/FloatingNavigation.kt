package com.cloudy.player.ui.visual

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloudy.player.data.netease.GlassKind
import com.cloudy.player.data.netease.MotionLevel
import ui.feice.mochi.anim.MochiMotionTokens
import ui.feice.mochi.anim.MochiSprings
import ui.feice.mochi.effect.elastic.mochiPressDeform
import ui.feice.mochi.effect.glow.mochiPressGlow
import ui.feice.mochi.effect.glow.rememberMochiGlowState
import ui.feice.mochi.shape.MochiCapsule
import kotlin.math.abs
import kotlin.math.roundToInt

private val DockedNavLabels = listOf("发现", "搜索", "我的")

/**
 * Original docked, borderless bottom navigation bar blended into the feathered
 * page bottom, preserving Mochi spring pill sliding, elastic stretch, and press
 * deformation/glow interactions.
 */
@Composable
internal fun FloatingNavigation(
  selected: Int,
  modifier: Modifier = Modifier,
  backdrop: GlassSource? = null,
  select: (Int) -> Unit,
) {
  val style = LocalGlassStyle.current
  val prefs = style.prefs
  val plainMode = style.kind(GlassPlace.MAIN) == GlassKind.PLAIN
  val motion = if (prefs.powerSaver) MotionLevel.OFF else prefs.motionLevel
  val springSpec = when (motion) {
    MotionLevel.OFF -> snap<Float>()
    MotionLevel.LITE -> MochiSprings.smooth(motionMillis(160, prefs.motionSpeed))
    MotionLevel.FULL -> MochiMotionTokens.Control.atSpeed(prefs.motionSpeed)
  }
  val colorSpec: androidx.compose.animation.core.AnimationSpec<Color> = when (motion) {
    MotionLevel.OFF -> snap()
    MotionLevel.LITE -> MochiSprings.smooth(motionMillis(160, prefs.motionSpeed))
    MotionLevel.FULL -> MochiSprings.smooth(motionMillis(240, prefs.motionSpeed))
  }
  val colors = MaterialTheme.colorScheme
  val count = DockedNavLabels.size
  val hasSelection = selected in DockedNavLabels.indices
  val targetIndex = selected.coerceIn(DockedNavLabels.indices).toFloat()
  val animatedIndex by animateFloatAsState(targetIndex, springSpec, label = "dockedNavIndex")
  val pillAlpha by animateFloatAsState(if (hasSelection) 1f else 0f, springSpec, label = "dockedNavPillAlpha")
  val travelStretch = if (motion == MotionLevel.FULL) (abs(targetIndex - animatedIndex) * 0.14f).coerceIn(0f, 0.16f) else 0f

  val pillFill = when {
    style.dark -> Color.White.copy(alpha = if (plainMode) 0.24f else 0.20f)
    plainMode -> Color(0xFFD2DAE9)
    else -> colors.surface.copy(alpha = 0.72f)
  }

  BoxWithConstraints(
    modifier = modifier
      .heightIn(min = 46.dp)
      .testTag("floatingNavigation"),
    contentAlignment = Alignment.CenterStart,
  ) {
    val totalWidth = maxWidth
    val slotWidth = totalWidth / count
    val pillPad = if (slotWidth < 96.dp) 2.dp else 8.dp

    if (pillAlpha > 0.01f) {
      Box(
        Modifier
          .offset { IntOffset((slotWidth.toPx() * animatedIndex).roundToInt(), 0) }
          .width(slotWidth)
          .height(32.dp)
          .padding(horizontal = pillPad)
          .graphicsLayer {
            alpha = pillAlpha
            scaleX = 1f + travelStretch
            scaleY = 1f - travelStretch * 0.35f
          }
          .clip(MochiCapsule)
          .background(pillFill),
      )
    }

    Row(Modifier.fillMaxWidth().selectableGroup()) {
      DockedNavLabels.forEachIndexed { index, title ->
        val active = selected == index
        val targetInk = if (active) {
          lerp(colors.primary, if (style.dark) Color.White else colors.onSurface, 0.20f)
        } else {
          colors.onSurface.copy(alpha = 0.80f)
        }
        val ink by animateColorAsState(targetInk, colorSpec, label = "dockedNavInk_$index")
        val glowState = rememberMochiGlowState()
        Box(
          modifier = Modifier
            .weight(1f)
            .heightIn(min = 46.dp)
            .mochiPressDeform()
            .clip(MochiCapsule)
            .mochiPressGlow(glowState, MochiCapsule)
            .semantics { contentDescription = title }
            .selectable(
              selected = active,
              role = Role.Tab,
              interactionSource = remember { MutableInteractionSource() },
              indication = null,
              onClick = { select(index) },
            ),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = title,
            color = ink,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            fontSize = if (slotWidth < 50.dp) 12.sp else 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}
