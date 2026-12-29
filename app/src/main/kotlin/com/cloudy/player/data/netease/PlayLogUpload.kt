// SPDX-FileCopyrightText: 2026 Cloudy contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// Android port of nya-owo/cloudy-netease src/ncbl.ts (3bf672a).
package com.cloudy.player.data.netease

import java.io.IOException
import java.io.InterruptedIOException
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString.Companion.toByteString

internal enum class UploadResult { ACCEPTED, REFUSED, NETWORK, CANCELLED, ERROR }

internal class PlayLogUpload(base: OkHttpClient = OkHttpClient()) {
  private val http = base.newBuilder().followRedirects(false).followSslRedirects(false)
    .retryOnConnectionFailure(false).callTimeout(15, TimeUnit.SECONDS).build()
  private val random = SecureRandom()
  private fun randomBytes(size: Int) = ByteArray(size).also(random::nextBytes)
  private fun hex(size: Int) = randomBytes(size).toByteString().hex()

  // Called from a single IO worker. Never retain a log file or log the response or credentials.
  fun send(report: PlayReport, cookies: SessionCookies, deviceId: String, active: () -> Boolean): UploadResult {
    if (!cookies.hasSession || !active()) return UploadResult.CANCELLED
    val meta = linkedMapOf(
      "JSESSIONID-WYYY" to "", "MUSIC_U" to cookies.musicU, "NMTID" to cookies.nmtid,
      "WEVNSM" to "1.0.0", "WNMCID" to "${hex(3)}.${report.timestamp}.01.0", "__csrf" to cookies.csrf,
      "_iuqxldmzr_" to "33", "_ntes_nnid" to ",", "_ntes_nuid" to "",
      "appver" to "3.1.17.204416", "channel" to "netease", "clientSign" to "",
      "deviceId" to deviceId, "mode" to "", "ntes_kaola_ad" to "1",
      "os" to "pc", "osver" to "Microsoft-Windows-10-Professional-build-19045-64bit",
    )
    val cookie = meta.entries.joinToString("; ") { (k,v) ->
      "$k=$v" + if (k == "__csrf") "; __remember_me=true" else ""
    }
    val uuid = randomBytes(16)
    uuid[6] = ((uuid[6].toInt() and 15) or 64).toByte()
    uuid[8] = ((uuid[8].toInt() and 63) or 128).toByte()
    val file = Ncbl.encode(EapiCrypto.eapiHeaderJson(meta).toString().toByteArray(), report.body(),
      randomBytes(32), uuid, random.nextInt(65536))
    val name = "op_${10000 + random.nextInt(90000)}_0_${1 + (random.nextInt().toLong() and 0xffffffffL)}"
    val body = MultipartBody.Builder(hex(16)).setType(MultipartBody.FORM)
      .addFormDataPart("file", name, file.toRequestBody("multipart/form-data".toMediaType())).build()
    val site = EapiCrypto.WEB_API_BASE
    for (host in listOf("https://clientlog3.music.163.com", site)) {
      if (!active()) return UploadResult.CANCELLED
      val request = Request.Builder().url("$host/api/clientlog/encrypt/upload?multiupload=true")
        .header("Cookie", cookie).header("Referer", "$site/di")
        .header("User-Agent", EapiCrypto.EAPI_UA).header("Accept-Language", "zh-CN,zh;q=0.8")
        .post(body).build()
      val response = try {
        http.newCall(request).execute()
      } catch (_: InterruptedIOException) {
        return UploadResult.NETWORK
      } catch (_: IOException) {
        continue
      }
      // A response, even a rejection, is final. Never replay it on the fallback host.
      response.use {
        if (!it.isSuccessful) return UploadResult.REFUSED
        val accepted = runCatching {
          val root = Json.parseToJsonElement(it.body?.string().orEmpty()).jsonObject
          val files = root["data"]?.jsonObject?.get("successfiles")?.jsonArray
          root["code"]?.jsonPrimitive?.intOrNull == 200 && files?.contains(JsonPrimitive(name)) == true
        }.getOrDefault(false)
        return if (accepted) UploadResult.ACCEPTED else UploadResult.REFUSED
      }
    }
    return UploadResult.NETWORK
  }
}
