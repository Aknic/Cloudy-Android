package com.cloudy.player.ui

import com.cloudy.player.data.netease.*
import com.cloudy.player.ui.home.DailyStyleState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class DailyStyleTest {
  private val jazz = StyleCategory(1000, "曲风", listOf(StyleTag(10001, "爵士")))
  private val soft = StyleCategory(1000, "曲风", listOf(StyleTag(10013, "轻音乐")))
  private val old = DailyStyle(jazz, listOf(Track(1, "Song A")))
  private val updated = DailyStyle(soft, listOf(Track(2, "Song B"), Track(3, "Song C")))

  @Test fun sameTabTogglesAndDifferentCategoryReplaces() {
    val draft = jazz.selection.toggle(1000, 10013)
    assertEquals(listOf(10001L, 10013L), draft.ids)
    assertEquals(jazz.selection, draft.toggle(1000, 10013))
    assertEquals(StyleSelection(3000, listOf(3L)), draft.toggle(3000, 3L))
    assertTrue(jazz.selection.toggle(1000, 10001).ids.isEmpty())
    assertTrue(draft.sameTags(StyleSelection(1000, draft.ids.reversed())))
  }

  @Test fun officialTagsUseNestedJsonStringAndNumericIds() {
    val draft = jazz.selection.toggle(1000, 10013)
    val value = draft.payload().getValue("tags").jsonPrimitive
    assertTrue(value.isString)
    assertEquals(Json.parseToJsonElement("""{"categoryId":1000,"tagIds":[10001,10013]}"""),
      Json.parseToJsonElement(value.content))
    val result = Json.decodeFromString<DailyStyle>(
      """{"tags":{"categoryId":1000,"tagVOList":[{"tagId":10013,"tagName":"轻音乐"}]},"dailySongs":[]}""")
    assertEquals("轻音乐", result.title)
    assertEquals(soft.selection, result.tags.selection)
  }

  @Test fun confirmingReloadsThePlaylistAndChangesPlaybackSource() = runTest {
    val state = DailyStyleState()
    state.refresh(false) { old }
    val first = state.playlist
    val events = mutableListOf<String>()
    state.open = true
    val result = state.applySelection(soft.selection, {
      assertEquals(soft.selection, it)
      events += "save"
    }, { events += "read"; updated })
    assertNull(result)
    assertFalse(state.open)
    assertEquals(listOf("save", "read"), events)
    assertEquals("轻音乐", state.playlist.name)
    assertEquals(updated.dailySongs, state.playlist.tracks)
    assertNotEquals(first.sourceKey, state.playlist.sourceKey)
    assertEquals(2, state.playlist.trackCount)
  }

  @Test fun retryAfterSaveOnlyReadsAndNeverLabelsOldTracksAsNew() = runTest {
    val state = DailyStyleState()
    state.refresh(false) { old }
    state.open = true
    var writes = 0
    assertNotNull(state.applySelection(soft.selection, { writes++ }, { error("offline") }))
    assertTrue(state.open)
    assertTrue(state.playlist.tracks.isEmpty())
    assertNotNull(state.applySelection(soft.selection, { writes++ }, { old }))
    assertNull(state.applySelection(soft.selection, { writes++ }, { updated }))
    assertEquals(1, writes)
    assertEquals(updated, state.result)
  }

  @Test fun emptyOrUnchangedSelectionsDoNotWriteAndFailedSaveKeepsTracks() = runTest {
    val state = DailyStyleState()
    state.refresh(false) { old }
    var writes = 0
    assertNotNull(state.applySelection(StyleSelection(0, emptyList()), { writes++ }, { updated }))
    assertNull(state.applySelection(jazz.selection, { writes++ }, { old }))
    assertEquals(0, writes)
    assertNotNull(state.applySelection(soft.selection, { error("offline") }, { updated }))
    assertEquals(old, state.result)
    assertFalse(state.saving)
  }

  @Test fun lateHomeRefreshCannotUndoNewStyle() = runTest {
    val state = DailyStyleState()
    val pending = CompletableDeferred<DailyStyle>()
    val started = CompletableDeferred<Unit>()
    val oldRequest = launch { state.refresh(true) { started.complete(Unit); pending.await() } }
    started.await()
    state.applySelection(soft.selection, {}, { updated })
    pending.complete(old)
    oldRequest.join()
    assertEquals(updated, state.result)
  }
}
