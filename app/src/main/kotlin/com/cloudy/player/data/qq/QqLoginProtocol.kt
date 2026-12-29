package com.cloudy.player.data.qq

import android.content.Context
import android.os.Build
import com.cloudy.player.data.multi.MultiAccountStore
import java.math.BigInteger
import java.net.URI
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.RSAPublicKeySpec
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Synthetic Android device registration (QIMEI + GetSession) required by QQ Music's
 * native mobile login RPCs (`SendPhoneAuthCode` / `Login`), adapted from Lilt's
 * `auth_device.go` & `LoginDevice.kt`. No local hardware identifiers are read.
 */
internal data class QqRegisteredDevice(
  val androidId: String,
  val openUdid: String,
  val imei: String,
  val qimei: String = "",
  val qimei36: String = "",
  val uid: String = "",
  val sid: String = "",
  val sessionAtMs: Long = 0L,
) {
  val hasQimei: Boolean get() = qimei.isNotBlank() && qimei36.isNotBlank()
  val hasSession: Boolean get() = hasQimei && uid.isNotBlank() && sid.isNotBlank()

  fun isSessionFresh(nowMs: Long, maxAgeMs: Long = SESSION_TTL_MS): Boolean =
    hasSession && sessionAtMs > 0L && (nowMs - sessionAtMs) in 0L..maxAgeMs

  fun comm(overrides: Map<String, JsonElement> = emptyMap()): JsonObject = buildJsonObject {
    put("ct", 11)
    put("cv", 14090008)
    put("v", 14090008)
    put("chid", "10003505")
    put("tmeAppID", "qqmusic")
    put("QIMEI", qimei)
    put("QIMEI36", qimei36)
    put("OpenUDID", openUdid)
    put("udid", openUdid)
    put("OpenUDID2", openUdid)
    put("aid", androidId)
    put("os_ver", "10")
    put("phonetype", "MI 6")
    put("devicelevel", "29")
    put("newdevicelevel", "29")
    put("rom", "xiaomi/iarim/sagit:10/eomam.200122.001/2001221:user/release-keys")
    if (uid.isNotBlank()) {
      put("uid", uid)
      put("sid", sid)
    }
    overrides.forEach { (k, v) -> put(k, v) }
  }

  fun toJson(): JsonObject = buildJsonObject {
    put("androidId", androidId)
    put("openUdid", openUdid)
    put("imei", imei)
    put("qimei", qimei)
    put("qimei36", qimei36)
    put("uid", uid)
    put("sid", sid)
    put("sessionAtMs", sessionAtMs)
  }

  companion object {
    const val SESSION_TTL_MS = 4 * 60 * 60 * 1000L

    fun create(random: SecureRandom = SecureRandom()): QqRegisteredDevice {
      val imeiPrefix = randomDigits(random, 14)
      val sum = imeiPrefix.mapIndexed { idx, ch ->
        var n = ch - '0'
        if (idx % 2 == 1) {
          n *= 2
          if (n > 9) n -= 9
        }
        n
      }.sum()
      val checkDigit = (10 - sum % 10) % 10
      return QqRegisteredDevice(
        androidId = randomHex(random, 8),
        openUdid = randomHex(random, 16),
        imei = imeiPrefix + checkDigit,
      )
    }

    fun fromJson(obj: JsonObject?): QqRegisteredDevice? {
      if (obj == null) return null
      fun str(k: String) = (obj[k] as? JsonPrimitive)?.takeIf { it.isString || it.content != "null" }?.content.orEmpty()
      val androidId = str("androidId")
      val openUdid = str("openUdid")
      val imei = str("imei")
      if (androidId.isBlank() || openUdid.isBlank() || imei.isBlank()) return null
      return QqRegisteredDevice(
        androidId = androidId,
        openUdid = openUdid,
        imei = imei,
        qimei = str("qimei"),
        qimei36 = str("qimei36"),
        uid = str("uid"),
        sid = str("sid"),
        sessionAtMs = (obj["sessionAtMs"] as? JsonPrimitive)?.longOrNull ?: 0L,
      )
    }
  }
}

