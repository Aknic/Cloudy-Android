package com.cloudy.player.ui.catalog

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.List
import coil.compose.AsyncImage
import com.cloudy.player.data.netease.*
import com.cloudy.player.ui.visual.*
import kotlinx.coroutines.launch

import android.content.*
import android.os.SystemClock
import androidx.compose.ui.graphics.vector.ImageVector
import com.cloudy.player.player.PlaybackUiState
import com.cloudy.player.player.canShareRoom
import com.cloudy.player.player.SLEEP_TIMER_AFTER_SONG
import com.cloudy.player.player.SLEEP_TIMER_OFF
import com.cloudy.player.player.SleepTimerChoices
import com.cloudy.player.player.formatSleepTimerStatus
import com.cloudy.player.ui.mochi.canScrollAny
import com.cloudy.player.ui.mochi.cloudyShortListBounce
import com.cloudy.player.ui.mochi.rememberCloudyOverscrollEffect
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.effect.symbol.*
import ui.feice.mochi.effect.content.MochiBlurText
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiSlider
import ui.feice.mochi.effect.elastic.mochiPressDeform
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

@Composable
internal fun PlayerActions(track: Track, open: (String, Rect?) -> Unit) {
  val device = remember { BoundsRef() }
  val add = remember { BoundsRef() }
  val comments = remember { BoundsRef() }
  val isNetease = !track.isLocal && track.platform == MusicPlatform.NETEASE
  // Exact 5-slot SpaceBetween geometry matching ControlsRow ([48dp, 48dp, 58dp, 48dp, 48dp])
  // so Headphones <-> Repeat, Add(+) <-> Previous, Heart <-> Next, Comments <-> Queue align vertically.
  CompositionLocalProvider(LocalContentColor provides Color.White) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      MochiIconButton(
        onClick = { open("devices", device.rect) },
        size = 48.dp,
        style = MochiButtonStyle.Text,
        modifier = Modifier.onGloballyPositioned { device.rect = it.boundsInWindow() },
      ) {
        Icon(Icons.Rounded.Headphones, "切换播放设备")
      }
      if (!track.isLocal) {
        MochiIconButton(
          onClick = { open("add", add.rect) },
          size = 48.dp,
          style = MochiButtonStyle.Text,
          modifier = Modifier.onGloballyPositioned { add.rect = it.boundsInWindow() },
        ) {
          Icon(Icons.Rounded.AddCircleOutline, "加入歌单")
        }
      } else {
        Spacer(Modifier.size(48.dp))
      }
      val room by LocalCatalog.current.app.together.state.collectAsState()
      val roomAnchor = remember { BoundsRef() }
      Box(Modifier.size(58.dp).onGloballyPositioned { roomAnchor.rect = it.boundsInWindow() },
        contentAlignment = Alignment.Center) {
        if (room.active) MochiIconButton({ open("together", roomAnchor.rect) }, size = 54.dp, style = MochiButtonStyle.Text) {
          TogetherFaces(room, 25.dp)
        }
      }
      if (isNetease) {
        Favorite(SearchKind.SONG, track.id, false, Color.White, modifier = Modifier.size(48.dp))
      } else if (track.platform == MusicPlatform.QQ) {
        key(track.id) { QqHeart(track) }
      } else {
        Spacer(Modifier.size(48.dp))
      }
      if (isNetease || track.platform == MusicPlatform.QQ || track.platform == MusicPlatform.BILIBILI) {
        MochiIconButton(
          onClick = { open("comments", comments.rect) },
          size = 48.dp,
          style = MochiButtonStyle.Text,
          modifier = Modifier.onGloballyPositioned { comments.rect = it.boundsInWindow() },
        ) {
          Icon(Icons.Rounded.ChatBubbleOutline, "歌曲评论")
        }
      } else {
        Spacer(Modifier.size(48.dp))
      }
    }
  }
}

@Composable
private fun MenuArtwork(track: Track) {
  val url = track.coverUrl(200)
  Box(Modifier.size(42.dp).clip(MochiRoundedRectangle(9.dp))
    .background(LocalContentColor.current.copy(.075f)), contentAlignment = Alignment.Center) {
    if (url.isBlank()) MochiSymbol(Icons.Rounded.MusicNote, null, tint = LocalContentColor.current.copy(.65f))
    else AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
  }
}

