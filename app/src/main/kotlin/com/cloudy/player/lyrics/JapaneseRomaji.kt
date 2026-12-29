package com.cloudy.player.lyrics

/**
 * Lightweight Japanese Kana detector & Hepburn Romaji transliterator.
 * Used as a fallback for Japanese lyrics across NetEase, QQ Music, and Bilibili
 * whenever server-side `romalrc` / `roma` is unavailable.
 */
object JapaneseRomaji {
  fun containsJapaneseKana(text: String): Boolean {
    for (ch in text) {
      if (isKana(ch)) return true
    }
    return false
  }

  /**
   * Heuristic to tell whether a lyric set is predominantly non-Chinese (e.g. Japanese,
   * Korean, or English/Latin) so cross-platform translation enrichment only runs when useful.
   */
  fun looksForeignToChinese(text: String): Boolean {
    if (text.isBlank()) return false
    var kanaOrHangul = 0
    var latin = 0
    var han = 0
    for (ch in text) {
      when {
        isKana(ch) || ch in '\uAC00'..'\uD7AF' || ch in '\u1100'..'\u11FF' -> kanaOrHangul++
        ch in 'A'..'Z' || ch in 'a'..'z' -> latin++
        Character.UnicodeBlock.of(ch) == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS -> han++
      }
    }
    if (kanaOrHangul >= 3) return true
    return latin >= 12 && latin > han * 2
  }

  fun toRomaji(input: String): String {
    if (input.isBlank() || !containsJapaneseKana(input)) return ""
    // Normalize katakana to hiragana (except prolonged sound mark ー) for unified conversion.
    val normalized = buildString(input.length) {
      for (ch in input) {
        append(
          when {
            ch in '\u30A1'..'\u30F6' -> (ch.code - 0x60).toChar()
            ch == '　' -> ' '
            else -> ch
          },
        )
      }
    }

    val out = StringBuilder(normalized.length * 2)
    var i = 0
    var lastWasWord = false
    while (i < normalized.length) {
      val ch = normalized[i]
      if (ch.isWhitespace()) {
        if (out.isNotEmpty() && out.last() != ' ') out.append(' ')
        lastWasWord = false
        i++
        continue
      }

      // 1. Common lyric Kanji words (longest match first)
      val kanjiMatch = matchCommonKanji(normalized, i)
      if (kanjiMatch != null) {
        val (len, reading) = kanjiMatch
        if (lastWasWord && out.isNotEmpty() && out.last() != ' ') out.append(' ')
        out.append(reading)
        lastWasWord = true
        i += len
        continue
      }

      // 2. Geminate consonant っ (doubles following consonant)
      if (ch == 'っ' && i + 1 < normalized.length) {
        val next = lookupKana(normalized, i + 1)
        if (next != null && next.second.isNotEmpty()) {
          val first = next.second[0]
          if (first in 'a'..'z' && first !in "aeiou") {
            out.append(if (next.second.startsWith("ch")) 't' else first)
            i++
            continue
          }
        }
        i++
        continue
      }

      // 3. Prolonged sound mark ー (extends previous vowel)
      if (ch == 'ー') {
        val prev = out.lastOrNull()?.lowercaseChar()
        if (prev != null && prev in "aeiou") {
          out.append(prev)
        }
        i++
        continue
      }

      // 4. Syllabic nasal ん
      if (ch == 'ん') {
        val next = if (i + 1 < normalized.length) lookupKana(normalized, i + 1)?.second else null
        out.append('n')
        if (next != null && next.isNotEmpty() && next[0] in "aiueoy") {
          out.append('\'')
        }
        lastWasWord = true
        i++
        continue
      }

      // 5. Kana digraphs & single kana
      val kanaMatch = lookupKana(normalized, i)
      if (kanaMatch != null) {
        val (len, rom) = kanaMatch
        out.append(rom)
        lastWasWord = true
        i += len
        continue
      }

      // 6. Punctuation / Latin / unrecognized Kanji
      val mapped = when (ch) {
        '、', '，' -> ", "
        '。' -> ". "
        '！' -> "! "
        '？' -> "? "
        '「', '」', '『', '』' -> " "
        '・' -> " "
        else -> ch.toString()
      }
      out.append(mapped)
      lastWasWord = ch.isLetterOrDigit()
      i++
    }

    return out.toString()
      .replace(Regex("""\s+"""), " ")
      .replace(Regex("""\s+([,.\?!])"""), "$1")
      .trim()
  }

  private fun isKana(ch: Char): Boolean =
    (ch in '\u3041'..'\u3096') || (ch in '\u30A1'..'\u30FA')

  private fun lookupKana(s: String, index: Int): Pair<Int, String>? {
    if (index + 1 < s.length) {
      val pair = s.substring(index, index + 2)
      KANA_DIGRAPHS[pair]?.let { return 2 to it }
    }
    KANA_SINGLE[s[index]]?.let { return 1 to it }
    return null
  }

