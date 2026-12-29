package com.cloudy.player.data.netease

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class MusicPlatform(
  val id: String,
  val displayName: String,
  val shortName: String,
  val brandColor: Long,
) {
  NETEASE("netease", "网易云音乐", "网易云", 0xFFE63946L),
  QQ("qq", "QQ 音乐", "QQ", 0xFF1DB954L),
  BILIBILI("bilibili", "哔哩哔哩音乐", "B站", 0xFFFB7299L),
  LOCAL("local", "本地 / 聚合", "聚合", 0xFF6B7280L),
  ;

  companion object {
    fun fromId(id: String?): MusicPlatform =
      entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: NETEASE
  }
}

/**
 * Deterministic negative synthetic Long ID for non-NetEase tracks/playlists/entries so
 * LazyColumn keys, selection sets, and playback state never collide with positive NetEase IDs.
 */
fun syntheticSourceId(platform: MusicPlatform, rawKey: String): Long {
  var h = -3750763034362895579L // FNV-1a 64-bit offset basis
  for (ch in rawKey) {
    h = h xor ch.code.toLong()
    h *= 1099511628211L
  }
  val bucket = when (platform) {
    MusicPlatform.QQ -> 1L
    MusicPlatform.BILIBILI -> 2L
    MusicPlatform.LOCAL -> 3L
    MusicPlatform.NETEASE -> 4L
  }
  val masked = (h and 0x00FF_FFFF_FFFF_FFFFL).coerceAtLeast(1L)
  return -((bucket shl 56) or masked)
}

@Serializable
enum class AudioQuality(val level: String, val label: String) {
  STANDARD("standard", "标准 (128k)"),
  EXHIGH("exhigh", "极高 (320k)"),
  LOSSLESS("lossless", "无损 (FLAC)"),
  HIRES("hires", "Hi-Res"),
  ;

  val isLossless: Boolean
    get() = this == LOSSLESS || this == HIRES

  companion object {
    fun fromLevel(level: String?): AudioQuality =
      entries.firstOrNull { it.level == level } ?: EXHIGH
  }
}

@Serializable
enum class ThemePreference(val label: String) {
  SYSTEM("跟随系统"),
  DARK("深色"),
  LIGHT("浅色"),
  ;

  companion object {
    fun fromName(name: String?): ThemePreference =
      entries.firstOrNull { it.name == name } ?: SYSTEM
  }
}

@Serializable
data class Artist(
  val id: Long = 0,
  val name: String = "",
)

@Serializable
data class Album(
  val id: Long = 0,
  val name: String = "",
  val picUrl: String = "",
  val mark: Long = 0,
) {
  val isExplicit: Boolean
    get() = (mark and (1L shl 20)) != 0L
}

@Serializable
data class Privilege(
  val id: Long = 0,
  val st: Int = 0,
  val pl: Int = 0,
  val cs: Boolean = false,
)

@Serializable
data class Track(
  val id: Long = 0,
  val name: String = "",
  @SerialName("ar") val artists: List<Artist> = emptyList(),
  @SerialName("al") val album: Album = Album(),
  @SerialName("dt") val durationMs: Long = 0,
  val fee: Int = 0,
  val mark: Long = 0,
  @SerialName("alia") val alias: List<String> = emptyList(),
  val reason: String = "",
  val privilege: Privilege? = null,
  val localUri: String = "",
  val platform: MusicPlatform = MusicPlatform.NETEASE,
  val sourceId: String = "",
  val sourceAlbumId: String = "",
  val sourceArtistIds: List<String> = emptyList(),
  val qqSongId: Long = 0,
) {
  val isLocal: Boolean
    get() = localUri.isNotEmpty()

  val effectivePlatform: MusicPlatform
    get() = if (isLocal) MusicPlatform.LOCAL else platform

  val effectiveSourceId: String
    get() = sourceId.ifBlank { id.toString() }

  val trackKey: String
    get() = "${effectivePlatform.id}:$effectiveSourceId"

  fun shareUrl(): String = when {
    isLocal -> ""
    platform == MusicPlatform.QQ -> "https://y.qq.com/n/ryqq/songDetail/${effectiveSourceId.substringBefore('|')}"
    platform == MusicPlatform.BILIBILI -> {
      val sid = effectiveSourceId
      if (sid.startsWith("au:")) "https://www.bilibili.com/audio/au${sid.removePrefix("au:")}"
      else "https://www.bilibili.com/video/${sid.substringBefore(':')}"
    }
    id > 0 -> "https://music.163.com/song?id=$id"
    else -> ""
  }

  val isExplicit: Boolean
    get() = (mark and (1L shl 20)) != 0L

  val isVipPreview: Boolean
    get() = !isLocal && platform == MusicPlatform.NETEASE && (fee == 1 || fee == 4) && (privilege == null || (!privilege.cs && privilege.pl <= 0))

  val isPlayable: Boolean
    get() {
      if (isLocal || platform != MusicPlatform.NETEASE) return true
      val p = privilege
      if (p != null) {
        if (p.cs) return true
        return p.st >= 0 && p.pl > 0
      }
      return fee != 1 && fee != 4
    }

  fun artistNames(): String =
    artists.joinToString(", ") { it.name }.ifBlank { "未知歌手" }

  fun coverUrl(sizePx: Int = 600): String = sizedCoverUrl(album.picUrl, sizePx)
}

