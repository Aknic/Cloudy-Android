package com.cloudy.player.ui

import com.cloudy.player.data.multi.mergeRecentPlaysEqualPriority
import com.cloudy.player.data.netease.*
import com.cloudy.player.data.qq.QqMusicApi
import com.cloudy.player.data.qq.QqPlayReportUpload
import com.cloudy.player.lyrics.JapaneseRomaji
import com.cloudy.player.lyrics.LyricParser
import com.cloudy.player.player.detectImageFormat
import com.cloudy.player.player.directorySizeBytes
import com.cloudy.player.player.highResCoverCandidates
import com.cloudy.player.ui.mochi.DIRECTION_HORIZONTAL_ALLOW
import com.cloudy.player.ui.mochi.DIRECTION_UNDECIDED
import com.cloudy.player.ui.mochi.DIRECTION_VERTICAL_LOCK
import com.cloudy.player.ui.mochi.classifyDirectionalScroll
import com.cloudy.player.ui.mochi.cloudyHorizontalOverscrollSpec
import com.cloudy.player.ui.mochi.cloudyMochiMaterials
import com.cloudy.player.ui.mochi.cloudyOverscrollSpec
import com.cloudy.player.ui.nowplaying.resolveLyricFontSizes
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import ui.feice.mochi.theme.MochiGlassStyle
import androidx.compose.ui.unit.dp
import com.cloudy.player.ui.visual.WindowLayoutMode
import com.cloudy.player.ui.visual.atSpeed
import com.cloudy.player.ui.visual.computeAdaptiveMetrics
import androidx.compose.animation.core.SpringSpec
import ui.feice.mochi.anim.MochiMotionTokens
import java.io.File

class MochiMaterialTest {
  @Test fun speedScalesSpringsWithoutChangingBounce() {
    val pop = MochiMotionTokens.Pop as SpringSpec<Float>
    assertSame(pop, pop.atSpeed(Float.NaN))
    val fast = pop.atSpeed(3f) as SpringSpec<Float>
    assertEquals(pop.stiffness * 4f, fast.stiffness, 0.001f)
    assertEquals(pop.dampingRatio, fast.dampingRatio, 0f)
    assertEquals(pop.visibilityThreshold, fast.visibilityThreshold)
  }

  @Test fun independentSurfacesAndRendererFallback() {
    val prefs = AppPreferences(barGlassKind = GlassKind.LIQUID, panelGlassKind = GlassKind.FROSTED,
      menuGlassKind = GlassKind.LIQUID, dialogGlassKind = GlassKind.PLAIN)
    val material = cloudyMochiMaterials(prefs)
    assertEquals(MochiGlassStyle.Regular, material.bar?.style)
    assertEquals(MochiGlassStyle.Frosted, material.control?.style)
    assertEquals(MochiGlassStyle.Thick, material.menu?.style)
    assertEquals(material.menu, material.sheet)
    assertNull(material.alert)
    assertFalse(cloudyMochiMaterials(prefs.copy(powerSaver = true)).anyGlass)
    assertFalse(cloudyMochiMaterials(prefs.copy(mochiGlass = false)).anyGlass)
  }

  @Test fun upgradeRetainsOpticsAndSelection() {
    val prefs = Json.decodeFromString(AppPreferences.serializer(), """{"glassRefraction":0.78,"glassAlpha":0.26}""")
    assertTrue(prefs.mochiGlass)
    assertEquals(256, prefs.coverCacheMb)
    val old = prefs.copy(mochiGlass = false, coverCacheMb = 512)
    val restored = Json.decodeFromString(AppPreferences.serializer(), Json.encodeToString(AppPreferences.serializer(), old))
    assertFalse(restored.mochiGlass)
    assertEquals(512, restored.coverCacheMb)
    assertEquals(prefs, restored.copy(mochiGlass = true, coverCacheMb = 256))
  }

