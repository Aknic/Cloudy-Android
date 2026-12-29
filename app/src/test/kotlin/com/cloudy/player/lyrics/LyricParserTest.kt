package com.cloudy.player.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricParserTest {

  @Test
  fun parseYrc_parsesLineAndWordTimings() {
    val yrc = "[1000,2500](1000,500,0)你(1500,500,0)好(2000,1500,0)世界"
    val lines = LyricParser.parseYrc(yrc)
    assertEquals(1, lines.size)
    val line = lines[0]
    assertTrue(line.timed)
    assertEquals(1000L, line.startMs)
    assertEquals(3500L, line.endMs)
    assertEquals("你好世界", line.text)
    assertEquals(3, line.words.size)
    assertEquals("好", line.words[1].text)
    assertEquals(1500L, line.words[1].startMs)
    assertEquals(2000L, line.words[1].endMs)
  }

  @Test
  fun parseLrc_handlesMultiTimestampLines() {
    val lrc = """
      [00:10.50][01:20.00]副歌重复句
      [00:15.00]下一句
    """.trimIndent()
    val lines = LyricParser.parseLrc(lrc)
    assertEquals(3, lines.size)
    assertEquals(10_500L, lines[0].startMs)
    assertEquals(15_000L, lines[1].startMs)
    assertEquals(80_000L, lines[2].startMs)
    assertEquals("副歌重复句", lines[0].text)
    assertEquals("副歌重复句", lines[2].text)
  }

  @Test
  fun buildLyrics_alignsTranslationAndRomanizationAndFindsActiveLine() {
    val lrc = """
      [00:05.00]君の知らない物語
      [00:10.00]あの日の空
    """.trimIndent()
    val trans = """
      [00:05.20]你不知道的故事
      [00:10.10]那一天的天空
    """.trimIndent()
    val roman = """
      [00:05.00]kimi no shiranai monogatari
    """.trimIndent()

    val built = LyricParser.buildLyrics(lrc = lrc, translation = trans, roman = roman)
    assertEquals(2, built.size)
    assertEquals("你不知道的故事", built[0].translation)
    assertEquals("kimi no shiranai monogatari", built[0].roman)
    assertEquals("那一天的天空", built[1].translation)
    assertTrue(built[0].words.isNotEmpty())

    assertEquals(-1, LyricParser.activeIndex(built, 2000L))
    assertEquals(0, LyricParser.activeIndex(built, 7500L))
    assertEquals(1, LyricParser.activeIndex(built, 12000L))
  }
}