  private fun matchCommonKanji(s: String, index: Int): Pair<Int, String>? {
    val maxLen = minOf(4, s.length - index)
    for (len in maxLen downTo 1) {
      val sub = s.substring(index, index + len)
      COMMON_KANJI[sub]?.let { return len to it }
    }
    return null
  }

  private val KANA_DIGRAPHS = mapOf(
    "きゃ" to "kya", "きゅ" to "kyu", "きょ" to "kyo",
    "しゃ" to "sha", "しゅ" to "shu", "しょ" to "sho", "しぇ" to "she",
    "ちゃ" to "cha", "ちゅ" to "chu", "ちょ" to "cho", "ちぇ" to "che",
    "にゃ" to "nya", "にゅ" to "nyu", "にょ" to "nyo",
    "ひゃ" to "hya", "ひゅ" to "hyu", "ひょ" to "hyo",
    "みゃ" to "mya", "みゅ" to "myu", "みょ" to "myo",
    "りゃ" to "rya", "りゅ" to "ryu", "りょ" to "ryo",
    "ぎゃ" to "gya", "ぎゅ" to "gyu", "ぎょ" to "gyo",
    "じゃ" to "ja", "じゅ" to "ju", "じょ" to "jo", "じぇ" to "je",
    "ぢゃ" to "ja", "ぢゅ" to "ju", "ぢょ" to "jo",
    "びゃ" to "bya", "びゅ" to "byu", "びょ" to "byo",
    "ぴゃ" to "pya", "ぴゅ" to "pyu", "ぴょ" to "pyo",
    "ふぁ" to "fa", "ふぃ" to "fi", "ふぇ" to "fe", "ふぉ" to "fo", "ふゅ" to "fyu",
    "てぃ" to "ti", "でぃ" to "di", "とぅ" to "tu", "どぅ" to "du", "てゅ" to "tyu", "でゅ" to "dyu",
    "うぃ" to "wi", "うぇ" to "we", "うぉ" to "wo",
    "ゔぁ" to "va", "ゔぃ" to "vi", "ゔぇ" to "ve", "ゔぉ" to "vo", "ゔゅ" to "vyu",
    "つぁ" to "tsa", "つぃ" to "tsi", "つぇ" to "tse", "つぉ" to "tso",
    "くぁ" to "kwa", "くぃ" to "kwi", "くぇ" to "kwe", "くぉ" to "kwo",
    "すぃ" to "si", "ずぃ" to "zi", "いぇ" to "ye",
  )

  private val KANA_SINGLE = mapOf(
    'あ' to "a", 'い' to "i", 'う' to "u", 'え' to "e", 'お' to "o",
    'ぁ' to "a", 'ぃ' to "i", 'ぅ' to "u", 'ぇ' to "e", 'ぉ' to "o",
    'か' to "ka", 'き' to "ki", 'く' to "ku", 'け' to "ke", 'こ' to "ko",
    'さ' to "sa", 'し' to "shi", 'す' to "su", 'せ' to "se", 'そ' to "so",
    'た' to "ta", 'ち' to "chi", 'つ' to "tsu", 'て' to "te", 'と' to "to",
    'な' to "na", 'に' to "ni", 'ぬ' to "nu", 'ね' to "ne", 'の' to "no",
    'は' to "ha", 'ひ' to "hi", 'ふ' to "fu", 'へ' to "he", 'ほ' to "ho",
    'ま' to "ma", 'み' to "mi", 'む' to "mu", 'め' to "me", 'も' to "mo",
    'や' to "ya", 'ゆ' to "yu", 'よ' to "yo",
    'ゃ' to "ya", 'ゅ' to "yu", 'ょ' to "yo",
    'ら' to "ra", 'り' to "ri", 'る' to "ru", 'れ' to "re", 'ろ' to "ro",
    'わ' to "wa", 'ゐ' to "wi", 'ゑ' to "we", 'を' to "o",
    'が' to "ga", 'ぎ' to "gi", 'ぐ' to "gu", 'げ' to "ge", 'ご' to "go",
    'ざ' to "za", 'じ' to "ji", 'ず' to "zu", 'ぜ' to "ze", 'ぞ' to "zo",
    'だ' to "da", 'ぢ' to "ji", 'づ' to "zu", 'で' to "de", 'ど' to "do",
    'ば' to "ba", 'び' to "bi", 'ぶ' to "bu", 'べ' to "be", 'ぼ' to "bo",
    'ぱ' to "pa", 'ぴ' to "pi", 'ぷ' to "pu", 'ぺ' to "pe", 'ぽ' to "po",
    'ゔ' to "vu", 'ゎ' to "wa", 'ヵ' to "ka", 'ヶ' to "ke",
  )