  @Test fun overscrollSpecRespondsToMotionSettings() {
    val full = cloudyOverscrollSpec(AppPreferences(motionLevel = MotionLevel.FULL, motionSpeed = 1f))
    val lite = cloudyOverscrollSpec(AppPreferences(motionLevel = MotionLevel.LITE, motionSpeed = 1f))
    val off = cloudyOverscrollSpec(AppPreferences(motionLevel = MotionLevel.OFF))
    val saver = cloudyOverscrollSpec(AppPreferences(powerSaver = true))
    assertTrue(full.rubberBand > lite.rubberBand)
    assertTrue(lite.rubberBand > off.rubberBand)
    // Critically damped (>= 1f) prevents zero-crossing overshoots that block reverse scrolling from list edges.
    assertTrue(full.dampingRatio >= 1f)
    assertTrue(lite.dampingRatio >= 1f)
    assertTrue(off.dampingRatio >= 1f)
    assertEquals(off, saver)
  }

  @Test fun highResCoverCandidatesAndFormatDetection() {
    val qq = highResCoverCandidates("https://y.gtimg.cn/music/photo_new/T002R300x300M000abc.jpg")
    assertEquals("https://y.gtimg.cn/music/photo_new/T002R800x800M000abc.jpg", qq.first())
    assertTrue(qq.any { "T002R500x500M000" in it })

    val bili = highResCoverCandidates("https://i2.hdslb.com/bfs/archive/test.jpg@384w_384h_1c_1s.webp")
    assertEquals("https://i2.hdslb.com/bfs/archive/test.jpg", bili.first())
    assertTrue(bili.contains("https://i0.hdslb.com/bfs/archive/test.jpg"))

    val ncm = highResCoverCandidates("http://p1.music.126.net/xyz/123.jpg")
    assertEquals("https://p1.music.126.net/xyz/123.jpg", ncm.first())

    val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    assertEquals("png" to "image/png", detectImageFormat(png, null))
    val webp = "RIFF\u0000\u0000\u0000\u0000WEBPxxxx".toByteArray()
    assertEquals("webp" to "image/webp", detectImageFormat(webp, null))
    assertEquals("jpg" to "image/jpeg", detectImageFormat(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0, 0), null))

