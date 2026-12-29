package com.cloudy.player.ui.visual

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSegmentedDefaults
import ui.feice.mochi.anim.MochiMotionTokens
import ui.feice.mochi.anim.MochiSprings
import ui.feice.mochi.effect.elastic.mochiPressDeform
import ui.feice.mochi.effect.glow.mochiPressGlow
import ui.feice.mochi.effect.glow.rememberMochiGlowState
import com.cloudy.player.ui.mochi.rememberCloudyHorizontalOverscrollEffect
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.shape.MochiCapsule
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloudy.player.data.netease.GlassKind
import com.cloudy.player.data.netease.MotionLevel
import kotlin.math.PI
import kotlin.math.cos

// Bottom scroll inset provided by CloudyApp so scrollable pages flow behind the
// floating translucent mini-player bar and only feather out into the bottom nav strip.
internal val LocalBottomContentPadding = compositionLocalOf { 0.dp }

// Leave room for artwork, both title lines and all three 48 dp buttons.
internal fun canShareBar(width: Dp, fontScale: Float) = width >= 600.dp && fontScale <= 1.3f

internal fun showSettingsTitle(width: Dp, fontScale: Float) = width >= 340.dp && fontScale <= 1.15f

// Width excludes the search row's outer padding.
internal fun stackSearchFilters(width: Dp, fontScale: Float) = width < 290.dp || fontScale > 1.3f

/**
 * Perceptually smooth cosine-eased fade curve (zero derivative at both endpoints)
 * so edge masks dissolve naturally with zero visible horizontal banding.
 */
internal fun smoothFadeAlpha(t: Float): Float {
  val x = t.coerceIn(0f, 1f)
  return (0.5f * (1f - cos(PI.toFloat() * x))).coerceIn(0f, 1f)
}

private fun smoothFadeStops(fadeOut: Boolean, steps: Int = 12): Array<Pair<Float, Color>> =
  Array(steps + 1) { idx ->
    val frac = idx.toFloat() / steps
    val eased = smoothFadeAlpha(frac)
    val alpha = if (fadeOut) 1f - eased else eased
    frac to Color.Black.copy(alpha = alpha)
  }

// Mask the scrolling layer alone with multi-stop cosine-eased gradients so there
// is no abrupt seam or visible banding above the navigation bar or below the status bar.
internal fun Modifier.fadePage(
  top: Dp? = null,
  bottom: Dp? = null,
  span: Dp = 18.dp,
  bottomSpan: Dp = span,
): Modifier =
  graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
    val topMask = top?.let {
      val y = it.toPx().coerceAtLeast(0f)
      Brush.verticalGradient(*smoothFadeStops(false), startY = y, endY = y + span.toPx().coerceAtLeast(1f))
    }
    val bottomMask = bottom?.let {
      val y = size.height - it.toPx().coerceAtLeast(0f)
      Brush.verticalGradient(*smoothFadeStops(true), startY = y - bottomSpan.toPx().coerceAtLeast(1f), endY = y)
    }
    val topSize = Size(size.width, ((top ?: 0.dp) + span).toPx().coerceIn(0f, size.height))
    val bottomSize = Size(size.width, ((bottom ?: 0.dp) + bottomSpan).toPx().coerceIn(0f, size.height))
    val bottomStart = Offset(0f, size.height - bottomSize.height)
    onDrawWithContent {
      drawContent()
      if (topMask != null) drawRect(topMask, size = topSize, blendMode = BlendMode.DstIn)
      if (bottomMask != null) drawRect(bottomMask, topLeft = bottomStart, size = bottomSize, blendMode = BlendMode.DstIn)
    }
  }

@Composable
internal fun EdgeBar(content: @Composable () -> Unit) {
  Box(Modifier.fillMaxWidth().pointerInput(Unit) {}) { content() }
}

// The two longer library labels need more space than the two-character destinations.
internal fun tabWeight(title: String, fitLabels: Boolean): Float =
  if (fitLabels) title.length + 2f else 1f