@Composable
internal fun Action(icon: ImageVector, title: String, click: () -> Unit) {
  MenuRow(icon, title, "", click)
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, detail: String, click: () -> Unit) {
  val ink = LocalContentColor.current
  MochiListRow(
    title = label, onClick = click,
    modifier = Modifier.padding(horizontal = 6.dp).clip(MochiRoundedRectangle(13.dp)),
    leading = { MochiSymbol(icon, null, size = 19.dp, tint = ink.copy(.68f)) },
    trailing = if (detail.isEmpty()) null else ({
      MochiBlurText(detail, Modifier.widthIn(max = 112.dp), color = ink.copy(.63f),
        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }),
  )
}

@Composable
internal fun PlayerMenu(menu: String, show: (String) -> Unit, anchor: Rect?, playback: PlaybackUiState,
  position: StateFlow<Long>, prefs: AppPreferences, background: () -> Unit,
  translation: () -> Unit, roman: () -> Unit, queue: () -> Unit, onQuality: (AudioQuality) -> Unit) {
  if (menu.isEmpty()) return
  val track = playback.currentTrack ?: return
  if (menu == "together") {
    TogetherMenu(track, anchor, { show("") }, queue)
    return
  }
  if (menu == "comments") {
    key(track.id) {
      when (track.platform) {
        MusicPlatform.QQ -> QqComments(0, track) { show("") }
        MusicPlatform.BILIBILI -> BiliComments(track) { show("") }
        else -> SongComments(track, anchor) { show("") }
      }
    }
    return
  }
  val catalog = LocalCatalog.current
  val context = LocalContext.current
  val app = catalog.app
  val room by app.together.state.collectAsState()
  val scope = rememberCoroutineScope()
  var query by remember { mutableStateOf("") }
  val root = remember { menu }
  val back: (() -> Unit)? = when {
    menu == "lyrics" -> ({ show("share") })
    menu != root -> ({ show(root) })
    query.isNotEmpty() -> ({ query = "" })
    else -> null
  }
  val link = track.shareUrl()
  val lines = playback.lyrics.filter { it.text.isNotBlank() }
  var line by remember(track.id, lines) { mutableIntStateOf(lines.indexOfLast { it.startMs <= position.value }.coerceAtLeast(0)) }
  var image by remember(track.id) { mutableStateOf<android.net.Uri?>(null) }
  var busy by remember { mutableStateOf(false) }
  fun create(lyric: String?) {
    busy = true
    scope.launch {
      runCatching { musicCard(context, track, lyric) }.onSuccess { image = it; show("share") }
        .onFailure { catalog.toast("无法生成图片") }
      busy = false
    }
  }
  if (menu == "share") {
    MusicShareSheet(track, link, image, busy, onText = { image = null },
      onCard = { if (!busy) create(null) },
      onLyrics = if (lines.isEmpty()) null else ({ show("lyrics") }),
      onDismiss = { show("") }, notify = catalog::toast)
    return
  }
  var sleepClockTick by remember(playback.sleepTimerMinutes, playback.sleepTimerEndElapsedMs) {
    mutableLongStateOf(SystemClock.elapsedRealtime())
  }
  LaunchedEffect(playback.sleepTimerMinutes, playback.sleepTimerEndElapsedMs) {
    if (playback.sleepTimerMinutes > 0 && playback.sleepTimerEndElapsedMs > 0L) {
      while (true) {
        sleepClockTick = SystemClock.elapsedRealtime()
        delay(1000L)
      }
    }
  }
  val sleepStatusLabel = formatSleepTimerStatus(
    minutes = playback.sleepTimerMinutes,
    endElapsedMs = playback.sleepTimerEndElapsedMs,
    nowElapsedMs = sleepClockTick,
  )

  AnchoredGlassMenu(anchor, { show("") }, back) { close ->
    Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 3.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
      if (menu != root) MochiIconButton({ back?.invoke() }, size = 36.dp, style = MochiButtonStyle.Text) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回上一级", Modifier.size(20.dp))
      }
      MenuArtwork(track)
      Column(Modifier.weight(1f).padding(start = 10.dp)) {
        Text(track.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(track.artistNames(), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
          color = LocalContentColor.current.copy(.68f))
      }
      MochiIconButton(close, size = 40.dp, style = MochiButtonStyle.Text) { Icon(Icons.Rounded.Close,"关闭", Modifier.size(19.dp)) }
    }
    HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 2.dp), color = LocalContentColor.current.copy(.10f))
    if (menu == "add") {
      PlaylistPicker(track, close)
      return@AnchoredGlassMenu
    }
    if (menu == "more") MenuSearch(query, "搜索菜单") { query = it }
    val scroll = key(menu, query) { rememberScrollState() }
    val menuOverscroll = rememberCloudyOverscrollEffect()
    val ink = LocalContentColor.current
    Column(Modifier.fillMaxWidth().weight(1f, fill = false).drawWithContent {
      drawContent()
      if (scroll.maxValue > 0 && scroll.maxValue != Int.MAX_VALUE) {
        val thumb = size.height * size.height / (size.height + scroll.maxValue)
        val y = (size.height - thumb) * scroll.value / scroll.maxValue
        val x = size.width - 5.dp.toPx()
        drawLine(ink.copy(.32f), Offset(x, y), Offset(x, y + thumb), 2.5.dp.toPx(), StrokeCap.Round)
      }
    }.cloudyShortListBounce(menuOverscroll, scroll::canScrollAny)
      .verticalScroll(scroll, flingBehavior = MochiScrollDefaults.flingBehavior(), overscrollEffect = menuOverscroll)) {
      when (menu) {
        "more" -> {
          val actions = buildList<MenuAction> {
            fun action(group: Int, icon: ImageVector, title: String, run: () -> Unit) {
              if (title.contains(query.trim(), ignoreCase = true)) add(MenuAction(group, icon, title, run))
            }
            fun copy(value: String) {
              context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("歌曲", value))
              catalog.toast("已复制")
              close()
            }
            action(0, Icons.Rounded.Share, "分享") { show("share") }
            if (!track.isLocal && playback.streamLevel != null) {
              val level = AudioQuality.fromLevel(playback.streamLevel).label
              action(0, Icons.Rounded.GraphicEq, "音质 · $level") { show("quality") }
            }
            action(0, Icons.Rounded.Subtitles, if (prefs.showTranslation) "歌词 · 切换至原文" else "歌词 · 显示翻译") { translation(); close() }
            action(0, Icons.Rounded.Translate, if (prefs.showRoman) "罗马音 · 隐藏音译" else "罗马音 · 显示罗马音") { roman(); close() }
            action(
              0,
              Icons.Rounded.FormatSize,
              "歌词字号 · 原${(prefs.lyricFontScale * 100).roundToInt()}% / 译${(prefs.lyricTranslationScale * 100).roundToInt()}% / 音${(prefs.lyricRomanScale * 100).roundToInt()}%",
            ) { show("lyric_size") }
            action(0, Icons.Rounded.Wallpaper, "切换背景 · ${prefs.backdropMode.label}") { background() }
            action(0, Icons.Rounded.Bedtime, "定时关闭 · $sleepStatusLabel") { show("sleep") }
            if (track.canShareRoom() || room.active)
              action(9, Icons.Rounded.AllInclusive, "一起听") { show("together") }
            action(1, Icons.Rounded.ContentCopy, "复制歌名") { copy(track.name) }
            action(1, Icons.Rounded.ContentCopy, "复制歌名和歌手") { copy("${track.name} - ${track.artistNames()}") }
            if (link.isNotEmpty()) action(1, Icons.Rounded.Link, "复制链接") { copy(link) }
            if (!track.isLocal) {
              action(2, Icons.Rounded.AddCircleOutline, "加入歌单") { show("add") }
              action(2, Icons.Rounded.Download, "下载歌曲 · ${(prefs.downloadQuality ?: prefs.audioQuality).label}") {
                app.musicStorage.download(track); close()
              }
            }
            action(3, Icons.AutoMirrored.Rounded.QueueMusic, "加入播放队列") { app.playerController.appendToQueue(track); catalog.toast("已加入队尾"); close() }
            action(3, Icons.AutoMirrored.Rounded.List, "转至播放队列") { close(); queue() }
            if (track.album.id > 0 || track.sourceAlbumId.isNotBlank()) action(4, Icons.Rounded.Album, "转至专辑 · ${track.album.name}") { close(); catalog.open(track.albumEntry()) }
            if (track.artists.any { it.id > 0 } || track.sourceArtistIds.isNotEmpty()) action(4, Icons.Rounded.Person, "转至歌手 · ${track.artistNames()}") { close(); catalog.artists(track) }
          }
          if (actions.isEmpty()) Text("没有匹配的菜单项", Modifier.padding(18.dp))
          actions.forEachIndexed { index, item ->
            if (index > 0 && item.group != actions[index - 1].group)
              HorizontalDivider(Modifier.padding(horizontal = 14.dp, vertical = 4.dp), color = ink.copy(.11f))
            val title = if (item.title == "一起听" && room.label.isNotEmpty()) "一起听 · " + room.label else item.title
            MenuRow(item.icon, title.substringBefore(" · "), title.substringAfter(" · ", ""), item.run)
          }
        }
        "devices" -> OutputChoices(close)
        "quality" -> {
          AudioQuality.entries.forEach { quality ->
            Action(if (quality.level == playback.streamLevel) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
              quality.label) { onQuality(quality); close() }
          }
        }
        "sleep" -> {
          // Matches `nya-owo/cloudy` (`keys.go` sleepChoices) & reference image 3:
          // rounded selected row highlight with right-aligned primary checkmark.
          Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
          ) {
            if (playback.sleepTimerMinutes != SLEEP_TIMER_OFF) {
              Text(
                text = if (playback.sleepTimerMinutes == SLEEP_TIMER_AFTER_SONG) {
                  "当前：播完当前歌曲后暂停播放"
                } else {
                  "当前：$sleepStatusLabel 后淡出并暂停播放"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 17.dp, vertical = 4.dp),
              )
            }
            SleepTimerChoices.forEach { choice ->
              val selected = playback.sleepTimerMinutes == choice.minutes
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 7.dp)
                  .clip(RoundedCornerShape(12.dp))
                  .background(if (selected) ink.copy(alpha = 0.08f) else Color.Transparent)
                  .clickable {
                    app.playerController.setSleepTimer(choice.minutes)
                    val tip = when (choice.minutes) {
                      SLEEP_TIMER_OFF -> "已关闭定时播放"
                      SLEEP_TIMER_AFTER_SONG -> "已设置：播完当前歌曲后暂停"
                      else -> "已设置：${choice.label}暂停播放"
                    }
                    catalog.toast(tip)
                    close()
                  }
                  .heightIn(min = 44.dp)
                  .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = choice.label,
                  style = MaterialTheme.typography.bodyMedium,
                  fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                  modifier = Modifier.weight(1f),
                )
                if (selected) {
                  Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "已选中",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                  )
                }
              }
            }
          }
        }
        "lyric_size" -> {
          Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            LyricSizeSliderItem(
              title = "原文歌词字号",
              value = prefs.lyricFontScale,
              range = 0.75f..1.50f,
              onValueChange = { v ->
                val next = (v.coerceIn(0.75f, 1.50f) * 100f).roundToInt() / 100f
                if (next != prefs.lyricFontScale) {
                  app.sessionStore.updatePreferences { it.copy(lyricFontScale = next) }
                }
              },
            )
            LyricSizeSliderItem(
              title = "翻译歌词字号",
              value = prefs.lyricTranslationScale,
              range = 0.70f..1.60f,
              onValueChange = { v ->
                val next = (v.coerceIn(0.70f, 1.60f) * 100f).roundToInt() / 100f
                if (next != prefs.lyricTranslationScale) {
                  app.sessionStore.updatePreferences { it.copy(lyricTranslationScale = next) }
                }
              },
            )
            LyricSizeSliderItem(
              title = "罗马音字号",
              value = prefs.lyricRomanScale,
              range = 0.70f..1.60f,
              onValueChange = { v ->
                val next = (v.coerceIn(0.70f, 1.60f) * 100f).roundToInt() / 100f
                if (next != prefs.lyricRomanScale) {
                  app.sessionStore.updatePreferences { it.copy(lyricRomanScale = next) }
                }
              },
            )
            val isDefault = prefs.lyricFontScale == 1.0f &&
              prefs.lyricTranslationScale == 1.0f &&
              prefs.lyricRomanScale == 1.0f
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.End,
            ) {
              MochiButton(
                onClick = {
                  app.sessionStore.updatePreferences {
                    it.copy(
                      lyricFontScale = 1.0f,
                      lyricTranslationScale = 1.0f,
                      lyricRomanScale = 1.0f,
                    )
                  }
                  catalog.toast("已恢复默认歌词字号")
                },
                enabled = !isDefault,
                style = MochiButtonStyle.Tonal,
              ) {
                Text("恢复默认")
              }
            }
          }
        }
        "lyrics" -> {
          Text("选择一句歌词",Modifier.padding(16.dp),fontWeight = FontWeight.Bold)
          lines.forEachIndexed { index, lyric ->
            Action(if(index == line) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, lyric.text) {
              line = index
              if (!busy) create(lyric.text)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun LyricSizeSliderItem(
  title: String,
  value: Float,
  range: ClosedFloatingPointRange<Float>,
  onValueChange: (Float) -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
      Text(
        "${(value.coerceIn(range.start, range.endInclusive) * 100f).roundToInt()}%",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
      )
    }
    MochiSlider(
      value = value.coerceIn(range.start, range.endInclusive),
      onValueChange = onValueChange,
      valueRange = range,
      modifier = Modifier.fillMaxWidth(),
    )
  }
}

@Composable
internal fun TrackMoreMenu(
  track: Track,
  anchor: Rect?,
  canPinTop: Boolean,
  canDelete: Boolean,
  onPinTop: () -> Unit,
  onDelete: () -> Unit,
  onDismiss: () -> Unit,
) {
  var subPage by remember(track.trackKey) { mutableStateOf("root") }
  var showComments by remember(track.trackKey) { mutableStateOf(false) }
  val catalog = LocalCatalog.current
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var shareImage by remember(track.trackKey) { mutableStateOf<android.net.Uri?>(null) }
  var shareBusy by remember(track.trackKey) { mutableStateOf(false) }

  if (showComments) {
    when {
      track.isLocal -> {
        LaunchedEffect(Unit) {
          catalog.toast("本地音频暂无在线评论")
          showComments = false
          onDismiss()
        }
      }
      track.platform == MusicPlatform.QQ -> QqComments(0, track) { showComments = false; onDismiss() }
      track.platform == MusicPlatform.BILIBILI -> BiliComments(track) { showComments = false; onDismiss() }
      else -> SongComments(track, anchor) { showComments = false; onDismiss() }
    }
    return
  }

  val link = track.shareUrl()
  if (subPage == "share") {
    MusicShareSheet(track, link, shareImage, shareBusy, onText = { shareImage = null },
      onCard = {
        if (!shareBusy) {
          shareBusy = true
          scope.launch {
            runCatching { musicCard(context, track, null) }.onSuccess { shareImage = it }
              .onFailure { catalog.toast("无法生成歌曲卡片") }
            shareBusy = false
          }
        }
      }, onLyrics = null, onDismiss = onDismiss, notify = catalog::toast)
    return
  }
  val backAction: (() -> Unit)? = if (subPage != "root") ({ subPage = "root" }) else null

  AnchoredGlassMenu(anchor, onDismiss, backAction) { close ->
    Row(
      Modifier.padding(start = 12.dp, end = 4.dp, top = 3.dp, bottom = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (subPage != "root") {
        MochiIconButton({ subPage = "root" }, size = 36.dp, style = MochiButtonStyle.Text) {
          Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回上一级", Modifier.size(20.dp))
        }
      }
      MenuArtwork(track)
      Column(Modifier.weight(1f).padding(start = 10.dp)) {
        Text(
          track.name,
          fontWeight = FontWeight.Bold,
          style = MaterialTheme.typography.titleSmall,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          track.artistNames(),
          style = MaterialTheme.typography.bodySmall,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          color = LocalContentColor.current.copy(.68f),
        )
      }
      MochiIconButton(close, size = 40.dp, style = MochiButtonStyle.Text) { Icon(Icons.Rounded.Close, "关闭", Modifier.size(19.dp)) }
    }
    HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 2.dp), color = LocalContentColor.current.copy(.10f))

    when (subPage) {
      "add" -> PlaylistPicker(track, close)
      else -> {
        val actScroll = rememberScrollState()
        val actOverscroll = rememberCloudyOverscrollEffect()
        Column(
          Modifier
            .fillMaxWidth()
            .cloudyShortListBounce(actOverscroll, actScroll::canScrollAny)
            .verticalScroll(actScroll, flingBehavior = MochiScrollDefaults.flingBehavior(), overscrollEffect = actOverscroll),
        ) {
          Action(Icons.Rounded.VerticalAlignTop, if (canPinTop) "置顶" else "置顶（已在顶部）") {
            if (canPinTop) onPinTop() else catalog.toast("该歌曲已在歌单顶部")
            close()
          }
          Action(Icons.Rounded.AddCircleOutline, "收藏到歌单") {
            subPage = "add"
          }
          Action(Icons.Rounded.ChatBubbleOutline, "评论") {
            showComments = true
          }
          Action(Icons.Rounded.Share, "分享") {
            subPage = "share"
          }
          HorizontalDivider(Modifier.padding(horizontal = 14.dp, vertical = 4.dp), color = LocalContentColor.current.copy(.11f))
          Action(Icons.Rounded.DeleteOutline, if (canDelete) "删除" else "删除（当前歌单不可修改）") {
            if (canDelete) onDelete() else catalog.toast("当前歌单非本人创建，无法删除曲目")
            close()
          }
        }
      }
    }
  }
}

