package com.cloudy.player.ui.visual

import androidx.compose.material3.MaterialTheme
import ui.feice.mochi.effect.glass.MochiBackdrop
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBackdrop

import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import com.cloudy.player.data.netease.GlassKind

// One-way capture: wallpaper -> content -> bars -> windows. A surface never
// records itself. Screen coordinates also work across Compose popup windows.
internal class GlassSource(
  val layer: GraphicsLayer,
  val hasText: Boolean,
  val underlay: GlassSource?,
  val mochi: MochiBackdrop?,
  val retainWallpaper: Boolean,
) {
  var origin by mutableStateOf(Offset.Zero)
}

@Composable
internal fun rememberGlassSource(
  hasText: Boolean = false, underlay: GlassSource? = null,
  style: GlassStyle = LocalGlassStyle.current, retainWallpaper: Boolean = false,
): GlassSource {
  val layer = rememberGraphicsLayer()
  val mochi = if (style.enabled && style.prefs.mochiGlass && Build.VERSION.SDK_INT >= 29)
    rememberMochiBackdrop(MaterialTheme.colorScheme.background) else null
  return remember(layer, hasText, underlay, mochi, retainWallpaper) {
    GlassSource(layer, hasText, underlay, mochi, retainWallpaper)
  }
}

internal fun Modifier.recordGlass(source: GlassSource?): Modifier {
  if (source == null) return this
  // Only the settings transition reuses the wallpaper as a separate drawing layer.
  // For live pages and popup windows, a single renderer owns the capture.
  val capture = mochiBackdropSource(source.mochi)
  if (source.mochi != null && !source.retainWallpaper) return capture
  if (Build.VERSION.SDK_INT < 31 && !source.retainWallpaper) return capture
  return capture.onGloballyPositioned { source.origin = it.positionOnScreen() }.drawWithContent {
    source.layer.record { this@drawWithContent.drawContent() }
    drawLayer(source.layer)
  }
}

@RequiresApi(31)
@Composable
internal fun BoxScope.GlassSample(
  source: GlassSource, kind: GlassKind, clarity: Float, strength: Float, corner: Dp,
  dark: Boolean, bar: Boolean, backing: Color, menu: Boolean,
) {
  var origin by remember { mutableStateOf(Offset.Zero) }
  var bounds by remember { mutableStateOf(IntSize.Zero) }
  val density = LocalDensity.current.density
  val liquid = kind == GlassKind.LIQUID && Build.VERSION.SDK_INT >= 33
  val dense = source.hasText && !menu
  val lens = if (liquid && Build.VERSION.SDK_INT >= 33) remember {
    runCatching { RuntimeShader(LENS) }.onFailure { android.util.Log.w("CloudyScene", "glass shader", it) }.getOrNull()
  } else null
  val effect = remember(bounds, density, kind, clarity, strength, corner, dark, bar, dense, menu) {
    // Frosted menus compress contrast before the neutral backing.
    fun frosted(): RenderEffect {
      val radius = density * (if (menu) 24f - 4f * clarity else 16f - 8f * clarity)
      val blur = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
      if (!menu) return blur
      // Compress luminance toward the surface tone without flattening cover colors.
      // Each RGB channel retains its difference from the other two.
      val bias = if (dark) 0f else 82f
      val tone = ColorMatrixColorFilter(floatArrayOf(
         .93f, -.23f, -.02f, 0f, bias,
        -.07f,  .77f, -.02f, 0f, bias,
        -.07f, -.23f,  .98f, 0f, bias,
            0f,    0f,    0f, 1f, 0f,
      ))
      return RenderEffect.createColorFilterEffect(tone, blur)
    }
    // The preview already has smooth waves. Remove competing text from the
    // live page in one pass, before applying the same lens and tint.
    fun softened(): RenderEffect {
      val radius = density * when {
        menu -> 12f - 4f * clarity
        bar -> 4f - 3f * clarity
        else -> 6f - 3f * clarity
      }
      return RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
    }
    fun fallback(): RenderEffect? = when {
      !bar || kind != GlassKind.LIQUID -> frosted()
      dense -> softened()
      else -> null
    }
    val result = if (Build.VERSION.SDK_INT >= 33 && lens != null && bounds.width > 0 && bounds.height > 0) {
      runCatching {
        lens.setFloatUniform("extent", bounds.width.toFloat(), bounds.height.toFloat())
        lens.setFloatUniform("corner", corner.value * density)
        lens.setFloatUniform("menu", if (menu) 1f else 0f)
        lens.setFloatUniform("unitPx", density)
        lens.setFloatUniform("amount", strength * (2f - strength))
        val shortSide = minOf(bounds.width, bounds.height) / density
        lens.setFloatUniform("bevel", liquidBevelDp(shortSide, corner.value) * density)
        val refraction = RenderEffect.createRuntimeShaderEffect(lens, "content")
        when {
          menu || dense -> RenderEffect.createChainEffect(refraction, softened())
          else -> refraction
        }
      }.onFailure { android.util.Log.w("CloudyScene", "glass", it) }.getOrNull() ?: fallback()
    } else fallback()
    result?.asComposeRenderEffect()
  }
  Canvas(Modifier.matchParentSize()
    .onGloballyPositioned { origin = it.positionOnScreen(); bounds = it.size }
    .graphicsLayer { renderEffect = effect }) {
    drawRect(backing)
    // A dialog may straddle a partially expanded sheet. Fill the rest from
    // the parent window, including the dim scrim, before drawing the sheet.
    source.underlay?.let { parent ->
      val delta = parent.origin - origin
      translate(delta.x, delta.y) { drawLayer(parent.layer) }
      if (parent.hasText) drawRect(Color.Black.copy(0.12f))
    }
    val offset = source.origin - origin
    translate(offset.x, offset.y) { drawLayer(source.layer) }
  }
}

