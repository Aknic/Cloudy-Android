package com.cloudy.player.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
          IconButton(close, Modifier.size(36.dp), enabled = !state.saving) {
            Icon(Icons.Rounded.Close, "关闭", Modifier.size(20.dp))
          }
        }
        Text("同一类里可以多选，确认后同步到网易云音乐", color = ink.copy(.68f),
          style = MaterialTheme.typography.bodySmall)
        if (chosen == null) {
          if (failure == null) LinearProgressIndicator(Modifier.fillMaxWidth())
          else TextButton({ retry++ }) { Text("重新加载") }
        } else {
          Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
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
              LazyVerticalGrid(GridCells.Fixed(columns), Modifier.fillMaxWidth().height(height),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(chosen.tagVOList, key = { it.tagId }) { tag ->
                  val picked = draft.category == chosen.categoryId && tag.tagId in draft.ids
                  val bg by animateColorAsState(if (picked) MaterialTheme.colorScheme.primary else ink.copy(.075f),
                    tween(duration), label = "style-tag")
                  Box(Modifier.fillMaxWidth().clip(CircleShape).background(bg)
                    .toggleable(picked, enabled = !state.saving && !state.loading, role = Role.Checkbox) {
                      draft = draft.toggle(chosen.categoryId, tag.tagId)
                      failure = null
                    }.heightIn(min = 38.dp).padding(horizontal = 3.dp), contentAlignment = Alignment.Center) {
                    Text(tag.tagName, color = if (picked) MaterialTheme.colorScheme.onPrimary else ink,
                      fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                  }
                }
              }
            }
          }
        }
        failure?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
          verticalAlignment = Alignment.CenterVertically) {
          OutlinedButton(close, enabled = !state.saving) { Text("取消") }
          Button(onClick = {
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
