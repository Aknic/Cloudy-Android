package com.cloudy.player.ui.catalog

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.cloudy.player.data.netease.*
import com.cloudy.player.ui.visual.AnchoredGlassMenu
import com.cloudy.player.ui.visual.SingleChoiceChips
import com.cloudy.player.ui.mochi.canScrollAny
import com.cloudy.player.ui.mochi.cloudyShortListBounce
import com.cloudy.player.ui.mochi.rememberCloudyOverscrollEffect
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun SongComments(track: Track, anchor: Rect?, dismiss: () -> Unit) {
  val catalog = LocalCatalog.current
  AnchoredGlassMenu(anchor, dismiss, width = 416.dp, widthFraction = 1f) { close ->
    key(catalog.uid) { SongThread(track, catalog, close) }
  }
}

@Composable
private fun ColumnScope.SongThread(track: Track, catalog: CatalogState, close: () -> Unit) {
  val scope = rememberCoroutineScope()
  val focus = LocalFocusManager.current
  val ink = LocalContentColor.current
  val muted = ink.copy(.6f)
  var latest by remember { mutableIntStateOf(1) }
  var draft by remember { mutableStateOf("") }
  var sending by remember { mutableStateOf(false) }
  var loading by remember { mutableStateOf(true) }
  var error by remember { mutableStateOf(false) }
  var total by remember { mutableStateOf<Int?>(null) }
  var more by remember { mutableStateOf(false) }
  var offset by remember { mutableIntStateOf(0) }
  var revision by remember { mutableIntStateOf(0) }
  val recent = remember { mutableStateListOf<MusicComment>() }
  val hot = remember { mutableStateListOf<MusicComment>() }
  val updates = remember { mutableStateMapOf<Long, MusicComment>() }
  val pending = remember { mutableStateMapOf<Long, Boolean>() }
  val list = rememberLazyListState()
  val date = remember { DateTimeFormatter.ofPattern("M月d日").withZone(ZoneId.systemDefault()) }
  LaunchedEffect(revision) {
    loading = true
    error = false
    runCatching { catalog.api.comments("R_SO_4_${track.id}", offset) }.onSuccess { page ->
      if (offset == 0) {
        hot.addAll(page.hotComments.distinctBy { it.commentId })
        total = page.total
      }
      val ids = recent.mapTo(hashSetOf()) { it.commentId }
      recent.addAll(page.comments.filter { ids.add(it.commentId) })
      offset += page.comments.size
      more = page.more && page.comments.isNotEmpty()
    }.onFailure { error = true }
    loading = false
  }
  Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Text("评论", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
    Text(total?.toString().orEmpty(), Modifier.weight(1f).padding(start = 4.dp), color = muted,
      style = MaterialTheme.typography.labelMedium, maxLines = 1)
    SingleChoiceChips(listOf("精彩", "最新"), latest, spacing = 6.dp) {
      latest = it
      scope.launch { list.scrollToItem(0) }
    }
    MochiIconButton(close, size = 36.dp, style = MochiButtonStyle.Text) { Icon(Icons.Rounded.Close, "关闭评论", Modifier.size(18.dp)) }
  }
  Text("${track.name} · ${track.artistNames()}", Modifier.padding(horizontal = 14.dp),
    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = muted)
  Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp).clip(CircleShape)
    .background(ink.copy(.065f)).border(1.dp, ink.copy(.10f), CircleShape).padding(start = 14.dp, end = 3.dp),
    verticalAlignment = Alignment.CenterVertically) {
    BasicTextField(draft, { draft = it }, Modifier.weight(1f).padding(vertical = 7.dp),
      enabled = !sending, maxLines = 3, textStyle = MaterialTheme.typography.bodySmall.copy(color = ink),
      cursorBrush = SolidColor(ink), decorationBox = { field ->
        if (draft.isEmpty()) Text(if (catalog.uid == null) "登录后可评论" else "说点什么，评论将同步到网易云",
          style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        field()
      })
    MochiButton(enabled = draft.isNotBlank() && !sending && !loading && catalog.uid != null, onClick = {
      val uid = catalog.uid ?: return@MochiButton
      sending = true
      scope.launch {
        runCatching { catalog.api.postSongComment(track.id, draft, uid) }.onSuccess { comment ->
          recent.add(0, comment)
          offset++
          total = (total ?: 0) + 1
          draft = ""
          latest = 1
          focus.clearFocus()
          list.scrollToItem(0)
        }.onFailure { catalog.toast("未确认发送，请刷新后再试") }
        sending = false
      }
    }, style = MochiButtonStyle.Text, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(if (sending) "发送中" else "发送") }
  }
  val rows = if (latest == 1) recent else hot
  val commentOverscroll = rememberCloudyOverscrollEffect()
  LazyColumn(
    Modifier
      .fillMaxWidth()
      .weight(1f)
      .cloudyShortListBounce(commentOverscroll, list::canScrollAny),
    state = list,
    overscrollEffect = commentOverscroll,
    flingBehavior = MochiScrollDefaults.flingBehavior(),
    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(17.dp),
  ) {
    items(rows, key = { it.commentId }) { raw ->
      val id = raw.commentId
      val entry = updates[id] ?: raw
      Row {
        AsyncImage(entry.user.avatarUrl, null, Modifier.size(30.dp).clip(CircleShape).background(ink.copy(.08f)),
          contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f).padding(start = 9.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(entry.user.nickname, Modifier.weight(1f), fontWeight = FontWeight.Bold, color = muted,
              style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val tint = if (entry.liked) MaterialTheme.colorScheme.primary else muted
            Row(Modifier.clip(CircleShape).clickable(enabled = id !in pending) {
              val uid = catalog.uid
              if (uid == null) { catalog.toast("请先登录"); return@clickable }
              pending[id] = true
              scope.launch {
                runCatching { catalog.api.likeSongComment(track.id, id, !entry.liked, uid) }.onSuccess {
                  updates[id] = entry.copy(liked = !entry.liked,
                    likedCount = (entry.likedCount + if (entry.liked) -1 else 1).coerceAtLeast(0))
                }.onFailure { catalog.toast("点赞操作失败，请稍后重试") }
                pending.remove(id)
              }
            }.padding(horizontal = 5.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
              Icon(if (entry.liked) Icons.Rounded.ThumbUp else Icons.Outlined.ThumbUp,
                if (entry.liked) "取消赞" else "点赞", Modifier.size(15.dp), tint)
              Text(" ${entry.likedCount}", color = tint, style = MaterialTheme.typography.labelSmall)
            }
          }
          Text(entry.content, style = MaterialTheme.typography.bodyMedium)
          Text(listOfNotNull(entry.time.takeIf { it > 0 }?.let { date.format(Instant.ofEpochMilli(it)) },
            entry.ipLocation?.location?.takeIf { it.isNotBlank() }).joinToString(" · "),
            Modifier.padding(top = 5.dp), color = ink.copy(.48f), style = MaterialTheme.typography.labelSmall)
        }
      }
    }
    item {
      Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        when {
          loading -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
          error || (latest == 1 && more) -> MochiButton({ revision++ }, enabled = !sending, style = MochiButtonStyle.Text) {
            Text(if (error) "加载失败，点击重试" else "加载更多")
          }
          rows.isEmpty() -> Text(if (latest == 1) "暂无评论" else "暂无精彩评论", color = muted)
        }
      }
    }
  }
}
