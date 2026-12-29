package com.cloudy.player.data.multi

import com.cloudy.player.data.bilibili.BilibiliMusicApi
import com.cloudy.player.data.netease.Album
import com.cloudy.player.data.netease.Artist
import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.data.netease.Privilege
import com.cloudy.player.data.netease.Track
import com.cloudy.player.data.netease.sizedCoverUrl
import com.cloudy.player.data.netease.syntheticSourceId
import com.cloudy.player.data.qq.QqMusicApi
import org.junit.Assert.*
import org.junit.Test
import com.cloudy.player.data.netease.DeckPageId
import com.cloudy.player.data.netease.HomeSectionId

class MultiSourceTest {
  @Test fun qqWriteUsesWebClientSignature() {
    val url = com.cloudy.player.data.qq.QqPlaylistRequest.url("hello world".encodeToByteArray())
    assertEquals("zzcfb3415bc4nfoxmd9uik71mkomtubjfjp141a1cbbcc", url.substringAfter("&sign="))
  }

  @Test fun qqMembershipIncludesUnplayableEntries() {
    val page = kotlinx.serialization.json.Json.parseToJsonElement(
      """{"songlist":[{"id":1},{"id":"2"}],"filtered_song":[{"songid":3}],"invalid_song":[4,{"id":0}]}"""
    ) as kotlinx.serialization.json.JsonObject
    assertEquals(setOf(1L,2L,3L,4L), QqMusicApi.likeRecords(page).toSet())
  }

  @Test fun qqPlaylistWriteValidatesNestedReturnCode() {
    fun accepted(body: String) = runCatching {
      QqMusicApi.checkLikeResponse(kotlinx.serialization.json.Json.parseToJsonElement(body) as kotlinx.serialization.json.JsonObject)
    }.isSuccess
    assertTrue(accepted("""{"code":0,"req_0":{"code":0,"data":{"retCode":0}}}"""))
    assertFalse(accepted("""{"code":0,"req_0":{"code":0,"data":{"retCode":80092}}}"""))
    assertFalse(accepted("""{"code":0,"req_0":{"code":0,"data":{"retcode":1}}}"""))
    assertFalse(accepted("""{"code":0,"req_0":{"code":0}}"""))
  }

  @Test fun pluginVisibilityAndRightsFollowSelection() {
    val qq = MultiSourceConfig(enabledPlatforms = setOf(MusicPlatform.QQ))
    assertEquals(setOf(DeckPageId.QQ_DAILY, DeckPageId.WEEK), DeckPageId.entries.filter(qq::includes).toSet())
    assertEquals(setOf(HomeSectionId.QQ_CHARTS, HomeSectionId.QQ_PLAYLISTS), HomeSectionId.entries.filter(qq::includes).toSet())
    assertFalse(qq.allowsFallback(MusicPlatform.NETEASE))
    assertFalse(MultiSourceConfig().allowsFallback(MusicPlatform.QQ))
    assertTrue(MultiSourceConfig().allowsFallback(MusicPlatform.BILIBILI))
    val bili = MultiSourceConfig(enabledPlatforms = setOf(MusicPlatform.BILIBILI))
    assertEquals(listOf(DeckPageId.WEEK), DeckPageId.entries.filter(bili::includes))
    assertTrue(HomeSectionId.entries.none(bili::includes))
    assertTrue(bili.isEnabled(MusicPlatform.LOCAL))
  }

  @Test fun qqCdnOrderPreservesSignedPathAndDropsUntrustedHosts() {
    val path = "sample?x=1&y=2"
    val nodes = listOf("http://a.qq.com/", "https://a.qq.com", "https://b.qq.com/", "https://badqq.com/")
    assertEquals(listOf("https://a.qq.com/$path","https://b.qq.com/$path"),QqMusicApi.streamUrls(nodes,path))
    assertEquals(emptyList<String>(),QqMusicApi.streamUrls(nodes,""))
    assertEquals(listOf("https://b.qq.com/$path"),QqMusicApi.streamUrls(nodes,"https://b.qq.com/$path"))
  }

  @Test fun qqLikedDirectoryMayNotHaveATitle() {
    assertEquals("我喜欢的音乐", QqMusicApi.playlistTitle("", true))
    assertNull(QqMusicApi.playlistTitle("", false))
    assertEquals("收藏", QqMusicApi.playlistTitle("收藏", false))
  }

