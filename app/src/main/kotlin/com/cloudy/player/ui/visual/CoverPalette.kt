package com.cloudy.player.ui.visual

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Port of `internal/app/cover_palette.go` from nya-owo/cloudy.
 * Extracts the cover's dominant ground color plus up to 4 vivid accent colors via deterministic k-means.
 */
object CoverPalette {

  fun extract(bitmap: Bitmap): List<Color> {
    val scaled = if (bitmap.width > 32 || bitmap.height > 32) {
      Bitmap.createScaledBitmap(bitmap, 32, 32, true)
    } else {
      bitmap
    }
    val soft = if (scaled.config == Bitmap.Config.HARDWARE) {
      scaled.copy(Bitmap.Config.ARGB_8888, false)
    } else {
      scaled
    }
    val w = soft.width
    val h = soft.height
    val pixels = IntArray(w * h)
    soft.getPixels(pixels, 0, w, 0, 0, w, h)
    if (soft !== scaled && soft !== bitmap) soft.recycle()
    if (scaled !== bitmap) scaled.recycle()
    return extractFromPixels(pixels)
  }

  fun extractFromPixels(argbPixels: IntArray): List<Color> {
    val px = ArrayList<DoubleArray>(argbPixels.size)
    for (argb in argbPixels) {
      val a = (argb ushr 24) and 0xFF
      if (a < 128) continue
      val r = ((argb ushr 16) and 0xFF).toDouble()
      val g = ((argb ushr 8) and 0xFF).toDouble()
      val b = (argb and 0xFF).toDouble()
      px += doubleArrayOf(r, g, b)
    }
    if (px.size < 16) return emptyList()

    val groups = paletteGroups(px, 6)
    if (groups.isEmpty()) return emptyList()

    val ground = groups[0]
    data class Pick(val c: DoubleArray, val score: Double)

    val picks = mutableListOf<Pick>()
    for (i in 1 until groups.size) {
      val g = groups[i]
      val d = paletteDistance(ground.c, g.c)
      if (d < 0.1) continue
      val share = g.n.toDouble() / px.size.toDouble()
      val score = sqrt(share) * (0.35 + 1.6 * paletteChroma(g.c)) * min(1.0, d / 0.25)
      picks += Pick(g.c, score)
    }
    picks.sortByDescending { it.score }

    val out = ArrayList<Color>(5)
    out += toComposeColor(ground.c)
    for (i in 0 until min(4, picks.size)) {
      out += toComposeColor(picks[i].c)
    }
    return out
  }

  private data class Group(var c: DoubleArray, var n: Int)

  private fun paletteGroups(px: List<DoubleArray>, k: Int): List<Group> {
    val mean = DoubleArray(3)
    for (p in px) {
      mean[0] += p[0]
      mean[1] += p[1]
      mean[2] += p[2]
    }
    val n = px.size.toDouble()
    mean[0] /= n
    mean[1] /= n
    mean[2] /= n

    val cents = mutableListOf(mean)
    val far = DoubleArray(px.size) { i -> paletteDistance(px[i], mean) }

    while (cents.size < k) {
      var best = 0
      var bestD = -1.0
      for (i in far.indices) {
        if (far[i] > bestD) {
          bestD = far[i]
          best = i
        }
      }
      if (bestD < 0.02) break
      val chosen = px[best].copyOf()
      cents += chosen
      for (i in px.indices) {
        far[i] = min(far[i], paletteDistance(px[i], chosen))
      }
    }

    val counts = IntArray(cents.size)
    val sums = Array(cents.size) { DoubleArray(3) }
    repeat(10) {
      counts.fill(0)
      sums.forEach { it.fill(0.0) }
      for (p in px) {
        var bi = 0
        var bd = Double.POSITIVE_INFINITY
        for (j in cents.indices) {
          val d = paletteDistance(p, cents[j])
          if (d < bd) {
            bd = d
            bi = j
          }
        }
        sums[bi][0] += p[0]
        sums[bi][1] += p[1]
        sums[bi][2] += p[2]
        counts[bi]++
      }
      for (j in cents.indices) {
        if (counts[j] > 0) {
          val m = counts[j].toDouble()
          cents[j][0] = sums[j][0] / m
          cents[j][1] = sums[j][1] / m
          cents[j][2] = sums[j][2] / m
        }
      }
    }

    val out = mutableListOf<Group>()
    for (j in cents.indices) {
      if (counts[j] > 0) {
        out += Group(cents[j].copyOf(), counts[j])
      }
    }

    var i = 0
    while (i < out.size) {
      var j = out.size - 1
      while (j > i) {
        if (paletteDistance(out[i].c, out[j].c) < 0.07) {
          val t = out[j].n.toDouble() / (out[i].n + out[j].n).toDouble()
          for (ch in 0..2) {
            out[i].c[ch] += (out[j].c[ch] - out[i].c[ch]) * t
          }
          out[i].n += out[j].n
          out.removeAt(j)
        }
        j--
      }
      i++
    }
    out.sortByDescending { it.n }
    return out
  }

  private fun paletteDistance(a: DoubleArray, b: DoubleArray): Double {
    val dr = a[0] - b[0]
    val dg = a[1] - b[1]
    val db = a[2] - b[2]
    return sqrt(2.0 * dr * dr + 4.0 * dg * dg + 3.0 * db * db) / 765.0
  }

  private fun paletteChroma(c: DoubleArray): Double =
    (max(c[0], max(c[1], c[2])) - min(c[0], min(c[1], c[2]))) / 255.0

  private fun toComposeColor(c: DoubleArray): Color {
    val r = c[0].coerceIn(0.0, 255.0).roundToInt()
    val g = c[1].coerceIn(0.0, 255.0).roundToInt()
    val b = c[2].coerceIn(0.0, 255.0).roundToInt()
    return Color(red = r, green = g, blue = b, alpha = 255)
  }
}
