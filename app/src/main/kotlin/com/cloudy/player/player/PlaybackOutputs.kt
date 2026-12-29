package com.cloudy.player.player

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

// Only route this player's audio. IDs belong to a single device connection and are
// never persisted. Android can still override the preference for its own routing policy.
@OptIn(UnstableApi::class)
internal class PlaybackOutputs(context: Context) {
  private val audio = context.getSystemService(AudioManager::class.java)
  private var player: ExoPlayer? = null
  private val available = MutableStateFlow<List<AudioDeviceInfo>>(emptyList())
  private val preferred = MutableStateFlow<Int?>(null)
  val devices = available.asStateFlow()
  val preferredId = preferred.asStateFlow()
  private val callback = object : AudioDeviceCallback() {
    override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = refresh()
    override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = refresh()
  }

  fun attach(output: ExoPlayer) {
    player = output
    audio.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
    refresh()
  }

  fun detach() {
    audio.unregisterAudioDeviceCallback(callback)
    player = null
    preferred.value = null
    available.value = emptyList()
  }

  private fun refresh() {
    if (player == null) return
    available.value = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { device ->
      when (device.type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_HEARING_AID, AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY,
        AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_HDMI_EARC,
        AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL -> true
        else -> false
      }
    }
    if (preferred.value != null && available.value.none { it.id == preferred.value }) select(null)
  }

  fun select(id: Int?): Boolean {
    val output = player ?: return false
    val device = if (id == null) null else available.value.find { it.id == id } ?: return false
    return runCatching {
      output.setPreferredAudioDevice(device)
      preferred.value = id
    }.isSuccess
  }
}
