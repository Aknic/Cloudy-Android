package com.cloudy.player.ui.visual

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp

@Composable
internal fun MenuSearch(query: String, hint: String, update: (String) -> Unit) {
  val ink = MaterialTheme.colorScheme.onSurface
  Row(Modifier.padding(horizontal = 9.dp, vertical = 4.dp).fillMaxWidth()
    .clip(RoundedCornerShape(15.dp)).background(ink.copy(0.075f)).heightIn(min = 36.dp).padding(horizontal = 12.dp),
    verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.Rounded.Search, null, Modifier.size(18.dp), tint = ink.copy(0.7f))
    BasicTextField(query, update, Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 8.dp),
      textStyle = MaterialTheme.typography.bodyMedium.copy(color = ink), singleLine = true,
      cursorBrush = SolidColor(ink), decorationBox = { input ->
        Box {
          if (query.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyMedium, color = ink.copy(0.65f))
          input()
        }
      })
    if (query.isNotEmpty()) IconButton({ update("") }, Modifier.size(32.dp)) {
      Icon(Icons.Rounded.Close, "清空搜索", Modifier.size(16.dp))
    }
  }
}
