package com.cloudy.player.ui.visual

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import com.cloudy.player.data.netease.MotionLevel
import com.cloudy.player.ui.theme.CloudyCoral
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Cover-colored dynamic backdrop inspired by `nya-owo/cloudy` (`backdrop.go`, `backdrop_silk.go`, `backdrop_pool.go`, `backdrop_latent.go`).
 * Uses AGSL RuntimeShader on Android 13+ (API 33+) with automatic Canvas gradient fallback for Power Saver or older APIs.
 */
@Composable
fun CloudyBackdrop(
  palette: List<Color>,
  mode: BackdropMode,
  isPlaying: Boolean,
  powerSaver: Boolean,
  motionLevel: MotionLevel = MotionLevel.FULL,
  interactive: Boolean = true,
  sceneCover: Boolean = false,
  recordForGlass: Boolean = false,
  bass: () -> Float = { 0f },
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit = {},
) {
  val tones = remember(palette, mode, sceneCover) {
    val tint = mode.tint
    if (tint != null && (!sceneCover || palette.isEmpty())) {
      val ink = Color(tint)
      BackdropTones(
        scaleLuminance(ink, 0.095f), scaleLuminance(ink, 0.32f), scaleLuminance(ink, 0.46f),
        ink, lerpColor(ink, Color.White, 0.70f),
      )
    } else deriveBackdropTones(palette)
  }
  val fade = tween<Color>(if (motionLevel == MotionLevel.OFF || powerSaver) 0 else 480)
  // Keep State handles instead of `by` delegation so color transitions read strictly in Draw phase.
  val deepState = animateColorAsState(tones.deep, fade, label = "deep")
  val c1State = animateColorAsState(tones.c1, fade, label = "c1")
  val c2State = animateColorAsState(tones.c2, fade, label = "c2")
  val c3State = animateColorAsState(tones.c3, fade, label = "c3")
  val c4State = animateColorAsState(tones.c4, fade, label = "c4")
  val pulse by androidx.compose.runtime.rememberUpdatedState(bass)
  val effectiveMode = if (powerSaver) BackdropMode.STATIC else mode

  var shaderTime by remember { mutableFloatStateOf(4.2f) }
  var touchX by remember { mutableFloatStateOf(0f) }
  var touchY by remember { mutableFloatStateOf(0f) }
  var touchStrength by remember { mutableFloatStateOf(0f) }

  LaunchedEffect(effectiveMode, isPlaying, motionLevel) {
    if (Build.VERSION.SDK_INT < 33 || effectiveMode == BackdropMode.STATIC || motionLevel == MotionLevel.OFF) return@LaunchedEffect
    var lastFrameNanos = 0L
    while (true) {
      withFrameNanos { frameNanos ->
        if (lastFrameNanos != 0L) {
          val dt = ((frameNanos - lastFrameNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.05f)
          val playFactor = if (isPlaying) 1.0f else 0.22f
          val motionFactor = if (motionLevel == MotionLevel.LITE) 0.45f else 1.0f
          shaderTime += dt * playFactor * motionFactor * (1f + pulse() * 0.8f)
          if (touchStrength > 0.001f) {
            touchStrength = (touchStrength - dt * 1.4f).coerceAtLeast(0f)
          }
        }
        lastFrameNanos = frameNanos
      }
    }
  }

  val interactionModifier = if (interactive && motionLevel != MotionLevel.OFF &&
    (effectiveMode == BackdropMode.SILK || effectiveMode == BackdropMode.RIPPLE)
  ) {
    Modifier.pointerInput(effectiveMode) {
      awaitEachGesture {
        var change = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        while (change.pressed) {
          val h = max(1f, size.height.toFloat())
          touchX = (change.position.x - size.width * 0.5f) / h
          touchY = (size.height * 0.5f - change.position.y) / h
          touchStrength = 1f
          change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull() ?: break
        }
      }
    }
  } else {
    Modifier
  }

  val scene = rememberGlassSource().takeIf { recordForGlass && interactive && LocalGlassStyle.current.enabled }
  Box(modifier = modifier.then(interactionModifier)) {
    Box(Modifier.fillMaxSize().recordGlass(scene)) {
      val shader = if (effectiveMode != BackdropMode.STATIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        remember(effectiveMode) {
          val src = when (effectiveMode) {
            BackdropMode.SILK -> SILK_AGSL
            BackdropMode.SMOKE -> SMOKE_AGSL
            BackdropMode.RIPPLE -> RIPPLE_AGSL
            BackdropMode.LATENT -> LATENT_AGSL
            else -> sceneShader(effectiveMode)
          }
          runCatching { RuntimeShader(src) }.onFailure { android.util.Log.w("CloudyScene", effectiveMode.name, it) }.getOrNull()
        }
      } else null
      if (shader != null) {
        val shaderBrush = remember(shader) { ShaderBrush(shader) }
        val shaderLayer = rememberGraphicsLayer().apply {
          compositingStrategy = CompositingStrategy.Offscreen
        }
        Canvas(modifier = Modifier.fillMaxSize()) {
          val deep = deepState.value
          val c1 = c1State.value
          val c2 = c2State.value
          val c3 = c3State.value
          val c4 = c4State.value
          val useHalfRes = size.width >= 160f && size.height >= 160f
          val renderW = if (useHalfRes) (size.width * 0.5f).roundToInt().coerceAtLeast(1) else size.width.roundToInt().coerceAtLeast(1)
          val renderH = if (useHalfRes) (size.height * 0.5f).roundToInt().coerceAtLeast(1) else size.height.roundToInt().coerceAtLeast(1)
          shader.setFloatUniform("iResolution", renderW.toFloat(), renderH.toFloat())
          shader.setFloatUniform("iTime", shaderTime)
          shader.setFloatUniform("iPointer", touchX, touchY, touchStrength)
          shader.setFloatUniform("uDeep", deep.red, deep.green, deep.blue, 1f)
          shader.setFloatUniform("uC1", c1.red, c1.green, c1.blue, 1f)
          shader.setFloatUniform("uC2", c2.red, c2.green, c2.blue, 1f)
          shader.setFloatUniform("uC3", c3.red, c3.green, c3.blue, 1f)
          shader.setFloatUniform("uC4", c4.red, c4.green, c4.blue, 1f)
          if (useHalfRes) {
            shaderLayer.record(size = IntSize(renderW, renderH)) {
              drawRect(brush = shaderBrush)
            }
            scale(scaleX = size.width / renderW, scaleY = size.height / renderH, pivot = Offset.Zero) {
              drawLayer(shaderLayer)
            }
          } else {
            drawRect(brush = shaderBrush)
          }
        }
      } else {
        // Static mode / API < 33 fallback
        Canvas(modifier = Modifier.fillMaxSize()) {
          val deep = deepState.value
          val c1 = c1State.value
          val c2 = c2State.value
          val c3 = c3State.value
          drawRect(
            brush = Brush.verticalGradient(
              colors = listOf(c1, deep, Color(0xFF0A0C10)),
            ),
          )
          drawCircle(
            brush = Brush.radialGradient(
              colors = listOf(c2.copy(alpha = 0.55f), Color.Transparent),
              center = Offset(size.width * 0.22f, size.height * 0.25f),
              radius = size.maxDimension * 0.65f,
            ),
            radius = size.maxDimension * 0.65f,
            center = Offset(size.width * 0.22f, size.height * 0.25f),
          )
          drawCircle(
            brush = Brush.radialGradient(
              colors = listOf(c3.copy(alpha = 0.42f), Color.Transparent),
              center = Offset(size.width * 0.82f, size.height * 0.72f),
              radius = size.maxDimension * 0.55f,
            ),
            radius = size.maxDimension * 0.55f,
            center = Offset(size.width * 0.82f, size.height * 0.72f),
          )
        }
      }
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalBackdrop provides scene, content = content)
  }
}

private data class BackdropTones(
  val deep: Color,
  val c1: Color,
  val c2: Color,
  val c3: Color,
  val c4: Color,
)

private fun deriveBackdropTones(palette: List<Color>): BackdropTones {
  val base = palette.firstOrNull() ?: CloudyCoral
  val p1 = palette.getOrNull(1) ?: shiftHue(base, 24f)
  val p2 = palette.getOrNull(2) ?: shiftHue(base, -28f)
  val p3 = palette.getOrNull(3) ?: shiftHue(p1, 32f)
  val p4 = palette.getOrNull(4) ?: p1

  return BackdropTones(
    deep = scaleLuminance(base, 0.11f),
    c1 = scaleLuminance(p1, 0.24f),
    c2 = scaleLuminance(p2, 0.34f),
    c3 = scaleLuminance(p3, 0.44f),
    c4 = scaleLuminance(lerpColor(p4, Color.White, 0.35f), 0.70f),
  )
}

private fun scaleLuminance(c: Color, targetLum: Float): Color {
  val lum = (0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue).coerceAtLeast(0.02f)
  val k = targetLum / lum
  return Color(
    red = (c.red * k).coerceIn(0.02f, 0.96f),
    green = (c.green * k).coerceIn(0.02f, 0.96f),
    blue = (c.blue * k).coerceIn(0.02f, 0.96f),
    alpha = 1f,
  )
}

private fun lerpColor(a: Color, b: Color, t: Float): Color = Color(
  red = a.red + (b.red - a.red) * t,
  green = a.green + (b.green - a.green) * t,
  blue = a.blue + (b.blue - a.blue) * t,
  alpha = 1f,
)

private fun shiftHue(c: Color, deg: Float): Color {
  val hsv = FloatArray(3)
  android.graphics.Color.RGBToHSV(
    (c.red * 255).toInt().coerceIn(0, 255),
    (c.green * 255).toInt().coerceIn(0, 255),
    (c.blue * 255).toInt().coerceIn(0, 255),
    hsv,
  )
  hsv[0] = (hsv[0] + deg + 360f) % 360f
  hsv[1] = max(0.35f, min(0.85f, hsv[1]))
  hsv[2] = max(0.45f, hsv[2])
  return Color(android.graphics.Color.HSVToColor(hsv))
}

private const val SILK_AGSL = """
uniform float2 iResolution;
uniform float iTime;
uniform float3 iPointer;
uniform float4 uDeep;
uniform float4 uC1;
uniform float4 uC2;
uniform float4 uC3;
uniform float4 uC4;

float2 slope(float2 p) {
  float2 q = float2(dot(p, float2(127.1, 311.7)), dot(p, float2(269.5, 183.3)));
  return -1.0 + 2.0 * fract(sin(q) * 43758.5453);
}

float wave(float2 p) {
  float2 i = floor(p);
  float2 f = fract(p);
  float2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
  float a = dot(slope(i), f);
  float b = dot(slope(i + float2(1.0, 0.0)), f - float2(1.0, 0.0));
  float c = dot(slope(i + float2(0.0, 1.0)), f - float2(0.0, 1.0));
  float d = dot(slope(i + float2(1.0, 1.0)), f - float2(1.0, 1.0));
  return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float folds(float2 p) {
  float v = 0.0;
  float amp = 0.53;
  for (int i = 0; i < 3; i++) {
    v += amp * wave(p);
    p = float2(0.8 * p.x + 0.6 * p.y, -0.6 * p.x + 0.8 * p.y) * 2.03 + 11.7;
    amp *= 0.5;
  }
  return v;
}

float2 strands(float2 p) {
  float2 d = p - iPointer.xy;
  float g = exp(-dot(d, d) * 7.0) * iPointer.z;
  p += float2(-d.y, d.x) * g * 0.9;
  return float2(0.878 * p.x + 0.479 * p.y, -0.479 * p.x + 0.878 * p.y) * float2(0.28, 0.92);
}

float band(float x, float sharp) {
  return pow(0.5 + 0.5 * sin(x), sharp);
}

half4 main(float2 fragCoord) {
  float2 size = max(iResolution, float2(1.0, 1.0));
  float px = 1.0 / size.y;
  float2 p = float2(fragCoord.x - 0.5 * size.x, 0.5 * size.y - fragCoord.y) * px;
  float t = iTime;

  float2 s = strands(p);
  float2 q = float2(folds(s * 1.1 + float2(0.0, t * 0.11)), folds(s * 1.1 + float2(4.7, 1.9 - t * 0.09)));
  float2 sr = s * 1.2 + q * 1.5;
  float2 r = float2(folds(sr + float2(1.7, 9.2) + t * 0.06), folds(sr + float2(8.3, 2.8) - t * 0.05));
  float f = folds(s + r * 1.7 + float2(t * 0.03, 0.0));
  float ph = f * 1.5 + r.x * 0.8 + q.y * 0.4;

  float m1 = smoothstep(-0.22, 0.14, q.x);
  float m2 = smoothstep(-0.16, 0.20, q.y);
  float m3 = smoothstep(-0.10, 0.22, r.y);
  float m4 = smoothstep(0.00, 0.26, r.x - q.x);

  float3 c = uDeep.rgb;
  c = mix(c, uC1.rgb, band(ph * 6.0, 2.6) * m1 * 0.92);
  c = mix(c, uC2.rgb, band(ph * 5.0 + 2.1, 3.4) * m2 * 0.85);
  c = mix(c, uC3.rgb, band(ph * 9.0 + 4.0, 8.0) * m3 * 0.78);
  c = mix(c, uC4.rgb, band(ph * 15.0 + 1.0, 18.0) * m4 * 0.85);

  // Derive silk sheen normal analytically from the already-computed warp field
  // instead of evaluating the full 5-fold noise pipeline two extra times per pixel.
  float2 gr = (r - q) * 0.85 + float2(cos(ph * 5.5), sin(ph * 4.5)) * 0.25;
  float3 n = normalize(float3(-gr, 1.0));
  float lit = dot(n, normalize(float3(0.35, 0.55, 0.76)));
  c *= 0.74 + 0.38 * lit;
  float spec = pow(max(dot(n, normalize(float3(0.2, 0.4, 0.9))), 0.0), 36.0);
  c += spec * 0.09 * (0.5 + uC4.rgb);

  float2 vc = fragCoord / size - 0.5;
  c *= 1.0 - 0.32 * dot(vc, vc);
  return half4(clamp(c, 0.0, 1.0), 1.0);
}
"""

private const val SMOKE_AGSL = """
uniform float2 iResolution;
uniform float iTime;
uniform float3 iPointer;
uniform float4 uDeep;
uniform float4 uC1;
uniform float4 uC2;
uniform float4 uC3;
uniform float4 uC4;

float hash(float2 p) {
  return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453);
}

float noise(float2 p) {
  float2 i = floor(p);
  float2 f = fract(p);
  float2 u = f * f * (3.0 - 2.0 * f);
  return mix(
    mix(hash(i), hash(i + float2(1.0, 0.0)), u.x),
    mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), u.x),
    u.y
  );
}

float fbm(float2 p) {
  float v = 0.0;
  float amp = 0.54;
  for (int i = 0; i < 3; i++) {
    v += amp * noise(p);
    p = p * 2.03 + float2(1.7, 9.2);
    amp *= 0.5;
  }
  return v;
}

half4 main(float2 fragCoord) {
  float2 size = max(iResolution, float2(1.0, 1.0));
  float2 uv = fragCoord / size;
  float2 p = fragCoord / size.y * 2.3;
  float t = iTime;
  float2 rise = float2(0.0, t * 0.11);
  float2 q = float2(fbm(p + rise + float2(0.0, t * 0.04)), fbm(p + rise + float2(5.2, 1.3) - float2(t * 0.05, 0.0)));
  float f = fbm(p + rise + 0.9 * q);
  float bank = fbm(p * 0.45 + rise * 0.6 + float2(3.7, 0.0));
  float cloud = smoothstep(0.28, 0.78, f) * (0.45 + 0.75 * smoothstep(0.3, 0.65, bank));
  float m = smoothstep(-0.1, 0.4, uv.y) * (1.0 - 0.45 * smoothstep(0.65, 1.0, uv.y));
  float3 fogCol = mix(uC2.rgb, uC3.rgb, 0.45 + 0.35 * sin(t * 0.2 + f * 3.0));
  float3 c = mix(uDeep.rgb, fogCol, min(cloud * m * 0.95, 1.0));

  float g = length((uv - float2(0.5, 0.42)) * float2(1.0, 1.25));
  c *= 1.08 - 0.45 * smoothstep(0.2, 0.85, g);

  float cell = size.y / 22.0;
  float2 sp = (fragCoord + float2(0.0, t * cell * 0.8)) / cell;
  float2 id = floor(sp);
  float h = hash(id + float2(3.1, 7.7));
  if (h > 0.92) {
    float2 at = float2(hash(id + float2(1.3, 2.9)), hash(id + float2(8.1, 4.3))) * 0.8 + 0.1;
    float d = length((fract(sp) - at) * cell) / max(cell * 0.06, 0.8);
    float glint = 0.5 + 0.5 * sin(t * (1.5 + 2.0 * h) + h * 40.0);
    c += uC4.rgb * exp(-d * d) * glint * (0.28 + 0.3 * m);
  }
  return half4(clamp(c, 0.0, 1.0), 1.0);
}
"""

private const val RIPPLE_AGSL = """
uniform float2 iResolution;
uniform float iTime;
uniform float3 iPointer;
uniform float4 uDeep;
uniform float4 uC1;
uniform float4 uC2;
uniform float4 uC3;
uniform float4 uC4;

half4 main(float2 fragCoord) {
  float2 size = max(iResolution, float2(1.0, 1.0));
  float2 uv = fragCoord / size;
  float aspect = size.x / size.y;
  float2 p = float2(uv.x * aspect, uv.y);
  float t = iTime;

  float v = 0.5
    + 0.22 * sin(p.x * 3.1 + t * 0.45 + 1.3 * sin(p.y * 2.3 - t * 0.35))
    + 0.22 * sin(p.y * 3.7 - t * 0.40 + 1.1 * sin(p.x * 2.9 + t * 0.30));
  v += 0.24 * (0.5 - 0.5 * (uv.x + uv.y));

  float3 c = uDeep.rgb;
  c = mix(c, uC1.rgb, smoothstep(0.35, 0.65, v));
  c = mix(c, uC2.rgb, smoothstep(0.62, 0.88, v));

  float2 grid = p * 6.0;
  float2 cell = floor(grid);
  float2 local = fract(grid);
  float dMin = 3.0;
  float dNext = 3.0;
  for (int j=-1; j<=1; ++j) {
    for (int i=-1; i<=1; ++i) {
      float2 off = float2(float(i),float(j));
      float2 seed = cell + off;
      float2 point = 0.5+0.37*sin(seed*float2(14.8,7.7)+seed.yx*5.7+t*0.43);
      float dist = length(off+point-local);
      dNext = min(dNext,max(dist,dMin));
      dMin = min(dMin,dist);
    }
  }
  c += uC4.rgb*(0.28*exp(-abs(dNext-dMin)*68.0)+0.08*dMin);
  float2 center1 = float2(aspect * 0.5, 0.46);
  float d1 = length(p - center1);
  float r1 = fract(t * 0.22) * 0.85;
  float ring1 = exp(-pow(abs(d1 - r1) * 18.0, 2.0)) * (1.0 - r1 / 0.85);

  float2 center2 = float2(aspect * 0.35, 0.62);
  float d2 = length(p - center2);
  float r2 = fract(t * 0.22 + 0.5) * 0.85;
  float ring2 = exp(-pow(abs(d2 - r2) * 20.0, 2.0)) * (1.0 - r2 / 0.85);

  c += uC4.rgb * (ring1 * 0.24 + ring2 * 0.18);
  if (iPointer.z > 0.01) {
    float2 tp = float2((iPointer.x + 0.5 * aspect), 0.5 - iPointer.y);
    float td = length(p - tp);
    float tr = (1.0 - iPointer.z) * 0.5;
    c += uC4.rgb * exp(-pow(abs(td - tr) * 22.0, 2.0)) * iPointer.z * 0.32;
  }

  float2 vc = uv - 0.5;
  c *= 1.0 - 0.30 * dot(vc, vc);
  return half4(clamp(c, 0.0, 1.0), 1.0);
}
"""

/**
 * Port of `backdrop_latent.go` (隐现): cover mesh gradient + 4x4 Bayer ordered-dithered luminous ribbon.
 */
private const val LATENT_AGSL = """
uniform float2 iResolution;
uniform float iTime;
uniform float3 iPointer;
uniform float4 uDeep;
uniform float4 uC1;
uniform float4 uC2;
uniform float4 uC3;
uniform float4 uC4;

float bayer2(float x, float y) {
  return mod(2.0 * x + 3.0 * y, 4.0);
}

float bayer4(float2 c) {
  float2 q = mod(c, 4.0);
  float2 lo = mod(q, 2.0);
  float2 hi = floor(q / 2.0);
  return (4.0 * bayer2(lo.x, lo.y) + bayer2(hi.x, hi.y)) / 16.0;
}

float warpAt(float2 cell, float t) {
  float2 su = (cell * 0.0022) + 0.5;
  float tt = 0.45 * t;
  for (int i = 1; i <= 4; i++) {
    float fi = float(i);
    su.x += 0.55 / fi * cos(fi * 2.4 * su.y + tt);
    su.y += 0.55 / fi * cos(fi * 1.6 * su.x + tt);
  }
  float sh = 0.14 / max(0.002, abs(sin(tt - su.y - su.x)));
  return smoothstep(0.04, 1.0, sh);
}

float3 softLight(float3 b, float3 s) {
  float3 d = mix(((16.0 * b - 12.0) * b + 4.0) * b, sqrt(max(b, float3(0.0001))), step(0.25, b));
  return mix(b - (1.0 - 2.0 * s) * b * (1.0 - b), b + (2.0 * s - 1.0) * (d - b), step(0.5, s));
}

half4 main(float2 fragCoord) {
  float2 size = max(iResolution, float2(1.0, 1.0));
  float mdim = min(size.x, size.y);
  float2 uv = float2(fragCoord.x - 0.5 * size.x, 0.5 * size.y - fragCoord.y) / mdim + 0.5;
  float t = 0.5 * (iTime + 18.0);

  float rad = smoothstep(0.0, 1.0, length(uv - 0.5));
  float ce = 1.0 - rad;
  for (int i = 1; i <= 2; i++) {
    float fi = float(i);
    uv.x += 0.35 * ce / fi * sin(t + fi * 0.4 * smoothstep(0.0, 1.0, uv.y)) * cos(0.2 * t + fi * 2.4 * smoothstep(0.0, 1.0, uv.y));
    uv.y += 0.35 * ce / fi * cos(t + fi * 2.0 * smoothstep(0.0, 1.0, uv.x));
  }
  float a = -1.6 * rad;
  float2 d = uv - 0.5;
  float2 ur = float2(cos(a) * d.x - sin(a) * d.y, sin(a) * d.x + cos(a) * d.y) + 0.5;

  float3 col = float3(0.0);
  float tw = 0.0;
  float2 p0 = 0.5 + 0.45 * float2(sin(t * 0.65), cos(t * 0.85));
  float2 p1 = 0.5 + 0.45 * float2(sin(t * 0.92 + 1.1), cos(t * 1.12 + 1.6));
  float2 p2 = 0.5 + 0.45 * float2(sin(t * 1.18 + 2.2), cos(t * 0.78 + 3.1));
  float2 p3 = 0.5 + 0.45 * float2(sin(t * 0.74 + 3.4), cos(t * 1.30 + 4.5));
  float2 p4 = 0.5 + 0.45 * float2(sin(t * 1.05 + 4.8), cos(t * 0.95 + 0.7));

  float w0 = 1.0 / (pow(length(ur - p0), 3.2) + 0.002);
  float w1 = 1.0 / (pow(length(ur - p1), 3.2) + 0.002);
  float w2 = 1.0 / (pow(length(ur - p2), 3.2) + 0.002);
  float w3 = 1.0 / (pow(length(ur - p3), 3.2) + 0.002);
  float w4 = 1.0 / (pow(length(ur - p4), 3.2) + 0.002);
  col = (uDeep.rgb * w0 + uC1.rgb * w1 + uC2.rgb * w2 + uC3.rgb * w3 + uC4.rgb * w4) / (w0 + w1 + w2 + w3 + w4);

  float pxSize = max(2.5, mdim / 95.0);
  float2 g = (fragCoord - 0.5 * size) / pxSize;
  float2 cell = (floor(g) + 0.5) * pxSize;
  float res = step(0.5, warpAt(float2(cell.x, -cell.y), iTime) + bayer4(floor(g)) - 0.5);
  float3 bandCol = mix(uDeep.rgb * 0.8, uC4.rgb, res);
  col = mix(col, softLight(col, bandCol), 0.48);
  col = mix(col, uDeep.rgb, 0.28);

  float2 vc = fragCoord / size - 0.5;
  col *= 1.0 - 0.30 * dot(vc, vc);
  return half4(clamp(col, 0.0, 1.0), 1.0);
}
"""
