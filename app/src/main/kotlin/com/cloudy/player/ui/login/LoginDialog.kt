package com.cloudy.player.ui.login

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import com.cloudy.player.data.qq.QqVerificationRequired
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import com.cloudy.player.ui.mochi.canScrollAny
import com.cloudy.player.ui.mochi.cloudyShortListBounce
import com.cloudy.player.ui.mochi.rememberCloudyOverscrollEffect
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.cloudy.player.data.bilibili.BiliGeetestChallenge
import com.cloudy.player.data.bilibili.BiliGeetestResult
import com.cloudy.player.data.bilibili.BilibiliMusicApi
import com.cloudy.player.data.multi.PlatformAccount
import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.data.netease.NeteaseApi
import com.cloudy.player.data.netease.QrLoginState
import com.cloudy.player.data.netease.UserProfile
import com.cloudy.player.data.qq.QqLoginProtocol
import com.cloudy.player.data.qq.QqMusicApi
import com.cloudy.player.data.qq.QqSmsRateLimitedException
import com.cloudy.player.ui.visual.CloudyGrowDialog
import com.cloudy.player.ui.visual.GlassPlace
import com.cloudy.player.ui.visual.GlassSurface
import com.cloudy.player.ui.visual.LocalWindowScene
import com.cloudy.player.ui.visual.SingleChoiceChips
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiTabBarDefaults
import ui.feice.mochi.basic.MochiTabRow
import com.cloudy.player.ui.visual.generateQrBitmap
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val LoginPlatforms = listOf(
  MusicPlatform.NETEASE,
  MusicPlatform.QQ,
  MusicPlatform.BILIBILI,
)

private enum class UnifiedLoginTab(val label: String) {
  APP("App"),
  SMS("验证码"),
  PASSWORD("密码"),
  QR("扫码"),
}

private fun isPackageInstalled(context: Context, packageName: String): Boolean =
  runCatching {
    context.packageManager.getPackageInfo(packageName, 0)
    true
  }.getOrDefault(false)

private fun copyToClipboard(context: Context, label: String, text: String, toastMsg: String) {
  context.getSystemService(ClipboardManager::class.java)
    .setPrimaryClip(ClipData.newPlainText(label, text))
  Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
}

private fun launchBilibiliAppAuth(context: Context, qrUrl: String): Boolean {
  val deepLink = Uri.parse(BilibiliMusicApi.biliAppDeepLink(qrUrl))
  for (pkg in listOf("tv.danmaku.bili", "com.bilibili.app.in")) {
    if (isPackageInstalled(context, pkg)) {
      val explicit = Intent(Intent.ACTION_VIEW, deepLink).apply {
        setPackage(pkg)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      if (runCatching { context.startActivity(explicit) }.isSuccess) return true
    }
  }
  val generic = Intent(Intent.ACTION_VIEW, deepLink).apply {
    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
  }
  if (runCatching { context.startActivity(generic) }.isSuccess) return true
  return runCatching {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(qrUrl)).apply {
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    })
  }.isSuccess
}

