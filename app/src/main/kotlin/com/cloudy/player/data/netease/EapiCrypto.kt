package com.cloudy.player.data.netease

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Port of `internal/netease/eapi.go` from nya-owo/cloudy.
 */
object EapiCrypto {
  const val EAPI_DOMAIN = "https://interfacepc.music.163.com"
  const val WEB_API_BASE = "https://music.163.com"
  private const val EAPI_KEY = "e82ckenh8dichen8"

  const val EAPI_UA =
    "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Safari/537.36 Chrome/91.0.4472.164 NeteaseMusicDesktop/3.1.17.204416"
  const val WEB_UA =
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Safari/605.1.15"

  private const val HEX_UPPER = "0123456789ABCDEF"
  private const val HEX_LOWER = "0123456789abcdef"

  fun generateDeviceId(random: SecureRandom = SecureRandom()): String {
    val chars = CharArray(52)
    for (i in chars.indices) {
      chars[i] = HEX_UPPER[random.nextInt(16)]
    }
    return String(chars)
  }

  fun eapiHeaderMap(
    deviceId: String,
    musicU: String,
    nmtid: String,
    csrf: String,
    nowMillis: Long = System.currentTimeMillis(),
  ): Map<String, String> {
    val map = linkedMapOf(
      "osver" to "Microsoft-Windows-10-Professional-build-19045-64bit",
      "deviceId" to deviceId,
      "os" to "pc",
      "appver" to "3.1.17.204416",
      "versioncode" to "140",
      "mobilename" to "",
      "buildver" to (nowMillis / 1000L).toString(),
      "resolution" to "1920x1080",
      "channel" to "netease",
      "requestId" to "${nowMillis}_${(nowMillis % 1000L).toString().padStart(4, '0')}",
      "__csrf" to csrf,
    )
    if (musicU.isNotEmpty()) map["MUSIC_U"] = musicU
    if (nmtid.isNotEmpty()) map["NMTID"] = nmtid
    return map
  }

  fun eapiHeaderJson(header: Map<String, String>): JsonObject = buildJsonObject {
    header.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
  }

  fun eapiCookieHeader(header: Map<String, String>): String =
    header.entries.joinToString("; ") { (k, v) ->
      "${urlEncode(k)}=${urlEncode(v)}"
    }

  fun md5HexLower(text: String): String {
    val digestBytes = MessageDigest.getInstance("MD5").digest(text.toByteArray(StandardCharsets.UTF_8))
    return toHexLower(digestBytes)
  }

  /**
   * Seals [path] + [jsonText] with AES-128-ECB/PKCS5Padding and uppercase hex,
   * matching `eapiEncrypt` in `internal/netease/eapi.go`.
   */
  fun eapiEncrypt(path: String, jsonText: String): String {
    val digestHex = md5HexLower("nobody${path}use${jsonText}md5forencrypt")
    val plain = "$path-36cd479b6b5-$jsonText-36cd479b6b5-$digestHex"
      .toByteArray(StandardCharsets.UTF_8)

    val keySpec = SecretKeySpec(EAPI_KEY.toByteArray(StandardCharsets.US_ASCII), "AES")
    val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
    cipher.init(Cipher.ENCRYPT_MODE, keySpec)
    val encrypted = cipher.doFinal(plain)
    return toHexUpper(encrypted)
  }

  private fun urlEncode(value: String): String =
    URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

  private fun toHexLower(bytes: ByteArray): String {
    val out = CharArray(bytes.size * 2)
    for (i in bytes.indices) {
      val v = bytes[i].toInt() and 0xFF
      out[i * 2] = HEX_LOWER[v ushr 4]
      out[i * 2 + 1] = HEX_LOWER[v and 0x0F]
    }
    return String(out)
  }

  private fun toHexUpper(bytes: ByteArray): String {
    val out = CharArray(bytes.size * 2)
    for (i in bytes.indices) {
      val v = bytes[i].toInt() and 0xFF
      out[i * 2] = HEX_UPPER[v ushr 4]
      out[i * 2 + 1] = HEX_UPPER[v and 0x0F]
    }
    return String(out)
  }
}
