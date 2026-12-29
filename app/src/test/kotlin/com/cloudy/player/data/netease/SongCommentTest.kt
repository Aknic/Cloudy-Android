package com.cloudy.player.data.netease

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class SongCommentTest {
  private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

  @Test fun separatesHotAndLatestAndReadsAuthorAndRegion() {
    val page = json.decodeFromString<ThreadComments>("""{
      "code":200,"more":true,"total":97,
      "hotComments":[{"commentId":42,"likedCount":13,"liked":true}],
      "comments":[{"commentId":21,"user":{"nickname":"A","avatarUrl":"cover"},
        "ipLocation":{"location":"四川"},"content":"🎵"}]
    }""")
    assertTrue(page.hotComments.single().liked)
    assertEquals(13, page.hotComments.single().likedCount)
    assertEquals("四川", page.comments.single().ipLocation?.location)
    assertEquals("cover", page.comments.single().user.avatarUrl)
    assertEquals(97, page.total)
    assertTrue(page.more)
  }

  @Test fun absentLocationAndNullHotListAreAllowed() {
    val page = json.decodeFromString<ThreadComments>("""{"hotComments":null,"comments":[{"commentId":1}]}""")
    assertNull(page.comments.single().ipLocation)
    assertTrue(page.hotComments.isEmpty())
  }
}
