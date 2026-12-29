package com.cloudy.player.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Checkbox
import androidx.compose.material3.IconButton
import com.cloudy.player.ui.visual.BoundsRef
import com.cloudy.player.ui.visual.GlassMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import coil.compose.AsyncImage
import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.data.netease.Track
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.effect.elastic.mochiPressDeform
import ui.feice.mochi.shape.MochiRoundedRectangle

@Composable
fun TrackRow(
  track: Track,
  index: Int? = null,
  isCurrent: Boolean = false,
  onPlayNext: ((Track) -> Unit)? = null,
  onRemove: (() -> Unit)? = null,
  onMoreClick: ((Rect?) -> Unit)? = null,
  isDragging: Boolean = false,
  enableRowLongClick: Boolean = true,
  checked: Boolean? = null,
  liked: Boolean = false,
  albumColumn: Boolean = false,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var menu by remember(track) { mutableStateOf(false) }
  val moreRef = remember { BoundsRef() }
  val rowHighlight = if (isDragging) {
    Modifier
      .clip(MochiRoundedRectangle(14.dp))
      .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
  } else Modifier
  Row(
    modifier = modifier
      .fillMaxWidth()
      .then(rowHighlight)
      .combinedClickable(
        onClick = onClick,
        onLongClickLabel = if (enableRowLongClick && !isCurrent && onPlayNext != null) "歌曲操作" else null,
        onLongClick = if (enableRowLongClick && !isCurrent && onPlayNext != null) ({ menu = true }) else null,
      )
      .padding(start = 16.dp, end = if (onMoreClick != null || onRemove != null) 6.dp else 16.dp, top = 10.dp, bottom = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    if (checked != null) {
      Checkbox(checked, onCheckedChange = null, modifier = Modifier.width(30.dp))
    } else if (index != null) {
      Box(
        modifier = Modifier.width(30.dp),
        contentAlignment = Alignment.CenterStart,
      ) {
        if (isCurrent) {
          Icon(
            imageVector = Icons.Rounded.GraphicEq,
            contentDescription = "正在播放",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
          )
        } else {
          Text(
            text = index.toString(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    Box(
      modifier = Modifier
        .size(46.dp)
        .clip(MochiRoundedRectangle(10.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant),
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        imageVector = Icons.Rounded.MusicNote,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.size(22.dp),
      )
      val cover = track.coverUrl(160)
      if (cover.isNotBlank()) {
        AsyncImage(
          model = cover,
          contentDescription = track.name,
          contentScale = ContentScale.Crop,
          modifier = Modifier.matchParentSize(),
        )
      }
    }

    Spacer(modifier = Modifier.width(12.dp))

    Column(
      modifier = Modifier.weight(1f),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          text = track.name,
          style = MaterialTheme.typography.bodyLarge,
          fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
          color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f, fill = false),
        )
        if (track.platform == MusicPlatform.QQ || track.platform == MusicPlatform.BILIBILI) {
          BadgeTag(track.platform.shortName, Color(track.platform.brandColor))
        }
        if (track.isVipPreview) {
          BadgeTag("VIP")
        }
        if (track.isLocal) {
          BadgeTag("本地")
        }
      }
      Text(
        text = buildString {
          append(track.artistNames())
          if (!albumColumn && track.album.name.isNotBlank()) {
            append(" · ")
            append(track.album.name)
          }
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }

    if (albumColumn) {
      Text(track.album.name, Modifier.weight(0.66f).padding(start = 16.dp),
        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (liked) {
      Icon(Icons.Rounded.Favorite, "已喜欢", Modifier.padding(start = 6.dp).size(16.dp),
        tint = com.cloudy.player.ui.visual.HeartRed)
    }
    Spacer(modifier = Modifier.width(8.dp))

    if (isDragging) {
      Icon(
        imageVector = Icons.Rounded.DragIndicator,
        contentDescription = "拖动排序中",
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(end = 6.dp).size(18.dp),
      )
    }
    Box {
      Text(
        text = formatDuration(track.durationMs),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      if (menu && onPlayNext != null) {
        GlassMenu(expanded = true, onDismissRequest = { menu = false }) {
          DropdownMenuItem(text = { Text("下一首播放") }, onClick = {
            menu = false
            onPlayNext(track)
          })
        }
      }
    }
    if (onMoreClick != null) {
      MochiIconButton(
        onClick = { onMoreClick(moreRef.rect) },
        size = 38.dp,
        style = MochiButtonStyle.Text,
        modifier = Modifier.onGloballyPositioned { moreRef.rect = it.boundsInWindow() },
      ) {
        Icon(
          imageVector = Icons.Rounded.MoreVert,
          contentDescription = "更多操作",
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(20.dp),
        )
      }
    }
    if (onRemove != null) {
      MochiIconButton(onClick = onRemove, style = MochiButtonStyle.Text) {
        Icon(Icons.Rounded.Close, "从待播清单移除", tint = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
  }
}

@Composable
fun BadgeTag(text: String, tint: Color = MaterialTheme.colorScheme.primary) {
  Surface(
    shape = RoundedCornerShape(4.dp),
    color = tint.copy(alpha = 0.14f),
  ) {
    Text(
      text = text,
      fontSize = 10.sp,
      fontWeight = FontWeight.SemiBold,
      color = tint,
      modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
    )
  }
}

fun formatDuration(ms: Long): String {
  val totalSec = (ms / 1000L).coerceAtLeast(0L)
  val min = totalSec / 60L
  val sec = totalSec % 60L
  return "%02d:%02d".format(min, sec)
}
