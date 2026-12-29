package com.cloudy.player

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.cloudy.player.data.netease.*
import com.cloudy.player.ui.visual.*
import org.junit.Rule
import org.junit.Test

@SdkSuppress(minSdkVersion = 33)
class LiquidLensTest {
  @get:Rule val compose = createComposeRule()

  @Test fun lensRespondsAndSettles() {
    var bend by mutableFloatStateOf(.3f)
    compose.setContent {
      val prefs = AppPreferences(motionLevel = MotionLevel.OFF, glassRefraction = bend)
      CompositionLocalProvider(LocalGlassStyle provides GlassStyle(prefs, false)) {
        Column(Modifier.fillMaxWidth().background(Color(0xffdce6f6)).padding(12.dp),
          verticalArrangement = Arrangement.spacedBy(16.dp)) {
          GlassPreview(Color.Blue)
          val scene = rememberGlassSource(hasText = true)
          Box(Modifier.fillMaxWidth().height(128.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize().recordGlass(scene)) {
              drawRect(Color(0xffb5dcfa))
              val step = size.width / 9
              repeat(14) {
                val x = (it - 4) * step
                drawLine(if (it % 2 == 0) Color(0xff2558c7) else Color(0xffff9765),
                  Offset(x, 0f), Offset(x + size.height * .72f, size.height), step * .52f)
              }
            }
            GlassSurface(Modifier.fillMaxWidth(.94f).height(58.dp), GlassPlace.BAR, 100.dp, scene) {
              Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Cloudy", color = Color.Black)
              }
            }
          }
        }
      }
    }
    fun capture() = compose.onRoot().captureToImage().asAndroidBitmap()
    val normal = capture()
    val registry = InstrumentationRegistry.getInstrumentation()
    if (InstrumentationRegistry.getArguments().getString("exportGlass") == "true") {
      registry.targetContext.openFileOutput("glass-test.png", 0).use { normal.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    compose.runOnIdle { bend = 0f }
    val flat = capture()
    compose.runOnIdle { bend = 1f }
    val strong = capture()
    if (InstrumentationRegistry.getArguments().getString("exportGlass") == "true") {
      registry.targetContext.openFileOutput("glass-strong.png", 0).use { strong.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    // Both the preview and the dense capsule must change, even without animation.
    for (range in listOf(0 until flat.height / 2, flat.height * 2 / 3 until flat.height)) {
      val different = range.sumOf { y ->
        (0 until flat.width).count { x -> strong.getPixel(x, y) != flat.getPixel(x, y) }
      }
      check(different > flat.width)
    }
    compose.runOnIdle { bend = .3f }
    check(normal.sameAs(capture()))
  }
}
