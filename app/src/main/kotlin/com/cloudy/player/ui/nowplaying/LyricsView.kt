package com.cloudy.player.ui.nowplaying

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import com.cloudy.player.ui.mochi.canScrollAny
import com.cloudy.player.ui.mochi.cloudyShortListBounce
import com.cloudy.player.ui.mochi.rememberCloudyOverscrollEffect
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloudy.player.data.netease.AppPreferences
import com.cloudy.player.data.netease.LyricAlign
import com.cloudy.player.data.netease.MotionLevel
import com.cloudy.player.lyrics.LyricLine
import com.cloudy.player.lyrics.LyricParser
import com.cloudy.player.ui.theme.resolveFontFamily
import kotlinx.coroutines.delay
import kotlin.math.abs
import ui.feice.mochi.effect.elastic.mochiPressDeform
import ui.feice.mochi.effect.mask.mochiScrollFadeMask
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.effect.scroll.mochiScrollIndicator
import ui.feice.mochi.shape.MochiRoundedRectangle

@Composable
fun LyricsView(
  lines: List<LyricLine>,
  positionFlow: StateFlow<Long>,
  loading: Boolean,
  prefs: AppPreferences,
  glowAccent: Color,
  onToggleTranslation: () -> Unit,
  onToggleRoman: () -> Unit,
  onSeekTo: (Long) -> Unit,
  calm: Boolean = false,
  modifier: Modifier = Modifier,
) {
  val positionMs by positionFlow.collectAsState()
  val listState = rememberLazyListState()
  val activeIdx = LyricParser.activeIndex(lines, positionMs)

  val lyricFontFamily = remember(
    prefs.lyricFontFollowUi,
    prefs.uiFont,
    prefs.lyricFont,
    prefs.customUiFontPath,
    prefs.customLyricFontPath,
  ) {
    resolveFontFamily(prefs.effectiveLyricFont, prefs.effectiveLyricCustomFontPath)
  }

  val dragging by listState.interactionSource.collectIsDraggedAsState()
  var browsing by remember(lines) { mutableStateOf(false) }
  LaunchedEffect(dragging, lines) {
    if (dragging) browsing = true
    else if (browsing) {
      delay(3200)
      browsing = false
    }
  }
  LaunchedEffect(activeIdx, lines, browsing, prefs.motionLevel, prefs.showTranslation, prefs.showRoman) {
    if (!browsing && lines.isNotEmpty()) {
      val index = activeIdx.coerceAtLeast(0)
      if (prefs.motionLevel == MotionLevel.OFF || prefs.powerSaver) listState.scrollToItem(index)
      else listState.animateScrollToItem(index)
    }
  }

  Column(modifier = modifier) {
    BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
      when {
        loading -> {
          Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Color.White)
          }
        }
        lines.isEmpty() -> {
          Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
              text = "纯音乐或暂无歌词",
              style = MaterialTheme.typography.titleMedium,
              fontFamily = lyricFontFamily,
              color = Color.White.copy(alpha = 0.65f),
            )
          }
        }
        else -> {
          val lyricOverscroll = rememberCloudyOverscrollEffect()
          LazyColumn(
            state = listState,
            overscrollEffect = lyricOverscroll,
            flingBehavior = MochiScrollDefaults.flingBehavior(),
            modifier = Modifier
              .fillMaxSize()
              .cloudyShortListBounce(lyricOverscroll, listState::canScrollAny)
              .mochiScrollFadeMask(listState, extent = 28.dp, vertical = true)
              .mochiScrollIndicator(listState),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = maxHeight * 0.36f, bottom = maxHeight * 0.64f),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            itemsIndexed(lines, key = { i, l -> "${i}_${l.startMs}" }) { index, line ->
              val isActive = index == activeIdx
              val distance = if (activeIdx >= 0) abs(index - activeIdx) else 0
              LyricLineItem(
                line = line,
                listState = listState,
                index = index,
                perspective = prefs.lyricPerspective,
                isActive = isActive,
                distance = if (browsing) 0 else distance,
                positionMs = if (isActive) positionMs else 0L,
                prefs = prefs,
                fontFamily = lyricFontFamily,
                glowAccent = glowAccent,
                onClick = { browsing = false; onSeekTo(line.startMs) },
              )
            }
          }
        }
      }
    }

    val hasTrans = lines.any { it.translation.isNotBlank() }
    val hasRoman = lines.any { it.roman.isNotBlank() }
    val toolbarTime = if (prefs.motionLevel == MotionLevel.OFF || prefs.powerSaver) 0 else 200
    AnimatedVisibility(
      visible = !calm && (hasTrans || hasRoman),
      enter = fadeIn(tween(toolbarTime)),
      exit = fadeOut(tween(toolbarTime)),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 24.dp, vertical = 3.dp)
          .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (hasTrans) {
          LyricToggleChip(label = "译", active = prefs.showTranslation, onClick = onToggleTranslation)
        }
        if (hasRoman) {
          LyricToggleChip(label = "音", active = prefs.showRoman, onClick = onToggleRoman)
        }
      }
    }
  }
}

