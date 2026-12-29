package com.cloudy.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.cloudy.player.data.netease.*
import com.cloudy.player.lyrics.LyricParser
import com.cloudy.player.ui.nowplaying.LyricsView
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test

class LyricLayoutTest {
  @get:Rule val compose = createComposeRule()

  @Test fun perspectiveChangesRenderedLinesWithMotionDisabled() {
    val lines = LyricParser.parseLrc((0..18).joinToString("\n") {
      "[00:${it.toString().padStart(2,'0')}.00]排版测试 · 第 $it 行"
    })
    val position = MutableStateFlow(8000L)
    var perspective by mutableStateOf(false)
    compose.setContent {
      LyricsView(lines, position, false,
        AppPreferences(lyricPerspective = perspective, motionLevel = MotionLevel.OFF, lyricBlur = false),
        Color.White, {}, {}, {}, modifier = Modifier.fillMaxSize().background(Color.Black))
    }
    compose.onNodeWithText("排版测试 · 第 8 行").assertIsDisplayed()
    fun capture() = compose.onRoot().captureToImage().asAndroidBitmap()
    val flat = capture()
    compose.runOnIdle { perspective = true }
    val curved = capture()
    check(!flat.sameAs(curved))
    compose.runOnIdle { perspective = false }
    check(flat.sameAs(capture()))
  }
}