// Keep recommendation metadata and ordering while reusing the cover returned
// by the existing song-detail request (also used by style recommendations).
internal fun List<Track>.withDetails(details: List<Track>): List<Track> {
  val byId = details.associateBy { it.id }
  return map { track ->
    val detail = byId[track.id] ?: return@map track
    val art = detail.album.picUrl.takeIf {
      it.isNotBlank() && (track.album.id == 0L || track.album.id == detail.album.id)
    }
    track.copy(
      album = if (art != null) track.album.copy(picUrl = art) else track.album,
      privilege = detail.privilege ?: track.privilege,
    )
  }
}

fun sizedCoverUrl(raw: String, sizePx: Int): String {
  val trimmed = raw.trim()
  if (trimmed.isBlank()) return ""
  val https = when {
    trimmed.startsWith("//") -> "https:$trimmed"
    trimmed.startsWith("http://") -> "https://${trimmed.removePrefix("http://")}"
    trimmed.startsWith("https://") -> trimmed
    else -> return trimmed
  }
  val lower = https.lowercase()
  if (lower.contains("y.gtimg.cn")) {
    return if (sizePx >= 480) https.replace("T002R300x300M000", "T002R500x500M000") else https
  }
  if (lower.contains("hdslb.com") || lower.contains("biliimg.com") || lower.contains("bilibili.com")) {
    if (sizePx <= 0 || '@' in https || '?' in https || '#' in https) return https
    val cdn = if (https.startsWith("https://i2.hdslb.com/bfs/")) https.replaceFirst("i2.hdslb.com", "i0.hdslb.com") else https
    val px = when {
      sizePx <= 192 -> 192
      sizePx <= 384 -> 384
      sizePx <= 640 -> sizePx
      else -> return https
    }
    return if (px <= 384) "$cdn@${px}w_${px}h_1c_1s.webp" else "$cdn@${px}w_${px}h_1c.webp"
  }
  if (lower.contains("qlogo.cn")) return https
  return if (sizePx > 0 && lower.contains("126.net") && !https.contains("param=")) "$https?param=${sizePx}y${sizePx}" else https
}

@Serializable
data class ChartLine(
  val first: String = "",
  val second: String = "",
)

@Serializable
data class PlaylistCreator(
  val userId: Long = 0,
  val nickname: String = "",
  val avatarUrl: String = "",
)

data class Playlist(
  val id: Long,
  val name: String,
  val coverUrl: String,
  val description: String = "",
  val playCount: Double = 0.0,
  val trackCount: Int = 0,
  val updateFrequency: String = "",
  val specialType: Int = 0,
  val subscribed: Boolean = false,
  val creator: PlaylistCreator = PlaylistCreator(),
  val tracks: List<Track> = emptyList(),
  val preview: List<ChartLine> = emptyList(),
  val commentCount: Int = 0,
  val deckPage: DeckPageId? = null,
  val platform: MusicPlatform = MusicPlatform.NETEASE,
  val sourceId: String = "",
  val qqDirId: Long = 0L,
) {
  // In /user/playlist, "subscribed" refers to the viewer, who may be signed out.
  fun forLibrary(owner: Long): Playlist =
    if (platform == MusicPlatform.NETEASE && creator.userId > 0) copy(subscribed = creator.userId != owner) else this

  val sourceKey: String get() = when {
    platform != MusicPlatform.NETEASE -> "${platform.id}:playlist:${sourceId.ifBlank { id.toString() }}"
    id > 0 -> "playlist:$id"
    deckPage == DeckPageId.STYLE -> "deck:STYLE:" + tracks.joinToString(",") { it.id.toString() }
    else -> "deck:$deckPage"
  }
  fun commentsFor(song: Track?): String? = when {
    platform != MusicPlatform.NETEASE -> null
    id > 0 -> "A_PL_0_$id"
    song != null && !song.isLocal && song.platform == MusicPlatform.NETEASE && song.id > 0 -> "R_SO_4_${song.id}"
    else -> null
  }

  fun cover(sizePx: Int = 400): String = sizedCoverUrl(coverUrl, sizePx)
}

