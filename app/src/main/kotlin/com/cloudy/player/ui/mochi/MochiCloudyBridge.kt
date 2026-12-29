package com.cloudy.player.ui.mochi

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.cloudy.player.data.netease.AppPreferences
import com.cloudy.player.data.netease.GlassKind
import com.cloudy.player.data.netease.MotionLevel
import kotlin.math.abs
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.effect.overscroll.MochiOverscrollEffect
import ui.feice.mochi.effect.overscroll.MochiOverscrollSpec
import ui.feice.mochi.effect.overscroll.rememberMochiOverscrollEffect
import ui.feice.mochi.effect.scroll.mochiScrollIndicator
import ui.feice.mochi.effect.scroll.mochiVelocityBlur
import ui.feice.mochi.effect.symbol.MochiSymbol
import ui.feice.mochi.theme.MochiColorScheme
import ui.feice.mochi.theme.MochiGlass
import ui.feice.mochi.theme.MochiGlassStyle
import ui.feice.mochi.theme.MochiMaterials

internal val LocalMochiToastState = compositionLocalOf<MochiToastState?> { null }

internal val LocalCloudyOverscrollSpec = compositionLocalOf {
  // Mochi's OffsetOverscrollEffect requires dampingRatio >= 1.0f (critically damped):
  // underdamped springs overshoot past 0 into the opposite sign, causing subsequent
  // reverse scrolls from the edge to be swallowed as same-sign overscroll stretches.
  MochiOverscrollSpec(rubberBand = 0.72f, stiffness = 200f, dampingRatio = 1.0f)
}

internal val LocalCloudyHorizontalOverscrollSpec = compositionLocalOf {
  // Horizontal edge overscroll uses lower rubberBand + higher stiffness so accidental
  // sideways nudges feel firm and settle swiftly without hijacking vertical scroll intent.
  MochiOverscrollSpec(rubberBand = 0.42f, stiffness = 260f, dampingRatio = 1.0f)
}

internal fun cloudyOverscrollSpec(prefs: AppPreferences): MochiOverscrollSpec {
  if (prefs.powerSaver || prefs.motionLevel == MotionLevel.OFF) {
    return MochiOverscrollSpec(rubberBand = 0.35f, stiffness = 360f, dampingRatio = 1.0f)
  }
  val speed = prefs.motionSpeed.coerceIn(0.5f, 2f)
  return when (prefs.motionLevel) {
    MotionLevel.LITE -> MochiOverscrollSpec(
      rubberBand = 0.58f,
      stiffness = 260f * speed,
      dampingRatio = 1.0f,
    )
    MotionLevel.FULL -> MochiOverscrollSpec(
      rubberBand = 0.72f,
      stiffness = 200f * speed,
      dampingRatio = 1.0f,
    )
    MotionLevel.OFF -> MochiOverscrollSpec(rubberBand = 0.35f, stiffness = 360f, dampingRatio = 1.0f)
  }
}

internal fun cloudyHorizontalOverscrollSpec(prefs: AppPreferences): MochiOverscrollSpec {
  if (prefs.powerSaver || prefs.motionLevel == MotionLevel.OFF) {
    return MochiOverscrollSpec(rubberBand = 0.22f, stiffness = 380f, dampingRatio = 1.0f)
  }
  val speed = prefs.motionSpeed.coerceIn(0.5f, 2f)
  return when (prefs.motionLevel) {
    MotionLevel.LITE -> MochiOverscrollSpec(
      rubberBand = 0.34f,
      stiffness = 300f * speed,
      dampingRatio = 1.0f,
    )
    MotionLevel.FULL -> MochiOverscrollSpec(
      rubberBand = 0.42f,
      stiffness = 260f * speed,
      dampingRatio = 1.0f,
    )
    MotionLevel.OFF -> MochiOverscrollSpec(rubberBand = 0.22f, stiffness = 380f, dampingRatio = 1.0f)
  }
}

@Composable
internal fun rememberCloudyOverscrollEffect(): MochiOverscrollEffect =
  rememberMochiOverscrollEffect(LocalCloudyOverscrollSpec.current)

