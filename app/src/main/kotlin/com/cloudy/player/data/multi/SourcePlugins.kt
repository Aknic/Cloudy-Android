package com.cloudy.player.data.multi

import com.cloudy.player.data.netease.*
import com.cloudy.player.data.bilibili.BilibiliMusicApi
import com.cloudy.player.data.qq.QqMusicApi

/** Built-in Android adapters. Only activated providers participate in dispatch. */
class SourcePlugin(
  val platform: MusicPlatform,
  val title: String,
  val description: String,
  val kinds: List<SearchKind>,
  val search: suspend (String, SearchKind, Int, Int) -> SearchPage,
  val stream: suspend (Track, AudioQuality) -> SongStream,
  val lyrics: suspend (Track) -> LyricTexts,
  val playlist: suspend (Playlist) -> Playlist,
  val catalog: suspend (SearchEntry) -> CatalogProfile = { error("该插件不支持资料页") },
)

fun builtInSources(net: NeteaseApi, qq: QqMusicApi, bili: BilibiliMusicApi) = listOf(
  SourcePlugin(MusicPlatform.NETEASE, "网易云音乐", "日推、私人 FM、歌单与歌词百科", SearchKind.entries,
    net::search, { song, quality -> net.getSongStream(song.id, quality).copy(resolvedPlatform = MusicPlatform.NETEASE) },
    { net.getLyrics(it.id) }, { net.getPlaylistDetail(it.id) }, { net.catalogProfile(it) }),
  SourcePlugin(MusicPlatform.QQ, "QQ 音乐", "日推、榜单、收藏与双语歌词",
    listOf(SearchKind.SONG, SearchKind.ARTIST, SearchKind.ALBUM, SearchKind.PLAYLIST),
    qq::search, { song, quality -> qq.getSongStream(song.effectiveSourceId, quality, song.fee > 0) },
    { qq.getLyrics(it.effectiveSourceId, it.qqSongId) },
    { summary ->
      when {
        summary.sourceId == "daily" -> qq.daily().let { check(it.isNotEmpty()); summary.copy(tracks = it, trackCount = it.size) }
        summary.sourceId.startsWith("chart:") -> qq.chartDetail(summary)
        else -> qq.getPlaylistDetail(summary.sourceId.ifBlank { summary.id.toString() }, summary.specialType == 5)
      }
    },
    { entry ->
      when (entry.kind) {
        SearchKind.ARTIST -> qq.getArtistDetail(entry.sourceId, entry)
        SearchKind.ALBUM -> qq.getAlbumDetail(entry.sourceId, entry)
        else -> error("QQ 音乐不支持该资料页")
      }
    }),
  SourcePlugin(MusicPlatform.BILIBILI, "哔哩哔哩", "视频音轨、字幕、历史与收藏夹", listOf(SearchKind.SONG),
    bili::search, { song, quality -> bili.getSongStream(song.effectiveSourceId, quality) },
    { bili.getLyrics(it.effectiveSourceId) }, { bili.getPlaylistDetailBySourceId(it.sourceId) }),
)

fun MultiSourceConfig.includes(page: DeckPageId) = when (page) {
  DeckPageId.WEEK -> true
  DeckPageId.QQ_DAILY -> isEnabled(MusicPlatform.QQ)
  else -> isEnabled(MusicPlatform.NETEASE)
}

fun MultiSourceConfig.includes(section: HomeSectionId) = when (section) {
  HomeSectionId.QQ_CHARTS, HomeSectionId.QQ_PLAYLISTS -> isEnabled(MusicPlatform.QQ)
  else -> isEnabled(MusicPlatform.NETEASE)
}

fun MultiSourceConfig.allowsFallback(platform: MusicPlatform) =
  crossSourceFallback && isEnabled(platform) && platform in listOf(MusicPlatform.NETEASE, MusicPlatform.BILIBILI)