/** Encrypted GetQimei envelope sent to `https://api.tencentmusic.com/tme/trpc/proxy`. */
internal object QqQimeiEnvelope {
  const val ENDPOINT = "https://api.tencentmusic.com/tme/trpc/proxy"
  private const val APP_KEY = "0AND0HD6FE4HY80F"
  private const val MODULUS =
    "c4231830a2eb5fc2827170641e79d80fec51bda9a22e4b4ab37d1f205a4ae44d928cda25879f66a3429051663312a127faf8a246bdaaf63918417e90d7c95b5908aa6a2d0f852e4a6770294a548ac1c2fe8f1f252fb826f4ac86ab9a00e7ce47d002a56e7c4b51eb889acc60ca6adbc9f72e81f4d31b1dd7464805264530ab1d"
  private val DATED_INDICES = setOf(1, 2, 13, 14, 17, 18, 21, 22, 25, 26, 29, 30, 33, 34, 37, 38)

  data class RequestPayload(val body: String, val headers: Map<String, String>)

  fun build(
    device: QqRegisteredDevice,
    nowMs: Long,
    random: SecureRandom = SecureRandom(),
  ): RequestPayload {
    val cryptKey = randomHex(random, 8)
    val nonce = randomHex(random, 8)
    val first = randomDigits(random, 6)
    val second = randomDigits(random, 9)
    val month = formatUtc("yyyy-MM", nowMs)
    val beacon = buildString {
      for (i in 1..40) {
        val value = when {
          i == 3 -> "0000000000000000"
          i == 4 -> cryptKey.replace('0', '1')
          i in DATED_INDICES -> "$month-01$first.$second"
          else -> randomDigits(random, 4)
        }
        append("k").append(i).append(':').append(value).append(';')
      }
    }
    val reserved = buildJsonObject {
      put("harmony", "0")
      put("clone", "0")
      put("containe", "")
      put("oz", "UhYmelwouA+V2nPWbOvLTgN2/m8jwGB+yUB5v9tysQg=")
      put("oo", "Xecjt+9S1+f8Pz2VLSxgpw==")
      put("kelong", "0")
      put("uptimes", formatUtc("yyyy-MM-dd HH:mm:ss", nowMs - 3_600_000L))
      put("multiUser", "0")
      put("bod", "Xiaomi")
      put("dv", "sagit")
      put("firstLevel", "")
      put("manufact", "Xiaomi")
      put("name", "MI 6")
      put("host", "se.infra")
      put("kernel", "Linux 5.4.0-54-generic (android-build@google.com)")
    }
    val payload = buildJsonObject {
      put("androidId", device.androidId)
      put("platformId", 1)
      put("appKey", APP_KEY)
      put("appVersion", "14.9.0.8")
      put("beaconIdSrc", beacon)
      put("brand", "Xiaomi")
      put("channelId", "10003505")
      put("cid", "")
      put("imei", device.imei)
      put("imsi", "")
      put("mac", "")
      put("model", "MI 6")
      put("networkType", "unknown")
      put("oaid", "")
      put("osVersion", "Android 10,level 29")
      put("qimei", "")
      put("qimei36", "")
      put("sdkVersion", "1.2.13.6")
      put("targetSdkVersion", "33")
      put("audit", "")
      put("userId", "{}")
      put("packageId", "com.tencent.qqmusic")
      put("deviceType", "Phone")
      put("sdkName", "")
      put("reserved", reserved.toString())
    }
    val publicKey = KeyFactory.getInstance("RSA").generatePublic(
      RSAPublicKeySpec(BigInteger(MODULUS, 16), BigInteger.valueOf(65537L)),
    )
    val keyBytes = cryptKey.toByteArray(Charsets.US_ASCII)
    val wrapped = Cipher.getInstance("RSA/ECB/PKCS1Padding").apply {
      init(Cipher.ENCRYPT_MODE, publicKey)
    }.doFinal(keyBytes)
    val encrypted = Cipher.getInstance("AES/CBC/PKCS5Padding").apply {
      init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(keyBytes))
    }.doFinal(payload.toString().toByteArray(Charsets.UTF_8))