@Composable
internal fun rememberCloudyHorizontalOverscrollEffect(): MochiOverscrollEffect =
  rememberMochiOverscrollEffect(LocalCloudyHorizontalOverscrollSpec.current)

internal const val DIRECTION_UNDECIDED = 0
internal const val DIRECTION_VERTICAL_LOCK = 1
internal const val DIRECTION_HORIZONTAL_ALLOW = 2

private val LocalBaseViewConfiguration = compositionLocalOf<ViewConfiguration?> { null }

/**
 * Raises [ViewConfiguration.touchSlop] exclusively for a horizontal scroll container
 * (`HorizontalPager` or `LazyRow`) so vertical scrolling (`1.0x` slop) ALWAYS wins the
 * gesture race on vertical and diagonal thumb swipes with zero recompositions or Final-pass
 * cancellations. Pair with [RestoreTouchSlop] inside the container's children.
 */
@Composable
internal fun HorizontalScrollTouchSlop(
  multiplier: Float = 2.5f,
  content: @Composable () -> Unit,
) {
  val current = LocalViewConfiguration.current
  val base = LocalBaseViewConfiguration.current ?: current
  val scaled = remember(base, multiplier) {
    object : ViewConfiguration by base {
      override val touchSlop: Float
        get() = base.touchSlop * multiplier
    }
  }
  CompositionLocalProvider(
    LocalBaseViewConfiguration provides base,
    LocalViewConfiguration provides scaled,
    content = content,
  )
}

/** Restores the original 1.0x [ViewConfiguration.touchSlop] for children inside [HorizontalScrollTouchSlop]. */
@Composable
internal fun RestoreTouchSlop(content: @Composable () -> Unit) {
  val base = LocalBaseViewConfiguration.current
  if (base != null) {
    CompositionLocalProvider(LocalViewConfiguration provides base, content = content)
  } else {
    content()
  }
}

/**
 * Classifies an in-progress touch drag with strict vertical scroll priority.
 * Any diagonal gesture with a noticeable vertical component locks to vertical so parent
 * horizontal pagers / edge overscroll never hijack natural single-handed thumb scrolling.
 */
internal fun classifyDirectionalScroll(
  absX: Float,
  absY: Float,
  touchSlop: Float,
  isEdgeDrag: Boolean,
  horizontalRatio: Float = 2.1f,
  edgeRatio: Float = 2.8f,
  horizontalSlopMultiplier: Float = 1.0f,
): Int {
  val slop = touchSlop.coerceAtLeast(1f)
  val hSlop = slop * horizontalSlopMultiplier.coerceAtLeast(1f)
  val reqRatio = if (isEdgeDrag) edgeRatio else horizontalRatio
  // When guarding a parent HorizontalPager with an elevated horizontal touchSlop (e.g. 2.5x),
  // wait until absY exceeds 1.15 * baseSlop (after child vertical lists already won at 1.0 * baseSlop)
  // or absX approaches the pager's elevated slop (0.86 * hSlop), so consuming in Main pass never
  // cancels a child LazyColumn's Final-pass check on diagonal swipes.
  val minY = if (horizontalSlopMultiplier > 1.05f) slop * 1.15f else slop * 0.85f
  val guardX = if (horizontalSlopMultiplier > 1.05f) hSlop * 0.86f else slop * 0.70f
  if (absY >= minY && absX < absY * reqRatio) {
    return DIRECTION_VERTICAL_LOCK
  }
  if (absX >= guardX && absX < absY * reqRatio) {
    return DIRECTION_VERTICAL_LOCK
  }
  val minX = if (isEdgeDrag) hSlop * 1.15f else hSlop * 1.02f
  if (absX >= minX && absX >= absY * reqRatio) {
    return DIRECTION_HORIZONTAL_ALLOW
  }
  return DIRECTION_UNDECIDED
}

/**
 * Placed on direct children of a parent [androidx.compose.foundation.pager.HorizontalPager]
 * wrapped in [HorizontalScrollTouchSlop]. Guards non-scrollable regions and ultra-shallow
 * edge diagonals without ever interfering with inner vertical lists.
 */
