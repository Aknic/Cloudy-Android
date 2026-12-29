package com.cloudy.player.ui.catalog

import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun OutputChoices(close: () -> Unit) {
  val catalog = LocalCatalog.current
  val context = LocalContext.current
  val outputs = catalog.app.playbackOutputs
  val devices by outputs.devices.collectAsState()
  val preferred by outputs.preferredId.collectAsState()
  fun choose(id: Int?) {
    if (outputs.select(id)) close() else catalog.toast("设备不可用，请使用系统输出选择")
  }

  Text("首选播放设备", Modifier.padding(horizontal = 17.dp, vertical = 8.dp),
    style = MaterialTheme.typography.labelLarge, color = LocalContentColor.current.copy(.68f))
  Action(if (preferred == null) Icons.Rounded.Check else Icons.Rounded.Devices, "跟随系统") { choose(null) }
  for (device in devices) {
    val (icon, label) = when (device.type) {
      AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> Icons.Rounded.Speaker to "本机扬声器"
      AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES ->
        Icons.Rounded.Headphones to "有线耳机"
      AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET,
      AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_HEARING_AID ->
        Icons.Rounded.Bluetooth to device.productName.toString().ifBlank { "蓝牙音频" }
      else -> Icons.Rounded.Speaker to device.productName.toString().ifBlank { "外接音频设备" }
    }
    Action(if (preferred == device.id) Icons.Rounded.Check else icon, label) { choose(device.id) }
  }
  HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = LocalContentColor.current.copy(.1f))
  Action(Icons.Rounded.Settings, if (Build.VERSION.SDK_INT >= 34) "跟随系统并选择其他设备" else "蓝牙设置") {
    val opened = Build.VERSION.SDK_INT >= 34 && runCatching {
      MediaRouter2.getInstance(context).showSystemOutputSwitcher()
    }.getOrDefault(false)
    if (opened) {
      outputs.select(null)
      close()
    } else runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
      .onSuccess { close() }
      .onFailure { catalog.toast("请从系统设置打开蓝牙") }
  }
}
