package com.cloudy.player.ui.settings

import android.content.Intent
import android.net.Uri
import com.cloudy.player.ui.mochi.LocalMochiToastState
import com.cloudy.player.ui.mochi.cloudyNotice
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
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiWavyProgressBar

@Composable
internal fun StorageSettings(p: AppPreferences, store: SessionStore) {
  val context = LocalContext.current
  val toast = LocalMochiToastState.current
  val storage = (context.applicationContext as CloudyApplication).musicStorage
  val scope = rememberCoroutineScope()
  var bytes by remember { mutableLongStateOf(0) }
  var coverBytes by remember { mutableLongStateOf(0) }
  var quality by remember { mutableStateOf(false) }
  var limit by remember { mutableStateOf(false) }
  var coverLimit by remember { mutableStateOf(false) }
  LaunchedEffect(p.songCacheMb) { bytes = storage.usage() }
  LaunchedEffect(p.coverCacheMb) { coverBytes = storage.coverCacheUsage() }
  val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
    if (uri != null) runCatching {
      context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
      store.updatePreferences { it.copy(downloadTree = uri.toString()) }
    }.onFailure { toast?.cloudyNotice("无法写入此目录") }
  }
  Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    Text("下载与缓存", style = MaterialTheme.typography.headlineSmall)
    SettingsSurface {
      Column(Modifier.padding(16.dp)) {
        Text("下载音质")
        Box {
          MochiButton({ quality = true }, style = MochiButtonStyle.Text) { Text(p.downloadQuality?.label ?: "跟随播放音质") }
          GlassMenu(quality, { quality = false }) {
            (listOf(null) + AudioQuality.entries).forEach { q ->
              DropdownMenuItem({ Text(q?.label ?: "跟随播放音质") }, {
                store.updatePreferences { it.copy(downloadQuality = q) }; quality = false
              })
            }
          }
        }
        Text("存放位置")
        MochiButton({ folder.launch(p.downloadTree.takeIf(String::isNotEmpty)?.let(Uri::parse)) }, style = MochiButtonStyle.Text) {
          Text(Uri.parse(p.downloadTree).lastPathSegment ?: if (android.os.Build.VERSION.SDK_INT >= 29) "Music / Cloudy Downloads" else "应用音乐目录")
        }
        if (p.downloadTree.isNotEmpty()) MochiButton({ store.updatePreferences { it.copy(downloadTree = "") } }, style = MochiButtonStyle.Text) { Text("恢复默认目录") }
        Text("从播放页的更多菜单下载，文件名为「歌手 - 歌名」。可下载的歌曲和音质取决于账号权限。", style = MaterialTheme.typography.bodySmall)
      }
    }
    SettingsSurface {
      Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("播放缓存", style = MaterialTheme.typography.titleMedium)
        MochiWavyProgressBar(
          progress = (bytes / (1048576f * p.songCacheMb)).coerceIn(0f, 1f),
          modifier = Modifier.fillMaxWidth(),
        )
        Text("%.1f MB / %d MB".format(bytes / 1048576f, p.songCacheMb))
        Row {
          Box {
            MochiButton({ limit = true }, style = MochiButtonStyle.Text) { Text("上限 · ${p.songCacheMb} MB") }
            GlassMenu(limit, { limit = false }) {
              listOf(128,256,512,1024,2048,4096).forEach { mb ->
                DropdownMenuItem({ Text("$mb MB") }, { store.updatePreferences { it.copy(songCacheMb = mb) }; limit = false })
              }
            }
          }
          MochiButton(
            onClick = {
              scope.launch {
                bytes = storage.usage(clear = true)
                toast?.cloudyNotice("已清除播放缓存")
              }
            },
            style = MochiButtonStyle.Text,
          ) { Text("清除缓存") }
        }
        Text("不影响已下载歌曲。播放时会继续写入缓存。", style = MaterialTheme.typography.bodySmall)
      }
    }
    SettingsSurface {
      Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("封面缓存", style = MaterialTheme.typography.titleMedium)
        MochiWavyProgressBar(
          progress = (coverBytes / (1048576f * p.coverCacheMb.coerceAtLeast(1))).coerceIn(0f, 1f),
          modifier = Modifier.fillMaxWidth(),
        )
        Text("%.1f MB / %d MB".format(coverBytes / 1048576f, p.coverCacheMb))
        Row {
          Box {
            MochiButton({ coverLimit = true }, style = MochiButtonStyle.Text) { Text("上限 · ${p.coverCacheMb} MB") }
            GlassMenu(coverLimit, { coverLimit = false }) {
              listOf(64, 128, 256, 512, 1024).forEach { mb ->
                DropdownMenuItem({ Text("$mb MB") }, {
                  store.updatePreferences { it.copy(coverCacheMb = mb) }
                  coverLimit = false
                  toast?.cloudyNotice("封面缓存上限已设为 $mb MB")
                })
              }
            }
          }
          MochiButton(
            onClick = {
              scope.launch {
                coverBytes = storage.coverCacheUsage(clear = true)
                toast?.cloudyNotice("已清除封面缓存")
              }
            },
            style = MochiButtonStyle.Text,
          ) { Text("清除缓存") }
        }
        Text("缓存专辑与歌曲封面以加速浏览。清除后会按需重新加载。", style = MaterialTheme.typography.bodySmall)
      }
    }
  }
}
