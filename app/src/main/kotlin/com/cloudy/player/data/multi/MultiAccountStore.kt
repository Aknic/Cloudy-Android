package com.cloudy.player.data.multi

import android.content.Context
import android.content.SharedPreferences
import com.cloudy.player.data.netease.AudioQuality
import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.data.netease.Playlist
import com.cloudy.player.data.netease.PlaylistCreator
import com.cloudy.player.data.netease.Track
import com.cloudy.player.data.netease.syntheticSourceId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
data class PlatformAccount(
  val platform: MusicPlatform,
  val accountId: String = "",
  val nickname: String = "",
  val avatarUrl: String = "",
  val cookie: String = "",
  val loginChannel: String = "",
  val updatedAt: Long = 0L,
) {
  val isLoggedIn: Boolean
    get() = cookie.isNotBlank() && (accountId.isNotBlank() || nickname.isNotBlank())
}

@Serializable
data class MultiSourceConfig(
  val enabledPlatforms: Set<MusicPlatform> = setOf(
    MusicPlatform.NETEASE,
    MusicPlatform.QQ,
    MusicPlatform.BILIBILI,
  ),
  val mergeSearchDuplicates: Boolean = true,
  val crossSourceFallback: Boolean = true,
  val qqQuality: AudioQuality = AudioQuality.EXHIGH,
  val bilibiliQuality: AudioQuality = AudioQuality.EXHIGH,
) {
  fun isEnabled(platform: MusicPlatform): Boolean =
    platform == MusicPlatform.LOCAL || platform in enabledPlatforms
}

@Serializable
data class PlaylistMetaOverride(
  val name: String = "",
  val description: String = "",
)

@Serializable
data class LocalAggregatedPlaylist(
  val id: String = UUID.randomUUID().toString(),
  val name: String,
  val description: String = "",
  val customCoverUrl: String = "",
  val tracks: List<Track> = emptyList(),
  val updatedAt: Long = System.currentTimeMillis(),
) {
  val numericId: Long
    get() = syntheticSourceId(MusicPlatform.LOCAL, "agg:$id")

  fun toPlaylist(): Playlist = Playlist(
    id = numericId,
    name = name,
    coverUrl = customCoverUrl.ifBlank { tracks.firstOrNull()?.album?.picUrl.orEmpty() },
    description = description.ifBlank { "跨平台聚合歌单 · 支持网易云 / QQ / B站曲目混排" },
    trackCount = tracks.size,
    creator = PlaylistCreator(nickname = "本地聚合"),
    tracks = tracks,
    platform = MusicPlatform.LOCAL,
    sourceId = id,
  )
}

/**
 * Persists QQ Music & Bilibili credentials/profiles, multi-source aggregation settings,
 * and cross-platform local aggregated playlists (inspired by Cloudy-Multi).
 */
