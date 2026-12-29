package com.cloudy.player.data.multi

import com.cloudy.player.data.bilibili.BilibiliMusicApi
import com.cloudy.player.data.netease.AppPreferences
import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.data.netease.Track
import com.cloudy.player.data.qq.QqMusicApi
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.util.Base64
import javax.crypto.Cipher

class PlaylistAndMobileLoginTest {

  private fun track(platform: MusicPlatform, id: Long, sourceId: String, name: String): Track =
    Track(id = id, name = name, platform = platform, sourceId = sourceId)

  @Test
  fun moveItemAndPinToTopPreserveElements() {
    val items = listOf("A", "B", "C", "D")
    assertEquals(listOf("A", "C", "B", "D"), MultiAccountStore.moveItem(items, 1, 2))
    assertEquals(listOf("D", "A", "B", "C"), MultiAccountStore.pinItemToTop(items, 3))
    assertEquals(items, MultiAccountStore.pinItemToTop(items, 0))
    assertEquals(items, MultiAccountStore.moveItem(items, -1, 2))
  }

  @Test
  fun applyTrackOrderPlacesKnownKeysFirstAndKeepsNewTracks() {
    val a = track(MusicPlatform.NETEASE, 1L, "1", "One")
    val b = track(MusicPlatform.QQ, -2L, "midB", "Two")
    val c = track(MusicPlatform.BILIBILI, -3L, "BV1xx", "Three")
    val d = track(MusicPlatform.NETEASE, 4L, "4", "Four")

    val reordered = MultiAccountStore.applyTrackOrder(
      tracks = listOf(a, b, c, d),
      orderedKeys = listOf(c.trackKey, a.trackKey),
    )
    assertEquals(listOf(c, a, b, d), reordered)
  }

  @Test
  fun shareUrlsMatchEachPlatform() {
    assertEquals(
      "https://music.163.com/song?id=12345",
      track(MusicPlatform.NETEASE, 12345L, "", "NCM").shareUrl(),
    )
    assertEquals(
      "https://y.qq.com/n/ryqq/songDetail/001abc",
      track(MusicPlatform.QQ, -10L, "001abc|media99", "QQ").shareUrl(),
    )
    assertEquals(
      "https://www.bilibili.com/video/BV1Test123",
      track(MusicPlatform.BILIBILI, -20L, "BV1Test123:9876", "Bili").shareUrl(),
    )
    assertEquals(
      "https://www.bilibili.com/audio/au556677",
      track(MusicPlatform.BILIBILI, -21L, "au:556677", "BiliAu").shareUrl(),
    )
    assertEquals(
      "",
      Track(id = -30L, name = "Local", localUri = "content://media/1").shareUrl(),
    )
  }

  @Test
  fun qqOAuthRedirectExtractorDetectsQqAndWeChatCodes() {
    val qqCode = "0123456789ABCDEF0123456789ABCDEF"
    val qqUrl = "https://y.qq.com/portal/wx_redirect.html?login_type=1&surl=https://y.qq.com/&code=$qqCode&state=xyz"
    val qqParsed = QqMusicApi.extractOAuthCodeFromRedirect(qqUrl)
    assertNotNull(qqParsed)
    assertEquals(qqCode, qqParsed!!.first)
    assertFalse(qqParsed.second)

    val wxCode = "081wxCodeSampleToken9988"
    val wxUrl = "https://y.qq.com/portal/wx_redirect.html?login_type=2&code=$wxCode&state=STATE"
    val wxParsed = QqMusicApi.extractOAuthCodeFromRedirect(wxUrl)
    assertNotNull(wxParsed)
    assertEquals(wxCode, wxParsed!!.first)
    assertTrue(wxParsed.second)

    assertNull(QqMusicApi.extractOAuthCodeFromRedirect("https://example.com/?code=$qqCode"))
  }

  @Test
  fun bilibiliDeepLinkAndRsaPasswordEncryptionRoundTrip() {
    val qrUrl = "https://passport.bilibili.com/h5-app/passport/login/scan?navhide=1&qrcode_key=abc123"
    val deep = BilibiliMusicApi.biliAppDeepLink(qrUrl)
    assertTrue(deep.startsWith("bilibili://browser/?url="))
    assertTrue(deep.contains("qrcode_key%3Dabc123"))

    val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }
    val pair = kpg.generateKeyPair()
    val pem = buildString {
      appendLine("-----BEGIN PUBLIC KEY-----")
      appendLine(Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(pair.public.encoded))
      append("-----END PUBLIC KEY-----")
    }
    val hash = "a1b2c3d4"
    val plainPwd = "Secret#2026"
    val encryptedB64 = BilibiliMusicApi.encryptRsaPassword(pem, hash, plainPwd)
    val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding").apply {
      init(Cipher.DECRYPT_MODE, pair.private)
    }
    val decrypted = String(cipher.doFinal(Base64.getDecoder().decode(encryptedB64)), Charsets.UTF_8)
    assertEquals(hash + plainPwd, decrypted)
  }

  @Test
  fun appPreferencesCustomBackgroundDefaultsAreSafe() {
    val prefs = AppPreferences()
    assertEquals("", prefs.customBgPath)
    assertEquals("", prefs.customBgLabel)
    assertTrue(prefs.customBgDim in 0f..0.75f)
    assertEquals(0f, prefs.customBgBlur, 0.0001f)
  }

  @Test
  fun qqQrPixelDecodeRoundTrip() {
    val qrUrl = "http://txz.qq.com/p?k=nHOYVz*7I1OiEXLr&f=716027609"
    val matrix = QRCodeWriter().encode(qrUrl, BarcodeFormat.QR_CODE, 200, 200)
    val pixels = IntArray(200 * 200) { idx ->
      val x = idx % 200
      val y = idx / 200
      if (matrix.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    }
    assertEquals(qrUrl, QqMusicApi.decodeQrFromPixels(pixels, 200, 200))
  }
}
