package com.cloudy.player.data.bilibili

import com.cloudy.player.data.multi.MultiAccountStore
import com.cloudy.player.data.multi.PlatformAccount
import com.cloudy.player.data.netease.Album
import com.cloudy.player.data.netease.Artist
import com.cloudy.player.data.netease.AudioQuality
import com.cloudy.player.data.netease.LyricTexts
import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.data.netease.Playlist
import com.cloudy.player.data.netease.PlaylistCreator
import com.cloudy.player.data.netease.QrLoginState
import com.cloudy.player.data.netease.SearchKind
import com.cloudy.player.data.netease.SearchPage
import com.cloudy.player.data.netease.SongStream
import com.cloudy.player.data.netease.Track
import com.cloudy.player.data.netease.syntheticSourceId
import com.cloudy.player.data.qq.PlatformQrPollResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.floor

data class BiliQrSession(
  val qrcodeKey: String,
  val qrUrl: String,
)

data class BiliGeetestChallenge(
  val token: String,
  val gt: String,
  val challenge: String,
)

data class BiliGeetestResult(
  val token: String,
  val challenge: String,
  val validate: String,
  val seccode: String,
)

data class BilibiliLibraryData(
  val watchLaterCount: Int = 0,
  val watchLaterCover: String = "",
  val historyCover: String = "",
  val createdFolders: List<Playlist> = emptyList(),
  val collectedFolders: List<Playlist> = emptyList(),
) {
  fun watchLaterPlaylist(ownerNick: String = ""): Playlist = Playlist(
    id = syntheticSourceId(MusicPlatform.BILIBILI, "special:toview"),
    name = "稍后再看",
    coverUrl = watchLaterCover,
    description = "哔哩哔哩稍后再看列表（与 B 站账号实时同步）",
    trackCount = watchLaterCount,
    updateFrequency = "B站 · 稍后再看",
    creator = PlaylistCreator(nickname = ownerNick.ifBlank { "哔哩哔哩" }),
    platform = MusicPlatform.BILIBILI,
    sourceId = SOURCE_TOVIEW,
  )

  fun historyPlaylist(ownerNick: String = ""): Playlist = Playlist(
    id = syntheticSourceId(MusicPlatform.BILIBILI, "special:history"),
    name = "历史记录",
    coverUrl = historyCover,
    description = "哔哩哔哩最近播放与观看历史记录",
    updateFrequency = "B站 · 历史记录",
    creator = PlaylistCreator(nickname = ownerNick.ifBlank { "哔哩哔哩" }),
    platform = MusicPlatform.BILIBILI,
    sourceId = SOURCE_HISTORY,
  )

  companion object {
    const val SOURCE_TOVIEW = "toview"
    const val SOURCE_HISTORY = "history"
  }
}

/**
 * Native Kotlin Bilibili Music integration combining `cloudy-upstream-plugin-bilibili` v1.2.0
 * and `wood3n/biu`:
 * - Auth: App QR login, WebView login, SESSDATA Cookie import, `/x/web-interface/nav` VIP/Level check
 * - Anti-risk: `bili_ticket` (HMAC-SHA256 GenWebTicket) + `buvid3`/`buvid4` + WBI signing w/ retry
 * - Library (from `wood3n/biu`): Created favorite folders (with covers), Collected folders & video seasons,
 *   Watch Later (`/x/v2/history/toview/web`), History (`/x/web-interface/history/search` + cursor fallback),
 *   and adding videos to Bilibili created favorite folders (`/x/v3/fav/resource/deal`)
 * - Playback: Video DASH FLAC/192K/64K streams, native Bilibili audio (`auid` `/audio/music-service-c/url`),
 *   and CC subtitle LRC conversion.
 */
class BilibiliMusicApi(private val accountStore: MultiAccountStore) {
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

  @Volatile private var wbiMixinKey: String = ""
  @Volatile private var wbiExpiresAt: Long = 0L
  @Volatile private var buvidCookie: String = ""
  @Volatile private var buvidExpiresAt: Long = 0L
  @Volatile private var biliTicket: String = ""
  @Volatile private var biliTicketExpiresAt: Long = 0L

  private fun currentCookie(): String = accountStore.bilibiliAccount.value?.cookie.orEmpty()

  private fun buildHeaders(cookie: String): Map<String, String> = buildMap {
    put("Referer", "https://www.bilibili.com/")
    put("Origin", "https://www.bilibili.com")
    put("User-Agent", UA)
    if (cookie.isNotBlank()) put("Cookie", cookie)
  }

  private fun normalizeImage(raw: String): String {
    val s = raw.trim()
    return when {
      s.isEmpty() -> ""
      s.startsWith("//") -> "https:$s"
      s.startsWith("http://") -> "https://${s.removePrefix("http://")}"
      else -> s
    }
  }

  private fun stripHtmlTags(raw: String): String = Companion.stripHtmlTags(raw)
  private fun parseDurationToMs(raw: String): Long = Companion.parseDurationToMs(raw)
  private fun deriveMixinKey(imgUrl: String, subUrl: String): String = Companion.deriveMixinKey(imgUrl, subUrl)

  private fun encodeQuery(params: Map<String, String>): String =
    params.entries.joinToString("&") { (k, v) ->
      "${urlEncodeRfc3986(k)}=${urlEncodeRfc3986(v)}"
    }

  private fun urlEncodeRfc3986(s: String): String =
    URLEncoder.encode(s, "UTF-8").replace("+", "%20").replace("%7E", "~")

  private fun md5Hex(input: String): String {
    val bytes = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
    return bytes.joinToString("") { "%02x".format(it) }
  }

  // ---------------- Anti-risk: bili_ticket, buvid3/4 & WBI Signing ----------------

  private suspend fun ensureBiliTicket(csrf: String): String = withContext(Dispatchers.IO) {
    val now = System.currentTimeMillis()
    if (biliTicket.isNotBlank() && now < biliTicketExpiresAt) return@withContext biliTicket
    runCatching {
      val ts = now / 1000L
      val hexsign = computeBiliTicketHexSign(ts)
      val qs = encodeQuery(
        mapOf(
          "key_id" to "ec02",
          "hexsign" to hexsign,
          "context[ts]" to ts.toString(),
          "csrf" to csrf,
        ),
      )
      val req = Request.Builder()
        .url("$BILI_API/bapis/bilibili.api.ticket.v1.Ticket/GenWebTicket?$qs")
        .header("User-Agent", UA)
        .header("Referer", "https://www.bilibili.com/")
        .post(ByteArray(0).toRequestBody(null))
        .build()
      client.newCall(req).execute().use { res ->
        if (!res.isSuccessful) return@use ""
        val obj = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
        val d = obj["data"] as? JsonObject ?: return@use ""
        val ticket = d.str("ticket")
        val ttlSec = d["ttl"]?.jsonPrimitive?.longOrNull ?: 259200L
        // Also opportunistically refresh WBI keys if returned in nav block
        val nav = d["nav"] as? JsonObject
        val img = nav?.str("img").orEmpty()
        val sub = nav?.str("sub").orEmpty()
        if (img.isNotBlank() && sub.isNotBlank()) {
          val mixin = deriveMixinKey(img, sub)
          if (mixin.isNotBlank()) {
            wbiMixinKey = mixin
            wbiExpiresAt = System.currentTimeMillis() + 10L * 60_000L
          }
        }
        if (ticket.isNotBlank()) {
          biliTicket = ticket
          biliTicketExpiresAt = System.currentTimeMillis() + (ttlSec - 600L).coerceAtLeast(3600L) * 1000L
        }
        ticket
      }
    }.getOrDefault("")
  }

  private suspend fun ensureBuvid(): String = withContext(Dispatchers.IO) {
    val now = System.currentTimeMillis()
    if (buvidCookie.isNotBlank() && now < buvidExpiresAt) return@withContext buvidCookie
    runCatching {
      val req = Request.Builder().url("$BILI_API/x/frontend/finger/spi")
      buildHeaders("").forEach { (k, v) -> req.header(k, v) }
      client.newCall(req.build()).execute().use { res ->
        if (!res.isSuccessful) return@use ""
        val d = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject["data"] as? JsonObject
        val parts = buildList {
          d?.str("b_3")?.takeIf { it.isNotBlank() }?.let { add("buvid3=$it") }
          d?.str("b_4")?.takeIf { it.isNotBlank() }?.let { add("buvid4=$it") }
        }
        val ck = parts.joinToString("; ")
        if (ck.isNotBlank()) {
          buvidCookie = ck
          buvidExpiresAt = System.currentTimeMillis() + 30L * 60_000L
        }
        ck
      }
    }.getOrDefault("")
  }

  private suspend fun effectiveCookieWithTicket(userCookie: String): String {
    var ck = userCookie.ifBlank { ensureBuvid() }
    if (!ck.contains("buvid3=")) {
      val bv = ensureBuvid()
      if (bv.isNotBlank()) ck = mergeCookies(ck, bv)
    }
    if (!ck.contains("bili_ticket=")) {
      val csrf = MultiAccountStore.parseCookieField(ck, "bili_jct")
      val ticket = ensureBiliTicket(csrf)
      if (ticket.isNotBlank()) ck = mergeCookies(ck, "bili_ticket=$ticket")
    }
    return ck
  }

  private suspend fun getMixinKey(cookie: String, forceRefresh: Boolean): String = withContext(Dispatchers.IO) {
    val now = System.currentTimeMillis()
    if (!forceRefresh && wbiMixinKey.isNotBlank() && now < wbiExpiresAt) return@withContext wbiMixinKey
    val effectiveCookie = effectiveCookieWithTicket(cookie)
    val req = Request.Builder().url("$BILI_API/x/web-interface/nav")
    buildHeaders(effectiveCookie).forEach { (k, v) -> req.header(k, v) }
    client.newCall(req.build()).execute().use { res ->
      if (!res.isSuccessful) error("获取 B 站 WBI 密钥失败: HTTP ${res.code}")
      val obj = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
      val wbiImg = obj["data"]?.jsonObject?.get("wbi_img") as? JsonObject
      val mixin = deriveMixinKey(wbiImg?.str("img_url").orEmpty(), wbiImg?.str("sub_url").orEmpty())
      if (mixin.isBlank()) error("B 站未返回有效 WBI 参数")
      wbiMixinKey = mixin
      wbiExpiresAt = System.currentTimeMillis() + 10L * 60_000L
      mixin
    }
  }

