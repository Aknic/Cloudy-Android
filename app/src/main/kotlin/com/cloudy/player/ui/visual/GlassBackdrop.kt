package com.cloudy.player.ui.visual

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.cloudy.player.data.netease.MotionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

// Fast multi-pass separable box blur on a tiny (<=96px) bitmap in pure Kotlin.
// Running 3 passes at 96x96 takes ~1 ms off the main thread and gives a silky
// Gaussian-equivalent backdrop with ZERO per-frame GPU RenderEffect.blur cost.
internal fun fastBoxBlurPixels(pixels: IntArray, width: Int, height: Int, radius: Int, passes: Int = 3) {
  if (width <= 1 || height <= 1 || radius <= 0) return
  val r = radius.coerceAtMost(minOf(width, height) - 1)
  val div = 2 * r + 1
  val temp = IntArray(pixels.size)
  repeat(passes) {
    // Horizontal pass
    for (y in 0 until height) {
      val row = y * width
      var sr = 0
      var sg = 0
      var sb = 0
      for (dx in -r..r) {
        val c = pixels[row + dx.coerceIn(0, width - 1)]
        sr += (c ushr 16) and 0xFF
        sg += (c ushr 8) and 0xFF
        sb += c and 0xFF
      }
      for (x in 0 until width) {
        temp[row + x] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
        val outC = pixels[row + (x - r).coerceIn(0, width - 1)]
        val inC = pixels[row + (x + r + 1).coerceIn(0, width - 1)]
        sr += ((inC ushr 16) and 0xFF) - ((outC ushr 16) and 0xFF)
        sg += ((inC ushr 8) and 0xFF) - ((outC ushr 8) and 0xFF)
        sb += (inC and 0xFF) - (outC and 0xFF)
      }
    }
    // Vertical pass
    for (x in 0 until width) {
      var sr = 0
      var sg = 0
      var sb = 0
      for (dy in -r..r) {
        val c = temp[dy.coerceIn(0, height - 1) * width + x]
        sr += (c ushr 16) and 0xFF
        sg += (c ushr 8) and 0xFF
        sb += c and 0xFF
      }
      for (y in 0 until height) {
        pixels[y * width + x] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
        val outC = temp[(y - r).coerceIn(0, height - 1) * width + x]
        val inC = temp[(y + r + 1).coerceIn(0, height - 1) * width + x]
        sr += ((inC ushr 16) and 0xFF) - ((outC ushr 16) and 0xFF)
        sg += ((inC ushr 8) and 0xFF) - ((outC ushr 8) and 0xFF)
        sb += (inC and 0xFF) - (outC and 0xFF)
      }
    }
  }
}

private fun preBlurBitmap(source: Bitmap, targetSize: Int = 72, radius: Int = 6): ImageBitmap {
  val scaled = Bitmap.createScaledBitmap(source, targetSize, targetSize, true)
  val argb = if (scaled.config == Bitmap.Config.ARGB_8888 && scaled.isMutable) {
    scaled
  } else {
    scaled.copy(Bitmap.Config.ARGB_8888, true).also {
      if (scaled !== source) scaled.recycle()
    }
  }
  val pixels = IntArray(targetSize * targetSize)
  argb.getPixels(pixels, 0, targetSize, 0, 0, targetSize, targetSize)
  fastBoxBlurPixels(pixels, targetSize, targetSize, radius = radius, passes = 3)
  argb.setPixels(pixels, 0, targetSize, 0, 0, targetSize, targetSize)
  return argb.asImageBitmap()
}

