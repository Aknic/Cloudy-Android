package com.cloudy.player.data.multi

import com.cloudy.player.data.bilibili.BilibiliMusicApi
import com.cloudy.player.data.netease.AudioQuality
import com.cloudy.player.data.netease.CatalogProfile
import com.cloudy.player.data.netease.LyricTexts
import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.data.netease.NeteaseApi
import com.cloudy.player.data.netease.Playlist
import com.cloudy.player.data.netease.SearchEntry
import com.cloudy.player.data.netease.SearchKind
import com.cloudy.player.data.netease.SearchPage
import com.cloudy.player.data.netease.SongStream
import com.cloudy.player.data.netease.Track
import com.cloudy.player.data.qq.QqMusicApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

enum class SearchSourceFilter(val label: String, val platform: MusicPlatform?) {
  ALL("全部", null),
  NETEASE("网易云", MusicPlatform.NETEASE),
  QQ("QQ", MusicPlatform.QQ),
  BILIBILI("B站", MusicPlatform.BILIBILI),
}

/**
 * Unified multi-platform aggregator inspired by `Cloudy-Multi/internal/source/multi`.
 * Dispatches search, suggestions, stream resolution (with cross-source fallback), lyrics,
 * and playlist/album/artist catalog queries across NetEase, QQ Music, Bilibili, and Local Aggregated playlists.
 */
