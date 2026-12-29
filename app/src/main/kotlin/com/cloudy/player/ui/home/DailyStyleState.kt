package com.cloudy.player.ui.home

import androidx.compose.runtime.*
import com.cloudy.player.data.netease.*
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

// One instance per signed-in feed. The calendar and detail page always use the
// same response, including the tag names, covers, play source and song order.
internal class DailyStyleState {
  var result by mutableStateOf<DailyStyle?>(null)
    private set
  var open by mutableStateOf(false)
  var saving by mutableStateOf(false)
    private set
  var loading by mutableStateOf(false)
    private set
  var error by mutableStateOf<String?>(null)
    private set
  private var generation = 0
  private var day: LocalDate? = null
  val playlist by derivedStateOf {
    val data = result
    deckList(DeckPageId.STYLE, data?.dailySongs.orEmpty()).copy(
      name = data?.title?.ifBlank { null } ?: DeckPageId.STYLE.label,
      updateFrequency = "风格推荐 · 每日更新",
      description = "按你在网易云音乐选择的风格推荐，点击「换风格」可重新选择。",
    )
  }

  suspend fun refresh(force: Boolean, fetch: suspend () -> DailyStyle) {
    if (saving || (!force && day == LocalDate.now() && result != null)) return
    val request = ++generation
    loading = true
    error = null
    try {
      val data = fetch()
      currentCoroutineContext().ensureActive()
      if (generation == request) {
        if (awaiting?.sameTags(data.tags.selection) == false) {
          error = "风格已保存，推荐尚未同步，请稍后重试"
        } else {
          awaiting = null
          result = data
          day = LocalDate.now()
        }
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      if (generation == request) error = (e as? NeteaseException)?.message ?: "风格推荐加载失败"
    } finally {
      if (generation == request) loading = false
    }
  }

  // Returning an error keeps the draft open. If the write succeeded, retry
  // the read only, without submitting the same preference a second time.
  private var awaiting by mutableStateOf<StyleSelection?>(null)
  val selection get() = awaiting ?: result?.tags?.selection ?: StyleSelection(0, emptyList())
  suspend fun applySelection(
    draft: StyleSelection, save: suspend (StyleSelection) -> Unit, fetch: suspend () -> DailyStyle,
  ): String? {
    if (saving || draft.ids.isEmpty()) return "请先选择风格"
    saving = true
    generation++
    loading = false
    try {
      val lastSaved = awaiting ?: result?.tags?.selection
      if (lastSaved?.sameTags(draft) != true) {
        save(draft)
        awaiting = draft
        day = null
        result = null
      }
      val updated = fetch()
      currentCoroutineContext().ensureActive()
      if (!updated.tags.selection.sameTags(draft)) return "推荐还未同步，请稍后重试"
      result = updated
      day = LocalDate.now()
      awaiting = null
      error = null
      open = false
      return null
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      return if (awaiting?.sameTags(draft) == true) "风格已保存，歌曲加载失败，请重试"
        else (e as? NeteaseException)?.message ?: "未能同步风格，请重试"
    } finally {
      saving = false
      if (awaiting != null) error = "风格已保存，请重新加载歌曲"
    }
  }
}
