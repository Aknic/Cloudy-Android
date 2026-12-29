package com.cloudy.player

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.cloudy.player.data.netease.*
import com.cloudy.player.player.TogetherState
import com.cloudy.player.ui.MiniPlayerBar
import com.cloudy.player.player.PlaybackUiState
import com.cloudy.player.ui.nowplaying.SeekBar
import com.cloudy.player.ui.catalog.CatalogState
import com.cloudy.player.ui.catalog.LocalCatalog
import com.cloudy.player.ui.catalog.PlayerMenu
import com.cloudy.player.ui.mochi.cloudyNotice
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.rememberMochiToastState
import androidx.compose.ui.semantics.SemanticsActions
import com.cloudy.player.ui.catalog.TogetherPanel
import com.cloudy.player.ui.theme.CloudyTheme
import com.cloudy.player.ui.visual.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@SdkSuppress(minSdkVersion = 33)
class MochiControlsTest {
  @get:Rule val compose = createComposeRule()

  private fun export(name: String) {
    if (InstrumentationRegistry.getArguments().getString("exportMochi") != "true") return
    compose.waitForIdle()
    // uiAutomation reads the display compositor, which runs on the wall clock.
    android.os.SystemClock.sleep(350)
    val host = InstrumentationRegistry.getInstrumentation()
    host.targetContext.openFileOutput("mochi-" + name + ".png", 0).use {
      host.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it)
    }
  }

  @Test fun segmentedSeekAndShare() {
    val prefs = AppPreferences()
    val position = MutableStateFlow(62000L)
    var selected by mutableIntStateOf(0)
    var menu by mutableStateOf("")
    val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as CloudyApplication
    val song = Track(id = 123, name = "Cloudy Mochi", artists = listOf(Artist(name = "Glass Lab")))
    compose.setContent {
      CloudyTheme(prefs) {
        CompositionLocalProvider(LocalGlassStyle provides GlassStyle(prefs, false)) {
          Column(Modifier.fillMaxSize().background(Brush.verticalGradient(
            listOf(Color(0xFF8E808F), Color(0xFF282439)))).padding(20.dp),
            verticalArrangement = Arrangement.Center) {
            CompactTabs(listOf("标准", "极高", "无损", "Hi-Res"), selected) { selected = it }
            Spacer(Modifier.height(24.dp))
            SeekBar(PlaybackUiState(durationMs = 180000L), position, { position.value = it }, false, Color.White) { 0f }
          }
          val toast = rememberMochiToastState()
          val scope = rememberCoroutineScope()
          val catalog = remember { CatalogState(app, null, mutableListOf(), scope, toast::cloudyNotice) { false } }
          CompositionLocalProvider(LocalCatalog provides catalog) {
            PlayerMenu(menu, { menu = it }, null, PlaybackUiState(currentTrack = song),
              position, prefs, {}, {}, {}, {})
          }
          Box(Modifier.fillMaxSize()) {
            MochiToastHost(toast, Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp))
          }
          LaunchedEffect(selected) { if (selected == 1) catalog.toast("已选择极高音质") }
        }
      }
    }
    compose.onNodeWithText("极高").performTouchInput { click() }
    compose.waitUntil(3000) { selected == 1 }
    compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
      .performTouchInput { click(percentOffset(.73f, .5f)) }
    compose.waitUntil(3000) { position.value in 115000L..150000L }
    compose.onNodeWithText("已选择极高音质").assertIsDisplayed()
    export("seek")
    compose.mainClock.advanceTimeBy(3200)
    compose.runOnIdle { menu = "more" }
    compose.onNodeWithText("分享").assertIsDisplayed()
    export("more")
    compose.onNodeWithText("分享").performTouchInput { click() }
    compose.waitUntil(5000) { compose.onAllNodesWithText("歌曲卡片").fetchSemanticsNodes().isNotEmpty() }
    compose.onNodeWithText("复制分享链接").assertIsDisplayed()
    export("share")
    androidx.test.espresso.Espresso.pressBack()
    compose.waitUntil(4000) { menu.isEmpty() }
  }

  @Test fun lensAndControls() {
    var prefs by mutableStateOf(AppPreferences(motionLevel = MotionLevel.LITE, glassAlpha = .22f))
    var popup by mutableStateOf(false)
    var command = ""
    val pos = MutableStateFlow(62000L)
    compose.setContent {
      CloudyTheme(prefs) {
        CompositionLocalProvider(LocalGlassStyle provides GlassStyle(prefs, false)) {
          val backdrop = rememberGlassSource(hasText = true)
          val window = rememberGlassSource(hasText = true)
          Box(Modifier.fillMaxSize().recordGlass(window)) {
            Column(Modifier.fillMaxSize().recordGlass(backdrop).background(Brush.linearGradient(
              listOf(Color(0xff94c3ef), Color(0xffeed9cc), Color(0xffcdadce)))).padding(14.dp),
              verticalArrangement = Arrangement.Bottom) {
              GlassPreview(Color(0xff225ac2))
              Spacer(Modifier.height(16.dp))
              Box(Modifier.fillMaxWidth().height(168.dp).background(Brush.horizontalGradient(
                listOf(Color(0xfff77969), Color(0xffebeced), Color(0xff4478bc)))))
              Spacer(Modifier.height(64.dp))
            }
            Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp)) {
              MiniPlayerBar(backdrop, remember { mutableFloatStateOf(0f) }, false, {}, {},
                { popup = true }, { command = "previous" }, Track(id = 123, name = "Cloudy Mochi",
                  artists = listOf(Artist(name = "Glass Lab"))), false, false, pos, 187000L, prefs,
                { command = "expand" }, { command = "play" }, { command = "next" })
              CompositionLocalProvider(LocalBackdrop provides backdrop) {
                FloatingNavigation(0) {}
              }
            }
          }
          if (popup) CompositionLocalProvider(LocalWindowScene provides window) {
              AnchoredGlassMenu(null, { popup = false }) { close ->
                TogetherPanel(TogetherState(UserProfile(1,"自己",""), contacts = listOf(UserProfile(2,"好友",""))),
                  "Cloudy Mochi", close, {}, {}, {}, {}, {})
              }
            }
        }
      }
    }
    compose.mainClock.advanceTimeBy(1000)
    val bar = compose.onNodeWithContentDescription("播放")
    compose.onNodeWithText("Cloudy Mochi").performTouchInput { click() }
    compose.runOnIdle { assertEquals("expand", command) }
    bar.assertIsDisplayed().performClick()
    compose.runOnIdle { assertEquals("play", command) }
    compose.onNodeWithContentDescription("下一首").performTouchInput { click() }
    compose.runOnIdle { assertEquals("next", command) }
    compose.mainClock.advanceTimeBy(1000)
    val before = bar.fetchSemanticsNode().boundsInRoot
    val liquid = compose.onRoot().captureToImage().asAndroidBitmap()
    export("lens")
    compose.onNodeWithContentDescription("待播清单").performClick()
    compose.mainClock.advanceTimeBy(1000)
    compose.onNodeWithText("邀请好友").assertIsDisplayed()
    export("popup")
    compose.onNodeWithContentDescription("关闭").performTouchInput { click() }
    compose.mainClock.advanceTimeBy(1200)
    compose.onNodeWithText("邀请好友").assertDoesNotExist()
    compose.runOnIdle { prefs = prefs.copy(mochiGlass = false) }
    compose.mainClock.advanceTimeBy(1000)
    assertEquals(before, bar.fetchSemanticsNode().boundsInRoot)
    assertFalse(liquid.sameAs(compose.onRoot().captureToImage().asAndroidBitmap()))
    export("classic")
    compose.runOnIdle { prefs = prefs.copy(mochiGlass = true, powerSaver = true) }
    compose.mainClock.advanceTimeBy(1000)
    assertEquals(before, bar.fetchSemanticsNode().boundsInRoot)
  }
}
