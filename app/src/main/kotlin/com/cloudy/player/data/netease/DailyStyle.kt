package com.cloudy.player.data.netease

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
internal data class StyleTag(val tagId: Long, val tagName: String)

@Serializable
internal data class StyleCategory(
  val categoryId: Long = 0,
  val categoryName: String = "",
  val tagVOList: List<StyleTag> = emptyList(),
) {
  val selection get() = StyleSelection(categoryId, tagVOList.map { it.tagId }.distinct())
}

@Serializable
internal data class DailyStyle(
  val tags: StyleCategory = StyleCategory(),
  val dailySongs: List<Track> = emptyList(),
) {
  val title get() = tags.tagVOList.joinToString(" · ") { it.tagName }
}

internal data class StyleSelection(val category: Long, val ids: List<Long>) {
  fun toggle(tab: Long, id: Long) = when {
    tab != category -> StyleSelection(tab, listOf(id))
    id in ids -> copy(ids = ids - id)
    else -> copy(ids = ids + id)
  }

  fun sameTags(other: StyleSelection) = category == other.category && ids.toSet() == other.ids.toSet()

  // The official endpoint expects the nested tag object as a JSON string.
  fun payload() = buildJsonObject {
    require(ids.isNotEmpty())
    put("tags", buildJsonObject {
      put("categoryId", category)
      put("tagIds", JsonArray(ids.map { JsonPrimitive(it) }))
    }.toString())
  }
}
