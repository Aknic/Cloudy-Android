package com.cloudy.player.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import com.cloudy.player.ui.mochi.canScrollAny
import com.cloudy.player.ui.mochi.cloudyShortListBounce
import com.cloudy.player.ui.mochi.rememberCloudyHorizontalOverscrollEffect
import com.cloudy.player.ui.mochi.rememberCloudyOverscrollEffect
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloudy.player.data.netease.*
import com.cloudy.player.ui.visual.*
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun StylePicker(state: DailyStyleState, api: NeteaseApi, owner: Long) {
  var categories by remember { mutableStateOf<List<StyleCategory>>(emptyList()) }
  var retry by remember { mutableIntStateOf(0) }
  var failure by remember { mutableStateOf<String?>(null) }
  var draft by remember { mutableStateOf(StyleSelection(0, emptyList())) }
  var tab by remember { mutableLongStateOf(0L) }
  val scope = rememberCoroutineScope()
  val close = { if (!state.saving) state.open = false }
  LaunchedEffect(state.open, retry) {
    if (!state.open) return@LaunchedEffect
    failure = null
    if (categories.isEmpty()) {
      try {
        categories = api.styleCategories()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        failure = (e as? NeteaseException)?.message ?: "风格列表加载失败"
      }
    }
  }
  LaunchedEffect(state.open, state.result) {
    if (state.open && !state.saving) {
      draft = state.selection
      tab = draft.category
    }
  }
  CloudyGrowDialog(visible = state.open, onDismiss = close, scrimAlpha = .23f) {
    val ink = MaterialTheme.colorScheme.onSurface
    val prefs = LocalGlassStyle.current.prefs
    val duration = if (prefs.powerSaver || prefs.motionLevel == MotionLevel.OFF) 0 else motionMillis(150, prefs.motionSpeed)
    val chosen = categories.firstOrNull { it.categoryId == tab } ?: categories.firstOrNull()
    val canSave = draft.ids.isNotEmpty() && !state.saving && !state.loading && categories.isNotEmpty()
    GlassSurface(Modifier.safeDrawingPadding().padding(12.dp).widthIn(max = 560.dp).fillMaxWidth(),
      place = GlassPlace.MENU, source = LocalWindowScene.current, corner = 24.dp, elevation = 10.dp) {
      Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text("选择风格", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
          MochiIconButton(close, size = 36.dp, enabled = !state.saving, style = MochiButtonStyle.Text) {
            Icon(Icons.Rounded.Close, "关闭", Modifier.size(20.dp))
          }
        }
        Text("同一类里可以多选，确认后同步到网易云音乐", color = ink.copy(.68f),
          style = MaterialTheme.typography.bodySmall)
        if (chosen == null) {
          if (failure == null) LinearProgressIndicator(Modifier.fillMaxWidth())
          else MochiButton({ retry++ }, style = MochiButtonStyle.Text) { Text("重新加载") }
        } else {
          val catScroll = rememberScrollState()
          val catOverscroll = rememberCloudyHorizontalOverscrollEffect()
          Row(
            Modifier
              .fillMaxWidth()
              .cloudyShortListBounce(catOverscroll, catScroll::canScrollAny, vertical = false)
              .horizontalScroll(
                catScroll,
                flingBehavior = MochiScrollDefaults.flingBehavior(),
                overscrollEffect = catOverscroll,
              ),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
          ) {
            categories.forEach { category ->
              val current = category.categoryId == chosen.categoryId
              val count = if (category.categoryId == draft.category) draft.ids.size else 0
              Box(Modifier.clip(CircleShape).background(ink.copy(if (current) .09f else 0f))
                .selectable(current, enabled = !state.saving, role = Role.Tab, onClick = { tab = category.categoryId })
                .padding(horizontal = 10.dp, vertical = 9.dp)) {
                Text(category.categoryName + if (count > 0) " $count" else "", fontSize = 13.sp,
                  color = ink.copy(if (current) 1f else .68f), fontWeight = FontWeight.Bold)
              }
            }
          }
          val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
          BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            val columns = ((maxWidth + 7.dp) / (70.dp * fontScale + 7.dp)).toInt().coerceIn(2, 5)
            val rows = (categories.maxOf { it.tagVOList.size } + columns - 1) / columns
            val height = minOf(maxHeight, 46.dp * rows.coerceAtMost(6) - 8.dp)
            key(chosen.categoryId) {
              val gridState = rememberLazyGridState()
              val gridOverscroll = rememberCloudyOverscrollEffect()
              LazyVerticalGrid(
                GridCells.Fixed(columns),
                Modifier
                  .fillMaxWidth()
                  .height(height)
                  .cloudyShortListBounce(gridOverscroll, gridState::canScrollAny),
                state = gridState,
                overscrollEffect = gridOverscroll,
                flingBehavior = MochiScrollDefaults.flingBehavior(),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                items(chosen.tagVOList, key = { it.tagId }) { tag ->
                  val picked = draft.category == chosen.categoryId && tag.tagId in draft.ids
                  MochiChip(
                    label = tag.tagName,
                    selected = picked,
                    enabled = !state.saving && !state.loading,
                    onClick = {
                      draft = draft.toggle(chosen.categoryId, tag.tagId)
                      failure = null
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 38.dp),
                  )
                }
              }
            }
          }
        }
        failure?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
          verticalAlignment = Alignment.CenterVertically) {
          MochiButton(close, enabled = !state.saving, style = MochiButtonStyle.Outlined) { Text("取消") }
          MochiButton(onClick = {
            scope.launch {
              failure = null
              failure = state.applySelection(draft, { api.saveStyle(owner, it) }, api::dailyStyle)
            }
          }, enabled = canSave) {
            if (state.saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Text(if (failure != null && chosen != null) "重试" else "确认")
          }
        }
      }
    }
  }
}
