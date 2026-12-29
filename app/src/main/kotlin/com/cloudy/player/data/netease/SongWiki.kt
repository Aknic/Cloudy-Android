package com.cloudy.player.data.netease

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

data class WikiFact(
  val label: String,
  val values: List<String>,
)

data class WikiLine(
  val title: String,
  val detail: String = "",
)

data class WikiReview(
  val by: String,
  val text: String,
)

data class WikiPerson(
  val id: Long = 0,
  val name: String,
)

data class WikiCredit(
  val role: String,
  val people: List<WikiPerson>,
)

data class WikiArtist(
  val id: Long = 0,
  val name: String,
  val avatarUrl: String = "",
  val roles: List<String> = emptyList(),
  val brief: String = "",
)

data class WikiSong(
  val id: Long = 0,
  val name: String,
  val artist: String = "",
  val coverUrl: String = "",
) {
  fun cover(sizePx: Int = 300): String = sizedCoverUrl(coverUrl, sizePx)
}

data class WikiPlaylist(
  val id: Long = 0,
  val name: String,
  val coverUrl: String = "",
) {
  fun cover(sizePx: Int = 300): String = sizedCoverUrl(coverUrl, sizePx)
}

data class SongWiki(
  val album: WikiSong? = null,
  val intro: String = "",
  val credits: List<WikiCredit> = emptyList(),
  val facts: List<WikiFact> = emptyList(),
  val awards: List<WikiLine> = emptyList(),
  val albumAwards: List<WikiLine> = emptyList(),
  val shows: List<String> = emptyList(),
  val review: WikiReview? = null,
  val memory: List<WikiLine> = emptyList(),
  val artists: List<WikiArtist> = emptyList(),
  val similar: List<WikiSong> = emptyList(),
  val versions: List<WikiSong> = emptyList(),
  val playlists: List<WikiPlaylist> = emptyList(),
) {
  val isEmpty: Boolean
    get() = album == null &&
      intro.isBlank() &&
      credits.isEmpty() &&
      facts.isEmpty() &&
      awards.isEmpty() &&
      albumAwards.isEmpty() &&
      shows.isEmpty() &&
      review == null &&
      memory.isEmpty() &&
      artists.isEmpty() &&
      similar.isEmpty() &&
      versions.isEmpty() &&
      playlists.isEmpty()
}

/**
 * Port of `internal/netease/songwiki.go` and `songwiki_info.go` from nya-owo/cloudy.
 * Merges NetEase's `/api/song/play/about/block/page` (音乐百科) and
 * `/api/link/page/parent/relation/construct/info` (歌曲百科) into one [SongWiki].
 */
