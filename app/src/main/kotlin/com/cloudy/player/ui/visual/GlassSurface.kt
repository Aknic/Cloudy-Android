package com.cloudy.player.ui.visual

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle
import com.cloudy.player.ui.mochi.canScrollAny
import com.cloudy.player.ui.mochi.cloudyShortListBounce
import com.cloudy.player.ui.mochi.mochiMaterial
import com.cloudy.player.ui.mochi.rememberCloudyOverscrollEffect
import ui.feice.mochi.effect.glass.LocalMochiGlassDark
import ui.feice.mochi.effect.glass.MochiGlassSurface
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cloudy.player.data.netease.AppPreferences
import com.cloudy.player.data.netease.GlassKind

internal enum class GlassPlace(val label: String) {
  MAIN("主界面与导航"), BAR("播放栏"), MENU("菜单与浮层（含待播清单）"),
  DIALOG("对话框与设置"), ANALYSIS("分析页卡片");

  fun selected(prefs: AppPreferences) = when (this) {
    MAIN -> prefs.panelGlassKind
    BAR -> prefs.barGlassKind
    MENU -> prefs.menuGlassKind
    DIALOG -> prefs.dialogGlassKind
    ANALYSIS -> prefs.analysisGlassKind
  }

  fun select(prefs: AppPreferences, kind: GlassKind): AppPreferences {
    val p = if (kind == GlassKind.PLAIN) prefs else prefs.copy(powerSaver = false)
    return when (this) {
      MAIN -> p.copy(panelGlassKind = kind)
      BAR -> p.copy(barGlassKind = kind)
      MENU -> p.copy(menuGlassKind = kind)
      DIALOG -> p.copy(dialogGlassKind = kind)
      ANALYSIS -> p.copy(analysisGlassKind = kind)
    }
  }
}

internal data class GlassStyle(val prefs: AppPreferences, val dark: Boolean) {
  fun kind(place: GlassPlace) = if (prefs.powerSaver) GlassKind.PLAIN else place.selected(prefs)
  val previewKind: GlassKind get() {
    val kinds = GlassPlace.entries.filterNot { it == GlassPlace.ANALYSIS }.map { kind(it) }
    return when {
      GlassKind.LIQUID in kinds -> GlassKind.LIQUID
      GlassKind.FROSTED in kinds -> GlassKind.FROSTED
      else -> GlassKind.PLAIN
    }
  }
  val enabled get() = !prefs.powerSaver && GlassPlace.entries.any { kind(it) != GlassKind.PLAIN }
}

internal val LocalGlassStyle = compositionLocalOf { GlassStyle(AppPreferences(), false) }
internal val LocalBackdrop = compositionLocalOf<GlassSource?> { null }
internal val LocalWindowScene = compositionLocalOf<GlassSource?> { null }
internal val LocalWindowGlassDemand = compositionLocalOf<MutableIntState?> { null }

@Composable
internal fun DemandWindowGlass(active: Boolean) {
  val demand = LocalWindowGlassDemand.current ?: return
  DisposableEffect(active, demand) {
    if (active) {
      demand.intValue += 1
      onDispose { demand.intValue = (demand.intValue - 1).coerceAtLeast(0) }
    } else {
      onDispose {}
    }
  }
}