// The page is a single softly lit sheet of artwork. Pre-blurring a 72x72 cover
// once off the main thread replaces full-screen per-frame GPU blur completely.
@Composable
internal fun GlassBackdrop(source: GlassSource?, cover: String?, palette: List<Color>) {
  val style = LocalGlassStyle.current
  val prefs = style.prefs
  val base = MaterialTheme.colorScheme.background
  val accent = MaterialTheme.colorScheme.primary
  val context = LocalContext.current

  val blurRadius = (prefs.customBgBlur.coerceIn(0f, 1f) * 10f).roundToInt()
  var customBgBitmap by remember { mutableStateOf<Pair<String, ImageBitmap>?>(null) }
  LaunchedEffect(prefs.customBgPath, blurRadius) {
    val path = prefs.customBgPath
    if (path.isBlank()) {
      customBgBitmap = null
      return@LaunchedEffect
    }
    val cacheKey = "$path#$blurRadius"
    if (customBgBitmap?.first == cacheKey) return@LaunchedEffect
    val loaded = withContext(Dispatchers.IO) {
      val file = File(path)
      if (!file.exists()) return@withContext null
      val decoded = BitmapFactory.decodeFile(path) ?: return@withContext null
      if (blurRadius <= 0) {
        decoded.asImageBitmap()
      } else {
        val ratio = decoded.height.toFloat() / decoded.width.coerceAtLeast(1).toFloat()
        val w = 160
        val h = (w * ratio).roundToInt().coerceIn(72, 320)
        val scaled = Bitmap.createScaledBitmap(decoded, w, h, true)
        val argb = scaled.copy(Bitmap.Config.ARGB_8888, true)
        if (scaled !== decoded) scaled.recycle()
        decoded.recycle()
        val pixels = IntArray(w * h)
        argb.getPixels(pixels, 0, w, 0, 0, w, h)
        fastBoxBlurPixels(pixels, w, h, radius = blurRadius.coerceAtLeast(1), passes = 3)
        argb.setPixels(pixels, 0, w, 0, 0, w, h)
        argb.asImageBitmap()
      }
    }
    customBgBitmap = loaded?.let { cacheKey to it }
  }

  var blurredCover by remember { mutableStateOf<Pair<String, ImageBitmap>?>(null) }
  LaunchedEffect(cover, prefs.mainCoverTint, prefs.powerSaver, prefs.customBgPath) {
    if (prefs.customBgPath.isNotBlank() || !prefs.mainCoverTint || prefs.powerSaver || cover.isNullOrBlank()) {
      blurredCover = null
      return@LaunchedEffect
    }
    if (blurredCover?.first == cover) return@LaunchedEffect
    val req = ImageRequest.Builder(context)
      .data(cover)
      .size(128)
      .allowHardware(false)
      .build()
    val res = runCatching { context.imageLoader.execute(req) }.getOrNull()
    val bmp = (res as? SuccessResult)?.drawable?.toBitmap()
    if (bmp != null) {
      val blurred = withContext(Dispatchers.Default) { preBlurBitmap(bmp) }
      blurredCover = cover to blurred
    }
  }

  Box(Modifier.fillMaxSize().recordGlass(source).background(base)) {
    val activeCustom = customBgBitmap
    if (activeCustom != null) {
      Image(
        bitmap = activeCustom.second,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        filterQuality = FilterQuality.Medium,
        modifier = Modifier.fillMaxSize(),
      )
      val dimAlpha = prefs.customBgDim.coerceIn(0f, 0.78f)
      if (dimAlpha > 0.005f) {
        val veilColor = if (style.dark) Color.Black else base
        Box(Modifier.fillMaxSize().background(veilColor.copy(alpha = dimAlpha)))
      }
      return@Box
    }
    if (!prefs.mainCoverTint || prefs.powerSaver) return@Box
    val first = palette.getOrNull(1) ?: accent
    val second = palette.getOrNull(2) ?: Color(0xFF8489E1)
    val third = palette.getOrNull(3) ?: Color(0xFF61BBCE)
    val light = if (style.dark) 0.43f else 0.36f
    Canvas(Modifier.fillMaxSize()) {
      fun glow(cx: Float, cy: Float, radius: Float, tone: Color) {
        val center = Offset(size.width * cx, size.height * cy)
        val r = size.maxDimension * radius
        drawCircle(Brush.radialGradient(listOf(tone.copy(light), Color.Transparent), center, r), r, center)
      }
      glow(0.08f, 0.05f, 0.63f, first)
      glow(0.96f, 0.37f, 0.52f, second)
      glow(0.12f, 0.78f, 0.46f, third)
      glow(1.04f, 1f, 0.38f, first)
    }
    val currentBlurred = blurredCover
    if (currentBlurred != null) {
      Crossfade(
        targetState = currentBlurred,
        modifier = Modifier.fillMaxSize().graphicsLayer {
          alpha = if (style.dark) 0.23f else 0.28f
          scaleX = 1.12f
          scaleY = 1.12f
        },
        animationSpec = tween(if (prefs.motionLevel == MotionLevel.OFF) 0 else 420),
        label = "glassArtwork",
      ) { (_, img) ->
        Image(
          bitmap = img,
          contentDescription = null,
          contentScale = ContentScale.Crop,
          filterQuality = FilterQuality.Medium,
          modifier = Modifier.fillMaxSize(),
        )
      }
    }
  }
}