  @Test fun qqFilteredPageDoesNotRepeatWhenTotalIncludesMissingSongs() {
    assertNull(QqMusicApi.nextPlaylistOffset(0, 15, "0"))
    assertEquals(100, QqMusicApi.nextPlaylistOffset(0, 115, "1"))
    assertNull(QqMusicApi.nextPlaylistOffset(100, 115, "false"))
    assertEquals(200, QqMusicApi.nextPlaylistOffset(100, 210, ""))
  }

  @Test fun biliCoverCacheReusesSizesAndPreservesTransformedOrSignedUrls() {
    val raw = "https://i0.hdslb.com/bfs/archive/test.jpg"
    assertEquals("$raw@192w_192h_1c_1s.webp", sizedCoverUrl(raw, 160))
    assertEquals(sizedCoverUrl(raw, 160), sizedCoverUrl(raw, 168))
    val mirror = raw.replace("i0.", "i2.")
    assertEquals(sizedCoverUrl(raw, 160), sizedCoverUrl(mirror, 160))
    assertEquals("$mirror?key=sample", sizedCoverUrl("$mirror?key=sample", 160))
    assertEquals("$raw?key=sample", sizedCoverUrl("$raw?key=sample", 160))
    assertEquals("$raw@320w.webp", sizedCoverUrl("$raw@320w.webp", 160))
  }

  @Test fun syntheticSourceIdsAreNegativeDeterministicAndDisjointAcrossPlatforms() {
    val qq1 = syntheticSourceId(MusicPlatform.QQ, "song:001234")
    val qq2 = syntheticSourceId(MusicPlatform.QQ, "song:001234")
    val bili = syntheticSourceId(MusicPlatform.BILIBILI, "song:001234")
    val local = syntheticSourceId(MusicPlatform.LOCAL, "song:001234")

    assertTrue(qq1 < 0L)
    assertTrue(bili < 0L)
    assertTrue(local < 0L)
    assertEquals(qq1, qq2)
    assertNotEquals(qq1, bili)
    assertNotEquals(qq1, local)
    assertNotEquals(bili, local)
  }

  @Test fun sizedCoverUrlRespectsPlatformCdnRules() {
    assertEquals(
      "https://p1.music.126.net/abc/123.jpg?param=480y480",
      sizedCoverUrl("http://p1.music.126.net/abc/123.jpg", 480),
    )
    assertEquals(
      "https://y.gtimg.cn/music/photo_new/T002R500x500M000albummid.jpg",
      sizedCoverUrl("https://y.gtimg.cn/music/photo_new/T002R300x300M000albummid.jpg", 600),
    )
    assertEquals(
      "https://i0.hdslb.com/bfs/archive/sample.jpg@480w_480h_1c.webp",
      sizedCoverUrl("//i0.hdslb.com/bfs/archive/sample.jpg", 480),
    )
  }

  @Test fun songMatcherMergesCrossSourceDuplicatesAndPrefersPlayable() {
    val ncmVip = Track(
      id = 1001L,
      name = "晴天",
      artists = listOf(Artist(1, "周杰伦")),
      album = Album(10, "叶惠美"),
      durationMs = 269000L,
      fee = 1,
      privilege = Privilege(id = 1001L, st = 0, pl = 0, cs = false),
      platform = MusicPlatform.NETEASE,
    )
    val qqPlayable = Track(
      id = syntheticSourceId(MusicPlatform.QQ, "song:0039MnYb0qxYhV"),
      name = "晴天",
      artists = listOf(Artist(0, "周杰伦")),
      album = Album(0, "叶惠美"),
      durationMs = 269500L,
      platform = MusicPlatform.QQ,
      sourceId = "0039MnYb0qxYhV",
    )
    val otherSong = Track(
      id = syntheticSourceId(MusicPlatform.BILIBILI, "bv:BV1xx411c7mD"),
      name = "晴天 (吉他指弹版)",
      artists = listOf(Artist(0, "某UP主")),
      album = Album(0, "B 站音频"),
      durationMs = 220000L,
      platform = MusicPlatform.BILIBILI,
      sourceId = "BV1xx411c7mD",
    )

    assertTrue(SongMatcher.sameSongAcrossSources(ncmVip, qqPlayable))
    assertFalse(SongMatcher.sameSongAcrossSources(ncmVip, otherSong))

    val merged = SongMatcher.mergeDuplicates(listOf(ncmVip, qqPlayable, otherSong))
    assertEquals(2, merged.size)
    // Playable QQ version should replace unplayable VIP NetEase version
    assertEquals(MusicPlatform.QQ, merged[0].platform)
    assertEquals(MusicPlatform.BILIBILI, merged[1].platform)

    val fallback = SongMatcher.findBestFallbackMatch(ncmVip, listOf(otherSong, qqPlayable))
    assertEquals(qqPlayable, fallback)
  }