internal fun Modifier.preferVerticalScrollOverHorizontal(
  key: Any? = Unit,
  pagerSlopMultiplier: Float = 2.5f,
  horizontalRatio: Float = 2.1f,
  edgeRatio: Float = 2.8f,
  isEdgeDrag: (dx: Float) -> Boolean = { false },
): Modifier = pointerInput(key, pagerSlopMultiplier, horizontalRatio, edgeRatio) {
  awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
    val pointerId = down.id
    val slop = viewConfiguration.touchSlop
    var totalDx = 0f
    var totalDy = 0f
    var lock = DIRECTION_UNDECIDED
    while (true) {
      val event = awaitPointerEvent(PointerEventPass.Main)
      val change = event.changes.firstOrNull { it.id == pointerId } ?: break
      if (!change.pressed) break
      if (change.isConsumed) {
        lock = DIRECTION_VERTICAL_LOCK
        continue
      }
      val delta = change.positionChange()
      totalDx += delta.x
      totalDy += delta.y
      if (lock == DIRECTION_UNDECIDED) {
        lock = classifyDirectionalScroll(
          absX = abs(totalDx),
          absY = abs(totalDy),
          touchSlop = slop,
          isEdgeDrag = isEdgeDrag(totalDx),
          horizontalRatio = horizontalRatio,
          edgeRatio = edgeRatio,
          horizontalSlopMultiplier = pagerSlopMultiplier,
        )
      }
      if (lock == DIRECTION_VERTICAL_LOCK) {
        change.consume()
      }
    }
  }
}

/**
 * Ensures even short / non-scrollable containers (where Compose's ScrollableNode
 * skips dispatching overscroll because `!canScrollForward && !canScrollBackward`)
 * still route edge drags & flings into [overscroll] so every screen gives tactile
 * elastic rubber-band feedback. When [canScroll] is true, this is a no-op and lets
 * Compose's native overscroll wiring drive [overscroll] without double-bounce.
 */
internal fun Modifier.cloudyShortListBounce(
  overscroll: MochiOverscrollEffect,
  canScroll: () -> Boolean,
  vertical: Boolean = true,
  allowPositive: Boolean = true,
): Modifier = composed {
  val connection = remember(overscroll, vertical, allowPositive) {
    object : NestedScrollConnection {
      override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (canScroll() || !overscroll.isInProgress) return Offset.Zero
        val axis = if (vertical) Offset(0f, available.y) else Offset(available.x, 0f)
        if (axis == Offset.Zero) return Offset.Zero
        val current = if (vertical) overscroll.offset.y else overscroll.offset.x
        val delta = if (vertical) axis.y else axis.x
        if (current != 0f && ((current > 0f && delta < 0f) || (current < 0f && delta > 0f))) {
          return overscroll.applyToScroll(axis, source) { Offset.Zero }
        }
        return Offset.Zero
      }

      override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (canScroll() || source != NestedScrollSource.UserInput) return Offset.Zero
        val axis = if (vertical) Offset(0f, available.y) else Offset(available.x, 0f)
        if (axis == Offset.Zero) return Offset.Zero
        if (vertical && !allowPositive && axis.y > 0f && overscroll.offset.y <= 0f) return Offset.Zero
        return overscroll.applyToScroll(axis, source) { Offset.Zero }
      }

      override suspend fun onPreFling(available: Velocity): Velocity {
        if (canScroll()) return Velocity.Zero
        val axisVel = if (vertical) Velocity(0f, available.y) else Velocity(available.x, 0f)
        if (vertical && !allowPositive && axisVel.y > 0f && overscroll.offset.y <= 0f) return Velocity.Zero
        if (overscroll.isInProgress || axisVel != Velocity.Zero) {
          overscroll.applyToFling(axisVel) { Velocity.Zero }
          return axisVel
        }
        return Velocity.Zero
      }
    }
  }
  this.nestedScroll(connection)
}