// Keep the curved band inside the rounded corners, even for tiny controls.
internal fun liquidBevelDp(shortSide: Float, corner: Float): Float =
  minOf(7f, shortSide * .14f, corner * .72f).coerceAtLeast(0f)

// Optical model adapted from QWEA0/Liquid-Glass-Android, GlassLensRenderer (MIT).
// A rounded rectangle has an analytic normal, so no neighbouring distance probes
// or extra background captures are needed. All distances below are physical pixels.
private const val LENS = """
uniform shader content;
uniform float2 extent;
uniform float corner;
uniform float unitPx;
uniform float amount;
uniform float bevel;
uniform float menu;

half4 main(float2 xy) {
  float2 halfSize = extent * 0.5;
  float side = min(halfSize.x, halfSize.y);
  float radius = min(corner, side);
  float2 p = xy - halfSize;
  float2 q = abs(p) - halfSize + radius;
  float2 outside = max(q, float2(0.0));
  float len = length(outside);
  float inside = max(0.0, radius - len - min(max(q.x, q.y), 0.0));
  float band = min(radius, min(side * 0.46, bevel * 2.0));
  if (band < 0.5) return content.eval(xy);

  // Mild magnification through the body. Limit the shift along long edges.
  float2 body = p / halfSize * min(unitPx * 2.8, side * 0.10) * amount;
  float2 pos = xy - body;
  if (inside >= band) return content.eval(pos);
  float2 normal = len > 0.001 ? sign(p) * outside / len :
      (q.x > q.y ? float2(sign(p.x), 0.0) : float2(0.0, sign(p.y)));

  // Inward sampling compresses and mirrors the background near the edge.
  // Taper both displacement and dispersion to zero at the inner join.
  float t = inside / band;
  float slope = (1.0 - t) * (1.0 - t) / (1.0 + 1.1 * t);
  float travel = min(side * 0.78, band * 1.65) * amount * slope;
  pos -= normal * travel;
  float3 col = content.eval(pos).rgb;
  if (travel > 0.25) {
    float2 split = normal * min(0.72 * unitPx, 0.085 * travel) * slope;
    col.r = content.eval(pos + split).r;
    col.b = content.eval(pos - split).b;
  }

  // Two opposing specular lobes, with a much softer interior reflection.
  float facing = dot(normal, float2(-0.54, -0.842));
  float lobe = facing * facing;
  lobe *= lobe;
  float hair = 1.0 - smoothstep(0.0, min(band, 1.45 * unitPx), inside);
  float glow = 4.0 * t * (1.0 - t) * (1.0 - t);
  float lum = dot(col, float3(0.2126, 0.7152, 0.0722));
  col += (col - lum) * (0.14 * slope * amount);
  float shine = hair * (0.12 + 0.68 * lobe) + glow * (0.05 + 0.22 * lobe);
  col *= 1.0 - (0.105 - 0.07 * facing) * glow * amount;
  col = mix(col, float3(1.0), shine * (1.0 - menu * 0.32));
  return half4(clamp(col, 0.0, 1.0), 1.0);
}
"""