@Composable
internal fun CompactTabs(
  labels: List<String>,
  selected: Int,
  modifier: Modifier = Modifier,
  place: GlassPlace = GlassPlace.MAIN,
  fitLabels: Boolean = false,
  allowScroll: Boolean = true,
  inset: Boolean = false,
  onPlayer: Boolean = false,
  fontFor: ((Int) -> androidx.compose.ui.text.font.FontFamily?)? = null,
  onSelect: (Int) -> Unit,
) {
  if (labels.isEmpty()) return
  val style = LocalGlassStyle.current
  val prefs = style.prefs
  val track = when {
    onPlayer -> Color.White.copy(.15f)
    style.dark -> Color(0xFF39393F)
    else -> Color(0xFFE5E5EB)
  }
  // Native segments own the drag, elastic thumb and selection semantics.
  // Custom fonts, uneven labels and rows with no selection need a free-width track.
  if (!fitLabels && fontFor == null && selected in labels.indices) {
    val ink = if (onPlayer) Color.White else MaterialTheme.colorScheme.onSurface
    MochiSegmentedControl(
      selectedIndex = selected, onSelect = onSelect,
      items = remember(labels) { labels.toImmutableList() },
      modifier = modifier, colors = MochiSegmentedDefaults.colors(
        track = track, thumb = if (onPlayer) Color.White.copy(.24f) else if (style.dark) Color(0xFF606068) else Color.White,
        content = ink.copy(.86f), selectedContent = ink,
      ),
      behavior = MochiSegmentedDefaults.behavior(height = if (inset) 32.dp else 36.dp,
        segmentPadding = 6.dp, pressScale = 1.065f),
    )
    return
  }
  val motion = if (prefs.powerSaver) MotionLevel.OFF else prefs.motionLevel
  val spec = when (motion) {
    MotionLevel.OFF -> snap<Float>()
    MotionLevel.LITE -> MochiSprings.smooth(motionMillis(150, prefs.motionSpeed))
    MotionLevel.FULL -> MochiMotionTokens.Control.atSpeed(prefs.motionSpeed)
  }
  val colors = MaterialTheme.colorScheme
  val weights = remember(labels, fitLabels) { labels.map { tabWeight(it, fitLabels) } }
  val total = weights.sum()
  val index = selected.coerceIn(labels.indices)
  val start by animateFloatAsState(weights.take(index).sum() / total, spec, label = "tab start")
  val span by animateFloatAsState(weights[index] / total, spec, label = "tab width")
  val minWidth = if (fitLabels) (total * 12.8f * LocalDensity.current.fontScale).dp else 0.dp
  val rowHeight = if (inset) 32.dp else 36.dp
  val trackMod = Modifier.clip(MochiCapsule).background(track)
  BoxWithConstraints(modifier.heightIn(min = rowHeight).then(trackMod), contentAlignment = Alignment.CenterStart) {
    val viewport = maxWidth
    val width = if (allowScroll) maxOf(viewport, minWidth) else viewport
    val scroll = androidx.compose.foundation.rememberScrollState()
    val chipOverscroll = rememberCloudyHorizontalOverscrollEffect()
    val strip = if (width > viewport) Modifier.horizontalScroll(scroll, overscrollEffect = chipOverscroll) else Modifier
    val unit = width / total
    Box(strip) {
      Box(Modifier.width(width), contentAlignment = Alignment.CenterStart) {
        if (selected in labels.indices) {
          val pillFill = if (style.dark) Color(0xFF606068) else Color.White
          Box(Modifier.offset { IntOffset((width.toPx() * start).roundToInt(), 0) }
            .width(width * span).height(rowHeight - 6.dp)
            .padding(horizontal = 3.dp).clip(MochiCapsule).background(pillFill))
        }
        Row(Modifier.fillMaxWidth().selectableGroup()) {
          labels.forEachIndexed { i, title ->
            val active = selected == i
            val cell = unit * weights[i]
            val ink = when {
              onPlayer -> Color.White.copy(if (active) 1f else 0.72f)
              active -> colors.onSurface
              else -> colors.onSurface.copy(0.80f)
            }
            Box(
              Modifier.weight(weights[i]).heightIn(min = rowHeight).clip(MochiCapsule)
                .mochiPressDeform()
                .selectable(selected = active, role = Role.Tab, interactionSource = remember { MutableInteractionSource() },
                  indication = null, onClick = { onSelect(i) }),
              contentAlignment = Alignment.Center,
            ) {
              Text(title, color = ink, fontFamily = fontFor?.invoke(i), fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                fontSize = if (inset || cell < 50.dp) 12.sp else 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
          }
        }
      }
    }
  }
}

internal val HeartRed = Color(0xFFEF4056)

/**
 * Borderless single-select tab bar matching the docked bottom navigation bar's
 * visual style and Mochi spring pill sliding, elastic stretch, and press
 * deformation/glow physics.
 */
@Composable
internal fun SingleChoiceChips(
  labels: List<String>,
  selected: Int,
  modifier: Modifier = Modifier,
  contentPadding: PaddingValues = PaddingValues(0.dp),
  spacing: Dp = 8.dp,
  wrap: Boolean = false,
  onPlayer: Boolean = false,
  iconFor: ((Int) -> ImageVector?)? = null,
  onSelect: (Int) -> Unit,
) {
  if (labels.isEmpty()) return
  val style = LocalGlassStyle.current
  val prefs = style.prefs
  val plainMode = style.kind(GlassPlace.MAIN) == GlassKind.PLAIN
  val motion = if (prefs.powerSaver) MotionLevel.OFF else prefs.motionLevel
  val springSpec: AnimationSpec<Float> = when (motion) {
    MotionLevel.OFF -> snap()
    MotionLevel.LITE -> MochiSprings.smooth(motionMillis(160, prefs.motionSpeed))
    MotionLevel.FULL -> MochiMotionTokens.Control.atSpeed(prefs.motionSpeed)
  }
  val colorSpec: AnimationSpec<Color> = when (motion) {
    MotionLevel.OFF -> snap()
    MotionLevel.LITE -> MochiSprings.smooth(motionMillis(160, prefs.motionSpeed))
    MotionLevel.FULL -> MochiSprings.smooth(motionMillis(240, prefs.motionSpeed))
  }
  val colors = MaterialTheme.colorScheme
  val density = LocalDensity.current
  val hasSelection = selected in labels.indices
  val safeIndex = selected.coerceIn(labels.indices)
  val pillAlpha by animateFloatAsState(if (hasSelection) 1f else 0f, springSpec, label = "choicePillAlpha")

  val pillFill = when {
    onPlayer -> Color.White.copy(alpha = 0.22f)
    style.dark -> Color.White.copy(alpha = if (plainMode) 0.24f else 0.20f)
    plainMode -> Color(0xFFD2DAE9)
    else -> colors.surface.copy(alpha = 0.72f)
  }

  val itemBounds = remember(labels) { mutableStateMapOf<Int, Pair<Float, Float>>() }
  val pillLeft = remember(labels) { Animatable(0f) }
  val pillWidth = remember(labels) { Animatable(0f) }
  var pillReady by remember(labels) { mutableStateOf(false) }

  val targetBounds = itemBounds[safeIndex]
  LaunchedEffect(safeIndex, targetBounds, motion, prefs.motionSpeed) {
    val (left, width) = targetBounds ?: return@LaunchedEffect
    if (!pillReady || motion == MotionLevel.OFF) {
      pillLeft.snapTo(left)
      pillWidth.snapTo(width)
      pillReady = true
    } else {
      launch { pillLeft.animateTo(left, springSpec) }
      launch { pillWidth.animateTo(width, springSpec) }
    }
  }

  val travelStretch = if (motion == MotionLevel.FULL && pillReady && targetBounds != null && pillWidth.value > 1f) {
    (abs(targetBounds.first - pillLeft.value) / (pillWidth.value * 2.4f)).coerceIn(0f, 0.16f)
  } else 0f

  BoxWithConstraints(
    modifier = modifier
      .padding(contentPadding)
      .heightIn(min = 42.dp),
    contentAlignment = Alignment.CenterStart,
  ) {
    val fontScale = density.fontScale.coerceAtLeast(1f)
    val estimatedMinWidth = labels.sumOf { (it.length * 13.5 * fontScale + 22.0) }.dp
    val distributeEvenly = constraints.hasBoundedWidth && maxWidth >= 180.dp && estimatedMinWidth <= maxWidth
    val scrollState = androidx.compose.foundation.rememberScrollState()

    LaunchedEffect(safeIndex, targetBounds, distributeEvenly) {
      if (!distributeEvenly && targetBounds != null && scrollState.maxValue > 0) {
        val center = targetBounds.first + targetBounds.second * 0.5f
        val viewportPx = with(density) { maxWidth.toPx() }
        val desired = (center - viewportPx * 0.5f).roundToInt().coerceIn(0, scrollState.maxValue)
        if (motion == MotionLevel.OFF) scrollState.scrollTo(desired) else scrollState.animateScrollTo(desired)
      }
    }

    val chipOverscroll = rememberCloudyHorizontalOverscrollEffect()
    val containerMod = if (distributeEvenly) {
      Modifier.width(maxWidth)
    } else {
      Modifier.horizontalScroll(
        scrollState,
        flingBehavior = MochiScrollDefaults.flingBehavior(),
        overscrollEffect = chipOverscroll,
      )
    }

    Box(containerMod, contentAlignment = Alignment.CenterStart) {
      if (pillReady && pillAlpha > 0.01f && pillWidth.value > 1f) {
        val pillWidthDp = with(density) { pillWidth.value.toDp() }
        val pillPad = if (distributeEvenly && pillWidthDp >= 72.dp) 4.dp else 2.dp
        Box(
          Modifier
            .offset { IntOffset(pillLeft.value.roundToInt(), 0) }
            .width(pillWidthDp)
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

      Row(
        modifier = Modifier
          .then(if (distributeEvenly) Modifier.fillMaxWidth() else Modifier)
          .selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        labels.forEachIndexed { index, title ->
          val active = selected == index
          val targetInk = when {
            onPlayer -> Color.White.copy(alpha = if (active) 1f else 0.72f)
            active -> lerp(colors.primary, if (style.dark) Color.White else colors.onSurface, 0.20f)
            else -> colors.onSurface.copy(alpha = 0.80f)
          }
          val ink by animateColorAsState(targetInk, colorSpec, label = "choiceInk_$index")
          val glowState = rememberMochiGlowState()
          val itemWeightMod = if (distributeEvenly) Modifier.weight(tabWeight(title, fitLabels = true)) else Modifier
          Box(
            modifier = Modifier
              .then(itemWeightMod)
              .heightIn(min = 42.dp)
              .onGloballyPositioned { coords ->
                itemBounds[index] = coords.positionInParent().x to coords.size.width.toFloat()
              }
              .mochiPressDeform()
              .clip(MochiCapsule)
              .mochiPressGlow(glowState, MochiCapsule)
              .selectable(
                selected = active,
                role = Role.Tab,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onSelect(index) },
              )
              .padding(horizontal = if (distributeEvenly) 4.dp else 12.dp),
            contentAlignment = Alignment.Center,
          ) {
            Text(
              text = title,
              color = ink,
              fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
              fontSize = 13.sp,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }
  }
}

@Composable
internal fun ActionPill(
  icon: ImageVector,
  label: String,
  modifier: Modifier = Modifier,
  description: String = label,
  emphasized: Boolean = false,
  enabled: Boolean = true,
  marked: Boolean = false,
  heart: Boolean = false,
  compact: Boolean = false,
  onClick: () -> Unit,
) {
  val style = LocalGlassStyle.current
  val plainMode = style.kind(GlassPlace.MAIN) == GlassKind.PLAIN
  val colors = MaterialTheme.colorScheme
  val ink = when {
    !enabled -> colors.onSurface.copy(0.4f)
    heart -> HeartRed
    emphasized -> colors.onPrimary
    marked -> colors.primary
    else -> colors.onSurface
  }
  val fill = when {
    enabled && emphasized -> colors.primary
    plainMode -> if (style.dark) Color(0xFF303647) else Color(0xFFD4DBE9)
    else -> colors.onSurface.copy(.065f)
  }
  val glowState = rememberMochiGlowState()
  Box(modifier.heightIn(min = 46.dp).mochiPressDeform().clip(MochiCapsule)
    .mochiPressGlow(glowState, MochiCapsule)
    .clickable(enabled = enabled, role = Role.Button, indication = null,
      interactionSource = remember { MutableInteractionSource() }, onClick = onClick),
    contentAlignment = Alignment.Center, propagateMinConstraints = true) {
    Box(Modifier.padding(vertical = 3.dp).clip(MochiCapsule)
      .background(fill),
      contentAlignment = Alignment.Center, propagateMinConstraints = true) {
      Row(Modifier.padding(horizontal = if (label.isEmpty()) 10.dp else if (compact) 4.dp else 10.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, description.takeIf { it != label || label.isEmpty() }, Modifier.size(if (compact) 16.dp else 18.dp), tint = ink)
        if (label.isNotEmpty()) Text(label, color = ink, fontSize = if (compact) 12.sp else 13.sp,
          fontWeight = if (emphasized) FontWeight.Bold else FontWeight.SemiBold,
          maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
    }
  }
}