@Composable
private fun LyricLineItem(
  listState: LazyListState,
  index: Int,
  perspective: Boolean,
  line: LyricLine,
  isActive: Boolean,
  distance: Int,
  positionMs: Long,
  prefs: AppPreferences,
  fontFamily: FontFamily,
  glowAccent: Color,
  onClick: () -> Unit,
) {
  val duration = if (prefs.motionLevel == MotionLevel.OFF || prefs.powerSaver) 0 else 300
  val focus by animateFloatAsState(if (isActive) 1f else 0f, tween(duration), label = "focus")
  val baseColor by animateColorAsState(
    targetValue = if (isActive) Color.White else Color.White.copy(alpha = 0.44f),
    animationSpec = tween(duration),
    label = "lyricColor",
  )

  val scale = prefs.lyricFontScale.coerceIn(0.75f, 1.50f)
  val sizes = resolveLyricFontSizes(prefs)
  val activeSize = sizes.mainSp.sp
  val activeLineHeight = sizes.mainLineHeightSp.sp
  val textAlign = if (prefs.lyricAlign == LyricAlign.CENTER) TextAlign.Center else TextAlign.Start
  val colAlign = if (prefs.lyricAlign == LyricAlign.CENTER) Alignment.CenterHorizontally else Alignment.Start

  val blurRadius = if (!isActive && prefs.lyricBlur && !prefs.powerSaver &&
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && distance > 0
  ) {
    (distance.coerceAtMost(4) * 1.3f * prefs.lyricBlurLevel.coerceIn(0f, 1f)).dp
  } else {
    0.dp
  }

  val activeShadow = if (isActive && prefs.npGlow && !prefs.powerSaver && prefs.glowLevel > 0.02f) {
    Shadow(
      color = glowAccent.copy(alpha = (0.45f * prefs.glowLevel).coerceIn(0f, 0.7f)),
      offset = Offset.Zero,
      blurRadius = 18f * prefs.glowLevel,
    )
  } else {
    null
  }

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .graphicsLayer {
        val depth = (distance.coerceAtMost(4) * 0.055f)
        transformOrigin = TransformOrigin(if (textAlign == TextAlign.Center) 0.5f else 0f, 0.5f)
        scaleX = 1f - (1f - focus) * 0.09f
        scaleY = scaleX
        alpha = 1f - depth * 1.8f
        if (perspective && prefs.lyricTilt > 0f) {
          val viewport = listState.layoutInfo
          val item = viewport.visibleItemsInfo.firstOrNull { it.index == index }
          if (item != null) {
            val pitch = 21.sp.toPx() * scale * 1.25f + 26.dp.toPx()
            val radius = maxOf(pitch / 0.16f, viewport.beforeContentPadding / 0.95f) /
              (2 * prefs.lyricTilt.coerceIn(0.01f, 1f))
            val delta = item.offset + item.size / 2f - viewport.viewportSize.height * 0.04f
            val pose = drumPose(delta, radius, 1100.dp.toPx())
            translationY = pose.shift
            scaleX *= pose.scale
            rotationX = -(delta / radius).coerceIn(-1.45f, 1.45f) * 57.29578f
            cameraDistance = 1100.dp.toPx()
            scaleY = scaleX
            alpha = pose.light
          }
        }
      }
      .clickable(onClick = onClick)
      .then(if (blurRadius > 0.dp) Modifier.blur(blurRadius) else Modifier)
      .padding(vertical = 4.dp, horizontal = 4.dp),
    horizontalAlignment = colAlign,
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    if (prefs.showRoman && line.roman.isNotBlank()) {
      Text(
        text = line.roman,
        fontSize = sizes.romanSp.sp,
        lineHeight = sizes.romanLineHeightSp.sp,
        fontFamily = fontFamily,
        textAlign = textAlign,
        color = Color.White.copy(alpha = if (isActive) 0.78f else 0.36f),
        modifier = Modifier.fillMaxWidth(),
      )
    }

    val timed = isActive && !prefs.lyricWholeLine && line.words.isNotEmpty()
    var layout by remember(line) { mutableStateOf<TextLayoutResult?>(null) }
    val words = remember(line) { line.words.joinToString("") { it.text } }
    Text(
      text = if (timed) words else line.text,
      style = TextStyle(
        fontSize = activeSize,
        lineHeight = activeLineHeight,
        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
        fontFamily = fontFamily,
        textAlign = textAlign,
        color = if (timed) Color.White.copy(0.42f) else baseColor,
        shadow = activeShadow,
      ),
      onTextLayout = { if (timed) layout = it },
      modifier = Modifier.fillMaxWidth().drawWithContent {
        drawContent()
        val result = layout ?: return@drawWithContent
        if (!timed || result.layoutInput.text.text != words) return@drawWithContent
        val cursor = sungOffset(line, positionMs)
        val offset = cursor.toInt().coerceIn(0, words.lastIndex.coerceAtLeast(0))
        if (words.isEmpty()) return@drawWithContent
        val row = result.getLineForOffset(offset)
        val box = result.getBoundingBox(offset)
        val edge = if (cursor >= words.length) size.width else box.left + box.width * (cursor - offset)
        if (row > 0) clipRect(bottom = result.getLineTop(row)) { drawText(result, color = Color.White) }
        clipRect(top = result.getLineTop(row), bottom = result.getLineBottom(row), right = edge) {
          drawText(result, color = Color.White)
        }
      },
    )

    if (prefs.showTranslation && line.translation.isNotBlank()) {
      Spacer(Modifier.height(1.dp))
      Text(
        text = line.translation,
        fontSize = (if (isActive) sizes.translationActiveSp else sizes.translationInactiveSp).sp,
        lineHeight = sizes.translationLineHeightSp.sp,
        fontFamily = fontFamily,
        textAlign = textAlign,
        color = Color.White.copy(alpha = if (isActive) 0.84f else 0.38f),
        modifier = Modifier.fillMaxWidth(),
      )
    }
  }
}