@Composable
internal fun GlassSurface(
  modifier: Modifier = Modifier,
  place: GlassPlace = GlassPlace.MAIN,
  corner: Dp = 18.dp,
  source: GlassSource? = LocalBackdrop.current,
  elevation: Dp = 2.dp,
  plain: Color = MaterialTheme.colorScheme.surface,
  darkGlass: Boolean = place == GlassPlace.ANALYSIS,
  seamless: Boolean = false,
  kind: GlassKind = LocalGlassStyle.current.kind(place),
  content: @Composable BoxScope.() -> Unit,
) {
  val style = LocalGlassStyle.current
  val dark = style.dark || darkGlass
  val clarity = style.prefs.glassClarity(style.dark)
  val bend = style.prefs.glassRefraction.coerceIn(0f, 1f)
  val shape = MochiRoundedRectangle(corner)
  val liquid = kind == GlassKind.LIQUID
  val glass = kind != GlassKind.PLAIN
  val bar = place == GlassPlace.BAR
  val menu = place == GlassPlace.MENU
  val frost = (menu || place == GlassPlace.DIALOG) && kind == GlassKind.FROSTED
  val tint = when {
    frost -> if (dark) Color(0xFF0E0E12) else Color(0xFFFAFAFC)
    menu -> if (dark) Color(0xFF202023) else Color(0xFFFAF9F8)
    dark -> Color(0xFF14161D)
    else -> Color(0xFFFCFCFF)
  }
  val backdrop = source?.mochi
  if (glass && backdrop != null && style.prefs.mochiGlass && !style.prefs.powerSaver) {
    val overlay = menu || place == GlassPlace.DIALOG
    val material = remember(kind, overlay, tint) { kind.mochiMaterial(overlay)?.copy(fallback = tint) }
    // The lens is a background sibling. Only its backing changes with the clarity
    // slider, leaving the measured size, hit areas and foreground colors untouched.
    val lift = if (seamless || elevation == 0.dp) 0.dp else if (bar) elevation else minOf(elevation, 8.dp)
    // A dialog is a transparent Android window. Block the unfiltered window
    // below it so only the lens sample can carry color through the menu.
    Box(modifier.shadow(lift, shape, clip = false).clip(shape)
      .then(if (overlay && source.hasText) Modifier.background(tint) else Modifier),
      propagateMinConstraints = true) {
      if (clarity > 0f) CompositionLocalProvider(LocalMochiGlassDark provides dark) {
        MochiGlassSurface(
          modifier = Modifier.matchParentSize(),
          material = material, backdrop = backdrop, cornerRadius = if (corner >= 100.dp) null else corner,
        ) {}
      }
      if (clarity < 1f) Box(Modifier.matchParentSize().background(tint.copy(alpha = (1f - clarity) * (1f - clarity))))
      CompositionLocalProvider(LocalContentColor provides
        if (place == GlassPlace.ANALYSIS) Color.White else MaterialTheme.colorScheme.onSurface) {
        content()
      }
    }
    return
  }
  val sample = glass && source != null && Build.VERSION.SDK_INT >= 31 && clarity > 0f
  // Clarity controls the backing only. The text, icons and hit targets remain opaque.
  val veil = when {
    !sample -> if (bar) 0.72f else 0.56f
    !liquid -> if (bar && source.hasText) (if (dark) 0.34f else 0.42f) else 0.18f
    source.hasText && !bar -> 0.32f
    else -> 0.05f
  }
  // Let more of the page color through a borderless toolbar at intermediate
  // settings, while keeping both endpoints of the clarity slider intact.
  val transmission = if (seamless) clarity + 0.5f * clarity * (1f - clarity) else clarity
  val plainFill = when {
    plain != MaterialTheme.colorScheme.surface -> plain
    dark && (menu || bar) -> Color(0xFF2E3444)
    dark && place == GlassPlace.DIALOG -> Color(0xFF232835)
    dark -> Color(0xFF1F2430)
    menu || bar -> Color(0xFFFFFFFF)
    place == GlassPlace.DIALOG -> Color(0xFFFFFFFF)
    else -> Color(0xFFFFFFFF)
  }
  val ink = when {
    frost && sample -> tint.copy(alpha = 1f - (if (dark) .38f else .42f) * (clarity * 2f).coerceAtMost(1f) - (clarity - .5f).coerceAtLeast(0f) * .25f)
    menu && glass -> tint.copy(alpha = 1f - menuTransmission(clarity, dark, sample))
    bar && liquid -> tint.copy(alpha = 1f - playerGlassTransmission(clarity, sample))
    glass -> tint.copy(alpha = 1f - transmission * (1f - veil))
    bar -> plainFill.copy(alpha = 0.96f)
    else -> plainFill
  }
  val rim = if (frost) Brush.linearGradient(listOf(
    Color.White.copy(if (dark) .33f else .75f), Color.White.copy(.11f),
    Color.Black.copy(.08f), Color.White.copy(.42f)
  )) else if (!glass) {
    // Plain (纯色) surfaces rely on tonal separation & soft elevation with no outer border stroke.
    null
  } else if (menu) {
    // A single quiet edge, without the bright double reflection used by the player bar.
    androidx.compose.ui.graphics.SolidColor(if (dark) Color.White.copy(.13f) else Color.Black.copy(.09f))
  } else if (liquid && !seamless && sample && Build.VERSION.SDK_INT >= 33 && corner > 0.dp) {
    // The shader draws the directional highlight. Leave a faint contour over bright backgrounds.
    Brush.linearGradient(listOf(Color.White.copy(.44f), Color.White.copy(.09f),
      Color.Black.copy(.055f), Color.White.copy(.30f)))
  } else if (liquid && !seamless) Brush.linearGradient(
    0f to Color.White.copy(if (dark) .56f else .98f),
    .36f to Color.White.copy(if (dark) .16f else .48f),
    .68f to Color.White.copy(if (dark) .05f else .18f),
    1f to Color.White.copy(if (dark) .38f else .74f),
  ) else if (glass && !seamless) Brush.linearGradient(listOf(
    Color.White.copy(if (dark) 0.32f else 0.94f),
    Color.White.copy(if (dark) 0.08f else 0.26f),
    Color.Black.copy(if (dark) 0.12f else 0.09f),
    Color.White.copy(if (dark) 0.22f else 0.62f),
  )) else null
  val plainElevation = when {
    seamless -> 0.dp
    menu || place == GlassPlace.DIALOG -> maxOf(elevation, 8.dp)
    bar -> maxOf(elevation, 6.dp)
    else -> maxOf(elevation, 2.dp)
  }
  Box(modifier.shadow(if (frost) 14.dp else if (glass) elevation else plainElevation, shape, clip = false)
    .clip(shape).then(if (rim != null) Modifier.border(if (liquid) 0.6.dp else 0.7.dp, rim, shape)
      else Modifier), propagateMinConstraints = true) {
    if (sample && Build.VERSION.SDK_INT >= 31) {
      GlassSample(source, kind, clarity, bend, corner, dark, bar, tint, menu || frost)
    }
    Box(Modifier.matchParentSize().background(ink))
    if (frost) Box(Modifier.matchParentSize().background(Brush.verticalGradient(
      0f to Color.White.copy(if (dark) .08f else .19f), .22f to Color.Transparent,
      .92f to Color.Transparent, 1f to Color.Black.copy(.045f))))
    if (liquid && !sample && !seamless && !bar && !menu) {
      Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(
        Color.White.copy((if (dark) 0.09f else 0.23f) * clarity), Color.Transparent, Color.Transparent))))
    }
    CompositionLocalProvider(LocalContentColor provides
      if (place == GlassPlace.ANALYSIS) Color.White else MaterialTheme.colorScheme.onSurface) {
      content()
    }
  }
}