internal fun LazyListState.canScrollAny(): Boolean = canScrollForward || canScrollBackward
internal fun LazyGridState.canScrollAny(): Boolean = canScrollForward || canScrollBackward
internal fun ScrollState.canScrollAny(): Boolean = maxValue > 0

/**
 * Maps Cloudy's live Material 3 [ColorScheme] (including cover-tinted accents,
 * dark/light theme, and plain-contrast palettes) into [MochiColorScheme] so
 * every Mochi control blends seamlessly into Cloudy's original visual design.
 */
internal fun ColorScheme.toMochiColorScheme(dark: Boolean): MochiColorScheme = MochiColorScheme(
  isDark = dark,
  primary = primary,
  onPrimary = onPrimary,
  primaryContainer = primaryContainer,
  onPrimaryContainer = onPrimaryContainer,
  inversePrimary = inversePrimary,
  secondary = secondary,
  onSecondary = onSecondary,
  secondaryContainer = secondaryContainer,
  onSecondaryContainer = onSecondaryContainer,
  tertiary = tertiary,
  onTertiary = onTertiary,
  tertiaryContainer = tertiaryContainer,
  onTertiaryContainer = onTertiaryContainer,
  background = background,
  onBackground = onBackground,
  surface = surface,
  onSurface = onSurface,
  surfaceVariant = surfaceVariant,
  onSurfaceVariant = onSurfaceVariant,
  surfaceTint = surfaceTint,
  inverseSurface = inverseSurface,
  inverseOnSurface = inverseOnSurface,
  error = error,
  onError = onError,
  errorContainer = errorContainer,
  onErrorContainer = onErrorContainer,
  outline = outline,
  outlineVariant = outlineVariant,
  scrim = scrim,
  shadow = Color.Black,
  surfaceBright = surfaceBright,
  surfaceDim = surfaceDim,
  surfaceContainerLowest = surfaceContainerLowest,
  surfaceContainerLow = surfaceContainerLow,
  surfaceContainer = surfaceContainer,
  surfaceContainerHigh = surfaceContainerHigh,
  surfaceContainerHighest = surfaceContainerHighest,
)

internal fun GlassKind.mochiMaterial(overlay: Boolean = false): MochiGlass? = when (this) {
  GlassKind.PLAIN -> null
  GlassKind.FROSTED -> MochiGlass(style = MochiGlassStyle.Frosted)
  GlassKind.LIQUID -> MochiGlass(style = if (overlay) MochiGlassStyle.Thick else MochiGlassStyle.Regular)
}

internal fun cloudyMochiMaterials(prefs: AppPreferences): MochiMaterials {
  if (prefs.powerSaver || !prefs.mochiGlass) return MochiMaterials(scrollEdge = null)
  return MochiMaterials(
    bar = prefs.barGlassKind.mochiMaterial(),
    control = prefs.panelGlassKind.mochiMaterial(),
    menu = prefs.menuGlassKind.mochiMaterial(overlay = true),
    alert = prefs.dialogGlassKind.mochiMaterial(overlay = true),
    sheet = prefs.menuGlassKind.mochiMaterial(overlay = true),
    scrollEdge = null,
  )
}

internal fun Modifier.mochiListBehavior(state: LazyListState, velocityBlur: Boolean): Modifier =
  this
    .mochiScrollIndicator(state = state)
    .then(if (velocityBlur) Modifier.mochiVelocityBlur(state = state, enabled = true) else Modifier)

internal fun Modifier.mochiGridBehavior(state: LazyGridState): Modifier =
  this.mochiScrollIndicator(state = state)

internal fun MochiToastState.cloudyNotice(message: String) {
  val failed = listOf("失败", "无法", "不可用", "错误").any { it in message }
  val symbol = when {
    failed -> Icons.Rounded.ErrorOutline
    "复制" in message -> Icons.Rounded.ContentCopy
    message.startsWith("已") || "成功" in message -> Icons.Rounded.CheckCircle
    else -> Icons.Rounded.Info
  }
  show(title = message, durationMillis = if (failed) 3600L else 2200L,
    icon = { tint -> MochiSymbol(symbol, null, size = 20.dp, tint = tint) })
}
