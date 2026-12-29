package com.cloudy.player

import androidx.test.platform.app.InstrumentationRegistry
import com.cloudy.player.data.qq.QqLoginDevice
import com.cloudy.player.data.netease.QrLoginState
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Test
import org.junit.Assume.assumeTrue

class QqLoginDeviceTest {
  private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as CloudyApplication

  @Test fun stableDevice() {
    val first = QqLoginDevice(app).comm(2)
    val second = QqLoginDevice(app).comm(1)
    check(first.getValue("guid") == second.getValue("guid"))
    check(first.getValue("model").jsonPrimitive.content == android.os.Build.MODEL)
    check(first.getValue("tmeLoginType").jsonPrimitive.int == 2)
    check(second.getValue("tmeLoginType").jsonPrimitive.int == 1)
  }

  @Test fun freshQrSession() {
    assumeTrue(InstrumentationRegistry.getArguments().getString("qqQr") == "true")
    runBlocking {
      val session = app.qqMusicApi.createQqQr()
      check(session.qrsig.isNotBlank() && session.pngBytes.isNotEmpty() && session.qrUrl.isNotBlank())
      check(app.qqMusicApi.pollQqQr(session.qrsig).state == QrLoginState.WAITING)
    }
  }

  @Test fun liveQimeiAndSessionBootstrap() {
    assumeTrue(InstrumentationRegistry.getArguments().getString("qqDeviceLive") == "true")
    runBlocking {
      val dev = app.qqMusicApi.ensureRegisteredDevice(forceRefresh = true)
      check(dev.qimei.isNotBlank() && dev.qimei36.isNotBlank()) { "QIMEI empty" }
      check(dev.uid.isNotBlank() && dev.sid.isNotBlank()) { "GetSession uid/sid empty" }
      val cached = app.qqMusicApi.ensureRegisteredDevice(forceRefresh = false)
      check(cached.qimei == dev.qimei && cached.uid == dev.uid && cached.sid == dev.sid) { "Cache mismatch" }
    }
  }
}
