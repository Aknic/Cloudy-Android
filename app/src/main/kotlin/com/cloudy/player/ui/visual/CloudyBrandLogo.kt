package com.cloudy.player.ui.visual

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloudy.player.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Calligraphic script wordmark font (Playball, SIL Open Font License 1.1).
 */
internal val CloudyBrandFontFamily: FontFamily = FontFamily(
  Font(R.font.cloudy_brand_script),
)

private data class MarkPt(val x: Double, val y: Double)
private data class MarkSeg(val line: Boolean, val p0: MarkPt, val p1: MarkPt, val p2: MarkPt)

/**
 * Exact C-cloud silhouette ported from nya-owo/cloudy (`internal/cloudmark/cloudmark.go`),
 * defined on a 100x100 grid with disc center (52, 50) and radius 30.
 */
private object CloudyMarkGeometry {
  const val CX = 52.0
  const val CY = 50.0
  const val R = 30.0
  private const val MOUTH_TOP = 47.0
  private const val MOUTH_BOTTOM = 64.5

  private fun arcSegs(cx: Double, cy: Double, r: Double, a0: Double, a1: Double): List<MarkSeg> {
    val n = ceil(abs(a1 - a0) / (PI / 2.0)).toInt().coerceAtLeast(1)
    val d = (a1 - a0) / n
    val h = (4.0 / 3.0) * tan(d / 4.0)
    return List(n) { i ->
      val s = a0 + i * d
      val e = a0 + (i + 1) * d
      val p0 = MarkPt(cx + r * cos(s), cy + r * sin(s))
      val p3 = MarkPt(cx + r * cos(e), cy + r * sin(e))
      MarkSeg(
        line = false,
        p0 = MarkPt(p0.x - h * r * sin(s), p0.y + h * r * cos(s)),
        p1 = MarkPt(p3.x + h * r * sin(e), p3.y - h * r * cos(e)),
        p2 = p3,
      )
    }
  }

  private fun svgArc(p: MarkPt, q: MarkPt, rawR: Double, sweep: Boolean): List<MarkSeg> {
    val mx = (p.x + q.x) / 2.0
    val my = (p.y + q.y) / 2.0
    val dx = q.x - p.x
    val dy = q.y - p.y
    val d = hypot(dx, dy)
    if (d == 0.0) return emptyList()
    val r = max(rawR, d / 2.0)
    val h = sqrt(max(0.0, r * r - d * d / 4.0))
    var nx = -dy / d
    var ny = dx / d
    if (!sweep) {
      nx = -nx
      ny = -ny
    }
    val cx = mx + nx * h
    val cy = my + ny * h
    val a0 = atan2(p.y - cy, p.x - cx)
    var a1 = atan2(q.y - cy, q.x - cx)
    if (sweep && a1 < a0) a1 += 2.0 * PI
    if (!sweep && a1 > a0) a1 -= 2.0 * PI
    return arcSegs(cx, cy, r, a0, a1)
  }

  private fun rim(y: Double): MarkPt = MarkPt(CX + sqrt(R * R - (y - CY) * (y - CY)), y)

  val start: MarkPt
  val segments: List<MarkSeg>

  init {
    val top = rim(MOUTH_TOP)
    val bottom = rim(MOUTH_BOTTOM)
    start = top
    val segs = mutableListOf<MarkSeg>()
    val a0 = atan2(top.y - CY, top.x - CX)
    val a1 = atan2(bottom.y - CY, bottom.x - CX) - 2.0 * PI
    segs += arcSegs(CX, CY, R, a0, a1)
    var from = MarkPt(45.0, 64.5)
    segs += MarkSeg(true, from, from, from)
    val holes = listOf(
      Triple(MarkPt(39.0, 48.79), 9.0, true),
      Triple(MarkPt(42.54, 43.15), 12.0, false),
      Triple(MarkPt(70.0, 47.0), 14.0, true),
    )
    for ((to, r, sweep) in holes) {
      segs += svgArc(from, to, r, sweep)
      from = to
    }
    segs += MarkSeg(true, top, top, top)
    segments = segs
  }

  fun buildPath(cx: Float, cy: Float, radius: Float): Path {
    val k = radius.toDouble() / R
    fun sx(p: MarkPt) = cx + ((p.x - CX) * k).toFloat()
    fun sy(p: MarkPt) = cy + ((p.y - CY) * k).toFloat()
    return Path().apply {
      moveTo(sx(start), sy(start))
      for (seg in segments) {
        if (seg.line) {
          lineTo(sx(seg.p2), sy(seg.p2))
        } else {
          cubicTo(
            sx(seg.p0), sy(seg.p0),
            sx(seg.p1), sy(seg.p1),
            sx(seg.p2), sy(seg.p2),
          )
        }
      }
      close()
    }
  }
}

/**
 * Vector Cloudy C-cloud emblem rendered with a theme-harmonized diagonal gradient.
 */
@Composable
internal fun CloudyMarkIcon(
  size: Dp = 24.dp,
  modifier: Modifier = Modifier,
  primaryColor: Color = MaterialTheme.colorScheme.primary,
) {
  val style = LocalGlassStyle.current
  val gradientStops = remember(primaryColor, style.dark) {
    if (style.dark) {
      listOf(
        lerp(primaryColor, Color.White, 0.28f),
        lerp(primaryColor, Color(0xFF42C29D), 0.22f),
      )
    } else {
      listOf(
        lerp(primaryColor, Color(0xFF0E3A47), 0.42f),
        lerp(primaryColor, Color(0xFF4E8C62), 0.28f),
      )
    }
  }
  Canvas(
    modifier = modifier
      .size(size)
      .drawWithCache {
        val r = minOf(this.size.width, this.size.height) * 0.48f
        val path = CloudyMarkGeometry.buildPath(this.size.width / 2f, this.size.height / 2f, r)
        val brush = Brush.linearGradient(
          colors = gradientStops,
          start = Offset(0f, 0f),
          end = Offset(this.size.width * 0.72f, this.size.height),
        )
        onDrawBehind {
          drawPath(path = path, brush = brush)
        }
      },
  ) {}
}

/**
 * Iconic Cloudy brand lockup: C-cloud emblem paired with the calligraphic "Cloudy" wordmark.
 * Used in both the portrait home header and the landscape side navigation rail.
 */
@Composable
internal fun CloudyBrandLockup(
  modifier: Modifier = Modifier,
  iconSize: Dp = 26.dp,
  textSize: TextUnit = 29.sp,
  spacing: Dp = 8.dp,
  stacked: Boolean = false,
  textColor: Color = MaterialTheme.colorScheme.onSurface,
) {
  val wordmarkStyle = TextStyle(
    fontFamily = CloudyBrandFontFamily,
    fontSize = textSize,
    lineHeight = textSize * 1.08f,
    color = textColor,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
  )
  if (stacked) {
    Column(
      modifier = modifier,
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(spacing),
    ) {
      CloudyMarkIcon(size = iconSize)
      Text(
        text = "Cloudy",
        style = wordmarkStyle,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
      )
    }
  } else {
    Row(
      modifier = modifier,
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(spacing),
    ) {
      CloudyMarkIcon(size = iconSize)
      Text(
        text = "Cloudy",
        style = wordmarkStyle,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        modifier = Modifier.offset(y = (-1).dp),
      )
    }
  }
}
