package com.cloudy.player.data.netease

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SongWikiParserTest {

  @Test
  fun parse_mergesBlockPageAndInfoPageFaithfully() {
    val blockJson = """
      {
        "code": 200,
        "data": {
          "blocks": [
            {
              "code": "SONG_PLAY_ABOUT_SONG_BASIC",
              "creatives": [
                {
                  "creativeType": "songTag",
                  "uiElement": {
                    "mainTitle": { "title": "曲风" },
                    "textLinks": [{ "text": "旧曲风" }]
                  }
                },
                {
                  "creativeType": "songComment",
                  "uiElement": {},
                  "resources": [
                    {
                      "uiElement": {
                        "mainTitle": { "title": "乐评来自 云音乐乐评团" },
                        "descriptions": [{ "description": "一段非常温柔的旋律。" }]
                      }
                    }
                  ]
                }
              ]
            },
            {
              "code": "SONG_PLAY_ABOUT_MUSIC_MEMORY",
              "creatives": [
                {
                  "resources": [
                    {
                      "uiElement": { "mainTitle": { "title": "第一次听" } },
                      "resourceExt": {
                        "musicFirstListenDto": { "date": "2026-09-20", "season": "秋", "period": "夜" }
                      }
                    },
                    {
                      "uiElement": { "mainTitle": { "title": "累计播放" } },
                      "resourceExt": {
                        "musicTotalPlayDto": { "playCount": 42, "text": "单曲循环最多" }
                      }
                    }
                  ]
                }
              ]
            },
            {
              "code": "SONG_PLAY_ABOUT_SIMILAR_SONG",
              "creatives": [
                {
                  "resources": [
                    {
                      "resourceType": "SONG",
                      "resourceId": "10001",
                      "uiElement": {
                        "mainTitle": { "title": "相似曲目" },
                        "subTitles": [{ "title": "歌手A" }],
                        "images": [{ "imageUrl": "https://img.example/s1.jpg" }]
                      }
                    }
                  ]
                }
              ]
            },
            {
              "code": "SONG_PLAY_ABOUT_RELATED_PLAYLIST",
              "creatives": [
                {
                  "resources": [
                    {
                      "resourceType": "PLAYLIST",
                      "resourceId": "20002",
                      "uiElement": {
                        "mainTitle": { "title": "轻音乐精选" },
                        "images": [{ "imageUrl": "https://img.example/p1.jpg" }]
                      }
                    }
                  ]
                }
              ]
            }
          ]
        }
      }
    """.trimIndent()

    val infoJson = """
      {
        "code": 200,
        "data": {
          "blocks": [
            {
              "bizCode": "songDetailNewSongWiki",
              "rnData": {
                "albumId": 888,
                "albumName": "说谎的你（纯音乐）",
                "coverImage": "https://img.example/al.jpg",
                "blocks": [
                  {
                    "blockCode": "wikiSubBlockBaseInfoVo",
                    "blockInfo": {
                      "wikiSubElementVos": [
                        { "title": "曲风", "wikiSubMetaVos": [{ "text": "轻音乐" }] },
                        { "title": "语种", "wikiSubMetaVos": [{ "text": "纯音乐" }] },
                        { "title": "BPM", "content": "75" }
                      ]
                    }
                  },
                  {
                    "blockCode": "wikiSubBlockSongInfoVo",
                    "blockInfo": {
                      "desc": "关于这首曲子的创作故事。",
                      "wikiSubElementVos": [
                        { "title": "作曲", "wikiSubMetaVos": [{ "id": 1, "text": "mayauzz" }] },
                        { "title": "作曲", "wikiSubMetaVos": [{ "id": 2, "text": "残像音阶" }, { "id": 1, "text": "mayauzz" }] },
                        { "title": "编曲", "wikiSubMetaVos": [{ "id": 3, "text": "M3mo" }] }
                      ]
                    }
                  }
                ]
              }
            },
            {
              "bizCode": "songWikiArtistInfo",
              "rnData": {
                "artists": [
                  {
                    "artistId": 1,
                    "artistName": "mayauzz",
                    "artistCoverUrl": "https://img.example/a1.jpg",
                    "briefDesc": "音乐制作人",
                    "artistIdentifyDto": { "roleNames": ["歌手", "作曲", "编曲"] }
                  }
                ]
              }
            },
            {
              "bizCode": "songWikiMoreVersions",
              "rnData": {
                "moreVersionSongs": [
                  { "id": 9001, "name": "说谎的你 (伴奏)", "artistNames": ["mayauzz"] }
                ]
              }
            }
          ]
        }
      }
    """.trimIndent()

    val wiki = SongWikiParser.parse(blockJson, infoJson)
    assertFalse(wiki.isEmpty)

    // Album & richer facts override basic facts
    val album = wiki.album
    assertNotNull(album)
    assertEquals(888L, album!!.id)
    assertEquals("说谎的你（纯音乐）", album.name)
    assertEquals(3, wiki.facts.size)
    assertEquals(WikiFact("曲风", listOf("轻音乐")), wiki.facts[0])
    assertEquals(WikiFact("BPM", listOf("75")), wiki.facts[2])

    // Credits merged and deduplicated by role
    assertEquals("关于这首曲子的创作故事。", wiki.intro)
    assertEquals(2, wiki.credits.size)
    assertEquals("作曲", wiki.credits[0].role)
    assertEquals(listOf("mayauzz", "残像音阶"), wiki.credits[0].people.map { it.name })

    // Memory, review, artists, similar songs, versions, playlists
    assertEquals(2, wiki.memory.size)
    assertEquals("2026-09-20 · 秋夜", wiki.memory[0].detail)
    assertEquals("42 次 · 单曲循环最多", wiki.memory[1].detail)
    assertEquals("云音乐乐评团", wiki.review?.by)
    assertEquals(1, wiki.artists.size)
    assertEquals(listOf("歌手", "作曲", "编曲"), wiki.artists[0].roles)
    assertEquals(1, wiki.similar.size)
    assertEquals(10001L, wiki.similar[0].id)
    assertEquals(1, wiki.versions.size)
    assertEquals(1, wiki.playlists.size)
    assertEquals(20002L, wiki.playlists[0].id)
  }

  @Test
  fun parse_handlesEmptyAndMalformedInputsSafely() {
    assertTrue(SongWikiParser.parse(null, null).isEmpty)
    assertTrue(SongWikiParser.parse("not-json", "{}").isEmpty)
  }
}
