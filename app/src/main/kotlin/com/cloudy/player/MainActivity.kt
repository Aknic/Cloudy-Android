package com.cloudy.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.cloudy.player.ui.CloudyApp
import ui.feice.mochi.utils.mochiEnableEdgeToEdge

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    mochiEnableEdgeToEdge()
    super.onCreate(savedInstanceState)
    val app = application as CloudyApplication
    setContent {
      CloudyApp(app = app)
    }
  }

  override fun onStop() {
    super.onStop()
    (application as? CloudyApplication)?.playerController?.persistPlaybackSnapshotSync()
  }
}
