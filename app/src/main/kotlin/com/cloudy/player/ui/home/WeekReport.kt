package com.cloudy.player.ui.home

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cloudy.player.data.netease.*
import com.cloudy.player.player.*
import com.cloudy.player.ui.visual.*
import com.cloudy.player.ui.catalog.LocalCatalog
import com.cloudy.player.ui.mochi.canScrollAny
import com.cloudy.player.ui.mochi.cloudyShortListBounce
import com.cloudy.player.ui.mochi.mochiListBehavior
import com.cloudy.player.ui.mochi.rememberCloudyOverscrollEffect
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private fun duration(ms: Long) = when {
  ms < 60000 -> "${ms/1000} 秒"
  ms < 3600000 -> "${ms/60000} 分"
  else -> "${ms/3600000} 小时 ${ms/60000%60} 分"
}

@Composable
private fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
  Column(modifier.clip(MochiRoundedRectangle(18.dp)).background(MaterialTheme.colorScheme.surface.copy(.64f))
    .padding(14.dp),verticalArrangement = Arrangement.spacedBy(7.dp),content = content)
}

@Composable
internal fun WeekReport(player: PlayerController, back: () -> Unit) {
  val catalog = LocalCatalog.current
  val today = LocalDate.now()
  val week = weekStart(today)
  var tab by remember { mutableIntStateOf(0) }
  var offset by remember { mutableIntStateOf(1) }
  val days by player.weekDays.collectAsState()
  var rows by remember { mutableStateOf(emptyList<ListenRow>()) }
  val config by catalog.app.multiAccountStore.config.collectAsState()
  LaunchedEffect(days, config.enabledPlatforms) {
    rows = player.listeningWeek.rows().filter { row -> row.track?.let { config.isEnabled(it.effectivePlatform) } != false }
  }
  LaunchedEffect(catalog) { runCatching { catalog.refresh(SearchKind.SONG) } }
  val qqAccount by catalog.app.multiAccountStore.qqAccount.collectAsState()
  var qqHearts by remember(qqAccount) { mutableStateOf(emptySet<Long>()) }
  val hasQq = rows.any { it.track?.platform == MusicPlatform.QQ }
  LaunchedEffect(qqAccount,hasQq) {
    if (qqAccount != null && hasQq) runCatching {
      val repo = catalog.app.multiSource
      val liked = repo.getQqCollection(SearchKind.PLAYLIST,false).firstOrNull { it.playlist?.specialType == 5 }?.playlist
      if (liked != null) qqHearts = repo.getPlaylistDetail(liked).tracks.mapTo(mutableSetOf()) { it.id }
    }
  }
  val start = week.minusWeeks(if (tab == 1) offset.toLong() else 0)
  val current = remember(rows,start,tab) { rows.filter { tab == 2 || it.date in start..start.plusDays(6) } }
  val rank = remember(current) { current.filter { it.track != null }.groupBy { it.track!!.effectivePlatform to it.track.id }
    .values.map { list -> Triple(list.first().track!!,list.sumOf { it.plays },list.sumOf { it.ms }) }
    .sortedWith(compareByDescending<Triple<Track,Int,Long>> { it.second }.thenByDescending { it.third }) }
  val songs = rank.map { it.first }
  val total = current.sumOf { it.ms }
  val sources = current.filter { it.track != null }.groupBy { it.track!!.effectivePlatform.shortName }.mapValues { it.value.sumOf { row -> row.ms } }
  val tint = MaterialTheme.colorScheme.primary
  val fmt = DateTimeFormatter.ofPattern("MM.dd")
  val bottom = LocalBottomContentPadding.current
  val reportListState = rememberLazyListState()
  val reportOverscroll = rememberCloudyOverscrollEffect()
  LazyColumn(
    state = reportListState,
    overscrollEffect = reportOverscroll,
    flingBehavior = MochiScrollDefaults.flingBehavior(),
    modifier = Modifier
      .fillMaxSize()
      .statusBarsPadding()
      .cloudyShortListBounce(reportOverscroll, reportListState::canScrollAny)
      .mochiListBehavior(reportListState, velocityBlur = false),
    contentPadding = PaddingValues(14.dp,8.dp,14.dp,bottom+24.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Row(verticalAlignment = Alignment.CenterVertically) {
        MochiIconButton(back, style = MochiButtonStyle.Text) { Icon(Icons.AutoMirrored.Rounded.ArrowBack,"返回") }
        Text("听歌周报",fontWeight=FontWeight.Bold,fontSize=21.sp)
        Spacer(Modifier.width(10.dp))
        SingleChoiceChips(listOf("本周", "往期", "全部"), tab, Modifier.weight(1f), spacing = 6.dp) { tab = it }
      }
      Row(verticalAlignment = Alignment.CenterVertically) {
        if (tab == 1) MochiButton({ offset++ }, enabled = rows.any { it.date < start }, style = MochiButtonStyle.Text) { Text("上一周") }
        Text(if (tab == 2) "本机全部记录" else "${start.format(fmt)} — ${start.plusDays(6).format(fmt)} · 全部平台",style=MaterialTheme.typography.labelLarge)
        if (tab == 1) MochiButton({ if (offset == 1) tab = 0 else offset-- }, style = MochiButtonStyle.Text) { Text("下一周") }
      }
      Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        MochiButton({ player.playQueue(songs,0,PlayMode.ORDER) }, enabled = songs.isNotEmpty()) { Text("播放全部") }
        MochiButton({ player.playQueue(songs,songs.indices.random(),PlayMode.SHUFFLE) }, enabled = songs.isNotEmpty(), style = MochiButtonStyle.Tonal) { Text("随机播放") }
      }
    }
    val liked = songs.count { it.id in qqHearts || it.effectivePlatform == MusicPlatform.NETEASE && catalog.favorite(SearchKind.SONG,it.id) }
    val metrics = listOf(Triple("听歌时长",duration(total),"按实际播放时间"),
      Triple("听过的歌","${songs.size} 首","${songs.flatMap { it.artists }.distinctBy { it.name }.size} 位歌手 · ${rank.sumOf { it.second }} 次"),
      Triple("红心的歌","$liked 首","按已启用平台的可读收藏统计"),
      Triple("在哪听",sources.maxByOrNull { it.value }?.key ?: "本机",sources.entries.joinToString("  ") { "${it.key} ${it.value*100/sources.values.sum().coerceAtLeast(1)}%" }.ifBlank { "暂无分平台明细" }))
    items(metrics.chunked(2)) { pair ->
      Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        pair.forEach { (title,value,note) -> Panel(Modifier.weight(1f)) {
          Text(title,style=MaterialTheme.typography.labelMedium)
          Text(value,fontSize=19.sp,fontWeight=FontWeight.Bold)
          Text(note,fontSize=11.sp,lineHeight=14.sp)
        } }
      }
    }
    item {
      val now = List(7) { i -> current.filter { it.date.dayOfWeek.value%7 == i }.sumOf { it.ms } }
      val prior = List(7) { i -> if (tab == 2) 0L else rows.filter { it.date == start.minusDays(7-i.toLong()) }.sumOf { it.ms } }
      val max = (now+prior).max().coerceAtLeast(1)
      Panel(Modifier.fillMaxWidth()) {
        Text("每天听了多久",fontWeight=FontWeight.Bold)
        Text(if (tab == 2) "按星期累计 · 分钟" else "彩色为所选周，灰色为前一周 · 分钟",fontSize=11.sp)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
          now.forEachIndexed { i, ms -> Column(horizontalAlignment=Alignment.CenterHorizontally) {
            Text("${ms/60000}",fontSize=11.sp)
            Row(Modifier.height(80.dp),verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(2.dp)) {
              listOf(prior[i],ms).forEachIndexed { n,v ->
                Box(Modifier.width(9.dp).height((80f*v/max).dp).background(if(n==0) LocalContentColor.current.copy(.16f) else tint,RoundedCornerShape(4.dp)))
              }
            }
            Text("日一二三四五六"[i].toString(),fontSize=11.sp)
          } }
        }
      }
    }
    item {
      val hours = List(24) { h -> current.filter { it.hour == h }.sumOf { it.ms } }
      val peak = hours.max().coerceAtLeast(1)
      Panel(Modifier.fillMaxWidth()) {
        Text("一天里什么时候听",fontWeight=FontWeight.Bold)
        Row(horizontalArrangement=Arrangement.spacedBy(2.dp)) {
          hours.forEach { v -> Box(Modifier.weight(1f).height(37.dp).background(tint.copy(alpha=.08f+.92f*v/peak),RoundedCornerShape(3.dp))) }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
          listOf(0,6,12,18,24).forEach { Text("$it 时",fontSize=11.sp) }
        }
        if (hours.sum()>0) Text("最常在 ${hours.indexOf(peak)} 时听歌",fontSize=12.sp)
      }
    }
    item { Text("最常听的歌",fontWeight=FontWeight.Bold,fontSize=18.sp)
      if (songs.isEmpty()) Text("暂无曲目记录，旧版只保留每日时长。",style=MaterialTheme.typography.bodySmall) }
    itemsIndexed(rank) { i, entry ->
      val (song,count,time) = entry
      Row(Modifier.fillMaxWidth().clickable { player.playQueue(songs,i) },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
        Text("${i+1}",fontSize=12.sp)
        AsyncImage(song.coverUrl(160),null,Modifier.size(42.dp).clip(RoundedCornerShape(8.dp)))
        Column(Modifier.weight(1f)) {
          Text(song.name,maxLines=1,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.SemiBold)
          Text("${song.effectivePlatform.shortName} · ${song.artistNames()}",fontSize=11.sp,maxLines=1)
        }
        Text("$count 次 · ${duration(time)}",fontSize=12.sp)
      }
    }
  }
}