@Composable
fun LoginDialog(
  visible: Boolean,
  api: NeteaseApi,
  qqApi: QqMusicApi? = null,
  bilibiliApi: BilibiliMusicApi? = null,
  initialPlatform: MusicPlatform = MusicPlatform.NETEASE,
  enabledPlatforms: Set<MusicPlatform> = LoginPlatforms.toSet(),
  onLoginSuccess: (UserProfile) -> Unit,
  onPlatformLoginSuccess: (PlatformAccount) -> Unit = {},
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val available = LoginPlatforms.filter { it in enabledPlatforms }
  if (available.isEmpty()) return
  var platform by remember(visible, initialPlatform, available) {
    mutableStateOf(initialPlatform.takeIf { it in available } ?: available.first())
  }
  var webLoginSpec by remember { mutableStateOf<Triple<MusicPlatform, WebLoginMode, String>?>(null) }

  val biliInstalled = remember(visible) {
    isPackageInstalled(context, "tv.danmaku.bili") || isPackageInstalled(context, "com.bilibili.app.in")
  }

  // ---- NetEase state ----
  val ncmTabs = listOf(UnifiedLoginTab.SMS, UnifiedLoginTab.PASSWORD, UnifiedLoginTab.QR)
  var ncmTab by remember(visible, platform) { mutableStateOf(ncmTabs.first()) }
  var countryCode by remember { mutableStateOf("86") }
  var phoneInput by remember { mutableStateOf("") }
  var captchaInput by remember { mutableStateOf("") }
  var smsCountdown by remember { mutableIntStateOf(0) }
  var smsSending by remember { mutableStateOf(false) }
  var smsBusy by remember { mutableStateOf(false) }
  var smsInfo by remember { mutableStateOf<String?>(null) }
  var smsError by remember { mutableStateOf<String?>(null) }
  var accountInput by remember { mutableStateOf("") }
  var passwordInput by remember { mutableStateOf("") }
  var passwordVisible by remember(visible, platform, ncmTab) { mutableStateOf(false) }
  var passwordBusy by remember { mutableStateOf(false) }
  var passwordError by remember { mutableStateOf<String?>(null) }
  var ncmQrBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
  var ncmQrStatus by remember { mutableStateOf("正在准备网易云音乐授权会话...") }
  var ncmQrRefresh by remember { mutableIntStateOf(0) }

  // ---- QQ Music state ----
  val qqTabs = listOf(UnifiedLoginTab.SMS, UnifiedLoginTab.PASSWORD, UnifiedLoginTab.QR)
  var qqTab by remember(visible, platform) { mutableStateOf(qqTabs.first()) }
  var qqUseWeChat by remember { mutableStateOf(false) }

  var qqQrBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
  var qqQrStatus by remember { mutableStateOf("正在准备 QQ 音乐授权会话...") }
  var qqQrRefresh by remember { mutableIntStateOf(0) }
  var qqPhoneInput by remember(visible, platform) { mutableStateOf("") }
  var qqOtp by remember(visible, platform, qqTab) { mutableStateOf("") }
  var qqCooldown by remember { mutableIntStateOf(0) }
  LaunchedEffect(qqCooldown) {
    if (qqCooldown > 0) { delay(1000L); qqCooldown-- }
  }

  var qqAccountInput by remember { mutableStateOf("") }
  var qqWebBusy by remember { mutableStateOf(false) }
  var qqWebError by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(qqTab) { qqWebError = null }

  // ---- Bilibili state ----
  var biliTab by remember(visible, platform) { mutableStateOf(UnifiedLoginTab.APP) }
  var biliQrUrl by remember { mutableStateOf("") }
  var biliQrBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
  var biliQrStatus by remember { mutableStateOf("正在准备哔哩哔哩授权会话...") }
  var biliQrRefresh by remember { mutableIntStateOf(0) }
  var biliCountryCode by remember { mutableStateOf("86") }
  var biliPhone by remember { mutableStateOf("") }
  var biliSmsCode by remember { mutableStateOf("") }
  var biliCaptchaKey by remember { mutableStateOf("") }
  var biliSmsCountdown by remember { mutableIntStateOf(0) }
  var biliSmsSending by remember { mutableStateOf(false) }
  var biliSmsBusy by remember { mutableStateOf(false) }
  var biliSmsInfo by remember { mutableStateOf<String?>(null) }
  var biliSmsError by remember { mutableStateOf<String?>(null) }
  var biliUsername by remember { mutableStateOf("") }
  var biliPassword by remember { mutableStateOf("") }
  var biliPasswordVisible by remember(visible, platform, biliTab) { mutableStateOf(false) }
  var biliPasswordBusy by remember { mutableStateOf(false) }
  var biliPasswordError by remember { mutableStateOf<String?>(null) }
  var pendingGeetest by remember { mutableStateOf<Pair<BiliGeetestChallenge, (BiliGeetestResult) -> Unit>?>(null) }

  // SMS countdowns
  LaunchedEffect(smsCountdown) {
    if (smsCountdown > 0) {
      delay(1000L)
      smsCountdown -= 1
    }
  }
  LaunchedEffect(biliSmsCountdown) {
    if (biliSmsCountdown > 0) {
      delay(1000L)
      biliSmsCountdown -= 1
    }
  }

  // NetEase QR polling
  LaunchedEffect(visible, platform, ncmTab, ncmQrRefresh) {
    if (!visible || platform != MusicPlatform.NETEASE) return@LaunchedEffect
    if (ncmTab != UnifiedLoginTab.QR) return@LaunchedEffect
    ncmQrBitmap = null
    ncmQrStatus = "正在生成登录二维码..."
    val key = runCatching { api.createQrKey() }.getOrElse { err ->
      ncmQrStatus = err.message ?: "创建授权会话失败"
      return@LaunchedEffect
    }
    val url = api.qrLoginUrl(key)
    ncmQrBitmap = generateQrBitmap(url, 420)
    ncmQrStatus = "使用另一台设备的网易云音乐 App 扫码"
    while (true) {
      delay(2000L)
      val check = runCatching { api.checkQrLogin(key) }.getOrNull() ?: continue
      when (check.state) {
        QrLoginState.WAITING -> Unit
        QrLoginState.SCANNED -> ncmQrStatus = "已打开授权页（${check.nickname}），请点击确认登录"
        QrLoginState.EXPIRED -> {
          ncmQrStatus = "授权已过期，请点击刷新"
          break
        }
        QrLoginState.CONFIRMED -> {
          ncmQrStatus = "登录成功，正在同步账号..."
          val prof = runCatching { api.getCurrentAccount() }.getOrNull()
          if (prof != null) onLoginSuccess(prof) else ncmQrStatus = "获取账号信息失败，请重试"
          break
        }
        QrLoginState.ERROR -> ncmQrStatus = check.message.ifBlank { "登录状态异常 (${check.code})" }
      }
    }
  }

  // QQ and WeChat QR sessions are active only on the QR tab.
  LaunchedEffect(visible, platform, qqTab, qqUseWeChat, qqQrRefresh) {
    val qApi = qqApi ?: return@LaunchedEffect
    if (!visible || platform != MusicPlatform.QQ) return@LaunchedEffect
    if (qqTab != UnifiedLoginTab.QR) return@LaunchedEffect
    qqQrBitmap = null

    if (!qqUseWeChat) {
      qqQrStatus = "正在获取 QQ 登录二维码..."
      val session = runCatching { qApi.createQqQr() }.getOrElse { err ->
        qqQrStatus = err.message ?: "获取 QQ 授权会话失败"
        return@LaunchedEffect
      }
      qqQrBitmap = BitmapFactory.decodeByteArray(session.pngBytes, 0, session.pngBytes.size)?.asImageBitmap()
      qqQrStatus = "使用另一台设备的手机 QQ 扫码"
      while (true) {
        delay(1500L)
        val poll = runCatching { qApi.pollQqQr(session.qrsig) }.getOrElse { err ->
          qqQrStatus = err.message ?: "QQ 登录异常，请点击刷新"
          break
        }

        qqQrStatus = poll.message
        if (poll.state == QrLoginState.CONFIRMED && poll.account != null) {
          onPlatformLoginSuccess(poll.account)
          break
        }
        if (poll.state == QrLoginState.EXPIRED || poll.state == QrLoginState.ERROR) break
      }
    } else {
      qqQrStatus = "正在获取微信登录二维码..."
      val session = runCatching { qApi.createWeChatQr() }.getOrElse { err ->
        qqQrStatus = err.message ?: "获取微信授权会话失败"
        return@LaunchedEffect
      }

      qqQrBitmap = generateQrBitmap(session.confirmUrl, 420)
      qqQrStatus = "使用另一台设备的微信扫码"
      var wxLast = ""
      while (true) {
        delay(900L)
        val poll = runCatching { qApi.pollWeChatQr(session.uuid, wxLast) }.getOrElse { err ->
          qqQrStatus = err.message ?: "微信登录异常，请点击刷新"
          break
        }
        wxLast = poll.wxLastCode
        qqQrStatus = poll.message
        if (poll.state == QrLoginState.CONFIRMED && poll.account != null) {
          onPlatformLoginSuccess(poll.account)
          break
        }
        if (poll.state == QrLoginState.EXPIRED || poll.state == QrLoginState.ERROR) break
      }
    }
  }

  // Bilibili App direct jump & QR shared session polling
  LaunchedEffect(visible, platform, biliTab, biliQrRefresh) {
    val bApi = bilibiliApi ?: return@LaunchedEffect
    if (!visible || platform != MusicPlatform.BILIBILI) return@LaunchedEffect
    if (biliTab != UnifiedLoginTab.APP && biliTab != UnifiedLoginTab.QR) return@LaunchedEffect
    biliQrBitmap = null
    biliQrUrl = ""
    biliQrStatus = if (biliTab == UnifiedLoginTab.APP) "正在准备哔哩哔哩 App 授权链接..." else "正在获取 B 站登录二维码..."
    val session = runCatching { bApi.createQr() }.getOrElse { err ->
      biliQrStatus = err.message ?: "创建授权会话失败"
      return@LaunchedEffect
    }
    biliQrUrl = session.qrUrl
    if (biliTab == UnifiedLoginTab.QR) {
      biliQrBitmap = generateQrBitmap(session.qrUrl, 420)
      biliQrStatus = "备用方式：使用另一台设备的哔哩哔哩 App 扫码"
    } else {
      biliQrStatus = if (biliInstalled) "已就绪：点击下方按钮直接打开哔哩哔哩 App 确认授权"
      else "未检测到本机哔哩哔哩客户端，可改用右侧「验证码」或「密码」登录"
    }
    while (true) {
      delay(2000L)
      val poll = runCatching { bApi.pollQr(session.qrcodeKey) }.getOrElse { err ->
        biliQrStatus = err.message ?: "授权轮询异常，请点击刷新"
        break
      }
      if (poll.state == QrLoginState.SCANNED || poll.state == QrLoginState.EXPIRED || poll.state == QrLoginState.ERROR) {
        biliQrStatus = poll.message
      }
      if (poll.state == QrLoginState.CONFIRMED && poll.account != null) {
        onPlatformLoginSuccess(poll.account)
        break
      }
      if (poll.state == QrLoginState.EXPIRED || poll.state == QrLoginState.ERROR) break
    }
  }

  // In-app Geetest dialog for Bilibili native SMS / Password login
  pendingGeetest?.let { (challenge, onDone) ->
    BiliGeetestDialog(
      challenge = challenge,
      onVerified = { result ->
        pendingGeetest = null
        onDone(result)
      },
      onError = { msg ->
        pendingGeetest = null
        biliSmsSending = false
        biliPasswordBusy = false
        biliSmsError = msg
        biliPasswordError = msg
      },
      onDismiss = {
        pendingGeetest = null
        biliSmsSending = false
        biliPasswordBusy = false
      },
    )
  }

  // Official web password and Bilibili login pages.
  webLoginSpec?.let { (target, mode, prefill) ->
    PlatformWebLoginDialog(
      platform = target,
      mode = mode,
      prefillAccount = prefill,
      onQqOAuthCodeCaptured = if (target == MusicPlatform.QQ) { code, isWeChat ->
        webLoginSpec = null
        scope.launch {
          qqWebBusy = true
          qqWebError = null
          runCatching {
            val qApi = qqApi ?: error("QQ 音源未初始化")
            if (isWeChat) qApi.loginWithWeChatCode(code, "微信授权")
            else qApi.loginWithQqOAuthCode(
              code,
              "QQ 账号密码",
            )
          }
            .onSuccess { acct -> onPlatformLoginSuccess(acct) }
            .onFailure { err -> qqWebError = err.message ?: "QQ 登录失败" }
          qqWebBusy = false
        }
      } else null,
      onCookieCaptured = { capturedCookie ->
        webLoginSpec = null
        scope.launch {
          when (target) {
            MusicPlatform.QQ -> {
              qqWebBusy = true
              qqWebError = null
              runCatching {
                qqApi?.verifyCookieAndSave(
                  capturedCookie,
                  "QQ 账号密码",
                )
              }
                .onSuccess { acct -> if (acct != null) onPlatformLoginSuccess(acct) }
                .onFailure { err -> qqWebError = err.message ?: "QQ 登录校验失败" }
              qqWebBusy = false
            }
            MusicPlatform.BILIBILI -> {
              runCatching { bilibiliApi?.verifyCookieAndSave(capturedCookie, "B站安全登录") }
                .onSuccess { acct -> if (acct != null) onPlatformLoginSuccess(acct) }
                .onFailure { err -> Toast.makeText(context, err.message ?: "B 站登录失败", Toast.LENGTH_SHORT).show() }
            }
            else -> Unit
          }
        }
      },
      onDismiss = { webLoginSpec = null },
    )
  }

  CloudyGrowDialog(
    visible = visible,
    onDismiss = onDismiss,
  ) {
    GlassSurface(
      place = GlassPlace.DIALOG,
      source = LocalWindowScene.current,
      corner = 24.dp,
      modifier = Modifier
        .fillMaxWidth(0.92f)
        .padding(vertical = 16.dp),
    ) {
      val loginScroll = rememberScrollState()
      val loginOverscroll = rememberCloudyOverscrollEffect()
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .cloudyShortListBounce(loginOverscroll, loginScroll::canScrollAny)
          .verticalScroll(loginScroll, flingBehavior = MochiScrollDefaults.flingBehavior(), overscrollEffect = loginOverscroll)
          .padding(20.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Box(
              modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(Color(platform.brandColor)),
            )
            Column {
              Text(
                text = "登录 ${platform.displayName}",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
              )
              Text(
                text = when (platform) {
                  MusicPlatform.NETEASE -> "支持手机验证码、密码与扫码登录"
                  MusicPlatform.QQ -> "支持手机验证码、密码与 QQ / 微信扫码登录"
                  MusicPlatform.BILIBILI -> "支持打开 B 站 App 授权、手机验证码与密码"
                  MusicPlatform.LOCAL -> ""
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          MochiIconButton(onClick = onDismiss, style = MochiButtonStyle.Text) {
            Icon(Icons.Rounded.Close, contentDescription = "关闭")
          }
        }

        if (available.size > 1 && (qqApi != null || bilibiliApi != null)) {
          Spacer(Modifier.height(8.dp))
          val platformTabs = remember(available) {
            available.map { it.shortName }.toImmutableList()
          }
          val activePlatformIdx = available.indexOf(platform).coerceAtLeast(0)
          val brandColor by animateColorAsState(
            targetValue = Color(platform.brandColor),
            label = "loginPlatformBrand",
          )
          MochiTabRow(
            tabs = platformTabs,
            selectedIndex = activePlatformIdx,
            onSelect = { idx -> platform = available[idx] },
            modifier = Modifier.fillMaxWidth(),
            scrollable = false,
            colors = MochiTabBarDefaults.colors(
              container = Color.Transparent,
              selectedContent = brandColor,
              content = MaterialTheme.colorScheme.onSurfaceVariant,
              indicator = brandColor,
            ),
          )
        }

        Spacer(Modifier.height(10.dp))

        when (platform) {
          MusicPlatform.NETEASE -> {
            SingleChoiceChips(
              labels = ncmTabs.map { it.label },
              selected = ncmTabs.indexOf(ncmTab),
              modifier = Modifier.fillMaxWidth(),
              spacing = 8.dp,
            ) { index ->
              val tab = ncmTabs[index]
              if (tab == UnifiedLoginTab.PASSWORD && accountInput.isBlank() && phoneInput.isNotBlank()) {
                accountInput = phoneInput
              }
              ncmTab = tab
            }

            Spacer(Modifier.height(14.dp))

            when (ncmTab) {
              UnifiedLoginTab.APP -> Unit
              UnifiedLoginTab.SMS -> {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    OutlinedTextField(
                      value = countryCode,
                      onValueChange = { input -> countryCode = input.filter { it.isDigit() }.take(4) },
                      label = { Text("区号") },
                      prefix = { Text("+") },
                      singleLine = true,
                      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                      modifier = Modifier.width(88.dp),
                    )
                    OutlinedTextField(
                      value = phoneInput,
                      onValueChange = { input ->
                        phoneInput = input.filter { it.isDigit() }.take(15)
                        smsError = null
                      },
                      label = { Text("手机号") },
                      placeholder = { Text("输入 11 位手机号") },
                      singleLine = true,
                      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                      modifier = Modifier.weight(1f),
                    )
                  }

                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    OutlinedTextField(
                      value = captchaInput,
                      onValueChange = { input ->
                        captchaInput = input.filter { it.isDigit() }.take(6)
                        smsError = null
                      },
                      label = { Text("短信验证码") },
                      placeholder = { Text("4-6 位数字") },
                      singleLine = true,
                      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                      modifier = Modifier.weight(1f),
                    )
                    MochiButton(
                      enabled = !smsSending && smsCountdown == 0 && phoneInput.length >= 5,
                      style = MochiButtonStyle.Tonal,
                      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                      onClick = {
                        scope.launch {
                          smsSending = true
                          smsError = null
                          smsInfo = null
                          runCatching { api.sendSmsCaptcha(phoneInput, countryCode) }
                            .onSuccess {
                              smsCountdown = 60
                              smsInfo = "验证码已发送，请查收短信"
                            }
                            .onFailure { err -> smsError = err.message ?: "发送验证码失败" }
                          smsSending = false
                        }
                      },
                    ) {
                      Text(
                        when {
                          smsSending -> "发送中..."
                          smsCountdown > 0 -> "${smsCountdown}s"
                          else -> "获取验证码"
                        },
                        maxLines = 1,
                      )
                    }
                  }

                  smsInfo?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                  smsError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

                  MochiButton(
                    enabled = !smsBusy && phoneInput.length >= 5 && captchaInput.length >= 4,
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    onClick = {
                      scope.launch {
                        smsBusy = true
                        smsError = null
                        runCatching { api.loginWithCaptcha(phoneInput, captchaInput, countryCode) }
                          .onSuccess { prof -> onLoginSuccess(prof) }
                          .onFailure { err -> smsError = err.message ?: "验证码登录失败" }
                        smsBusy = false
                      }
                    },
                  ) {
                    if (smsBusy) {
                      CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary)
                      Spacer(Modifier.width(8.dp))
                    } else {
                      Icon(Icons.Rounded.Sms, contentDescription = null, modifier = Modifier.size(18.dp))
                      Spacer(Modifier.width(8.dp))
                    }
                    Text(if (smsBusy) "登录中..." else "验证码登录")
                  }
                }
              }

              UnifiedLoginTab.PASSWORD -> {
                val isEmail = accountInput.contains("@")
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    if (!isEmail) {
                      OutlinedTextField(
                        value = countryCode,
                        onValueChange = { input -> countryCode = input.filter { it.isDigit() }.take(4) },
                        label = { Text("区号") },
                        prefix = { Text("+") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(88.dp),
                      )
                    }
                    OutlinedTextField(
                      value = accountInput,
                      onValueChange = {
                        accountInput = it.trim()
                        passwordError = null
                      },
                      label = { Text("手机号 / 网易邮箱") },
                      placeholder = { Text("输入手机号或邮箱") },
                      singleLine = true,
                      keyboardOptions = KeyboardOptions(keyboardType = if (isEmail) KeyboardType.Email else KeyboardType.Text),
                      modifier = Modifier.weight(1f),
                    )
                  }

                  OutlinedTextField(
                    value = passwordInput,
                    onValueChange = {
                      passwordInput = it
                      passwordError = null
                    },
                    label = { Text("登录密码") },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                      IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(
                          imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                          contentDescription = if (passwordVisible) "隐藏密码" else "显示密码",
                        )
                      }
                    },
                    modifier = Modifier.fillMaxWidth(),
                  )

                  Text(
                    text = "若网易云提示安全验证，请改用手机验证码或扫码登录。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  passwordError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

                  MochiButton(
                    enabled = !passwordBusy && accountInput.isNotBlank() && passwordInput.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    onClick = {
                      scope.launch {
                        passwordBusy = true
                        passwordError = null
                        runCatching { api.loginWithPassword(accountInput, passwordInput, countryCode) }
                          .onSuccess { prof -> onLoginSuccess(prof) }
                          .onFailure { err -> passwordError = err.message ?: "账号密码登录失败" }
                        passwordBusy = false
                      }
                    },
                  ) {
                    if (passwordBusy) {
                      CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary)
                      Spacer(Modifier.width(8.dp))
                    } else {
                      Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                      Spacer(Modifier.width(8.dp))
                    }
                    Text(if (passwordBusy) "登录中..." else "密码登录")
                  }
                }
              }

              UnifiedLoginTab.QR -> QrLoginBlock(ncmQrBitmap, ncmQrStatus) { ncmQrRefresh++ }
            }
          }

          MusicPlatform.QQ -> {
            SingleChoiceChips(
              labels = qqTabs.map { it.label },
              selected = qqTabs.indexOf(qqTab),
              modifier = Modifier.fillMaxWidth(),
              spacing = 8.dp,
            ) { idx -> qqTab = qqTabs[idx] }

            Spacer(Modifier.height(14.dp))

            when (qqTab) {
              UnifiedLoginTab.APP -> Unit
              UnifiedLoginTab.SMS -> {
                val smsScope = rememberCoroutineScope()
                val otpFocusRequester = remember { FocusRequester() }
                var verifyLogin by remember { mutableStateOf(false) }
                var verification by remember { mutableStateOf<String?>(null) }
                var verificationHint by remember { mutableStateOf("") }
                var focusOtpTick by remember { mutableIntStateOf(0) }
                var busy by remember { mutableStateOf(false) }
                var notice by remember { mutableStateOf("") }
                var noticeIsError by remember { mutableStateOf(false) }

                LaunchedEffect(focusOtpTick) {
                  if (focusOtpTick > 0) {
                    delay(120)
                    runCatching { otpFocusRequester.requestFocus() }
                  }
                }

                fun sendQqSms(fromSecurity: Boolean, auto: Boolean) {
                  val api = qqApi ?: return
                  val normalizedPhone = QqLoginProtocol.normalizePhone(qqPhoneInput)
                  if (!QqLoginProtocol.isValidChinaPhone(normalizedPhone)) {
                    notice = "请输入正确的 11 位手机号"
                    noticeIsError = true
                    return
                  }
                  if (busy || (!fromSecurity && qqCooldown > 0)) return
                  busy = true
                  if (!fromSecurity) {
                    notice = "正在请求验证码…"
                    noticeIsError = false
                  } else if (!auto) {
                    verificationHint = ""
                  }
                  smsScope.launch {
                    try {
                      val challenge = api.requestQqSms(normalizedPhone)
                      if (challenge != null) {
                        verifyLogin = false
                        if (fromSecurity && verification != null) {
                          if (!auto) {
                            if (challenge != verification) verification = challenge
                            verificationHint = "验证尚未完成，请先在上方完成人机验证后再试"
                          }
                        } else {
                          verificationHint = ""
                          notice = "请完成腾讯安全验证"
                          noticeIsError = false
                          verification = challenge
                        }
                      } else {
                        verification = null
                        verificationHint = ""
                        qqCooldown = 60
                        notice = "验证码已发送至 ${QqLoginProtocol.maskPhone(normalizedPhone)}"
                        noticeIsError = false
                        focusOtpTick++
                      }
                    } catch (rate: QqSmsRateLimitedException) {
                      if (fromSecurity) {
                        verification = null
                        verificationHint = ""
                        qqCooldown = maxOf(qqCooldown, 60)
                        notice = "安全验证已通过，若已收到短信请直接填写验证码，或稍后重发"
                        noticeIsError = false
                        focusOtpTick++
                      } else {
                        notice = rate.message ?: "验证码发送过于频繁，请稍后再试"
                        noticeIsError = true
                      }
                    } catch (err: IllegalStateException) {
                      if (fromSecurity) {
                        verification = null
                        verificationHint = ""
                      }
                      notice = err.message ?: "验证码发送失败"
                      noticeIsError = true
                    } catch (err: IllegalArgumentException) {
                      if (fromSecurity) {
                        verification = null
                        verificationHint = ""
                      }
                      notice = err.message ?: "请输入正确的 11 位手机号"
                      noticeIsError = true
                    } catch (_: Exception) {
                      if (fromSecurity) {
                        verification = null
                        verificationHint = ""
                      }
                      notice = "请求未完成，请检查网络或改用扫码登录"
                      noticeIsError = true
                    } finally {
                      busy = false
                    }
                  }
                }

                fun submitQqSmsLogin(fromSecurity: Boolean, auto: Boolean) {
                  val api = qqApi ?: return
                  val normalizedPhone = QqLoginProtocol.normalizePhone(qqPhoneInput)
                  val cleanOtp = qqOtp.trim()
                  if (!QqLoginProtocol.isValidChinaPhone(normalizedPhone) || cleanOtp.length < 4 || busy) return
                  busy = true
                  if (!fromSecurity) {
                    notice = "正在验证…"
                    noticeIsError = false
                  } else if (!auto) {
                    verificationHint = ""
                  }
                  smsScope.launch {
                    try {
                      val account = api.loginWithQqSms(normalizedPhone, cleanOtp)
                      verification = null
                      verificationHint = ""
                      qqOtp = ""
                      notice = ""
                      noticeIsError = false
                      onPlatformLoginSuccess(account)
                    } catch (challenge: QqVerificationRequired) {
                      verifyLogin = true
                      if (fromSecurity && verification != null) {
                        if (!auto) {
                          if (challenge.address != verification) verification = challenge.address
                          verificationHint = "验证尚未完成，请先在上方完成人机验证后再试"
                        }
                      } else {
                        verificationHint = ""
                        notice = "请完成腾讯安全验证"
                        noticeIsError = false
                        verification = challenge.address
                      }
                    } catch (err: IllegalStateException) {
                      if (fromSecurity) {
                        verification = null
                        verificationHint = ""
                      }
                      notice = err.message ?: "登录失败"
                      noticeIsError = true
                    } catch (err: IllegalArgumentException) {
                      if (fromSecurity) {
                        verification = null
                        verificationHint = ""
                      }
                      notice = err.message ?: "手机号或验证码格式有误"
                      noticeIsError = true
                    } catch (_: Exception) {
                      if (fromSecurity) {
                        verification = null
                        verificationHint = ""
                      }
                      notice = "登录未完成，请稍后重试"
                      noticeIsError = true
                    } finally {
                      busy = false
                    }
                  }
                }

                verification?.let { address ->
                  QqSmsVerificationDialog(
                    address = address,
                    hint = verificationHint,
                    verifying = busy,
                    confirmLabel = if (verifyLogin) "我已完成验证，继续登录" else "我已完成验证，发送验证码",
                    onVerificationSignal = {
                      if (verification != null) {
                        if (verifyLogin) submitQqSmsLogin(fromSecurity = true, auto = true)
                        else sendQqSms(fromSecurity = true, auto = true)
                      }
                    },
                  ) { completed ->
                    if (!completed) {
                      verification = null
                      verificationHint = ""
                      notice = "已关闭安全验证"
                      noticeIsError = false
                    } else if (verifyLogin) {
                      submitQqSmsLogin(fromSecurity = true, auto = false)
                    } else {
                      sendQqSms(fromSecurity = true, auto = false)
                    }
                  }
                }
                val valid = QqLoginProtocol.isValidChinaPhone(qqPhoneInput)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                  OutlinedTextField(
                    value = qqPhoneInput, enabled = !busy,
                    onValueChange = {
                      val normalized = QqLoginProtocol.normalizePhone(it).take(11)
                      if (normalized != qqPhoneInput) {
                        qqPhoneInput = normalized
                        qqOtp = ""
                        notice = ""
                        noticeIsError = false
                      }
                    },
                    label = { Text("QQ 绑定手机号") }, prefix = { Text("+86 ") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                  )
                  OutlinedTextField(
                    value = qqOtp, enabled = !busy, singleLine = true,
                    onValueChange = {
                      qqOtp = it.filter { c -> c in '0'..'9' }.take(8)
                      if (noticeIsError) {
                        notice = ""
                        noticeIsError = false
                      }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text("短信验证码") },
                    modifier = Modifier.fillMaxWidth().focusRequester(otpFocusRequester),
                    trailingIcon = {
                      MochiButton(
                        enabled = valid && !busy && qqCooldown == 0 && qqApi != null,
                        style = MochiButtonStyle.Text,
                        onClick = { sendQqSms(fromSecurity = false, auto = false) },
                      ) { Text(if (qqCooldown > 0) "${qqCooldown}s" else "获取验证码") }
                    },
                  )
                  if (notice.isNotEmpty()) {
                    Text(
                      text = notice,
                      style = MaterialTheme.typography.bodySmall,
                      color = if (noticeIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  MochiButton(
                    enabled = valid && qqOtp.length >= 4 && !busy && qqApi != null,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { submitQqSmsLogin(fromSecurity = false, auto = false) },
                  ) { Text(if (busy && verification == null) "登录中…" else "短信验证码登录") }
                }
              }

              UnifiedLoginTab.PASSWORD -> {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                  OutlinedTextField(
                    value = qqAccountInput,
                    onValueChange = {
                      qqAccountInput = it.trim()
                      qqWebError = null
                    },
                    label = { Text("QQ 账号 / 邮箱") },
                    placeholder = { Text("输入 QQ 号或邮箱（可选预填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                  )
                  Text(
                    text = "通过腾讯官方移动密码登录页输入 QQ 密码并完成安全滑块校验，登录成功后自动返回 Cloudy。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  qqWebError?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                  }
                  MochiButton(
                    enabled = !qqWebBusy,
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    onClick = {
                      webLoginSpec = Triple(MusicPlatform.QQ, WebLoginMode.QQ_MOBILE_PASSWORD, qqAccountInput)
                    },
                  ) {
                    if (qqWebBusy) {
                      CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary)
                      Spacer(Modifier.width(8.dp))
                    } else {
                      Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                      Spacer(Modifier.width(8.dp))
                    }
                    Text(if (qqWebBusy) "正在登录..." else "QQ 账号密码登录")
                  }
                }
              }

              UnifiedLoginTab.QR -> {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                  SingleChoiceChips(
                    labels = listOf("QQ 扫码", "微信扫码"),
                    selected = if (qqUseWeChat) 1 else 0,
                    modifier = Modifier.fillMaxWidth(),
                    spacing = 8.dp,
                  ) { idx -> qqUseWeChat = idx == 1 }
                  QrLoginBlock(qqQrBitmap, qqQrStatus) { qqQrRefresh++ }
                }
              }
            }
          }

          MusicPlatform.BILIBILI -> {
            SingleChoiceChips(
              labels = UnifiedLoginTab.entries.map { it.label },
              selected = biliTab.ordinal,
              modifier = Modifier.fillMaxWidth(),
              spacing = 8.dp,
            ) { idx ->
              val next = UnifiedLoginTab.entries[idx]
              if (next == UnifiedLoginTab.PASSWORD && biliUsername.isBlank() && biliPhone.isNotBlank()) {
                biliUsername = biliPhone
              }
              biliTab = next
            }

            Spacer(Modifier.height(14.dp))

            when (biliTab) {
              UnifiedLoginTab.APP -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AppAuthLaunchBlock(
                  statusText = biliQrStatus,
                  primaryLabel = if (biliInstalled) "打开哔哩哔哩 App 一键授权" else "尝试拉起哔哩哔哩授权页",
                  ready = biliQrUrl.isNotBlank(),
                  onLaunch = {
                    val ok = launchBilibiliAppAuth(context, biliQrUrl)
                    if (!ok) {
                      Toast.makeText(context, "未能拉起哔哩哔哩 App，请使用「验证码」或「密码」登录", Toast.LENGTH_SHORT).show()
                    }
                  },
                  onRefresh = { biliQrRefresh++ },
                  onCopy = {
                    copyToClipboard(context, "B站授权链接", biliQrUrl, "已复制授权链接，可在 B 站内打开")
                  },
                )
                MochiButton(
                  onClick = { webLoginSpec = Triple(MusicPlatform.BILIBILI, WebLoginMode.BILI_MOBILE_WEB, "") },
                  modifier = Modifier.align(Alignment.End),
                  style = MochiButtonStyle.Text,
                ) {
                  Text("打开移动网页安全登录")
                }
              }

              UnifiedLoginTab.SMS -> {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    OutlinedTextField(
                      value = biliCountryCode,
                      onValueChange = { input -> biliCountryCode = input.filter { it.isDigit() }.take(4) },
                      label = { Text("区号") },
                      prefix = { Text("+") },
                      singleLine = true,
                      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                      modifier = Modifier.width(88.dp),
                    )
                    OutlinedTextField(
                      value = biliPhone,
                      onValueChange = { input ->
                        biliPhone = input.filter { it.isDigit() }.take(15)
                        biliSmsError = null
                      },
                      label = { Text("B 站手机号") },
                      placeholder = { Text("输入 11 位手机号") },
                      singleLine = true,
                      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                      modifier = Modifier.weight(1f),
                    )
                  }

                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    OutlinedTextField(
                      value = biliSmsCode,
                      onValueChange = { input ->
                        biliSmsCode = input.filter { it.isDigit() }.take(6)
                        biliSmsError = null
                      },
                      label = { Text("短信验证码") },
                      placeholder = { Text("6 位数字") },
                      singleLine = true,
                      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                      modifier = Modifier.weight(1f),
                    )
                    MochiButton(
                      enabled = !biliSmsSending && biliSmsCountdown == 0 && biliPhone.length >= 5,
                      style = MochiButtonStyle.Tonal,
                      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                      onClick = {
                        val bApi = bilibiliApi ?: return@MochiButton
                        scope.launch {
                          biliSmsSending = true
                          biliSmsError = null
                          biliSmsInfo = null
                          runCatching { bApi.getLoginCaptcha() }
                            .onSuccess { challenge ->
                              pendingGeetest = challenge to { geetestRes ->
                                scope.launch {
                                  runCatching { bApi.sendSmsCode(biliPhone, biliCountryCode, geetestRes) }
                                    .onSuccess { key ->
                                      biliCaptchaKey = key
                                      biliSmsCountdown = 60
                                      biliSmsInfo = "验证码已发送，请查收 B 站短信"
                                    }
                                    .onFailure { err -> biliSmsError = err.message ?: "发送验证码失败" }
                                  biliSmsSending = false
                                }
                              }
                            }
                            .onFailure { err ->
                              biliSmsError = err.message ?: "拉起安全验证失败"
                              biliSmsSending = false
                            }
                        }
                      },
                    ) {
                      Text(
                        when {
                          biliSmsSending -> "验证中..."
                          biliSmsCountdown > 0 -> "${biliSmsCountdown}s"
                          else -> "获取验证码"
                        },
                        maxLines = 1,
                      )
                    }
                  }

                  biliSmsInfo?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                  biliSmsError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

                  MochiButton(
                    enabled = !biliSmsBusy && biliPhone.length >= 5 && biliSmsCode.length >= 4 && biliCaptchaKey.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    onClick = {
                      val bApi = bilibiliApi ?: return@MochiButton
                      scope.launch {
                        biliSmsBusy = true
                        biliSmsError = null
                        runCatching { bApi.loginWithSms(biliPhone, biliSmsCode, biliCaptchaKey, biliCountryCode) }
                          .onSuccess { acct -> onPlatformLoginSuccess(acct) }
                          .onFailure { err -> biliSmsError = err.message ?: "验证码登录失败" }
                        biliSmsBusy = false
                      }
                    },
                  ) {
                    if (biliSmsBusy) {
                      CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary)
                      Spacer(Modifier.width(8.dp))
                    } else {
                      Icon(Icons.Rounded.Sms, contentDescription = null, modifier = Modifier.size(18.dp))
                      Spacer(Modifier.width(8.dp))
                    }
                    Text(if (biliSmsBusy) "登录中..." else "验证码登录")
                  }
                }
              }

              UnifiedLoginTab.PASSWORD -> {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                  OutlinedTextField(
                    value = biliUsername,
                    onValueChange = { biliUsername = it.trim(); biliPasswordError = null },
                    label = { Text("手机号 / 邮箱") },
                    placeholder = { Text("输入 B 站登录手机号或邮箱") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                  )
                  OutlinedTextField(
                    value = biliPassword,
                    onValueChange = { biliPassword = it; biliPasswordError = null },
                    label = { Text("登录密码") },
                    singleLine = true,
                    visualTransformation = if (biliPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                      IconButton(onClick = { biliPasswordVisible = !biliPasswordVisible }) {
                        Icon(
                          imageVector = if (biliPasswordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                          contentDescription = if (biliPasswordVisible) "隐藏密码" else "显示密码",
                        )
                      }
                    },
                    modifier = Modifier.fillMaxWidth(),
                  )
                  Text(
                    text = "密码会使用 B 站官方 RSA 公钥在本机加密后提交；若触发异地二次验证，可切至「App」或「验证码」。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  biliPasswordError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                  MochiButton(
                    enabled = !biliPasswordBusy && biliUsername.isNotBlank() && biliPassword.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    onClick = {
                      val bApi = bilibiliApi ?: return@MochiButton
                      scope.launch {
                        biliPasswordBusy = true
                        biliPasswordError = null
                        runCatching { bApi.getLoginCaptcha() }
                          .onSuccess { challenge ->
                            pendingGeetest = challenge to { geetestRes ->
                              scope.launch {
                                runCatching { bApi.loginWithPassword(biliUsername, biliPassword, geetestRes) }
                                  .onSuccess { acct -> onPlatformLoginSuccess(acct) }
                                  .onFailure { err -> biliPasswordError = err.message ?: "账号密码登录失败" }
                                biliPasswordBusy = false
                              }
                            }
                          }
                          .onFailure { err ->
                            biliPasswordError = err.message ?: "拉起安全验证失败"
                            biliPasswordBusy = false
                          }
                      }
                    },
                  ) {
                    if (biliPasswordBusy) {
                      CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary)
                      Spacer(Modifier.width(8.dp))
                    } else {
                      Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                      Spacer(Modifier.width(8.dp))
                    }
                    Text(if (biliPasswordBusy) "验证并登录中..." else "密码登录")
                  }
                }
              }

              UnifiedLoginTab.QR -> QrLoginBlock(biliQrBitmap, biliQrStatus) { biliQrRefresh++ }
            }
          }

          MusicPlatform.LOCAL -> Unit
        }
      }
    }
  }
}