  private val COMMON_KANJI = mapOf(
    // Multi-character common lyric compounds
    "大丈夫" to "daijoubu", "ありがとう" to "arigatou", "物語" to "monogatari",
    "世界" to "sekai", "未来" to "mirai", "時間" to "jikan", "記憶" to "kioku",
    "秘密" to "himitsu", "約束" to "yakusoku", "永遠" to "eien", "奇跡" to "kiseki",
    "運命" to "unmei", "季節" to "kisetsu", "太陽" to "taiyou", "笑顔" to "egao",
    "言葉" to "kotoba", "場所" to "basho", "理由" to "riyuu", "意味" to "imi",
    "本当" to "hontou", "大切" to "taisetsu", "明日" to "ashita", "昨日" to "kinou",
    "今日" to "kyou", "今夜" to "konya", "夜空" to "yozora", "星空" to "hoshizora",
    "青空" to "aozora", "一人" to "hitori", "二人" to "futari", "みんな" to "minna",
    "毎日" to "mainichi", "最初" to "saisho", "最後" to "saigo", "全部" to "zenbu",
    "一緒" to "issho", "気持ち" to "kimochi", "幸せ" to "shiawase", "願い" to "negai",
    "想い" to "omoi", "思い" to "omoi", "痛み" to "itami", "好き" to "suki",
    "愛し" to "aishi", "優し" to "yasashi", "悲し" to "kanashi", "嬉し" to "ureshi",
    "寂し" to "sabishi", "眩し" to "mabushi", "美し" to "utsukushi", "新し" to "atarashi",
    "懐かし" to "natsukashi", "切な" to "setsuna", "知ら" to "shira", "知り" to "shiri",
    "見え" to "mie", "見つけ" to "mitsuke", "見上げ" to "miage", "探し" to "sagashi",
    "忘れ" to "wasure", "変わ" to "kawa", "終わ" to "owa", "始ま" to "hajima",
    "歩い" to "arui", "走っ" to "hashit", "叫ん" to "saken", "泣い" to "nai",
    "笑っ" to "warat", "歌う" to "utau", "歌っ" to "utat", "届け" to "todoke",
    "輝く" to "kagayaku", "輝き" to "kagayaki", "抱きしめ" to "dakishime",
    "離さ" to "hanasa", "離れ" to "hanare", "信じ" to "shinji", "守り" to "mamori",
    "祈り" to "inori", "消え" to "kie", "残っ" to "nokot", "溢れ" to "afure",
    "揺れ" to "yure", "触れ" to "fure", "重ね" to "kasane", "繋い" to "tsunai",
    "描い" to "egai", "叶う" to "kanau", "叶え" to "kanae", "願う" to "negau",
    "待つ" to "matsu", "待っ" to "mat", "会え" to "ae", "会い" to "ai",
    "部屋" to "heya", "景色" to "keshiki", "風景" to "fuukei", "魔法" to "mahou",
    "天使" to "tenshi", "悪魔" to "akuma", "少年" to "shounen", "少女" to "shoujo",
    "大人" to "otona", "子供" to "kodomo", "友達" to "tomodachi", "恋人" to "koibito",
    "呼吸" to "kokyuu", "鼓動" to "kodou", "感情" to "kanjou", "涙" to "namida",
    // Single-character high-frequency lyric kanji
    "愛" to "ai", "恋" to "koi", "心" to "kokoro", "夢" to "yume", "空" to "sora",
    "海" to "umi", "風" to "kaze", "雨" to "ame", "雪" to "yuki", "花" to "hana",
    "星" to "hoshi", "月" to "tsuki", "光" to "hikari", "闇" to "yami", "影" to "kage",
    "夜" to "yoru", "朝" to "asa", "昼" to "hiru", "今" to "ima", "時" to "toki",
    "声" to "koe", "音" to "oto", "歌" to "uta", "曲" to "kyoku", "君" to "kimi",
    "僕" to "boku", "私" to "watashi", "俺" to "ore", "誰" to "dare", "何" to "nani",
    "人" to "hito", "手" to "te", "指" to "yubi", "目" to "me", "瞳" to "hitomi",
    "胸" to "mune", "肩" to "kata", "顔" to "kao", "唇" to "kuchibiru", "体" to "karada",
    "春" to "haru", "夏" to "natsu", "秋" to "aki", "冬" to "fuyu", "桜" to "sakura",
    "雲" to "kumo", "虹" to "niji", "波" to "nami", "道" to "michi", "街" to "machi",
    "町" to "machi", "窓" to "mado", "扉" to "tobira", "鍵" to "kagi", "傘" to "kasa",
    "色" to "iro", "白" to "shiro", "黒" to "kuro", "赤" to "aka", "青" to "ao",
    "蒼" to "ao", "紅" to "beni", "嘘" to "uso", "傷" to "kizu", "翼" to "tsubasa",
    "羽" to "hane", "炎" to "honoo", "火" to "hi", "水" to "mizu", "氷" to "koori",
    "命" to "inochi", "魂" to "tamashii", "神" to "kami", "力" to "chikara",
    "中" to "naka", "上" to "ue", "下" to "shita", "前" to "mae", "後" to "ato",
    "隣" to "tonari", "先" to "saki", "奥" to "oku", "端" to "hashi", "側" to "soba",
  )
}
