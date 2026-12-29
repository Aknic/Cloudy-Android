package com.cloudy.player.ui.catalog

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.cloudy.player.data.netease.Track
import com.cloudy.player.data.netease.MotionLevel
import com.cloudy.player.ui.visual.LocalGlassStyle
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import ui.feice.mochi.basic.*
import ui.feice.mochi.effect.symbol.MochiSymbol

private data class Destination(val title: String, val color: Color, val icon: ImageVector)

private val destinations = listOf(
  Destination("QQ 好友", Color(0xFF299DE2), Icons.Rounded.Person),
  Destination("QQ 空间", Color(0xFFF2AB29), Icons.Rounded.Star),
  Destination("微信好友", Color(0xFF11B86A), Icons.Rounded.ChatBubble),
  Destination("朋友圈", Color(0xFF19A291), Icons.Rounded.Camera),
  Destination("系统分享", Color(0xFF747ACA), Icons.Rounded.Share),
)

@Composable
internal fun MusicShareSheet(
  track: Track, link: String, image: Uri?, busy: Boolean, onText: () -> Unit,
  onCard: () -> Unit, onLyrics: (() -> Unit)?, onDismiss: () -> Unit, notify: (String) -> Unit,
) {
  val context = LocalContext.current
  val state = rememberMochiSheetState()
  val prefs = LocalGlassStyle.current.prefs
  val dismiss by rememberUpdatedState(onDismiss)
  var preview by remember(image) { mutableStateOf(false) }
  LaunchedEffect(state) {
    state.show()
    snapshotFlow { state.isVisible }.first { !it }
    // isVisible tracks the request. Leave the sheet mounted for its exit spring.
    if (prefs.motionLevel != MotionLevel.OFF && !prefs.powerSaver) delay(340)
    dismiss()
  }
  val message = ("《" + track.name + "》 · " + track.artistNames() + "  " + link).trim()
  val targets = remember(message, image, context) {
    destinations.map { target ->
      MochiShareTarget(target.title, target.title, icon = {
        Box(Modifier.fillMaxSize().background(target.color), contentAlignment = Alignment.Center) {
          Icon(target.icon, null, Modifier.size(26.dp), tint = Color.White)
        }
      }) {
        sendMusic(context, target.title, message, image)
        state.hide()
      }
    }.toImmutableList()
  }
  val latestCard by rememberUpdatedState(onCard)
  val latestText by rememberUpdatedState(onText)
  val latestLyrics by rememberUpdatedState(onLyrics)
  val latestNotify by rememberUpdatedState(notify)
  val actions = remember(link, image, busy, onLyrics != null) {
    buildList {
      if (link.isNotBlank()) add(MochiShareAction("copy", "复制分享链接",
        icon = { Icon(Icons.Rounded.ContentCopy, null, tint = it) }) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("歌曲", link))
        latestNotify("链接已复制")
        state.hide()
      })
      if (image != null) add(MochiShareAction("text", "切换为文字分享",
        icon = { Icon(Icons.Rounded.Link, null, tint = it) }) { latestText() })
      add(MochiShareAction("card", if (busy) "正在生成图片…" else "歌曲卡片", group = 1,
        icon = { Icon(Icons.Rounded.Image, null, tint = it) }) { if (!busy) latestCard() })
      if (onLyrics != null) add(MochiShareAction("lyrics", "歌词图片", group = 1,
        icon = { Icon(Icons.Rounded.FormatQuote, null, tint = it) }) { if (!busy) latestLyrics?.invoke() })
    }.toImmutableList()
  }
  MochiShareSheet(
    state = state, targets = targets, actions = actions, dismissOnSelect = false, hideNavigationBar = false,
    preview = MochiSharePreview(track.name, track.artistNames(),
      optionsLabel = if (image != null) "预览图片" else null,
      onOptionsClick = if (image != null) ({ preview = true }) else null,
      thumbnail = {
        val cover = image ?: track.coverUrl(180)
        if (cover is String && cover.isBlank()) {
          Icon(Icons.Rounded.MusicNote, null, Modifier.size(26.dp))
        } else {
          AsyncImage(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
      }),
  )
  if (preview && image != null) Dialog(onDismissRequest = { preview = false }) {
    Box {
      AsyncImage(image, "图文预览", Modifier.fillMaxWidth(), contentScale = ContentScale.Fit)
      MochiIconButton({ preview = false }, Modifier.align(Alignment.TopEnd)) {
        MochiSymbol(Icons.Rounded.Close, "关闭预览")
      }
    }
  }
}
