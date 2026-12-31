package com.cloudy.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.cloudy.player.ui.CloudyApp

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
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
