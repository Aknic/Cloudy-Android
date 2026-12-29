package com.cloudy.player.player

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class SpectrumFrame(
  val left: FloatArray,
  val right: FloatArray,
  val peak: Float,
  val rms: Float,
  val sampleRate: Int,
  val balance: Float,
  val correlation: Float,
) {
  val bass: Float = (0..4).maxOf { max(left[it], right[it]) }
}

// One writer (Media3's audio thread). Skip analysis when no playback screen is visible.
internal object LiveSpectrum {
  private val latest = MutableStateFlow<SpectrumFrame?>(null)
  val frames = latest.asStateFlow()
  private var analyzer: PcmSpectrum? = null

  fun reset(rate: Int, channels: Int) {
    latest.value = null
    analyzer = if (rate > 0 && channels > 0) PcmSpectrum(rate, channels) else null
  }

  fun accept(pcm: ByteBuffer) {
    if (latest.subscriptionCount.value > 0) analyzer?.read(pcm) { latest.value = it }
  }
}

// Hann-windowed, 1024 point radix-2 FFT, 32 logarithmic bands. The tap never
// advances the source buffer, modifies samples, or requests microphone access.
internal class PcmSpectrum(private val rate: Int, private val channels: Int) {
  private val n = 1024
  private val window = FloatArray(n) { (0.5 - 0.5 * cos(2 * PI * it / n)).toFloat() }
  private val re = FloatArray(n)
  private val im = FloatArray(n)
  private val left = FloatArray(n)
  private val right = FloatArray(n)
  private val bands = IntArray(n / 2) {
    (ln(max(1.0, it.toDouble() * rate / n / 40)) / ln(500.0) * 32).toInt().coerceIn(0, 31)
  }
  // Some low log bands are narrower than one FFT bin. Interpolate only
  // those gaps, keeping measured bands and frequencies above Nyquist intact.
  private val gaps = buildList {
    for (i in 2 until bands.size) {
      val low = bands[i - 1]
      val high = bands[i]
      if (high > low + 1) add(low to high)
    }
  }
  private var count = 0

  fun read(buffer: ByteBuffer, emit: (SpectrumFrame) -> Unit) {
    val b = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
    while (b.remaining() >= channels * 2) {
      val at = b.position()
      if (count < n) {
        left[count] = b.getShort(at) / 32768f
        right[count] = if (channels == 1) left[count] else b.getShort(at + 2) / 32768f
      }
      b.position(at + channels * 2)
      if (++count == n) {
        var peak = 0f
        var l2 = 0f
        var r2 = 0f
        var lr = 0f
        for (i in left.indices) {
          peak = max(peak, max(abs(left[i]), abs(right[i])))
          l2 += left[i] * left[i]
          r2 += right[i] * right[i]
          lr += left[i] * right[i]
        }
        val balance = (sqrt(r2) - sqrt(l2)) / (sqrt(r2) + sqrt(l2)).coerceAtLeast(1e-9f)
        val correlation = (lr / sqrt(l2 * r2).coerceAtLeast(1e-9f)).coerceIn(-1f, 1f)
        emit(SpectrumFrame(transform(left), transform(right), peak, sqrt((l2 + r2) / (2 * n)), rate,
          balance, correlation))
      }
      if (count >= max(n, rate / 25)) count = 0
    }
  }

  private fun transform(input: FloatArray): FloatArray {
    im.fill(0f)
    for (i in input.indices) re[Integer.reverse(i) ushr 22] = input[i] * window[i]
    var half = 1
    while (half < n) {
      val wr = cos(PI / half).toFloat()
      val wi = -sin(PI / half).toFloat()
      var x = 1f
      var y = 0f
      for (j in 0 until half) {
        for (a in j until n step (half * 2)) {
          val b = a + half
          val r = x * re[b] - y * im[b]
          val i = x * im[b] + y * re[b]
          re[b] = re[a] - r
          im[b] = im[a] - i
          re[a] += r
          im[a] += i
        }
        val next = x * wr - y * wi
        y = y * wr + x * wi
        x = next
      }
      half *= 2
    }
    val values = FloatArray(32)
    for (i in 1 until n / 2) {
      val k = bands[i]
      values[k] = max(values[k], re[i] * re[i] + im[i] * im[i])
    }
    for (i in values.indices) {
      val db = 20 * log10(max(1e-6f, sqrt(values[i]) * 4 / n))
      values[i] = (1 + db / 70).coerceIn(0f, 1f)
    }
    for ((low, high) in gaps) {
      for (k in low + 1 until high) {
        values[k] = values[low] + (values[high] - values[low]) * (k - low) / (high - low)
      }
    }
    return values
  }
}
