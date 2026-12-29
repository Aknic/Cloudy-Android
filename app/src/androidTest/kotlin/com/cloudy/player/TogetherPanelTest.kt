package com.cloudy.player

import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.cloudy.player.ui.visual.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.cloudy.player.data.netease.UserProfile
import com.cloudy.player.player.TogetherState
import com.cloudy.player.player.roomData
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import com.cloudy.player.ui.catalog.TogetherPanel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TogetherPanelTest {
  @get:Rule val compose = createComposeRule()

  @Test fun readOnlyStatusAndContacts() {
    val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as CloudyApplication
    org.junit.Assume.assumeTrue(app.sessionStore.cookies.value.hasSession &&
      app.multiAccountStore.config.value.isEnabled(com.cloudy.player.data.netease.MusicPlatform.NETEASE))
    runBlocking {
      app.neteaseApi.togetherRequest("status/get", buildJsonObject {}).roomData()
      val result = app.neteaseApi.togetherRequest("contacts", buildJsonObject {})
      result.roomData()
      org.junit.Assert.assertTrue("missing contacts list", "msgs" in result)
    }
  }

  @Test fun invitationWaitingConnectedAndExit() {
    val peer = UserProfile(2, "好友甲", "")
    val room = mutableStateOf(TogetherState(UserProfile(1,"本机",""), contacts = listOf(peer)))
    var opened = false
    compose.setContent {
      val scene = rememberGlassSource(hasText = false)
      Box(Modifier.fillMaxSize().recordGlass(scene).background(Brush.linearGradient(
        listOf(Color(0xff5775ae), Color(0xffeccdc5), Color(0xff8e94b6)))))
      CompositionLocalProvider(LocalWindowScene provides scene) {
        AnchoredGlassMenu(null, {}, width = 350.dp, widthFraction = .97f) {
          TogetherPanel(room.value, "测试", {}, { opened = true }, {}, { room.value = TogetherState() },
            { error("unexpected join") }, { room.value = room.value.copy(room = "test") })
        }
      }
    }
    fun snapshot(name: String) {
      if (InstrumentationRegistry.getArguments().getString("exportTogether") != "true") return
      compose.waitForIdle()
      val instrumentation = InstrumentationRegistry.getInstrumentation()
      instrumentation.targetContext.openFileOutput(name + ".png", 0).use {
        instrumentation.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
      }
    }
    compose.mainClock.advanceTimeBy(800)
    snapshot("invite")
    compose.onNodeWithText("邀请").performClick()
    compose.onNodeWithText("取消").performClick()
    compose.onNodeWithText("粘贴链接加入…").performClick()
    compose.onNodeWithText("加入一起听").assertIsNotEnabled()
    compose.onNodeWithText("取消").performClick()
    compose.onNodeWithText("复制邀请链接").performClick()
    compose.onNodeWithText("等待好友加入").assertExists()
    snapshot("waiting")
    compose.runOnIdle { room.value = room.value.copy(peer = peer, synced = true, minutes = 8, songs = 4, size = 31) }
    compose.onNodeWithText("和 好友甲 一起听").assertExists()
    compose.onNodeWithText("已同步").assertExists()
    compose.onNodeWithText("一起听了 8 分钟，4 首").assertExists()
    snapshot("connected")
    compose.onNodeWithText("共享列表").performClick()
    compose.runOnIdle { assertEquals(true, opened) }
    compose.onNodeWithText("退出一起听").performClick()
    compose.onNodeWithText("一起听").assertExists()
  }
}