  private suspend fun signWbiQuery(params: Map<String, String>, cookie: String, forceRefresh: Boolean): String {
    val mixinKey = getMixinKey(cookie, forceRefresh)
    val signed = params.toMutableMap().apply {
      put("wts", (System.currentTimeMillis() / 1000L).toString())
    }
    val qs = signed.keys.sorted().joinToString("&") { k ->
      val cleanVal = signed.getValue(k).replace(Regex("[!'()*]"), "")
      "${urlEncodeRfc3986(k)}=${urlEncodeRfc3986(cleanVal)}"
    }
    val wRid = md5Hex(qs + mixinKey).lowercase(Locale.ROOT)
    return "$qs&w_rid=$wRid"
  }

  private suspend fun biliGet(path: String, params: Map<String, String>, useWbi: Boolean): JsonObject =
    withContext(Dispatchers.IO) {
      val userCookie = currentCookie()
      var effectiveCookie = effectiveCookieWithTicket(userCookie)
      var qs = if (useWbi) signWbiQuery(params, effectiveCookie, forceRefresh = false) else encodeQuery(params)
      var (statusCode, parsed) = executeGet(path, qs, effectiveCookie)
      val apiCode = parsed?.get("code")?.jsonPrimitive?.intOrNull
      val blocked = statusCode == 412 || apiCode == -352 || apiCode == -412 || apiCode == -403
      if (useWbi && blocked) {
        wbiMixinKey = ""
        wbiExpiresAt = 0L
        biliTicket = ""
        biliTicketExpiresAt = 0L
        if (userCookie.isBlank()) {
          buvidCookie = ""
          buvidExpiresAt = 0L
        }
        effectiveCookie = effectiveCookieWithTicket(userCookie)
        qs = signWbiQuery(params, effectiveCookie, forceRefresh = true)
        val retry = executeGet(path, qs, effectiveCookie)
        statusCode = retry.first
        parsed = retry.second
      }
      if (statusCode !in 200..299 || parsed == null) error("B 站接口 HTTP $statusCode")
      parsed
    }

  private fun executeGet(path: String, qs: String, cookie: String): Pair<Int, JsonObject?> {
    val url = if (qs.isNotBlank()) "$BILI_API$path?$qs" else "$BILI_API$path"
    val req = Request.Builder().url(url)
    buildHeaders(cookie).forEach { (k, v) -> req.header(k, v) }
    return client.newCall(req.build()).execute().use { res ->
      val bodyText = res.body?.string().orEmpty()
      val obj = if (res.isSuccessful && bodyText.isNotBlank()) {
        runCatching { json.parseToJsonElement(bodyText).jsonObject }.getOrNull()
      } else null
      res.code to obj
    }
  }

  // ---------------- Account, App Jump, SMS & RSA Password Login ----------------

  suspend fun getLoginCaptcha(source: String = "main_web"): BiliGeetestChallenge = withContext(Dispatchers.IO) {
    val req = Request.Builder().url("$PASSPORT_API/x/passport-login/captcha?source=${urlEncodeRfc3986(source)}")
    buildHeaders(effectiveCookieWithTicket("")).forEach { (k, v) -> req.header(k, v) }
    client.newCall(req.build()).execute().use { res ->
      if (!res.isSuccessful) error("获取 B 站人机校验失败: HTTP ${res.code}")
      val obj = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
      if ((obj["code"]?.jsonPrimitive?.intOrNull ?: -1) != 0) {
        error(obj.str("message").ifBlank { "获取 B 站人机校验失败" })
      }
      val d = obj["data"] as? JsonObject ?: error("人机校验参数为空")
      val geetest = d["geetest"] as? JsonObject ?: error("缺少极验参数")
      val token = d.str("token")
      val gt = geetest.str("gt")
      val challenge = geetest.str("challenge")
      if (token.isBlank() || gt.isBlank() || challenge.isBlank()) error("极验参数不完整")
      BiliGeetestChallenge(token = token, gt = gt, challenge = challenge)
    }
  }

  /**
   * Sends a Bilibili SMS login code (`POST /x/passport-login/web/sms/send`, ported from `wood3n/biu`),
   * returning `captcha_key` required for `loginWithSms`.
   */
  suspend fun sendSmsCode(
    phone: String,
    countryCode: String = "86",
    geetest: BiliGeetestResult,
  ): String = withContext(Dispatchers.IO) {
    val cleanTel = phone.trim().filter(Char::isDigit)
    val cleanCid = countryCode.trim().removePrefix("+").filter(Char::isDigit).ifBlank { "86" }
    require(cleanTel.length >= 5) { "请输入正确的手机号" }
    val form = FormBody.Builder()
      .add("cid", cleanCid)
      .add("tel", cleanTel)
      .add("source", "main_web")
      .add("token", geetest.token)
      .add("challenge", geetest.challenge)
      .add("validate", geetest.validate)
      .add("seccode", geetest.seccode)
      .build()
    val req = Request.Builder()
      .url("$PASSPORT_API/x/passport-login/web/sms/send")
      .post(form)
    buildHeaders(effectiveCookieWithTicket("")).forEach { (k, v) -> req.header(k, v) }
    client.newCall(req.build()).execute().use { res ->
      if (!res.isSuccessful) error("发送 B 站验证码失败: HTTP ${res.code}")
      val obj = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
      val code = obj["code"]?.jsonPrimitive?.intOrNull ?: -1
      if (code != 0) error(obj.str("message").ifBlank { "发送短信验证码失败 ($code)" })
      val key = (obj["data"] as? JsonObject)?.str("captcha_key").orEmpty()
      if (key.isBlank()) error("B 站未返回短信校验令牌")
      key
    }
  }

  /**
   * Completes Bilibili phone SMS login (`POST /x/passport-login/web/login/sms`, ported from `wood3n/biu`).
   */
  suspend fun loginWithSms(
    phone: String,
    smsCode: String,
    captchaKey: String,
    countryCode: String = "86",
  ): PlatformAccount = withContext(Dispatchers.IO) {
    val cleanTel = phone.trim().filter(Char::isDigit)
    val cleanCode = smsCode.trim().filter(Char::isDigit)
    val cleanCid = countryCode.trim().removePrefix("+").filter(Char::isDigit).ifBlank { "86" }
    require(cleanTel.length >= 5) { "请输入正确的手机号" }
    require(cleanCode.length >= 4) { "请输入收到的短信验证码" }
    require(captchaKey.isNotBlank()) { "请先获取短信验证码" }

    val form = FormBody.Builder()
      .add("cid", cleanCid)
      .add("tel", cleanTel)
      .add("code", cleanCode)
      .add("source", "main_web")
      .add("captcha_key", captchaKey)
      .add("go_url", "https://www.bilibili.com")
      .add("keep", "true")
      .build()
    val req = Request.Builder()
      .url("$PASSPORT_API/x/passport-login/web/login/sms")
      .post(form)
    buildHeaders(effectiveCookieWithTicket("")).forEach { (k, v) -> req.header(k, v) }
    val merged = client.newCall(req.build()).execute().use { res ->
      if (!res.isSuccessful) error("B 站验证码登录失败: HTTP ${res.code}")
      val obj = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
      val code = obj["code"]?.jsonPrimitive?.intOrNull ?: -1
      if (code != 0) error(obj.str("message").ifBlank { "验证码登录失败 ($code)" })
      val d = obj["data"] as? JsonObject
      val status = d?.get("status")?.jsonPrimitive?.intOrNull ?: 0
      if (status != 0) {
        val hint = d?.str("message").orEmpty().ifBlank { d?.str("hint").orEmpty() }
        error(hint.ifBlank { "触发 B 站安全验证，请改用「App一键」或「网页登录」" })
      }
      val urlCookies = extractBiliCookiesFromUrl(d?.str("url").orEmpty())
      val hdrCookies = extractBiliCookiesFromHeaders(res.headers("Set-Cookie"))
      mergeCookies(urlCookies, hdrCookies)
    }
    if (!merged.contains("SESSDATA=")) error("登录成功但未获取到 SESSDATA，请重试或使用 App 一键登录")
    verifyCookieAndSave(merged, channel = "B站验证码")
  }

  /**
   * Fetches RSA public key & salt hash (`GET /x/passport-login/web/key`, ported from `wood3n/biu`).
   */
  suspend fun getWebPublicKey(): Pair<String, String> = withContext(Dispatchers.IO) {
    val req = Request.Builder().url("$PASSPORT_API/x/passport-login/web/key")
    buildHeaders(effectiveCookieWithTicket("")).forEach { (k, v) -> req.header(k, v) }
    client.newCall(req.build()).execute().use { res ->
      if (!res.isSuccessful) error("获取 B 站登录公钥失败: HTTP ${res.code}")
      val obj = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
      if ((obj["code"]?.jsonPrimitive?.intOrNull ?: -1) != 0) {
        error(obj.str("message").ifBlank { "获取公钥失败" })
      }
      val d = obj["data"] as? JsonObject ?: error("公钥响应为空")
      val hash = d.str("hash")
      val key = d.str("key")
      if (hash.isBlank() || key.isBlank()) error("公钥参数不完整")
      hash to key
    }
  }

