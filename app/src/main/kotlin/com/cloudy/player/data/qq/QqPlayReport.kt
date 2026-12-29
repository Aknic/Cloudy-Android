package com.cloudy.player.data.qq

import com.cloudy.player.data.netease.UploadResult
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.InterruptedIOException
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * QQ Music playback telemetry uploader ported from `mytv-android/myMusic` (`data/playreport/QQPlayReport.kt`),
 * implementing the two official `y.qq.com` web player reporting endpoints:
 * - Play event count: `POST https://stat6.y.qq.com/sdk/fcgi-bin/sdk.fcg` (`cmd = "25"`, `int1 = 3`)
 * - Play duration image beacon: `GET https://stat6.y.qq.com/pc/fcgi-bin/cgi_music_webreport.fcg`
 */
internal class QqPlayReportUpload(
  base: OkHttpClient = OkHttpClient(),
  val guid: String = randomGuid(),
) {
  private val http = base.newBuilder()
    .followRedirects(false)
    .followSslRedirects(false)
    .retryOnConnectionFailure(false)
    .callTimeout(15, TimeUnit.SECONDS)
    .build()

  fun sendStart(
    songId: Long,
    cookie: String,
    fallbackAccountId: String,
    operTimeSec: Long = System.currentTimeMillis() / 1000L,
    active: () -> Boolean = { true },
  ): UploadResult {
    if (songId <= 0L || !active()) return UploadResult.CANCELLED
    val uin = extractUin(cookie, fallbackAccountId)
    val body = buildSdkBody(
      point = PLAY_COUNT_POINT,
      songId = songId,
      uin = uin,
      operTimeSec = operTimeSec,
      value = 0L,
      traceId = buildTraceId(),
    )
    return postJson(SDK_URL, body, cookie, active)
  }

  fun sendEnd(
    songId: Long,
    songMid: String,
    playSeconds: Int,
    startTimeSec: Long,
    cookie: String,
    fallbackAccountId: String,
    active: () -> Boolean = { true },
  ): UploadResult {
    if (songId <= 0L || !active()) return UploadResult.CANCELLED
    val uin = extractUin(cookie, fallbackAccountId)
    val url = buildWebReportUrl(
      songId = songId,
      songMid = songMid,
      uin = uin,
      guid = guid,
      playSeconds = playSeconds.coerceAtLeast(0).toLong(),
      startTimeSec = startTimeSec.coerceAtLeast(0L),
    )
    return getBeacon(url, cookie, active)
  }

  private fun getBeacon(url: String, cookie: String, active: () -> Boolean): UploadResult {
    if (!active()) return UploadResult.CANCELLED
    val builder = Request.Builder()
      .url(url)
      .header("User-Agent", QQ_REPORT_UA)
      .header("Referer", "https://y.qq.com/")
      .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
    if (cookie.isNotBlank()) builder.header("Cookie", cookie)
    return try {
      http.newCall(builder.build()).execute().use { res ->
        if (res.isSuccessful || res.code in 200..299 || res.code == 304) UploadResult.ACCEPTED
        else UploadResult.REFUSED
      }
    } catch (_: InterruptedIOException) {
      UploadResult.NETWORK
    } catch (_: IOException) {
      UploadResult.NETWORK
    } catch (_: Exception) {
      UploadResult.ERROR
    }
  }

  private fun postJson(url: String, jsonBody: String, cookie: String, active: () -> Boolean): UploadResult {
    if (!active()) return UploadResult.CANCELLED
    val builder = Request.Builder()
      .url(url)
      .header("User-Agent", QQ_REPORT_UA)
      .header("Referer", "https://y.qq.com/")
      .header("Origin", "https://y.qq.com")
      .post(jsonBody.toRequestBody(JSON_MEDIA))
    if (cookie.isNotBlank()) builder.header("Cookie", cookie)
    return try {
      http.newCall(builder.build()).execute().use { res ->
        if (res.isSuccessful) UploadResult.ACCEPTED else UploadResult.REFUSED
      }
    } catch (_: InterruptedIOException) {
      UploadResult.NETWORK
    } catch (_: IOException) {
      UploadResult.NETWORK
    } catch (_: Exception) {
      UploadResult.ERROR
    }
  }

  companion object {
    const val WEB_REPORT_URL = "https://stat6.y.qq.com/pc/fcgi-bin/cgi_music_webreport.fcg"
    const val SDK_URL = "https://stat6.y.qq.com/sdk/fcgi-bin/sdk.fcg"
    const val PLAY_COUNT_POINT = 3
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private const val QQ_REPORT_UA =
      "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    private const val GUID_CHARS = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private val secureRandom = SecureRandom()

    fun randomGuid(length: Int = 32): String = buildString(length) {
      repeat(length) { append(GUID_CHARS[secureRandom.nextInt(GUID_CHARS.length)]) }
    }

    fun buildTraceId(nowMs: Long = System.currentTimeMillis(), rand9: Int = Random.nextInt(100_000_000, 1_000_000_000)): String =
      "$nowMs$rand9"

    /**
     * Extracts numeric QQ UIN from cookie (`uin`, `p_uin`, `wxuin`), falling back to [fallbackAccountId]
     * and finally `"0"` when unavailable.
     */
    fun extractUin(cookie: String, fallbackAccountId: String = ""): String {
      val jar = cookie.split(';')
        .mapNotNull { part ->
          val idx = part.indexOf('=')
          if (idx <= 0) null else part.substring(0, idx).trim() to part.substring(idx + 1).trim()
        }
        .toMap()
      for (key in listOf("uin", "p_uin", "wxuin")) {
        val raw = jar[key].orEmpty().trim()
        if (raw.isNotEmpty()) {
          val digits = raw.trimStart('o', 'O').filter { it.isDigit() }.trimStart('0')
          if (digits.isNotEmpty() && digits.length < 14) return digits
        }
      }
      val fallbackDigits = fallbackAccountId.trim().trimStart('o', 'O').filter { it.isDigit() }.trimStart('0')
      if (fallbackDigits.isNotEmpty() && fallbackDigits.length < 14) return fallbackDigits
      return "0"
    }

    /**
     * Official `cgi_music_webreport.fcg` Image Beacon URL.
     * `Ftype` is `3` when track has a `songMid` (standard QQ song type 0), otherwise `1`.
     */
    fun buildWebReportUrl(
      songId: Long,
      songMid: String,
      uin: String,
      guid: String,
      playSeconds: Long,
      startTimeSec: Long,
    ): String {
      val fType = if (songMid.isNotBlank()) 3 else 1
      return buildString {
        append(WEB_REPORT_URL)
        append("?Count=1")
        append("&Fqq=").append(uin)
        append("&Fguid=").append(guid)
        append("&Ffromtag1=10050")
        append("&Ffromtag2=").append(songId)
        append("&Fsong_id=").append(songId)
        append("&Fplay_time=").append(playSeconds.coerceAtLeast(0L))
        append("&Fstart_time=").append(startTimeSec.coerceAtLeast(0L))
        append("&Ftype=").append(fType)
        append("&Fversion=1")
        append("&Fid1=0")
      }
    }

    /** Official `sdk.fcg` `cmd=25` play-event telemetry JSON payload. */
    fun buildSdkBody(
      point: Int = PLAY_COUNT_POINT,
      songId: Long,
      uin: String,
      operTimeSec: Long,
      value: Long = 0L,
      traceId: String = buildTraceId(),
    ): String = buildJsonObject {
      put(
        "common",
        buildJsonObject {
          put("_appid", "qqmusic")
          put("_uid", uin)
          put("_platform", 11)
          put("_account_source", "0")
          put("_channelid", "")
          put("_os", "pc")
          put("_app", "pc")
          put("_opertime", operTimeSec)
          put("_network_type", "")
        },
      )
      put(
        "items",
        buildJsonArray {
          add(
            buildJsonObject {
              put("cmd", "25")
              put("int1", point)
              put("str1", "")
              put("int2", songId)
              put("str2", "PC")
              put("int3", value)
              put("str3", "other")
              put("int4", 0)
              put("str5", "")
              put("str6", traceId)
              put("str7", "")
              put("str8", "")
              put("str9", "")
              put("str10", "")
            },
          )
        },
      )
    }.toString()
  }
}
