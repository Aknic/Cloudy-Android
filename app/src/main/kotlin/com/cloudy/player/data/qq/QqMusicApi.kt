package com.cloudy.player.data.qq

import android.graphics.BitmapFactory
import com.cloudy.player.data.multi.MultiAccountStore
import com.cloudy.player.data.multi.PlatformAccount
import com.cloudy.player.data.netease.Album
import com.cloudy.player.data.netease.Artist
import com.cloudy.player.data.netease.AudioQuality
import com.cloudy.player.data.netease.CatalogProfile
import com.cloudy.player.data.netease.LyricTexts
import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.data.netease.Playlist
import com.cloudy.player.data.netease.PlaylistCreator
import com.cloudy.player.data.netease.QrLoginState
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.ensureActive
import com.cloudy.player.data.netease.searchEntry
import com.cloudy.player.data.netease.SearchEntry
import com.cloudy.player.data.netease.SearchKind
import com.cloudy.player.data.netease.SearchPage
import com.cloudy.player.data.netease.SongStream
import com.cloudy.player.data.netease.Track
import com.cloudy.player.data.netease.syntheticSourceId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.random.Random

data class QqQrSession(
  val qrsig: String,
  val pngBytes: ByteArray,
  val qrUrl: String = "",
)

data class WeChatQrSession(
  val uuid: String,
  val confirmUrl: String,
)

data class PlatformQrPollResult(
  val state: QrLoginState,
  val message: String = "",
  val account: PlatformAccount? = null,
  val wxLastCode: String = "",
)

/**
 * Native Kotlin port of `cloudy-upstream-plugin-qq` v1.2.0 and `Cloudy-Multi/internal/source/qq`.
 * Supports QQ QR login, WeChat QR login, WebView / manual Cookie login, dual-mode search,
 * SmartBox suggestions, vkey stream resolution, Base64 lyrics + translation, personal playlists,
 * playlist/album/artist details, and account diagnostics.
 */
