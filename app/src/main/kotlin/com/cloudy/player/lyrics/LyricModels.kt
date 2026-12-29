package com.cloudy.player.lyrics

data class LyricWord(
  val text: String,
  val startMs: Long,
  val endMs: Long,
)

data class LyricLine(
  val startMs: Long,
  val endMs: Long,
  val text: String,
  val translation: String = "",
  val roman: String = "",
  val words: List<LyricWord> = emptyList(),
  val timed: Boolean = false,
)
