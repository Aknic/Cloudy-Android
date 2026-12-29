package com.cloudy.player.ui.catalog

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.cloudy.player.data.netease.*
import com.cloudy.player.player.TogetherState
import com.cloudy.player.ui.visual.AnchoredGlassMenu
import com.cloudy.player.ui.visual.CloudyGrowDialog
import com.cloudy.player.ui.visual.GlassPlace
import com.cloudy.player.ui.visual.GlassSurface
import com.cloudy.player.ui.visual.LocalWindowScene
import com.cloudy.player.ui.mochi.canScrollAny
import com.cloudy.player.ui.mochi.cloudyShortListBounce
import com.cloudy.player.ui.mochi.rememberCloudyOverscrollEffect
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults

@Composable
private fun Face(person: UserProfile?, size: Dp) {
  Box(Modifier.size(size).clip(CircleShape).background(Color(0xFFFFEFEF)), contentAlignment = Alignment.Center) {
    Icon(Icons.Rounded.Person, null, Modifier.fillMaxSize(.86f), tint = Color(0xFFEDB3B8))
    if (!person?.avatarUrl.isNullOrBlank())
      AsyncImage(person.avatarUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
  }
}

@Composable
internal fun TogetherFaces(room: TogetherState, size: Dp) {
  Row(Modifier.semantics { contentDescription = "一起听 · " + room.label },
    horizontalArrangement = Arrangement.spacedBy(-size * .27f)) {
    Face(room.me, size)
    Face(room.peer, size)
  }
}

@Composable
internal fun TogetherRow(icon: ImageVector, label: String, value: String, click: () -> Unit) {
  val ink = LocalContentColor.current
  Row(Modifier.fillMaxWidth().padding(horizontal = 7.dp).clip(RoundedCornerShape(12.dp))
    .clickable(onClick = click).heightIn(min = 44.dp).padding(horizontal = 10.dp),
    verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, Modifier.size(19.dp), tint = ink.copy(.66f))
    Text(label, Modifier.padding(start = 13.dp, end = 8.dp), style = MaterialTheme.typography.bodyMedium)
    Text(value, Modifier.weight(1f), color = ink.copy(.56f), maxLines = 1, overflow = TextOverflow.Ellipsis,
      textAlign = androidx.compose.ui.text.style.TextAlign.End, style = MaterialTheme.typography.bodySmall)
  }
}

@Composable
internal fun TogetherMenu(track: Track, anchor: Rect?, dismiss: () -> Unit, queue: () -> Unit) {
  val service = LocalCatalog.current.app.together
  val room by service.state.collectAsState()
  val context = LocalContext.current
  LaunchedEffect(room.me?.userId) { if (room.me != null) service.open() }
  AnchoredGlassMenu(anchor, dismiss, width = 350.dp, widthFraction = .97f) { close ->
    TogetherPanel(room, track.name, close, { close(); queue() }, service::open, service::leave,
      service::join) { friend ->
      service.invite(friend) { link ->
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("一起听", link))
      }
    }
  }
}

