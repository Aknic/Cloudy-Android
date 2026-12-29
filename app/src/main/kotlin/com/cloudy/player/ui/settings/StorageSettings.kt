package com.cloudy.player.ui.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.cloudy.player.CloudyApplication
import com.cloudy.player.data.netease.*
import com.cloudy.player.ui.visual.*
import kotlinx.coroutines.launch

@Composable
internal fun StorageSettings(p: AppPreferences, store: SessionStore) {
  val context = LocalContext.current
  val storage = (context.applicationContext as CloudyApplication).musicStorage
  val scope = rememberCoroutineScope()
  var bytes by remember { mutableLongStateOf(0) }
  var quality by remember { mutableStateOf(false) }
  var limit by remember { mutableStateOf(false) }
  LaunchedEffect(p.songCacheMb) { bytes = storage.usage() }
  val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
    if (uri != null) runCatching {
      context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
      store.updatePreferences { it.copy(downloadTree = uri.toString()) }
    }.onFailure { Toast.makeText(context, "无法写入此目录", Toast.LENGTH_SHORT).show() }
  }
  Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    Text("下载与缓存", style = MaterialTheme.typography.headlineSmall)
    GlassSurface(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(16.dp)) {
        Text("下载音质")
        Box {
          TextButton({ quality = true }) { Text(p.downloadQuality?.label ?: "跟随播放音质") }
          GlassMenu(quality, { quality = false }) {
            (listOf(null) + AudioQuality.entries).forEach { q ->
              DropdownMenuItem({ Text(q?.label ?: "跟随播放音质") }, {
                store.updatePreferences { it.copy(downloadQuality = q) }; quality = false
              })
            }
          }
        }
        Text("存放位置")
        TextButton({ folder.launch(p.downloadTree.takeIf(String::isNotEmpty)?.let(Uri::parse)) }) {
          Text(Uri.parse(p.downloadTree).lastPathSegment ?: if (android.os.Build.VERSION.SDK_INT >= 29) "Music / Cloudy Downloads" else "应用音乐目录")
        }
        if (p.downloadTree.isNotEmpty()) TextButton({ store.updatePreferences { it.copy(downloadTree = "") } }) { Text("恢复默认目录") }
        Text("从播放页的更多菜单下载，文件名为「歌手 - 歌名」。可下载的歌曲和音质取决于账号权限。", style = MaterialTheme.typography.bodySmall)
      }
    }
    GlassSurface(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("播放缓存", style = MaterialTheme.typography.titleMedium)
        LinearProgressIndicator(
          progress = { (bytes / (1048576f * p.songCacheMb)).coerceIn(0f, 1f) },
          modifier = Modifier.fillMaxWidth(),
          gapSize = 0.dp,
          drawStopIndicator = {},
        )
        Text("%.1f MB / %d MB".format(bytes / 1048576f, p.songCacheMb))
        Row {
          Box {
            TextButton({ limit = true }) { Text("上限 · ${p.songCacheMb} MB") }
            GlassMenu(limit, { limit = false }) {
              listOf(128,256,512,1024,2048,4096).forEach { mb ->
                DropdownMenuItem({ Text("$mb MB") }, { store.updatePreferences { it.copy(songCacheMb = mb) }; limit = false })
              }
            }
          }
          TextButton({ scope.launch { bytes = storage.usage(clear = true) } }) { Text("清除缓存") }
        }
        Text("不影响已下载歌曲。播放时会继续写入缓存。", style = MaterialTheme.typography.bodySmall)
      }
    }
  }
}