object SongWikiParser {
  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
  }

  fun parse(blockJson: String?, infoJson: String?): SongWiki {
    val builder = WikiBuilder()
    if (!blockJson.isNullOrBlank()) {
      runCatching { json.decodeFromString<WikiBlockPageDto>(blockJson) }.getOrNull()?.let { page ->
        builder.applyBlockPage(page)
      }
    }
    if (!infoJson.isNullOrBlank()) {
      runCatching { json.decodeFromString<WikiInfoPageDto>(infoJson) }.getOrNull()?.let { info ->
        builder.applyInfoPage(info)
      }
    }
    return builder.build()
  }

  private class WikiBuilder {
    var album: WikiSong? = null
    var intro: String = ""
    val credits = mutableListOf<WikiCredit>()
    var facts = mutableListOf<WikiFact>()
    var awards = mutableListOf<WikiLine>()
    val albumAwards = mutableListOf<WikiLine>()
    val shows = mutableListOf<String>()
    var review: WikiReview? = null
    val memory = mutableListOf<WikiLine>()
    val artists = mutableListOf<WikiArtist>()
    val similar = mutableListOf<WikiSong>()
    val versions = mutableListOf<WikiSong>()
    val playlists = mutableListOf<WikiPlaylist>()

    fun applyBlockPage(page: WikiBlockPageDto) {
      for (block in page.data?.blocks.orEmpty()) {
        when (block.code) {
          "SONG_PLAY_ABOUT_SONG_BASIC" -> {
            for (c in block.creatives) addBasic(c)
          }
          "SONG_PLAY_ABOUT_MUSIC_MEMORY" -> {
            for (c in block.creatives) {
              val cTitle = c.uiElement.title()
              if (cTitle.isNotEmpty() && c.resources.isEmpty()) {
                val sub = c.uiElement.subtitles()
                if (sub.isNotEmpty()) memory += WikiLine(cTitle, sub)
              }
              for (r in c.resources) {
                val title = r.uiElement.title()
                val detail = r.memoryDetail()
                  .ifBlank { r.uiElement.subtitles() }
                  .ifBlank { r.uiElement.description() }
                if (title.isNotEmpty() && detail.isNotEmpty()) {
                  memory += WikiLine(title, detail)
                }
              }
            }
          }
          "SONG_PLAY_ABOUT_SIMILAR_SONG" -> {
            for (c in block.creatives) {
              for (r in c.resources) {
                val id = r.resourceId.toLongOrNull() ?: 0L
                if (r.resourceType != "SONG" || id <= 0L) continue
                val name = r.uiElement.title()
                if (name.isEmpty()) continue
                similar += WikiSong(
                  id = id,
                  name = name,
                  artist = r.uiElement.subtitles(),
                  coverUrl = r.uiElement.images.firstOrNull()?.imageUrl.orEmpty(),
                )
              }
            }
          }
          "SONG_PLAY_ABOUT_RELATED_PLAYLIST" -> {
            for (c in block.creatives) {
              for (r in c.resources) {
                val id = r.resourceId.toLongOrNull() ?: 0L
                if (r.resourceType != "PLAYLIST" || id <= 0L) continue
                val name = r.uiElement.title()
                if (name.isEmpty()) continue
                playlists += WikiPlaylist(
                  id = id,
                  name = name,
                  coverUrl = r.uiElement.images.firstOrNull()?.imageUrl.orEmpty(),
                )
              }
            }
          }
        }
      }
    }

    private fun addBasic(c: WikiCreativeDto) {
      val label = c.uiElement.title()
      when (c.creativeType) {
        "songAward" -> {
          for (r in c.resources) {
            val t = r.uiElement.title()
            if (t.isNotEmpty()) awards += WikiLine(t, r.uiElement.subtitles())
          }
          return
        }
        "entertainment" -> {
          for (r in c.resources) {
            val t = r.uiElement.title()
            if (t.isNotEmpty()) shows += t
          }
          return
        }
        "sheet" -> return
        "songComment" -> {
          for (r in c.resources) {
            val text = r.uiElement.description()
            if (text.isNotEmpty()) {
              val by = r.uiElement.title().removePrefix("乐评来自").trim()
              review = WikiReview(by = by, text = text)
              return
            }
          }
          return
        }
      }
      if (label.isEmpty()) return
      val values = buildList {
        for (l in c.uiElement.textLinks) {
          val t = l.text.trim()
          if (t.isNotEmpty()) add(t)
        }
        for (r in c.resources) {
          val t = r.uiElement.title()
          if (t.isNotEmpty()) add(t)
        }
      }
      if (values.isNotEmpty()) {
        facts += WikiFact(label = label, values = values)
      }
    }

    fun applyInfoPage(info: WikiInfoPageDto) {
      for (block in info.data?.blocks.orEmpty()) {
        val raw = block.rnData ?: continue
        when (block.bizCode) {
          "songDetailNewSongWiki" -> {
            runCatching { json.decodeFromJsonElement(WikiDetailDto.serializer(), raw) }
              .getOrNull()?.let { applyDetail(it) }
          }
          "songWikiArtistInfo" -> {
            val d = runCatching { json.decodeFromJsonElement(WikiArtistsDto.serializer(), raw) }.getOrNull() ?: continue
            for (ar in d.artists) {
              val name = ar.artistName.trim()
              if (name.isEmpty()) continue
              artists += WikiArtist(
                id = ar.artistId,
                name = name,
                avatarUrl = ar.artistCoverUrl,
                roles = ar.artistIdentifyDto?.roleNames.orEmpty().filter { it.isNotBlank() },
                brief = ar.briefDesc.trim(),
              )
            }
          }
          "songWikiMoreVersions" -> {
            val d = runCatching { json.decodeFromJsonElement(WikiVersionsDto.serializer(), raw) }.getOrNull() ?: continue
            for (s in d.moreVersionSongs) {
              if (s.id > 0L && s.name.isNotBlank()) {
                versions += WikiSong(
                  id = s.id,
                  name = s.name.trim(),
                  artist = s.artistNames.filter { it.isNotBlank() }.joinToString(" / "),
                )
              }
            }
          }
          "songWikiSimPlaylist" -> {
            if (playlists.isNotEmpty()) continue
            val d = runCatching { json.decodeFromJsonElement(WikiSimPlaylistsDto.serializer(), raw) }.getOrNull() ?: continue
            for (p in d.simPlaylist) {
              if (p.playlistId > 0L && p.name.isNotBlank()) {
                playlists += WikiPlaylist(id = p.playlistId, name = p.name.trim(), coverUrl = p.coverImgUrl)
              }
            }
          }
          "songWikiSimSongs" -> {
            if (similar.isNotEmpty()) continue
            val d = runCatching { json.decodeFromJsonElement(WikiSimSongsDto.serializer(), raw) }.getOrNull() ?: continue
            for (s in d.simSongs) {
              if (s.id <= 0L || s.name.isBlank()) continue
              val names = s.artists.mapNotNull { it.name.trim().takeIf(String::isNotEmpty) }
              val artistText = if (names.size > 3) (names.take(3) + "等").joinToString(" / ") else names.joinToString(" / ")
              similar += WikiSong(id = s.id, name = s.name.trim(), artist = artistText)
            }
          }
        }
      }
    }

    private fun applyDetail(d: WikiDetailDto) {
      if (d.albumId > 0L && d.albumName.isNotBlank()) {
        album = WikiSong(id = d.albumId, name = d.albumName.trim(), coverUrl = d.coverImage)
      }
      val richFacts = mutableListOf<WikiFact>()
      val richAwards = mutableListOf<WikiLine>()
      for (blk in d.blocks) {
        val info = blk.blockInfo ?: continue
        when (blk.blockCode) {
          "wikiSubBlockSongInfoVo" -> {
            val desc = info.desc.trim()
            if (desc.isNotEmpty()) intro = desc
            for (e in info.elements) {
              val role = e.title.trim()
              val people = e.metas.mapNotNull { m ->
                m.text.trim().takeIf(String::isNotEmpty)?.let { WikiPerson(id = m.id, name = it) }
              }
              if (role.isNotEmpty() && people.isNotEmpty()) addCredit(WikiCredit(role, people))
            }
          }
          "wikiSubBlockBaseInfoVo" -> {
            for (e in info.elements) {
              val label = e.title.trim()
              val values = e.metas.mapNotNull { it.text.trim().takeIf(String::isNotEmpty) }.toMutableList()
              if (values.isEmpty()) {
                e.content.trim().takeIf(String::isNotEmpty)?.let { values += it }
              }
              if (label.isNotEmpty() && values.isNotEmpty()) {
                richFacts += WikiFact(label = label, values = values)
              }
            }
          }
          "wikiSubBlockAwardRecordVo" -> {
            for (e in info.elements) {
              val title = e.title.trim()
              if (title.isNotEmpty()) richAwards += WikiLine(title, e.subTitle.trim())
            }
          }
          "wikiSubBlockAlbumAwardRecordVo" -> {
            for (e in info.elements) {
              val title = e.title.trim()
              if (title.isNotEmpty()) albumAwards += WikiLine(title, e.subTitle.trim())
            }
          }
          "wikiSubBlockEntertainmentVo" -> {
            val parsed = eShows(info.elements)
            if (parsed.isNotEmpty()) {
              shows.clear()
              shows.addAll(parsed)
            }
          }
        }
      }
      if (richFacts.isNotEmpty()) facts = richFacts
      if (richAwards.isNotEmpty()) awards = richAwards
    }

    private fun eShows(elements: List<WikiSubElementDto>): List<String> =
      elements.mapNotNull { it.title.trim().takeIf(String::isNotEmpty) }

    private fun addCredit(incoming: WikiCredit) {
      val idx = credits.indexOfFirst { it.role == incoming.role }
      if (idx < 0) {
        credits += incoming
        return
      }
      val existing = credits[idx]
      val merged = existing.people.toMutableList()
      for (p in incoming.people) {
        if (merged.none { it == p }) merged += p
      }
      credits[idx] = existing.copy(people = merged)
    }

    fun build() = SongWiki(
      album = album,
      intro = intro,
      credits = credits.toList(),
      facts = facts.toList(),
      awards = awards.toList(),
      albumAwards = albumAwards.toList(),
      shows = shows.toList(),
      review = review,
      memory = memory.toList(),
      artists = artists.toList(),
      similar = similar.toList(),
      versions = versions.toList(),
      playlists = playlists.toList(),
    )
  }

  // --- Wire DTOs for /api/song/play/about/block/page ---

  @Serializable
  private data class WikiTitleDto(val title: String = "")

  @Serializable
  private data class WikiTextLinkDto(val text: String = "")

  @Serializable
  private data class WikiDescDto(val description: String = "")

  @Serializable
  private data class WikiImageDto(val title: String = "", val imageUrl: String = "")

  @Serializable
  private data class WikiElementDto(
    val mainTitle: WikiTitleDto? = null,
    val subTitles: List<WikiTitleDto> = emptyList(),
    val textLinks: List<WikiTextLinkDto> = emptyList(),
    val descriptions: List<WikiDescDto> = emptyList(),
    val images: List<WikiImageDto> = emptyList(),
  ) {
    fun title(): String = mainTitle?.title?.trim().orEmpty()
    fun subtitles(): String = subTitles.mapNotNull { it.title.trim().takeIf(String::isNotEmpty) }.joinToString(" ")
    fun description(): String = descriptions.mapNotNull { it.description.trim().takeIf(String::isNotEmpty) }.joinToString("\n")
  }

  @Serializable
  private data class WikiFirstListenDto(
    val date: String = "",
    val season: String = "",
    val period: String = "",
  )

  @Serializable
  private data class WikiTotalPlayDto(
    val playCount: Int = 0,
    val text: String = "",
  )

  @Serializable
  private data class WikiResourceExtDto(
    val musicFirstListenDto: WikiFirstListenDto? = null,
    val musicTotalPlayDto: WikiTotalPlayDto? = null,
  )

  @Serializable
  private data class WikiResourceDto(
    val resourceType: String = "",
    val resourceId: String = "",
    val uiElement: WikiElementDto = WikiElementDto(),
    val resourceExt: WikiResourceExtDto = WikiResourceExtDto(),
  ) {
    fun memoryDetail(): String {
      val first = resourceExt.musicFirstListenDto
      if (first != null && first.date.trim().isNotEmpty()) {
        val base = first.date.trim()
        val extra = "${first.season}${first.period}".trim()
        return if (extra.isNotEmpty()) "$base · $extra" else base
      }
      val total = resourceExt.musicTotalPlayDto
      if (total != null && total.playCount > 0) {
        val base = "${total.playCount} 次"
        val extra = total.text.trim()
        return if (extra.isNotEmpty()) "$base · $extra" else base
      }
      return ""
    }
  }

  @Serializable
  private data class WikiCreativeDto(
    val creativeType: String = "",
    val uiElement: WikiElementDto = WikiElementDto(),
    val resources: List<WikiResourceDto> = emptyList(),
  )

  @Serializable
  private data class WikiBlockDto(
    val code: String = "",
    val creatives: List<WikiCreativeDto> = emptyList(),
  )

  @Serializable
  private data class WikiBlockPageDataDto(
    val blocks: List<WikiBlockDto> = emptyList(),
  )

  @Serializable
  private data class WikiBlockPageDto(
    val code: Int = 0,
    val data: WikiBlockPageDataDto? = null,
  )

  // --- Wire DTOs for /api/link/page/parent/relation/construct/info ---

  @Serializable
  private data class WikiInfoBlockDto(
    val bizCode: String = "",
    val rnData: JsonElement? = null,
  )

  @Serializable
  private data class WikiInfoDataDto(
    val blocks: List<WikiInfoBlockDto> = emptyList(),
  )

  @Serializable
  private data class WikiInfoPageDto(
    val code: Int = 0,
    val data: WikiInfoDataDto? = null,
  )

  @Serializable
  private data class WikiSubMetaDto(
    val id: Long = 0,
    val text: String = "",
  )

  @Serializable
  private data class WikiSubElementDto(
    val title: String = "",
    val subTitle: String = "",
    val content: String = "",
    @SerialName("wikiSubMetaVos") val metas: List<WikiSubMetaDto> = emptyList(),
  )

  @Serializable
  private data class WikiDetailBlockInfoDto(
    val desc: String = "",
    @SerialName("wikiSubElementVos") val elements: List<WikiSubElementDto> = emptyList(),
  )

  @Serializable
  private data class WikiDetailBlockDto(
    val blockCode: String = "",
    val blockInfo: WikiDetailBlockInfoDto? = null,
  )

  @Serializable
  private data class WikiDetailDto(
    val albumId: Long = 0,
    val albumName: String = "",
    val coverImage: String = "",
    val blocks: List<WikiDetailBlockDto> = emptyList(),
  )

  @Serializable
  private data class WikiArtistIdentifyDto(
    val roleNames: List<String> = emptyList(),
  )

  @Serializable
  private data class WikiArtistDto(
    val artistId: Long = 0,
    val artistName: String = "",
    val artistCoverUrl: String = "",
    val briefDesc: String = "",
    val artistIdentifyDto: WikiArtistIdentifyDto? = null,
  )

  @Serializable
  private data class WikiArtistsDto(
    val artists: List<WikiArtistDto> = emptyList(),
  )

  @Serializable
  private data class WikiVersionSongDto(
    val id: Long = 0,
    val name: String = "",
    val artistNames: List<String> = emptyList(),
  )

  @Serializable
  private data class WikiVersionsDto(
    val moreVersionSongs: List<WikiVersionSongDto> = emptyList(),
  )

  @Serializable
  private data class WikiSimPlaylistItemDto(
    val playlistId: Long = 0,
    val name: String = "",
    val coverImgUrl: String = "",
  )

  @Serializable
  private data class WikiSimPlaylistsDto(
    val simPlaylist: List<WikiSimPlaylistItemDto> = emptyList(),
  )

  @Serializable
  private data class WikiSimSongArtistDto(val name: String = "")

  @Serializable
  private data class WikiSimSongItemDto(
    val id: Long = 0,
    val name: String = "",
    val artists: List<WikiSimSongArtistDto> = emptyList(),
  )

  @Serializable
  private data class WikiSimSongsDto(
    val simSongs: List<WikiSimSongItemDto> = emptyList(),
  )
}