@Composable
internal fun BiliComments(track: Track, dismiss: () -> Unit) {
  val api = LocalCatalog.current.app.bilibiliMusicApi
  var tab by remember { mutableIntStateOf(0) }
  var retry by remember { mutableIntStateOf(0) }
  var page by remember(tab) { mutableIntStateOf(1) }
  var items by remember(tab) { mutableStateOf<List<com.cloudy.player.data.bilibili.BilibiliMusicApi.BiliCommentItem>?>(null) }
  var total by remember(tab) { mutableStateOf<Int?>(null) }
  var hasMore by remember(tab) { mutableStateOf(false) }
  var failed by remember(tab) { mutableStateOf(false) }
  var loading by remember(tab) { mutableStateOf(false) }
  LaunchedEffect(track.trackKey, tab, retry, page) {
    loading = true
    failed = false
    runCatching { api.getVideoComments(track, hot = tab == 0, page = page) }
      .onSuccess { res ->
        items = if (page == 1) res.items else items.orEmpty() + res.items
        total = res.total
        hasMore = res.hasMore
      }
      .onFailure { failed = true }
    loading = false
  }
  CloudyGrowDialog(visible = true, onDismiss = dismiss) {
    GlassSurface(
      Modifier.fillMaxWidth(.92f).heightIn(max = 530.dp),
      place = GlassPlace.DIALOG,
      corner = 24.dp,
      source = LocalWindowScene.current,
      elevation = 0.dp,
    ) {
      Column(Modifier.padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("B站评论", fontWeight = FontWeight.Bold)
          SingleChoiceChips(listOf("热门", "最新"), tab, Modifier.weight(1f), spacing = 6.dp) { tab = it }
          MochiIconButton(dismiss, style = MochiButtonStyle.Text) { Icon(Icons.Rounded.Close, "关闭") }
        }
        when {
          failed && items == null -> MochiButton({ retry++ }, style = MochiButtonStyle.Text) { Text("加载失败，点击重试") }
          items == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
          items.isNullOrEmpty() -> Text("暂无评论", Modifier.padding(vertical = 16.dp))
          else -> {
            val biliState = rememberLazyListState()
            val biliOverscroll = rememberCloudyOverscrollEffect()
            LazyColumn(
              Modifier.cloudyShortListBounce(biliOverscroll, biliState::canScrollAny),
              state = biliState,
              overscrollEffect = biliOverscroll,
              flingBehavior = MochiScrollDefaults.flingBehavior(),
              verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
              item {
                Text(track.name + (total?.let { " · $it 条" } ?: ""), style = MaterialTheme.typography.labelMedium)
              }
              items(items.orEmpty()) { entry ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                      entry.author,
                      Modifier.weight(1f),
                      style = MaterialTheme.typography.labelMedium,
                      color = Color(MusicPlatform.BILIBILI.brandColor),
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    if (entry.likes > 0) {
                      Text("${entry.likes} 赞", style = MaterialTheme.typography.labelSmall, color = LocalContentColor.current.copy(.55f))
                    }
                  }
                  Text(entry.content, style = MaterialTheme.typography.bodyMedium)
                }
              }
              if (hasMore) {
                item {
                  TextButton({ if (failed) retry++ else page++ }, enabled = !loading) {
                    Text(if (failed) "加载失败，重试" else if (loading) "加载中…" else "加载更多")
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

private enum class PickerPlatformTab(val label: String, val platform: MusicPlatform) {
  LOCAL("聚合", MusicPlatform.LOCAL),
  NETEASE("网易云", MusicPlatform.NETEASE),
  QQ("QQ", MusicPlatform.QQ),
  BILIBILI("B站", MusicPlatform.BILIBILI),
}

@Composable
internal fun ColumnScope.PlaylistPicker(track: Track, close: () -> Unit) {
  val catalog = LocalCatalog.current
  val store = catalog.app.multiAccountStore
  val localPlaylists by store.localPlaylists.collectAsState()
  val qqAccount by store.qqAccount.collectAsState()
  val biliAccount by store.bilibiliAccount.collectAsState()
  val scope = rememberCoroutineScope()

  val defaultTab = remember(track.effectivePlatform) {
    when (track.effectivePlatform) {
      MusicPlatform.NETEASE -> PickerPlatformTab.NETEASE
      MusicPlatform.QQ -> PickerPlatformTab.QQ
      MusicPlatform.BILIBILI -> PickerPlatformTab.BILIBILI
      MusicPlatform.LOCAL -> PickerPlatformTab.LOCAL
    }
  }
  var activeTab by remember(track.trackKey) { mutableStateOf(defaultTab) }
  var query by remember { mutableStateOf("") }
  var loading by remember { mutableStateOf(false) }
  var adding by remember { mutableStateOf(false) }
  var failed by remember { mutableStateOf(false) }
  var retry by remember { mutableIntStateOf(0) }

  var qqOwnedLists by remember(qqAccount?.accountId) { mutableStateOf<List<Playlist>>(emptyList()) }
  var biliFolders by remember(biliAccount?.accountId) { mutableStateOf<List<Playlist>>(emptyList()) }

  val rows = catalog.rows(SearchKind.PLAYLIST)
  val ncmLists = remember(rows, query) {
    rows.mapNotNull { it.playlist }.filter {
      it.creator.userId == catalog.uid && it.specialType != 5 && it.name.contains(query.trim(), ignoreCase = true)
    }
  }
  val filteredLocal = remember(localPlaylists, query) {
    localPlaylists.filter { it.name.contains(query.trim(), ignoreCase = true) }
  }
  val filteredQq = remember(qqOwnedLists, query) {
    qqOwnedLists.filter { it.name.contains(query.trim(), ignoreCase = true) }
  }
  val filteredBili = remember(biliFolders, query) {
    biliFolders.filter { it.name.contains(query.trim(), ignoreCase = true) }
  }

  LaunchedEffect(activeTab, retry, catalog.uid, qqAccount?.accountId, biliAccount?.accountId) {
    failed = false
    when (activeTab) {
      PickerPlatformTab.NETEASE -> {
        if (catalog.uid != null) {
          loading = true
          failed = runCatching { catalog.refresh(SearchKind.PLAYLIST) }.isFailure
          loading = false
        }
      }
      PickerPlatformTab.QQ -> {
        if (qqAccount != null) {
          loading = true
          runCatching { catalog.app.qqMusicApi.getOwnedPlaylists() }
            .onSuccess { qqOwnedLists = it }
            .onFailure { failed = true }
          loading = false
        }
      }
      PickerPlatformTab.BILIBILI -> {
        if (biliAccount != null) {
          loading = true
          runCatching { catalog.app.bilibiliMusicApi.getCreatedFavoriteFolders() }
            .onSuccess { biliFolders = it }
            .onFailure { failed = true }
          loading = false
        }
      }
      PickerPlatformTab.LOCAL -> loading = false
    }
  }

  val ink = MaterialTheme.colorScheme.onSurface
  SingleChoiceChips(
    labels = PickerPlatformTab.entries.map { it.label },
    selected = activeTab.ordinal,
    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    contentPadding = PaddingValues(horizontal = 12.dp),
    spacing = 6.dp,
  ) { idx -> activeTab = PickerPlatformTab.entries[idx] }
  MenuSearch(query, "搜索${activeTab.label}歌单") { query = it }
  if (loading || adding) LinearProgressIndicator(Modifier.fillMaxWidth())

  val pickerState = rememberLazyListState()
  val pickerOverscroll = rememberCloudyOverscrollEffect()
  LazyColumn(
    Modifier
      .weight(1f)
      .fillMaxWidth()
      .cloudyShortListBounce(pickerOverscroll, pickerState::canScrollAny),
    state = pickerState,
    overscrollEffect = pickerOverscroll,
    flingBehavior = MochiScrollDefaults.flingBehavior(),
  ) {
    when (activeTab) {
      PickerPlatformTab.LOCAL -> {
        item(key = "create_agg") {
          Action(Icons.Rounded.CreateNewFolder, "新建跨平台聚合歌单并加入") {
            val created = store.createLocalPlaylist("聚合歌单 ${localPlaylists.size + 1}")
            store.addTrackToLocalPlaylist(created.id, track)
            catalog.toast("已创建并加入 ${created.name}")
            close()
          }
        }
        if (filteredLocal.isEmpty()) {
          item(key = "empty_local") {
            Text(
              "暂无聚合歌单，点击上方即可新建并收藏任意平台歌曲",
              style = MaterialTheme.typography.bodySmall,
              color = ink.copy(alpha = 0.6f),
              modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            )
          }
        } else {
          items(filteredLocal, key = { "agg_${it.id}" }) { localPl ->
            val pl = localPl.toPlaylist()
            Row(
              Modifier.fillMaxWidth().clickable(enabled = !adding) {
                val added = store.addTrackToLocalPlaylist(localPl.id, track)
                catalog.toast(if (added) "已加入聚合歌单 · ${localPl.name}" else "歌曲已在 ${localPl.name} 中")
                close()
              }.padding(horizontal = 18.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              AsyncImage(
                pl.cover(120),
                null,
                Modifier.size(38.dp).clip(RoundedCornerShape(7.dp)).background(ink.copy(0.08f)),
                contentScale = ContentScale.Crop,
              )
              Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(localPl.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                Text("${localPl.tracks.size} 首 · 本地聚合", style = MaterialTheme.typography.labelSmall, color = ink.copy(alpha = 0.56f))
              }
            }
          }
        }
      }

      PickerPlatformTab.NETEASE -> {
        val supported = !track.isLocal && track.platform == MusicPlatform.NETEASE
        if (!supported) {
          item(key = "ncm_mismatch") {
            Text(
              "当前曲目来自${track.effectivePlatform.displayName}，网易云云端歌单仅支持网易云曲目；跨平台收藏请切换至「聚合」。",
              style = MaterialTheme.typography.bodySmall,
              color = ink.copy(alpha = 0.65f),
              modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
            )
          }
        } else if (catalog.uid == null) {
          item(key = "ncm_login") {
            Text(
              "请先登录网易云音乐账号以管理云端歌单",
              style = MaterialTheme.typography.bodySmall,
              color = ink.copy(alpha = 0.65f),
              modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            )
          }
        } else {
          if (failed) {
            item(key = "ncm_retry") { TextButton({ retry++ }) { Text("网易云歌单加载失败，点击重试") } }
          }
          items(ncmLists, key = { "ncm_${it.id}" }) { playlist ->
            Row(
              Modifier.fillMaxWidth().clickable(enabled = !adding) {
                adding = true
                scope.launch {
                  runCatching { catalog.api.addToPlaylist(playlist.id, track.id) }
                    .onSuccess {
                      catalog.app.multiSource.playlistCache.invalidate(com.cloudy.player.data.multi.playlistCacheKey(playlist))
                      catalog.revision++
                      catalog.toast("已加入网易云 · ${playlist.name}")
                      close()
                    }
                    .onFailure { catalog.toast(it.message ?: "添加失败") }
                  adding = false
                }
              }.padding(horizontal = 18.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              AsyncImage(
                playlist.cover(120),
                null,
                Modifier.size(38.dp).clip(RoundedCornerShape(7.dp)).background(ink.copy(0.08f)),
                contentScale = ContentScale.Crop,
              )
              Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                Text("${playlist.trackCount} 首 · 网易云歌单", style = MaterialTheme.typography.labelSmall, color = ink.copy(alpha = 0.56f))
              }
            }
          }
        }
      }

      PickerPlatformTab.QQ -> {
        val supported = !track.isLocal && track.platform == MusicPlatform.QQ
        if (!supported) {
          item(key = "qq_mismatch") {
            Text(
              "当前曲目来自${track.effectivePlatform.displayName}，QQ 音乐云端歌单仅支持 QQ 歌曲；跨平台收藏请切换至「聚合」。",
              style = MaterialTheme.typography.bodySmall,
              color = ink.copy(alpha = 0.65f),
              modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
            )
          }
        } else if (qqAccount == null) {
          item(key = "qq_login") {
            Text(
              "请先登录 QQ 音乐账号以管理 QQ 自建歌单",
              style = MaterialTheme.typography.bodySmall,
              color = ink.copy(alpha = 0.65f),
              modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            )
          }
        } else {
          if (failed) {
            item(key = "qq_retry") { TextButton({ retry++ }) { Text("QQ 歌单加载失败，点击重试") } }
          }
          items(filteredQq, key = { "qq_${it.sourceId}" }) { playlist ->
            Row(
              Modifier.fillMaxWidth().clickable(enabled = !adding) {
                adding = true
                scope.launch {
                  runCatching {
                    val dirId = catalog.app.qqMusicApi.resolveDirId(playlist.sourceId, playlist.qqDirId, playlist.specialType == 5)
                    catalog.app.qqMusicApi.addTrackToPlaylist(dirId, track)
                  }
                    .onSuccess {
                      catalog.app.multiSource.playlistCache.invalidate(com.cloudy.player.data.multi.playlistCacheKey(playlist))
                      catalog.revision++
                      catalog.toast("已加入 QQ · ${playlist.name}")
                      close()
                    }
                    .onFailure { catalog.toast(it.message ?: "添加至 QQ 歌单失败") }
                  adding = false
                }
              }.padding(horizontal = 18.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              AsyncImage(
                playlist.cover(120),
                null,
                Modifier.size(38.dp).clip(RoundedCornerShape(7.dp)).background(ink.copy(0.08f)),
                contentScale = ContentScale.Crop,
              )
              Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                Text("${playlist.trackCount} 首 · QQ 歌单", style = MaterialTheme.typography.labelSmall, color = Color(MusicPlatform.QQ.brandColor))
              }
            }
          }
        }
      }

      PickerPlatformTab.BILIBILI -> {
        val supported = !track.isLocal && track.platform == MusicPlatform.BILIBILI
        if (!supported) {
          item(key = "bili_mismatch") {
            Text(
              "当前曲目来自${track.effectivePlatform.displayName}，B 站收藏夹仅支持 B 站曲目；跨平台收藏请切换至「聚合」。",
              style = MaterialTheme.typography.bodySmall,
              color = ink.copy(alpha = 0.65f),
              modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
            )
          }
        } else if (biliAccount == null) {
          item(key = "bili_login") {
            Text(
              "请先登录哔哩哔哩账号以管理 B 站收藏夹",
              style = MaterialTheme.typography.bodySmall,
              color = ink.copy(alpha = 0.65f),
              modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            )
          }
        } else {
          if (failed) {
            item(key = "bili_retry") { TextButton({ retry++ }) { Text("B 站收藏夹加载失败，点击重试") } }
          }
          items(filteredBili, key = { "bili_${it.sourceId}" }) { folder ->
            Row(
              Modifier.fillMaxWidth().clickable(enabled = !adding) {
                adding = true
                scope.launch {
                  runCatching { catalog.app.bilibiliMusicApi.addTrackToFavoriteFolder(track, folder.sourceId) }
                    .onSuccess {
                      catalog.app.multiSource.playlistCache.invalidate(com.cloudy.player.data.multi.playlistCacheKey(folder))
                      catalog.revision++
                      catalog.toast("已收藏至 B 站 · ${folder.name}")
                      close()
                    }
                    .onFailure { catalog.toast(it.message ?: "收藏失败") }
                  adding = false
                }
              }.padding(horizontal = 18.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              AsyncImage(
                folder.cover(120),
                null,
                Modifier.size(38.dp).clip(RoundedCornerShape(7.dp)).background(ink.copy(0.08f)),
                contentScale = ContentScale.Crop,
              )
              Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                Text("${folder.trackCount} 项 · B站收藏夹", style = MaterialTheme.typography.labelSmall, color = Color(MusicPlatform.BILIBILI.brandColor))
              }
            }
          }
        }
      }
    }
  }
}

private class MenuAction(val group: Int, val icon: ImageVector, val title: String, val run: () -> Unit)

@Composable
private fun QqHeart(track: Track) {
  val catalog = LocalCatalog.current
  val app = catalog.app
  val owner = app.multiAccountStore.qqAccount.collectAsState().value?.accountId
  val scope = catalog.mutationScope
  var uncertain by remember(owner) { mutableStateOf(false) }
  var liked by remember(owner) { mutableStateOf<Boolean?>(null) }
  var busy by remember(owner) { mutableStateOf(false) }
  var retry by remember(owner) { mutableIntStateOf(0) }
  LaunchedEffect(owner, retry) {
    if (owner != null) {
      busy = true
      try {
        liked = app.qqMusicApi.isLiked(track, owner, fresh = retry > 0)
        uncertain = liked == null
      }
      catch (e: kotlinx.coroutines.CancellationException) { throw e }
      catch (_: Exception) { liked = null }
      finally { busy = false }
    }
  }
  IconButton(enabled = !busy, onClick = {
    when {
      owner == null -> catalog.toast("请在账号设置登录 QQ 音乐")
      liked == null && !uncertain -> { retry++; catalog.toast("正在重新读取 QQ 喜欢列表") }
      else -> {
        val save = liked != true
        busy = true
        scope.launch {
          try {
            app.qqMusicApi.setLiked(track, owner, save)
            app.multiSource.playlistCache.invalidateLiked(MusicPlatform.QQ)
            app.playerController.notifyTrackLikeChanged(track.id, save)
            catalog.revision++
            liked = save
            uncertain = false
          } catch (e: kotlinx.coroutines.CancellationException) { throw e }
          catch (e: Exception) {
            catalog.toast(e.message?.takeIf { it.startsWith("QQ 音乐未接受") || it.startsWith("QQ 收藏状态") }
              ?: "QQ 收藏未确认，请检查登录或网络")
            retry++
          }
          finally { busy = false }
        }
      }
    }
  }) {
    MochiSymbol(if (liked == true) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
      if (liked == true) "取消 QQ 喜欢" else if (uncertain) "列表不完整，点击加入 QQ 喜欢" else "加入 QQ 我喜欢的音乐",
      modifier = Modifier.mochiSymbolEffect(MochiSymbolEffect.Bounce(), trigger = liked),
      tint = if (liked == true) HeartRed else Color.White.copy(if (busy) .55f else 1f))
  }
}