@Composable
internal fun TogetherPanel(
  room: TogetherState, title: String, close: () -> Unit, queue: () -> Unit,
  refresh: () -> Unit, leave: () -> Unit, join: (String) -> Unit, invite: (UserProfile?) -> Unit,
) {
  val ink = LocalContentColor.current
  val muted = ink.copy(.63f)
  var paste by remember(room.active) { mutableStateOf(false) }
  var link by remember { mutableStateOf("") }
  var confirm by remember(room.me, room.peer) { mutableStateOf<UserProfile?>(null) }
  val panelScroll = rememberScrollState()
  val panelOverscroll = rememberCloudyOverscrollEffect()
  Column(
    Modifier
      .fillMaxWidth()
      .cloudyShortListBounce(panelOverscroll, panelScroll::canScrollAny)
      .verticalScroll(panelScroll, flingBehavior = MochiScrollDefaults.flingBehavior(), overscrollEffect = panelOverscroll)
      .padding(horizontal = 8.dp, vertical = 6.dp),
  ) {
    if (room.active) {
      Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        TogetherFaces(room, 50.dp)
        Text(if (room.peer == null) "等待好友加入" else "和 " + room.peer.nickname + " 一起听",
          Modifier.padding(top = 6.dp), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (room.peer == null) {
          Text("好友打开邀请链接后即可加入", color = muted, style = MaterialTheme.typography.bodySmall)
        } else {
          Text(if (room.synced) "已同步" else "正在同步…", color = muted, style = MaterialTheme.typography.bodySmall)
          Text("一起听了 " + room.minutes + " 分钟，" + room.songs + " 首", color = muted, style = MaterialTheme.typography.bodySmall)
        }
      }
    } else {
      Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("一起听", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        MochiIconButton(close, style = MochiButtonStyle.Text) { Icon(Icons.Rounded.Close, "关闭", Modifier.size(19.dp), tint = muted) }
      }
      Text("从《" + title + "》开始，和一位好友同时听，谁都能切歌",
        Modifier.padding(horizontal = 12.dp), color = muted, style = MaterialTheme.typography.bodyMedium)
    }
    if (room.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(12.dp).height(2.dp))
    if (room.me == null) {
      Text("请先在账号设置中登录网易云音乐", Modifier.padding(12.dp))
      return@Column
    }
    if (room.issue.isNotBlank()) Text(room.issue, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error)
    if (room.notice.isNotEmpty()) Text(room.notice, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
    if (room.peer == null) {
      if (!paste) {
        Text("邀请好友", Modifier.padding(start = 12.dp, top = 14.dp, bottom = 6.dp), color = muted,
          style = MaterialTheme.typography.labelMedium)
        val contactsScroll = rememberScrollState()
        val contactsOverscroll = rememberCloudyOverscrollEffect()
        Column(
          Modifier
            .heightIn(max = 206.dp)
            .cloudyShortListBounce(contactsOverscroll, contactsScroll::canScrollAny)
            .verticalScroll(contactsScroll, flingBehavior = MochiScrollDefaults.flingBehavior(), overscrollEffect = contactsOverscroll),
        ) {
          room.contacts.forEach { friend ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp),
              verticalAlignment = Alignment.CenterVertically) {
              Face(friend, 31.dp)
              Text(friend.nickname, Modifier.weight(1f).padding(horizontal = 10.dp),
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
              val sent = friend.userId in room.invited
              MochiButton({ confirm = friend }, enabled = !room.busy && !sent, style = MochiButtonStyle.Text) {
                Text(if (sent) "已邀请" else "邀请", color = if (sent) muted else Color(0xFFED3949))
              }
            }
          }
        }
        if (!room.busy && room.contacts.isEmpty()) Action(Icons.Rounded.Refresh, "重新读取最近联系人", refresh)
        HorizontalDivider(Modifier.padding(10.dp), color = ink.copy(.09f))
        Action(Icons.Rounded.Link, "复制邀请链接") { if (!room.busy) invite(null) }
        if (!room.active) Action(Icons.Rounded.ContentPaste, "粘贴链接加入…") { paste = true }
      } else {
        OutlinedTextField(link, { link = it }, Modifier.padding(10.dp).fillMaxWidth(),
          label = { Text("粘贴网易云邀请链接") }, maxLines = 3)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End)) {
          MochiButton({ paste = false }, style = MochiButtonStyle.Text) { Text("取消") }
          MochiButton({ join(link) }, enabled = !room.busy && link.isNotBlank()) { Text("加入一起听") }
        }
      }
    }
    if (room.active) {
      Box(Modifier.clip(RoundedCornerShape(16.dp)).background(ink.copy(.045f))) {
        TogetherRow(Icons.AutoMirrored.Rounded.QueueMusic, "共享列表", room.size.toString() + " 首", queue)
      }
      Action(Icons.AutoMirrored.Rounded.ExitToApp, "退出一起听") { if (!room.busy) leave() }
    }
  }
  confirm?.let { friend ->
    CloudyGrowDialog(visible = true, onDismiss = { confirm = null }) {
      GlassSurface(Modifier.fillMaxWidth(0.86f), place = GlassPlace.DIALOG, source = LocalWindowScene.current, corner = 24.dp) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text("邀请 " + friend.nickname + " 一起听？", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
          Text("将通过网易云音乐私信发送邀请，并共享网易云播放队列。", style = MaterialTheme.typography.bodyMedium)
          Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MochiButton({ confirm = null }, style = MochiButtonStyle.Text) { Text("取消") }
            MochiButton({ confirm = null; invite(friend) }, style = MochiButtonStyle.Tonal) { Text("发送邀请") }
          }
        }
      }
    }
  }
}