    val tmp = File(System.getProperty("java.io.tmpdir"), "cloudy_cover_cache_test_${System.nanoTime()}").apply { mkdirs() }
    try {
      File(tmp, "a.bin").writeBytes(ByteArray(123))
      File(tmp, "b.bin").writeBytes(ByteArray(77))
      assertEquals(200L, directorySizeBytes(tmp))
    } finally {
      tmp.deleteRecursively()
    }
  }

  @Test fun japaneseRomajiAndMultiPlatformLyricEnrichment() {
    assertTrue(JapaneseRomaji.containsJapaneseKana("君の知らない物語"))
    assertFalse(JapaneseRomaji.containsJapaneseKana("中文纯汉字歌词"))
    assertTrue(JapaneseRomaji.looksForeignToChinese("君の知らない物語"))
    assertFalse(JapaneseRomaji.looksForeignToChinese("今天天气真不错"))

    val rom = JapaneseRomaji.toRomaji("君の知らない物語")
    assertTrue(rom.contains("kimi"))
    assertTrue(rom.contains("shiranai"))
    assertTrue(rom.contains("monogatari"))
    assertEquals("arigatou", JapaneseRomaji.toRomaji("ありがとう"))
    assertEquals("kitte", JapaneseRomaji.toRomaji("きって"))
    assertEquals("koohii", JapaneseRomaji.toRomaji("コーヒー"))

    val qqNormalized = QqMusicApi.normalizeQqLyricText(
      """<Lyric_1 LyricContent="[12340,2100]ki(12340,200)mi(12540,200)&#10;[15000,1800]it&apos;s(15000,300)"/>""",
    )
    assertTrue(qqNormalized.contains("[00:12.34]kimi"))
    assertTrue(qqNormalized.contains("[00:15.00]it's"))

    val qqBuilt = LyricParser.buildLyrics(
      lrc = "[00:10.00]君の知らない物語\n[00:15.00]ありがとう",
      translation = "[00:10.00]//\n[00:15.00]谢谢你",
    )
    assertEquals("", qqBuilt[0].translation)
    assertEquals("谢谢你", qqBuilt[1].translation)

    val peerBuilt = LyricParser.buildLyrics(
      lrc = "[00:14.00]君の知らない物語",
      translation = "[00:14.00]你所不知道的故事",
      roman = "[00:14.00]kimi no shiranai monogatari",
    )
    val merged = LyricParser.enrichJapaneseRomaji(LyricParser.mergeSupplementaryLyrics(qqBuilt, peerBuilt))
    assertEquals("你所不知道的故事", merged[0].translation)
    assertEquals("kimi no shiranai monogatari", merged[0].roman)
    assertEquals("arigatou", merged[1].roman)
  }

  @Test fun equalPriorityRecentPlaysMergeSupportsSingleQqAndMultiPlatform() {
    val qq1 = Track(id = 1L, name = "QQ1", platform = MusicPlatform.QQ, sourceId = "q1")
    val qq2 = Track(id = 2L, name = "QQ2", platform = MusicPlatform.QQ, sourceId = "q2")
    val ncm1 = Track(id = 3L, name = "NCM1", platform = MusicPlatform.NETEASE, sourceId = "3")
    val bili1 = Track(id = 4L, name = "BILI1", platform = MusicPlatform.BILIBILI, sourceId = "BV1")

    // QQ-only login works cleanly without NetEase/Bilibili
    val qqOnly = mergeRecentPlaysEqualPriority(listOf(qq1), listOf(listOf(qq2, qq1)))
    assertEquals(listOf("QQ1", "QQ2"), qqOnly.map { it.name })

    // Multi-platform cloud histories interleave equally with deduplication
    val multi = mergeRecentPlaysEqualPriority(
      localRecent = emptyList(),
      cloudPlatformLists = listOf(listOf(ncm1), listOf(qq1, qq2), listOf(bili1)),
    )
    assertEquals(listOf("NCM1", "QQ1", "BILI1", "QQ2"), multi.map { it.name })
  }

  @Test fun qqPlayReportEndpointsAndUinExtraction() {
    assertEquals("12345678", QqPlayReportUpload.extractUin("qm_keyst=abc; uin=o0012345678; path=/"))
    assertEquals("87654321", QqPlayReportUpload.extractUin("p_uin=o87654321; wxuin=999"))
    assertEquals("99887766", QqPlayReportUpload.extractUin("wxuin=99887766"))
    assertEquals("556677", QqPlayReportUpload.extractUin("", fallbackAccountId = "o0556677"))
    assertEquals("0", QqPlayReportUpload.extractUin("foo=bar", fallbackAccountId = ""))

    val urlWithMid = QqPlayReportUpload.buildWebReportUrl(
      songId = 456789L,
      songMid = "001AbCdEfG",
      uin = "12345678",
      guid = "testGuid32",
      playSeconds = 95L,
      startTimeSec = 1735000000L,
    )
    assertTrue(urlWithMid.startsWith("https://stat6.y.qq.com/pc/fcgi-bin/cgi_music_webreport.fcg?"))
    assertTrue(urlWithMid.contains("Count=1"))
    assertTrue(urlWithMid.contains("Fqq=12345678"))
    assertTrue(urlWithMid.contains("Fguid=testGuid32"))
    assertTrue(urlWithMid.contains("Ffromtag1=10050"))
    assertTrue(urlWithMid.contains("Ffromtag2=456789"))
    assertTrue(urlWithMid.contains("Fsong_id=456789"))
    assertTrue(urlWithMid.contains("Fplay_time=95"))
    assertTrue(urlWithMid.contains("Fstart_time=1735000000"))
    assertTrue(urlWithMid.contains("Ftype=3"))
    assertTrue(urlWithMid.contains("Fversion=1"))
    assertTrue(urlWithMid.contains("Fid1=0"))

    val urlWithoutMid = QqPlayReportUpload.buildWebReportUrl(
      songId = 456789L,
      songMid = "",
      uin = "12345678",
      guid = "testGuid32",
      playSeconds = 12L,
      startTimeSec = 1735000000L,
    )
    assertTrue(urlWithoutMid.contains("Ftype=1"))

    val sdkBody = QqPlayReportUpload.buildSdkBody(
      point = QqPlayReportUpload.PLAY_COUNT_POINT,
      songId = 456789L,
      uin = "12345678",
      operTimeSec = 1735000000L,
      value = 0L,
      traceId = "1735000000000123456789",
    )
    assertTrue(sdkBody.contains("\"_appid\":\"qqmusic\""))
    assertTrue(sdkBody.contains("\"_uid\":\"12345678\""))
    assertTrue(sdkBody.contains("\"_platform\":11"))
    assertTrue(sdkBody.contains("\"cmd\":\"25\""))
    assertTrue(sdkBody.contains("\"int1\":3"))
    assertTrue(sdkBody.contains("\"int2\":456789"))
    assertTrue(sdkBody.contains("\"str6\":\"1735000000000123456789\""))
  }

  @Test fun verticalScrollPriorityAndHorizontalOverscrollSpec() {
    val slop = 24f
    // Tiny jitter during a tap remains undecided so clicks are never canceled.
    assertEquals(DIRECTION_UNDECIDED, classifyDirectionalScroll(absX = 6f, absY = 12f, touchSlop = slop, isEdgeDrag = true))
    // Direct horizontal-gesture mode (NowPlaying page swipe, multiplier = 1.0f):
    // Diagonal vertical swipe (45 degrees) locks vertical immediately.
    assertEquals(DIRECTION_VERTICAL_LOCK, classifyDirectionalScroll(absX = 18f, absY = 18f, touchSlop = slop, isEdgeDrag = false))
    assertEquals(DIRECTION_VERTICAL_LOCK, classifyDirectionalScroll(absX = 18f, absY = 18f, touchSlop = slop, isEdgeDrag = true))
    // Moderately shallow diagonal swipe at an edge (ratio 2.3 < edgeRatio 2.8) still locks vertical.
    assertEquals(DIRECTION_VERTICAL_LOCK, classifyDirectionalScroll(absX = 23f, absY = 10f, touchSlop = slop, isEdgeDrag = true))
    // Clearly intentional horizontal swipe passes through for page switching.
    assertEquals(DIRECTION_HORIZONTAL_ALLOW, classifyDirectionalScroll(absX = 32f, absY = 6f, touchSlop = slop, isEdgeDrag = false))
    assertEquals(DIRECTION_HORIZONTAL_ALLOW, classifyDirectionalScroll(absX = 34f, absY = 6f, touchSlop = slop, isEdgeDrag = true))

    // Elevated pager touchSlop mode (HorizontalPager multiplier = 2.5f, hSlop = 60f):
    // A 35-degree shallow diagonal swipe at absY = 22f (< baseSlop) stays UNDECIDED so child
    // LazyColumn's Final-pass slop detector is never canceled and wins at absY = 24f!
    assertEquals(
      DIRECTION_UNDECIDED,
      classifyDirectionalScroll(absX = 32f, absY = 22f, touchSlop = slop, isEdgeDrag = true, horizontalSlopMultiplier = 2.5f),
    )
    // On non-scrollable regions past 1.15 * baseSlop vertical, or right before pager's 2.5x slop,
    // diagonal drags lock vertical so HorizontalPager never bounces sideways.
    assertEquals(
      DIRECTION_VERTICAL_LOCK,
      classifyDirectionalScroll(absX = 52f, absY = 22f, touchSlop = slop, isEdgeDrag = true, horizontalSlopMultiplier = 2.5f),
    )
    // Deliberate clean horizontal swipe past 2.5x slop passes through cleanly.
    assertEquals(
      DIRECTION_HORIZONTAL_ALLOW,
      classifyDirectionalScroll(absX = 72f, absY = 8f, touchSlop = slop, isEdgeDrag = true, horizontalSlopMultiplier = 2.5f),
    )

    val fullPrefs = AppPreferences(motionLevel = MotionLevel.FULL, motionSpeed = 1f)
    val vertical = cloudyOverscrollSpec(fullPrefs)
    val horizontal = cloudyHorizontalOverscrollSpec(fullPrefs)
    assertTrue(horizontal.rubberBand < vertical.rubberBand)
    assertTrue(horizontal.stiffness > vertical.stiffness)
    assertTrue(horizontal.dampingRatio >= 1f)
    assertTrue(cloudyHorizontalOverscrollSpec(AppPreferences(motionLevel = MotionLevel.LITE)).dampingRatio >= 1f)
    assertTrue(cloudyHorizontalOverscrollSpec(AppPreferences(powerSaver = true)).dampingRatio >= 1f)
  }

  @Test fun lyricTranslationAndRomanFontSizeScaling() {
    val defaultPrefs = Json.decodeFromString(AppPreferences.serializer(), """{"lyricFontScale":1.0}""")
    assertEquals(1.0f, defaultPrefs.lyricTranslationScale, 0.001f)
    assertEquals(1.0f, defaultPrefs.lyricRomanScale, 0.001f)

    val base = resolveLyricFontSizes(defaultPrefs)
    assertEquals(21f, base.mainSp, 0.01f)
    assertEquals(15f, base.translationActiveSp, 0.01f)
    assertEquals(14f, base.translationInactiveSp, 0.01f)
    assertEquals(13f, base.romanSp, 0.01f)
    assertTrue(base.translationLineHeightSp > base.translationActiveSp)
    assertTrue(base.romanLineHeightSp > base.romanSp)

    val custom = defaultPrefs.copy(
      lyricFontScale = 1.2f,
      lyricTranslationScale = 1.4f,
      lyricRomanScale = 0.8f,
    )
    val restored = Json.decodeFromString(AppPreferences.serializer(), Json.encodeToString(AppPreferences.serializer(), custom))
    assertEquals(1.4f, restored.lyricTranslationScale, 0.001f)
    assertEquals(0.8f, restored.lyricRomanScale, 0.001f)

    val scaled = resolveLyricFontSizes(restored)
    assertEquals(21f * 1.2f, scaled.mainSp, 0.01f)
    assertEquals(15f * 1.2f * 1.4f, scaled.translationActiveSp, 0.01f)
    assertEquals(13f * 1.2f * 0.8f, scaled.romanSp, 0.01f)

    // Extreme values stay safely clamped inside readable bounds.
    val clampedMax = resolveLyricFontSizes(
      AppPreferences(lyricFontScale = 9f, lyricTranslationScale = 9f, lyricRomanScale = 9f),
    )
    assertTrue(clampedMax.translationActiveSp <= 36f)
    assertTrue(clampedMax.romanSp <= 32f)
    val clampedMin = resolveLyricFontSizes(
      AppPreferences(lyricFontScale = 0.1f, lyricTranslationScale = 0.1f, lyricRomanScale = 0.1f),
    )
    assertTrue(clampedMin.translationActiveSp >= 10f)
    assertTrue(clampedMin.romanSp >= 9f)
  }

  @Test fun adaptiveLayoutCoversFoldableDualScreenTabletAndPortrait() {
    // Portrait phone (1080x1920 @ 480dpi = 360x640dp) stays docked bottom nav.
    val phone = computeAdaptiveMetrics(360.dp, 640.dp)
    assertEquals(WindowLayoutMode.PORTRAIT_BOTTOM, phone.mode)
    assertEquals(0.dp, phone.sideRailWidth)

    // Portrait foldable (1840x2208 @ 440dpi = 669x803dp, ratio 0.83) stays bottom nav.
    val portraitFold = computeAdaptiveMetrics(669.dp, 803.dp)
    assertEquals(WindowLayoutMode.PORTRAIT_BOTTOM, portraitFold.mode)

    // Unfolded foldable (2208x1840 @ 440dpi = 803x669dp, ratio 1.20:1) uses left rail & panoramic deck.
    val fold = computeAdaptiveMetrics(803.dp, 669.dp)
    assertEquals(WindowLayoutMode.LANDSCAPE_RAIL, fold.mode)
    assertEquals(126.dp, fold.sideRailWidth)
    assertTrue(fold.deckAspectRatio >= 2.8f)

    // Dual-screen (2784x1800 @ 440dpi = 1012x655dp, ratio 1.55:1) uses left rail with wider panoramic deck.
    val dual = computeAdaptiveMetrics(1012.dp, 655.dp)
    assertEquals(WindowLayoutMode.LANDSCAPE_RAIL, dual.mode)
    assertTrue(dual.deckAspectRatio > fold.deckAspectRatio)

    // Tablet (2560x1600 @ 320dpi = 1280x800dp, ratio 1.60:1) uses wide rail & capped mini-player.
    val tablet = computeAdaptiveMetrics(1280.dp, 800.dp)
    assertEquals(WindowLayoutMode.LANDSCAPE_RAIL, tablet.mode)
    assertEquals(140.dp, tablet.sideRailWidth)
    assertTrue(tablet.miniPlayerMaxWidth <= 620.dp)

    // Similar ratio at a smaller resolution (e.g. 640x533dp, 1.20:1) also adapts cleanly.
    val compactRatio = computeAdaptiveMetrics(640.dp, 533.dp)
    assertEquals(WindowLayoutMode.LANDSCAPE_RAIL, compactRatio.mode)
    assertEquals(104.dp, compactRatio.sideRailWidth)
  }
}