    val keyB64 = Base64.getEncoder().encodeToString(wrapped)
    val paramsB64 = Base64.getEncoder().encodeToString(encrypted)
    val seconds = (nowMs / 1000L).toString()
    val millisAligned = ((nowMs / 1000L) * 1000L).toString()
    val extra = """{"appKey":"$APP_KEY"}"""
    val body = buildJsonObject {
      put("app", 0)
      put("os", 1)
      put("qimeiParams", buildJsonObject {
        put("key", keyB64)
        put("params", paramsB64)
        put("time", seconds)
        put("nonce", nonce)
        put("sign", md5Hex(keyB64, paramsB64, millisAligned, nonce, "ZdJqM15EeO2zWc08", extra))
        put("extra", extra)
      })
    }
    return RequestPayload(
      body = body.toString(),
      headers = mapOf(
        "Method" to "GetQimei",
        "Service" to "trpc.tme_datasvr.qimeiproxy.QimeiProxy",
        "Appid" to "qimei_qq_android",
        "Sign" to md5Hex("qimei_qq_androidpzAuCmaFAaFaHrdakPjLIEqKrGnSOOvH", seconds),
        "Timestamp" to seconds,
        "Content-Type" to "application/json",
        "User-Agent" to "QQMusic",
      ),
    )
  }

  /** Parses nested JSON objects or stringified JSON fields and returns `(q16, q36)`. */
  fun parse(rawBytes: ByteArray): Pair<String, String> {
    val parser = Json { ignoreUnknownKeys = true; isLenient = true }
    fun unwrapObject(el: JsonElement?): JsonObject? = when (el) {
      is JsonObject -> el
      is JsonPrimitive -> if (el.isString) runCatching { parser.parseToJsonElement(el.content) as? JsonObject }.getOrNull() else null
      else -> null
    }
    val outer = runCatching { parser.parseToJsonElement(rawBytes.decodeToString()) }.getOrNull()?.let(::unwrapObject)
    val inner = unwrapObject(outer?.get("data"))
    val data = unwrapObject(inner?.get("data"))
    val q16 = (data?.get("q16") as? JsonPrimitive)?.takeIf { it.isString || it.content != "null" }?.content.orEmpty()
    val q36 = (data?.get("q36") as? JsonPrimitive)?.takeIf { it.isString || it.content != "null" }?.content.orEmpty()
    return q16 to q36
  }

  private fun formatUtc(pattern: String, ms: Long): String =
    SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))
}

internal fun md5Hex(vararg parts: String): String = MessageDigest.getInstance("MD5")
  .digest(parts.joinToString("").toByteArray(Charsets.UTF_8))
  .joinToString("") { "%02x".format(it) }

internal fun randomHex(random: SecureRandom, bytes: Int): String =
  ByteArray(bytes).also(random::nextBytes).joinToString("") { "%02x".format(it) }

internal fun randomDigits(random: SecureRandom, count: Int): String = buildString(count) {
  repeat(count) { append(random.nextInt(10)) }
}

/** One random identifier + persisted synthetic QQ Music Android device per Cloudy install. */
internal class QqLoginDevice(context: Context) {
  private val prefs = context.getSharedPreferences("cloudy_qq_client", Context.MODE_PRIVATE)
  private val parser = Json { ignoreUnknownKeys = true; isLenient = true }
  private val guid by lazy {
    prefs.getString("guid", null) ?: UUID.randomUUID().toString().replace("-", "").also {
      prefs.edit().putString("guid", it).apply()
    }
  }

  fun comm(loginType: Int) = buildJsonObject {
    put("ct", 24)
    put("cv", 0)
    put("platform", "yqq")
    put("g_tk", 5381)
    put("tmeLoginType", loginType)
    if (loginType == 0) put("tmeLoginMethod", 3)
    put("guid", guid)
    put("os", "android")
    put("os_ver", Build.VERSION.RELEASE)
    put("model", Build.MODEL)
    put("brand", Build.BRAND)
  }

  fun loadRegisteredDevice(): QqRegisteredDevice? {
    val raw = prefs.getString(KEY_REGISTERED_DEVICE, null) ?: return null
    return runCatching {
      QqRegisteredDevice.fromJson(parser.parseToJsonElement(raw) as? JsonObject)
    }.getOrNull()
  }

  fun saveRegisteredDevice(device: QqRegisteredDevice) {
    prefs.edit().putString(KEY_REGISTERED_DEVICE, device.toJson().toString()).apply()
  }

  companion object {
    private const val KEY_REGISTERED_DEVICE = "registered_android_device_v1"
  }
}

internal class QqVerificationRequired(val address: String) : IllegalStateException("需要腾讯安全验证")

internal class QqSmsRateLimitedException(message: String) : IllegalStateException(message)

