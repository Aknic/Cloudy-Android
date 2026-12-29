package com.cloudy.player.data.multi

import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.data.netease.Track
import kotlin.math.abs

/**
 * Cross-source song matching & deduplication ported from `Cloudy-Multi/internal/source/multi/dedup.go`.
 * Used both for aggregated search deduplication and cross-source playback fallback.
 */
object SongMatcher {
  private val whitespaceRe = Regex("\\s+")
  private val artistSplitRe = Regex("[/／、,，;；&]+")

  fun normalizeText(raw: String): String =
    whitespaceRe.replace(raw.trim(), " ").lowercase()

  fun compactText(raw: String): String =
    whitespaceRe.replace(raw.trim(), "").lowercase()

  fun songTitle(raw: String): String {
    var s = normalizeText(raw)
    s = s.removeSuffix(" · qq").removeSuffix(" · netease").removeSuffix(" · bilibili")
    return s.trim()
  }

  fun songAlbum(track: Track): String {
    val raw = track.album.name.trim()
    if (track.platform == MusicPlatform.BILIBILI && raw == "B 站音频") return ""
    if (track.platform == MusicPlatform.QQ && raw.equals("qq", ignoreCase = true)) return ""
    return songTitle(raw)
  }

  fun songArtists(track: Track): List<String> =
    track.artists
      .flatMap { it.name.split(artistSplitRe) }
      .map { normalizeText(it) }
      .filter { it.isNotEmpty() }
      .distinct()
      .sorted()

  fun sameSongAcrossSources(a: Track, b: Track): Boolean {
    if (a.platform == b.platform) return false
    val ta = songTitle(a.name)
    val tb = songTitle(b.name)
    if (ta.isEmpty() || ta != tb) return false

    val aa = compactText(songAlbum(a))
    val ab = compactText(songAlbum(b))
    val cTitle = compactText(ta)
    if (aa != ab) {
      val durationClose = a.durationMs > 0 && b.durationMs > 0 && abs(a.durationMs - b.durationMs) <= 4000L
      if (!durationClose || (aa.isNotEmpty() && ab.isNotEmpty() && aa != cTitle && ab != cTitle)) {
        return false
      }
    }

    val artistsA = songArtists(a)
    val artistsB = songArtists(b)
    if (artistsA.isEmpty() || artistsB.isEmpty()) return false
    return artistsB.any { it in artistsA }
  }

  private fun preferPrimary(candidate: Track, existing: Track): Boolean {
    if (candidate.isPlayable != existing.isPlayable) return candidate.isPlayable
    val candHasAlbum = songAlbum(candidate).isNotEmpty()
    val existHasAlbum = songAlbum(existing).isNotEmpty()
    if (candHasAlbum != existHasAlbum) return candHasAlbum
    return candidate.platform == MusicPlatform.NETEASE && existing.platform != MusicPlatform.NETEASE
  }

  /**
   * Merges cross-source duplicate songs while preserving original ordering.
   * Prefers playable tracks with richer album metadata.
   */
  fun mergeDuplicates(songs: List<Track>): List<Track> {
    if (songs.size <= 1) return songs
    val out = ArrayList<Track>(songs.size)
    val indexByTitle = HashMap<String, MutableList<Int>>()
    outer@ for (song in songs) {
      val title = songTitle(song.name)
      val existingIndices = indexByTitle[title]
      if (existingIndices != null) {
        for (idx in existingIndices) {
          if (sameSongAcrossSources(out[idx], song)) {
            if (preferPrimary(song, out[idx])) {
              out[idx] = song
            }
            continue@outer
          }
        }
      }
      indexByTitle.getOrPut(title) { mutableListOf() }.add(out.size)
      out.add(song)
    }
    return out
  }

  /**
   * Scores candidates from another platform to pick the best fallback recording for [target].
   */
  fun findBestFallbackMatch(target: Track, candidates: List<Track>): Track? {
    val wantTitle = compactText(songTitle(target.name))
    val wantArtists = songArtists(target)
    if (wantTitle.isEmpty()) return candidates.firstOrNull()

    var best: Track? = null
    var bestScore = Int.MIN_VALUE
    for (cand in candidates) {
      var score = 0
      val candTitle = compactText(songTitle(cand.name))
      when {
        candTitle == wantTitle -> score += 60
        candTitle.contains(wantTitle) || wantTitle.contains(candTitle) -> score += 32
        else -> score -= 20
      }
      val candArtists = songArtists(cand)
      val artistMatches = wantArtists.count { a -> candArtists.any { it == a || it.contains(a) || a.contains(it) } }
      score += artistMatches * 28
      if (target.durationMs > 0 && cand.durationMs > 0) {
        val diff = abs(target.durationMs - cand.durationMs)
        when {
          diff <= 3000L -> score += 20
          diff <= 8000L -> score += 10
          diff > 30000L -> score -= 25
        }
      }
      if (cand.platform == MusicPlatform.QQ) score += 8 // Prefer studio audio over user video when tied
      if (score > bestScore) {
        bestScore = score
        best = cand
      }
    }
    return if (bestScore >= 30) best else null
  }
}