data class UserProfile(
  val userId: Long,
  val nickname: String,
  val avatarUrl: String,
)

enum class QrLoginState {
  EXPIRED,
  WAITING,
  SCANNED,
  CONFIRMED,
  ERROR,
}

data class QrCheckResult(
  val state: QrLoginState,
  val code: Int,
  val message: String = "",
  val nickname: String = "",
  val avatarUrl: String = "",
)

data class SongStream(
  val url: String,
  val size: Long,
  val type: String,
  val level: String,
  val md5: String = "",
  val headers: Map<String, String> = emptyMap(),
  val resolvedPlatform: MusicPlatform = MusicPlatform.NETEASE,
  val alternateUrls: List<String> = emptyList(),
) {
  // Only reuse bytes across signed URLs when the server identifies the same file.
  fun cacheKey(uid: Long?, trackId: Long): String? =
    if (md5.length == 32 && md5.all { it.digitToIntOrNull(16) != null })
      "audio:${resolvedPlatform.id}:${uid ?: 0}:$trackId:$level:$type:$size:$md5"
    else null
}

data class LyricTexts(
  val lrc: String = "",
  val translation: String = "",
  val yrc: String = "",
  val roman: String = "",
)

enum class SearchKind(val label: String, val code: Int, val unit: String) {
  SONG("单曲", 1, "首单曲"), ARTIST("歌手", 100, "位歌手"), ALBUM("专辑", 10, "张专辑"),
  PLAYLIST("歌单", 1000, "个歌单"), USER("用户", 1002, "位用户"), PODCAST("播客", 1009, "个播客"),
}

data class SearchEntry(
  val kind: SearchKind, val id: Long, val title: String, val subtitle: String = "",
  val image: String = "", val playlist: Playlist? = null,
  val platform: MusicPlatform = MusicPlatform.NETEASE,
  val sourceId: String = "",
  val inLibrary: Boolean = false,
)

fun Playlist.searchEntry() = SearchEntry(
  kind = SearchKind.PLAYLIST,
  id = id,
  title = name,
  subtitle = listOfNotNull(
    platform.takeIf { it != MusicPlatform.NETEASE }?.shortName,
    trackCount.takeIf { it > 0 }?.let { "$it 首" },
    creator.nickname.takeIf { it.isNotBlank() },
  ).joinToString(" · "),
  image = coverUrl,
  playlist = this,
  platform = platform,
  sourceId = sourceId,
)

data class SearchPage(
  val songs: List<Track> = emptyList(), val entries: List<SearchEntry> = emptyList(),
  val total: Int = songs.size + entries.size,
) {
  val size get() = songs.size + entries.size
  fun append(page: SearchPage) = SearchPage(songs + page.songs, entries + page.entries, maxOf(total, page.total))
}

@Serializable
data class CommentLocation(val location: String = "")

@Serializable
data class MusicComment(
  val commentId: Long,
  val user: PlaylistCreator = PlaylistCreator(),
  val content: String = "",
  val likedCount: Int = 0,
  val time: Long = 0,
  val liked: Boolean = false,
  val ipLocation: CommentLocation? = null,
)

@Serializable
data class ThreadComments(
  val total: Int = 0,
  val hotComments: List<MusicComment> = emptyList(),
  val comments: List<MusicComment> = emptyList(),
  val more: Boolean = false,
)

data class CatalogProfile(
  val entry: SearchEntry, val bio: String, val songs: List<Track>, val creators: List<Artist>,
  val saved: Boolean, val published: Long, val accountId: Long,
  val qqAlbumId: Long = 0,
)
