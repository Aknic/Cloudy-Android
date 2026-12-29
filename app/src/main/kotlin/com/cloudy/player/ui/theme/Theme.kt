package com.cloudy.player.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import com.cloudy.player.data.netease.MotionLevel
import kotlin.math.hypot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.cloudy.player.data.netease.AccentSource
import com.cloudy.player.data.netease.AppPreferences
import com.cloudy.player.data.netease.GlassKind
import com.cloudy.player.data.netease.ThemePreference
import com.cloudy.player.ui.mochi.LocalCloudyHorizontalOverscrollSpec
import com.cloudy.player.ui.mochi.LocalCloudyOverscrollSpec
import com.cloudy.player.ui.mochi.cloudyHorizontalOverscrollSpec
import com.cloudy.player.ui.mochi.cloudyMochiMaterials
import com.cloudy.player.ui.mochi.cloudyOverscrollSpec
import com.cloudy.player.ui.mochi.toMochiColorScheme
import ui.feice.mochi.anim.LocalMochiReduceMotion
import ui.feice.mochi.effect.overscroll.ProvideMochiOverscroll
import ui.feice.mochi.icons.MochiLucide
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.ProvideMochiIcons

val CloudyCoral = Color(0xFFE0606A)

@Composable
fun CloudyTheme(
  prefs: AppPreferences = AppPreferences(),
  coverPalette: List<Color> = emptyList(),
  content: @Composable () -> Unit,
) {
  val darkTheme = when (prefs.theme) {
    ThemePreference.SYSTEM -> isSystemInDarkTheme()
    ThemePreference.DARK -> true
    ThemePreference.LIGHT -> false
  }

  val rawAccent = when (prefs.accentSource) {
    AccentSource.PRESET -> prefs.accentPreset.color
    AccentSource.COVER -> coverPalette.getOrNull(1) ?: coverPalette.firstOrNull() ?: prefs.accentPreset.color
    AccentSource.SYSTEM_DYNAMIC -> prefs.accentPreset.color
  }
  val duration = if (prefs.motionLevel == MotionLevel.OFF || prefs.powerSaver) 0 else 340
  // A theme reveal already animates the old frame. Install a complete
  // palette underneath it, while still easing track-to-track color changes.
  val accent = key(darkTheme) {
    animateColorAsState(
      remember(rawAccent, darkTheme) { adaptAccentForTheme(rawAccent, darkTheme) },
      tween(duration), label = "accent",
    ).value
  }
  val plainContrast = prefs.powerSaver || (prefs.panelGlassKind == GlassKind.PLAIN && prefs.dialogGlassKind == GlassKind.PLAIN)
  val baseBg = when {
    darkTheme && plainContrast -> Color(0xFF0C0E13)
    darkTheme -> Color(0xFF141416)
    plainContrast -> Color(0xFFE7EAF2)
    else -> Color.White
  }
  val pane = when {
    darkTheme && plainContrast -> Color(0xFF242936)
    darkTheme -> Color(0xFF232327)
    plainContrast -> Color(0xFFFFFFFF)
    else -> Color(0xFFF6F6F8)
  }
  val side = when {
    darkTheme && plainContrast -> Color(0xFF1D222D)
    darkTheme -> Color(0xFF1C1C1F)
    plainContrast -> Color(0xFFDCE1EC)
    else -> Color(0xFFF4F4F6)
  }
  val ink = if (darkTheme) Color(0xFFF5F5F7) else Color(0xFF1D1D1F)
  val muted = if (darkTheme) Color(0xFFA2A2AC) else Color(0xFF5D606B)
  val tint = when {
    prefs.mainCoverTint && !prefs.powerSaver && coverPalette.isNotEmpty() -> coverPalette.first()
    prefs.themeTintSurface -> rawAccent
    else -> Color.Transparent
  }
  @Composable
  fun tinted(base: Color, fraction: Float): Color = key(darkTheme) {
    animateColorAsState(
      if (tint == Color.Transparent) base else lerp(base, tint, fraction),
      tween(duration), label = "surface",
    ).value
  }
  val bg = tinted(baseBg, if (darkTheme) 0.14f else 0.075f)
  val panel = tinted(pane, if (darkTheme) 0.18f else 0.105f)
  val bar = tinted(side, if (darkTheme) 0.18f else 0.095f)
  val selected = lerp(panel, accent, if (darkTheme) 0.28f else 0.18f)
  val colorScheme = if (prefs.accentSource == AccentSource.SYSTEM_DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
    val context = LocalContext.current
    if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
  } else {
    val scheme = if (darkTheme) darkColorScheme() else lightColorScheme()
    scheme.copy(
      primary = accent,
      onPrimary = if (accent.convert(ColorSpaces.Oklab).red > 0.72f) Color(0xFF1F1E1D) else Color.White,
      primaryContainer = selected, onPrimaryContainer = ink,
      secondary = accent, onSecondary = ink,
      secondaryContainer = selected, onSecondaryContainer = ink,
      background = bg, onBackground = ink,
      surface = bg, onSurface = ink, surfaceTint = accent,
      surfaceVariant = lerp(panel, muted, 0.09f), onSurfaceVariant = muted,
      surfaceContainerLowest = bg, surfaceContainerLow = bar, surfaceContainer = bar,
      surfaceContainerHigh = panel, surfaceContainerHighest = lerp(panel, muted, 0.12f),
      outline = lerp(panel, muted, 0.5f), outlineVariant = lerp(panel, muted, 0.22f),
    )
  }

  val uiFontFamily = remember(prefs.uiFont, prefs.customUiFontPath) {
    resolveFontFamily(prefs.uiFont, prefs.customUiFontPath)
  }
  val typography = remember(uiFontFamily) { cloudyTypography(uiFontFamily) }

  val baseDensity = LocalDensity.current
  val scaledDensity = remember(baseDensity, prefs.uiFontScale) {
    Density(
      density = baseDensity.density,
      fontScale = (baseDensity.fontScale * prefs.uiFontScale.coerceIn(0.85f, 1.25f)),
    )
  }

  val mochiColors = remember(colorScheme, darkTheme) { colorScheme.toMochiColorScheme(darkTheme) }
  val mochiMaterials = remember(
    prefs.mochiGlass,
    prefs.barGlassKind,
    prefs.dialogGlassKind,
    prefs.powerSaver,
    prefs.menuGlassKind,
    prefs.panelGlassKind,
  ) { cloudyMochiMaterials(prefs) }
  val reduceMotion = if (prefs.powerSaver || prefs.motionLevel == MotionLevel.OFF) true else null
  val overscrollSpec = remember(prefs.powerSaver, prefs.motionLevel, prefs.motionSpeed) {
    cloudyOverscrollSpec(prefs)
  }
  val horizontalOverscrollSpec = remember(prefs.powerSaver, prefs.motionLevel, prefs.motionSpeed) {
    cloudyHorizontalOverscrollSpec(prefs)
  }

  CompositionLocalProvider(
    LocalDensity provides scaledDensity,
    LocalMochiReduceMotion provides reduceMotion,
  ) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = typography,
    ) {
      CompositionLocalProvider(
        LocalContentColor provides colorScheme.onBackground,
        LocalCloudyOverscrollSpec provides overscrollSpec,
        LocalCloudyHorizontalOverscrollSpec provides horizontalOverscrollSpec,
      ) {
        ProvideMochiIcons(MochiLucide.Provider) {
          MochiTheme(
            colors = mochiColors,
            systemBarAppearance = false,
            materials = mochiMaterials,
          ) {
            ProvideMochiOverscroll(spec = overscrollSpec) {
              content()
            }
          }
        }
      }
    }
  }
}

// Match ui_accent.go in perceptual space, preserving hue even near the gray axis.
internal fun adaptAccentForTheme(c: Color, dark: Boolean): Color {
  val lab = c.convert(ColorSpaces.Oklab)
  val light = if (dark) lab.red.coerceIn(0.64f, 0.82f) else lab.red.coerceIn(0.45f, 0.60f)
  val scale = 0.2f / hypot(lab.green, lab.blue).coerceAtLeast(0.2f)
  return Color(light, lab.green * scale, lab.blue * scale, 1f, ColorSpaces.Oklab).convert(ColorSpaces.Srgb)
}
