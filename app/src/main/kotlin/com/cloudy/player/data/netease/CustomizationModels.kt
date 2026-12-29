package com.cloudy.player.data.netease

import androidx.compose.ui.graphics.Color
import kotlinx.serialization.Serializable

@Serializable
enum class HomeSectionId(val label: String, val desc: String) {
  DAILY("今日为你推荐", "根据口味推荐的精选单曲卡片"),
  PLAYLISTS("推荐歌单", "发现页精选歌单横向列表"),
  CHARTS("官方榜单", "飙升榜、新歌榜、热歌榜等"),
  QQ_PLAYLISTS("QQ 音乐 · 推荐歌单", "来自 QQ 音乐的精选歌单"),
  QQ_CHARTS("QQ 音乐 · 排行榜", "QQ 音乐官方榜单"),
  HIGH_QUALITY("精品歌单", "网易云官方甄选精品歌单"),
}

@Serializable
enum class DeckPageId(
  val label: String,
  val shortLabel: String,
  val desc: String,
) {
  DAILY("每日推荐", "日推", "今天的专属推荐单曲"),
  STYLE("风格推荐", "风格", "按账号已选风格推荐的每日歌曲"),
  RADAR("私人雷达", "雷达", "按口味、年代和歌手探索雷达歌单"),
  FM("私人 FM", "FM", "无尽漫游，按听歌口味持续推荐"),
  WEEK("听歌周报", "周报", "本机本周的实际播放时长"),
  QQ_DAILY("QQ 每日推荐", "QQ", "来自 QQ 音乐的专属日推"),
  DISCOVERY("发现歌单", "发现", "编辑与社区精选推荐歌单"),
  CHARTS("热歌榜单", "榜单", "飙升榜、热歌榜等官方榜单"),
}

@Serializable
enum class LibraryEntryId(val label: String, val isGroup: Boolean = false) {
  LIKED("聚合歌单", isGroup = false),
  RECENT("最近播放", isGroup = false),
  LOCAL("本地音乐", isGroup = false),
  MY_PLAYLISTS("我的歌单", isGroup = true),
  SAVED_PLAYLISTS("收藏的歌单", isGroup = true),
}

@Serializable
enum class StartTab(val label: String, val tabIndex: Int) {
  HOME("发现", 0),
  SEARCH("搜索", 1),
  LIBRARY("我的", 2),
}

@Serializable
enum class AccentSource(val label: String) {
  PRESET("预设色"),
  COVER("跟随封面"),
  SYSTEM_DYNAMIC("系统动态"),
}

/**
 * Cloudy's 8 signature accent presets from `internal/app/ui_accent.go`.
 */
@Serializable
enum class AccentPreset(val argb: Long, val label: String) {
  NETEASE_RED(0xFFE0606AL, "网易云红"),
  CLAY(0xFFD97757L, "陶土"),
  AMBER(0xFFE0A526L, "琥珀"),
  GREEN(0xFF4E9E60L, "青草"),
  TEAL(0xFF2E9191L, "湖水"),
  BLUE(0xFF3D7BD9L, "海蓝"),
  VIOLET(0xFF7C5CD6L, "紫罗兰"),
  ROSE(0xFFD6608EL, "玫瑰"),
  ;

  val color: Color
    get() = Color(argb)
}

@Serializable
enum class MaterialPreset(val label: String) {
  FLAT("纯色"),
  COVER("封面色"),
  LIQUID_GLASS("液态玻璃"),
}

@Serializable
enum class GlassKind(val label: String) {
  PLAIN("默认"),
  LIQUID("液态玻璃"),
  FROSTED("毛玻璃"),
}

@Serializable
enum class MotionLevel(val label: String) {
  FULL("完整"),
  LITE("精简"),
  OFF("关闭"),
}

@Serializable
enum class FontChoice(val label: String) {
  SYSTEM("系统默认"),
  WENKAI("霞鹜文楷"),
  SERIF("衬线宋体"),
  MONOSPACE("等宽字体"),
  CUSTOM("导入字体"),
}

@Serializable
enum class LyricAlign(val label: String) {
  START("左对齐"),
  CENTER("居中"),
}

object CustomizationOrder {
  fun <T> normalize(order: List<T>, all: List<T>): List<T> {
    val out = ArrayList<T>(all.size)
    for (item in order) {
      if (item in all && item !in out) out += item
    }
    for (item in all) {
      if (item !in out) out += item
    }
    return out
  }

  fun <T> visibleItems(order: List<T>, hidden: Set<T>, all: List<T>, minVisible: Int = 1): List<T> {
    val norm = normalize(order, all)
    val shown = norm.filterNot { it in hidden }
    return if (shown.size >= minVisible) shown else norm
  }

  fun <T> move(order: List<T>, all: List<T>, item: T, delta: Int): List<T> {
    val norm = normalize(order, all).toMutableList()
    val idx = norm.indexOf(item)
    if (idx < 0) return norm
    val target = (idx + delta).coerceIn(0, norm.lastIndex)
    if (target == idx) return norm
    norm.removeAt(idx)
    norm.add(target, item)
    return norm
  }

  fun <T> toggleHidden(
    order: List<T>,
    hidden: Set<T>,
    all: List<T>,
    item: T,
    show: Boolean,
    minVisible: Int = 1,
  ): Set<T> {
    if (show) return hidden - item
    val currentlyVisible = visibleItems(order, hidden, all, minVisible = 0)
    if (item in currentlyVisible && currentlyVisible.size <= minVisible) {
      return hidden
    }
    return hidden + item
  }
}
