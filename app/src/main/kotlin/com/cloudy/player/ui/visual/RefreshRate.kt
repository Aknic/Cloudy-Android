package com.cloudy.player.ui.visual

import android.hardware.display.DisplayManager
import android.os.Build
import android.view.View
import android.view.Window
import android.view.ViewTreeObserver
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import kotlin.math.abs

// API 34+ can also vote for a rate that is not a separate physical mode.
internal fun preferredRate(rates: List<Float>, prefer90: Boolean, flexible: Boolean = false): Float {
  val valid = rates.filter { it.isFinite() && it > 0f }
  val highest = valid.maxOrNull() ?: return 0f
  if (!prefer90 || highest <= 90.5f) return highest
  return valid.firstOrNull { abs(it - 90f) <= 0.5f } ?: if (flexible) 90f else highest
}

@Composable
internal fun RequestRefreshRate(window: Window, view: View, prefer90: Boolean, powerSaver: Boolean) {
  DisposableEffect(window, view, prefer90, powerSaver) {
    val manager = view.context.getSystemService(DisplayManager::class.java)
    val originalMode = window.attributes.preferredDisplayModeId
    val original = window.attributes.preferredRefreshRate
    val originalViewRate = if (Build.VERSION.SDK_INT >= 35) view.requestedFrameRate else 0f
    fun applyRate(modeId: Int, hz: Float, viewRate: Float, force: Boolean = false) {
      val attrs = window.attributes
      if (force || attrs.preferredDisplayModeId != modeId || attrs.preferredRefreshRate != hz) {
        attrs.preferredDisplayModeId = modeId
        attrs.preferredRefreshRate = hz
        window.attributes = attrs
      }
      if (Build.VERSION.SDK_INT >= 35 && view.requestedFrameRate != viewRate) {
        view.requestedFrameRate = viewRate
      }
    }
    // Some 120 Hz panels report a 60 Hz per-app override for an unsupported
    // 90 Hz vote. Check once after the switch and keep the fallback stable.
    var fallbackDisplay: Int? = null
    var check: Runnable? = null
    fun update(force: Boolean = false) {
      if (powerSaver) return
      val display = view.display ?: return
      val mode = display.mode
      val modes = display.supportedModes.filter {
        it.physicalWidth == mode.physicalWidth && it.physicalHeight == mode.physicalHeight
      }
      val flexible = Build.VERSION.SDK_INT >= 34 && fallbackDisplay != display.displayId
      val hz = preferredRate(modes.map { it.refreshRate }, prefer90, flexible)
      if (hz <= 0f) return
      // A selected mode overrides preferredRefreshRate. Never change resolution.
      val native = if (prefer90 && (abs(hz - 90f) <= 0.5f || fallbackDisplay == display.displayId)) {
        modes.firstOrNull { it.refreshRate == hz }
      } else null
      applyRate(native?.modeId ?: 0, if (native == null) hz else 0f, hz, force)
      if (native == null && hz == 90f && check == null) {
        val verify = Runnable {
          check = null
          val current = view.display ?: return@Runnable
          if (current.displayId == display.displayId && view.hasWindowFocus() &&
            current.refreshRate <= 60.5f && window.attributes.preferredRefreshRate == 90f) {
            fallbackDisplay = current.displayId
            update()
          }
        }
        check = verify
        view.postDelayed(verify, 850L)
      }
    }
    val listener = object : DisplayManager.DisplayListener {
      override fun onDisplayAdded(id: Int) = Unit
      override fun onDisplayRemoved(id: Int) = Unit
      override fun onDisplayChanged(id: Int) { if (view.display?.displayId == id) update() }
    }
    val focus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
      if (focused) update(force = true)
    }
    if (!powerSaver) {
      view.viewTreeObserver.addOnWindowFocusChangeListener(focus)
      manager.registerDisplayListener(listener, null)
      update()
    }
    onDispose {
      if (!powerSaver) {
        check?.let { view.removeCallbacks(it) }
        manager.unregisterDisplayListener(listener)
        view.viewTreeObserver.removeOnWindowFocusChangeListener(focus)
        applyRate(originalMode, original, originalViewRate)
      }
    }
  }
}
