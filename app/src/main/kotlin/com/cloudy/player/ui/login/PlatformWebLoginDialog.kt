package com.cloudy.player.ui.login

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cloudy.player.data.bilibili.BiliGeetestChallenge
import com.cloudy.player.data.bilibili.BiliGeetestResult
import com.cloudy.player.data.bilibili.BilibiliMusicApi
import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.data.qq.QqMusicApi
import com.cloudy.player.data.qq.QqLoginProtocol
import kotlinx.coroutines.delay

internal enum class WebLoginMode {
  QQ_MOBILE_PASSWORD,
  BILI_MOBILE_WEB,
}

private const val ANDROID_MOBILE_UA =
  "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

private val APP_JUMP_SCHEMES = setOf(
  "wtloginmqq",
  "mqqapi",
  "mqqopensdkapi",
  "mqq",
  "tim",
  "weixin",
  "wechat",
  "bilibili",
)

/**
 * Mobile-first in-app WebView login dialog for QQ Music and Bilibili.
 * - Only Bilibili can launch an external client.
 * - Automatically intercepts QQ/WeChat OAuth redirect `code=` for instant token exchange
 * - Continuously monitors CookieManager for `qqmusic_key` / `SESSDATA`
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun PlatformWebLoginDialog(
  platform: MusicPlatform,
  mode: WebLoginMode = when (platform) {
    MusicPlatform.QQ -> WebLoginMode.QQ_MOBILE_PASSWORD
    else -> WebLoginMode.BILI_MOBILE_WEB
  },
  prefillAccount: String = "",
  onCookieCaptured: (String) -> Unit,
  onQqOAuthCodeCaptured: ((code: String, isWeChat: Boolean) -> Unit)? = null,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val state = remember(mode) { java.util.UUID.randomUUID().toString() }
  val startUrl = when (mode) {
    WebLoginMode.QQ_MOBILE_PASSWORD -> QqMusicApi.QQ_MOBILE_PASSWORD_URL + "&state=$state"
    WebLoginMode.BILI_MOBILE_WEB -> BilibiliMusicApi.BILI_MOBILE_LOGIN_URL
  }
  val title = when (mode) {
    WebLoginMode.QQ_MOBILE_PASSWORD -> "QQ 音乐 · 账号密码登录"
    WebLoginMode.BILI_MOBILE_WEB -> "哔哩哔哩 · 手机端安全登录"
  }
  val cookieCheckUrls = when (platform) {
    MusicPlatform.QQ -> listOf("https://u.y.qq.com/", "https://y.qq.com/", "https://c.y.qq.com/")
    MusicPlatform.BILIBILI -> listOf("https://api.bilibili.com/", "https://www.bilibili.com/", "https://passport.bilibili.com/")
    else -> listOf("https://music.163.com/")
  }
  var webViewRef by remember { mutableStateOf<WebView?>(null) }
  var captured by remember { mutableStateOf(false) }
  var hint by remember(mode) {
    mutableStateOf(
      when (mode) {
        WebLoginMode.QQ_MOBILE_PASSWORD -> "输入 QQ 号与密码完成验证后自动返回 Cloudy"
        WebLoginMode.BILI_MOBILE_WEB -> "在页面内完成验证登录后将自动返回 Cloudy"
      },
    )
  }

  fun readMergedCookies(): String {
    val cm = CookieManager.getInstance()
    if (platform == MusicPlatform.QQ) {
      return cookieCheckUrls.firstNotNullOfOrNull {
        com.cloudy.player.data.qq.QqLoginProtocol.musicCookie(cm.getCookie(it).orEmpty())
      }.orEmpty()
    }
    val merged = linkedMapOf<String, String>()
    for (u in cookieCheckUrls) {
      val raw = cm.getCookie(u).orEmpty()
      for (part in raw.split(';')) {
        val trimmed = part.trim()
        val eq = trimmed.indexOf('=')
        if (eq <= 0) continue
        val k = trimmed.substring(0, eq).trim()
        val v = trimmed.substring(eq + 1).trim()
        if (v.isNotBlank()) merged[k] = v
      }
    }
    return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
  }

  fun hasTargetCookies(cookie: String): Boolean = when (platform) {
    MusicPlatform.QQ -> {
      val hasUin = cookie.contains("uin=") || cookie.contains("wxuin=") || cookie.contains("p_uin=")
      val hasKey = cookie.contains("qqmusic_key=") || cookie.contains("qm_keyst=")
      hasUin && hasKey
    }
    MusicPlatform.BILIBILI -> cookie.contains("SESSDATA=")
    else -> cookie.contains("MUSIC_U=")
  }

  val previous = remember(mode) { if (platform == MusicPlatform.QQ) readMergedCookies() else "" }
  fun tryCapture(manual: Boolean = false) {
    if (captured) return
    val cookie = readMergedCookies()
    if (hasTargetCookies(cookie) && cookie != previous) {
      captured = true
      onCookieCaptured(cookie)
    } else if (manual) {
      hint = "尚未检测到完整登录凭据，请先完成授权或点击页面内的确认按钮"
    }
  }

  fun handleUrlIntercept(rawUrl: String): Boolean {
    if (rawUrl.isBlank()) return false
    if (platform == MusicPlatform.QQ && !captured && onQqOAuthCodeCaptured != null) {
      QqMusicApi.extractOAuthCodeFromRedirect(rawUrl, state)?.let { (code, isWeChat) ->
        captured = true
        onQqOAuthCodeCaptured(code, isWeChat)
        return true
      }
    }
    val uri = runCatching { Uri.parse(rawUrl) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase().orEmpty()
    if (scheme == "http" || scheme == "https" || scheme == "about" || scheme == "javascript" || scheme == "data") {
      return false
    }
    if (platform == MusicPlatform.QQ) return true
    if (scheme == "intent") {
      val launched = runCatching {
        val intent = Intent.parseUri(rawUrl, Intent.URI_INTENT_SCHEME).apply {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
      }.isSuccess
      if (!launched) {
        Toast.makeText(context, "未检测到对应客户端，可直接在当前页输入账号密码登录", Toast.LENGTH_SHORT).show()
      }
      return true
    }
    if (scheme in APP_JUMP_SCHEMES) {
      val launched = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).apply {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
      }.isSuccess
      if (launched) {
        hint = "正在跳转客户端授权，完成后请返回 Cloudy"
      } else {
        Toast.makeText(context, "未安装对应客户端，请直接使用账号密码或验证码登录", Toast.LENGTH_SHORT).show()
      }
      return true
    }
    return false
  }

  LaunchedEffect(platform, mode) {
    while (!captured) {
      delay(1200L)
      tryCapture(manual = false)
    }
  }

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      modifier = Modifier
        .fillMaxWidth(0.95f)
        .fillMaxHeight(0.88f),
      shape = MaterialTheme.shapes.extraLarge,
      color = MaterialTheme.colorScheme.surface,
    ) {
      Column(Modifier.fillMaxSize()) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Column(Modifier.weight(1f)) {
            Text(
              text = title,
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
            Text(
              text = hint,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 2,
            )
          }
          IconButton(onClick = { webViewRef?.loadUrl(startUrl) }) {
            Icon(Icons.Rounded.Refresh, contentDescription = "刷新页面")
          }
          IconButton(onClick = onDismiss) {
            Icon(Icons.Rounded.Close, contentDescription = "关闭")
          }
        }

        AndroidView(
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
          factory = { ctx ->
            WebView(ctx).apply {
              val cm = CookieManager.getInstance()
              cm.setAcceptCookie(true)
              cm.setAcceptThirdPartyCookies(this, true)
              settings.javaScriptEnabled = true
              settings.domStorageEnabled = true
              settings.loadWithOverviewMode = true
              settings.useWideViewPort = true
              settings.setSupportZoom(true)
              settings.builtInZoomControls = true
              settings.displayZoomControls = false
              if (platform != MusicPlatform.QQ) settings.userAgentString = ANDROID_MOBILE_UA
              settings.allowFileAccess = false
              settings.allowContentAccess = false
              webChromeClient = WebChromeClient()
              webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                  if (request == null) return false
                  if (!request.isForMainFrame) return false
                  val target = request.url.toString()
                  return handleUrlIntercept(target)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                  super.onPageFinished(view, url)
                  if (url != null) {
                    if (handleUrlIntercept(url)) return
                    val page = Uri.parse(url)
                    val host = page.host.orEmpty().lowercase()
                    if (platform == MusicPlatform.QQ && view != null && page.scheme == "https" &&
                      (host == "ptlogin2.qq.com" || host.endsWith(".ptlogin2.qq.com"))) {
                      val escaped = prefillAccount.filter(Char::isDigit).take(15)
                      val js = when (mode) {
                        WebLoginMode.QQ_MOBILE_PASSWORD -> """
                          (function(){
                            var sw = document.getElementById('switcher_plogin');
                            if (sw) sw.click();
                            var u = document.getElementById('u');
                            if (u && '$escaped' && !u.value) {
                              u.value = '$escaped';
                              u.dispatchEvent(new Event('input', {bubbles:true}));
                            }
                            // Leave the password entirely inside the official form.
                            function decorate() {
                              var field = document.querySelector('input[type=password]');
                              if (!field || field.dataset.cloudyEye) return;
                              field.dataset.cloudyEye = '1';
                              var box = field.parentElement;
                              if (getComputedStyle(box).position === 'static') box.style.position = 'relative';
                              field.style.paddingRight = '78px';
                              field.style.boxSizing = 'border-box';
                              var eye = document.createElement('button');
                              eye.type = 'button';
                              eye.textContent = '显示';
                              eye.setAttribute('aria-label','显示密码');
                              eye.style.cssText = 'position:absolute;right:28px;top:50%;transform:translateY(-50%);width:44px;height:40px;z-index:5;background:transparent;border:0;color:#2876cc;font-size:14px';
                              eye.onclick = function(event) {
                                event.preventDefault();
                                event.stopPropagation();
                                var show = field.type === 'password';
                                field.type = show ? 'text' : 'password';
                                eye.textContent = show ? '隐藏' : '显示';
                                eye.setAttribute('aria-label',eye.textContent + '密码');
                              };
                              box.appendChild(eye);
                            }
                            decorate();
                            new MutationObserver(decorate).observe(document.body,{childList:true,subtree:true});
                          })();
                        """.trimIndent()
                        else -> ""
                      }
                      if (js.isNotBlank()) view.evaluateJavascript(js, null)
                    }
                  }
                  tryCapture(manual = false)
                }
              }
              loadUrl(startUrl)
              webViewRef = this
            }
          },
          onRelease = { view ->
            view.stopLoading()
            view.destroy()
            webViewRef = null
          },
        )

        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
          horizontalArrangement = Arrangement.End,
        ) {
          Button(onClick = { tryCapture(manual = true) }) {
            Text("我已完成登录，立即读取凭据")
          }
        }
      }
    }
  }
}

/**
 * Lightweight in-app Geetest v3 verification bridge for native Bilibili SMS & Password login
 * (matching `wood3n/biu/src/common/utils/geetest.ts`).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun BiliGeetestDialog(
  challenge: BiliGeetestChallenge,
  onVerified: (BiliGeetestResult) -> Unit,
  onError: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  var ready by remember { mutableStateOf(false) }
  var resolved by remember { mutableStateOf(false) }

  val html = remember(challenge) {
    val safeGt = challenge.gt.replace("\"", "").replace("'", "")
    val safeChallenge = challenge.challenge.replace("\"", "").replace("'", "")
    """
      <!doctype html>
      <html>
      <head>
        <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no"/>
        <style>
          body { margin:0; padding:16px; font-family:sans-serif; background:#fafafa; color:#222; text-align:center; }
          #tip { font-size:14px; color:#666; margin-top:16px; }
        </style>
        <script src="https://static.geetest.com/static/tools/gt.js"></script>
      </head>
      <body>
        <div id="tip">正在拉起 B 站极验安全验证…</div>
        <script>
          (function start() {
            if (typeof window.initGeetest !== 'function') {
              setTimeout(start, 200);
              return;
            }
            window.initGeetest({
              gt: "$safeGt",
              challenge: "$safeChallenge",
              offline: false,
              new_captcha: true,
              product: "bind",
              https: true
            }, function(captchaObj) {
              captchaObj.onReady(function() {
                document.getElementById('tip').innerText = '请完成下方安全验证';
                CloudyGeetest.onReady();
                captchaObj.verify();
              });
              captchaObj.onSuccess(function() {
                var res = captchaObj.getValidate();
                if (res) {
                  CloudyGeetest.onSuccess(
                    res.geetest_challenge || "$safeChallenge",
                    res.geetest_validate || "",
                    res.geetest_seccode || ""
                  );
                } else {
                  CloudyGeetest.onError("极验未返回有效票据");
                }
              });
              captchaObj.onError(function() {
                CloudyGeetest.onError("安全验证加载出错，请重试或改用网页登录");
              });
              if (captchaObj.onClose) {
                captchaObj.onClose(function() {
                  CloudyGeetest.onClose();
                });
              }
            });
          })();
        </script>
      </body>
      </html>
    """.trimIndent()
  }

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      modifier = Modifier
        .fillMaxWidth(0.92f)
        .height(430.dp),
      shape = MaterialTheme.shapes.extraLarge,
      color = MaterialTheme.colorScheme.surface,
    ) {
      Column(Modifier.fillMaxSize()) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "B 站安全验证",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
          )
          IconButton(onClick = onDismiss) {
            Icon(Icons.Rounded.Close, contentDescription = "关闭")
          }
        }
        if (!ready) LinearProgressIndicator(Modifier.fillMaxWidth())
        AndroidView(
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
          factory = { ctx ->
            WebView(ctx).apply {
              settings.javaScriptEnabled = true
              settings.domStorageEnabled = true
              settings.userAgentString = ANDROID_MOBILE_UA
              webChromeClient = WebChromeClient()
              webViewClient = WebViewClient()
              addJavascriptInterface(
                object {
                  @JavascriptInterface
                  fun onReady() {
                    post { ready = true }
                  }

                  @JavascriptInterface
                  fun onSuccess(ch: String, validate: String, seccode: String) {
                    post {
                      if (!resolved) {
                        resolved = true
                        onVerified(
                          BiliGeetestResult(
                            token = challenge.token,
                            challenge = ch.ifBlank { challenge.challenge },
                            validate = validate,
                            seccode = seccode,
                          ),
                        )
                      }
                    }
                  }

                  @JavascriptInterface
                  fun onError(msg: String) {
                    post {
                      if (!resolved) {
                        resolved = true
                        onError(msg)
                      }
                    }
                  }

                  @JavascriptInterface
                  fun onClose() {
                    post {
                      if (!resolved) {
                        resolved = true
                        onDismiss()
                      }
                    }
                  }
                },
                "CloudyGeetest",
              )
              loadDataWithBaseURL("https://passport.bilibili.com/", html, "text/html", "UTF-8", null)
            }
          },
          onRelease = { view ->
            view.stopLoading()
            view.destroy()
          },
        )
      }
    }
  }
}

/**
 * Official Tencent human-verification WebView for QQ Music SMS login.
 * Automatically intercepts Tencent's post-verification client jump (`qqmusic://`, `tme://`,
 * `jsbridge://`, `y.qq.com/m/download|openapp|apg`, `window.close`, captcha completion signals)
 * and notifies [onVerificationSignal] so the caller can automatically retry sending the SMS and
 * close back to the OTP input screen (adapted from Lilt's phone security WebView flow).
 */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