class QqMusicApi(private val accountStore: MultiAccountStore, context: android.content.Context) {
  private val loginDevice = QqLoginDevice(context.applicationContext)
  private val deviceBootstrapMutex = kotlinx.coroutines.sync.Mutex()
  @Volatile private var cachedRegisteredDevice: QqRegisteredDevice? = null
  private val signedTransport = OkHttpClient.Builder().followRedirects(false)
    .retryOnConnectionFailure(false).callTimeout(25, TimeUnit.SECONDS).build()

  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
  }

  private val client = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(25, TimeUnit.SECONDS)
    .writeTimeout(15, TimeUnit.SECONDS)
    .build()

  private val noRedirectClient = client.newBuilder()
    .followRedirects(false)
    .followSslRedirects(false)
    .build()

  private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
  private val formMediaType = "application/x-www-form-urlencoded; charset=utf-8".toMediaType()
  private val secureRandom = SecureRandom()

  // ---------------- Cookie & Helpers ----------------

  private fun currentCookie(): String = accountStore.qqAccount.value?.cookie.orEmpty()

  private fun cleanNumericQQ(uin: String): String = Companion.cleanNumericQQ(uin)

  private fun defaultQQAvatar(uin: String): String {
    val clean = cleanNumericQQ(uin)
    return if (Regex("^\\d{5,11}$").matches(clean)) "https://q1.qlogo.cn/g?b=qq&nk=$clean&s=100" else ""
  }

  private fun normalizeAvatar(raw: String): String {
    val s = raw.trim()
    return when {
      s.isEmpty() -> ""
      s.startsWith("//") -> "https:$s"
      s.startsWith("http://") -> "https://${s.removePrefix("http://")}"
      else -> s
    }
  }

  private fun hash33Seed(str: String, seed: Int): Int = Companion.hash33Seed(str, seed)

  private fun hash33(str: String): Int = hash33Seed(str, 5381)

  private fun encodeQuery(params: Map<String, String>): String =
    params.entries.joinToString("&") { (k, v) ->
      "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
    }

  private fun parseSetCookiesMap(response: Response, targetDomain: String): Map<String, String> {
    val want = targetDomain.lowercase().trimStart('.')
    val values = linkedMapOf<String, String>()
    val explicit = hashSetOf<String>()
    for (line in response.headers("Set-Cookie")) {
      val parts = line.split(';')
      val kv = parts.firstOrNull()?.trim().orEmpty()
      val eq = kv.indexOf('=')
      if (eq <= 0) continue
      val name = kv.substring(0, eq).trim()
      val value = kv.substring(eq + 1).trim()
      var domain = ""
      var expired = false
      for (i in 1 until parts.size) {
        val attr = parts[i].trim()
        val lower = attr.lowercase()
        when {
          lower.startsWith("domain=") -> domain = attr.substring(7).trim().lowercase().trimStart('.')
          lower.startsWith("max-age=") -> {
            val age = attr.substring(8).trim().toLongOrNull()
            if (age != null && age <= 0L) expired = true
          }
        }
      }
      if (want.isNotEmpty() && domain.isNotEmpty() && domain != want && !want.endsWith(".$domain")) {
        continue
      }
      if (domain.isNotEmpty() && domain == want) {
        explicit.add(name)
        if (expired || value.isEmpty()) values.remove(name) else values[name] = value
      } else if (name !in explicit && !expired && value.isNotEmpty()) {
        values[name] = value
      }
    }
    return values
  }

  private fun coverUrl(albumMid: String): String =
    if (albumMid.isBlank()) "" else "https://y.gtimg.cn/music/photo_new/T002R300x300M000$albumMid.jpg"

  private fun artistCoverUrl(singerMid: String): String =
    if (singerMid.isBlank()) "" else "https://y.gtimg.cn/music/photo_new/T001R500x500M000$singerMid.jpg"

  private fun buildRequestHeaders(cookie: String = currentCookie(), extra: Map<String, String> = emptyMap()): Map<String, String> =
    buildMap {
      put("Referer", "https://y.qq.com/")
      put("Origin", "https://y.qq.com")
      put("User-Agent", UA)
      if (cookie.isNotBlank()) put("Cookie", cookie)
      putAll(extra)
    }

  private suspend fun postMusicu(
    payload: Map<String, JsonElement>,
    url: String = MUSICU_URL,
    cookie: String = currentCookie(),
    extraComm: Map<String, JsonElement> = emptyMap(),
    signedRequest: Boolean = false,
  ): JsonObject = withContext(Dispatchers.IO) {
    val rawUin = MultiAccountStore.parseCookieField(cookie, "uin")
      .ifBlank { MultiAccountStore.parseCookieField(cookie, "wxuin") }
      .ifBlank { MultiAccountStore.parseCookieField(cookie, "p_uin") }
    val uin = cleanNumericQQ(rawUin).ifBlank { "0" }
    val authst = MultiAccountStore.parseCookieField(cookie, "qqmusic_key")
      .ifBlank { MultiAccountStore.parseCookieField(cookie, "qm_keyst") }

    val commObj = buildJsonObject {
      put("ct", "19")
      put("cv", "1859")
      put("uin", uin)
      put("format", "json")
      put("inCharset", "utf-8")
      put("outCharset", "utf-8")
      if (authst.isNotBlank()) put("authst", authst)
      extraComm.forEach { (k, v) -> put(k, v) }
    }
    val bodyObj = buildJsonObject {
      put("comm", commObj)
      payload.forEach { (k, v) -> put(k, v) }
    }
    val plain = bodyObj.toString().encodeToByteArray()
    val reqBuilder = Request.Builder()
      .url(if (signedRequest) QqPlaylistRequest.url(plain) else url)
      .post((if (signedRequest) QqPlaylistRequest.encode(plain) else plain).toRequestBody(jsonMediaType))
    buildRequestHeaders(cookie).forEach { (k, v) -> reqBuilder.header(k, v) }
    val transport = if (signedRequest) signedTransport else client
    transport.newCall(reqBuilder.build()).execute().use { res ->
      if (!res.isSuccessful) error("QQ 音乐接口 HTTP ${res.code}")
      val text = if (signedRequest) QqPlaylistRequest.decode(checkNotNull(res.body).bytes()) else res.body?.string().orEmpty()
      json.parseToJsonElement(text).jsonObject
    }
  }

  // ---------------- Account & Profile Diagnostics ----------------

  suspend fun fetchProfileForCookie(cookie: String, requireSession: Boolean = false): Pair<String, String> = withContext(Dispatchers.IO) {
    val rawUin = MultiAccountStore.parseCookieField(cookie, "uin")
      .ifBlank { MultiAccountStore.parseCookieField(cookie, "p_uin") }
      .ifBlank { MultiAccountStore.parseCookieField(cookie, "wxuin") }
    val key = MultiAccountStore.parseCookieField(cookie, "qqmusic_key")
      .ifBlank { MultiAccountStore.parseCookieField(cookie, "qm_keyst") }
    val clean = cleanNumericQQ(rawUin)
    if (clean.isBlank()) return@withContext "" to ""
    var nick = ""
    var avatar = ""
    var verified = false
    if (key.length >= 8) {
      val gtk = hash33(key)
      val tmeLoginType = MultiAccountStore.parseCookieField(cookie, "tmeLoginType").toIntOrNull()?.takeIf { it > 0 } ?: 2
      // Tier 1: GetLoginUserInfo
      runCatching {
        val data = postMusicu(
          payload = mapOf(
            "req_0" to buildJsonObject {
              put("module", "music.UserInfo.userInfoServer")
              put("method", "GetLoginUserInfo")
              put("param", buildJsonObject {})
            },
          ),
          cookie = cookie,
          extraComm = mapOf(
            "uin" to JsonPrimitive(clean),
            "qq" to JsonPrimitive(clean),
            "authst" to JsonPrimitive(key),
            "tmeLoginType" to JsonPrimitive(tmeLoginType),
            "ct" to JsonPrimitive(24),
            "cv" to JsonPrimitive(4747474),
            "g_tk" to JsonPrimitive(gtk),
          ),
        )
        val req0 = data["req_0"]?.jsonObject
        if (data["code"]?.jsonPrimitive?.intOrNull == 0 && req0?.get("code")?.jsonPrimitive?.intOrNull == 0) {
          val d = req0["data"]?.jsonObject
          val info = d?.get("info")?.jsonObject
          verified = d != null && d.isNotEmpty() && d.str("code") in setOf("", "0")
          val creator = d?.get("creator")?.jsonObject
          val foundNick = listOf(
            info?.str("nick"),
            d?.str("nick"),
            d?.str("nickname"),
            creator?.str("nick"),
          ).firstOrNull { !it.isNullOrBlank() && it != clean }.orEmpty()
          if (foundNick.isNotBlank()) nick = foundNick
          val foundAvatar = listOf(
            info?.str("logo"),
            info?.str("headurl"),
            info?.str("headpic"),
            d?.str("logo"),
            d?.str("headurl"),
            d?.str("headpic"),
            creator?.str("headpic"),
            creator?.str("headurl"),
          ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
          if (foundAvatar.isNotBlank()) avatar = normalizeAvatar(foundAvatar)
        }
      }
      // Tier 2: Legacy profile homepage CGI
      if (nick.isBlank() || avatar.isBlank()) {
        runCatching {
          val qs = encodeQuery(
            mapOf(
              "format" to "json",
              "inCharset" to "utf8",
              "outCharset" to "utf-8",
              "cid" to "205360838",
              "reqfrom" to "1",
              "reqtype" to "0",
              "g_tk" to gtk.toString(),
              "userid" to clean,
            ),
          )
          val req = Request.Builder()
            .url("$PROFILE_URL?$qs")
            .header("User-Agent", UA)
            .header("Referer", "https://y.qq.com/")
            .header("Cookie", cookie)
            .build()
          client.newCall(req).execute().use { res ->
            if (res.isSuccessful) {
              val obj = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
              if (obj["code"]?.jsonPrimitive?.intOrNull == 0) {
                val creator = obj["data"]?.jsonObject?.get("creator")?.jsonObject
                if (nick.isBlank()) {
                  val n = creator?.str("nick").orEmpty()
                  if (n.isNotBlank() && n != clean) nick = n
                }
                if (avatar.isBlank()) {
                  avatar = normalizeAvatar(creator?.str("headpic").orEmpty().ifBlank { creator?.str("headurl").orEmpty() })
                }
              }
            }
          }
        }
      }
    }
    if (requireSession && !verified) error("QQ 音乐会话未通过验证，请重新授权")
    if (avatar.isBlank()) avatar = defaultQQAvatar(clean)
    nick to avatar
  }

  suspend fun verifyCookieAndSave(rawCookie: String, channel: String = "Cookie 导入"): PlatformAccount {
    val cookie = QqLoginProtocol.musicCookie(rawCookie) ?: error("未收到有效的 QQ 音乐登录凭据")
    val rawUin = MultiAccountStore.parseCookieField(cookie, "uin")
      .ifBlank { MultiAccountStore.parseCookieField(cookie, "p_uin") }
      .ifBlank { MultiAccountStore.parseCookieField(cookie, "wxuin") }
    val key = MultiAccountStore.parseCookieField(cookie, "qqmusic_key")
      .ifBlank { MultiAccountStore.parseCookieField(cookie, "qm_keyst") }
    val cleanUin = cleanNumericQQ(rawUin)
    if (cleanUin.isBlank() || key.isBlank()) {
      error("QQ 音乐 Cookie 不完整：请确保包含 uin 与 qqmusic_key（或 qm_keyst）")
    }
    val (nick, avatar) = fetchProfileForCookie(cookie, requireSession = true)
    val account = PlatformAccount(
      platform = MusicPlatform.QQ,
      accountId = cleanUin,
      nickname = nick.ifBlank { "QQ $cleanUin" },
      avatarUrl = avatar,
      cookie = cookie,
      loginChannel = channel,
    )
    kotlinx.coroutines.currentCoroutineContext().ensureActive()
    accountStore.setQqAccount(account)
    return account
  }

  suspend fun diagnoseStatus(): String {
    val saved = accountStore.qqAccount.value ?: return "当前未登录 QQ 音乐"
    val cookie = saved.cookie
    val uin = cleanNumericQQ(
      MultiAccountStore.parseCookieField(cookie, "uin")
        .ifBlank { MultiAccountStore.parseCookieField(cookie, "wxuin") },
    )
    val key = MultiAccountStore.parseCookieField(cookie, "qqmusic_key")
      .ifBlank { MultiAccountStore.parseCookieField(cookie, "qm_keyst") }
    if (uin.isBlank() || key.isBlank()) return "Cookie 缺少 uin 或 qqmusic_key，请重新登录"
    val (nick, avatar) = fetchProfileForCookie(cookie, requireSession = true)
    val updated = saved.copy(
      accountId = uin,
      nickname = nick.ifBlank { saved.nickname.ifBlank { "QQ $uin" } },
      avatarUrl = avatar.ifBlank { saved.avatarUrl },
    )
    accountStore.setQqAccount(updated)
    return "QQ 音乐已登录：${updated.nickname}（ID: ${updated.accountId}）" +
      if (updated.loginChannel.isNotBlank()) " · ${updated.loginChannel}" else ""
  }

  // ---------------- QQ QR Login (ptlogin2 -> OAuth2 -> QQLogin) ----------------

  suspend fun createQqQr(): QqQrSession = withContext(Dispatchers.IO) {
    val qs = encodeQuery(
      mapOf(
        "appid" to "716027609",
        "e" to "2",
        "l" to "M",
        "s" to "3",
        "d" to "72",
        "v" to "4",
        "t" to Random.nextDouble().toString(),
        "daid" to "383",
        "pt_3rd_aid" to QQ_APPID,
        "u1" to QQ_LOGIN_JUMP_URL,
      ),
    )
    val req = Request.Builder()
      .url("$QQ_PTLOGIN_HOST/ssl/ptqrshow?$qs")
      .header("Referer", "$QQ_PTLOGIN_HOST/")
      .header("User-Agent", UA)
      .build()
    client.newCall(req).execute().use { res ->
      if (!res.isSuccessful) error("获取 QQ 二维码失败: HTTP ${res.code}")
      val qrsig = parseSetCookiesMap(res, "xui.ptlogin2.qq.com")["qrsig"].orEmpty()
      if (qrsig.isBlank()) error("QQ 登录响应缺少 qrsig")
      val bytes = res.body?.bytes() ?: error("QQ 二维码图片为空")
      if (bytes.size < 8 || bytes[0] != 0x89.toByte() || bytes[1] != 0x50.toByte()) {
        error("QQ 二维码图片格式无效")
      }
      val decodedUrl = decodeQrUrlFromPngBytes(bytes)
      QqQrSession(qrsig = qrsig, pngBytes = bytes, qrUrl = decodedUrl)
    }
  }

  private fun decodeQrUrlFromPngBytes(pngBytes: ByteArray): String = runCatching {
    val bmp = BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size) ?: return@runCatching ""
    try {
      val w = bmp.width
      val h = bmp.height
      if (w <= 0 || h <= 0) return@runCatching ""
      val pixels = IntArray(w * h)
      bmp.getPixels(pixels, 0, w, 0, 0, w, h)
      decodeQrFromPixels(pixels, w, h)
    } finally {
      bmp.recycle()
    }
  }.getOrDefault("")

  suspend fun pollQqQr(qrsig: String): PlatformQrPollResult = withContext(Dispatchers.IO) {
    val ptqrtoken = hash33Seed(qrsig, 0).toString()
    val qs = encodeQuery(
      mapOf(
        "u1" to QQ_LOGIN_JUMP_URL,
        "from_ui" to "1",
        "aid" to "716027609",
        "daid" to "383",
        "pt_3rd_aid" to QQ_APPID,
        "ptqrtoken" to ptqrtoken,
        "ptredirect" to "0", "ptlang" to "2052", "action" to "0-0-${System.currentTimeMillis()}",
      ),
    )
    val req = Request.Builder()
      .url("$QQ_PTLOGIN_HOST/ssl/ptqrlogin?$qs")
      .header("Referer", "$QQ_PTLOGIN_HOST/")
      .header("User-Agent", UA)
      .header("Cookie", "qrsig=$qrsig")
      .build()
    val pollText = client.newCall(req).execute().use { res ->
      if (!res.isSuccessful) return@withContext PlatformQrPollResult(QrLoginState.ERROR, "QQ 扫码请求失败（HTTP ${res.code}），请刷新")
      res.body?.string().orEmpty()
    }
    val match = Regex("^\\s*ptuiCB\\(\\s*'(\\d+)'\\s*,\\s*'[^']*'\\s*,\\s*'([^']*)'").find(pollText)
      ?: return@withContext PlatformQrPollResult(QrLoginState.ERROR, "QQ 扫码响应异常，请刷新")
    when (match.groupValues[1]) {
      "66" -> PlatformQrPollResult(QrLoginState.WAITING, "请使用手机 QQ 扫码登录")
      "67" -> PlatformQrPollResult(QrLoginState.SCANNED, "已扫码，请在手机 QQ 点击确认")
      "65" -> PlatformQrPollResult(QrLoginState.EXPIRED, "QQ 二维码已过期，请点击刷新")
      "0" -> {
        val oauthCode = qqAuthorize(match.groupValues[2])
        val account = loginWithQqOAuthCode(oauthCode, "QQ 扫码")
        PlatformQrPollResult(QrLoginState.CONFIRMED, "已登录 ${account.nickname}", account = account)
      }
      "68" -> PlatformQrPollResult(QrLoginState.ERROR, "已取消 QQ 扫码，请刷新")
      else -> PlatformQrPollResult(QrLoginState.ERROR, "QQ 扫码失败（${match.groupValues[1]}），请刷新")
    }
  }

  private fun qqAuthorize(sigUrl: String): String {
    if (!sigUrl.startsWith("https://$QQ_CHECK_SIG_HOST/check_sig")) {
      error("QQ 登录跳转地址无效 (check_sig)")
    }
    val r1 = noRedirectClient.newCall(
      Request.Builder().url(sigUrl).header("User-Agent", UA).build(),
    ).execute()
    val jumpUrl: String
    val gCookies: Map<String, String>
    r1.use { res ->
      if (res.code != 302) error("QQ check_sig HTTP ${res.code}")
      jumpUrl = res.header("Location").orEmpty()
      if (!jumpUrl.startsWith(QQ_LOGIN_JUMP_URL)) error("QQ 登录跳转地址无效 (login_jump)")
      gCookies = parseSetCookiesMap(res, "graph.qq.com")
    }
    val pUin = gCookies["p_uin"].orEmpty()
    val pSkey = gCookies["p_skey"].orEmpty()
    val ptOAuthToken = gCookies["pt_oauth_token"].orEmpty()
    if (pUin.isBlank() || pSkey.isBlank() || ptOAuthToken.isBlank()) {
      error("QQ 授权缺少必要凭据")
    }
    val cookie = "p_uin=$pUin; p_skey=$pSkey; pt_oauth_token=$ptOAuthToken"
    noRedirectClient.newCall(
      Request.Builder().url(jumpUrl).header("User-Agent", UA).header("Cookie", cookie).build(),
    ).execute().use { res ->
      if (res.code != 200) error("QQ login_jump HTTP ${res.code}")
    }
    val stateBytes = ByteArray(16).also { secureRandom.nextBytes(it) }
    val state = stateBytes.joinToString("") { "%02x".format(it) }
    val form = encodeQuery(
      mapOf(
        "response_type" to "code",
        "client_id" to QQ_APPID,
        "redirect_uri" to "$QQ_REDIRECT_URL?login_type=1&surl=https://y.qq.com/",
        "scope" to "get_user_info,get_app_friends",
        "state" to state,
        "switch" to "",
        "from_ptlogin" to "1",
        "src" to "1",
        "update_auth" to "1",
        "openapi" to "1010_1030",
        "g_tk" to hash33Seed(pSkey, 5381).toString(),
        "auth_time" to System.currentTimeMillis().toString(),
        "ui" to UUID.randomUUID().toString(),
      ),
    )
    noRedirectClient.newCall(
      Request.Builder()
        .url(QQ_AUTHORIZE_URL)
        .header("User-Agent", UA)
        .header("Cookie", cookie)
        .post(form.toRequestBody(formMediaType))
        .build(),
    ).execute().use { res ->
      if (res.code != 302) error("QQ authorize HTTP ${res.code}")
      val redir = res.header("Location").orEmpty()
      if (!redir.startsWith(QQ_REDIRECT_URL)) error("QQ 登录跳转地址无效 (authorize)")
      return extractOAuthCodeFromRedirect(redir, state)?.takeUnless { it.second }?.first
        ?: error("QQ 授权码校验失败")
    }
  }

  // ---------------- WeChat QR Login for QQ Music ----------------

  suspend fun createWeChatQr(): WeChatQrSession = withContext(Dispatchers.IO) {
    val qs = encodeQuery(
      mapOf(
        "appid" to WX_APPID,
        "redirect_uri" to WX_REDIRECT_URI,
        "response_type" to "code",
        "scope" to "snsapi_login",
        "state" to "STATE",
        "href" to "https://y.qq.com/mediastyle/music_v17/src/css/popup_wechat.css",
      ),
    )
    val req = Request.Builder()
      .url("$WX_CONNECT_URL?$qs#wechat_redirect")
      .header("User-Agent", UA)
      .build()
    val html = client.newCall(req).execute().use { res ->
      if (!res.isSuccessful) error("获取微信登录二维码失败: HTTP ${res.code}")
      res.body?.string().orEmpty()
    }
    val uuid = Regex("uuid=([a-zA-Z0-9_-]+)\"").find(html)?.groupValues?.get(1)?.trim().orEmpty()
    if (uuid.isBlank()) error("未能解析微信登录二维码 uuid")
    WeChatQrSession(uuid = uuid, confirmUrl = "https://open.weixin.qq.com/connect/confirm?uuid=$uuid")
  }

  suspend fun pollWeChatQr(uuid: String, last: String = ""): PlatformQrPollResult = withContext(Dispatchers.IO) {
    val params = linkedMapOf("uuid" to uuid, "_" to System.currentTimeMillis().toString())
    if (last.isNotBlank()) params["last"] = last
    val req = Request.Builder()
      .url("$WX_POLL_URL?${encodeQuery(params)}")
      .header("Referer", "https://open.weixin.qq.com/")
      .header("User-Agent", UA)
      .build()
    val text = client.newCall(req).execute().use { res ->
      if (!res.isSuccessful) return@withContext PlatformQrPollResult(QrLoginState.WAITING, "等待微信扫码...", wxLastCode = last)
      res.body?.string().orEmpty()
    }
    val m = Regex("window\\.wx_errcode=(\\d+);\\s*window\\.wx_code='([^']*)'").find(text)
      ?: return@withContext PlatformQrPollResult(QrLoginState.WAITING, "等待微信扫码...", wxLastCode = last)
    val errcode = m.groupValues[1]
    val wxCode = m.groupValues[2]
    when (errcode) {
      "408" -> PlatformQrPollResult(QrLoginState.WAITING, "请使用微信扫码登录 QQ 音乐", wxLastCode = last)
      "404" -> PlatformQrPollResult(QrLoginState.SCANNED, "已扫码，请在微信点击确认登录", wxLastCode = "404")
      "402" -> PlatformQrPollResult(QrLoginState.EXPIRED, "微信二维码已过期，请点击刷新")
      "403" -> PlatformQrPollResult(QrLoginState.ERROR, "已在手机端取消微信登录")
      "405" -> {
        if (wxCode.isBlank()) error("微信扫码成功但未返回授权码")
        val account = loginWithWeChatCode(wxCode, "微信扫码")
        PlatformQrPollResult(QrLoginState.CONFIRMED, "已登录 ${account.nickname}", account = account)
      }
      else -> PlatformQrPollResult(QrLoginState.WAITING, "等待扫码...", wxLastCode = last)
    }
  }

  /**
   * Registers & caches a synthetic Android QQ Music device (GetQimei + GetSession),
   * matching Lilt's `bootstrapWechatDevice` / `bootstrapDevice`, so SendPhoneAuthCode
   * and phone Login share a valid `QIMEI`, `QIMEI36`, `OpenUDID`, `uid`, and `sid`.
   */
  internal suspend fun ensureRegisteredDevice(forceRefresh: Boolean = false): QqRegisteredDevice =
    deviceBootstrapMutex.withLock {
      val nowMs = System.currentTimeMillis()
      val existing = cachedRegisteredDevice ?: loginDevice.loadRegisteredDevice()?.also {
        cachedRegisteredDevice = it
      }
      if (!forceRefresh && existing != null && existing.isSessionFresh(nowMs)) {
        return@withLock existing
      }
      var device = if (!forceRefresh && existing != null && existing.hasQimei) {
        existing
      } else {
        bootstrapQimei(existing ?: QqRegisteredDevice.create(secureRandom), nowMs)
      }
      device = bootstrapDeviceSession(device)
      cachedRegisteredDevice = device
      loginDevice.saveRegisteredDevice(device)
      device
    }

  private suspend fun bootstrapQimei(initial: QqRegisteredDevice, startMs: Long): QqRegisteredDevice =
    withContext(Dispatchers.IO) {
      var device = initial
      var nowMs = startMs
      for (attempt in 0..1) {
        val envelope = QqQimeiEnvelope.build(device, nowMs, secureRandom)
        val reqBuilder = Request.Builder()
          .url(QqQimeiEnvelope.ENDPOINT)
          .post(envelope.body.toRequestBody(jsonMediaType))
        envelope.headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        val (bytes, serverDateMs) = try {
          signedTransport.newCall(reqBuilder.build()).execute().use { res ->
            if (!res.isSuccessful) error("登录设备初始化失败（HTTP ${res.code}），请稍后重试")
            val bodyBytes = res.body?.bytes() ?: ByteArray(0)
            val dateMs = res.headers.getDate("Date")?.time
            bodyBytes to dateMs
          }
        } catch (e: kotlinx.coroutines.CancellationException) {
          throw e
        } catch (e: IllegalStateException) {
          throw e
        } catch (_: Exception) {
          error("登录设备初始化失败，请检查网络后重试")
        }
        val (q16, q36) = QqQimeiEnvelope.parse(bytes)
        if (q16.isNotBlank() && q36.isNotBlank()) {
          return@withContext device.copy(qimei = q16, qimei36 = q36)
        }
        // Retry once on Tencent's server clock if the device clock is skewed by > 60s.
        if (attempt == 0 && serverDateMs != null && kotlin.math.abs(serverDateMs - nowMs) > 60_000L) {
          nowMs = serverDateMs
          continue
        }
        error("登录设备初始化失败，请稍后重试")
      }
      error("登录设备初始化失败，请稍后重试")
    }

  private suspend fun bootstrapDeviceSession(device: QqRegisteredDevice): QqRegisteredDevice {
    val reqObj = buildJsonObject {
      put("module", "music.getSession.session")
      put("method", "GetSession")
      put("param", buildJsonObject {
        put("uid", "")
        put("vkey", 0)
        put("caller", 0)
      })
    }
    val out = postMobileAuthMusicu(reqObj, device.comm())
    val data = QqLoginProtocol.unpack(out)
    val sessionObj = data["session"] as? JsonObject ?: error("登录设备初始化失败，请稍后重试")
    val uid = sessionObj.str("uid")
    val sid = sessionObj.str("sid")
    if (uid.isBlank() || sid.isBlank()) error("登录设备初始化失败，请稍后重试")
    return device.copy(uid = uid, sid = sid, sessionAtMs = System.currentTimeMillis())
  }

  /**
   * Direct Android-client `musicu.fcg` RPC used by Lilt's `SendPhoneAuthCode`, `Login`, and
   * `GetSession` (plain JSON, `QQMusic 14090008(android 10)` UA, exact `comm`, no cookies).
   */
  private suspend fun postMobileAuthMusicu(reqObj: JsonObject, commObj: JsonObject): JsonObject =
    withContext(Dispatchers.IO) {
      val body = buildJsonObject {
        put("comm", commObj)
        put("req_0", reqObj)
      }.toString().toRequestBody(jsonMediaType)
      val req = Request.Builder()
        .url(MUSICU_URL)
        .post(body)
        .header("Content-Type", "application/json; charset=utf-8")
        .header("User-Agent", QqLoginProtocol.MOBILE_USER_AGENT)
        .header("Referer", "https://y.qq.com/")
        .build()
      try {
        signedTransport.newCall(req).execute().use { res ->
          if (!res.isSuccessful) error("QQ 音乐登录服务返回 HTTP ${res.code}，请稍后重试")
          val text = res.body?.string().orEmpty()
          json.parseToJsonElement(text).jsonObject
        }
      } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
      } catch (e: IllegalStateException) {
        throw e
      } catch (_: Exception) {
        error("网络连接失败，请检查网络后重试")
      }
    }

  suspend fun requestQqSms(phone: String): String? {
    val request = QqLoginProtocol.phoneRequest(phone)
    val device = ensureRegisteredDevice()
    val comm = device.comm(mapOf("tmeLoginMethod" to JsonPrimitive(3)))
    val response = postMobileAuthMusicu(request, comm)
    return QqLoginProtocol.smsChallenge(response)
  }

  suspend fun loginWithQqSms(phone: String, otp: String): PlatformAccount {
    val request = QqLoginProtocol.phoneRequest(phone, otp)
    val device = ensureRegisteredDevice()
    val comm = device.comm(
      mapOf(
        "tmeLoginMethod" to JsonPrimitive(3),
        "tmeLoginType" to JsonPrimitive(0),
      ),
    )
    val out = postMobileAuthMusicu(request, comm)
    return completeQqAccountFromLoginResponse("QQ 短信验证码", out, defaultLoginType = 2)
  }

  suspend fun loginWithQqOAuthCode(oauthCode: String, channelLabel: String = "手机 QQ 授权"): PlatformAccount {
    val cleanCode = oauthCode.trim()
    require(cleanCode.isNotBlank()) { "QQ 授权码为空" }
    return finishQqExchange(
      channelLabel = channelLabel,
      reqObj = buildJsonObject {
        put("module", "QQConnectLogin.LoginServer")
        put("method", "QQLogin")
        put("param", buildJsonObject { put("code", cleanCode) })
      },
      defaultLoginType = 2,
    )
  }

  suspend fun loginWithWeChatCode(wxCode: String, channelLabel: String = "微信授权"): PlatformAccount {
    val cleanCode = wxCode.trim()
    require(cleanCode.isNotBlank()) { "微信授权码为空" }
    return finishQqExchange(
      channelLabel = channelLabel,
      reqObj = buildJsonObject {
        put("module", "music.login.LoginServer")
        put("method", "Login")
        put(
          "param",
          buildJsonObject {
            put("code", cleanCode)
            put("strAppid", WX_APPID)
          },
        )
      },
      defaultLoginType = 1,
    )
  }

  private suspend fun finishQqExchange(
    channelLabel: String,
    reqObj: JsonObject,
    defaultLoginType: Int,
  ): PlatformAccount {
    // An OAuth code is single-use. Do not replay it or attach the previous account.
    val out = try {
      postMusicu(mapOf("req_0" to reqObj), cookie = "", signedRequest = true,
        extraComm = loginDevice.comm(defaultLoginType))
    } catch (e: kotlinx.coroutines.CancellationException) {
      throw e
    } catch (_: Exception) {
      error("QQ 音乐授权交换未完成，请检查网络后重新授权")
    }
    return completeQqAccountFromLoginResponse(channelLabel, out, defaultLoginType)
  }

  private suspend fun completeQqAccountFromLoginResponse(
    channelLabel: String,
    out: JsonObject,
    defaultLoginType: Int,
  ): PlatformAccount {
    val d = QqLoginProtocol.unpack(out)
    val id = QqLoginProtocol.extractMusicId(d)
    val musickey = d.str("musickey")
    val loginType = QqLoginProtocol.extractLoginType(d, defaultLoginType)
    if (id.isBlank() || id == "0" || musickey.isBlank()) {
      error("QQ 音乐登录凭证返回不完整，请重试")
    }
    val cookieStr = QqLoginProtocol.musicCookie("uin=$id; qqmusic_key=$musickey; tmeLoginType=$loginType")
      ?: error("QQ 音乐返回的登录凭据无效")
    var nick = listOf(d.str("nick"), d.str("nickname"), d.str("str_nick")).firstOrNull { it.isNotBlank() }.orEmpty()
    var avatar = normalizeAvatar(listOf(d.str("logo"), d.str("headurl"), d.str("headpic")).firstOrNull { it.isNotBlank() }.orEmpty())
    if (nick.isBlank() || avatar.isBlank()) {
      val (pNick, pAvatar) = fetchProfileForCookie(cookieStr)
      if (nick.isBlank()) nick = pNick
      if (avatar.isBlank()) avatar = pAvatar
    }
    if (avatar.isBlank()) avatar = defaultQQAvatar(id)
    val account = PlatformAccount(
      platform = MusicPlatform.QQ,
      accountId = id,
      nickname = nick.ifBlank { "QQ $id" },
      avatarUrl = avatar,
      cookie = cookieStr,
      loginChannel = channelLabel,
    )
    kotlinx.coroutines.currentCoroutineContext().ensureActive()
    accountStore.setQqAccount(account)
    return account
  }

  // ---------------- Search & Suggestions ----------------

  private fun mapTrack(item: JsonObject?): Track? {
    if (item == null) return null
    val mid = item.str("mid").ifBlank { item.str("songmid") }
    if (mid.isBlank()) return null
    val fileObj = item["file"] as? JsonObject
    val mediaMid = fileObj?.str("media_mid").orEmpty()
      .ifBlank { fileObj?.str("mediaMid").orEmpty() }
      .ifBlank { item.str("strMediaMid") }
    val compositeId = if (mediaMid.isNotBlank() && mediaMid != mid) "$mid|$mediaMid" else mid
    val singerArr = (item["singer"] as? JsonArray).orEmpty()
    val artists = mutableListOf<Artist>()
    val artistMids = mutableListOf<String>()
    for (el in singerArr) {
      val s = el as? JsonObject ?: continue
      val sName = s.str("name")
      if (sName.isBlank()) continue
      val sMid = s.str("mid")
      artists.add(Artist(id = if (sMid.isNotBlank()) syntheticSourceId(MusicPlatform.QQ, "ar:$sMid") else 0L, name = sName))
      if (sMid.isNotBlank()) artistMids.add(sMid)
    }
    val albumObj = item["album"] as? JsonObject
    val albumMid = albumObj?.str("mid").orEmpty().ifBlank { item.str("albummid") }
    val albumName = albumObj?.str("name").orEmpty().ifBlank { item.str("albumname") }
    val intervalSec = item["interval"]?.jsonPrimitive?.longOrNull ?: 0L
    return Track(
      id = syntheticSourceId(MusicPlatform.QQ, "song:$compositeId"),
      name = item.str("name").ifBlank { item.str("title").ifBlank { item.str("songname") } },
      artists = artists,
      album = Album(
        id = if (albumMid.isNotBlank()) syntheticSourceId(MusicPlatform.QQ, "al:$albumMid") else 0L,
        name = albumName,
        picUrl = coverUrl(albumMid),
      ),
      durationMs = if (intervalSec > 0) intervalSec * 1000L else 0L,
      platform = MusicPlatform.QQ,
      sourceId = compositeId,
      sourceAlbumId = albumMid,
      sourceArtistIds = artistMids,
      qqSongId = item.str("id").ifBlank { item.str("songid") }.toLongOrNull() ?: 0,
      fee = (item["pay"] as? JsonObject)?.str("pay_play")?.toIntOrNull() ?: 0,
    )
  }

  private fun parseTrackId(sourceId: String): Pair<String, String> {
    val raw = sourceId.trim()
    val idx = raw.indexOf('|')
    return if (idx >= 0) {
      val songmid = raw.substring(0, idx)
      val mediaMid = raw.substring(idx + 1).ifBlank { songmid }
      songmid to mediaMid
    } else {
      raw to raw
    }
  }

  suspend fun search(query: String, kind: SearchKind, offset: Int = 0, limit: Int = 20): SearchPage {
    val q = query.trim()
    if (q.isEmpty()) return SearchPage()
    if (kind !in setOf(SearchKind.SONG, SearchKind.ARTIST, SearchKind.ALBUM, SearchKind.PLAYLIST)) {
      return SearchPage()
    }
    val haveLogin = accountStore.qqAccount.value?.isLoggedIn == true
    val primaryDesktop = haveLogin || kind != SearchKind.SONG
    val first = runCatching { querySearchMode(q, kind, offset, limit, useDesktop = primaryDesktop) }.getOrNull()
    if (first != null && first.size > 0) return first
    return runCatching { querySearchMode(q, kind, offset, limit, useDesktop = !primaryDesktop) }.getOrDefault(SearchPage())
  }

  private suspend fun querySearchMode(
    q: String,
    kind: SearchKind,
    offset: Int,
    rawLimit: Int,
    useDesktop: Boolean,
  ): SearchPage = withContext(Dispatchers.IO) {
    val searchType = when (kind) {
      SearchKind.ARTIST -> 1
      SearchKind.ALBUM -> 2
      SearchKind.PLAYLIST -> 3
      else -> 0
    }
    val num = if (useDesktop) {
      if (kind == SearchKind.SONG) rawLimit.coerceIn(1, 50) else rawLimit.coerceIn(1, 30)
    } else {
      rawLimit.coerceIn(1, 30)
    }
    val pageNum = (offset.coerceAtLeast(0) / num) + 1
    val reqType = if (!useDesktop && kind == SearchKind.SONG) 7 else searchType

    val node: JsonObject = if (useDesktop) {
      val data = postMusicu(
        payload = mapOf(
          "music.search.SearchCgiService" to buildJsonObject {
            put("module", "music.search.SearchCgiService")
            put("method", "DoSearchForQQMusicDesktop")
            put(
              "param",
              buildJsonObject {
                put("search_type", reqType)
                put("query", q)
                put("page_num", pageNum)
                put("num_per_page", num)
                put("grp", 1)
              },
            )
          },
        ),
      )
      data["music.search.SearchCgiService"]?.jsonObject ?: return@withContext SearchPage()
    } else {
      val liteBody = buildJsonObject {
        put(
          "comm",
          buildJsonObject {
            put("ct", 11)
            put("cv", "1003006")
            put("v", "1003006")
            put("tmeAppID", "qqmusiclight")
            put("nettype", "NETWORK_WIFI")
            put("udid", "0")
            put("uid", "0")
          },
        )
        put(
          "req",
          buildJsonObject {
            put("module", "music.search.SearchCgiService")
            put("method", "DoSearchForQQMusicLite")
            put(
              "param",
              buildJsonObject {
                put("search_id", (Random.nextLong(1_000_000_000L, 9_999_999_999L)).toString())
                put("remoteplace", "search.android.keyboard")
                put("query", q)
                put("search_type", reqType)
                put("num_per_page", num)
                put("page_num", pageNum)
                put("highlight", 0)
                put("nqc_flag", 0)
                put("page_id", 1)
                put("grp", 1)
              },
            )
          },
        )
      }
      val req = Request.Builder()
        .url(MUSICU_URL)
        .header("User-Agent", "okhttp/3.14.9")
        .header("Cookie", "tmeLoginType=-1")
        .post(liteBody.toString().toRequestBody(jsonMediaType))
        .build()
      val liteObj = client.newCall(req).execute().use { res ->
        if (!res.isSuccessful) return@withContext SearchPage()
        json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
      }
      liteObj["req"]?.jsonObject ?: return@withContext SearchPage()
    }
    if ((node["code"]?.jsonPrimitive?.intOrNull ?: 0) != 0) return@withContext SearchPage()
    val dataNode = node["data"] as? JsonObject ?: return@withContext SearchPage()
    val body = dataNode["body"] as? JsonObject ?: return@withContext SearchPage()
    val meta = dataNode["meta"] as? JsonObject
    val totalSum = meta?.get("sum")?.jsonPrimitive?.intOrNull

    when (kind) {
      SearchKind.ARTIST -> {
        val raw = (body["singer"] as? JsonObject)?.get("list") as? JsonArray
          ?: (body["singer"] as? JsonArray)
          ?: JsonArray(emptyList())
        val entries = raw.mapNotNull { el ->
          val s = el as? JsonObject ?: return@mapNotNull null
          val mid = s.str("singerMID").ifBlank { s.str("singer_mid").ifBlank { s.str("mid") } }
          val name = s.str("singerName").ifBlank { s.str("singer_name").ifBlank { s.str("name") } }
          if (mid.isBlank() || name.isBlank()) return@mapNotNull null
          val pic = s.str("singerPic").ifBlank { s.str("singer_pic").ifBlank { artistCoverUrl(mid) } }
          val count = s["songNum"]?.jsonPrimitive?.intOrNull ?: s["song_num"]?.jsonPrimitive?.intOrNull ?: 0
          SearchEntry(
            kind = SearchKind.ARTIST,
            id = syntheticSourceId(MusicPlatform.QQ, "ar:$mid"),
            title = name,
            subtitle = listOfNotNull("QQ 音乐", count.takeIf { it > 0 }?.let { "$it 首歌曲" }).joinToString(" · "),
            image = pic,
            platform = MusicPlatform.QQ,
            sourceId = mid,
          )
        }
        SearchPage(entries = entries, total = totalSum ?: (offset + entries.size))
      }
      SearchKind.ALBUM -> {
        val raw = (body["album"] as? JsonObject)?.get("list") as? JsonArray
          ?: (body["item_album"] as? JsonArray)
          ?: JsonArray(emptyList())
        val entries = raw.mapNotNull { el ->
          val al = el as? JsonObject ?: return@mapNotNull null
          val mid = al.str("albumMID").ifBlank { al.str("album_mid").ifBlank { al.str("mid") } }
          val name = al.str("albumName").ifBlank { al.str("album_name").ifBlank { al.str("name") } }
          if (mid.isBlank() || name.isBlank()) return@mapNotNull null
          val singer = al.str("singerName").ifBlank {
            al.str("singer_name").ifBlank {
              ((al["singer_list"] as? JsonArray)?.firstOrNull() as? JsonObject)?.str("name").orEmpty()
            }
          }
          val pic = al.str("albumPic").ifBlank { al.str("album_pic").ifBlank { coverUrl(mid) } }
          SearchEntry(
            kind = SearchKind.ALBUM,
            id = syntheticSourceId(MusicPlatform.QQ, "al:$mid"),
            title = name,
            subtitle = listOfNotNull("QQ 音乐", singer.takeIf { it.isNotBlank() }).joinToString(" · "),
            image = pic,
            platform = MusicPlatform.QQ,
            sourceId = mid,
          )
        }
        SearchPage(entries = entries, total = totalSum ?: (offset + entries.size))
      }
      SearchKind.PLAYLIST -> {
        val raw = (body["songlist"] as? JsonObject)?.get("list") as? JsonArray
          ?: (body["item_songlist"] as? JsonArray)
          ?: JsonArray(emptyList())
        val entries = raw.mapNotNull { el ->
          val pl = el as? JsonObject ?: return@mapNotNull null
          val dissid = pl.str("dissid").ifBlank { pl.str("id") }
          val name = pl.str("dissname").ifBlank { pl.str("name") }
          if (dissid.isBlank() || name.isBlank()) return@mapNotNull null
          val pic = pl.str("imgurl").ifBlank { pl.str("picurl") }
          val owner = (pl["creator"] as? JsonObject)?.let { it.str("name").ifBlank { it.str("nick") } }.orEmpty()
          val count = pl["song_count"]?.jsonPrimitive?.intOrNull ?: pl["songnum"]?.jsonPrimitive?.intOrNull ?: 0
          val playlist = Playlist(
            id = syntheticSourceId(MusicPlatform.QQ, "pl:$dissid"),
            name = name,
            coverUrl = pic,
            trackCount = count,
            creator = PlaylistCreator(nickname = owner),
            platform = MusicPlatform.QQ,
            sourceId = dissid,
          )
          SearchEntry(
            kind = SearchKind.PLAYLIST,
            id = playlist.id,
            title = name,
            subtitle = listOfNotNull("QQ", count.takeIf { it > 0 }?.let { "$it 首" }, owner.takeIf { it.isNotBlank() }).joinToString(" · "),
            image = pic,
            playlist = playlist,
            platform = MusicPlatform.QQ,
            sourceId = dissid,
          )
        }
        SearchPage(entries = entries, total = totalSum ?: (offset + entries.size))
      }
      else -> {
        val raw = (body["song"] as? JsonObject)?.get("list") as? JsonArray
          ?: (body["item_song"] as? JsonArray)
          ?: JsonArray(emptyList())
        val songs = raw.mapNotNull { mapTrack(it as? JsonObject) }
        SearchPage(songs = songs, total = totalSum ?: (offset + songs.size))
      }
    }
  }

  suspend fun suggest(query: String): List<String> {
    val q = query.trim()
    if (q.isEmpty()) return emptyList()
    val data = postMusicu(
      payload = mapOf(
        "music.smartbox.SmartboxCgi" to buildJsonObject {
          put("module", "music.smartbox.SmartboxCgi")
          put("method", "GetSmartBoxResult")
          put(
            "param",
            buildJsonObject {
              put("search_key", q)
              put("search_id", System.currentTimeMillis().toString())
            },
          )
        },
      ),
    )
    val res = data["music.smartbox.SmartboxCgi"]?.jsonObject?.get("data") as? JsonObject ?: return emptyList()
    val seen = linkedSetOf<String>()
    for (bucket in listOf("song", "singer", "album")) {
      val list = (res[bucket] as? JsonObject)?.get("itemlist") as? JsonArray ?: continue
      for (el in list) {
        val name = (el as? JsonObject)?.str("name").orEmpty()
        if (name.isNotBlank()) seen.add(name)
      }
    }
    return seen.take(10)
  }

  // ---------------- Audio Stream & Lyrics ----------------

  private data class QualitySpec(val prefix: String, val ext: String, val level: String, val type: String)

  private fun qualityLadder(quality: AudioQuality): List<QualitySpec> = when (quality) {
    AudioQuality.HIRES -> listOf(
      QualitySpec("AI00", "flac", "hires", "flac"),
      QualitySpec("F000", "flac", "lossless", "flac"),
      QualitySpec("M800", "mp3", "exhigh", "mp3"),
      QualitySpec("M500", "mp3", "standard", "mp3"),
    )
    AudioQuality.LOSSLESS -> listOf(
      QualitySpec("F000", "flac", "lossless", "flac"),
      QualitySpec("M800", "mp3", "exhigh", "mp3"),
      QualitySpec("M500", "mp3", "standard", "mp3"),
    )
    AudioQuality.EXHIGH -> listOf(
      QualitySpec("M800", "mp3", "exhigh", "mp3"),
      QualitySpec("M500", "mp3", "standard", "mp3"),
      QualitySpec("C400", "m4a", "standard", "m4a"),
    )
    AudioQuality.STANDARD -> listOf(
      QualitySpec("M500", "mp3", "standard", "mp3"),
      QualitySpec("C400", "m4a", "standard", "m4a"),
    )
  }

  suspend fun getSongStream(sourceId: String, quality: AudioQuality, paid: Boolean = false): SongStream {
    val (songmid, mediaMid) = parseTrackId(sourceId)
    if (songmid.isBlank()) error("缺少 QQ 歌曲 ID")
    val cookie = currentCookie()
    val guid = Random.nextLong(1_000_000_000L, 9_999_999_999L).toString()
    val uin = accountStore.qqAccount.value?.accountId?.let(::cleanNumericQQ).orEmpty().ifBlank { "0" }
    val key = MultiAccountStore.parseCookieField(cookie,"qqmusic_key").ifBlank { MultiAccountStore.parseCookieField(cookie,"qm_keyst") }

    var trial = false
    for (spec in qualityLadder(quality)) {
      for (modern in listOf(true,false)) {
      val fileId = if (modern) mediaMid else songmid + mediaMid
      val filename = "${spec.prefix}$fileId.${spec.ext}"
      val data = runCatching {
        postMusicu(
          payload = mapOf(
            "req_0" to buildJsonObject {
              put("module", if (modern) "music.vkey.GetVkey" else "vkey.GetVkeyServer")
              put("method", if (modern) "UrlGetVkey" else "CgiGetVkey")
              put(
                "param",
                buildJsonObject {
                  put("filename", buildJsonArray { add(JsonPrimitive(filename)) })
                  put("guid", guid)
                  put("songmid", buildJsonArray { add(JsonPrimitive(songmid)) })
                  put("songtype", buildJsonArray { add(JsonPrimitive(0)) })
                  put("uin", uin)
                  if (modern) put("ctx",0) else {
                    put("loginflag", 1)
                    put("platform", "20")
                  }
                },
              )
            },
          ),
          url = if (modern) MUSICU_URL else STREAM_URL,
          cookie = cookie,
          extraComm = if (modern) mapOf("ct" to JsonPrimitive(24),"cv" to JsonPrimitive(4747474),"platform" to JsonPrimitive("yqq.json"), "g_tk" to JsonPrimitive(hash33(key))) else mapOf("ct" to JsonPrimitive(24), "cv" to JsonPrimitive(0)),
        )
      }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it else null } ?: continue

      val req0Data = data["req_0"]?.jsonObject?.get("data") as? JsonObject ?: continue
      val midUrlInfo = (req0Data["midurlinfo"] as? JsonArray)?.firstOrNull() as? JsonObject ?: continue
      val servers = (req0Data["sip"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
      val purl = midUrlInfo.str("purl")
      val upperPurl = purl.uppercase()
      if ("RS01" in upperPurl || "RS02" in upperPurl) trial = true
      if (purl.isNotBlank() && !upperPurl.contains("RS01") && !upperPurl.contains("RS02")) {
        val urls = streamUrls(servers,purl)
        if (urls.isEmpty()) continue
        return SongStream(
          url = urls.first(),
          alternateUrls = urls.drop(1).take(2),
          size = 0L,
          type = spec.type,
          level = spec.level,
          headers = mapOf(
            "Referer" to "https://y.qq.com/",
            "Origin" to "https://y.qq.com",
            "User-Agent" to UA,
          ),
          resolvedPlatform = MusicPlatform.QQ,
        )
      }
      }
    }
    error(when {
      trial -> "QQ 音乐仅返回试听片段，请检查会员或购买权限"
      paid -> "QQ 音乐付费歌曲，未取得完整音源，请检查登录、VIP 或购买权限"
      key.isBlank() -> "QQ 音乐未返回音源，请先登录 QQ 音乐"
      else -> "QQ 音乐未返回可用音源，请检查网络、版权或账号权限"
    })
  }

  suspend fun getLyrics(sourceId: String, songId: Long = 0L): LyricTexts = withContext(Dispatchers.IO) {
    val (songmid, _) = parseTrackId(sourceId)
    if (songmid.isBlank()) return@withContext LyricTexts()

    var lrc = ""
    var trans = ""
    var roma = ""

    // Tier 1: PlayLyricInfo RPC returns lyric + trans + roma (Japanese/Korean romaji)
    runCatching {
      val data = postMusicu(
        payload = mapOf(
          "req_0" to buildJsonObject {
            put("module", "music.musichallSong.PlayLyricInfo")
            put("method", "GetPlayLyricInfo")
            put(
              "param",
              buildJsonObject {
                put("songMID", songmid)
                if (songId > 0L) put("songID", songId)
                put("trans", 1)
                put("roma", 1)
                put("qrc", 0)
                put("crypt", 0)
                put("lrc_t", 0)
                put("trans_t", 0)
                put("roma_t", 0)
              },
            )
          },
        ),
        extraComm = mapOf("ct" to JsonPrimitive(24), "cv" to JsonPrimitive(4747474)),
      )
      val node = (data["req_0"] as? JsonObject)?.get("data") as? JsonObject
      if (node != null) {
        lrc = normalizeQqLyricText(decodeBase64Utf8(node.str("lyric")))
        trans = normalizeQqLyricText(decodeBase64Utf8(node.str("trans")))
        roma = normalizeQqLyricText(decodeBase64Utf8(node.str("roma")))
      }
    }

    // Tier 2: Legacy fcg_query_lyric_new fallback for missing lyric or trans
    if (lrc.isBlank() || trans.isBlank()) {
      runCatching {
        val qs = encodeQuery(
          mapOf(
            "songmid" to songmid,
            "g_tk" to "5381",
            "format" to "json",
            "inCharset" to "utf8",
            "outCharset" to "utf-8",
            "nobase64" to "0",
          ),
        )
        val reqBuilder = Request.Builder().url("$LYRIC_URL?$qs")
        buildRequestHeaders().forEach { (k, v) -> reqBuilder.header(k, v) }
        client.newCall(reqBuilder.build()).execute().use { res ->
          if (!res.isSuccessful) return@use
          val obj = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
          if (lrc.isBlank()) lrc = normalizeQqLyricText(decodeBase64Utf8(obj.str("lyric")))
          if (trans.isBlank()) trans = normalizeQqLyricText(decodeBase64Utf8(obj.str("trans")))
        }
      }
    }

    LyricTexts(lrc = lrc, translation = trans, roman = roma)
  }

  /**
   * Fetches QQ Music cloud recent plays when logged in. Returns an empty list if QQ's
   * account history API is unavailable for the session (callers merge with local history).
   */
  suspend fun getRecentPlays(limit: Int = 50): List<Track> = withContext(Dispatchers.IO) {
    val account = accountStore.qqAccount.value ?: return@withContext emptyList()
    val uin = cleanNumericQQ(
      MultiAccountStore.parseCookieField(account.cookie, "uin")
        .ifBlank { MultiAccountStore.parseCookieField(account.cookie, "wxuin") }
        .ifBlank { account.accountId },
    )
    if (uin.isBlank()) return@withContext emptyList()

    val attempts = listOf(
      Triple(
        "music.musicasset.SongListRead",
        "GetRecentPlaySong",
        buildJsonObject { put("uin", uin); put("start", 0); put("num", limit.coerceIn(10, 100)) },
      ),
      Triple(
        "music.recentPlay.RecentPlayServer",
        "GetRecentPlay",
        buildJsonObject { put("uin", uin); put("start", 0); put("size", limit.coerceIn(10, 100)); put("type", 0) },
      ),
    )
    for ((module, method, param) in attempts) {
      val found = runCatching {
        val res = postMusicu(
          payload = mapOf(
            "req_0" to buildJsonObject {
              put("module", module)
              put("method", method)
              put("param", param)
            },
          ),
          cookie = account.cookie,
          extraComm = mapOf("ct" to JsonPrimitive(24), "cv" to JsonPrimitive(4747474)),
        )
        val data = (res["req_0"] as? JsonObject)?.get("data") as? JsonObject ?: return@runCatching emptyList()
        val rawItems = listOf("songlist", "songInfoList", "song_list", "list", "tracks")
          .firstNotNullOfOrNull { key -> (data[key] as? JsonArray)?.takeIf { it.isNotEmpty() } }
          ?: return@runCatching emptyList()
        rawItems.mapNotNull { el ->
          val obj = el as? JsonObject ?: return@mapNotNull null
          val inner = (obj["songInfo"] as? JsonObject)
            ?: (obj["song"] as? JsonObject)
            ?: (obj["data"] as? JsonObject)
            ?: obj
          mapTrack(inner)
        }.distinctBy { it.trackKey }
      }.getOrDefault(emptyList())
      if (found.isNotEmpty()) return@withContext found.take(limit)
    }
    emptyList()
  }

  private fun decodeBase64Utf8(raw: String): String {
    if (raw.isBlank()) return ""
    return runCatching {
      String(Base64.getMimeDecoder().decode(raw), Charsets.UTF_8)
    }.getOrDefault("")
  }

  // ---------------- User Playlists, Playlist / Album / Artist Detail ----------------

  private suspend fun readMusic(module: String, method: String, params: JsonObject): JsonObject {
    val node = postMusicu(mapOf("req_0" to buildJsonObject {
      put("module", module)
      put("method", method)
      put("param", params)
    }), extraComm = mapOf("ct" to JsonPrimitive(24), "cv" to JsonPrimitive(0))).getValue("req_0").jsonObject
    check(node.str("code") == "0") { "QQ 音乐请求失败" }
    return node.getValue("data").jsonObject
  }

  private fun JsonObject.objects(field: String) = (get(field) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

  suspend fun daily(): List<Track> {
    val data = readMusic("music.srfDissInfo.aiDissInfo", "uniform_get_Dissinfo", buildJsonObject {
      put("dirid", 202); put("optype", 3); put("tag", 1); put("userinfo", 0); put("pic_dpi", 300)
    })
    return data.objects("songlist").mapNotNull { mapTrack(it["data"] as? JsonObject ?: it) }.distinctBy { it.id }
  }

  suspend fun recommendations(): List<Playlist> =
    readMusic("music.playlist.PlaylistSquare", "GetRecommendFeed", buildJsonObject {
      put("From", 0); put("Size", 16)
    }).objects("List").mapNotNull {
      val basic = (it["Playlist"] as? JsonObject)?.get("basic") as? JsonObject ?: return@mapNotNull null
      val id = basic.str("tid").toLongOrNull()?.takeIf { n -> n > 0 } ?: return@mapNotNull null
      val cover = basic["cover"] as? JsonObject
      Playlist(syntheticSourceId(MusicPlatform.QQ,"pl:$id"), basic.str("title"),
        normalizeAvatar(cover?.firstField("medium_url","default_url","big_url").orEmpty()),
        trackCount = basic.str("song_cnt").toIntOrNull() ?: 0, description = basic.str("desc"),
        creator = PlaylistCreator(nickname = (basic["creator"] as? JsonObject)?.str("nick").orEmpty()),
        platform = MusicPlatform.QQ, sourceId = id.toString())
    }.distinctBy { it.id }

  suspend fun charts(): List<Playlist> =
    readMusic("music.musicToplist.Toplist", "GetAll", buildJsonObject {}).objects("group")
      .flatMap { it.objects("toplist") }.mapNotNull {
        val id = it.str("topId").toIntOrNull() ?: return@mapNotNull null
        Playlist(syntheticSourceId(MusicPlatform.QQ,"chart:$id"), it.str("title"),
          normalizeAvatar(it.firstField("frontPicUrl","headPicUrl")), platform = MusicPlatform.QQ,
          trackCount = it.str("totalNum").toIntOrNull() ?: 0, sourceId = "chart:$id")
      }.distinctBy { it.id }

  suspend fun chartDetail(summary: Playlist): Playlist {
    val data = readMusic("music.musicToplist.Toplist","GetDetail",buildJsonObject {
      put("topId",summary.sourceId.substringAfter(':').toInt()); put("offset",0); put("num",100)
    })
    val tracks = data.objects("songInfoList").mapNotNull(::mapTrack)
    check(tracks.isNotEmpty())
    return summary.copy(tracks = tracks, trackCount = tracks.size, description = (data["data"] as? JsonObject)?.str("intro").orEmpty().replace(Regex("<[^>]+>")," ").trim())
  }

  suspend fun changeCollection(entry: SearchEntry, albumId: Long, save: Boolean) = withContext(Dispatchers.IO) {
    val account = accountStore.qqAccount.value ?: throw SecurityException()
    require(entry.platform == MusicPlatform.QQ)
    if (entry.kind == SearchKind.ALBUM) {
      require(albumId > 0)
      val data = readMusic("music.musicasset.AlbumFavWrite",if (save) "FavAlbum" else "CancelFavAlbum",
        buildJsonObject { put("v_albumId",buildJsonArray { add(JsonPrimitive(albumId)) }) })
      check(data.str("result") == "0" && (data["v_failedAlbumId"] as? JsonArray).isNullOrEmpty())
    } else {
      require(entry.kind == SearchKind.ARTIST && entry.sourceId.isNotBlank())
      val op = if (save) "add" else "del"
      val key = MultiAccountStore.parseCookieField(account.cookie,"qqmusic_key").ifBlank { MultiAccountStore.parseCookieField(account.cookie,"qm_keyst") }
      val params = encodeQuery(mapOf("format" to "json","singermid" to entry.sourceId,"g_tk" to hash33(key).toString()))
      val req = Request.Builder().url("https://c.y.qq.com/rsc/fcgi-bin/fcg_order_singer_$op.fcg?$params")
      buildRequestHeaders(account.cookie).forEach { (k,v) -> req.header(k,v) }
      client.newCall(req.build()).execute().use {
        check(it.isSuccessful && json.parseToJsonElement(it.body?.string().orEmpty()).jsonObject.str("code") == "0")
      }
    }
  }

  suspend fun songNumericId(track: Track): Long {
    require(track.platform == MusicPlatform.QQ)
    if (track.qqSongId > 0) return track.qqSongId
    val mid = parseTrackId(track.effectiveSourceId).first
    val info = readMusic("music.pf_song_detail_svr", "get_song_detail_yqq", buildJsonObject {
      put("song_type", 0); put("song_mid", mid); put("song_id", "")
    }).getValue("track_info").jsonObject
    check(info.str("mid") == mid)
    return info.str("id").toLong().also { check(it > 0) }
  }

  private val likesLock = kotlinx.coroutines.sync.Mutex()
  private var likedOwner = ""
  private var likedAt = 0L
  private var likesIncomplete = false
  private var likedIds = emptySet<Long>()

  // QQ returns membership even for songs whose detail or playback metadata is unavailable.
  private suspend fun loadLikes(owner: String) {
    check(owner == accountStore.qqAccount.value?.accountId)
    val host = encryptedUser()
    val ids = mutableSetOf<Long>()
    var offset = 0
    var total: Int
    var records = 0
    do {
      val page = playlistPage(0, true, false, host, offset)
      total = page.str("total_song_num").toIntOrNull() ?: -1
      val entries = likeRecords(page)
      val added = ids.addAll(entries)
      // Filtered entries may share an ID with a visible version. Count the
      // server records independently of the membership set.
      records += entries.size
      if (!added) break
      offset = nextPlaylistOffset(offset, total, page.str("hasmore")) ?: break
    } while (offset < 10000)
    check(owner == accountStore.qqAccount.value?.accountId)
    likesIncomplete = total < 0 || records < total
    likedIds = ids
    likedOwner = owner
    likedAt = android.os.SystemClock.elapsedRealtime()
  }

  suspend fun isLiked(track: Track, owner: String, fresh: Boolean = false): Boolean? = likesLock.withLock {
    check(owner == accountStore.qqAccount.value?.accountId)
    val id = songNumericId(track)
    if (fresh || owner != likedOwner || android.os.SystemClock.elapsedRealtime() - likedAt >= 60000) loadLikes(owner)
    if (id in likedIds) true else if (likesIncomplete) null else false
  }

  private fun playlistWriteComm(account: PlatformAccount): Map<String, JsonElement> {
    val key = MultiAccountStore.parseCookieField(account.cookie, "qqmusic_key")
      .ifBlank { MultiAccountStore.parseCookieField(account.cookie, "qm_keyst") }
    check(key.isNotBlank()) { "QQ 音乐登录凭据缺少密钥，请重新登录" }
    val token = JsonPrimitive(hash33(key))
    return mapOf(
      "ct" to JsonPrimitive(24), "cv" to JsonPrimitive(4747474), "platform" to JsonPrimitive("yqq.json"),
      "notice" to JsonPrimitive(0), "need_new_code" to JsonPrimitive(1),
      "tmeLoginType" to JsonPrimitive(MultiAccountStore.parseCookieField(account.cookie, "tmeLoginType")
        .ifBlank { MultiAccountStore.parseCookieField(account.cookie, "login_type") }.toIntOrNull() ?: 0),
      "uin" to JsonPrimitive(account.accountId), "qq" to JsonPrimitive(account.accountId),
      "g_tk" to token, "g_tk_new_20200303" to token,
    )
  }

  suspend fun getOwnedPlaylists(): List<Playlist> =
    getCollection(SearchKind.PLAYLIST, saved = false).mapNotNull { it.playlist }

  suspend fun resolveDirId(tid: String, dirIdHint: Long, liked: Boolean): Long {
    if (dirIdHint > 0L) return dirIdHint
    if (liked) return 201L
    val owned = runCatching { getOwnedPlaylists() }.getOrDefault(emptyList())
    return owned.firstOrNull { it.sourceId == tid }?.qqDirId ?: 0L
  }

  suspend fun editPlaylistMeta(tid: String, dirIdHint: Long, liked: Boolean, name: String, description: String) {
    val account = accountStore.qqAccount.value ?: error("请先登录 QQ 音乐")
    val cleanName = name.trim()
    require(cleanName.isNotEmpty()) { "歌单名称不能为空" }
    val dirId = resolveDirId(tid, dirIdHint, liked)
    if (dirId <= 0L || dirId == 201L) {
      error("QQ「我喜欢」或非自建歌单不支持云端改名，已为您保存在本地显示")
    }
    val reqPayload = mapOf("req_0" to buildJsonObject {
      put("module", "music.musicasset.PlaylistBaseWrite")
      put("method", "EditPlaylist")
      put("param", buildJsonObject {
        put("dirId", dirId)
        put("dirName", cleanName)
        if (description.isNotBlank()) put("desc", description.trim())
      })
    })
    val res = runCatching {
      postMusicu(reqPayload, cookie = account.cookie, signedRequest = true, extraComm = playlistWriteComm(account))
    }.getOrElse {
      postMusicu(reqPayload, cookie = account.cookie, signedRequest = false, extraComm = playlistWriteComm(account))
    }
    val req0 = res["req_0"]?.jsonObject
    if ((res["code"]?.jsonPrimitive?.intOrNull ?: -1) != 0 || (req0?.get("code")?.jsonPrimitive?.intOrNull ?: -1) != 0) {
      error("QQ 音乐修改歌单信息失败 (${res["code"]}/${req0?.get("code")})")
    }
  }

  suspend fun addTrackToPlaylist(dirId: Long, track: Track) = mutatePlaylistSong(dirId, track, add = true)

  suspend fun removeTrackFromPlaylist(dirId: Long, track: Track) = mutatePlaylistSong(dirId, track, add = false)

  private suspend fun mutatePlaylistSong(dirId: Long, track: Track, add: Boolean) {
    require(dirId > 0L) { "无效的 QQ 歌单 dirId" }
    val account = accountStore.qqAccount.value ?: error("请先登录 QQ 音乐")
    val songId = songNumericId(track)
    val result = postMusicu(mapOf("req_0" to buildJsonObject {
      put("module", "music.musicasset.PlaylistDetailWrite")
      put("method", if (add) "AddSonglist" else "DelSonglist")
      put("param", buildJsonObject {
        put("dirId", dirId)
        put("tid", 0)
        put("bFmtUtf8", true)
        put("v_songInfo", buildJsonArray { add(buildJsonObject { put("songType", 0); put("songId", songId) }) })
      })
    }), cookie = account.cookie, signedRequest = true, extraComm = playlistWriteComm(account))
    checkLikeResponse(result)
    if (dirId == 201L) {
      likedOwner = ""
    }
  }

  suspend fun setLiked(track: Track, owner: String, save: Boolean) = likesLock.withLock {
    val id = songNumericId(track)
    val account = checkNotNull(accountStore.qqAccount.value)
    check(owner.isNotBlank() && account.accountId == owner && accountStore.config.value.isEnabled(MusicPlatform.QQ))
    val key = MultiAccountStore.parseCookieField(account.cookie, "qqmusic_key")
      .ifBlank { MultiAccountStore.parseCookieField(account.cookie, "qm_keyst") }
    check(key.isNotBlank())
    val token = JsonPrimitive(hash33(key))
    likedOwner = ""
    val result = postMusicu(mapOf("req_0" to buildJsonObject {
      put("module", "music.musicasset.PlaylistDetailWrite")
      put("method", if (save) "AddSonglist" else "DelSonglist")
      put("param", buildJsonObject {
        put("dirId", 201)
        put("tid", 0)
        put("bFmtUtf8", true)
        put("v_songInfo", buildJsonArray { add(buildJsonObject { put("songType", 0); put("songId", id) }) })
      })
    }), cookie = account.cookie, signedRequest = true, extraComm = mapOf(
      "ct" to JsonPrimitive(24), "cv" to JsonPrimitive(4747474), "platform" to JsonPrimitive("yqq.json"),
      "notice" to JsonPrimitive(0), "need_new_code" to JsonPrimitive(1),
      "tmeLoginType" to JsonPrimitive(MultiAccountStore.parseCookieField(account.cookie, "tmeLoginType")
        .ifBlank { MultiAccountStore.parseCookieField(account.cookie, "login_type") }.toIntOrNull() ?: 0),
      "uin" to JsonPrimitive(owner), "qq" to JsonPrimitive(owner), "g_tk" to token, "g_tk_new_20200303" to token,
    ))
    checkLikeResponse(result)
    repeat(4) { attempt ->
      if (attempt > 0) kotlinx.coroutines.delay(400L * attempt)
      loadLikes(owner)
      val confirmed = if (save) id in likedIds else !likesIncomplete && id !in likedIds
      if (confirmed) return@withLock
    }
    likedOwner = ""
    error("QQ 收藏状态尚未同步")
  }

  data class CommentPage(val rows: List<Pair<String,String>>, val cursor: String = "", val total: Int? = null)

  suspend fun comments(album: Long, hot: Boolean, bizType: Int, page: Int, cursor: String): CommentPage {
    require(album > 0)
    val node = postMusicu(mapOf("req_0" to buildJsonObject {
      put("module","music.globalComment.CommentRead")
      put("method",if (hot) "GetHotCommentList" else "GetNewCommentList")
      put("param", buildJsonObject {
        put("BizType",bizType); put("BizId",album.toString()); put("PageNum",page); put("PageSize",10)
        put("PicEnable",1); put("LastCommentSeqNo",cursor)
        if (hot) { put("HotType",1); put("WithAirborne",0) }
        else { put("WithHot",0); put("FromCommentId","") }
      })
    }), cookie = "", extraComm = mapOf("ct" to JsonPrimitive(24), "cv" to JsonPrimitive(0))).getValue("req_0").jsonObject
    val list = (node["data"] as? JsonObject)?.get("CommentList") as? JsonObject
    if (list != null && node.str("code") == "0") {
      val rows = list.objects("Comments").filter {
        cursor.isBlank() || (it.str("SeqNo").toLongOrNull() ?: Long.MAX_VALUE) < cursor.toLong()
      }
      val next = if (!hot && list.str("HasMore") in listOf("1", "true"))
        rows.lastOrNull()?.str("SeqNo")?.takeIf { (it.toLongOrNull() ?: 0) > 0 }.orEmpty() else ""
      return CommentPage(rows.map { it.str("Nick") to it.str("Content") }, next, list.str("Total").toIntOrNull())
    }
    check(page == 0)
    return withContext(Dispatchers.IO) {
      val url = "https://c.y.qq.com/base/fcgi-bin/fcg_global_comment_h5.fcg?format=json&biztype=$bizType&topid=$album&cmd=${if(!hot) 8 else if(bizType == 1) 6 else 9}&pagenum=0&pagesize=10"
      val req = Request.Builder().url(url).header("Referer","https://y.qq.com/").header("User-Agent",UA).build()
      client.newCall(req).execute().use { response ->
        val root = json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
        check(root.str("code") == "0")
        CommentPage(        root.getValue(if (hot) "hot_comment" else "comment").jsonObject.objects("commentlist").map { it.str("nick") to it.str("rootcommentcontent") })
      }
    }
  }

  suspend fun artistAlbums(mid: String, offset: Int): List<SearchEntry> =
    readMusic("music.musichallAlbum.AlbumListServer","GetAlbumList",buildJsonObject {
      put("singerMid",mid); put("order",1); put("number",40); put("begin",offset)
    }).objects("albumList").mapNotNull {
      val key = it.firstField("albumMid","mid","albumMId")
      if (key.isEmpty()) return@mapNotNull null
      SearchEntry(SearchKind.ALBUM,syntheticSourceId(MusicPlatform.QQ,"al:$key"),it.firstField("albumName","name","title"),
        it.str("publishDate"),coverUrl(key),platform = MusicPlatform.QQ,sourceId = key)
    }

  private fun JsonObject.firstField(vararg keys: String) =
    keys.firstNotNullOfOrNull { str(it).takeIf(String::isNotBlank) }.orEmpty()

  private suspend fun encryptedUser(): String = withContext(Dispatchers.IO) {
    val cookie = currentCookie()
    val uin = accountStore.qqAccount.value?.accountId.orEmpty()
    val key = MultiAccountStore.parseCookieField(cookie, "qqmusic_key").ifBlank { MultiAccountStore.parseCookieField(cookie, "qm_keyst") }
    val params = encodeQuery(mapOf("userid" to uin, "cid" to "205360838", "reqfrom" to "1", "reqtype" to "0", "format" to "json", "g_tk" to hash33(key).toString()))
    val builder = Request.Builder().url("$PROFILE_URL?$params")
    buildRequestHeaders(cookie).forEach { (k,v) -> builder.header(k,v) }
    client.newCall(builder.build()).execute().use { res ->
      val obj = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
      obj.getValue("data").jsonObject.getValue("creator").jsonObject.str("encrypt_uin").ifBlank { error("QQ 账号信息不可用") }
    }
  }

  suspend fun getCollection(kind: SearchKind, saved: Boolean): List<SearchEntry> = withContext(Dispatchers.IO) {
    val cookie = currentCookie()
    val uin = cleanNumericQQ(MultiAccountStore.parseCookieField(cookie, "uin")
      .ifBlank { MultiAccountStore.parseCookieField(cookie, "wxuin") }
      .ifBlank { MultiAccountStore.parseCookieField(cookie, "p_uin") })
    val key = MultiAccountStore.parseCookieField(cookie, "qqmusic_key")
      .ifBlank { MultiAccountStore.parseCookieField(cookie, "qm_keyst") }
    if (uin.isBlank() || key.isBlank()) throw SecurityException()

    fun request(url: String, params: Map<String, String>): JsonObject {
      val qs = encodeQuery(mapOf("format" to "json", "loginUin" to uin, "platform" to "yqq.json",
        "g_tk" to hash33(key).toString(), "inCharset" to "utf8", "outCharset" to "utf-8") + params)
      val builder = Request.Builder().url("$url?$qs")
      buildRequestHeaders(cookie).forEach { (k,v) -> builder.header(k,v) }
      return client.newCall(builder.build()).execute().use { res ->
        check(res.isSuccessful)
        val root = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
        val code = root.str("code")
        if (code in listOf("1000","1001","-1000")) throw SecurityException()
        check(code == "0")
        root["data"] as? JsonObject ?: root
      }
    }

    val owner = accountStore.qqAccount.value?.nickname.orEmpty()
    fun playlist(item: JsonObject, fromProfile: Boolean = false): SearchEntry? {
      if (item.str("invalid") in listOf("true","1")) return null
      val tid = item.firstField("tid","disstid","dissid","id").toLongOrNull()?.takeIf { it > 0 } ?: return null
      val liked = !saved && (fromProfile || item.firstField("dirId","dirid") == "201")
      val dirIdVal = item.firstField("dirId", "dirid").toLongOrNull() ?: if (liked) 201L else 0L
      val title = item.firstField("dirName","diss_name","dissname","name","title")
      val name = playlistTitle(title, liked) ?: return null
      return Playlist(
        id = syntheticSourceId(MusicPlatform.QQ, "pl:$tid"),
        name = name,
        coverUrl = normalizeAvatar(item.firstField("bigpicUrl","picUrl","diss_cover","logo","picurl","cover"))
          .ifBlank { if (liked) "https://y.gtimg.cn/mediastyle/global/img/cover_like.png" else "" },
        trackCount = item.firstField("songNum","song_cnt","songnum","num0").toIntOrNull() ?: 0,
        creator = PlaylistCreator(nickname = if (saved) item.firstField("nickname","creator","nick") else owner),
        specialType = if (liked) 5 else 0, subscribed = saved,
        platform = MusicPlatform.QQ, sourceId = tid.toString(), qqDirId = dirIdVal,
      ).searchEntry()
    }

    if (kind == SearchKind.PLAYLIST && !saved) {
      val primary = runCatching {
        val result = postMusicu(mapOf("req_0" to buildJsonObject {
          put("module", "music.musicasset.PlaylistBaseRead")
          put("method", "GetPlaylistByUin")
          put("param", buildJsonObject { put("uin", uin) })
        }), cookie = cookie, extraComm = mapOf("ct" to JsonPrimitive(24), "cv" to JsonPrimitive(0)))
        val node = result.getValue("req_0").jsonObject
        check(node.str("code") == "0")
        node.getValue("data").jsonObject.getValue("v_playlist") as JsonArray
      }.getOrElse {
        if (it is kotlinx.coroutines.CancellationException) throw it
        request("https://c.y.qq.com/rsc/fcgi-bin/fcg_user_created_diss",
          mapOf("hostuin" to uin, "sin" to "0", "size" to "200")).getValue("disslist") as JsonArray
      }
      val lists = primary.filterIsInstance<JsonObject>().mapNotNull { playlist(it) }.toMutableList()
      if (lists.none { it.playlist?.specialType == 5 }) {
        val liked = runCatching {
          val profile = request(PROFILE_URL, mapOf("userid" to uin, "cid" to "205360838", "reqfrom" to "1", "reqtype" to "0"))
          (profile["mymusic"] as? JsonArray)?.firstOrNull() as? JsonObject
        }.getOrElse { if (lists.isEmpty()) throw it else null }
        liked?.let { playlist(it, true) }?.let { lists.add(0, it) }
      }
      return@withContext lists.sortedByDescending { it.playlist?.specialType }.distinctBy { it.sourceId }
    }

    val artist = kind == SearchKind.ARTIST
    val album = kind == SearchKind.ALBUM
    val entries = linkedMapOf<String, SearchEntry>()
    val hostUin = if (artist) encryptedUser() else uin
    val size = 30
    for (page in 1..100) {
      kotlinx.coroutines.currentCoroutineContext().ensureActive()
      val start = (page - 1) * size
      val data = if (artist) {
        val node = postMusicu(mapOf("req_0" to buildJsonObject {
          put("module","music.concern.RelationList")
          put("method","GetFollowSingerList")
          put("param",buildJsonObject { put("HostUin",hostUin); put("From",start); put("Size",size) })
        }), cookie = cookie, extraComm = mapOf("ct" to JsonPrimitive(24), "cv" to JsonPrimitive(0))).getValue("req_0").jsonObject
        check(node.str("code") == "0")
        node.getValue("data").jsonObject
      }
      else request("https://c.y.qq.com/fav/fcgi-bin/fcg_get_profile_order_asset.fcg",
        mapOf("userid" to uin, "ct" to "20", "cid" to "205360956", "reqtype" to if (album) "2" else "3",
          "sin" to "$start", "ein" to (start + size - 1).toString()))
      val total = data.firstField("Total","totalalbum","totaldiss","num","total").toIntOrNull()
      val list = data[if (artist) "List" else if (album) "albumlist" else "cdlist"] as? JsonArray
        ?: if (total == 0) break else error("收藏数据格式异常")
      val before = entries.size
      for (item in list.filterIsInstance<JsonObject>()) {
        val row = if (kind == SearchKind.PLAYLIST) playlist(item) ?: continue else {
          val mid = if (artist) item.firstField("MID","singer_mid","singermid","mid","singerMid")
            else item.firstField("album_mid","albummid","mid","albumMid")
          val title = if (artist) item.firstField("Name","singer_name","singername","name","singerName")
            else item.firstField("album_name","albumname","name","albumName")
          if (mid.isBlank() || title.isBlank()) continue
          SearchEntry(kind = kind, id = syntheticSourceId(MusicPlatform.QQ, if (artist) "ar:$mid" else "al:$mid"),
            title = title, subtitle = if (artist) "QQ 音乐" else item.firstField("singername","singer_name","singerName"),
            image = if (artist) artistCoverUrl(mid) else coverUrl(mid), platform = MusicPlatform.QQ, sourceId = mid)
        }
        entries[row.sourceId] = row.copy(inLibrary = true)
      }
      check(list.isEmpty() || entries.isNotEmpty())
      if (entries.size == before || (total != null && start + list.size >= total) || (total == null && list.size < size)) break
    }
    entries.values.toList()
  }

  private suspend fun playlistSongs(page: JsonArray): List<Track> {
    val items = page.filterIsInstance<JsonObject>()
    val missing = items.filter { it.str("mid").isBlank() && it.str("id").toLongOrNull() != null }
    if (missing.isEmpty()) return items.mapNotNull(::mapTrack)
    val recovered = try {
      val node = postMusicu(mapOf("req_0" to buildJsonObject {
        put("module", "music.trackInfo.UniformRuleCtrl")
        put("method", "CgiGetTrackInfo")
        put("param", buildJsonObject {
          put("ctx", 0)
          put("client", 1)
          put("ids", buildJsonArray { missing.forEach { add(JsonPrimitive(it.str("id").toLong())) } })
          put("types", buildJsonArray { missing.forEach { add(JsonPrimitive(it.str("type").toIntOrNull() ?: 0)) } })
          put("modify_stamp", buildJsonArray { missing.forEach { add(JsonPrimitive(0)) } })
        })
      })).getValue("req_0").jsonObject
      val rows = (node.getValue("data").jsonObject["tracks"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
      rows.associateBy { it.str("id") }
    } catch (e: kotlinx.coroutines.CancellationException) {
      throw e
    } catch (_: Exception) {
      emptyMap()
    }
    return items.mapNotNull { mapTrack(it) ?: mapTrack(recovered[it.str("id")]) }
  }

  suspend fun getPlaylistDetail(disstidRaw: String, liked: Boolean = false): Playlist {
    val tid = disstidRaw.toLongOrNull() ?: return legacyPlaylist(disstidRaw)
    return try {
      try {
        musicuPlaylist(tid, liked, false)
      } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
      } catch (_: Exception) {
        musicuPlaylist(tid, liked, true)
      }
    } catch (e: kotlinx.coroutines.CancellationException) {
      throw e
    } catch (_: Exception) {
      legacyPlaylist(disstidRaw)
    }
  }

  private suspend fun playlistPage(tid: Long, liked: Boolean, uniform: Boolean, host: String, offset: Int): JsonObject {
    val response = postMusicu(mapOf("req_1" to buildJsonObject {
      put("module", if (uniform) "music.srfDissInfo.aiDissInfo" else "music.srfDissInfo.DissInfo")
      put("method", if (uniform) "uniform_get_Dissinfo" else "CgiGetDiss")
      put("param", buildJsonObject {
        put("disstid", if (host.isNotEmpty()) 0L else tid)
        put("enc_host_uin", host)
        if (uniform) {
          put("tag", 1)
          put("userinfo", 1)
        } else {
          put("dirid", if (liked) 201 else 0)
          put("tag", true)
          put("userinfo", true)
          put("orderlist", true)
        }
        put("song_begin", offset); put("song_num", 100)
      })
    }), extraComm = mapOf("ct" to JsonPrimitive(24), "cv" to JsonPrimitive(0)))
    val node = response.getValue("req_1").jsonObject
    check(node.str("code") == "0")
    return node.getValue("data").jsonObject
  }

  private suspend fun musicuPlaylist(tid: Long, liked: Boolean, uniform: Boolean): Playlist = withContext(Dispatchers.IO) {
    val host = if (liked && !uniform) encryptedUser() else ""
    val tracks = mutableListOf<Track>()
    var info: JsonObject? = null
    var total = 0
    var offset = 0
    do {
      val data = playlistPage(tid, liked, uniform, host, offset)
      if (info == null) {
        info = data.getValue("dirinfo").jsonObject
        total = data.str("total_song_num").toIntOrNull()?.takeIf { it > 0 }
          ?: info.firstField("songnum","song_num","songNum").toIntOrNull() ?: 0
      }
      val page = data.getValue("songlist") as JsonArray
      if (page.isEmpty()) break

      val songs = playlistSongs(page)
      if (tracks.isNotEmpty() && tracks.take(songs.size) == songs && songs.isNotEmpty()) break
      tracks.addAll(songs)
      offset = nextPlaylistOffset(offset, total, data.str("hasmore")) ?: break
    } while (offset < 10000)
    val dir = checkNotNull(info)
    check(tracks.isNotEmpty() || total == 0)
    Playlist(id = syntheticSourceId(MusicPlatform.QQ, "pl:$tid"), name = dir.firstField("title","dissname").ifBlank { "QQ 歌单" },
      coverUrl = normalizeAvatar(dir.firstField("picurl","logo")).ifBlank { tracks.firstOrNull()?.album?.picUrl.orEmpty() },
      description = listOfNotNull(dir.str("desc").takeIf { it.isNotBlank() },
        if (total > tracks.size) "QQ 音乐标记 $total 首，已读取 ${tracks.size} 首，其余条目暂不可用" else null).joinToString("\n"),
      trackCount = tracks.size, tracks = tracks, specialType = if (liked) 5 else 0,
      creator = PlaylistCreator(nickname = (dir["creator"] as? JsonObject)?.str("nick").orEmpty()
        .ifBlank { if (liked) accountStore.qqAccount.value?.nickname.orEmpty() else "" }),
      platform = MusicPlatform.QQ, sourceId = tid.toString(),
      qqDirId = dir.firstField("dirid", "dirId").toLongOrNull() ?: if (liked) 201L else 0L)
  }

  private suspend fun legacyPlaylist(disstid: String): Playlist = withContext(Dispatchers.IO) {
    val qs = encodeQuery(
      mapOf(
        "type" to "1",
        "json" to "1",
        "utf8" to "1",
        "onlysong" to "0",
        "new_format" to "1",
        "disstid" to disstid,
        "format" to "json",
        "inCharset" to "utf8",
        "outCharset" to "utf-8",
      ),
    )
    val reqBuilder = Request.Builder().url("$DISS_URL?$qs")
    buildRequestHeaders(extra = mapOf("Referer" to "https://y.qq.com/n/ryqq/playlist/$disstid"))
      .forEach { (k, v) -> reqBuilder.header(k, v) }
    client.newCall(reqBuilder.build()).execute().use { res ->
      if (!res.isSuccessful) error("获取 QQ 歌单失败: HTTP ${res.code}")
      val obj = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
      val cd = (obj["cdlist"] as? JsonArray)?.firstOrNull() as? JsonObject
        ?: error("QQ 歌单不存在或无权访问")
      val songs = (cd["songlist"] as? JsonArray).orEmpty().mapNotNull { mapTrack(it as? JsonObject) }
      val resolvedId = cd.str("disstid").ifBlank { disstid }
      Playlist(
        id = syntheticSourceId(MusicPlatform.QQ, "pl:$resolvedId"),
        name = cd.str("dissname").ifBlank { "QQ 歌单" },
        coverUrl = normalizeAvatar(cd.str("logo")),
        description = cd.str("desc").replace(Regex("<[^>]+>"), " ").trim(),
        playCount = cd["visitnum"]?.jsonPrimitive?.longOrNull?.toDouble() ?: 0.0,
        trackCount = songs.size,
        creator = PlaylistCreator(nickname = cd.str("nickname")),
        tracks = songs,
        platform = MusicPlatform.QQ,
        sourceId = resolvedId,
      )
    }
  }

  suspend fun getAlbumDetail(albumMid: String, fallbackEntry: SearchEntry): CatalogProfile {
    val data = postMusicu(
      payload = mapOf(
        "req" to buildJsonObject {
          put("module", "music.musichallAlbum.AlbumSongList")
          put("method", "GetAlbumSongList")
          put(
            "param",
            buildJsonObject {
              put("albumMid", albumMid)
              put("begin", 0)
              put("num", 100)
              put("order", 2)
            },
          )
        },
      ),
    )
    val node = data["req"]?.jsonObject?.get("data") as? JsonObject
    val raw = node?.get("songList") as? JsonArray ?: JsonArray(emptyList())
    val tracks = raw.mapNotNull { mapTrack((it as? JsonObject)?.get("songInfo") as? JsonObject) }
    val first = tracks.firstOrNull()
    val basic = runCatching {
      readMusic("music.musichallAlbum.AlbumInfoServer","GetAlbumDetail",buildJsonObject { put("albumMId",albumMid) })["basicInfo"] as? JsonObject
    }.getOrNull()
    val resolvedEntry = fallbackEntry.copy(
      title = first?.album?.name?.ifBlank { fallbackEntry.title } ?: fallbackEntry.title,
      subtitle = first?.artistNames()?.ifBlank { fallbackEntry.subtitle } ?: fallbackEntry.subtitle,
      image = coverUrl(albumMid).ifBlank { fallbackEntry.image },
    )
    return CatalogProfile(
      entry = resolvedEntry,
      bio = basic?.str("desc").orEmpty(),
      songs = tracks,
      creators = first?.artists.orEmpty(),
      saved = fallbackEntry.inLibrary,
      qqAlbumId = basic?.firstField("id","albumID","albumId")?.toLongOrNull()?.takeIf { it > 0 }
        ?: ((raw.firstOrNull() as? JsonObject)?.get("songInfo")?.jsonObject?.get("album") as? JsonObject)?.str("id")?.toLongOrNull() ?: 0,
      published = runCatching { java.time.LocalDate.parse(basic?.str("publishDate")).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrDefault(0L),
      accountId = 0L,
    )
  }

  suspend fun getArtistDetail(singerMid: String, fallbackEntry: SearchEntry, latest: Boolean = false): CatalogProfile {
    val data = postMusicu(
      payload = mapOf(
        "req" to buildJsonObject {
          put("module", "musichall.song_list_server")
          put("method", "GetSingerSongList")
          put(
            "param",
            buildJsonObject {
              put("singerMid", singerMid)
              put("order", if (latest) 0 else 1)
              put("number", 50)
              put("begin", 0)
            },
          )
        },
      ),
    )
    val node = data["req"]?.jsonObject?.get("data") as? JsonObject
    val raw = node?.get("songList") as? JsonArray ?: JsonArray(emptyList())
    val tracks = raw.mapNotNull { mapTrack((it as? JsonObject)?.get("songInfo") as? JsonObject) }
    val bio = if (latest) "" else runCatching {
      val entry = readMusic("music.musichallSinger.SingerInfoInter","GetSingerDetail", buildJsonObject {
        put("singer_mids",buildJsonArray { add(JsonPrimitive(singerMid)) }); put("ex_singer",true)
      }).objects("singer_list").firstOrNull()
      (entry?.get("ex_info") as? JsonObject)?.str("desc").orEmpty()
    }.getOrDefault("")
    val resolvedName = fallbackEntry.title.ifBlank { tracks.firstOrNull()?.artists?.firstOrNull()?.name.orEmpty() }
    return CatalogProfile(
      entry = fallbackEntry.copy(title = resolvedName, image = artistCoverUrl(singerMid).ifBlank { fallbackEntry.image }),
      bio = bio,
      songs = tracks,
      creators = emptyList(),
      saved = false,
      published = 0L,
      accountId = 0L,
    )
  }

  private fun JsonObject.str(key: String): String =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString || it.content != "null" }?.content?.trim().orEmpty()

  companion object {
    internal fun normalizeQqLyricText(raw: String): String {
      if (raw.isBlank()) return ""
      val extracted = Regex("""LyricContent="([^"]*)"""").find(raw)?.groupValues?.get(1) ?: raw
      val unescaped = extracted
        .replace("&#10;", "\n")
        .replace("&#13;", "")
        .replace("&apos;", "'")
        .replace("&#39;", "'")
        .replace("&quot;", "\"")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")
      val qrcLine = Regex("""^\[(\d+),(\d+)](.*)$""")
      val qrcWordTiming = Regex("""\(\d+,\d+(?:,\d+)?\)""")
      return unescaped.lineSequence().map { line ->
        val m = qrcLine.matchEntire(line.trim())
        if (m != null) {
          val startMs = m.groupValues[1].toLongOrNull() ?: 0L
          val min = startMs / 60_000L
          val sec = (startMs % 60_000L) / 1000L
          val cs = (startMs % 1000L) / 10L
          val cleaned = m.groupValues[3].replace(qrcWordTiming, "").trim()
          "[%02d:%02d.%02d]%s".format(java.util.Locale.ROOT, min, sec, cs, cleaned)
        } else {
          line
        }
      }.joinToString("\n")
    }

    internal fun likeRecords(page: JsonObject): List<Long> = buildList {
      for (field in listOf("songlist", "filtered_song", "invalid_song")) {
        for (item in (page[field] as? JsonArray).orEmpty()) {
          val row = item as? JsonObject
          val id = (row?.get("id") ?: row?.get("songid") ?: item) as? JsonPrimitive
          id?.longOrNull?.takeIf { it > 0 }?.let(::add)
        }
      }
    }

    internal fun checkLikeResponse(result: JsonObject) {
      val node = result["req_0"] as? JsonObject
      val data = node?.get("data") as? JsonObject
      val codes = listOf(result["code"], node?.get("code"), node?.get("subcode"),
        data?.get("code"), data?.get("retcode"), data?.get("retCode"))
      val failure = codes.filterNotNull().firstOrNull { (it as? JsonPrimitive)?.content != "0" }
      check(failure == null && node?.get("code") != null && data != null) {
        "QQ 音乐未接受收藏操作（${(failure as? JsonPrimitive)?.longOrNull ?: "响应不完整"}）"
      }
    }

    internal fun streamUrls(servers: List<String>, path: String): List<String> {
      if (path.isBlank()) return emptyList()
      val bases = servers.ifEmpty { listOf("https://isure.stream.qqmusic.qq.com/") }
      val urls = if ("://" in path) listOf(path) else bases.map { it.trimEnd('/') + "/" + path.trimStart('/') }
      return urls.map { it.replaceFirst(Regex("^http://"), "https://") }.filter {
        val host = runCatching { java.net.URI(it).host }.getOrNull()
        it.startsWith("https://") && host != null && (host.endsWith(".qq.com") || host.endsWith(".qqmusic.com"))
      }.distinct()
    }

    internal fun playlistTitle(name: String, liked: Boolean): String? =
      if (liked) "我喜欢的音乐" else name.takeIf { it.isNotBlank() }

    // QQ can omit unavailable records. Advance by the requested window, never by mapped rows.
    internal fun nextPlaylistOffset(offset: Int, total: Int, more: String): Int? {
      if (more == "0" || more == "false") return null
      return (offset + 100).takeIf { it < total || more == "1" || more == "true" }
    }

    const val QQ_MOBILE_OAUTH_URL =
      "https://graph.qq.com/oauth2.0/authorize?response_type=code&client_id=100497308&redirect_uri=https%3A%2F%2Fy.qq.com%2Fportal%2Fwx_redirect.html%3Flogin_type%3D1%26surl%3Dhttps%3A%2F%2Fy.qq.com%2F&scope=get_user_info,get_app_friends&display=mobile&which=Login"
    const val QQ_MOBILE_PASSWORD_URL = QQ_MOBILE_OAUTH_URL
    internal fun decodeQrFromPixels(pixels: IntArray, width: Int, height: Int): String = runCatching {
      val source = RGBLuminanceSource(width, height, pixels)
      MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source))).text.orEmpty().trim()
    }.getOrDefault("")

    internal fun extractOAuthCodeFromRedirect(rawUrl: String, state: String? = null) =
      QqLoginProtocol.redirect(rawUrl, state)

    const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    internal fun cleanNumericQQ(uin: String): String =
      uin.trim().replaceFirst(Regex("^[oO]+"), "").replaceFirst(Regex("^0+"), "")

    internal fun hash33Seed(str: String, seed: Int): Int {
      var h = seed
      for (ch in str) {
        h = (h * 33 + ch.code) and 0x7fffffff
      }
      return h
    }
    private const val MUSICU_URL = "https://u.y.qq.com/cgi-bin/musicu.fcg"
    private const val STREAM_URL = "https://u6.y.qq.com/cgi-bin/musics.fcg"
    private const val LYRIC_URL = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg"
    private const val DISS_URL = "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_bydissid.fcg"
    private const val PROFILE_URL = "https://c.y.qq.com/rsc/fcgi-bin/fcg_get_profile_homepage.fcg"
    private const val WX_APPID = "wx48db31d50e334801"
    private const val WX_REDIRECT_URI = "https://y.qq.com/portal/wx_redirect.html?login_type=2&surl=https://y.qq.com/"
    private const val WX_CONNECT_URL = "https://open.weixin.qq.com/connect/qrconnect"
    private const val WX_POLL_URL = "https://lp.open.weixin.qq.com/connect/l/qrconnect"
    private const val QQ_APPID = "100497308"
    private const val QQ_PTLOGIN_HOST = "https://xui.ptlogin2.qq.com"
    private const val QQ_CHECK_SIG_HOST = "ssl.ptlogin2.graph.qq.com"
    private const val QQ_LOGIN_JUMP_URL = "https://graph.qq.com/oauth2.0/login_jump"
    private const val QQ_AUTHORIZE_URL = "https://graph.qq.com/oauth2.0/authorize"
    private const val QQ_REDIRECT_URL = "https://y.qq.com/portal/wx_redirect.html"
  }
}
