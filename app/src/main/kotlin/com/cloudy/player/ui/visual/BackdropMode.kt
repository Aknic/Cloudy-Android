package com.cloudy.player.ui.visual

import kotlinx.serialization.Serializable

@Serializable
enum class BackdropMode(val label: String, val subtitle: String, val tint: Long? = null) {
  STATIC("静态", "柔和封面多色渐变（低功耗）"),
  SMOKE("烟雾", "柔和涌动的封面色云雾与微光"),
  SILK("丝绸", "随封面色彩流动的光泽丝绸"),
  LATENT("隐现", "封面流光与有序抖动像素光带"),
  BOKEH("光斑", "暖色散景与漂浮光晕", 0xFFF0963C),
  AURORA("极光", "夜空中起伏的绿色光幕", 0xFF32D28C),
  STARS("星空", "紫色星云与掠过的流星", 0xFF7263D9),
  DEEP("深海", "穿过海面的光束和浮尘", 0xFF2786CC),
  RIPPLE("波纹", "夏日光影与触摸涟漪", 0xFF23BFCB),
  MOON("月夜", "月光、远山和粼粼倒影", 0xFF5276DC),
  ;

  fun next(): BackdropMode = entries[(ordinal + 1) % entries.size]

  companion object {
    fun fromName(name: String?): BackdropMode =
      entries.firstOrNull { it.name == name } ?: STATIC
  }
}
