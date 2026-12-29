package com.cloudy.player.ui.visual

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import ui.feice.mochi.shape.MochiRoundedRectangle
import kotlin.math.abs
import kotlin.math.roundToInt

private val DockedNavLabels = listOf("发现", "搜索", "我的")
private val DockedNavIcons = listOf(
  Icons.Rounded.Explore,
  Icons.Rounded.Search,
  Icons.Rounded.LibraryMusic,
)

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

/**
 * Adaptive left side navigation rail for unfolded foldables (~1.20:1), dual-screen (~1.55:1),
 * tablets (~1.60:1), and landscape proportions:
 * - Top: "Cloudy" brand mark
 * - Upper-middle: 3 vertically stacked navigation pills (发现 / 搜索 / 我的) with Mochi spring indicator
 * - Bottom: pinned "设置" action button with anchor tracking for GrowPanelOverlay
 */
@Composable
internal fun SideNavigationRail(
  selected: Int,
  settingsSelected: Boolean,
  railWidth: Dp,
  onSelectTab: (Int) -> Unit,
  onOpenSettings: (Rect?) -> Unit,
  modifier: Modifier = Modifier,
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
  val hasSelection = !settingsSelected && selected in DockedNavLabels.indices
  val targetIndex = selected.coerceIn(DockedNavLabels.indices).toFloat()
  val animatedIndex by animateFloatAsState(targetIndex, springSpec, label = "railNavIndex")
  val pillAlpha by animateFloatAsState(if (hasSelection) 1f else 0f, springSpec, label = "railNavPillAlpha")
  val travelStretch = if (motion == MotionLevel.FULL) (abs(targetIndex - animatedIndex) * 0.14f).coerceIn(0f, 0.16f) else 0f

  val railBg = when {
    plainMode -> colors.surfaceVariant.copy(alpha = if (style.dark) 0.56f else 0.58f)
    style.dark -> Color.Black.copy(alpha = 0.22f)
    else -> Color.White.copy(alpha = 0.34f)
  }
  val dividerColor = colors.onSurface.copy(alpha = if (style.dark) 0.14f else 0.10f)
  val pillFill = when {
    style.dark -> Color.White.copy(alpha = if (plainMode) 0.24f else 0.20f)
    plainMode -> Color(0xFFD2DAE9)
    else -> colors.surface.copy(alpha = 0.78f)
  }
  val pillShape = MochiRoundedRectangle(18.dp)
  val settingsRef = remember { BoundsRef() }

  Row(
    modifier = modifier
      .width(railWidth)
      .fillMaxHeight()
      .background(railBg)
      .testTag("sideNavigationRail"),
  ) {
    BoxWithConstraints(
      modifier = Modifier
        .weight(1f)
        .fillMaxHeight()
        .statusBarsPadding()
        .navigationBarsPadding()
        .padding(horizontal = 10.dp, vertical = 14.dp),
    ) {
      val compactHeight = maxHeight < 420.dp
      val slotHeight = if (compactHeight) 48.dp else 56.dp
      val slotGap = if (compactHeight) 6.dp else 10.dp
      val step = slotHeight + slotGap

      Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        val useRowBrand = railWidth >= 118.dp
        CloudyBrandLockup(
          iconSize = when {
            railWidth >= 134.dp -> 25.dp
            useRowBrand -> 22.dp
            else -> 26.dp
          },
          textSize = when {
            railWidth >= 134.dp -> 28.sp
            useRowBrand -> 25.sp
            else -> 22.sp
          },
          spacing = if (useRowBrand) 6.dp else 2.dp,
          stacked = !useRowBrand,
          textColor = colors.onSurface,
        )
        Spacer(Modifier.height(if (compactHeight) 14.dp else 22.dp))

        Box(
          modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
        ) {
          if (pillAlpha > 0.01f) {
            Box(
              Modifier
                .offset { IntOffset(0, (step.toPx() * animatedIndex).roundToInt()) }
                .fillMaxWidth()
                .height(slotHeight)
                .graphicsLayer {
                  alpha = pillAlpha
                  scaleY = 1f + travelStretch
                  scaleX = 1f - travelStretch * 0.25f
                }
                .clip(pillShape)
                .background(pillFill),
            )
          }

          Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(slotGap),
          ) {
            DockedNavLabels.forEachIndexed { index, title ->
              val active = !settingsSelected && selected == index
              val targetInk = if (active) {
                lerp(colors.primary, if (style.dark) Color.White else colors.onSurface, 0.18f)
              } else {
                colors.onSurface.copy(alpha = 0.78f)
              }
              val ink by animateColorAsState(targetInk, colorSpec, label = "railInk_$index")
              val glowState = rememberMochiGlowState()
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(slotHeight)
                  .mochiPressDeform()
                  .clip(pillShape)
                  .mochiPressGlow(glowState, pillShape)
                  .semantics { contentDescription = title }
                  .selectable(
                    selected = active,
                    role = Role.Tab,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { onSelectTab(index) },
                  ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
              ) {
                Icon(
                  imageVector = DockedNavIcons[index],
                  contentDescription = null,
                  tint = ink,
                  modifier = Modifier.size(if (compactHeight) 20.dp else 22.dp),
                )
                Spacer(Modifier.height(2.dp))
                Text(
                  text = title,
                  color = ink,
                  fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                  fontSize = 11.sp,
                  maxLines = 1,
                )
              }
            }
          }
        }

        Spacer(Modifier.weight(1f))

        val settingsInk by animateColorAsState(
          targetValue = if (settingsSelected) {
            lerp(colors.primary, if (style.dark) Color.White else colors.onSurface, 0.18f)
          } else {
            colors.onSurface.copy(alpha = 0.78f)
          },
          animationSpec = colorSpec,
          label = "railSettingsInk",
        )
        val settingsGlow = rememberMochiGlowState()
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .height(slotHeight)
            .onGloballyPositioned { settingsRef.rect = it.boundsInWindow() }
            .mochiPressDeform()
            .clip(pillShape)
            .background(if (settingsSelected) pillFill else Color.Transparent)
            .mochiPressGlow(settingsGlow, pillShape)
            .semantics { contentDescription = "设置" }
            .clickable(
              role = Role.Button,
              interactionSource = remember { MutableInteractionSource() },
              indication = null,
              onClick = { onOpenSettings(settingsRef.rect) },
            ),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.Center,
        ) {
          Icon(
            imageVector = Icons.Rounded.Settings,
            contentDescription = null,
            tint = settingsInk,
            modifier = Modifier.size(if (compactHeight) 20.dp else 22.dp),
          )
          Spacer(Modifier.height(2.dp))
          Text(
            text = "设置",
            color = settingsInk,
            fontWeight = if (settingsSelected) FontWeight.Bold else FontWeight.Medium,
            fontSize = 11.sp,
            maxLines = 1,
          )
        }
      }
    }
    Box(
      Modifier
        .width(1.dp)
        .fillMaxHeight()
        .background(dividerColor),
    )
  }
}