  /**
   * Completes Bilibili username/phone + RSA-encrypted password login (`POST /x/passport-login/web/login`,
   * ported from `wood3n/biu`).
   */
  suspend fun loginWithPassword(
    username: String,
    password: String,
    geetest: BiliGeetestResult,
  ): PlatformAccount = withContext(Dispatchers.IO) {
    val cleanUser = username.trim()
    require(cleanUser.isNotEmpty()) { "请输入手机号或邮箱" }
    require(password.isNotEmpty()) { "请输入登录密码" }
    val (hash, pubPem) = getWebPublicKey()
    val encryptedPassword = encryptRsaPassword(pubPem, hash, password)
    val form = FormBody.Builder()
      .add("username", cleanUser)
      .add("password", encryptedPassword)
      .add("keep", "0")
      .add("token", geetest.token)
      .add("challenge", geetest.challenge)
      .add("validate", geetest.validate)
      .add("seccode", geetest.seccode)
      .add("source", "main_web")
      .add("go_url", "https://www.bilibili.com")
      .build()
    val req = Request.Builder()
      .url("$PASSPORT_API/x/passport-login/web/login")
      .post(form)
    buildHeaders(effectiveCookieWithTicket("")).forEach { (k, v) -> req.header(k, v) }
    val merged = client.newCall(req.build()).execute().use { res ->
      if (!res.isSuccessful) error("B 站密码登录失败: HTTP ${res.code}")
      val obj = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
      val code = obj["code"]?.jsonPrimitive?.intOrNull ?: -1
      if (code != 0) error(obj.str("message").ifBlank { "账号或密码错误 ($code)" })
      val d = obj["data"] as? JsonObject
      val status = d?.get("status")?.jsonPrimitive?.intOrNull ?: 0
      if (status != 0) {
        val hint = d?.str("message").orEmpty()
        error(hint.ifBlank { "B 站要求二次安全验证，建议改用「App一键」或「验证码」登录" })
      }
      val urlCookies = extractBiliCookiesFromUrl(d?.str("url").orEmpty())
      val hdrCookies = extractBiliCookiesFromHeaders(res.headers("Set-Cookie"))
      mergeCookies(urlCookies, hdrCookies)
    }
    if (!merged.contains("SESSDATA=")) error("登录成功但未获取到 SESSDATA，请改用 App 一键或网页登录")
    verifyCookieAndSave(merged, channel = "B站密码")
  }

  suspend fun createQr(): BiliQrSession = withContext(Dispatchers.IO) {
    val req = Request.Builder().url("$PASSPORT_API/x/passport-login/web/qrcode/generate")
    buildHeaders("").forEach { (k, v) -> req.header(k, v) }
    client.newCall(req.build()).execute().use { res ->
      if (!res.isSuccessful) error("获取 B 站登录二维码失败: HTTP ${res.code}")
      val obj = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
      val d = obj["data"] as? JsonObject ?: error("B 站二维码接口返回为空")
      val key = d.str("qrcode_key")
      val url = d.str("url")
      if (key.isBlank() || url.isBlank()) error("B 站未返回有效二维码")
      BiliQrSession(qrcodeKey = key, qrUrl = url)
    }
  }

  suspend fun pollQr(qrcodeKey: String): PlatformQrPollResult = withContext(Dispatchers.IO) {
    val qs = encodeQuery(mapOf("qrcode_key" to qrcodeKey, "source" to "main-fe-header"))
    val req = Request.Builder().url("$PASSPORT_API/x/passport-login/web/qrcode/poll?$qs")
    buildHeaders("").forEach { (k, v) -> req.header(k, v) }
    client.newCall(req.build()).execute().use { res ->
      if (!res.isSuccessful) return@withContext PlatformQrPollResult(QrLoginState.WAITING, "等待扫码...")
      val obj = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
      val d = obj["data"] as? JsonObject ?: return@withContext PlatformQrPollResult(QrLoginState.WAITING, "等待扫码...")
      when (d["code"]?.jsonPrimitive?.intOrNull) {
        86038, 86039 -> PlatformQrPollResult(QrLoginState.EXPIRED, "B 站二维码已过期，请点击刷新")
        86090 -> PlatformQrPollResult(QrLoginState.SCANNED, "已扫码，请在 B 站 App 确认登录")
        0 -> {
          val urlCookies = extractBiliCookiesFromUrl(d.str("url"))
          val hdrCookies = extractBiliCookiesFromHeaders(res.headers("Set-Cookie"))
          val merged = mergeCookies(urlCookies, hdrCookies)
          if (merged.isBlank() || !merged.contains("SESSDATA=")) {
            error("扫码成功但未解析到 SESSDATA，请重试或手动导入 Cookie")
          }
          val account = verifyCookieAndSave(merged, channel = "B 站扫码")
          PlatformQrPollResult(QrLoginState.CONFIRMED, "已登录 ${account.nickname}", account = account)
        }
        else -> PlatformQrPollResult(QrLoginState.WAITING, "请使用哔哩哔哩 App 扫码登录")
      }
    }
  }

