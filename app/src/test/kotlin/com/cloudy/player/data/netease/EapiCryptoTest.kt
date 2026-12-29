package com.cloudy.player.data.netease

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EapiCryptoTest {

  @Test
  fun eapiEncrypt_producesDeterministicUppercaseHexAlignedTo16Bytes() {
    val path = "/api/login/qrcode/unikey"
    val body = """{"type":3}"""
    val enc1 = EapiCrypto.eapiEncrypt(path, body)
    val enc2 = EapiCrypto.eapiEncrypt(path, body)

    assertEquals(enc1, enc2)
    assertTrue(enc1.isNotEmpty())
    assertTrue(enc1.all { it in '0'..'9' || it in 'A'..'F' })
    // AES-128 block size is 16 bytes -> 32 hex chars per block
    assertEquals(0, enc1.length % 32)
  }

  @Test
  fun eapiHeaderMap_populatesDesktopFieldsAndCookies() {
    val devId = EapiCrypto.generateDeviceId()
    assertEquals(52, devId.length)
    assertTrue(devId.all { it in '0'..'9' || it in 'A'..'F' })

    val header = EapiCrypto.eapiHeaderMap(
      deviceId = devId,
      musicU = "tok123",
      nmtid = "",
      csrf = "csrf456",
      nowMillis = 1700000000123L,
    )
    assertEquals("pc", header["os"])
    assertEquals("3.1.17.204416", header["appver"])
    assertEquals("tok123", header["MUSIC_U"])
    assertEquals("csrf456", header["__csrf"])
    assertNull(header["NMTID"])
    assertEquals("1700000000123_0123", header["requestId"])
  }

  @Test
  fun parseCookieInput_handlesHeaderAndRawToken() {
    val fromHeader = SessionStore.parseCookieInput("Cookie: MUSIC_U=abc123; __csrf=xyz; OTHER=ignored")
    assertNotNull(fromHeader)
    assertEquals("abc123", fromHeader!!.musicU)
    assertEquals("xyz", fromHeader.csrf)

    val fromRaw = SessionStore.parseCookieInput("rawtoken999")
    assertNotNull(fromRaw)
    assertEquals("rawtoken999", fromRaw!!.musicU)

    assertNull(SessionStore.parseCookieInput("   "))
    assertNull(SessionStore.parseCookieInput("__csrf=only_csrf"))
  }

  @Test
  fun md5HexLower_matchesStandardTestVectors() {
    assertEquals("d41d8cd98f00b204e9800998ecf8427e", EapiCrypto.md5HexLower(""))
    assertEquals("900150983cd24fb0d6963f7d28e17f72", EapiCrypto.md5HexLower("abc"))
    assertEquals("e10adc3949ba59abbe56e057f20f883e", EapiCrypto.md5HexLower("123456"))
  }
}
