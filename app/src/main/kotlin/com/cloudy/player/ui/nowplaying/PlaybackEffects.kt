package com.cloudy.player.ui.nowplaying

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.*

internal const val PLAYER_IDLE_MS = 5_000L

internal fun canHidePlaybackControls(page: Int, enabled: Boolean, playing: Boolean, interacting: Boolean): Boolean =
  enabled && playing && !interacting && page in 0..1

private fun noise(seed: Long, channel: Int): Float {
  var x = (seed * 1103515245 + channel * 123457L).toInt()
  x = (x xor (x ushr 16)) * 0x45d9f3b
  return ((x xor (x ushr 16)) and 65535) / 65535f
}

// ui_player.go: 36 overlapping puffs in a 1.4 second window, anchored to
// playback time so pausing or seeking cannot leave a free-running emitter.
internal fun DrawScope.drawComet(head: Offset, time: Long, bass: Float, tint: Color) {
  val ink = lerp(tint, Color.White, 0.55f)
  for (j in 0 until 36) {
    val seed = time / 39 - j
    if (seed < 0 || noise(seed, 1) > 0.6f + 0.4f * bass) continue
    val age = (time - seed * 39) / 1400f
    if (age >= 1f) continue
    val x = head.x - age * (16 + noise(seed, 2) * 28) * density
    val y = head.y - age * (13 + noise(seed, 3) * 16 + 4 * sin(5 * age + seed.toFloat())) * density
    val center = Offset(x, y)
    val radius = (2 + age * (6 + 7 * noise(seed, 4))) * density
    val alpha = (1f - age).pow(1.5f) * (0.26f + 0.22f * bass)
    drawCircle(Brush.radialGradient(listOf(ink.copy(alpha), ink.copy(0f)), center, radius), radius, center)
  }
  val radius = (10 + 9 * bass) * density
  drawCircle(Brush.radialGradient(listOf(ink.copy(0.85f), ink.copy(0f)), head, radius), radius, head)
}

internal data class DrumPose(val shift: Float, val scale: Float, val squash: Float, val light: Float)

// Measured centers in the lazy viewport keep multi-line translations on the same
// arc as the original. Project the whole hit target with its text.
internal fun drumPose(distance: Float, radius: Float, depth: Float): DrumPose {
  val angle = (distance / radius).coerceIn(-1.45f, 1.45f)
  val cosine = cos(angle)
  return DrumPose(
    radius * sin(angle) - distance,
    depth / (depth + radius * (1 - cosine)),
    cosine, (1f - abs(angle) / 1.45f * 1.15f).coerceAtLeast(0f),
  )
}
