package com.cloudy.player.data.netease

import java.io.IOException
import java.net.SocketTimeoutException
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class PlayLogUploadTest {
  private val event = PlayReport(ReportSong(7, 125000, "exhigh", 0, null), 1725000000000)
  private val session = SessionCookies("test-only")
  private val hosts = mutableListOf<String>()
  private val bodies = mutableListOf<ByteArray>()

  // A terminal application interceptor consumes every request. No external I/O.
  private fun server(answer: (String) -> String) = PlayLogUpload(OkHttpClient.Builder().addInterceptor { chain ->
    val req = chain.request()
    hosts += req.url.host
    assertEquals("https", req.url.scheme)
    assertEquals("/api/clientlog/encrypt/upload", req.url.encodedPath)
    assertEquals("multiupload=true", req.url.query)
    assertEquals("POST", req.method)
    assertTrue(req.header("Cookie")!!.contains("os=pc"))
    assertTrue(req.header("User-Agent")!!.contains("Windows NT"))
    assertTrue(req.header("Cookie")!!.contains("MUSIC_U=test-only"))
    val buffer = Buffer()
    req.body!!.writeTo(buffer)
    bodies += buffer.snapshot().toByteArray()
    val payload = buffer.readString(Charsets.ISO_8859_1)
    assertTrue(payload.contains("name=\"file\""))
    assertTrue(payload.contains("\r\n\r\nNCBL"))
    val name = payload.substringAfter("filename=\"").substringBefore('"')
    assertTrue(name.startsWith("op_"))
    Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
      .body(answer(name).toResponseBody()).build()
  }.build())

  @Test fun onlyAcceptsMatchingFilename() {
    val ok = server { """{"code":200,"data":{"successfiles":["$it"]}}""" }
    assertEquals(UploadResult.ACCEPTED, ok.send(event, session, "unit") { true })
    assertEquals(listOf("clientlog3.music.163.com"), hosts)
    val refused = server { """{"code":200,"data":{"successfiles":["other"]}}""" }
    assertEquals(UploadResult.REFUSED, refused.send(event, session, "unit") { true })
    assertEquals(2, hosts.size)
  }

  @Test fun fallbackReusesTheSameFileAndOnlyOnTransportFailure() {
    val api = server {
      if (hosts.size == 1) throw IOException()
      """{"code":200,"data":{"successfiles":["$it"]}}"""
    }
    assertEquals(UploadResult.ACCEPTED, api.send(event, session, "unit") { true })
    assertEquals(listOf("clientlog3.music.163.com", "music.163.com"), hosts)
    assertArrayEquals(bodies.first(), bodies.last())
  }

  @Test fun neverSendsAfterOptOutOrWithoutLogin() {
    val api = server { error("Unexpected request") }
    assertEquals(UploadResult.CANCELLED, api.send(event, SessionCookies(), "unit") { true })
    assertEquals(UploadResult.CANCELLED, api.send(event, session, "unit") { false })
    assertTrue(hosts.isEmpty())
  }

  @Test fun avoidsResendingOnTimeoutOrAccountChange() {
    val timeout = server { throw SocketTimeoutException() }
    assertEquals(UploadResult.NETWORK, timeout.send(event, session, "unit") { true })
    assertEquals(1, hosts.size)
    var active = true
    val api = server { active = false; throw IOException() }
    assertEquals(UploadResult.CANCELLED, api.send(event, session, "unit") { active })
    assertEquals(2, hosts.size)
  }
}
