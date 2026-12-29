package com.cloudy.player.data.multi

import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.data.netease.Playlist
import com.cloudy.player.data.netease.PlaylistCreator
import com.cloudy.player.data.netease.SearchEntry
import com.cloudy.player.data.netease.SearchKind
import com.cloudy.player.data.netease.searchEntry
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight disk + memory snapshot cache for user library collections (created/saved playlists,
 * saved albums, followed artists, QQ collections, and Bilibili folders).
 * Enables instant frame-1 rendering on cold start while fresh pages stream in silently (SWR).
 */
class LibraryDiskCache(private val baseDir: File) {
  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
  }
  private val memory = ConcurrentHashMap<String, List<SearchEntry>>()

  fun read(key: String): List<SearchEntry>? {
    memory[key]?.let { return it }
    val file = fileFor(key)
    if (!file.isFile) return null
    val parsed = runCatching {
      val envelope = json.decodeFromString<SnapshotEnvelope>(file.readText())
      envelope.items.mapNotNull { it.toEntry() }
    }.getOrNull() ?: return null
    memory[key] = parsed
    return parsed
  }

  fun write(key: String, entries: List<SearchEntry>) {
    val compact = entries.map { entry ->
      if (entry.playlist != null && entry.playlist.tracks.isNotEmpty()) {
        entry.copy(playlist = entry.playlist.copy(tracks = emptyList()))
      } else {
        entry
      }
    }
    memory[key] = compact
    runCatching {
      if (!baseDir.exists()) baseDir.mkdirs()
      val target = fileFor(key)
      val tmp = File(baseDir, "${target.name}.tmp")
      val payload = json.encodeToString(
        SnapshotEnvelope.serializer(),
        SnapshotEnvelope(
          savedAtMs = System.currentTimeMillis(),
          items = compact.map { it.toDto() },
        ),
      )
      tmp.writeText(payload)
      if (!tmp.renameTo(target)) {
        target.writeText(payload)
        tmp.delete()
      }
    }
  }

  fun readPlaylists(key: String): List<Playlist>? =
    read(key)?.mapNotNull { it.playlist }

  fun writePlaylists(key: String, playlists: List<Playlist>) {
    write(key, playlists.map { it.copy(tracks = emptyList()).searchEntry() })
  }

  fun remove(key: String) {
    memory.remove(key)
    runCatching { fileFor(key).delete() }
  }

  fun clearPrefix(prefix: String) {
    val safePrefix = sanitizeKey(prefix)
    memory.keys.filter { sanitizeKey(it).startsWith(safePrefix) }.forEach { memory.remove(it) }
    runCatching {
      baseDir.listFiles()?.forEach { file ->
        if (file.name.startsWith(safePrefix)) file.delete()
      }
    }
  }

  private fun fileFor(key: String): File = File(baseDir, "${sanitizeKey(key)}.json")

  companion object {
    fun neteaseKey(uid: Long, kind: SearchKind): String = "ncm_${uid}_${kind.name}"
    fun qqKey(accountId: String, kind: SearchKind, saved: Boolean): String =
      "qq_${accountId}_${kind.name}_${if (saved) "saved" else "mine"}"
    fun bilibiliKey(accountId: String, collected: Boolean): String =
      "bili_${accountId}_${if (collected) "collected" else "created"}"

    private fun sanitizeKey(raw: String): String =
      raw.replace(Regex("[^a-zA-Z0-9._-]"), "_")
  }

  @Serializable
  private data class SnapshotEnvelope(
    val savedAtMs: Long = 0L,
    val items: List<SnapshotEntryDto> = emptyList(),
  )

  @Serializable
  private data class SnapshotEntryDto(
    val kind: String,
    val id: Long,
    val title: String,
    val subtitle: String = "",
    val image: String = "",
    val platform: String = MusicPlatform.NETEASE.id,
    val sourceId: String = "",
    val inLibrary: Boolean = false,
    val hasPlaylist: Boolean = false,
    val playlistName: String = "",
    val playlistCoverUrl: String = "",
    val playlistDescription: String = "",
    val playlistTrackCount: Int = 0,
    val playlistSubscribed: Boolean = false,
    val playlistCreatorId: Long = 0L,
    val playlistCreatorName: String = "",
    val playlistQqDirId: Long = 0L,
  ) {
    fun toEntry(): SearchEntry? {
      val k = SearchKind.entries.firstOrNull { it.name == kind } ?: return null
      val p = MusicPlatform.fromId(platform)
      val pl = if (hasPlaylist) {
        Playlist(
          id = id,
          name = playlistName.ifBlank { title },
          coverUrl = playlistCoverUrl.ifBlank { image },
          description = playlistDescription,
          trackCount = playlistTrackCount,
          creator = PlaylistCreator(userId = playlistCreatorId, nickname = playlistCreatorName),
          subscribed = playlistSubscribed,
          platform = p,
          sourceId = sourceId,
          qqDirId = playlistQqDirId,
        )
      } else null
      return SearchEntry(
        kind = k,
        id = id,
        title = title,
        subtitle = subtitle,
        image = image,
        playlist = pl,
        platform = p,
        sourceId = sourceId,
        inLibrary = inLibrary,
      )
    }
  }

  private fun SearchEntry.toDto(): SnapshotEntryDto {
    val pl = playlist
    return SnapshotEntryDto(
      kind = kind.name,
      id = id,
      title = title,
      subtitle = subtitle,
      image = image,
      platform = platform.id,
      sourceId = sourceId,
      inLibrary = inLibrary,
      hasPlaylist = pl != null,
      playlistName = pl?.name.orEmpty(),
      playlistCoverUrl = pl?.coverUrl.orEmpty(),
      playlistDescription = pl?.description.orEmpty(),
      playlistTrackCount = pl?.trackCount ?: 0,
      playlistSubscribed = pl?.subscribed == true,
      playlistCreatorId = pl?.creator?.userId ?: 0L,
      playlistCreatorName = pl?.creator?.nickname.orEmpty(),
      playlistQqDirId = pl?.qqDirId ?: 0L,
    )
  }
}
