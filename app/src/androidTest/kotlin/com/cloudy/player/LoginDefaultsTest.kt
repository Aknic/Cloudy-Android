package com.cloudy.player

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.ui.login.LoginDialog
import org.junit.Rule
import org.junit.Test

class LoginDefaultsTest {
  @get:Rule val compose = createComposeRule()

  @Test fun securityDialogRejectsExternalNavigationAndReturns() {
    var returned: Boolean? = null
    compose.setContent {
      com.cloudy.player.ui.login.QqSmsVerificationDialog("https://example.org/") { returned = it }
    }
    compose.onNodeWithText("验证页面加载失败，请刷新或改用扫码登录").assertIsDisplayed()
    compose.onNodeWithContentDescription("关闭验证").performClick()
    compose.runOnIdle { check(returned == false) }
    compose.onNodeWithText("返回填写验证码").performClick()
    compose.runOnIdle { check(returned == true) }
  }

  @Test fun preferredMethodFollowsPlatform() {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val app = context.applicationContext as CloudyApplication
    compose.setContent {
      LoginDialog(true, app.neteaseApi, app.qqMusicApi, app.bilibiliMusicApi,
        onLoginSuccess = {}, onDismiss = {})
    }
    compose.onNodeWithText("手机号").assertIsDisplayed()
    compose.onNodeWithText("App").assertDoesNotExist()
    compose.onNodeWithText("密码").performClick()
    compose.onNodeWithContentDescription("显示密码").performClick()
    compose.onNodeWithContentDescription("隐藏密码").performClick()
    compose.onNodeWithText(MusicPlatform.QQ.shortName).performClick()
    compose.onNodeWithText("App").assertDoesNotExist()
    compose.onNodeWithText("QQ 绑定手机号").assertIsDisplayed()
    compose.onNodeWithText("获取验证码").assertIsNotEnabled()
    compose.onNodeWithText("短信验证码登录").assertIsNotEnabled()
    compose.onNodeWithText("QQ 绑定手机号").performTextInput("13800000000")
    compose.onNodeWithText("获取验证码").assertIsEnabled()
    compose.onNodeWithText("短信验证码登录").assertIsNotEnabled()
    compose.onNodeWithText("短信验证码").performTextInput("012345")
    compose.onNodeWithText("012345").assertIsDisplayed()
    compose.onNodeWithText("短信验证码登录").assertIsEnabled()
    compose.onNodeWithText(MusicPlatform.BILIBILI.shortName).performClick()
    compose.onNodeWithText("App").assertIsSelected()
    compose.onNodeWithText("打开移动网页安全登录").assertExists()
  }
}