@Composable
private fun AppAuthLaunchBlock(
  statusText: String,
  primaryLabel: String,
  ready: Boolean,
  onLaunch: () -> Unit,
  onRefresh: () -> Unit,
  onCopy: () -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(
      text = statusText,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    MochiButton(
      enabled = ready,
      onClick = onLaunch,
      modifier = Modifier.fillMaxWidth().height(46.dp),
    ) {
      Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(8.dp))
      Text(primaryLabel)
    }
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      MochiButton(
        onClick = onRefresh,
        modifier = Modifier.weight(1f),
        style = MochiButtonStyle.Outlined,
      ) {
        Text("刷新授权")
      }
      MochiButton(
        enabled = ready,
        onClick = onCopy,
        modifier = Modifier.weight(1f),
        style = MochiButtonStyle.Outlined,
      ) {
        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text("复制链接")
      }
    }
  }
}

@Composable
private fun QrLoginBlock(
  bitmap: ImageBitmap?,
  statusText: String,
  onRefresh: () -> Unit,
) {
  Column(
    modifier = Modifier.fillMaxWidth(),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Box(
      modifier = Modifier
        .size(196.dp)
        .clip(MochiRoundedRectangle(14.dp))
        .background(Color.White)
        .padding(8.dp),
      contentAlignment = Alignment.Center,
    ) {
      if (bitmap != null) {
        Image(bitmap = bitmap, contentDescription = "登录二维码", modifier = Modifier.size(180.dp))
      } else {
        CircularProgressIndicator()
      }
    }
    Text(
      text = statusText,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    MochiButton(onClick = onRefresh, style = MochiButtonStyle.Text) {
      Text("刷新二维码")
    }
  }
}