  @Test fun cookieParsingHandlesHeadersAndQuotes() {
    val raw = "Cookie: uin=o0123456789; qqmusic_key=\"Q_H_L_abc123\"; tmeLoginType=1"
    val normalized = MultiAccountStore.normalizeCookieString(raw)
    assertEquals("o0123456789", MultiAccountStore.parseCookieField(normalized, "uin"))
    assertEquals("Q_H_L_abc123", MultiAccountStore.parseCookieField(normalized, "qqmusic_key"))
    assertEquals("1", MultiAccountStore.parseCookieField(normalized, "tmeLoginType"))
  }

  @Test fun bilibiliAndQqHelpersWorkCorrectly() {
    assertEquals("周杰伦 晴天", BilibiliMusicApi.stripHtmlTags("<em class=\"keyword\">周杰伦</em> 晴天"))
    assertEquals(212_000L, BilibiliMusicApi.parseDurationToMs("3:32"))
    assertEquals(3_661_000L, BilibiliMusicApi.parseDurationToMs("1:01:01"))
    assertEquals(
      "ea1db124af3c7062474693fa704f4ff8",
      BilibiliMusicApi.deriveMixinKey(
        "https://i0.hdslb.com/bfs/wbi/7cd084941338484aae1ad9425b84077c.png",
        "https://i0.hdslb.com/bfs/wbi/4932caff0ff746eab6f01bf08b70ac45.png",
      ),
    )
    // Verify HMAC-SHA256 bili_ticket hexsign length and determinism
    val ticketSig = BilibiliMusicApi.computeBiliTicketHexSign(1700000000L)
    assertEquals(64, ticketSig.length)
    assertEquals(ticketSig, BilibiliMusicApi.computeBiliTicketHexSign(1700000000L))
    assertTrue(ticketSig.all { it in '0'..'9' || it in 'a'..'f' })

    val biliLib = com.cloudy.player.data.bilibili.BilibiliLibraryData(watchLaterCount = 12, watchLaterCover = "https://i0.hdslb.com/a.jpg")
    val toView = biliLib.watchLaterPlaylist("测试UP")
    val history = biliLib.historyPlaylist("测试UP")
    assertEquals(MusicPlatform.BILIBILI, toView.platform)
    assertEquals("toview", toView.sourceId)
    assertEquals(12, toView.trackCount)
    assertEquals("history", history.sourceId)
    assertNotEquals(toView.id, history.id)

    assertEquals("123456789", QqMusicApi.cleanNumericQQ("o00123456789"))
    assertTrue(QqMusicApi.hash33Seed("test_qrsig_value", 0) > 0)

    val pl = LocalAggregatedPlaylist(
      id = "mix-1",
      name = "多源常听",
      tracks = listOf(
        Track(id = 1L, name = "A", album = Album(picUrl = "https://p1.music.126.net/a.jpg"), platform = MusicPlatform.NETEASE),
        Track(id = syntheticSourceId(MusicPlatform.QQ, "q1"), name = "B", platform = MusicPlatform.QQ, sourceId = "q1"),
      ),
    ).toPlaylist()
    assertEquals(MusicPlatform.LOCAL, pl.platform)
    assertEquals("mix-1", pl.sourceId)
    assertEquals(2, pl.trackCount)
    assertEquals("https://p1.music.126.net/a.jpg", pl.coverUrl)
    assertEquals("local:playlist:mix-1", pl.sourceKey)
    assertNull(pl.commentsFor(pl.tracks.first()))
  }
}
