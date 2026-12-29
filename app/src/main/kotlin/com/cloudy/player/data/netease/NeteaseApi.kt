package com.cloudy.player.data.netease

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.TimeUnit

class NeteaseException(message: String, val code: Int = -1) : IOException(message)

/**
 * NetEase Cloud Music client implementing public web endpoints and desktop EAPI endpoints
 * matching `nya-owo/cloudy/internal/netease/`.
 */
class NeteaseApi(private val sessionStore: SessionStore) {
  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
  }

  private val client = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .build()

  suspend fun getPersonalizedPlaylists(limit: Int = 20): List<Playlist> = withContext(Dispatchers.IO) {
    val body = webGet("/api/personalized/playlist", mapOf("limit" to limit.toString()))
    val res = json.decodeFromString<PersonalizedResponse>(body)
    res.result.map { it.toPlaylist() }
  }

  suspend fun getHighQualityPlaylists(limit: Int = 12): List<Playlist> = withContext(Dispatchers.IO) {
    val body = webGet(
      "/api/playlist/highquality/list",
      mapOf("cat" to "全部", "limit" to limit.toString(), "lasttime" to "0"),
    )
    val res = json.decodeFromString<HighQualityResponse>(body)
    res.playlists.map { it.toPlaylist() }
  }

  suspend fun getToplists(): List<Playlist> = withContext(Dispatchers.IO) {
    val body = webGet("/api/toplist/detail")
    val res = json.decodeFromString<ToplistResponse>(body)
    res.list.map { it.toPlaylist() }
  }

  suspend fun getPlaylistDetail(id: Long): Playlist =
    getPlaylistDetailPaged(id).playlistWithSongs

  suspend fun getPlaylistDetailPaged(
    id: Long,
    firstBatchLimit: Int = 400,
  ): com.cloudy.player.data.multi.PlaylistPageBatch = withContext(Dispatchers.IO) {
    val body = webGet("/api/v6/playlist/detail", mapOf("id" to id.toString(), "n" to "1000"))
    val res = json.decodeFromString<PlaylistDetailResponse>(body)
    val dto = res.playlist ?: throw NeteaseException("歌单不存在", res.code)
    val baseTracks = dto.tracks.toMutableList()
    val privMap = res.privileges.associateBy { it.id }.toMutableMap()

    val allMissingIds = dto.trackIds
      .map { it.id }
      .filter { tid -> baseTracks.none { it.id == tid } }
    val missingBatch = allMissingIds.take(firstBatchLimit)
    val remainingIds = allMissingIds.drop(missingBatch.size)

    val allIds = (baseTracks.map { it.id } + missingBatch).distinct()
    if (allIds.isNotEmpty()) {
      runCatching { getSongDetails(allIds) }.getOrNull()?.let { detailed ->
        val detailedById = detailed.associateBy { it.id }
        for (i in baseTracks.indices) {
          detailedById[baseTracks[i].id]?.privilege?.let { privMap[baseTracks[i].id] = it }
        }
        missingBatch.forEach { tid ->
          detailedById[tid]?.let { baseTracks.add(it) }
        }
      }
    }

    val finalTracks = baseTracks.map { tr ->
      val priv = privMap[tr.id] ?: tr.privilege
      if (priv != null) tr.copy(privilege = priv) else tr
    }
    val playlist = dto.toPlaylist(finalTracks)
    com.cloudy.player.data.multi.PlaylistPageBatch(
      detail = playlist,
      songs = finalTracks,
      nextPage = if (remainingIds.isNotEmpty()) 2 else 1,
      hasMore = remainingIds.isNotEmpty(),
      remainingTrackIds = remainingIds,
    )
  }

  suspend fun getSongDetails(ids: List<Long>): List<Track> = withContext(Dispatchers.IO) {
    if (ids.isEmpty()) return@withContext emptyList()
    val out = mutableListOf<Track>()
    ids.chunked(400).forEach { batch ->
      val cJson = "[" + batch.joinToString(",") { """{"id":$it}""" } + "]"
      val body = eapiPost(
        "/api/v3/song/detail",
        buildJsonObject { put("c", cJson) },
      )
      val res = json.decodeFromString<SongDetailResponse>(body)
      if (res.code != 200) throw NeteaseException("获取歌曲详情失败 (${res.code})", res.code)
      val privMap = res.privileges.associateBy { it.id }
      res.songs.forEach { tr ->
        out += tr.copy(privilege = privMap[tr.id] ?: tr.privilege)
      }
    }
    out
  }

  suspend fun search(query: String, kind: SearchKind, offset: Int = 0, limit: Int = 30): SearchPage =
    withContext(Dispatchers.IO) {
      val body = webGet("/api/cloudsearch/pc", mapOf(
        "s" to query, "type" to kind.code.toString(), "limit" to limit.toString(),
        "offset" to offset.toString(), "total" to "true",
      ))
      val page = decodeSearchPage(body, kind)
      if (page.songs.isEmpty()) page else page.copy(songs = detailedTracks(page.songs))
    }

  private suspend fun detailedTracks(songs: List<Track>): List<Track> {
    val details = runCatching { getSongDetails(songs.map { it.id }) }.getOrNull().orEmpty()
    return songs.withDetails(details)
  }

  internal fun decodeSearchPage(body: String, kind: SearchKind): SearchPage {
    val r = json.decodeFromString<SearchResponse>(body).result
    val entries = when (kind) {
      SearchKind.SONG -> return SearchPage(songs = r.songs, total = maxOf(r.songCount, r.songs.size))
      SearchKind.ARTIST -> r.artists.map { it.toEntry(kind) }
      SearchKind.ALBUM -> r.albums.map { it.toEntry(kind) }
      SearchKind.PLAYLIST -> r.playlists.map { it.toPlaylist().searchEntry() }
      SearchKind.USER -> r.userprofiles.map { it.toEntry(kind) }
      SearchKind.PODCAST -> r.djRadios.map { it.toEntry(kind) }
    }
    val count = when (kind) {
      SearchKind.ARTIST -> r.artistCount
      SearchKind.ALBUM -> r.albumCount
      SearchKind.PLAYLIST -> r.playlistCount
      SearchKind.USER -> r.userprofileCount
      SearchKind.PODCAST -> r.djRadiosCount
    }
    return SearchPage(entries = entries, total = maxOf(count, entries.size))
  }

  suspend fun getSearchSuggestions(query: String): SearchPage = withContext(Dispatchers.IO) {
    val body = webGet("/api/search/suggest/web", mapOf("s" to query))
    val r = json.decodeFromString<SearchSuggestResponse>(body).result
    SearchPage(songs = r.songs.map { it.toTrack() }, entries = buildList {
      r.artists.filter { it.id > 0 && it.name.isNotBlank() }.forEach { add(it.toEntry(SearchKind.ARTIST)) }
      r.albums.forEach { add(it.toEntry(SearchKind.ALBUM)) }
      r.playlists.forEach { add(it.toPlaylist().searchEntry()) }
    })
  }

  suspend fun searchDetail(entry: SearchEntry, offset: Int = 0): SearchPage = withContext(Dispatchers.IO) {
    when (entry.kind) {
      SearchKind.ARTIST, SearchKind.ALBUM -> {
        val path = if (entry.kind == SearchKind.ARTIST) "artist" else "album"
        val detail = json.decodeFromString<CatalogDetail>(webGet("/api/v1/$path/${entry.id}"))
        val tracks = if (entry.kind == SearchKind.ARTIST) detail.hotSongs else detail.songs
        SearchPage(songs = detailedTracks(tracks))
      }
      SearchKind.USER -> SearchPage(entries = getUserPlaylists(entry.id).filter { it.creator.userId == entry.id }.map { it.searchEntry() })
      SearchKind.PODCAST -> {
        val body = webGet("/api/dj/program/byradio", mapOf("radioId" to entry.id.toString(),
          "limit" to "30", "offset" to offset.toString(), "asc" to "false"))
        val detail = json.decodeFromString<CatalogDetail>(body)
        val tracks = detail.programs.map { p ->
          p.mainSong.toTrack().copy(name = p.name, durationMs = p.duration,
            artists = listOf(Artist(name = entry.title)),
            album = Album(name = entry.title, picUrl = p.coverUrl.ifBlank { entry.image }))
        }
        SearchPage(songs = tracks, total = offset + tracks.size + if (detail.more) 1 else 0)
      }
      else -> error("不支持的详情类型")
    }
  }

  suspend fun profileSummary(uid: Long) = withContext(Dispatchers.IO) {
    val p = json.decodeFromString<CatalogDetail>(webGet("/api/v1/user/detail/$uid")).profile
    p?.let { "${it.follows} 关注  ·  ${it.followeds} 粉丝" + if (it.signature.isBlank()) "" else "\n${it.signature}" }.orEmpty()
  }

  suspend fun savedCatalog(
    kind: SearchKind,
    onProgress: ((List<SearchEntry>) -> Unit)? = null,
  ) = withContext(Dispatchers.IO) {
    val path = if (kind == SearchKind.ALBUM) "album" else "artist"
    val limit = subscriptionLimit(kind)
    val account = sessionStore.profile.value?.userId
    if (account == null || !sessionStore.cookies.value.hasSession) throw NeteaseException("请先登录",301)
    libraryPages(limit, id = SearchEntry::id, onProgress = onProgress) { offset ->
      val body = webGet("/api/$path/sublist", mapOf(
        "limit" to limit.toString(), "offset" to offset.toString(), "total" to "true"))
      if (sessionStore.profile.value?.userId != account) throw NeteaseException("账号已切换，请重试")
      val page = json.decodeFromString<Subscriptions>(body)
      page.data.map { it.toEntry(kind) } to page.hasMore
    }
  }

  @Serializable
  data class AlbumCounts(val subCount: Long? = null, val commentCount: Long? = null, val shareCount: Long? = null)

  suspend fun albumCounts(id: Long) = withContext(Dispatchers.IO) {
    json.decodeFromString<AlbumCounts>(webGet("/api/album/detail/dynamic", mapOf("id" to id.toString())))
  }

  suspend fun catalogProfile(entry: SearchEntry) = withContext(Dispatchers.IO) {
    val artist = entry.kind == SearchKind.ARTIST
    val path = if (artist) "artist" else "album"
    val result = json.decodeFromString<CatalogDetail>(webGet("/api/v1/$path/${entry.id}"))
    val item = (if (artist) result.artist else result.album) ?: throw NeteaseException("暂时无法获取资料")
    CatalogProfile(item.toEntry(entry.kind), item.briefDesc.ifBlank { item.description },
      detailedTracks(if (artist) result.hotSongs else result.songs), item.artists.ifEmpty { listOf(item.artist) },
      item.followed || item.subscribed, item.publishTime, item.accountId)
  }

  @Serializable private data class EventRow(val eventTime: Long = 0, val json: String = "")
  @Serializable private data class EventPage(val events: List<EventRow> = emptyList())
  suspend fun artistEvents(accountId: Long) = withContext(Dispatchers.IO) {
    val body = webGet("/api/event/get/$accountId", mapOf("time" to "-1", "limit" to "30", "getcounts" to "true"))
    json.decodeFromString<EventPage>(body).events.mapNotNull { event ->
      val data = runCatching { json.parseToJsonElement(event.json) as? JsonObject }.getOrNull()
      val message = (data?.get("msg") as? JsonPrimitive)?.content.orEmpty()
      if (message.isBlank() || message == "null") null else event.eventTime to message
    }
  }

  suspend fun latestSongs(id: Long) = withContext(Dispatchers.IO) {
    val result = json.decodeFromString<CatalogDetail>(webGet("/api/v1/artist/songs",
      mapOf("id" to id.toString(), "order" to "time", "limit" to "50", "offset" to "0")))
    getSongDetails(result.songs.map { it.id })
  }

  suspend fun artistAlbums(id: Long, offset: Int) = withContext(Dispatchers.IO) {
    json.decodeFromString<CatalogDetail>(webGet("/api/artist/albums/$id",
      mapOf("offset" to offset.toString(), "limit" to "40"))).hotAlbums.map { it.toEntry(SearchKind.ALBUM) }
  }

  suspend fun setFavorite(kind: SearchKind, id: Long, save: Boolean) = withContext(Dispatchers.IO) {
    require(id > 0 && sessionStore.cookies.value.hasSession) { "请先登录" }
    val sub = if (save) "sub" else "unsub"
    val body = when (kind) {
      SearchKind.SONG -> eapiPost("/api/song/like", buildJsonObject {
        put("trackId", id.toString()); put("like", save.toString()); put("time", "3")
      })
      SearchKind.PLAYLIST -> eapiPost("/api/playlist/${sub}scribe", buildJsonObject { put("id", id.toString()) })
      SearchKind.ARTIST -> webPost("/api/artist/$sub", mapOf("artistId" to id.toString(), "artistIds" to "[$id]"))
      SearchKind.ALBUM -> webPost("/api/album/$sub", mapOf("id" to id.toString()))
      else -> error("不支持此类收藏")
    }
    checkStatus(body)
  }

  suspend fun addToPlaylist(id: Long, track: Long) = withContext(Dispatchers.IO) {
    checkStatus(eapiPost("/api/playlist/manipulate/tracks", buildJsonObject {
      put("pid", id.toString()); put("trackIds", "[$track]"); put("op", "add"); put("imme", "true")
    }))
  }

  suspend fun removeFromPlaylist(id: Long, track: Long) = withContext(Dispatchers.IO) {
    require(id > 0 && track > 0 && sessionStore.cookies.value.hasSession) { "请先登录网易云账号" }
    val first = eapiPost("/api/playlist/manipulate/tracks", buildJsonObject {
      put("pid", id.toString()); put("trackIds", "[$track]"); put("op", "del"); put("imme", "true")
    })
    val firstStatus = runCatching { json.decodeFromString<ApiStatus>(first) }.getOrNull()
    if (firstStatus?.code == 512) {
      checkStatus(eapiPost("/api/playlist/manipulate/tracks", buildJsonObject {
        put("pid", id.toString()); put("trackIds", "[$track,$track]"); put("op", "del"); put("imme", "true")
      }))
    } else {
      checkStatus(first)
    }
  }

  suspend fun updatePlaylistMeta(id: Long, name: String, description: String) = withContext(Dispatchers.IO) {
    require(id > 0 && sessionStore.cookies.value.hasSession) { "请先登录网易云账号" }
    val cleanName = name.trim()
    require(cleanName.isNotEmpty()) { "歌单名称不能为空" }
    checkStatus(eapiPost("/api/playlist/update/name", buildJsonObject {
      put("id", id.toString())
      put("name", cleanName)
    }))
    checkStatus(eapiPost("/api/playlist/desc/update", buildJsonObject {
      put("id", id.toString())
      put("desc", description.trim())
    }))
  }

  suspend fun reorderPlaylistTracks(id: Long, trackIds: List<Long>) = withContext(Dispatchers.IO) {
    require(id > 0 && trackIds.isNotEmpty() && sessionStore.cookies.value.hasSession) { "请先登录网易云账号" }
    val serialized = "[${trackIds.joinToString(",")}]"
    checkStatus(eapiPost("/api/playlist/manipulate/tracks", buildJsonObject {
      put("op", "update")
      put("pid", id.toString())
      put("trackIds", serialized)
    }))
  }

  private fun checkStatus(body: String) {
    val status = json.decodeFromString<ApiStatus>(body)
    if (status.code == 301) throw NeteaseException("登录已失效，请重新登录",301)
    if (status.code != 200 || (json.parseToJsonElement(body) as? JsonObject)?.get("code") == null)
      throw NeteaseException(status.message.ifBlank { status.msg }.ifBlank { "操作失败 (${status.code})" },status.code)
  }

  @Serializable private data class DownloadResponse(val data: SongUrlData? = null)
  suspend fun downloadSource(id: Long, quality: AudioQuality) = withContext(Dispatchers.IO) {
    val body = eapiPost("/api/song/enhance/download/url/v1", buildJsonObject {
      put("id", id.toString()); put("level", quality.level)
      put("encodeType", if (quality.isLossless) "flac" else "mp3")
    })
    val data = json.decodeFromString<DownloadResponse>(body).data ?: throw NeteaseException("该账号没有下载权限")
    toSongStream(data, quality)
  }

  suspend fun getSongStream(trackId: Long, quality: AudioQuality): SongStream = withContext(Dispatchers.IO) {
    try {
      requestEapiSongUrl(trackId, quality)
    } catch (e: NeteaseException) {
      // Fallback to web endpoint if desktop EAPI returns -460 or service error, matching netease.go
      runCatching { requestWebSongUrl(trackId, quality) }.getOrElse {
        if (quality.isLossless) {
          requestWebSongUrl(trackId, AudioQuality.EXHIGH)
        } else {
          throw e
        }
      }
    }
  }

  private fun requestEapiSongUrl(trackId: Long, quality: AudioQuality): SongStream {
    val encode = if (quality.isLossless) "flac" else "mp3"
    val body = eapiPost(
      "/api/song/enhance/player/url/v1",
      buildJsonObject {
        put("ids", "[$trackId]")
        put("level", quality.level)
        put("encodeType", encode)
      },
    )
    val res = json.decodeFromString<SongUrlResponse>(body)
    if (res.code != 0 && res.code != 200) {
      throw NeteaseException("获取播放地址失败 (${res.code})", res.code)
    }
    val item = res.data.firstOrNull() ?: throw NeteaseException("未获取到播放地址", res.code)
    return toSongStream(item, quality)
  }

  private fun requestWebSongUrl(trackId: Long, quality: AudioQuality): SongStream {
    val encode = if (quality.isLossless) "flac" else "mp3"
    val body = webGet(
      "/api/song/enhance/player/url/v1",
      mapOf(
        "ids" to "[$trackId]",
        "level" to quality.level,
        "encodeType" to encode,
      ),
    )
    val res = json.decodeFromString<SongUrlResponse>(body)
    if (res.code != 0 && res.code != 200) {
      throw NeteaseException("获取播放地址失败 (${res.code})", res.code)
    }
    val item = res.data.firstOrNull() ?: throw NeteaseException("未获取到播放地址", res.code)
    return toSongStream(item, quality)
  }

  private fun toSongStream(d: SongUrlData, askedQuality: AudioQuality): SongStream {
    if (d.freeTrialInfo != null && d.freeTrialInfo.toString() != "null") {
      throw NeteaseException("该歌曲为 VIP 试听片段，登录后可播完整版", d.code)
    }
    if (d.url.isBlank()) {
      val msg = when (d.code) {
        404 -> "暂无音源版权"
        -110, -100, -10 -> "当前账号暂无权限播放此歌曲"
        else -> "暂未获取到可播放链接 (${d.code})"
      }
      throw NeteaseException(msg, d.code)
    }
    return SongStream(
      url = upgradeStreamUrl(d.url),
      size = d.size,
      type = d.type.lowercase().ifBlank { if (askedQuality.isLossless) "flac" else "mp3" },
      level = d.level.ifBlank { askedQuality.level },
      md5 = d.md5,
    )
  }

  suspend fun getLyrics(trackId: Long): LyricTexts = withContext(Dispatchers.IO) {
    val webBody = runCatching {
      webGet("/api/song/lyric", mapOf("id" to trackId.toString(), "lv" to "1", "tv" to "-1", "rv" to "-1"))
    }.getOrNull()
    val webRes = webBody?.let { runCatching { json.decodeFromString<LyricApiResponse>(it) }.getOrNull() }

    val eapiBody = runCatching {
      eapiPost(
        "/api/song/lyric/v1",
        buildJsonObject {
          put("id", trackId.toString())
          put("cp", false)
          put("tv", 0)
          put("lv", 0)
          put("rv", 0)
          put("kv", 0)
          put("yv", 0)
          put("ytv", 0)
          put("yrv", 0)
        },
      )
    }.getOrNull()
    val eapiRes = eapiBody?.let { runCatching { json.decodeFromString<LyricApiResponse>(it) }.getOrNull() }

    val yrc = eapiRes?.yrc?.lyric.orEmpty()
    val lrc = webRes?.lrc?.lyric.orEmpty().ifBlank { eapiRes?.lrc?.lyric.orEmpty() }
    var translation = webRes?.tlyric?.lyric.orEmpty().ifBlank { eapiRes?.tlyric?.lyric.orEmpty() }
    var roman = webRes?.romalrc?.lyric.orEmpty().ifBlank { eapiRes?.romalrc?.lyric.orEmpty() }
    if (yrc.isNotBlank() && eapiRes != null && eapiRes.ytlrc.lyric.isNotBlank()) {
      translation = eapiRes.ytlrc.lyric
    }
    if (yrc.isNotBlank() && eapiRes != null && eapiRes.yromlrc.lyric.isNotBlank()) {
      roman = eapiRes.yromlrc.lyric
    }
    LyricTexts(lrc = lrc, translation = translation, yrc = yrc, roman = roman)
  }

  suspend fun createQrKey(): String = withContext(Dispatchers.IO) {
    val body = eapiPost(
      "/api/login/qrcode/unikey",
      buildJsonObject { put("type", 3) },
    )
    val res = json.decodeFromString<QrKeyResponse>(body)
    res.unikey.ifBlank { throw NeteaseException("获取登录二维码失败 (${res.code})", res.code) }
  }

  fun qrLoginUrl(key: String): String = "https://music.163.com/login?codekey=$key"

  suspend fun checkQrLogin(key: String): QrCheckResult = withContext(Dispatchers.IO) {
    val body = eapiPost(
      "/api/login/qrcode/client/login",
      buildJsonObject {
        put("key", key)
        put("type", 3)
      },
    )
    val res = json.decodeFromString<QrCheckResponse>(body)
    val state = when (res.code) {
      800 -> QrLoginState.EXPIRED
      801 -> QrLoginState.WAITING
      802 -> QrLoginState.SCANNED
      803 -> QrLoginState.CONFIRMED
      else -> QrLoginState.ERROR
    }
    QrCheckResult(
      state = state,
      code = res.code,
      message = res.message,
      nickname = res.nickname,
      avatarUrl = res.avatarUrl,
    )
  }

  suspend fun getCurrentAccount(): UserProfile? = withContext(Dispatchers.IO) {
    val body = webGet("/api/nuser/account/get")
    val res = json.decodeFromString<AccountResponse>(body)
    val p = res.profile ?: return@withContext null
    UserProfile(userId = p.userId, nickname = p.nickname, avatarUrl = p.avatarUrl).also {
      sessionStore.setProfile(it)
    }
  }

  suspend fun importCookie(raw: String): UserProfile = withContext(Dispatchers.IO) {
    val parsed = SessionStore.parseCookieInput(raw)
      ?: throw NeteaseException("Cookie 中未找到有效的 MUSIC_U")
    // Validate independently. A failed re-login must not erase the existing profile.
    val request = Request.Builder().url("${EapiCrypto.WEB_API_BASE}/api/nuser/account/get")
      .header("User-Agent", EapiCrypto.WEB_UA)
      .header("Referer", "${EapiCrypto.WEB_API_BASE}/")
      .applySessionCookieHeader(parsed).build()
    client.newCall(request).execute().use { response ->
      val p = json.decodeFromString<AccountResponse>(response.body?.string().orEmpty()).profile
        ?: throw NeteaseException("Cookie 已失效或无法验证账号")
      sessionStore.updateCookies(musicU = parsed.musicU, csrf = parsed.csrf, nmtid = parsed.nmtid)
      captureSetCookies(response)
      UserProfile(p.userId, p.nickname, p.avatarUrl).also { sessionStore.setProfile(it) }
    }
  }

  suspend fun sendSmsCaptcha(phone: String, countryCode: String = "86") = withContext(Dispatchers.IO) {
    val cleanPhone = phone.trim()
    val ctcode = countryCode.trim().removePrefix("+").ifBlank { "86" }
    if (cleanPhone.length < 5) {
      throw NeteaseException("请输入正确的手机号")
    }
    val body = eapiPost(
      "/api/sms/captcha/sent",
      buildJsonObject {
        put("cellphone", cleanPhone)
        put("ctcode", ctcode)
        put("secrete", "music_middleuser_pclogin")
      },
    )
    val status = runCatching { json.decodeFromString<ApiStatus>(body) }.getOrNull()
      ?: throw NeteaseException("短信服务返回异常，请稍后重试")
    if (status.code != 200) {
      throw NeteaseException(mapLoginError(status.code, status.message.ifBlank { status.msg }), status.code)
    }
  }

  suspend fun loginWithCaptcha(
    phone: String,
    captcha: String,
    countryCode: String = "86",
  ): UserProfile = withContext(Dispatchers.IO) {
    val cleanPhone = phone.trim()
    val cleanCaptcha = captcha.trim()
    val ctcode = countryCode.trim().removePrefix("+").ifBlank { "86" }
    if (cleanPhone.length < 5) throw NeteaseException("请输入正确的手机号")
    if (cleanCaptcha.length < 4) throw NeteaseException("请输入收到的短信验证码")

    val payload = buildJsonObject {
      put("type", "1")
      put("https", "true")
      put("phone", cleanPhone)
      put("countrycode", ctcode)
      put("captcha", cleanCaptcha)
      put("remember", "true")
      put("rememberLogin", "true")
    }
    val body = postCellphoneLogin(payload)
    finalizeLoginResponse(body)
  }

  suspend fun loginWithPassword(
    account: String,
    password: String,
    countryCode: String = "86",
  ): UserProfile = withContext(Dispatchers.IO) {
    val cleanAccount = account.trim()
    if (cleanAccount.isBlank()) throw NeteaseException("请输入手机号或网易邮箱")
    if (password.isEmpty()) throw NeteaseException("请输入登录密码")
    val md5Password = EapiCrypto.md5HexLower(password)

    val body = if (cleanAccount.contains("@")) {
      eapiPost(
        "/api/w/login",
        buildJsonObject {
          put("type", "0")
          put("https", "true")
          put("username", cleanAccount)
          put("password", md5Password)
          put("remember", "true")
          put("rememberLogin", "true")
        },
      )
    } else {
      val ctcode = countryCode.trim().removePrefix("+").ifBlank { "86" }
      postCellphoneLogin(
        buildJsonObject {
          put("type", "1")
          put("https", "true")
          put("phone", cleanAccount)
          put("countrycode", ctcode)
          put("password", md5Password)
          put("remember", "true")
          put("rememberLogin", "true")
        },
      )
    }
    finalizeLoginResponse(body)
  }

  private fun postCellphoneLogin(payload: JsonObject): String {
    val primary = runCatching { eapiPost("/api/w/login/cellphone", payload) }.getOrNull()
    if (primary != null) {
      val status = runCatching { json.decodeFromString<ApiStatus>(primary) }.getOrNull()
      if (status != null && status.code != 404) {
        return primary
      }
    }
    return eapiPost("/api/login/cellphone", payload)
  }

  private suspend fun finalizeLoginResponse(body: String): UserProfile {
    val res = runCatching { json.decodeFromString<LoginResponse>(body) }.getOrNull()
      ?: throw NeteaseException("登录响应解析失败，请稍后重试")
    if (res.code != 200) {
      val rawMsg = res.message.ifBlank { res.msg }
      throw NeteaseException(mapLoginError(res.code, rawMsg), res.code)
    }
    if (res.cookie.isNotBlank()) {
      SessionStore.parseCookieInput(res.cookie)?.let { parsed ->
        sessionStore.updateCookies(
          musicU = parsed.musicU.ifBlank { null },
          csrf = parsed.csrf.ifBlank { null },
          nmtid = parsed.nmtid.ifBlank { null },
        )
      }
    }
    val p = res.profile
    if (p != null && p.userId != 0L) {
      return UserProfile(userId = p.userId, nickname = p.nickname, avatarUrl = p.avatarUrl).also {
        sessionStore.setProfile(it)
      }
    }
    return getCurrentAccount()
      ?: throw NeteaseException("登录已通过但未能同步账号资料，请重试")
  }

  private fun mapLoginError(code: Int, rawMsg: String): String = when (code) {
    400 -> rawMsg.ifBlank { "手机号格式有误或请求无效" }
    405 -> rawMsg.ifBlank { "操作过于频繁，请稍后再试" }
    501 -> "该账号尚未注册网易云音乐"
    502 -> "账号或密码错误，请检查后重试"
    503 -> "验证码错误或已过期，请重新输入"
    -462, 8821, 10004 -> {
      val detail = rawMsg.takeIf { it.isNotBlank() }?.let { "：$it" }.orEmpty()
      "触发网易云安全风控（$code$detail），建议改用手机验证码或扫码登录"
    }
    else -> rawMsg.ifBlank { "登录失败 ($code)" }
  }

  suspend fun getDailyRecommendedSongs(): List<Track> = withContext(Dispatchers.IO) {
    val body = webGet("/api/v3/discovery/recommend/songs")
    val res = json.decodeFromString<DailySongsResponse>(body)
    val songs = res.data?.dailySongs.orEmpty()
    val details = runCatching { getSongDetails(songs.map { it.id }) }.getOrNull().orEmpty()
    songs.withDetails(details)
  }

  @Serializable private data class StyleConfig(val categorys: List<StyleCategory> = emptyList())
  @Serializable private data class StyleConfigResponse(val data: StyleConfig? = null)
  @Serializable private data class StyleResponse(val data: DailyStyle? = null)

  internal suspend fun styleCategories(): List<StyleCategory> = withContext(Dispatchers.IO) {
    val body = eapiPost("/api/homepage/daily/song/config/get", buildJsonObject {})
    checkStatus(body)
    json.decodeFromString<StyleConfigResponse>(body).data?.categorys.orEmpty()
      .filter { it.tagVOList.isNotEmpty() }.ifEmpty { throw NeteaseException("暂无可选风格") }
  }

  internal suspend fun saveStyle(owner: Long, selection: StyleSelection) = withContext(Dispatchers.IO) {
    if (sessionStore.profile.value?.userId != owner) throw NeteaseException("账号已变化，请重新选择")
    checkStatus(eapiPost("/api/homepage/daily/song/tag/save", selection.payload()))
  }

  internal suspend fun dailyStyle(): DailyStyle = withContext(Dispatchers.IO) {
    val body = eapiPost("/api/homepage/category/daily/song/list", buildJsonObject {})
    checkStatus(body)
    val style = json.decodeFromString<StyleResponse>(body).data ?: throw NeteaseException("风格推荐加载失败")
    val songs = style.dailySongs
    if (songs.isEmpty()) return@withContext style
    val details = runCatching { getSongDetails(songs.map { it.id }) }.getOrDefault(emptyList()).associateBy { it.id }
    style.copy(dailySongs = songs.map { details[it.id] ?: it })
  }

  suspend fun getRecommendedPlaylists(): List<Playlist> = withContext(Dispatchers.IO) {
    val body = webGet("/api/v1/discovery/recommend/resource")
    val res = json.decodeFromString<RecommendResourceResponse>(body)
    res.recommend.map { it.toPlaylist() }
  }

  suspend fun getPersonalFm(mode: String = "DEFAULT"): List<Track> = withContext(Dispatchers.IO) {
    val body = eapiPost(
      "/api/v1/radio/get",
      buildJsonObject {
        put("mode", mode)
        put("limit", 3)
      },
    )
    val res = json.decodeFromString<FmResponse>(body)
    if (res.code != 200) throw NeteaseException("获取私人 FM 失败 (${res.code})", res.code)
    getSongDetails(res.data.map { it.id })
  }

  suspend fun getUserPlaylists(
    uid: Long,
    onProgress: ((List<Playlist>) -> Unit)? = null,
  ): List<Playlist> = withContext(Dispatchers.IO) {
    libraryPages(limit = 200, maxPages = 25, id = Playlist::id, onProgress = onProgress) { offset ->
      val body = webGet("/api/user/playlist", mapOf("uid" to uid.toString(), "limit" to "200", "offset" to offset.toString()))
      val res = json.decodeFromString<UserPlaylistsResponse>(body)
      res.playlist.map { it.toPlaylist().forLibrary(uid) } to res.more
    }
  }

  suspend fun getLikedIds(uid: Long): Set<Long> = withContext(Dispatchers.IO) {
    val body = eapiPost(
      "/api/song/like/get",
      buildJsonObject { put("uid", uid.toString()) },
    )
    val res = json.decodeFromString<LikedIdsResponse>(body)
    if (res.code != 200) throw NeteaseException("获取喜欢列表失败 (${res.code})", res.code)
    res.ids.toSet()
  }

  suspend fun getSongWiki(songId: Long): SongWiki = withContext(Dispatchers.IO) {
    coroutineScope {
      val blockJob = async {
        runCatching {
          eapiPost(
            "/api/song/play/about/block/page",
            buildJsonObject { put("songId", songId.toString()) },
          )
        }
      }
      val infoJob = async {
        runCatching {
          val extJson = """{"states":{"playingResource":{"current":$songId,"scene":"songWiki"}}}"""
          eapiPost(
            "/api/link/page/parent/relation/construct/info",
            buildJsonObject {
              put("extJson", extJson)
              put("positionCode", "songWikiMainPosition")
            },
          )
        }
      }
      val blockRes = blockJob.await()
      val infoRes = infoJob.await()
      if (blockRes.isFailure && infoRes.isFailure) {
        throw (blockRes.exceptionOrNull() ?: infoRes.exceptionOrNull() ?: NeteaseException("百科加载失败"))
      }
      SongWikiParser.parse(blockRes.getOrNull(), infoRes.getOrNull())
    }
  }

  @Serializable private data class PostedComment(val comment: MusicComment? = null)

  suspend fun postSongComment(id: Long, text: String, uid: Long): MusicComment = withContext(Dispatchers.IO) {
    require(id > 0 && text.isNotBlank())
    requireCommentAccount(uid)
    val body = eapiPost("/api/resource/comments/add", buildJsonObject {
      put("threadId", "R_SO_4_$id")
      put("content", text.trim())
    })
    checkStatus(body)
    json.decodeFromString<PostedComment>(body).comment ?: error("未返回评论，请刷新确认后再试")
  }

  private fun requireCommentAccount(uid: Long) {
    check(sessionStore.profile.value?.userId == uid && sessionStore.cookies.value.hasSession) { "请重新登录" }
  }

  suspend fun likeSongComment(id: Long, comment: Long, like: Boolean, uid: Long) = withContext(Dispatchers.IO) {
    require(id > 0 && comment > 0)
    requireCommentAccount(uid)
    val action = if (like) "like" else "unlike"
    checkStatus(eapiPost("/api/v1/comment/$action", buildJsonObject {
      put("threadId", "R_SO_4_$id")
      put("commentId", comment.toString())
    }))
  }

  suspend fun comments(thread: String, offset: Int): ThreadComments = withContext(Dispatchers.IO) {
    val body = webGet("/api/v1/resource/comments/$thread",
      mapOf("limit" to "20", "offset" to offset.toString()))
    checkStatus(body)
    json.decodeFromString<ThreadComments>(body)
  }

  @Serializable private data class WeekRank(val weekData: List<RankRow> = emptyList())
  @Serializable private data class RankRow(val song: Track)

  suspend fun getWeekTracks(uid: Long): List<Track> = withContext(Dispatchers.IO) {
    val body = webGet("/api/v1/play/record", mapOf("uid" to uid.toString(), "type" to "1"))
    val songs = json.decodeFromString<WeekRank>(body).weekData.map { it.song }
    val details = runCatching { getSongDetails(songs.map { it.id }) }.getOrNull().orEmpty().associateBy { it.id }
    songs.map { details[it.id] ?: it }
  }

  suspend fun getRecentPlays(limit: Int = 50): List<Track> = withContext(Dispatchers.IO) {
    val body = eapiPost(
      "/api/play-record/song/list",
      buildJsonObject { put("limit", limit) },
    )
    val res = json.decodeFromString<RecentPlaysResponse>(body)
    if (res.code != 200) throw NeteaseException("获取最近播放失败 (${res.code})", res.code)
    val songs = res.data?.list?.mapNotNull { it.data }.orEmpty()
    val details = runCatching { getSongDetails(songs.map { it.id }) }.getOrNull().orEmpty()
    songs.withDetails(details)
  }

  private fun webGet(path: String, query: Map<String, String> = emptyMap()): String {
    val urlBuilder = "${EapiCrypto.WEB_API_BASE}$path".toHttpUrl().newBuilder()
    query.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
    return webRequest(Request.Builder().url(urlBuilder.build()).get())
  }

  internal suspend fun togetherRequest(path: String, params: JsonObject): JsonObject = withContext(Dispatchers.IO) {
    val body = if (path == "contacts") {
      webPost("/api/msg/private/users", mapOf("offset" to "0", "limit" to "30", "total" to "true"))
    } else eapiPost("/api/listen/together/" + path, params)
    json.parseToJsonElement(body) as JsonObject
  }

  private fun webPost(path: String, params: Map<String,String>): String {
    val form = FormBody.Builder()
    params.forEach { (k,v) -> form.add(k,v) }
    return webRequest(Request.Builder().url("${EapiCrypto.WEB_API_BASE}$path").post(form.build()))
  }

  private fun webRequest(builder: Request.Builder): String {
    val req = builder.header("User-Agent", EapiCrypto.WEB_UA)
      .header("Referer", "${EapiCrypto.WEB_API_BASE}/")
      .applySessionCookieHeader()
      .build()
    client.newCall(req).execute().use { res ->
      captureSetCookies(res)
      val body = res.body?.string().orEmpty()
      val status = runCatching { json.decodeFromString<ApiStatus>(body) }.getOrNull()
      if (status != null && status.code != 200) {
        if (status.code == 301) throw NeteaseException("登录已失效，请重新登录",301)
        val msg = status.message.ifBlank { status.msg }.ifBlank { "请求失败 (${status.code})" }
        throw NeteaseException(msg, status.code)
      }
      if (!res.isSuccessful) {
        throw NeteaseException("HTTP ${res.code}", res.code)
      }
      return body
    }
  }

  private fun eapiPost(path: String, payload: JsonObject): String {
    val cookies = sessionStore.cookies.value
    val headerMap = EapiCrypto.eapiHeaderMap(
      deviceId = sessionStore.deviceId,
      musicU = cookies.musicU,
      nmtid = cookies.nmtid,
      csrf = cookies.csrf,
    )
    val fullPayload = buildJsonObject {
      payload.forEach { (k, v) -> put(k, v) }
      put("header", EapiCrypto.eapiHeaderJson(headerMap))
      put("e_r", JsonPrimitive(false))
    }
    val encrypted = EapiCrypto.eapiEncrypt(path, json.encodeToString(JsonElement.serializer(), fullPayload))
    val targetUrl = "${EapiCrypto.EAPI_DOMAIN}/eapi/${path.removePrefix("/api/")}"
    val req = Request.Builder()
      .url(targetUrl)
      .post(FormBody.Builder().add("params", encrypted).build())
      .header("User-Agent", EapiCrypto.EAPI_UA)
      .header("Cookie", EapiCrypto.eapiCookieHeader(headerMap))
      .build()
    client.newCall(req).execute().use { res ->
      captureSetCookies(res)
      val body = res.body?.string().orEmpty()
      if (!res.isSuccessful && body.isBlank()) {
        throw NeteaseException("HTTP ${res.code}", res.code)
      }
      return body
    }
  }

  private fun Request.Builder.applySessionCookieHeader(c: SessionCookies = sessionStore.cookies.value): Request.Builder {
    val parts = buildList {
      if (c.musicU.isNotEmpty()) add("MUSIC_U=${c.musicU}")
      if (c.csrf.isNotEmpty()) add("__csrf=${c.csrf}")
      if (c.nmtid.isNotEmpty()) add("NMTID=${c.nmtid}")
    }
    if (parts.isNotEmpty()) header("Cookie", parts.joinToString("; "))
    return this
  }

  private fun captureSetCookies(res: Response) {
    var musicU: String? = null
    var csrf: String? = null
    var nmtid: String? = null
    res.headers("Set-Cookie").forEach { raw ->
      val pair = raw.substringBefore(';').trim()
      val eq = pair.indexOf('=')
      if (eq <= 0) return@forEach
      val name = pair.substring(0, eq).trim()
      val value = pair.substring(eq + 1).trim()
      if (value.isEmpty()) return@forEach
      when (name) {
        "MUSIC_U" -> musicU = value
        "__csrf" -> csrf = value
        "NMTID" -> nmtid = value
      }
    }
    if (musicU != null || csrf != null || nmtid != null) {
      sessionStore.updateCookies(musicU = musicU, csrf = csrf, nmtid = nmtid)
    }
  }

  private fun upgradeStreamUrl(raw: String): String {
    if (!raw.startsWith("http://")) return raw
    val host = runCatching { URI(raw).host }.getOrNull().orEmpty()
    val isIp = host.isNotEmpty() && runCatching {
      host.all { it.isDigit() || it == '.' || it == ':' } && InetAddress.getByName(host) != null
    }.getOrDefault(false)
    return if (isIp) raw else "https://${raw.removePrefix("http://")}"
  }

  // --- DTOs ---

  @Serializable
  private data class ApiStatus(
    val code: Int = 200,
    val message: String = "",
    val msg: String = "",
  )

  @Serializable
  private data class TrackIdRef(val id: Long = 0)

  @Serializable
  private data class PlaylistDto(
    val id: Long = 0,
    val name: String = "",
    val coverImgUrl: String = "",
    val picUrl: String = "",
    val description: String = "",
    val playCount: Double = 0.0,
    val playcount: Double = 0.0,
    val trackCount: Int = 0,
    val updateFrequency: String = "",
    val specialType: Int = 0,
    val commentCount: Int = 0,
    val subscribed: Boolean = false,
    val creator: PlaylistCreator = PlaylistCreator(),
    val tracks: List<Track> = emptyList(),
    val trackIds: List<TrackIdRef> = emptyList(),
  ) {
    fun toPlaylist(overrideTracks: List<Track>? = null) = Playlist(
      id = id,
      name = name,
      coverUrl = coverImgUrl.ifBlank { picUrl },
      description = description,
      playCount = if (playCount > 0) playCount else playcount,
      trackCount = trackCount,
      updateFrequency = updateFrequency,
      specialType = specialType,
      commentCount = commentCount,
      subscribed = subscribed,
      creator = creator,
      tracks = overrideTracks ?: tracks,
    )
  }

  @Serializable
  private data class PersonalizedResponse(
    val result: List<PlaylistDto> = emptyList(),
  )

  @Serializable
  private data class HighQualityResponse(
    val playlists: List<PlaylistDto> = emptyList(),
  )

  @Serializable
  private data class ToplistEntryDto(
    val id: Long = 0,
    val name: String = "",
    val coverImgUrl: String = "",
    val picUrl: String = "",
    val description: String = "",
    val playCount: Double = 0.0,
    val trackCount: Int = 0,
    val updateFrequency: String = "",
    val tracks: List<ChartLine> = emptyList(),
  ) {
    fun toPlaylist() = Playlist(
      id = id,
      name = name,
      coverUrl = coverImgUrl.ifBlank { picUrl },
      description = description,
      playCount = playCount,
      trackCount = trackCount,
      updateFrequency = updateFrequency,
      preview = tracks,
    )
  }

  @Serializable
  private data class ToplistResponse(val list: List<ToplistEntryDto> = emptyList())

  @Serializable
  private data class PlaylistDetailResponse(
    val code: Int = 200,
    val playlist: PlaylistDto? = null,
    val privileges: List<Privilege> = emptyList(),
  )

  @Serializable
  private data class SongDetailResponse(
    val code: Int = 200,
    val songs: List<Track> = emptyList(),
    val privileges: List<Privilege> = emptyList(),
  )

  @Serializable
  private data class CatalogItem(
    val accountId: Long = 0, val briefDesc: String = "", val description: String = "", val publishTime: Long = 0,
    val followed: Boolean = false, val subscribed: Boolean = false,
    val follows: Int = 0, val followeds: Int = 0,
    val id: Long = 0, val name: String = "", val picUrl: String = "", val img1v1Url: String = "",
    val artist: Artist = Artist(), val artists: List<Artist> = emptyList(),
    val albumSize: Int = 0, val musicSize: Int = 0,
    val userId: Long = 0, val nickname: String = "", val avatarUrl: String = "", val signature: String = "",
    val dj: PlaylistCreator = PlaylistCreator(), val programCount: Int = 0,
  ) {
    fun toEntry(kind: SearchKind): SearchEntry {
      if (kind == SearchKind.USER) return SearchEntry(kind, userId, nickname, signature, avatarUrl)
      val subtitle = when (kind) {
        SearchKind.ARTIST -> listOfNotNull(musicSize.takeIf { it > 0 }?.let { "$it 首单曲" },
          albumSize.takeIf { it > 0 }?.let { "$it 张专辑" }).joinToString(" · ")
        SearchKind.ALBUM -> artists.joinToString("、") { it.name }.ifBlank { artist.name }
        SearchKind.PODCAST -> listOf(dj.nickname, "$programCount 期").filter { it.isNotBlank() }.joinToString(" · ")
        else -> ""
      }
      return SearchEntry(kind, id, name, subtitle, picUrl.ifBlank { img1v1Url })
    }
  }

  @Serializable
  private data class ProgramDto(
    val name: String = "", val mainSong: LegacyTrackDto = LegacyTrackDto(),
    val duration: Long = 0, val coverUrl: String = "",
  )

  @Serializable
  private data class Subscriptions(val data: List<CatalogItem> = emptyList(), val hasMore: Boolean = false)

  @Serializable
  private data class CatalogDetail(
    val album: CatalogItem? = null, val artist: CatalogItem? = null,
    val profile: CatalogItem? = null, val hotAlbums: List<CatalogItem> = emptyList(),
    val songs: List<Track> = emptyList(), val hotSongs: List<Track> = emptyList(),
    val programs: List<ProgramDto> = emptyList(), val more: Boolean = false,
  )

  @Serializable
  private data class SearchResultDto(
    val songCount: Int = 0, val artistCount: Int = 0, val albumCount: Int = 0,
    val playlistCount: Int = 0, val userprofileCount: Int = 0, val djRadiosCount: Int = 0,
    val artists: List<CatalogItem> = emptyList(), val albums: List<CatalogItem> = emptyList(),
    val userprofiles: List<CatalogItem> = emptyList(), val djRadios: List<CatalogItem> = emptyList(),
    val songs: List<Track> = emptyList(),
    val playlists: List<PlaylistDto> = emptyList(),
  )

  @Serializable
  private data class SearchResponse(
    val result: SearchResultDto = SearchResultDto(),
  )

  @Serializable
  private data class LegacyAlbumDto(
    val id: Long = 0,
    val name: String = "",
    val picUrl: String = "",
  )

  @Serializable
  private data class LegacyTrackDto(
    val id: Long = 0,
    val name: String = "",
    val artists: List<Artist> = emptyList(),
    val album: LegacyAlbumDto = LegacyAlbumDto(),
    val duration: Long = 0,
    val fee: Int = 0,
  ) {
    fun toTrack() = Track(
      id = id,
      name = name,
      artists = artists,
      album = Album(id = album.id, name = album.name, picUrl = album.picUrl),
      durationMs = duration,
      fee = fee,
    )
  }

  @Serializable
  private data class SearchSuggestResultDto(
    val songs: List<LegacyTrackDto> = emptyList(),
    val artists: List<CatalogItem> = emptyList(),
    val albums: List<CatalogItem> = emptyList(),
    val playlists: List<PlaylistDto> = emptyList(),
  )

  @Serializable
  private data class SearchSuggestResponse(
    val result: SearchSuggestResultDto = SearchSuggestResultDto(),
  )

  @Serializable
  private data class SongUrlData(
    val id: Long = 0,
    val code: Int = 0,
    val url: String = "",
    val size: Long = 0,
    val type: String = "",
    val level: String = "",
    val md5: String = "",
    val freeTrialInfo: JsonElement? = null,
  )

  @Serializable
  private data class SongUrlResponse(
    val code: Int = 0,
    val data: List<SongUrlData> = emptyList(),
  )

  @Serializable
  private data class LyricBody(val lyric: String = "")

  @Serializable
  private data class LyricApiResponse(
    val lrc: LyricBody = LyricBody(),
    val tlyric: LyricBody = LyricBody(),
    val romalrc: LyricBody = LyricBody(),
    val yrc: LyricBody = LyricBody(),
    val ytlrc: LyricBody = LyricBody(),
    val yromlrc: LyricBody = LyricBody(),
  )

  @Serializable
  private data class QrKeyResponse(val code: Int = 0, val unikey: String = "")

  @Serializable
  private data class QrCheckResponse(
    val code: Int = 0,
    val message: String = "",
    val nickname: String = "",
    val avatarUrl: String = "",
  )

  @Serializable
  private data class AccountProfileDto(
    val userId: Long = 0,
    val nickname: String = "",
    val avatarUrl: String = "",
  )

  @Serializable
  private data class AccountResponse(val profile: AccountProfileDto? = null)

  @Serializable
  private data class LoginResponse(
    val code: Int = 0,
    val message: String = "",
    val msg: String = "",
    val cookie: String = "",
    val profile: AccountProfileDto? = null,
  )

  @Serializable
  private data class DailySongsData(val dailySongs: List<Track> = emptyList())

  @Serializable
  private data class DailySongsResponse(val data: DailySongsData? = null)

  @Serializable
  private data class RecommendResourceResponse(val recommend: List<PlaylistDto> = emptyList())

  @Serializable
  private data class FmResponse(
    val code: Int = 0,
    val data: List<TrackIdRef> = emptyList(),
  )

  @Serializable
  private data class UserPlaylistsResponse(val playlist: List<PlaylistDto> = emptyList(), val more: Boolean = false)

  @Serializable
  private data class LikedIdsResponse(val code: Int = 0, val ids: List<Long> = emptyList())

  @Serializable
  private data class RecentPlayItem(val data: Track? = null)

  @Serializable
  private data class RecentPlaysData(val list: List<RecentPlayItem> = emptyList())

  @Serializable
  private data class RecentPlaysResponse(
    val code: Int = 0,
    val data: RecentPlaysData? = null,
  )
}