internal object QqLoginProtocol {
  const val MOBILE_USER_AGENT = "QQMusic 14090008(android 10)"
  const val SECURITY_CALLBACK_URL = "https://cloudy.invalid/phone-security-done"
  private val CHINA_MOBILE_REGEX = Regex("^1[3-9][0-9]{9}$")
  private val SECURITY_CLIENT_SCHEMES = setOf(
    "qqmusic", "tme", "qm", "mqq", "mqqapi", "wtloginmqq", "jsbridge", "weixin", "intent",
  )

  /** Strips spaces/dashes and an optional `+86` / `0086` / `86` prefix from Mainland China numbers. */
  fun normalizePhone(raw: String): String {
    val digits = buildString(raw.length) {
      for (ch in raw) if (ch in '0'..'9') append(ch)
    }
    return when {
      digits.startsWith("0086") && digits.length == 15 -> digits.substring(4)
      digits.startsWith("86") && digits.length == 13 -> digits.substring(2)
      else -> digits
    }
  }

  fun isValidChinaPhone(raw: String): Boolean = CHINA_MOBILE_REGEX.matches(normalizePhone(raw))

  fun maskPhone(raw: String): String {
    val clean = normalizePhone(raw)
    if (clean.length != 11) return raw.trim()
    return "${clean.substring(0, 3)} **** ${clean.substring(7)}"
  }

  fun phoneRequest(phone: String, otp: String? = null): JsonObject {
    val normalized = normalizePhone(phone)
    require(CHINA_MOBILE_REGEX.matches(normalized)) { "请输入正确的 11 位手机号" }
    return buildJsonObject {
      put("module", "music.login.LoginServer")
      put("method", if (otp == null) "SendPhoneAuthCode" else "Login")
      put("param", buildJsonObject {
        put("phoneNo", normalized)
        if (otp == null) {
          put("areaCode", "86")
          put("tmeAppid", "qqmusic")
        } else {
          val cleanOtp = otp.trim()
          require(cleanOtp.matches(Regex("[0-9]{4,8}"))) { "请输入短信验证码" }
          put("code", cleanOtp)
          put("loginMode", 1)
        }
      })
    }
  }

