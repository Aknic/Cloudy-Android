package com.cloudy.player.lyrics

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Port of `internal/lyrics/lyrics.go` and `lrcwords.go` from nya-owo/cloudy.
 */
object LyricParser {
  private val lrcTimeRegex = Regex("""\[(\d+):(\d+)(?:[.:](\d+))?]""")
  private val yrcLineRegex = Regex("""^\[(\d+),(\d+)]""")
  private val yrcWordRegex = Regex("""\((\d+),(\d+),\d+\)([^(]*)""")

  fun parseLrc(lrc: String): List<LyricLine> {
    if (lrc.isBlank()) return emptyList()
    val out = mutableListOf<LyricLine>()
    for (raw in lrc.lineSequence()) {
      val matches = lrcTimeRegex.findAll(raw).toList()
      if (matches.isEmpty()) continue
      val text = raw.substring(matches.last().range.last + 1).trim()
      for (m in matches) {
        val min = m.groupValues[1].toLongOrNull() ?: 0L
        val sec = m.groupValues[2].toLongOrNull() ?: 0L
        val fracStr = m.groupValues[3]
        val fracMs = if (fracStr.isEmpty()) {
          0L
        } else {
          var v = (fracStr.toLongOrNull() ?: 0L) * 1000L
          repeat(fracStr.length) { v /= 10L }
          v
        }
        val atMs = min * 60_000L + sec * 1_000L + fracMs
        out += LyricLine(startMs = atMs, endMs = atMs, text = text)
      }
    }
    return out.sortedBy { it.startMs }
  }

  fun parseYrc(yrc: String): List<LyricLine> {
    if (yrc.isBlank()) return emptyList()
    val out = mutableListOf<LyricLine>()
    for (raw in yrc.lineSequence()) {
      val lineMatch = yrcLineRegex.find(raw) ?: continue
      val lineStart = lineMatch.groupValues[1].toLongOrNull() ?: 0L
      val lineDur = lineMatch.groupValues[2].toLongOrNull() ?: 0L
      val words = mutableListOf<LyricWord>()
      val rest = raw.substring(lineMatch.range.last + 1)
      for (wm in yrcWordRegex.findAll(rest)) {
        val wStart = wm.groupValues[1].toLongOrNull() ?: 0L
        val wDur = wm.groupValues[2].toLongOrNull() ?: 0L
        val wText = wm.groupValues[3]
        if (wText.isBlank()) {
          if (words.isNotEmpty()) {
            val prev = words.last()
            words[words.lastIndex] = prev.copy(text = prev.text + " ")
          }
          continue
        }
        words += LyricWord(text = wText, startMs = wStart, endMs = wStart + wDur)
      }
      val fullText = words.joinToString("") { it.text }.trim()
      if (fullText.isNotEmpty()) {
        out += LyricLine(
          startMs = lineStart,
          endMs = lineStart + lineDur,
          text = fullText,
          words = words,
          timed = true,
        )
      }
    }
    return out.sortedBy { it.startMs }
  }

  fun spreadWords(text: String, startMs: Long, endMs: Long): List<LyricWord> {
    if (text.isBlank()) return emptyList()
    val tokens = mutableListOf<String>()
    val buf = StringBuilder()
    fun flush() {
      if (buf.isNotEmpty()) {
        tokens += buf.toString()
        buf.clear()
      }
    }
    for (ch in text) {
      when {
        ch.isWhitespace() -> {
          if (buf.isNotEmpty()) {
            buf.append(' ')
            flush()
          }
        }
        isCjk(ch) -> {
          flush()
          tokens += ch.toString()
        }
        else -> buf.append(ch)
      }
    }
    flush()
    if (tokens.isEmpty()) return emptyList()

    val totalChars = max(1, tokens.sumOf { it.trim().length })
    val span = ((endMs - startMs).coerceAtLeast(0L) * 0.85).toLong()
    var cursor = startMs
    return tokens.map { token ->
      val weight = token.trim().length
      val dur = span * weight / totalChars
      LyricWord(text = token, startMs = cursor, endMs = cursor + dur).also {
        cursor += dur
      }
    }
  }

  fun buildLyrics(
    lrc: String,
    translation: String = "",
    yrc: String = "",
    roman: String = "",
  ): List<LyricLine> {
    val lines = if (yrc.isNotBlank()) {
      parseYrc(yrc).toMutableList()
    } else {
      mutableListOf()
    }

    if (lines.isEmpty()) {
      val parsed = parseLrc(lrc).filter { it.text.isNotBlank() }
      for (i in parsed.indices) {
        val base = parsed[i]
        var end = base.startMs + 6_000L
        if (i + 1 < parsed.size) {
          end = min(end, parsed[i + 1].startMs)
        }
        lines += base.copy(
          endMs = end,
          words = spreadWords(base.text, base.startMs, end),
        )
      }
    }

    if (lines.isEmpty()) return emptyList()

    if (translation.isNotBlank()) {
      val trans = parseLrc(translation).filter { isMeaningfulLyricText(it.text) }
      val used = BooleanArray(trans.size)
      for (k in trans.indices) {
        val best = nearestIndex(lines, trans[k].startMs)
        if (best >= 0 && lines[best].translation.isEmpty()) {
          lines[best] = lines[best].copy(translation = trans[k].text)
          used[k] = true
        }
      }
      if (yrc.isNotBlank()) {
        val timed = parseLrc(lrc).filter { it.text.isNotBlank() }
        for (k in trans.indices) {
          if (used[k]) continue
          val timedIdx = nearestIndex(timed, trans[k].startMs)
          if (timedIdx >= 0) {
            val matchText = timed[timedIdx].text
            val yrcIdx = lines.indexOfFirst { it.translation.isEmpty() && similarText(it.text, matchText) }
            if (yrcIdx >= 0) {
              lines[yrcIdx] = lines[yrcIdx].copy(translation = trans[k].text)
              used[k] = true
            }
          }
        }
      }
    }

    if (roman.isNotBlank()) {
      for (r in parseLrc(roman)) {
        if (!isMeaningfulLyricText(r.text)) continue
        val best = nearestIndex(lines, r.startMs)
        if (best >= 0 && lines[best].roman.isEmpty()) {
          lines[best] = lines[best].copy(roman = r.text)
        }
      }
    }

    return lines
  }