// Keep every floating sheet inside the safe area and use MochiSheet spring detents
// instead of Material ModalBottomSheet. Only request window capture while open.
@Composable
internal fun FloatingGlassSheet(
  onDismiss: () -> Unit,
  record: GlassSource? = null,
  content: @Composable ColumnScope.() -> Unit,
) {
  val style = LocalGlassStyle.current
  DemandWindowGlass(style.kind(GlassPlace.MENU) != GlassKind.PLAIN)
  val scene = LocalWindowScene.current
  val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.84f
  val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Large))
  var openedOnce by remember { mutableStateOf(false) }

  LaunchedEffect(Unit) {
    sheetState.show()
    openedOnce = true
  }

  MochiSheet(
    state = sheetState,
    onDismiss = {
      if (openedOnce) onDismiss()
    },
    color = Color.Transparent,
    grabber = false,
  ) {
    GlassSurface(
      Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)
        .fillMaxWidth().heightIn(max = maxHeight).recordGlass(record),
      place = GlassPlace.MENU, source = scene, corner = 24.dp, elevation = 12.dp,
    ) {
      Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp, bottom = 6.dp)
          .size(34.dp, 4.dp).background(MaterialTheme.colorScheme.onSurface.copy(0.32f), MochiRoundedRectangle(2.dp)))
        content()
      }
    }
  }
}

@Composable
internal fun GlassMenu(expanded: Boolean, onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
  if (!expanded) return
  // All dropdown triggers live in a wrapping Box. Read that Box after placement,
  // so the dialog and its return animation use the same window coordinates.
  var anchor by remember { mutableStateOf<Rect?>(null) }
  Spacer(Modifier.size(0.dp).onGloballyPositioned { anchor = it.parentLayoutCoordinates?.boundsInWindow() })
  anchor?.let { bounds ->
    AnchoredGlassMenu(bounds, onDismissRequest, width = 218.dp) {
      val menuScroll = rememberScrollState()
      val menuOverscroll = rememberCloudyOverscrollEffect()
      Column(
        Modifier
          .fillMaxWidth()
          .cloudyShortListBounce(menuOverscroll, menuScroll::canScrollAny)
          .verticalScroll(
            menuScroll,
            flingBehavior = MochiScrollDefaults.flingBehavior(),
            overscrollEffect = menuOverscroll,
          ),
        content = content,
      )
    }
  }
}

// Bound the transmitted contrast so menu labels stay readable even over artwork.
internal fun menuTransmission(clarity: Float, dark: Boolean, sample: Boolean): Float =
  if (sample) clarity.coerceIn(0f, 1f) * (if (dark) .34f else .46f) else 0f

// Shared by the settings sample and the live player, regardless of the page behind it.
internal val PlayerGlassElevation = 13.dp

internal fun playerGlassTransmission(clarity: Float, sampled: Boolean): Float =
  clarity.coerceIn(0f, 1f) * (if (sampled) .95f else .44f)