  /** Accepts only HTTPS pages on official QQ and Tencent Music domains (port 443, no userinfo). */
  fun trustedVerification(raw: String): Boolean {
    val url = raw.trim().toHttpUrlOrNull() ?: return false
    if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty()) return false
    val host = url.host.lowercase()
    return host == "qq.com" || host.endsWith(".qq.com") ||
      host == "tencentmusic.com" || host.endsWith(".tencentmusic.com")
  }

  fun securityDisplayHost(raw: String): String =
    raw.trim().toHttpUrlOrNull()?.host?.lowercase()?.takeIf { it.isNotBlank() } ?: "QQ 音乐官方安全验证"

  /**
   * Detects when QQ's H5 verification page attempts to wake or return to the QQ Music client
   * (via custom URI scheme, client download/openapp URL, or our JS sentinel callback).
   */
  fun isSecurityClientJump(raw: String): Boolean {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return false
    if (trimmed == SECURITY_CALLBACK_URL) return true
    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase().orEmpty()
    if (scheme in SECURITY_CLIENT_SCHEMES) return true
    if (scheme == "http" || scheme == "https") {
      val host = uri.host?.lowercase().orEmpty()
      val path = uri.path?.lowercase().orEmpty()
      if ((host == "y.qq.com" || host.endsWith(".y.qq.com")) &&
        (path.contains("/download") || path.contains("/openapp") || path.contains("/apg"))
      ) {
        return true
      }
    }
    return false
  }

  /**
   * Idempotent monitor script injected into Tencent's verification WebView (adapted from Lilt's
   * `phoneSecurityPreloadScript`). Intercepts hidden iframe/anchor/window.open/location/close
   * client jumps AND observes Tencent Captcha completion messages so Cloudy can automatically
   * retry sending the SMS and dismiss the dialog once Tencent marks verification passed.
   */
  fun securityMonitorScript(): String = """
    (() => {
      if (window.__cloudyQqSecInstalled) return;
      window.__cloudyQqSecInstalled = true;
      const CALLBACK_URL = "$SECURITY_CALLBACK_URL";
      const WEB_SCHEMES = new Set(["http", "https", "about", "blob", "data", "javascript"]);
      const CLIENT_SCHEMES = new Set(["qqmusic", "tme", "qm", "mqq", "mqqapi", "wtloginmqq", "jsbridge", "weixin", "intent"]);

      function schemeOf(raw) {
        const s = String(raw || "").trim();
        const m = /^([a-zA-Z][a-zA-Z0-9+.-]*):/.exec(s);
        return m ? m[1].toLowerCase() : "";
      }
      function isExternalScheme(raw) {
        const sc = schemeOf(raw);
        return sc !== "" && !WEB_SCHEMES.has(sc);
      }
      function isClientJump(raw) {
        const sc = schemeOf(raw);
        if (CLIENT_SCHEMES.has(sc)) return true;
        try {
          const u = new URL(String(raw || ""), location.href);
          const h = u.hostname.toLowerCase();
          const p = u.pathname.toLowerCase();
          if ((h === "y.qq.com" || h.endsWith(".y.qq.com")) &&
            (p.includes("/download") || p.includes("/openapp") || p.includes("/apg"))) {
            return true;
          }
        } catch {}
        return false;
      }

      let lastNotify = 0;
      function notifyJump(raw) {
        const now = Date.now();
        if (now - lastNotify < 900) return;
        lastNotify = now;
        try {
          if (window.CloudyQqSecurity && typeof window.CloudyQqSecurity.onClientJump === "function") {
            window.CloudyQqSecurity.onClientJump(String(raw || ""));
            return;
          }
        } catch {}
        try { location.href = CALLBACK_URL; } catch {}
      }

      let lastProgress = 0;
      function notifyProgress(kind) {
        const now = Date.now();
        if (now - lastProgress < 1200) return;
        lastProgress = now;
        try {
          if (window.CloudyQqSecurity && typeof window.CloudyQqSecurity.onVerificationProgress === "function") {
            window.CloudyQqSecurity.onVerificationProgress(String(kind || ""));
          }
        } catch {}
      }

      function reportJump(raw) {
        if (!isClientJump(raw) && !isExternalScheme(raw)) return;
        notifyJump(raw);
      }

      const iframeSrc = Object.getOwnPropertyDescriptor(HTMLIFrameElement.prototype, "src");
      if (iframeSrc && iframeSrc.set) {
        Object.defineProperty(HTMLIFrameElement.prototype, "src", {
          configurable: true,
          enumerable: iframeSrc.enumerable,
          get: iframeSrc.get,
          set(v) {
            if (isExternalScheme(v) || isClientJump(v)) {
              reportJump(v);
              return;
            }
            return iframeSrc.set.call(this, v);
          },
        });
      }

      const origSetAttr = Element.prototype.setAttribute;
      Element.prototype.setAttribute = function(name, value) {
        const k = String(name || "").toLowerCase();
        if ((k === "src" || k === "href") && (isExternalScheme(value) || isClientJump(value))) {
          reportJump(value);
          return;
        }
        return origSetAttr.call(this, name, value);
      };

      function scrubNode(node) {
        if (!node || (node.nodeType !== 1 && node.nodeType !== 11)) return;
        if (node.tagName === "IFRAME") {
          const src = node.getAttribute("src");
          if (isExternalScheme(src) || isClientJump(src)) {
            node.removeAttribute("src");
            reportJump(src);
          }
        }
        if (typeof node.querySelectorAll === "function") {
          const frames = node.querySelectorAll("iframe[src]");
          for (const f of frames) {
            const src = f.getAttribute("src");
            if (isExternalScheme(src) || isClientJump(src)) {
              f.removeAttribute("src");
              reportJump(src);
            }
          }
        }
      }
      for (const method of ["appendChild", "insertBefore", "replaceChild"]) {
        const orig = Node.prototype[method];
        if (typeof orig === "function") {
          Node.prototype[method] = function(...args) {
            if (args[0]) scrubNode(args[0]);
            return orig.apply(this, args);
          };
        }
      }
      for (const method of ["append", "prepend"]) {
        const orig = Element.prototype[method];
        if (typeof orig === "function") {
          Element.prototype[method] = function(...args) {
            for (const a of args) scrubNode(a);
            return orig.apply(this, args);
          };
        }
      }

      const origClick = HTMLAnchorElement.prototype.click;
      if (typeof origClick === "function") {
        HTMLAnchorElement.prototype.click = function() {
          const href = this.getAttribute("href") || this.href;
          if (isExternalScheme(href) || isClientJump(href)) {
            reportJump(href);
            return;
          }
          return origClick.call(this);
        };
      }
      document.addEventListener("click", (e) => {
        const a = e.target && e.target.closest ? e.target.closest("a[href]") : null;
        if (!a) return;
        const href = a.getAttribute("href") || a.href;
        if (isExternalScheme(href) || isClientJump(href)) {
          e.preventDefault();
          e.stopImmediatePropagation();
          reportJump(href);
        }
      }, true);

      const origOpen = window.open;
      if (typeof origOpen === "function") {
        window.open = function(url, ...rest) {
          if (isExternalScheme(url) || isClientJump(url)) {
            reportJump(url);
            return null;
          }
          return origOpen.call(this, url, ...rest);
        };
      }
      const origClose = window.close;
      window.close = function() {
        notifyJump("window.close");
        try { if (typeof origClose === "function") return origClose.call(this); } catch {}
      };
      for (const method of ["assign", "replace"]) {
        try {
          const orig = Location.prototype[method];
          if (typeof orig === "function") {
            Location.prototype[method] = function(url) {
              if (isExternalScheme(url) || isClientJump(url)) {
                reportJump(url);
                return;
              }
              return orig.call(this, url);
            };
          }
        } catch {}
      }

      window.addEventListener("message", (e) => {
        try {
          const origin = String(e.origin || "").toLowerCase();
          if (origin && !origin.endsWith(".qq.com") && !origin.endsWith(".tencentmusic.com")) return;
          let payload = e.data;
          if (typeof payload === "string") {
            try { payload = JSON.parse(payload); } catch {}
          }
          const rawStr = typeof e.data === "string" ? e.data : JSON.stringify(payload || {});
          if (payload && typeof payload === "object") {
            const ret = payload.ret ?? payload.code ?? payload.result;
            const hasTicket = Boolean(payload.ticket || payload.randstr || payload.sig || payload.verifyResult);
            if ((ret === 0 || ret === "0") && hasTicket) {
              notifyProgress("captcha_ticket");
              return;
            }
          }
          if (/"ticket"\s*:\s*"[^"]+"/.test(rawStr) && /"ret"\s*:\s*0/.test(rawStr)) {
            notifyProgress("captcha_ticket");
          }
        } catch {}
      });

      function checkSuccessDom() {
        try {
          const text = (document.body && document.body.innerText) ? document.body.innerText : "";
          if (!text) return;
          if (/验证成功|安全验证已通过|安全验证通过|验证已完成|校验成功|已通过验证/.test(text)) {
            notifyProgress("dom_success");
          }
        } catch {}
      }
      if (typeof MutationObserver === "function" && document.documentElement) {
        const obs = new MutationObserver(() => checkSuccessDom());
        obs.observe(document.documentElement, { childList: true, subtree: true, characterData: true });
      }
      setTimeout(checkSuccessDom, 600);
    })();
  """.trimIndent()

  private fun verificationUrl(node: JsonObject): String {
    val data = node["data"] as? JsonObject
    val raw = listOf(
      data?.get("securityURL"),
      data?.get("securityUrl"),
      node["securityURL"],
      node["securityUrl"],
    ).mapNotNull { (it as? JsonPrimitive)?.content?.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
    check(trustedVerification(raw)) { "需要安全验证，请改用 QQ 扫码登录" }
    return raw
  }

  private fun nonZeroSubcode(node: JsonObject): Int? =
    (node["subcode"] as? JsonPrimitive)?.intOrNull?.takeIf { it != 0 }

  // Null means sent. A challenge is shown in the app and is never a login result.
  fun smsChallenge(response: JsonObject): String? {
    var node = response
    repeat(3) { step ->
      val rawCode = (node["code"] as? JsonPrimitive)?.intOrNull ?: error("短信响应不完整")
      val code = if (rawCode != 0) rawCode else (nonZeroSubcode(node) ?: 0)
      val data = node["data"] as? JsonObject
      when (code) {
        0 -> Unit
        20276 -> return verificationUrl(node)
        100001 -> throw QqSmsRateLimitedException("验证码发送过于频繁，请稍后再试（$code）")
        104604 -> throw QqSmsRateLimitedException("操作过于频繁，请稍后再试（$code）")
        20261 -> error("手机号格式有误，请检查后重试（$code）")
        20277, 20278, 20450 -> error("当前账号受限，请前往 QQ 音乐 App 处理（$code）")
        20279 -> error("登录设备数已达上限，请先在 QQ 音乐 App 中移除设备（$code）")
        else -> error("验证码发送失败（$code）")
      }
      if (step > 0 && data?.containsKey("code") != true && nonZeroSubcode(data ?: JsonObject(emptyMap())) == null) {
        return null
      }
      node = (if (step == 0) node["req_0"] as? JsonObject else data) ?: error("短信响应不完整")
    }
    error("短信响应异常")
  }

  fun redirect(url: String, state: String?): Pair<String, Boolean>? {
    val uri = url.toHttpUrlOrNull() ?: return null
    if (!uri.isHttps || uri.host != "y.qq.com" || uri.port != 443 ||
      uri.encodedPath != "/portal/wx_redirect.html" || uri.username.isNotEmpty() || uri.password.isNotEmpty()) return null
    fun single(name: String) = uri.queryParameterValues(name).singleOrNull()
    if (state != null && single("state") != state) return null
    val code = single("code")?.takeIf { it.matches(Regex("[a-zA-Z0-9_-]{16,256}")) } ?: return null
    return when (single("login_type")) {
      "1" -> code to false
      "2" -> code to true
      else -> null
    }
  }

  // Keep identity and session key from the same origin. Do not forward unrelated web cookies.
  fun musicCookie(raw: String): String? {
    fun field(name: String) = MultiAccountStore.parseCookieField(raw, name)
    val id = QqMusicApi.cleanNumericQQ(field("qqmusic_uin").ifBlank { field("uin") }
      .ifBlank { field("wxuin") }.ifBlank { field("p_uin") })
    val key = field("qqmusic_key").ifBlank { field("qm_keyst") }
    if (id.toLongOrNull()?.takeIf { it > 0 } == null || key.length < 8 || key.any { it.code !in 33..126 || it == ';' }) return null
    val type = field("tmeLoginType").toIntOrNull()?.takeIf { it > 0 } ?: if (field("wxuin").isNotBlank()) 1 else 2
    return "uin=$id; qm_keyst=$key; qqmusic_key=$key; tmeLoginType=$type"
  }

  fun extractMusicId(data: JsonObject): String {
    for (key in listOf("str_musicid", "musicid", "uin")) {
      val raw = (data[key] as? JsonPrimitive)?.takeIf { it.isString || it.content != "null" }?.content.orEmpty()
      val clean = QqMusicApi.cleanNumericQQ(raw)
      if (clean.isNotBlank() && clean != "0" && clean.toLongOrNull()?.let { it > 0L } == true) {
        return clean
      }
    }
    return ""
  }

  fun extractLoginType(data: JsonObject, defaultLoginType: Int): Int {
    val returned = (data["loginType"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 }
    return returned ?: defaultLoginType.takeIf { it > 0 } ?: 2
  }

  fun unpack(response: JsonObject): JsonObject {
    fun validate(node: JsonObject) {
      val rawCode = (node["code"] as? JsonPrimitive)?.intOrNull ?: error("QQ 音乐授权响应不完整")
      val code = if (rawCode != 0) rawCode else (nonZeroSubcode(node) ?: 0)
      if (code == 0) return
      if (code == 20276) throw QqVerificationRequired(verificationUrl(node))
      val message = when (code) {
        1000, 104400, 104401 -> "登录授权已过期，请重新授权"
        20261 -> "手机号或验证码格式有误，请检查后重试"
        20271 -> "验证码有误或已过期，请检查后重试"
        20272, 20274 -> "请检查 QQ 音乐账号绑定"
        20277, 20278, 20450 -> "当前账号受限，请前往 QQ 音乐 App 处理"
        20279 -> "登录设备数已达上限，请先在 QQ 音乐 App 中移除设备"
        100001 -> "验证码发送过于频繁，请稍后再试"
        104604 -> "操作过于频繁，请稍后再试"
        else -> "QQ 音乐登录失败"
      }
      error("$message ($code)")
    }
    validate(response)
    var node = (response["req_0"] ?: response["req"]) as? JsonObject ?: error("QQ 音乐未返回授权结果")
    repeat(2) { step ->
      validate(node)
      node = node["data"] as? JsonObject ?: error("QQ 音乐登录响应缺少数据")
      if ("code" !in node && nonZeroSubcode(node) == null) return node
      if ("musickey" in node || node["data"] !is JsonObject || step == 1) {
        validate(node)
        return node
      }
    }
    return node
  }
}
