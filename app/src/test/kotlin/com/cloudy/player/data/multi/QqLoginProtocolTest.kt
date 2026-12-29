package com.cloudy.player.data.multi

import com.cloudy.player.data.qq.QqLoginProtocol
import com.cloudy.player.data.qq.QqQimeiEnvelope
import com.cloudy.player.data.qq.QqRegisteredDevice
import com.cloudy.player.data.qq.QqSmsRateLimitedException
import com.cloudy.player.data.qq.QqVerificationRequired
import java.security.SecureRandom
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class QqLoginProtocolTest {
  @Test fun exactCallbackAndUniqueState() {
    val url = "https://y.qq.com/portal/wx_redirect.html?login_type=1&code=0123456789abcdef&state=one"
    assertEquals("0123456789abcdef" to false, QqLoginProtocol.redirect(url, "one"))
    assertNull(QqLoginProtocol.redirect(url, "two"))
    assertNull(QqLoginProtocol.redirect(url + "&state=one", "one"))
    assertNull(QqLoginProtocol.redirect(url + "&code=0123456789abcdef", "one"))
    assertNull(QqLoginProtocol.redirect(url.replace("y.qq.com","y.qq.com.example.org"), "one"))
    assertNull(QqLoginProtocol.redirect(url.replace("https:", "http:"), "one"))
  }

  @Test fun nestedResponseAndAccountLimits() {
    fun read(data: String) = QqLoginProtocol.unpack(Json.parseToJsonElement(
      """{"code":0,"req_0":{"code":0,"data":$data}}"""
    ).jsonObject)
    val data = """{"musicid":123,"musickey":"sample-key"}"""
    assertEquals(read(data),read("""{"code":0,"data":$data}"""))
    val error = runCatching { read("""{"code":20279,"data":{}}""") }.exceptionOrNull()
    assertTrue(error?.message.orEmpty().contains("设备数"))
    val subcodeErr = runCatching {
      QqLoginProtocol.unpack(Json.parseToJsonElement(
        """{"code":0,"req_0":{"code":0,"subcode":20271,"data":{}}}"""
      ).jsonObject)
    }.exceptionOrNull()
    assertTrue(subcodeErr?.message.orEmpty().contains("验证码"))
    val getSessionReply = QqLoginProtocol.unpack(Json.parseToJsonElement(
      """{"code":0,"req_0":{"code":0,"data":{"code":0,"session":{"uid":"u123","sid":"s456"}}}}"""
    ).jsonObject)
    assertEquals("u123", getSessionReply["session"]?.jsonObject?.get("uid")?.jsonPrimitive?.content)
  }

  @Test fun sessionFieldsStayScoped() {
    val cookie = QqLoginProtocol.musicCookie("qqmusic_uin=o00123; qm_keyst=sample-key; other=unrelated")
    assertEquals("uin=123; qm_keyst=sample-key; qqmusic_key=sample-key; tmeLoginType=2",cookie)
    assertNull(QqLoginProtocol.musicCookie("uin=123"))
    assertNull(QqLoginProtocol.musicCookie("not_uin=123; qm_keyst=sample-key"))
    // Zero tmeLoginType falls back to 2 (never persisted as 0).
    assertEquals(
      "uin=123; qm_keyst=sample-key; qqmusic_key=sample-key; tmeLoginType=2",
      QqLoginProtocol.musicCookie("uin=123; qqmusic_key=sample-key; tmeLoginType=0"),
    )
  }

  @Test fun extractMusicIdPrefersStrMusicIdAndSkipsZero() {
    val strFirst = Json.parseToJsonElement("""{"musicid":0,"str_musicid":"11529215046","loginType":0}""").jsonObject
    assertEquals("11529215046", QqLoginProtocol.extractMusicId(strFirst))
    assertEquals(2, QqLoginProtocol.extractLoginType(strFirst, defaultLoginType = 0))

    val numericOnly = Json.parseToJsonElement("""{"musicid":987654321,"loginType":1}""").jsonObject
    assertEquals("987654321", QqLoginProtocol.extractMusicId(numericOnly))
    assertEquals(1, QqLoginProtocol.extractLoginType(numericOnly, defaultLoginType = 2))
  }

  @Test fun verificationOnlyAcceptsTrustedPages() {
    listOf("http://ssl.qq.com", "https://user@ssl.qq.com", "https://ssl.qq.com:444",
      "mqqapi://login", "https://qq.com.example.org", "https://notqq.com/verify").forEach {
      assertFalse(QqLoginProtocol.trustedVerification(it))
    }
    listOf(
      "https://qq.com/verify",
      "https://accounts.qq.com/safe/verify?sid=1",
      "https://y.qq.com/m/client/verify.html",
      "https://verify.tencentmusic.com/captcha",
    ).forEach {
      assertTrue("expected trusted: $it", QqLoginProtocol.trustedVerification(it))
    }
    val challenge = Json.parseToJsonElement(
      """{"code":0,"req_0":{"code":0,"data":{"code":20276,"data":{"securityURL":"https://captcha.qq.com/check"}}}}"""
    ).jsonObject
    assertEquals("https://captcha.qq.com/check", QqLoginProtocol.smsChallenge(challenge))
    val camelCaseChallenge = Json.parseToJsonElement(
      """{"code":0,"req_0":{"code":20276,"data":{"securityUrl":"https://verify.tencentmusic.com/captcha"}}}"""
    ).jsonObject
    assertEquals("https://verify.tencentmusic.com/captcha", QqLoginProtocol.smsChallenge(camelCaseChallenge))
    val result = runCatching { QqLoginProtocol.unpack(challenge) }.exceptionOrNull()
    assertTrue(result is QqVerificationRequired)
  }

  @Test fun securityClientJumpDetectionMatchesLilt() {
    listOf(
      "qqmusic://qq.com/ui/closeWebview",
      "tme://verify/done",
      "jsbridge://close",
      "mqqapi://forward/url",
      "intent://qqmusic/#Intent;end",
      "https://y.qq.com/m/download/index.html",
      "https://i.y.qq.com/m/openapp/verify",
      QqLoginProtocol.SECURITY_CALLBACK_URL,
    ).forEach {
      assertTrue("expected client jump: $it", QqLoginProtocol.isSecurityClientJump(it))
    }
    listOf(
      "https://accounts.qq.com/safe/verify?sid=1",
      "https://t.captcha.qq.com/cap_union_new_show",
      "https://y.qq.com/m/client/verify/index.html",
      "https://verify.tencentmusic.com/captcha",
    ).forEach {
      assertFalse("expected non-jump: $it", QqLoginProtocol.isSecurityClientJump(it))
    }
  }

  @Test fun normalizeAndMaskPhone() {
    assertEquals("13800138000", QqLoginProtocol.normalizePhone(" +86 138-0013-8000 "))
    assertEquals("13800138000", QqLoginProtocol.normalizePhone("008613800138000"))
    assertEquals("13800138000", QqLoginProtocol.normalizePhone("8613800138000"))
    assertEquals("138 **** 8000", QqLoginProtocol.maskPhone("13800138000"))
  }

  @Test fun phoneFlow() {
    val phone = "13800000000"
    assertEquals("SendPhoneAuthCode", QqLoginProtocol.phoneRequest(phone)["method"]?.jsonPrimitive?.content)
    assertEquals("012345", QqLoginProtocol.phoneRequest(phone,"012345")["param"]?.jsonObject?.get("code")?.jsonPrimitive?.content)
    fun challenge(code: Int, host: String) = QqLoginProtocol.smsChallenge(Json.parseToJsonElement(
      """{"code":0,"req_0":{"code":$code,"data":{"securityURL":"https://$host/"}}}"""
    ).jsonObject)
    assertNull(challenge(0, "example.org"))
    assertEquals("https://captcha.qq.com/",challenge(20276,"captcha.qq.com"))
    assertTrue(runCatching { challenge(20276,"qq.com.example.org") }.isFailure)
    assertTrue(runCatching { challenge(100001,"captcha.qq.com") }.exceptionOrNull() is QqSmsRateLimitedException)
  }

  @Test fun registeredDeviceAndQimeiEnvelopeRoundTrip() {
    val device = QqRegisteredDevice.create(SecureRandom())
    assertEquals(16, device.androidId.length)
    assertEquals(32, device.openUdid.length)
    assertEquals(15, device.imei.length)

    val envelope = QqQimeiEnvelope.build(device, nowMs = 1_760_000_000_000L, random = SecureRandom())
    assertEquals("GetQimei", envelope.headers["Method"])
    assertEquals("qimei_qq_android", envelope.headers["Appid"])
    assertEquals("QQMusic", envelope.headers["User-Agent"])
    val parsedBody = Json.parseToJsonElement(envelope.body).jsonObject
    val qp = parsedBody["qimeiParams"]?.jsonObject
    assertNotNull(qp)
    assertTrue(qp?.get("key")?.jsonPrimitive?.content.orEmpty().length > 40)
    assertTrue(qp?.get("params")?.jsonPrimitive?.content.orEmpty().length > 40)
    assertEquals(32, qp?.get("sign")?.jsonPrimitive?.content.orEmpty().length)

    // Stringified nested JSON reply from Tencent's QimeiProxy.
    val sampleReply = """{"data":"{\"data\":{\"q16\":\"q16-sample-id\",\"q36\":\"q36-sample-id\"}}"}"""
    assertEquals("q16-sample-id" to "q36-sample-id", QqQimeiEnvelope.parse(sampleReply.toByteArray()))

    val hydrated = device.copy(qimei = "q16-sample-id", qimei36 = "q36-sample-id", uid = "u1", sid = "s1", sessionAtMs = 1000L)
    val restored = QqRegisteredDevice.fromJson(hydrated.toJson())
    assertEquals(hydrated, restored)
    val comm = hydrated.comm(mapOf("tmeLoginMethod" to JsonPrimitive(3), "tmeLoginType" to JsonPrimitive(0)))
    assertEquals(11, comm["ct"]?.jsonPrimitive?.int)
    assertEquals(14090008, comm["cv"]?.jsonPrimitive?.int)
    assertEquals("q16-sample-id", comm["QIMEI"]?.jsonPrimitive?.content)
    assertEquals("q36-sample-id", comm["QIMEI36"]?.jsonPrimitive?.content)
    assertEquals("u1", comm["uid"]?.jsonPrimitive?.content)
    assertEquals("s1", comm["sid"]?.jsonPrimitive?.content)
    assertEquals(3, comm["tmeLoginMethod"]?.jsonPrimitive?.int)
    assertEquals(0, comm["tmeLoginType"]?.jsonPrimitive?.int)
  }
}