internal data class LyricFontSizes(
  val mainSp: Float,
  val mainLineHeightSp: Float,
  val translationActiveSp: Float,
  val translationInactiveSp: Float,
  val translationLineHeightSp: Float,
  val romanSp: Float,
  val romanLineHeightSp: Float,
)

internal fun resolveLyricFontSizes(prefs: AppPreferences): LyricFontSizes {
  val mainScale = prefs.lyricFontScale.coerceIn(0.75f, 1.50f)
  val transScale = prefs.lyricTranslationScale.coerceIn(0.70f, 1.60f)
  val romanScale = prefs.lyricRomanScale.coerceIn(0.70f, 1.60f)
  val main = 21f * mainScale
  val transActive = (15f * mainScale * transScale).coerceIn(10f, 36f)
  val transInactive = (14f * mainScale * transScale).coerceIn(9.5f, 34f)
  val roman = (13f * mainScale * romanScale).coerceIn(9f, 32f)
  return LyricFontSizes(
    mainSp = main,
    mainLineHeightSp = 29f * mainScale,
    translationActiveSp = transActive,
    translationInactiveSp = transInactive,
    translationLineHeightSp = transActive * 1.38f,
    romanSp = roman,
    romanLineHeightSp = roman * 1.38f,
  )
}

internal fun sungOffset(line: LyricLine, time: Long): Float {
  var offset = 0f
  for (word in line.words) {
    if (time < word.startMs) break
    if (time < word.endMs) {
      return offset + word.text.length * (time - word.startMs).toFloat() / (word.endMs - word.startMs)
    }
    offset += word.text.length
  }
  return offset
}

@Composable
private fun LyricToggleChip(label: String, active: Boolean, onClick: () -> Unit) {
  Surface(
    shape = MochiRoundedRectangle(10.dp),
    color = if (active) Color.White.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.10f),
    modifier = Modifier.mochiPressDeform().clickable(onClick = onClick),
  ) {
    Text(
      text = label,
      color = if (active) Color.White else Color.White.copy(alpha = 0.65f),
      style = MaterialTheme.typography.labelMedium,
      fontWeight = FontWeight.SemiBold,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
    )
  }
}