  suspend fun verifyCookieAndSave(rawCookie: String, channel: String = "Cookie 导入"): PlatformAccount =
    withContext(Dispatchers.IO) {
      val cookie = MultiAccountStore.normalizeCookieString(rawCookie)
      if (!cookie.contains("SESSDATA=", ignoreCase = false)) {
        error("B 站 Cookie 缺少 SESSDATA，请检查后重试")
      }
      val req = Request.Builder().url("$BILI_API/x/web-interface/nav")
      buildHeaders(cookie).forEach { (k, v) -> req.header(k, v) }
      val (mid, uname, face, badgeText) = client.newCall(req.build()).execute().use { res ->
        if (!res.isSuccessful) error("校验 B 站登录态失败: HTTP ${res.code}")
        val obj = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
        val d = obj["data"] as? JsonObject ?: error("B 站账号校验失败")
        val isLogin = d["isLogin"]?.jsonPrimitive?.booleanOrNull == true
        if (!isLogin) error("B 站 Cookie 已失效或未登录")
        val level = (d["level_info"] as? JsonObject)?.get("current_level")?.jsonPrimitive?.intOrNull
        val vipText = (d["vip_label"] as? JsonObject)?.str("text").orEmpty()
        val extraBadge = listOfNotNull(
          channel.takeIf { it.isNotBlank() },
          level?.takeIf { it > 0 }?.let { "Lv.$it" },
          vipText.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
        Quad(
          d["mid"]?.jsonPrimitive?.longOrNull?.toString().orEmpty()
            .ifBlank { MultiAccountStore.parseCookieField(cookie, "DedeUserID") },
          d.str("uname").ifBlank { "B 站用户" },
          normalizeImage(d.str("face")),
          extraBadge,
        )
      }
      val account = PlatformAccount(
        platform = MusicPlatform.BILIBILI,
        accountId = mid.ifBlank { "bili" },
        nickname = uname,
        avatarUrl = face,
        cookie = cookie,
        loginChannel = badgeText,
      )
      accountStore.setBilibiliAccount(account)
      account
    }

  private data class Quad(val mid: String, val uname: String, val face: String, val badge: String)

  suspend fun diagnoseStatus(): String {
    val saved = accountStore.bilibiliAccount.value ?: return "当前未登录哔哩哔哩"
    return runCatching {
      val baseChannel = saved.loginChannel.substringBefore(" · ").ifBlank { "状态校验" }
      val verified = verifyCookieAndSave(saved.cookie, baseChannel)
      val lib = getUserLibraryData()
      val totalFolders = lib.createdFolders.size + lib.collectedFolders.size
      "哔哩哔哩已登录：${verified.nickname}（UID: ${verified.accountId}）· 收藏夹 $totalFolders 个 · 稍后再看 ${lib.watchLaterCount} 项"
    }.getOrElse { "B 站 Cookie 校验未通过：${it.message ?: "可能已过期"}" }
  }

  private fun extractBiliCookiesFromUrl(urlStr: String): String {
    val qIdx = urlStr.indexOf('?')
    if (qIdx < 0) return ""
    val query = urlStr.substring(qIdx + 1).substringBefore('#')
    val wanted = setOf("SESSDATA", "bili_jct", "DedeUserID", "DedeUserID__ckMd5", "sid")
    val pairs = mutableListOf<String>()
    for (seg in query.split('&')) {
      val eq = seg.indexOf('=')
      if (eq <= 0) continue
      val k = runCatching { URLDecoder.decode(seg.substring(0, eq), "UTF-8") }.getOrDefault(seg.substring(0, eq))
      val v = runCatching { URLDecoder.decode(seg.substring(eq + 1), "UTF-8") }.getOrDefault(seg.substring(eq + 1))
      if (k in wanted && v.isNotBlank()) pairs.add("$k=$v")
    }
    return pairs.joinToString("; ")
  }

  private fun extractBiliCookiesFromHeaders(setCookies: List<String>): String {
    if (setCookies.isEmpty()) return ""
    val wanted = setOf("SESSDATA", "bili_jct", "DedeUserID", "DedeUserID__ckMd5", "sid", "buvid3", "buvid4")
    val map = linkedMapOf<String, String>()
    for (line in setCookies) {
      val kv = line.substringBefore(';').trim()
      val eq = kv.indexOf('=')
      if (eq <= 0) continue
      val k = kv.substring(0, eq).trim()
      val v = kv.substring(eq + 1).trim()
      if (k in wanted && v.isNotBlank() && k !in map) map[k] = v
    }
    return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
  }

  private fun mergeCookies(primary: String, secondary: String): String {
    val map = linkedMapOf<String, String>()
    for (source in listOf(secondary, primary)) {
      for (part in source.split(';')) {
        val trimmed = part.trim()
        val eq = trimmed.indexOf('=')
        if (eq <= 0) continue
        val k = trimmed.substring(0, eq).trim()
        val v = trimmed.substring(eq + 1).trim()
        if (v.isNotBlank()) map[k] = v
      }
    }
    return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
  }

  // ---------------- Search, Video/Audio Stream & CC Subtitles ----------------

  suspend fun search(query: String, kind: SearchKind, offset: Int = 0, limit: Int = 20): SearchPage {
    if (kind != SearchKind.SONG) return SearchPage()
    val q = query.trim()
    if (q.isEmpty()) return SearchPage()
    val pageSize = limit.coerceIn(1, 40)
    val page = (offset.coerceAtLeast(0) / pageSize) + 1
    val data = biliGet(
      path = "/x/web-interface/wbi/search/type",
      params = mapOf(
        "search_type" to "video",
        "keyword" to q,
        "page" to page.toString(),
        "page_size" to pageSize.toString(),
      ),
      useWbi = true,
    )
    val d = data["data"] as? JsonObject ?: return SearchPage()
    val result = d["result"] as? JsonArray ?: return SearchPage()
    val songs = result.mapNotNull { el ->
      val item = el as? JsonObject ?: return@mapNotNull null
      val bvid = item.str("bvid")
      if (bvid.isBlank()) return@mapNotNull null
      val author = item.str("author").ifBlank { "UP 主" }
      val mid = item["mid"]?.jsonPrimitive?.longOrNull ?: 0L
      Track(
        id = syntheticSourceId(MusicPlatform.BILIBILI, "bv:$bvid"),
        name = stripHtmlTags(item.str("title").ifBlank { bvid }),
        artists = listOf(Artist(id = if (mid > 0) syntheticSourceId(MusicPlatform.BILIBILI, "up:$mid") else 0L, name = author)),
        album = Album(name = "B 站音频", picUrl = normalizeImage(item.str("pic"))),
        durationMs = parseDurationToMs(item.str("duration")),
        platform = MusicPlatform.BILIBILI,
        sourceId = bvid,
        sourceArtistIds = if (mid > 0) listOf(mid.toString()) else emptyList(),
      )
    }
    val total = d["numResults"]?.jsonPrimitive?.intOrNull ?: (offset + songs.size)
    return SearchPage(songs = songs, total = total)
  }

  private fun parseTrackId(sourceId: String): Pair<String, String> {
    val raw = sourceId.trim()
    val idx = raw.indexOf(':')
    return if (idx >= 0) raw.substring(0, idx) to raw.substring(idx + 1) else raw to ""
  }

  private suspend fun resolveCid(bvid: String, cid: String): String {
    if (cid.isNotBlank() && cid != "0") return cid
    val view = biliGet("/x/web-interface/view", mapOf("bvid" to bvid), useWbi = false)
    val d = view["data"] as? JsonObject
    val resolved = d?.get("cid")?.jsonPrimitive?.longOrNull
      ?: ((d?.get("pages") as? JsonArray)?.firstOrNull() as? JsonObject)?.get("cid")?.jsonPrimitive?.longOrNull
      ?: error("未获取到 B 站视频 cid")
    return resolved.toString()
  }

  private data class AudioCandidate(val url: String, val id: Int, val type: String, val level: String)

  suspend fun getSongStream(sourceId: String, quality: AudioQuality): SongStream {
    val streamHeaders = mapOf(
      "Referer" to "https://www.bilibili.com/",
      "Origin" to "https://www.bilibili.com",
      "User-Agent" to UA,
    )
    // Support Bilibili native audio items (`type == 12`, sourceId = "au:<auid>") ported from wood3n/biu
    if (sourceId.startsWith("au:")) {
      val auid = sourceId.removePrefix("au:").trim()
      if (auid.isBlank()) error("缺少 B 站音频 auid")
      val qCode = when (quality) {
        AudioQuality.STANDARD -> "0"
        AudioQuality.EXHIGH -> "2"
        AudioQuality.LOSSLESS, AudioQuality.HIRES -> "3"
      }
      val mid = accountStore.bilibiliAccount.value?.accountId?.takeIf { it.all(Char::isDigit) } ?: "0"
      val data = biliGet(
        path = "/audio/music-service-c/url",
        params = mapOf(
          "songid" to auid,
          "quality" to qCode,
          "privilege" to "2",
          "mid" to mid,
          "platform" to "pc",
        ),
        useWbi = false,
      )
      val d = data["data"] as? JsonObject ?: error("未获取到 B 站音频流")
      val cdn = (d["cdns"] as? JsonArray)?.firstOrNull()?.jsonPrimitive?.content.orEmpty()
      if (cdn.isBlank()) error("B 站音频地址为空")
      val actualType = d["type"]?.jsonPrimitive?.intOrNull ?: 1
      val resolvedLevel = when (actualType) {
        3 -> "lossless"
        2, 1 -> "exhigh"
        else -> "standard"
      }
      return SongStream(
        url = cdn,
        size = d["size"]?.jsonPrimitive?.longOrNull ?: 0L,
        type = if (actualType == 3) "flac" else "m4a",
        level = resolvedLevel,
        headers = streamHeaders,
        resolvedPlatform = MusicPlatform.BILIBILI,
      )
    }

    val (bvid, rawCid) = parseTrackId(sourceId)
    if (bvid.isBlank()) error("缺少 B 站 bvid")
    val cid = resolveCid(bvid, rawCid)
    val data = biliGet(
      path = "/x/player/wbi/playurl",
      params = mapOf(
        "bvid" to bvid,
        "cid" to cid,
        "fnval" to "4048",
        "fnver" to "0",
        "fourk" to "1",
        "qn" to "80",
      ),
      useWbi = true,
    )
    val d = data["data"] as? JsonObject ?: error("B 站播放接口返回为空")
    val dash = d["dash"] as? JsonObject
    val candidates = mutableListOf<AudioCandidate>()

    val flacAudio = (dash?.get("flac") as? JsonObject)?.get("audio") as? JsonObject
    val flacUrl = flacAudio?.str("baseUrl").orEmpty().ifBlank { flacAudio?.str("base_url").orEmpty() }
    if (flacUrl.isNotBlank()) {
      candidates.add(AudioCandidate(flacUrl, flacAudio?.get("id")?.jsonPrimitive?.intOrNull ?: 30251, "flac", "lossless"))
    }
    val dashAudios = (dash?.get("audio") as? JsonArray).orEmpty()
      .mapNotNull { it as? JsonObject }
      .sortedByDescending { it["id"]?.jsonPrimitive?.intOrNull ?: 0 }
    for (a in dashAudios) {
      val u = a.str("baseUrl").ifBlank { a.str("base_url") }
      if (u.isBlank()) continue
      val aid = a["id"]?.jsonPrimitive?.intOrNull ?: 0
      candidates.add(AudioCandidate(u, aid, "m4a", if (aid >= 30280) "exhigh" else "standard"))
    }
    if (candidates.isNotEmpty()) {
      val chosen = when (quality) {
        AudioQuality.STANDARD -> candidates.last()
        AudioQuality.EXHIGH -> candidates.firstOrNull { it.level == "exhigh" } ?: candidates.first()
        AudioQuality.LOSSLESS, AudioQuality.HIRES -> candidates.first()
      }
      return SongStream(
        url = chosen.url,
        size = 0L,
        type = chosen.type,
        level = chosen.level,
        headers = streamHeaders,
        resolvedPlatform = MusicPlatform.BILIBILI,
      )
    }
    val durl = ((d["durl"] as? JsonArray)?.firstOrNull() as? JsonObject)?.str("url").orEmpty()
    if (durl.isNotBlank()) {
      return SongStream(
        url = durl,
        size = 0L,
        type = "m4a",
        level = "standard",
        headers = streamHeaders,
        resolvedPlatform = MusicPlatform.BILIBILI,
      )
    }
    error("未获取到 B 站可播放音频流")
  }

  private fun formatLrcTime(sec: Double): String {
    val s = sec.coerceAtLeast(0.0)
    val min = floor(s / 60.0).toInt()
    val rem = s - min * 60.0
    val wholeSec = floor(rem).toInt()
    val cs = floor((rem - wholeSec) * 100.0).toInt().coerceIn(0, 99)
    return String.format(Locale.ROOT, "[%02d:%02d.%02d]", min, wholeSec, cs)
  }

  suspend fun getLyrics(sourceId: String): LyricTexts {
    if (sourceId.startsWith("au:")) return LyricTexts()
    val (bvid, rawCid) = parseTrackId(sourceId)
    if (bvid.isBlank()) return LyricTexts()
    return runCatching {
      val cid = resolveCid(bvid, rawCid)
      val data = biliGet("/x/player/wbi/v2", mapOf("bvid" to bvid, "cid" to cid), useWbi = true)
      val subs = ((data["data"] as? JsonObject)?.get("subtitle") as? JsonObject)?.get("subtitles") as? JsonArray
        ?: return@runCatching LyricTexts()
      val entries = subs.mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val url = obj.str("subtitle_url").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        Triple(obj.str("lan").lowercase(), obj.str("lan_doc").lowercase(), url)
      }
      if (entries.isEmpty()) return@runCatching LyricTexts()

      fun isChineseSub(lan: String, doc: String): Boolean =
        lan.startsWith("zh") || lan.startsWith("ai-zh") || "中文" in doc

      val zhEntry = entries.firstOrNull { (lan, doc, _) -> isChineseSub(lan, doc) }
      val nonZhEntry = entries.firstOrNull { (lan, doc, _) -> !isChineseSub(lan, doc) }
      val primaryEntry = nonZhEntry ?: entries.first()
      val transEntry = zhEntry?.takeIf { it.third != primaryEntry.third }

      suspend fun fetchSubtitleBody(url: String): JsonArray? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(normalizeImage(url))
        buildHeaders("").forEach { (k, v) -> req.header(k, v) }
        client.newCall(req.build()).execute().use { res ->
          if (!res.isSuccessful) return@use null
          json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject["body"] as? JsonArray
        }
      }

      val primaryBody = fetchSubtitleBody(primaryEntry.third) ?: return@runCatching LyricTexts()
      if (transEntry != null) {
        val lrc = formatBiliSubtitleLrc(primaryBody)
        val transBody = runCatching { fetchSubtitleBody(transEntry.third) }.getOrNull()
        val trans = transBody?.let(::formatBiliSubtitleLrc).orEmpty()
        LyricTexts(lrc = lrc, translation = trans)
      } else {
        // Handle single-track bilingual CC subtitles (original line + "\n" + Chinese translation line)
        val lrcLines = mutableListOf<String>()
        val transLines = mutableListOf<String>()
        for (el in primaryBody) {
          val line = el as? JsonObject ?: continue
          val rawContent = line.str("content")
          if (rawContent.isBlank()) continue
          val from = line["from"]?.jsonPrimitive?.doubleOrNull ?: 0.0
          val ts = formatLrcTime(from)
          val parts = rawContent.split('\n').map { it.trim() }.filter { it.isNotBlank() }
          if (parts.size >= 2) {
            lrcLines += ts + parts[0]
            transLines += ts + parts.drop(1).joinToString(" ")
          } else {
            lrcLines += ts + parts.first()
          }
        }
        LyricTexts(
          lrc = lrcLines.joinToString("\n"),
          translation = transLines.joinToString("\n"),
        )
      }
    }.getOrDefault(LyricTexts())
  }

  private fun formatBiliSubtitleLrc(body: JsonArray): String =
    body.mapNotNull { el ->
      val line = el as? JsonObject ?: return@mapNotNull null
      val content = line.str("content").replace('\n', ' ').trim()
      if (content.isBlank()) return@mapNotNull null
      val from = line["from"]?.jsonPrimitive?.doubleOrNull ?: 0.0
      formatLrcTime(from) + content
    }.joinToString("\n")

  // ---------------- Logged-in Bilibili Library (ported from wood3n/biu) ----------------

  /**
   * Fetches user's Bilibili Created Favorite Folders (with covers), Collected Folders & Seasons,
   * plus Watch Later preview & History preview concurrently.
   */
  suspend fun getUserLibraryData(): BilibiliLibraryData = coroutineScope {
    val acct = accountStore.bilibiliAccount.value ?: return@coroutineScope BilibiliLibraryData()
    val mid = acct.accountId.ifBlank { MultiAccountStore.parseCookieField(acct.cookie, "DedeUserID") }
    if (mid.isBlank() || mid == "bili") return@coroutineScope BilibiliLibraryData()

    val createdDef = async { runCatching { getCreatedFavoriteFolders(mid, acct.nickname) }.getOrDefault(emptyList()) }
    val collectedDef = async { runCatching { getCollectedFoldersAndSeasons(mid) }.getOrDefault(emptyList()) }
    val (toViewCount, toViewCover) = runCatching { getWatchLaterSummary() }.getOrDefault(0 to "")
    BilibiliLibraryData(
      watchLaterCount = toViewCount,
      watchLaterCover = toViewCover,
      createdFolders = createdDef.await(),
      collectedFolders = collectedDef.await(),
    )
  }

  /**
   * Uses `/x/v3/fav/folder/created/list` (from `wood3n/biu`) which includes cover URLs, intro, and counts;
   * falls back to `/x/v3/fav/folder/created/list-all` if needed.
   */
  suspend fun getCreatedFavoriteFolders(midOverride: String = "", ownerNickOverride: String = ""): List<Playlist> {
    val acct = accountStore.bilibiliAccount.value ?: return emptyList()
    val mid = midOverride.ifBlank { acct.accountId.ifBlank { MultiAccountStore.parseCookieField(acct.cookie, "DedeUserID") } }
    if (mid.isBlank() || mid == "bili") return emptyList()
    val ownerNick = ownerNickOverride.ifBlank { acct.nickname }

    val primary = runCatching {
      val list = folderPages("created", mid)
      list.mapNotNull { el ->
        val item = el as? JsonObject ?: return@mapNotNull null
        val mediaId = item["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
        val title = item.str("title").ifBlank { "B 站收藏夹" }
        val count = item["media_count"]?.jsonPrimitive?.intOrNull ?: 0
        val cover = normalizeImage(item.str("cover"))
        val intro = item.str("intro")
        val attr = item["attr"]?.jsonPrimitive?.intOrNull ?: 0
        val isDefault = (attr and 2) == 0
        Playlist(
          id = syntheticSourceId(MusicPlatform.BILIBILI, "fav:$mediaId"),
          name = title,
          coverUrl = cover,
          description = intro.ifBlank { if (isDefault) "B 站默认收藏夹" else "B 站自建收藏夹" },
          trackCount = count,
          updateFrequency = "创建的收藏夹",
          specialType = if (isDefault) 5 else 0,
          subscribed = false,
          creator = PlaylistCreator(nickname = (item["upper"] as? JsonObject)?.str("name")?.ifBlank { ownerNick } ?: ownerNick),
          platform = MusicPlatform.BILIBILI,
          sourceId = "fav:$mediaId",
        )
      }
    }.getOrElse {
      if (it is kotlinx.coroutines.CancellationException || it is SecurityException) throw it
      null
    }
    if (primary != null) return primary

    // Fallback to list-all
    return run {
      val data = biliGet("/x/v3/fav/folder/created/list-all", mapOf("up_mid" to mid), useWbi = false)
      val list = (data["data"] as? JsonObject)?.get("list") as? JsonArray ?: error("B 站收藏夹读取失败")
      list.mapNotNull { el ->
        val item = el as? JsonObject ?: return@mapNotNull null
        val mediaId = item["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
        Playlist(
          id = syntheticSourceId(MusicPlatform.BILIBILI, "fav:$mediaId"),
          name = item.str("title").ifBlank { "B 站收藏夹" },
          coverUrl = "",
          description = "B 站自建收藏夹",
          trackCount = item["media_count"]?.jsonPrimitive?.intOrNull ?: 0,
          updateFrequency = "创建的收藏夹",
          creator = PlaylistCreator(nickname = ownerNick),
          platform = MusicPlatform.BILIBILI,
          sourceId = "fav:$mediaId",
        )
      }
    }
  }

  private suspend fun folderPages(type: String, mid: String): List<kotlinx.serialization.json.JsonElement> {
    val folders = mutableListOf<kotlinx.serialization.json.JsonElement>()
    for (page in 1..100) {
      val root = biliGet("/x/v3/fav/folder/$type/list",
        mapOf("up_mid" to mid, "ps" to "50", "pn" to page.toString(), "web_location" to "333.1387", "platform" to "web"), false)
      if (root.str("code") == "-101") throw SecurityException()
      check(root.str("code") == "0")
      val data = root.getValue("data").jsonObject
      val items = data["list"] as? JsonArray ?: if (data.str("count") == "0") break else error("收藏夹数据缺失")
      if (items.isEmpty() || (folders.isNotEmpty() && folders.first() == items.first())) break
      folders.addAll(items)
      if (data.str("has_more") in listOf("false","0") || items.size < 50) break
    }
    return folders
  }

  suspend fun folderCover(sourceId: String): String {
    val id = sourceId.removePrefix("fav:").toLongOrNull() ?: return ""
    val root = biliGet("/x/v3/fav/resource/list", mapOf("media_id" to "$id", "pn" to "1", "ps" to "1"), false)
    val data = root["data"] as? JsonObject ?: return ""
    val first = (data["medias"] as? JsonArray)?.firstOrNull() as? JsonObject
    return normalizeImage((data["info"] as? JsonObject)?.str("cover").orEmpty().ifBlank { first?.str("cover").orEmpty() })
  }

  /**
   * Fetches user's collected/subscribed Bilibili folders (`type == 11`) AND video collections/合集 (`type == 21`),
   * matching `biu/src/service/fav-folder-collected-list.ts`.
   */
  suspend fun getCollectedFoldersAndSeasons(mid: String): List<Playlist> {
    return folderPages("collected", mid).mapNotNull { el ->
      val item = el as? JsonObject ?: return@mapNotNull null
      val state = item["state"]?.jsonPrimitive?.intOrNull ?: 0
      if (state == 1) return@mapNotNull null // expired folder
      val itemId = item["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
      val type = item["type"]?.jsonPrimitive?.intOrNull ?: 11
      val isSeason = type == 21
      val srcKey = if (isSeason) "season:$itemId" else "fav:$itemId"
      val upperName = (item["upper"] as? JsonObject)?.str("name").orEmpty()
      Playlist(
        id = syntheticSourceId(MusicPlatform.BILIBILI, srcKey),
        name = item.str("title").ifBlank { if (isSeason) "B 站合集" else "B 站收藏夹" },
        coverUrl = normalizeImage(item.str("cover")),
        description = item.str("intro").ifBlank { if (isSeason) "订阅的 B 站视频合集" else "订阅的 B 站收藏夹" },
        trackCount = item["media_count"]?.jsonPrimitive?.intOrNull ?: 0,
        updateFrequency = if (isSeason) "订阅合集" else "订阅收藏夹",
        subscribed = true,
        creator = PlaylistCreator(nickname = upperName),
        platform = MusicPlatform.BILIBILI,
        sourceId = srcKey,
      )
    }
  }

  /**
   * Unified Bilibili playlist loader supporting:
   * - `"toview"` -> Watch Later (`/x/v2/history/toview/web`)
   * - `"history"` -> Viewing / Playback History (`/x/web-interface/history/search` + cursor fallback)
   * - `"season:<id>"` -> Video Season / 合集 (`/x/space/fav/season/list`)
   * - `"fav:<mediaId>"` or bare numeric ID -> Favorite Folder (`/x/v3/fav/resource/list`, multi-page up to 100 items)
   */
  suspend fun getPlaylistDetailBySourceId(rawSourceId: String): Playlist =
    getPlaylistDetailPageBySourceId(rawSourceId, startPage = 1).playlistWithSongs

  suspend fun getPlaylistDetailPageBySourceId(
    rawSourceId: String,
    startPage: Int = 1,
  ): com.cloudy.player.data.multi.PlaylistPageBatch {
    val src = rawSourceId.trim()
    return when {
      src == BilibiliLibraryData.SOURCE_TOVIEW -> getWatchLaterPage(startPage = startPage, maxPages = 2)
      src == BilibiliLibraryData.SOURCE_HISTORY -> {
        val pl = getHistoryPlaylist()
        com.cloudy.player.data.multi.PlaylistPageBatch(detail = pl, songs = pl.tracks, nextPage = 1, hasMore = false)
      }
      src.startsWith("season:") -> {
        val pl = getSeasonDetail(src.removePrefix("season:"))
        com.cloudy.player.data.multi.PlaylistPageBatch(detail = pl, songs = pl.tracks, nextPage = 1, hasMore = false)
      }
      else -> getFavoriteFolderPage(src.removePrefix("fav:"), startPage = startPage, maxPages = 5)
    }
  }

  private suspend fun getWatchLaterSummary(): Pair<Int, String> {
    val data = biliGet(
      path = "/x/v2/history/toview/web",
      params = mapOf("pn" to "1", "ps" to "1"),
      useWbi = true,
    )
    if (data["code"]?.jsonPrimitive?.intOrNull != 0) return 0 to ""
    val d = data["data"] as? JsonObject ?: return 0 to ""
    val count = d["count"]?.jsonPrimitive?.intOrNull ?: 0
    val cover = ((d["list"] as? JsonArray)?.firstOrNull() as? JsonObject)?.str("pic").orEmpty()
    return count to normalizeImage(cover)
  }

  /**
   * Fetches Bilibili Watch Later (`稍后再看`) via `GET /x/v2/history/toview/web` (WBI-signed, from `wood3n/biu`).
   */
  suspend fun getWatchLaterPlaylist(maxPages: Int = 2): Playlist =
    getWatchLaterPage(startPage = 1, maxPages = maxPages).playlistWithSongs

  suspend fun getWatchLaterPage(
    startPage: Int = 1,
    maxPages: Int = 2,
  ): com.cloudy.player.data.multi.PlaylistPageBatch {
    val tracks = mutableListOf<Track>()
    var totalCount = 0
    var lastLoadedPage = startPage - 1
    var reachedEnd = false
    for (pn in startPage until (startPage + maxPages)) {
      val data = biliGet(
        path = "/x/v2/history/toview/web",
        params = mapOf("pn" to pn.toString(), "ps" to "50"),
        useWbi = true,
      )
      val code = data["code"]?.jsonPrimitive?.intOrNull ?: -1
      if (code == -101) error("请先登录哔哩哔哩账号")
      if (code != 0) error(data.str("message").ifBlank { "获取稍后再看失败 ($code)" })
      val d = data["data"] as? JsonObject ?: break
      totalCount = d["count"]?.jsonPrimitive?.intOrNull ?: totalCount
      val list = d["list"] as? JsonArray ?: break
      if (list.isEmpty()) {
        reachedEnd = true
        break
      }
      lastLoadedPage = pn
      for (el in list) {
        val item = el as? JsonObject ?: continue
        val bvid = item.str("bvid")
        if (bvid.isBlank()) continue
        val cid = item["cid"]?.jsonPrimitive?.longOrNull ?: 0L
        val owner = item["owner"] as? JsonObject
        val ownerName = owner?.str("name").orEmpty().ifBlank { "UP 主" }
        val ownerMid = owner?.get("mid")?.jsonPrimitive?.longOrNull ?: 0L
        val durSec = item["duration"]?.jsonPrimitive?.longOrNull ?: 0L
        val trackSourceId = if (cid > 0L) "$bvid:$cid" else bvid
        tracks.add(
          Track(
            id = syntheticSourceId(MusicPlatform.BILIBILI, "bv:$trackSourceId"),
            name = item.str("title").ifBlank { bvid },
            artists = listOf(
              Artist(
                id = if (ownerMid > 0L) syntheticSourceId(MusicPlatform.BILIBILI, "up:$ownerMid") else 0L,
                name = ownerName,
              ),
            ),
            album = Album(name = "B 站稍后再看", picUrl = normalizeImage(item.str("pic"))),
            durationMs = if (durSec > 0L) durSec * 1000L else 0L,
            platform = MusicPlatform.BILIBILI,
            sourceId = trackSourceId,
            sourceArtistIds = if (ownerMid > 0L) listOf(ownerMid.toString()) else emptyList(),
          ),
        )
      }
      val fetchedSoFar = (pn - 1) * 50 + list.size
      if (list.size < 50 || (totalCount > 0 && fetchedSoFar >= totalCount)) {
        reachedEnd = true
        break
      }
    }
    val nick = accountStore.bilibiliAccount.value?.nickname.orEmpty().ifBlank { "哔哩哔哩" }
    val pl = Playlist(
      id = syntheticSourceId(MusicPlatform.BILIBILI, "special:toview"),
      name = "稍后再看",
      coverUrl = tracks.firstOrNull()?.album?.picUrl.orEmpty(),
      description = "哔哩哔哩稍后再看列表 · 共 ${maxOf(totalCount, tracks.size)} 项",
      trackCount = maxOf(totalCount, tracks.size),
      updateFrequency = "B站 · 稍后再看",
      creator = PlaylistCreator(nickname = nick),
      tracks = tracks,
      platform = MusicPlatform.BILIBILI,
      sourceId = BilibiliLibraryData.SOURCE_TOVIEW,
    )
    val hasMore = !reachedEnd && tracks.isNotEmpty()
    return com.cloudy.player.data.multi.PlaylistPageBatch(
      detail = pl,
      songs = tracks,
      nextPage = lastLoadedPage + 1,
      hasMore = hasMore,
    )
  }

  /**
   * Fetches Bilibili Viewing/Playback History (`历史记录`) via `/x/web-interface/history/search`
   * (from `wood3n/biu`), falling back to `/x/web-interface/history/cursor` if needed.
   */
  suspend fun getHistoryTracks(maxPages: Int = 2): List<Track> {
    val tracks = mutableListOf<Track>()
    val seen = hashSetOf<String>()
    val searchOk = runCatching {
      for (pn in 1..maxPages) {
        val data = biliGet(
          path = "/x/web-interface/history/search",
          params = mapOf("pn" to pn.toString(), "business" to "archive", "keyword" to ""),
          useWbi = false,
        )
        val code = data["code"]?.jsonPrimitive?.intOrNull ?: -1
        if (code == -101) error("请先登录哔哩哔哩账号")
        if (code != 0) break
        val d = data["data"] as? JsonObject ?: break
        val list = d["list"] as? JsonArray ?: break
        if (list.isEmpty()) break
        for (el in list) {
          parseHistoryItem(el as? JsonObject)?.let { tr ->
            if (seen.add(tr.sourceId)) tracks.add(tr)
          }
        }
        val hasMore = d["has_more"]?.jsonPrimitive?.booleanOrNull == true
        if (!hasMore) break
      }
      tracks.isNotEmpty()
    }.getOrDefault(false)

    if (searchOk) return tracks

    // Fallback: cursor API
    val cursorData = biliGet(
      path = "/x/web-interface/history/cursor",
      params = mapOf("ps" to "30", "type" to "archive"),
      useWbi = false,
    )
    val code = cursorData["code"]?.jsonPrimitive?.intOrNull ?: -1
    if (code == -101) error("请先登录哔哩哔哩账号")
    val list = (cursorData["data"] as? JsonObject)?.get("list") as? JsonArray ?: return emptyList()
    for (el in list) {
      parseHistoryItem(el as? JsonObject)?.let { tr ->
        if (seen.add(tr.sourceId)) tracks.add(tr)
      }
    }
    return tracks
  }

  private fun parseHistoryItem(item: JsonObject?): Track? {
    if (item == null) return null
    val hist = item["history"] as? JsonObject ?: return null
    val bvid = hist.str("bvid")
    if (bvid.isBlank()) return null
    val cid = hist["cid"]?.jsonPrimitive?.longOrNull ?: 0L
    val author = item.str("author_name").ifBlank { "UP 主" }
    val authorMid = item["author_mid"]?.jsonPrimitive?.longOrNull ?: 0L
    val durSec = item["duration"]?.jsonPrimitive?.longOrNull ?: 0L
    val cover = normalizeImage(
      item.str("cover").ifBlank {
        (item["covers"] as? JsonArray)?.firstOrNull()?.jsonPrimitive?.content.orEmpty()
      },
    )
    val trackSourceId = if (cid > 0L) "$bvid:$cid" else bvid
    val part = hist.str("part")
    val title = item.str("title").ifBlank { bvid }
    return Track(
      id = syntheticSourceId(MusicPlatform.BILIBILI, "bv:$trackSourceId"),
      name = if (part.isNotBlank() && part != title) "$title · $part" else title,
      artists = listOf(
        Artist(
          id = if (authorMid > 0L) syntheticSourceId(MusicPlatform.BILIBILI, "up:$authorMid") else 0L,
          name = author,
        ),
      ),
      album = Album(name = item.str("tag_name").ifBlank { "B 站历史记录" }, picUrl = cover),
      durationMs = if (durSec > 0L) durSec * 1000L else 0L,
      platform = MusicPlatform.BILIBILI,
      sourceId = trackSourceId,
      sourceArtistIds = if (authorMid > 0L) listOf(authorMid.toString()) else emptyList(),
    )
  }

  suspend fun getHistoryPlaylist(): Playlist {
    val tracks = getHistoryTracks(maxPages = 2)
    val nick = accountStore.bilibiliAccount.value?.nickname.orEmpty().ifBlank { "哔哩哔哩" }
    return Playlist(
      id = syntheticSourceId(MusicPlatform.BILIBILI, "special:history"),
      name = "历史记录",
      coverUrl = tracks.firstOrNull()?.album?.picUrl.orEmpty(),
      description = "哔哩哔哩最近观看 / 播放历史 · 共 ${tracks.size} 首",
      trackCount = tracks.size,
      updateFrequency = "B站 · 历史记录",
      creator = PlaylistCreator(nickname = nick),
      tracks = tracks,
      platform = MusicPlatform.BILIBILI,
      sourceId = BilibiliLibraryData.SOURCE_HISTORY,
    )
  }

  /**
   * Loads Bilibili Favorite Folder contents (`/x/v3/fav/resource/list`, paginated in batches of 5 pages = 100 items),
   * filtering deleted items (`attr != 0`) and supporting both video (`type == 2`) and audio (`type == 12`).
   */
  suspend fun getFavoriteFolderDetail(mediaId: String, maxPages: Int = 5): Playlist =
    getFavoriteFolderPage(mediaId, startPage = 1, maxPages = maxPages).playlistWithSongs

  suspend fun getFavoriteFolderPage(
    mediaId: String,
    startPage: Int = 1,
    maxPages: Int = 5,
  ): com.cloudy.player.data.multi.PlaylistPageBatch {
    val tracks = mutableListOf<Track>()
    var info: JsonObject? = null
    var lastLoadedPage = startPage - 1
    var moreAvailable = false
    for (pn in startPage until (startPage + maxPages)) {
      val data = biliGet(
        path = "/x/v3/fav/resource/list",
        params = mapOf(
          "media_id" to mediaId,
          "pn" to pn.toString(),
          "ps" to "20",
          "order" to "mtime",
          "tid" to "0",
          "type" to "0",
          "platform" to "web",
        ),
        useWbi = false,
      )
      val code = data["code"]?.jsonPrimitive?.intOrNull ?: -1
      if (code != 0) {
        if (pn == startPage) error(data.str("message").ifBlank { "无法读取 B 站收藏夹 ($code)" })
        moreAvailable = false
        break
      }
      val d = data["data"] as? JsonObject ?: break
      if (info == null) info = d["info"] as? JsonObject
      val medias = d["medias"] as? JsonArray ?: break
      if (medias.isEmpty()) {
        moreAvailable = false
        break
      }
      lastLoadedPage = pn
      for (el in medias) {
        val m = el as? JsonObject ?: continue
        val attr = m["attr"]?.jsonPrimitive?.intOrNull ?: 0
        if (attr != 0) continue // skip deleted/invalid items
        val type = m["type"]?.jsonPrimitive?.intOrNull ?: 2
        val upper = m["upper"] as? JsonObject
        val author = upper?.str("name").orEmpty().ifBlank { "UP 主" }
        val authorMid = upper?.get("mid")?.jsonPrimitive?.longOrNull ?: 0L
        val durSec = m["duration"]?.jsonPrimitive?.longOrNull ?: 0L
        val title = m.str("title")
        val cover = normalizeImage(m.str("cover"))
        if (type == 12) {
          val auid = m["id"]?.jsonPrimitive?.longOrNull ?: continue
          val srcId = "au:$auid"
          tracks.add(
            Track(
              id = syntheticSourceId(MusicPlatform.BILIBILI, srcId),
              name = title.ifBlank { "B站音频 $auid" },
              artists = listOf(Artist(id = if (authorMid > 0L) syntheticSourceId(MusicPlatform.BILIBILI, "up:$authorMid") else 0L, name = author)),
              album = Album(name = info?.str("title").orEmpty().ifBlank { "B 站收藏夹" }, picUrl = cover),
              durationMs = if (durSec > 0L) durSec * 1000L else 0L,
              platform = MusicPlatform.BILIBILI,
              sourceId = srcId,
            ),
          )
        } else {
          val bvid = m.str("bvid").ifBlank { m.str("bv_id") }
          if (bvid.isBlank()) continue
          tracks.add(
            Track(
              id = syntheticSourceId(MusicPlatform.BILIBILI, "bv:$bvid"),
              name = title.ifBlank { bvid },
              artists = listOf(Artist(id = if (authorMid > 0L) syntheticSourceId(MusicPlatform.BILIBILI, "up:$authorMid") else 0L, name = author)),
              album = Album(name = info?.str("title").orEmpty().ifBlank { "B 站收藏夹" }, picUrl = cover),
              durationMs = if (durSec > 0L) durSec * 1000L else 0L,
              platform = MusicPlatform.BILIBILI,
              sourceId = bvid,
              sourceArtistIds = if (authorMid > 0L) listOf(authorMid.toString()) else emptyList(),
            ),
          )
        }
      }
      val hasMore = d["has_more"]?.jsonPrimitive?.booleanOrNull == true
      moreAvailable = hasMore
      if (!hasMore) break
    }
    val pl = Playlist(
      id = syntheticSourceId(MusicPlatform.BILIBILI, "fav:$mediaId"),
      name = info?.str("title").orEmpty().ifBlank { "B 站收藏夹" },
      coverUrl = normalizeImage(info?.str("cover").orEmpty().ifBlank { tracks.firstOrNull()?.album?.picUrl.orEmpty() }),
      description = info?.str("intro").orEmpty().ifBlank { "哔哩哔哩音乐收藏夹" },
      trackCount = info?.get("media_count")?.jsonPrimitive?.intOrNull ?: tracks.size,
      updateFrequency = "B站 · 收藏夹",
      creator = PlaylistCreator(nickname = (info?.get("upper") as? JsonObject)?.str("name").orEmpty()),
      tracks = tracks,
      platform = MusicPlatform.BILIBILI,
      sourceId = "fav:$mediaId",
    )
    return com.cloudy.player.data.multi.PlaylistPageBatch(
      detail = pl,
      songs = tracks,
      nextPage = lastLoadedPage + 1,
      hasMore = moreAvailable,
    )
  }

  /**
   * Loads a collected Bilibili Video Season / 合集 (`type == 21`) via `/x/space/fav/season/list` (from `wood3n/biu`).
   */
  suspend fun getSeasonDetail(seasonId: String): Playlist {
    val data = biliGet(
      path = "/x/space/fav/season/list",
      params = mapOf("season_id" to seasonId, "pn" to "1", "ps" to "40", "web_location" to "0.0"),
      useWbi = true,
    )
    val d = data["data"] as? JsonObject ?: error("无法读取 B 站合集内容")
    val info = d["info"] as? JsonObject
    val medias = d["medias"] as? JsonArray ?: JsonArray(emptyList())
    val tracks = medias.mapNotNull { el ->
      val m = el as? JsonObject ?: return@mapNotNull null
      val bvid = m.str("bvid")
      if (bvid.isBlank()) return@mapNotNull null
      val upper = m["upper"] as? JsonObject
      val author = upper?.str("name").orEmpty().ifBlank { "UP 主" }
      val durSec = m["duration"]?.jsonPrimitive?.longOrNull ?: 0L
      Track(
        id = syntheticSourceId(MusicPlatform.BILIBILI, "bv:$bvid"),
        name = m.str("title").ifBlank { bvid },
        artists = listOf(Artist(name = author)),
        album = Album(name = info?.str("title").orEmpty().ifBlank { "B 站合集" }, picUrl = normalizeImage(m.str("cover"))),
        durationMs = if (durSec > 0L) durSec * 1000L else 0L,
        platform = MusicPlatform.BILIBILI,
        sourceId = bvid,
      )
    }
    return Playlist(
      id = syntheticSourceId(MusicPlatform.BILIBILI, "season:$seasonId"),
      name = info?.str("title").orEmpty().ifBlank { "B 站合集" },
      coverUrl = normalizeImage(info?.str("cover").orEmpty().ifBlank { tracks.firstOrNull()?.album?.picUrl.orEmpty() }),
      description = info?.str("intro").orEmpty().ifBlank { "哔哩哔哩视频合集" },
      trackCount = info?.get("media_count")?.jsonPrimitive?.intOrNull ?: tracks.size,
      updateFrequency = "B站 · 合集",
      creator = PlaylistCreator(nickname = (info?.get("upper") as? JsonObject)?.str("name").orEmpty()),
      tracks = tracks,
      platform = MusicPlatform.BILIBILI,
      sourceId = "season:$seasonId",
    )
  }

  /**
   * Adds a Bilibili video (`bvid`) or audio (`au:<sid>`) into a user-owned Bilibili favorite folder
   * via `POST /x/v3/fav/resource/deal` (ported from `wood3n/biu/src/service/fav-folder-deal.ts`).
   */
  suspend fun addTrackToFavoriteFolder(track: Track, folderSourceId: String) = withContext(Dispatchers.IO) {
    val cookie = currentCookie()
    val csrf = MultiAccountStore.parseCookieField(cookie, "bili_jct")
    if (cookie.isBlank() || csrf.isBlank()) error("请先登录完整 B 站账号（含 bili_jct）")
    val mediaId = folderSourceId.removePrefix("fav:").trim()
    if (mediaId.isBlank()) error("收藏夹 ID 无效")

    val isAudio = track.effectiveSourceId.startsWith("au:")
    val (rid, type) = if (isAudio) {
      track.effectiveSourceId.removePrefix("au:").trim() to "12"
    } else {
      val (bvid, _) = parseTrackId(track.effectiveSourceId)
      val view = biliGet("/x/web-interface/view", mapOf("bvid" to bvid), useWbi = false)
      val aid = (view["data"] as? JsonObject)?.get("aid")?.jsonPrimitive?.longOrNull
        ?: error("无法获取视频 aid")
      aid.toString() to "2"
    }

    val form = FormBody.Builder()
      .add("rid", rid)
      .add("type", type)
      .add("add_media_ids", mediaId)
      .add("del_media_ids", "")
      .add("platform", "web")
      .add("ga", "1")
      .add("gaia_source", "web_normal")
      .add("csrf", csrf)
      .build()
    val req = Request.Builder()
      .url("$BILI_API/x/v3/fav/resource/deal")
      .post(form)
    buildHeaders(effectiveCookieWithTicket(cookie)).forEach { (k, v) -> req.header(k, v) }
    client.newCall(req.build()).execute().use { res ->
      if (!res.isSuccessful) error("收藏失败: HTTP ${res.code}")
      val obj = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
      val code = obj["code"]?.jsonPrimitive?.intOrNull ?: -1
      if (code != 0) error(obj.str("message").ifBlank { "收藏失败 ($code)" })
    }
  }

  /**
   * Edits a user-owned Bilibili favorite folder's title and intro
   * via `POST /x/v3/fav/folder/edit` (ported from `wood3n/biu/src/service/fav-folder-edit.ts`).
   */
  suspend fun editFavoriteFolder(folderSourceId: String, title: String, intro: String) = withContext(Dispatchers.IO) {
    val cookie = currentCookie()
    val csrf = MultiAccountStore.parseCookieField(cookie, "bili_jct")
    if (cookie.isBlank() || csrf.isBlank()) error("请先登录完整 B 站账号（含 bili_jct）")
    val mediaId = folderSourceId.removePrefix("fav:").trim()
    if (mediaId.isBlank() || !mediaId.all(Char::isDigit)) error("仅支持修改自建 B 站收藏夹信息")
    val cleanTitle = title.trim()
    require(cleanTitle.isNotEmpty()) { "收藏夹名称不能为空" }

    val form = FormBody.Builder()
      .add("media_id", mediaId)
      .add("title", cleanTitle)
      .add("intro", intro.trim())
      .add("privacy", "0")
      .add("csrf", csrf)
      .build()
    val req = Request.Builder()
      .url("$BILI_API/x/v3/fav/folder/edit")
      .post(form)
    buildHeaders(effectiveCookieWithTicket(cookie)).forEach { (k, v) -> req.header(k, v) }
    client.newCall(req.build()).execute().use { res ->
      if (!res.isSuccessful) error("修改 B 站收藏夹失败: HTTP ${res.code}")
      val obj = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
      val code = obj["code"]?.jsonPrimitive?.intOrNull ?: -1
      if (code != 0) error(obj.str("message").ifBlank { "修改 B 站收藏夹失败 ($code)" })
    }
  }

  /**
   * Removes a track from a user-owned Bilibili favorite folder (`/x/v3/fav/resource/batch-del`)
   * or Watch Later list (`/x/v2/history/toview/del`).
   */
  suspend fun removeTrackFromFavoriteFolder(track: Track, folderSourceId: String) = withContext(Dispatchers.IO) {
    val cookie = currentCookie()
    val csrf = MultiAccountStore.parseCookieField(cookie, "bili_jct")
    if (cookie.isBlank() || csrf.isBlank()) error("请先登录完整 B 站账号（含 bili_jct）")

    val isAudio = track.effectiveSourceId.startsWith("au:")
    val (rid, type) = if (isAudio) {
      track.effectiveSourceId.removePrefix("au:").trim() to "12"
    } else {
      val (bvid, _) = parseTrackId(track.effectiveSourceId)
      val view = biliGet("/x/web-interface/view", mapOf("bvid" to bvid), useWbi = false)
      val aid = (view["data"] as? JsonObject)?.get("aid")?.jsonPrimitive?.longOrNull
        ?: error("无法获取视频 aid")
      aid.toString() to "2"
    }

    if (folderSourceId == BilibiliLibraryData.SOURCE_TOVIEW) {
      val form = FormBody.Builder().add("aid", rid).add("csrf", csrf).build()
      val req = Request.Builder().url("$BILI_API/x/v2/history/toview/del").post(form)
      buildHeaders(effectiveCookieWithTicket(cookie)).forEach { (k, v) -> req.header(k, v) }
      client.newCall(req.build()).execute().use { res ->
        if (!res.isSuccessful) error("移除失败: HTTP ${res.code}")
        val obj = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
        val code = obj["code"]?.jsonPrimitive?.intOrNull ?: -1
        if (code != 0) error(obj.str("message").ifBlank { "从稍后再看移除失败 ($code)" })
      }
      return@withContext
    }

    val mediaId = folderSourceId.removePrefix("fav:").trim()
    if (mediaId.isBlank() || !mediaId.all(Char::isDigit)) error("该 B 站列表不支持删除曲目")
    val form = FormBody.Builder()
      .add("resources", "$rid:$type")
      .add("media_id", mediaId)
      .add("platform", "web")
      .add("csrf", csrf)
      .build()
    val req = Request.Builder()
      .url("$BILI_API/x/v3/fav/resource/batch-del")
      .post(form)
    buildHeaders(effectiveCookieWithTicket(cookie)).forEach { (k, v) -> req.header(k, v) }
    client.newCall(req.build()).execute().use { res ->
      if (!res.isSuccessful) error("删除失败: HTTP ${res.code}")
      val obj = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
      val code = obj["code"]?.jsonPrimitive?.intOrNull ?: -1
      if (code != 0) error(obj.str("message").ifBlank { "从 B 站收藏夹删除失败 ($code)" })
    }
  }

  data class BiliCommentItem(val author: String, val content: String, val likes: Int)
  data class BiliCommentPage(val items: List<BiliCommentItem>, val total: Int, val hasMore: Boolean)

  suspend fun getVideoComments(track: Track, hot: Boolean = true, page: Int = 1): BiliCommentPage {
    val isAudio = track.effectiveSourceId.startsWith("au:")
    val (oid, replyType) = if (isAudio) {
      track.effectiveSourceId.removePrefix("au:").trim() to "14"
    } else {
      val (bvid, _) = parseTrackId(track.effectiveSourceId)
      val view = biliGet("/x/web-interface/view", mapOf("bvid" to bvid), useWbi = false)
      val aid = (view["data"] as? JsonObject)?.get("aid")?.jsonPrimitive?.longOrNull
        ?: error("无法获取 B 站视频评论 ID")
      aid.toString() to "1"
    }
    val data = biliGet(
      path = "/x/v2/reply",
      params = mapOf(
        "type" to replyType,
        "oid" to oid,
        "pn" to page.coerceAtLeast(1).toString(),
        "ps" to "20",
        "sort" to if (hot) "2" else "0",
      ),
      useWbi = false,
    )
    val d = data["data"] as? JsonObject ?: return BiliCommentPage(emptyList(), 0, false)
    val pageInfo = d["page"] as? JsonObject
    val total = pageInfo?.get("count")?.jsonPrimitive?.intOrNull ?: 0
    val rawList = if (hot && page == 1) {
      val hots = (d["hots"] as? JsonArray).orEmpty()
      val replies = (d["replies"] as? JsonArray).orEmpty()
      (hots + replies).distinctBy { (it as? JsonObject)?.get("rpid")?.jsonPrimitive?.longOrNull }
    } else {
      (d["replies"] as? JsonArray).orEmpty()
    }
    val items = rawList.mapNotNull { el ->
      val r = el as? JsonObject ?: return@mapNotNull null
      val member = r["member"] as? JsonObject
      val msg = (r["content"] as? JsonObject)?.str("message").orEmpty()
      if (msg.isBlank()) return@mapNotNull null
      BiliCommentItem(
        author = member?.str("uname").orEmpty().ifBlank { "B站用户" },
        content = msg,
        likes = r["like"]?.jsonPrimitive?.intOrNull ?: 0,
      )
    }
    val hasMore = (page * 20) < total && items.isNotEmpty()
    return BiliCommentPage(items = items, total = total, hasMore = hasMore)
  }

  private fun JsonObject.str(key: String): String =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString || it.content != "null" }?.content?.trim().orEmpty()

  companion object {
    const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    const val BILI_MOBILE_LOGIN_URL = "https://passport.bilibili.com/h5-app/passport/login"
    private const val BILI_API = "https://api.bilibili.com"
    private const val PASSPORT_API = "https://passport.bilibili.com"
    private const val BILI_TICKET_HMAC_KEY = "XgwSnGZ1p"

    internal fun biliAppDeepLink(qrUrl: String): String =
      "bilibili://browser/?url=${URLEncoder.encode(qrUrl.trim(), "UTF-8")}"

    internal fun encryptRsaPassword(publicKeyPem: String, hash: String, password: String): String {
      val cleanBase64 = publicKeyPem
        .replace("-----BEGIN PUBLIC KEY-----", "")
        .replace("-----END PUBLIC KEY-----", "")
        .replace(Regex("\\s+"), "")
      val keyBytes = Base64.getDecoder().decode(cleanBase64)
      val pubKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(keyBytes))
      val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
      cipher.init(Cipher.ENCRYPT_MODE, pubKey)
      val encrypted = cipher.doFinal((hash + password).toByteArray(Charsets.UTF_8))
      return Base64.getEncoder().encodeToString(encrypted)
    }
    private val MIXIN_KEY_ENC_TAB = intArrayOf(
      46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
      27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
      37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
      22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52,
    )

    internal fun computeBiliTicketHexSign(timestampSec: Long): String {
      val mac = Mac.getInstance("HmacSHA256")
      mac.init(SecretKeySpec(BILI_TICKET_HMAC_KEY.toByteArray(Charsets.UTF_8), "HmacSHA256"))
      val raw = mac.doFinal("ts$timestampSec".toByteArray(Charsets.UTF_8))
      return raw.joinToString("") { "%02x".format(it) }
    }

    internal fun stripHtmlTags(raw: String): String =
      raw.replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .trim()

    internal fun parseDurationToMs(raw: String): Long {
      val s = raw.trim()
      if (s.isEmpty()) return 0L
      s.toLongOrNull()?.let { return if (it > 0L) it * 1000L else 0L }
      val parts = s.split(':').mapNotNull { it.trim().toLongOrNull() }
      return when (parts.size) {
        2 -> (parts[0] * 60L + parts[1]) * 1000L
        3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
        else -> 0L
      }
    }

    internal fun deriveMixinKey(imgUrl: String, subUrl: String): String {
      val imgKey = imgUrl.substringAfterLast('/').substringBefore('.')
      val subKey = subUrl.substringAfterLast('/').substringBefore('.')
      val rawKey = imgKey + subKey
      if (rawKey.isBlank()) return ""
      val sb = StringBuilder(32)
      for (idx in MIXIN_KEY_ENC_TAB) {
        if (idx < rawKey.length) sb.append(rawKey[idx])
        if (sb.length == 32) break
      }
      return sb.toString()
    }
  }
}