internal fun QqSmsVerificationDialog(
  address: String,
  hint: String = "",
  verifying: Boolean = false,
  confirmLabel: String = "返回填写验证码",
  onVerificationSignal: () -> Unit = {},
  onClose: (Boolean) -> Unit,
) {
  var error by remember(address) { mutableStateOf(false) }
  var loading by remember(address) { mutableStateOf(true) }
  var currentHost by remember(address) { mutableStateOf(QqLoginProtocol.securityDisplayHost(address)) }
  var userInteracted by remember(address) { mutableStateOf(false) }
  var lastSignalAt by remember(address) { mutableLongStateOf(0L) }
  var dialogActive by remember(address) { mutableStateOf(true) }
  var web by remember { mutableStateOf<WebView?>(null) }
  val latestSignal by rememberUpdatedState(onVerificationSignal)
  val latestClose by rememberUpdatedState(onClose)

  fun dispatchSignal(force: Boolean = false) {
    if (!dialogActive) return
    val now = android.os.SystemClock.uptimeMillis()
    if (!force && !userInteracted && loading) return
    if (now - lastSignalAt < 1200L) return
    lastSignalAt = now
    latestSignal()
  }

  fun ignoreLoadError(url: String, description: String): Boolean {
    if (QqLoginProtocol.isSecurityClientJump(url)) return true
    val lower = description.lowercase()
    return "cancel" in lower || "abort" in lower || "err_aborted" in lower ||
      ("err_unknown_url_scheme" in lower && QqLoginProtocol.isSecurityClientJump(url))
  }

  Dialog(
    onDismissRequest = { latestClose(false) },
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      Modifier.fillMaxWidth(.94f).fillMaxHeight(.80f),
      shape = MaterialTheme.shapes.extraLarge,
    ) {
      Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Text("QQ 音乐 · 安全验证", style = MaterialTheme.typography.titleMedium)
            Text(
              text = currentHost,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
            )
          }
          IconButton(onClick = {
            error = false
            loading = true
            userInteracted = false
            currentHost = QqLoginProtocol.securityDisplayHost(address)
            if (QqLoginProtocol.trustedVerification(address)) web?.loadUrl(address)
            else {
              error = true
              loading = false
            }
          }) {
            Icon(Icons.Rounded.Refresh, "重新加载验证")
          }
          IconButton(onClick = { latestClose(false) }) {
            Icon(Icons.Rounded.Close, "关闭验证")
          }
        }
        if (loading || verifying) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error) {
          Text(
            "验证页面加载失败，请刷新或改用扫码登录",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
          )
        }
        AndroidView(
          modifier = Modifier.fillMaxWidth().weight(1f),
          factory = { ctx ->
            WebView(ctx).apply {
              val monitorScript = QqLoginProtocol.securityMonitorScript()
              val cm = CookieManager.getInstance()
              cm.setAcceptCookie(true)
              cm.setAcceptThirdPartyCookies(this, true)
              settings.javaScriptEnabled = true
              settings.domStorageEnabled = true
              @Suppress("DEPRECATION")
              settings.databaseEnabled = true
              settings.javaScriptCanOpenWindowsAutomatically = true
              settings.setSupportMultipleWindows(true)
              settings.allowFileAccess = false
              settings.allowContentAccess = false
              setOnTouchListener { _, event ->
                val action = event.actionMasked
                if (action == android.view.MotionEvent.ACTION_DOWN || action == android.view.MotionEvent.ACTION_UP) {
                  userInteracted = true
                }
                false
              }
              addJavascriptInterface(
                object {
                  @JavascriptInterface
                  fun onClientJump(rawUrl: String?) {
                    post {
                      if (rawUrl.isNullOrBlank() || QqLoginProtocol.isSecurityClientJump(rawUrl) || rawUrl == "window.close") {
                        dispatchSignal(force = userInteracted || !loading)
                      }
                    }
                  }

                  @JavascriptInterface
                  fun onVerificationProgress(kind: String?) {
                    post {
                      if (!dialogActive || !userInteracted || error) return@post
                      // Wait briefly for Tencent's H5 page to submit the captcha ticket before probing.
                      postDelayed({ if (dialogActive && !error) dispatchSignal(force = true) }, 1200L)
                      if (kind == "captcha_ticket") {
                        postDelayed({ if (dialogActive && !error) dispatchSignal(force = true) }, 2800L)
                      }
                    }
                  }
                },
                "CloudyQqSecurity",
              )
              webChromeClient = object : WebChromeClient() {
                override fun onCloseWindow(window: WebView?) {
                  dispatchSignal(force = true)
                }

                override fun onCreateWindow(
                  view: WebView?,
                  isDialog: Boolean,
                  isUserGesture: Boolean,
                  resultMsg: android.os.Message?,
                ): Boolean {
                  val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                  val popup = WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    webViewClient = object : WebViewClient() {
                      override fun shouldOverrideUrlLoading(
                        popupView: WebView,
                        request: WebResourceRequest,
                      ): Boolean {
                        val target = request.url.toString()
                        if (QqLoginProtocol.isSecurityClientJump(target)) {
                          dispatchSignal(force = true)
                        } else if (QqLoginProtocol.trustedVerification(target)) {
                          view?.loadUrl(target)
                        }
                        popupView.destroy()
                        return true
                      }
                    }
                  }
                  transport.webView = popup
                  resultMsg.sendToTarget()
                  return true
                }
              }
              webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                  val target = request.url.toString()
                  if (QqLoginProtocol.isSecurityClientJump(target)) {
                    dispatchSignal(force = target == QqLoginProtocol.SECURITY_CALLBACK_URL || !loading || userInteracted)
                    return true
                  }
                  if (!request.isForMainFrame) {
                    return request.url.scheme?.lowercase() !in setOf("https", "http", "about", "blob", "data")
                  }
                  if (QqLoginProtocol.trustedVerification(target)) {
                    currentHost = QqLoginProtocol.securityDisplayHost(target)
                    error = false
                    return false
                  }
                  error = true
                  loading = false
                  return true
                }

                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                  if (!url.isNullOrBlank()) {
                    if (QqLoginProtocol.isSecurityClientJump(url)) {
                      view.stopLoading()
                      dispatchSignal(force = true)
                      return
                    }
                    if (QqLoginProtocol.trustedVerification(url)) {
                      currentHost = QqLoginProtocol.securityDisplayHost(url)
                    }
                  }
                  loading = true
                  view.evaluateJavascript(monitorScript, null)
                }

                override fun onPageFinished(view: WebView, url: String) {
                  loading = false
                  CookieManager.getInstance().flush()
                  view.evaluateJavascript(monitorScript, null)
                }

                override fun onReceivedError(
                  view: WebView,
                  request: WebResourceRequest,
                  reason: android.webkit.WebResourceError,
                ) {
                  val target = request.url.toString()
                  if (QqLoginProtocol.isSecurityClientJump(target)) {
                    dispatchSignal(force = true)
                    return
                  }
                  if (request.isForMainFrame && !ignoreLoadError(target, reason.description?.toString().orEmpty())) {
                    error = true
                    loading = false
                  }
                }

                override fun onReceivedHttpError(
                  view: WebView,
                  request: WebResourceRequest,
                  response: android.webkit.WebResourceResponse,
                ) {
                  val target = request.url.toString()
                  if (request.isForMainFrame && response.statusCode >= 400 && !QqLoginProtocol.isSecurityClientJump(target)) {
                    error = true
                    loading = false
                  }
                }
              }
              web = this
              tag = address
              if (QqLoginProtocol.trustedVerification(address)) loadUrl(address)
              else {
                error = true
                loading = false
              }
            }
          },
          update = { view ->
            if (QqLoginProtocol.trustedVerification(address) && view.tag != address) {
              view.tag = address
              error = false
              loading = true
              userInteracted = false
              currentHost = QqLoginProtocol.securityDisplayHost(address)
              view.loadUrl(address)
            }
          },
          onRelease = {
            dialogActive = false
            it.removeJavascriptInterface("CloudyQqSecurity")
            it.stopLoading()
            it.destroy()
            web = null
          },
        )
        if (hint.isNotBlank()) {
          Text(
            text = hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
          )
        } else {
          Text(
            text = "完成验证后将自动发送验证码并返回，如未自动跳转请点击下方按钮",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Button(
          onClick = { latestClose(true) },
          enabled = !verifying,
          modifier = Modifier.fillMaxWidth(),
        ) {
          if (verifying) {
            CircularProgressIndicator(
              strokeWidth = 2.dp,
              modifier = Modifier.size(16.dp),
              color = MaterialTheme.colorScheme.onPrimary,
            )
            Spacer(Modifier.width(8.dp))
            Text("正在处理验证…")
          } else {
            Text(confirmLabel)
          }
        }
      }
    }
  }
}