class MultiSourceRepository(
  val neteaseApi: NeteaseApi,
  val qqApi: QqMusicApi,
  val bilibiliApi: BilibiliMusicApi,
  val accountStore: MultiAccountStore,
  val plugins: List<SourcePlugin>,
  val playlistCache: PlaylistMemoryCache = PlaylistMemoryCache(),
) {
  fun active(filter: MusicPlatform? = null) = plugins.filter {
    accountStore.config.value.isEnabled(it.platform) && (filter == null || filter == it.platform)
  }

  private fun plugin(platform: MusicPlatform) = active(platform).singleOrNull()
    ?: error("${platform.shortName} 插件未启用")


  fun preferredQualityFor(platform: MusicPlatform, neteaseDefault: AudioQuality): AudioQuality {
    val cfg = accountStore.config.value
    return when (platform) {
      MusicPlatform.QQ -> cfg.qqQuality
      MusicPlatform.BILIBILI -> cfg.bilibiliQuality
      else -> neteaseDefault
    }
  }

  /**
   * Searches either a single selected platform or aggregates all enabled platforms concurrently
   * with interleaved merging and optional cross-source duplicate collapsing.
   */
  suspend fun search(
    query: String,
    kind: SearchKind,
    filter: SearchSourceFilter,
    offset: Int = 0,
    limit: Int = 24,
  ): SearchPage = coroutineScope {
    val cfg = accountStore.config.value
    val targets = active(filter.platform).filter { kind in it.kinds }.map { it.platform }
    if (targets.isEmpty()) return@coroutineScope SearchPage()

    if (targets.size == 1) {
      return@coroutineScope searchSingle(targets.first(), query, kind, offset, limit)
    }

    val perSourceLimit = (limit / targets.size).coerceAtLeast(10)
    val perSourceOffset = offset / targets.size
    val pages = targets.map { platform ->
      async {
        runCatching { searchSingle(platform, query, kind, perSourceOffset, perSourceLimit) }
          .getOrNull()
      }
    }.awaitAll().filterNotNull()

    if (pages.isEmpty()) error("全部已启用音源均搜索失败，请检查网络")

    val interleavedSongs = interleave(pages.map { it.songs })
    val mergedSongs = if (cfg.mergeSearchDuplicates) {
      SongMatcher.mergeDuplicates(interleavedSongs)
    } else {
      interleavedSongs
    }
    val interleavedEntries = interleave(pages.map { it.entries })
    val total = pages.sumOf { it.total }
    SearchPage(songs = mergedSongs, entries = interleavedEntries, total = total)
  }

  private suspend fun searchSingle(
    platform: MusicPlatform,
    query: String,
    kind: SearchKind,
    offset: Int,
    limit: Int,
  ): SearchPage = plugin(platform).search(query, kind, offset, limit)

  private fun <T> interleave(lists: List<List<T>>): List<T> {
    val maxLen = lists.maxOfOrNull { it.size } ?: 0
    val out = ArrayList<T>(lists.sumOf { it.size })
    for (i in 0 until maxLen) {
      for (list in lists) {
        if (i < list.size) out.add(list[i])
      }
    }
    return out
  }

  suspend fun getSuggestions(query: String): SearchPage = coroutineScope {
    val cfg = accountStore.config.value
    val ncmDef = async {
      if (cfg.isEnabled(MusicPlatform.NETEASE)) runCatching { neteaseApi.getSearchSuggestions(query) }.getOrDefault(SearchPage())
      else SearchPage()
    }
    val qqDef = async {
      if (cfg.isEnabled(MusicPlatform.QQ)) runCatching { qqApi.suggest(query) }.getOrDefault(emptyList())
      else emptyList()
    }
    val ncm = ncmDef.await()
    val qqHints = qqDef.await()
    val existingTitles = (ncm.songs.map { it.name.lowercase() } + ncm.entries.map { it.title.lowercase() }).toHashSet()
    val extraEntries = qqHints
      .filter { it.lowercase() !in existingTitles }
      .take(4)
      .map { title ->
        SearchEntry(
          kind = SearchKind.SONG,
          id = 0L,
          title = title,
          subtitle = "QQ 推荐词",
          platform = MusicPlatform.QQ,
        )
      }
    ncm.copy(entries = ncm.entries + extraEntries)
  }

  /**
   * Resolves a playable audio stream for [track], automatically attempting cross-source fallback
   * when enabled and the primary platform cannot provide a full playable stream.
   */
  suspend fun resolveStream(track: Track, requestedQuality: AudioQuality, explicitQuality: Boolean = false): SongStream {
    val cfg = accountStore.config.value
    plugin(track.platform)
    val primaryQuality = if (explicitQuality) requestedQuality else preferredQualityFor(track.platform, requestedQuality)

    // Try primary platform first (unless NetEase track is clearly VIP-only and fallback is on)
    val primaryResult = runCatching { fetchDirectStream(track, primaryQuality) }
    val primary = primaryResult.getOrNull()
    val isNeteaseTrialOnly = track.platform == MusicPlatform.NETEASE && track.isVipPreview
    if (primary != null && !isNeteaseTrialOnly) {
      return primary
    }

    if (cfg.allowsFallback(track.platform)) {
      val fallbackOrder = active().map { it.platform }.filterNot { it == track.platform }
        .sortedByDescending { it == MusicPlatform.QQ }

      val keyword = listOf(track.name, track.artists.firstOrNull()?.name.orEmpty())
        .filter { it.isNotBlank() }
        .joinToString(" ")

      for (peerPlatform in fallbackOrder) {
        val candidates = runCatching {
          searchSingle(peerPlatform, keyword, SearchKind.SONG, offset = 0, limit = 8).songs
        }.getOrDefault(emptyList())
        val match = SongMatcher.findBestFallbackMatch(track, candidates) ?: continue
        val fallbackQuality = preferredQualityFor(peerPlatform, requestedQuality)
        val fallbackStream = runCatching { fetchDirectStream(match, fallbackQuality) }.getOrNull()
        if (fallbackStream != null) {
          return fallbackStream.copy(resolvedPlatform = peerPlatform)
        }
      }
    }

    // If fallback couldn't find a better stream but primary returned something (e.g. preview), still play it.
    if (primary != null) return primary
    throw primaryResult.exceptionOrNull() ?: IllegalStateException("无法获取可播放音源")
  }

  private suspend fun fetchDirectStream(track: Track, quality: AudioQuality): SongStream =
    plugin(track.platform).stream(track, quality)

  suspend fun getLyrics(track: Track): LyricTexts {
    if (active(track.platform).isEmpty()) return LyricTexts()
    val primary = runCatching {
      plugin(track.platform).lyrics(track)
    }.getOrDefault(LyricTexts())

    if (primary.lrc.isNotBlank() || primary.yrc.isNotBlank()) return primary

    // Cross-source lyric enrichment when primary source has no lyrics (e.g. Bilibili video without CC)
    val peers = lyricPeerPlatforms(track.platform)
    for (peer in peers) {
      val peerLyrics = fetchPeerLyrics(track, peer) ?: continue
      if (peerLyrics.lrc.isNotBlank() || peerLyrics.yrc.isNotBlank()) return peerLyrics
    }
    return primary
  }

  /**
   * Builds full parsed lyrics for any platform, supplementing missing translations or Japanese
   * romaji from peer music platforms (text-aligned so sync timing stays locked to the playing audio)
   * and guaranteeing Japanese Romaji fallback via [com.cloudy.player.lyrics.JapaneseRomaji].
   */
  suspend fun getBuiltLyrics(track: Track): List<com.cloudy.player.lyrics.LyricLine> {
    if (active(track.platform).isEmpty()) return emptyList()
    val primary = runCatching {
      plugin(track.platform).lyrics(track)
    }.getOrDefault(LyricTexts())

    var lines = com.cloudy.player.lyrics.LyricParser.buildLyrics(
      lrc = primary.lrc,
      translation = primary.translation,
      yrc = primary.yrc,
      roman = primary.roman,
    )

    val allText = lines.joinToString("\n") { it.text }
    val missingLyrics = lines.isEmpty()
    val needTrans = !missingLyrics &&
      lines.none { it.translation.isNotBlank() } &&
      com.cloudy.player.lyrics.JapaneseRomaji.looksForeignToChinese(allText)
    val needRoman = !missingLyrics &&
      lines.none { it.roman.isNotBlank() } &&
      com.cloudy.player.lyrics.JapaneseRomaji.containsJapaneseKana(allText)

    if (missingLyrics || needTrans || needRoman) {
      for (peer in lyricPeerPlatforms(track.platform)) {
        val peerRaw = fetchPeerLyrics(track, peer) ?: continue
        val peerLines = com.cloudy.player.lyrics.LyricParser.buildLyrics(
          lrc = peerRaw.lrc,
          translation = peerRaw.translation,
          yrc = peerRaw.yrc,
          roman = peerRaw.roman,
        )
        if (peerLines.isEmpty()) continue
        if (lines.isEmpty()) {
          lines = peerLines
        } else {
          lines = com.cloudy.player.lyrics.LyricParser.mergeSupplementaryLyrics(lines, peerLines)
        }
        val stillNeedTrans = lines.none { it.translation.isNotBlank() } &&
          com.cloudy.player.lyrics.JapaneseRomaji.looksForeignToChinese(lines.joinToString("\n") { it.text })
        val stillNeedRoman = lines.none { it.roman.isNotBlank() } &&
          com.cloudy.player.lyrics.JapaneseRomaji.containsJapaneseKana(lines.joinToString("\n") { it.text })
        if (lines.isNotEmpty() && !stillNeedTrans && !stillNeedRoman) break
      }
    }

    return com.cloudy.player.lyrics.LyricParser.enrichJapaneseRomaji(lines)
  }

  private fun lyricPeerPlatforms(primary: MusicPlatform): List<MusicPlatform> {
    val cfg = accountStore.config.value
    val candidates = when (primary) {
      MusicPlatform.NETEASE -> listOf(MusicPlatform.QQ)
      MusicPlatform.QQ -> listOf(MusicPlatform.NETEASE)
      MusicPlatform.BILIBILI -> listOf(MusicPlatform.NETEASE, MusicPlatform.QQ)
      MusicPlatform.LOCAL -> listOf(MusicPlatform.NETEASE, MusicPlatform.QQ)
    }
    return candidates.filter { cfg.isEnabled(it) }
  }

  private suspend fun fetchPeerLyrics(track: Track, peer: MusicPlatform): LyricTexts? {
    val keyword = listOf(track.name, track.artists.firstOrNull()?.name.orEmpty())
      .filter { it.isNotBlank() }
      .joinToString(" ")
    if (keyword.isBlank()) return null
    val match = runCatching {
      val candidates = searchSingle(peer, keyword, SearchKind.SONG, 0, 5).songs
      SongMatcher.findBestFallbackMatch(track, candidates)
    }.getOrNull() ?: return null
    return runCatching { plugin(peer).lyrics(match) }.getOrNull()
  }

  suspend fun getPlaylistDetail(summary: Playlist): Playlist =
    loadPlaylistDetail(summary, forceRefresh = true).playlistWithSongs

  /** Synchronous frame-1 memory cache read for Compose playlist screens. */
  fun getCachedPlaylist(summary: Playlist): PlaylistCacheEntry? =
    playlistCache.get(playlistCacheKey(summary))

  /**
   * Loads a playlist with in-memory LRU caching + pagination metadata.
   * When [forceRefresh] is false and a fresh cached entry exists, returns it without network I/O.
   */
  suspend fun loadPlaylistDetail(
    summary: Playlist,
    forceRefresh: Boolean = false,
  ): PlaylistCacheEntry {
    val key = playlistCacheKey(summary)
    if (!forceRefresh) {
      playlistCache.get(key)?.takeIf { playlistCache.isFresh(it) }?.let { return it }
    }
    if (summary.platform == MusicPlatform.LOCAL) {
      val local = accountStore.findLocalPlaylist(summary.sourceId)?.toPlaylist() ?: summary
      val tracks = local.tracks.filter { accountStore.config.value.isEnabled(it.effectivePlatform) }
      val hydrated = local.copy(tracks = tracks, trackCount = tracks.size)
      return playlistCache.put(key, hydrated, songs = tracks, nextPage = 1, hasMore = false)
    }
    val batch: PlaylistPageBatch = when {
      summary.platform == MusicPlatform.NETEASE && summary.id > 0L -> {
        plugin(MusicPlatform.NETEASE)
        neteaseApi.getPlaylistDetailPaged(summary.id)
      }
      summary.platform == MusicPlatform.NETEASE && summary.deckPage == com.cloudy.player.data.netease.DeckPageId.DAILY -> {
        plugin(MusicPlatform.NETEASE)
        val songs = neteaseApi.getDailyRecommendedSongs()
        val hydrated = summary.copy(
          tracks = songs,
          trackCount = songs.size,
          coverUrl = songs.firstOrNull()?.album?.picUrl.orEmpty().ifBlank { summary.coverUrl },
        )
        PlaylistPageBatch(detail = hydrated, songs = songs)
      }
      summary.platform == MusicPlatform.BILIBILI -> {
        plugin(MusicPlatform.BILIBILI)
        bilibiliApi.getPlaylistDetailPageBySourceId(summary.sourceId, startPage = 1)
      }
      else -> {
        val fetched = plugin(summary.platform).playlist(summary)
        val patched = if (fetched.qqDirId == 0L && summary.qqDirId > 0L) {
          fetched.copy(qqDirId = summary.qqDirId)
        } else fetched
        PlaylistPageBatch(detail = patched, songs = patched.tracks)
      }
    }
    return playlistCache.put(
      key = key,
      detail = batch.detail,
      songs = batch.songs,
      nextPage = batch.nextPage,
      hasMore = batch.hasMore,
      remainingTrackIds = batch.remainingTrackIds,
    )
  }

  /**
   * Loads the next pagination chunk for an already-cached long playlist and merges it into
   * [playlistCache] while preserving all previously loaded pages and cursor state.
   */
  suspend fun loadMorePlaylistPage(summary: Playlist): PlaylistCacheEntry? {
    val key = playlistCacheKey(summary)
    val current = playlistCache.get(key) ?: return null
    if (!current.hasMore) return current
    return when {
      summary.platform == MusicPlatform.NETEASE && current.remainingTrackIds.isNotEmpty() -> {
        plugin(MusicPlatform.NETEASE)
        val batchIds = current.remainingTrackIds.take(200)
        val leftIds = current.remainingTrackIds.drop(batchIds.size)
        val moreTracks = neteaseApi.getSongDetails(batchIds)
        val byId = moreTracks.associateBy { it.id }
        val ordered = batchIds.mapNotNull { byId[it] }
        playlistCache.appendPage(
          key = key,
          newSongs = ordered,
          nextPage = current.nextPage + 1,
          hasMore = leftIds.isNotEmpty(),
          remainingTrackIds = leftIds,
        )
      }
      summary.platform == MusicPlatform.BILIBILI -> {
        plugin(MusicPlatform.BILIBILI)
        val nextBatch = bilibiliApi.getPlaylistDetailPageBySourceId(summary.sourceId, startPage = current.nextPage)
        playlistCache.appendPage(
          key = key,
          newSongs = nextBatch.songs,
          nextPage = nextBatch.nextPage,
          hasMore = nextBatch.hasMore && nextBatch.songs.isNotEmpty(),
        )
      }
      else -> playlistCache.update(key) { it.copy(hasMore = false) }
    }
  }

  suspend fun getCatalogProfile(entry: SearchEntry): CatalogProfile = plugin(entry.platform).catalog(entry)

  suspend fun getQqCollection(kind: SearchKind, saved: Boolean): List<SearchEntry> =
    plugin(MusicPlatform.QQ).let { qqApi.getCollection(kind, saved) }

  suspend fun getBilibiliFolders(collected: Boolean): List<Playlist> {
    plugin(MusicPlatform.BILIBILI)
    val account = accountStore.bilibiliAccount.value ?: throw SecurityException()
    return if (collected) bilibiliApi.getCollectedFoldersAndSeasons(account.accountId)
    else bilibiliApi.getCreatedFavoriteFolders()
  }

  suspend fun getBilibiliHistoryTracks(): List<Track> =
    runCatching { plugin(MusicPlatform.BILIBILI); bilibiliApi.getHistoryTracks(maxPages = 2) }.getOrDefault(emptyList())

  suspend fun getQqRecentPlays(limit: Int = 50): List<Track> =
    runCatching { plugin(MusicPlatform.QQ); qqApi.getRecentPlays(limit) }.getOrDefault(emptyList())

  /**
   * Fetches recent plays across all logged-in & enabled platforms concurrently with equal priority,
   * combined with local playback history recorded on this device. Logging into any single platform
   * (e.g. QQ Music only) immediately shows that platform's history without requiring others.
   */
  suspend fun getRecentPlays(
    neteaseSignedIn: Boolean,
    qqSignedIn: Boolean,
    biliSignedIn: Boolean,
    localRecent: List<Track>,
  ): List<Track> = coroutineScope {
    val cfg = accountStore.config.value
    val ncmJob = async {
      if (neteaseSignedIn && cfg.isEnabled(MusicPlatform.NETEASE)) {
        runCatching { neteaseApi.getRecentPlays(50) }.getOrDefault(emptyList())
      } else emptyList()
    }
    val qqJob = async {
      if (qqSignedIn && cfg.isEnabled(MusicPlatform.QQ)) {
        getQqRecentPlays(50)
      } else emptyList()
    }
    val biliJob = async {
      if (biliSignedIn && cfg.isEnabled(MusicPlatform.BILIBILI)) {
        getBilibiliHistoryTracks()
      } else emptyList()
    }
    val cloudLists = listOf(ncmJob.await(), qqJob.await(), biliJob.await()).filter { it.isNotEmpty() }
    val allowedPlatforms = buildSet {
      if (neteaseSignedIn && cfg.isEnabled(MusicPlatform.NETEASE)) add(MusicPlatform.NETEASE)
      if (qqSignedIn && cfg.isEnabled(MusicPlatform.QQ)) add(MusicPlatform.QQ)
      if (biliSignedIn && cfg.isEnabled(MusicPlatform.BILIBILI)) add(MusicPlatform.BILIBILI)
      add(MusicPlatform.LOCAL)
    }
    val filteredLocal = localRecent.filter { tr ->
      val p = tr.effectivePlatform
      p == MusicPlatform.LOCAL || (cfg.isEnabled(p) && (allowedPlatforms.size <= 1 || p in allowedPlatforms))
    }
    mergeRecentPlaysEqualPriority(filteredLocal, cloudLists)
  }
}

internal fun mergeRecentPlaysEqualPriority(
  localRecent: List<Track>,
  cloudPlatformLists: List<List<Track>>,
): List<Track> {
  val out = LinkedHashMap<String, Track>()
  for (tr in localRecent) {
    out.putIfAbsent(tr.trackKey, tr)
  }
  val maxLen = cloudPlatformLists.maxOfOrNull { it.size } ?: 0
  for (i in 0 until maxLen) {
    for (list in cloudPlatformLists) {
      val tr = list.getOrNull(i) ?: continue
      out.putIfAbsent(tr.trackKey, tr)
    }
  }
  return out.values.toList()
}