class MultiAccountStore(context: Context) {
  private val prefs: SharedPreferences =
    context.getSharedPreferences("cloudy_multi_accounts", Context.MODE_PRIVATE)

  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    coerceInputValues = true
  }

  private val _qqAccount = MutableStateFlow(loadAccount(KEY_QQ_ACCOUNT, MusicPlatform.QQ))
  val qqAccount: StateFlow<PlatformAccount?> = _qqAccount.asStateFlow()

  private val _bilibiliAccount = MutableStateFlow(loadAccount(KEY_BILI_ACCOUNT, MusicPlatform.BILIBILI))
  val bilibiliAccount: StateFlow<PlatformAccount?> = _bilibiliAccount.asStateFlow()

  private val _config = MutableStateFlow(loadConfig())
  val config: StateFlow<MultiSourceConfig> = _config.asStateFlow()

  private val _localPlaylists = MutableStateFlow(loadLocalPlaylists())
  val localPlaylists: StateFlow<List<LocalAggregatedPlaylist>> = _localPlaylists.asStateFlow()

  private val _playlistOrderOverrides = MutableStateFlow(loadOrderOverrides())
  val playlistOrderOverrides: StateFlow<Map<String, List<String>>> = _playlistOrderOverrides.asStateFlow()

  private val _playlistMetaOverrides = MutableStateFlow(loadMetaOverrides())
  val playlistMetaOverrides: StateFlow<Map<String, PlaylistMetaOverride>> = _playlistMetaOverrides.asStateFlow()

  private fun loadAccount(key: String, platform: MusicPlatform): PlatformAccount? {
    val raw = prefs.getString(key, null) ?: return null
    return runCatching { json.decodeFromString<PlatformAccount>(raw) }
      .getOrNull()
      ?.takeIf { it.platform == platform && it.cookie.isNotBlank() }
  }

  private fun loadConfig(): MultiSourceConfig {
    val raw = prefs.getString(KEY_MULTI_CONFIG, null) ?: return MultiSourceConfig()
    return runCatching { json.decodeFromString<MultiSourceConfig>(raw) }
      .getOrDefault(MultiSourceConfig())
  }

  private fun loadLocalPlaylists(): List<LocalAggregatedPlaylist> {
    val raw = prefs.getString(KEY_LOCAL_PLAYLISTS, null) ?: return emptyList()
    return runCatching { json.decodeFromString<List<LocalAggregatedPlaylist>>(raw) }
      .getOrDefault(emptyList())
  }

  private fun loadOrderOverrides(): Map<String, List<String>> {
    val raw = prefs.getString(KEY_PLAYLIST_ORDERS, null) ?: return emptyMap()
    return runCatching { json.decodeFromString<Map<String, List<String>>>(raw) }
      .getOrDefault(emptyMap())
  }

  private fun loadMetaOverrides(): Map<String, PlaylistMetaOverride> {
    val raw = prefs.getString(KEY_PLAYLIST_META, null) ?: return emptyMap()
    return runCatching { json.decodeFromString<Map<String, PlaylistMetaOverride>>(raw) }
      .getOrDefault(emptyMap())
  }

  fun setQqAccount(account: PlatformAccount?) {
    val normalized = account?.copy(platform = MusicPlatform.QQ, updatedAt = System.currentTimeMillis())
      ?.takeIf { it.cookie.isNotBlank() }
    _qqAccount.value = normalized
    prefs.edit().apply {
      if (normalized == null) remove(KEY_QQ_ACCOUNT)
      else putString(KEY_QQ_ACCOUNT, json.encodeToString(PlatformAccount.serializer(), normalized))
    }.apply()
  }

  fun setBilibiliAccount(account: PlatformAccount?) {
    val normalized = account?.copy(platform = MusicPlatform.BILIBILI, updatedAt = System.currentTimeMillis())
      ?.takeIf { it.cookie.isNotBlank() }
    _bilibiliAccount.value = normalized
    prefs.edit().apply {
      if (normalized == null) remove(KEY_BILI_ACCOUNT)
      else putString(KEY_BILI_ACCOUNT, json.encodeToString(PlatformAccount.serializer(), normalized))
    }.apply()
  }

  fun clearPlatform(platform: MusicPlatform) {
    when (platform) {
      MusicPlatform.QQ -> setQqAccount(null)
      MusicPlatform.BILIBILI -> setBilibiliAccount(null)
      else -> Unit
    }
  }

  fun updateConfig(transform: (MultiSourceConfig) -> MultiSourceConfig) {
    _config.update { prev ->
      val next = transform(prev).let { cfg ->
        if (cfg.enabledPlatforms.isEmpty()) cfg.copy(enabledPlatforms = setOf(MusicPlatform.NETEASE)) else cfg
      }
      prefs.edit().putString(KEY_MULTI_CONFIG, json.encodeToString(MultiSourceConfig.serializer(), next)).apply()
      next
    }
  }

  fun togglePlatformEnabled(platform: MusicPlatform, enabled: Boolean) = updateConfig { cur ->
    val next = if (enabled) cur.enabledPlatforms + platform else (cur.enabledPlatforms - platform).ifEmpty { setOf(platform) }
    cur.copy(enabledPlatforms = next)
  }

  fun createLocalPlaylist(name: String, description: String = ""): LocalAggregatedPlaylist {
    val created = LocalAggregatedPlaylist(name = name.trim().ifBlank { "新建聚合歌单" }, description = description.trim())
    saveLocalPlaylists(listOf(created) + _localPlaylists.value)
    return created
  }

  fun renameLocalPlaylist(playlistId: String, newName: String) {
    val trimmed = newName.trim()
    if (trimmed.isEmpty()) return
    saveLocalPlaylists(_localPlaylists.value.map {
      if (it.id == playlistId) it.copy(name = trimmed, updatedAt = System.currentTimeMillis()) else it
    })
  }

  fun updateLocalPlaylistMeta(playlistId: String, newName: String, newDescription: String) {
    val trimmed = newName.trim()
    if (trimmed.isEmpty()) return
    saveLocalPlaylists(_localPlaylists.value.map {
      if (it.id == playlistId) {
        it.copy(name = trimmed, description = newDescription.trim(), updatedAt = System.currentTimeMillis())
      } else it
    })
  }

  fun reorderLocalPlaylistTracks(playlistId: String, orderedTracks: List<Track>) {
    saveLocalPlaylists(_localPlaylists.value.map {
      if (it.id == playlistId) it.copy(tracks = orderedTracks, updatedAt = System.currentTimeMillis()) else it
    })
  }

  fun pinTrackInLocalPlaylist(playlistId: String, track: Track) {
    saveLocalPlaylists(_localPlaylists.value.map { pl ->
      if (pl.id != playlistId) pl
      else {
        val idx = pl.tracks.indexOfFirst { it.trackKey == track.trackKey }
        if (idx <= 0) pl
        else pl.copy(tracks = pinItemToTop(pl.tracks, idx), updatedAt = System.currentTimeMillis())
      }
    })
  }

  fun setPlaylistOrderOverride(sourceKey: String, tracks: List<Track>) {
    if (sourceKey.isBlank()) return
    val keys = tracks.map { it.trackKey }
    val next = _playlistOrderOverrides.value.toMutableMap().apply { put(sourceKey, keys) }
    _playlistOrderOverrides.value = next
    prefs.edit().putString(KEY_PLAYLIST_ORDERS, json.encodeToString(next)).apply()
  }

  fun setPlaylistMetaOverride(sourceKey: String, name: String, description: String) {
    if (sourceKey.isBlank()) return
    val next = _playlistMetaOverrides.value.toMutableMap().apply {
      put(sourceKey, PlaylistMetaOverride(name = name.trim(), description = description.trim()))
    }
    _playlistMetaOverrides.value = next
    prefs.edit().putString(KEY_PLAYLIST_META, json.encodeToString(next)).apply()
  }

  fun applyStoredOverrides(playlist: Playlist): Playlist {
    if (playlist.platform == MusicPlatform.LOCAL) return playlist
    val meta = _playlistMetaOverrides.value[playlist.sourceKey]
    val order = _playlistOrderOverrides.value[playlist.sourceKey]
    var out = playlist
    if (meta != null) {
      out = out.copy(
        name = meta.name.ifBlank { out.name },
        description = meta.description.ifBlank { out.description },
      )
    }
    if (!order.isNullOrEmpty() && out.tracks.isNotEmpty()) {
      out = out.copy(tracks = applyTrackOrder(out.tracks, order))
    }
    return out
  }

  fun deleteLocalPlaylist(playlistId: String) {
    saveLocalPlaylists(_localPlaylists.value.filterNot { it.id == playlistId })
  }

  fun addTrackToLocalPlaylist(playlistId: String, track: Track): Boolean {
    var added = false
    val updated = _localPlaylists.value.map { pl ->
      if (pl.id != playlistId) return@map pl
      val exists = pl.tracks.any { it.platform == track.platform && it.effectiveSourceId == track.effectiveSourceId }
      if (exists) return@map pl
      added = true
      pl.copy(tracks = listOf(track) + pl.tracks, updatedAt = System.currentTimeMillis())
    }
    if (added) saveLocalPlaylists(updated)
    return added
  }

  fun removeTrackFromLocalPlaylist(playlistId: String, track: Track) {
    saveLocalPlaylists(_localPlaylists.value.map { pl ->
      if (pl.id != playlistId) pl
      else pl.copy(
        tracks = pl.tracks.filterNot { it.platform == track.platform && it.effectiveSourceId == track.effectiveSourceId },
        updatedAt = System.currentTimeMillis(),
      )
    })
  }

  fun findLocalPlaylist(id: String): LocalAggregatedPlaylist? =
    _localPlaylists.value.firstOrNull { it.id == id }

  private fun saveLocalPlaylists(list: List<LocalAggregatedPlaylist>) {
    _localPlaylists.value = list
    prefs.edit().putString(KEY_LOCAL_PLAYLISTS, json.encodeToString(list)).apply()
  }

  companion object {
    private const val KEY_QQ_ACCOUNT = "qq_account_json"
    private const val KEY_BILI_ACCOUNT = "bili_account_json"
    private const val KEY_MULTI_CONFIG = "multi_source_config_json"
    private const val KEY_LOCAL_PLAYLISTS = "local_agg_playlists_json"
    private const val KEY_PLAYLIST_ORDERS = "playlist_order_overrides_json"
    private const val KEY_PLAYLIST_META = "playlist_meta_overrides_json"

    fun <T> moveItem(list: List<T>, fromIndex: Int, toIndex: Int): List<T> {
      if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return list
      val copy = list.toMutableList()
      val item = copy.removeAt(fromIndex)
      copy.add(toIndex, item)
      return copy
    }

    fun <T> pinItemToTop(list: List<T>, index: Int): List<T> = moveItem(list, index, 0)

    fun applyTrackOrder(tracks: List<Track>, orderedKeys: List<String>?): List<Track> {
      if (orderedKeys.isNullOrEmpty() || tracks.size <= 1) return tracks
      val rank = HashMap<String, Int>(orderedKeys.size)
      orderedKeys.forEachIndexed { idx, key -> rank.putIfAbsent(key, idx) }
      return tracks.withIndex().sortedWith(
        compareBy<IndexedValue<Track>> { rank[it.value.trackKey] ?: Int.MAX_VALUE }
          .thenBy { it.index },
      ).map { it.value }
    }

    fun parseCookieField(cookie: String, key: String): String {
      if (cookie.isBlank()) return ""
      for (part in cookie.split(';', '\n', '\r')) {
        val trimmed = part.trim()
        val eq = trimmed.indexOf('=')
        if (eq <= 0) continue
        if (trimmed.substring(0, eq).trim() == key) {
          return trimmed.substring(eq + 1).trim().trim('"')
        }
      }
      return ""
    }

    fun normalizeCookieString(raw: String): String {
      var text = raw.trim()
      val colon = text.indexOf(':')
      if (colon > 0 && text.substring(0, colon).trim().equals("cookie", ignoreCase = true)) {
        text = text.substring(colon + 1).trim()
      }
      return text.trim('"', '\'').replace('\n', ';').replace('\r', ';')
    }
  }
}