  /**
   * Aligns translation and romaji from a cross-platform peer track onto [primary] lines
   * without disturbing [primary]'s sync timestamps. Matches by normalized lyric text first
   * (immune to intro duration differences) and falls back to timestamp proximity.
   */
  fun mergeSupplementaryLyrics(primary: List<LyricLine>, peer: List<LyricLine>): List<LyricLine> {
    if (primary.isEmpty() || peer.isEmpty()) return primary
    val needTrans = primary.any { it.translation.isBlank() } && peer.any { it.translation.isNotBlank() }
    val needRoman = primary.any { it.roman.isBlank() } && peer.any { it.roman.isNotBlank() }
    if (!needTrans && !needRoman) return primary

    val usedPeer = BooleanArray(peer.size)
    val peerByNorm = peer.withIndex().groupBy { normalizeForMatch(it.value.text) }
    val matchedPeer = arrayOfNulls<LyricLine>(primary.size)

    // Pass 1: exact normalized lyric text match (immune to intro duration offset)
    for (i in primary.indices) {
      val norm = normalizeForMatch(primary[i].text)
      if (norm.length < 2) continue
      val hit = peerByNorm[norm]
        ?.filter { !usedPeer[it.index] }
        ?.minByOrNull { abs(it.value.startMs - primary[i].startMs) }
      if (hit != null) {
        usedPeer[hit.index] = true
        matchedPeer[i] = hit.value
      }
    }

    // Pass 2: tight timestamp fallback for unclaimed lines (minor punctuation/kanji differences)
    for (i in primary.indices) {
      if (matchedPeer[i] != null) continue
      var bestIdx = -1
      var bestGap = 800L
      for (j in peer.indices) {
        if (usedPeer[j]) continue
        val gap = abs(peer[j].startMs - primary[i].startMs)
        if (gap < bestGap) {
          bestGap = gap
          bestIdx = j
        }
      }
      if (bestIdx >= 0) {
        usedPeer[bestIdx] = true
        matchedPeer[i] = peer[bestIdx]
      }
    }

    return primary.mapIndexed { i, line ->
      val matched = matchedPeer[i] ?: return@mapIndexed line
      line.copy(
        translation = if (needTrans && line.translation.isBlank()) matched.translation else line.translation,
        roman = if (needRoman && line.roman.isBlank()) matched.roman else line.roman,
      )
    }
  }

  /**
   * Guarantees Japanese lyric lines always have readable Romaji available when the user
   * enables Romaji display, even when no server provided `romalrc` / `roma`.
   */
  fun enrichJapaneseRomaji(lines: List<LyricLine>): List<LyricLine> {
    if (lines.isEmpty()) return lines
    val hasAnyJapanese = lines.any { JapaneseRomaji.containsJapaneseKana(it.text) }
    if (!hasAnyJapanese) return lines
    return lines.map { line ->
      if (line.roman.isBlank() && JapaneseRomaji.containsJapaneseKana(line.text)) {
        val generated = JapaneseRomaji.toRomaji(line.text)
        if (generated.isNotBlank()) line.copy(roman = generated) else line
      } else {
        line
      }
    }
  }

  private fun isMeaningfulLyricText(raw: String): Boolean {
    val trimmed = raw.trim()
    return trimmed.isNotEmpty() && trimmed != "//" && trimmed != "/"
  }

  private fun normalizeForMatch(raw: String): String =
    raw.lowercase().filter { it.isLetterOrDigit() || JapaneseRomaji.containsJapaneseKana(it.toString()) }

  fun activeIndex(lines: List<LyricLine>, posMs: Long): Int {
    if (lines.isEmpty()) return -1
    var lo = 0
    var hi = lines.size
    while (lo < hi) {
      val mid = (lo + hi) ushr 1
      if (lines[mid].startMs > posMs) hi = mid else lo = mid + 1
    }
    return lo - 1
  }

  private fun nearestIndex(lines: List<LyricLine>, atMs: Long): Int {
    var best = -1
    var bestGap = 1500L
    for (i in lines.indices) {
      val gap = abs(lines[i].startMs - atMs)
      if (gap < bestGap) {
        bestGap = gap
        best = i
      }
    }
    return best
  }

  private fun similarText(a: String, b: String): Boolean {
    val na = a.filterNot(Char::isWhitespace)
    val nb = b.filterNot(Char::isWhitespace)
    return na.isNotEmpty() && na == nb
  }

  private fun isCjk(ch: Char): Boolean {
    val block = Character.UnicodeBlock.of(ch)
    return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
      block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
      block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B ||
      block == Character.UnicodeBlock.HIRAGANA ||
      block == Character.UnicodeBlock.KATAKANA ||
      block == Character.UnicodeBlock.HANGUL_SYLLABLES ||
      block == Character.UnicodeBlock.HANGUL_JAMO
  }
}
