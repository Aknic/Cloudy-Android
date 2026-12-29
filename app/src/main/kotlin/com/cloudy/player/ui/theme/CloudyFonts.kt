package com.cloudy.player.ui.theme

import android.graphics.Typeface
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import com.cloudy.player.R
import com.cloudy.player.data.netease.FontChoice
import java.io.File

private val WenKaiFontFamily: FontFamily by lazy {
  FontFamily(Font(R.font.lxgw_wenkai_regular))
}

private val customFontCache = mutableMapOf<String, FontFamily>()

fun resolveFontFamily(choice: FontChoice, customPath: String = ""): FontFamily = when (choice) {
  FontChoice.SYSTEM -> FontFamily.Default
  FontChoice.WENKAI -> WenKaiFontFamily
  FontChoice.SERIF -> FontFamily.Serif
  FontChoice.MONOSPACE -> FontFamily.Monospace
  FontChoice.CUSTOM -> {
    if (customPath.isBlank()) {
      FontFamily.Default
    } else {
      customFontCache.getOrPut(customPath) {
        val f = File(customPath)
        if (f.exists() && f.length() > 0L) {
          runCatching { FontFamily(Typeface.createFromFile(f)) }.getOrDefault(FontFamily.Default)
        } else {
          FontFamily.Default
        }
      }
    }
  }
}

fun cloudyTypography(fontFamily: FontFamily): Typography {
  val base = Typography
  return Typography(
    displayLarge = base.displayLarge.copy(fontFamily = fontFamily),
    displayMedium = base.displayMedium.copy(fontFamily = fontFamily),
    displaySmall = base.displaySmall.copy(fontFamily = fontFamily),
    headlineLarge = base.headlineLarge.copy(fontFamily = fontFamily),
    headlineMedium = base.headlineMedium.copy(fontFamily = fontFamily),
    headlineSmall = base.headlineSmall.copy(fontFamily = fontFamily),
    titleLarge = base.titleLarge.copy(fontFamily = fontFamily),
    titleMedium = base.titleMedium.copy(fontFamily = fontFamily),
    titleSmall = base.titleSmall.copy(fontFamily = fontFamily),
    bodyLarge = base.bodyLarge.copy(fontFamily = fontFamily),
    bodyMedium = base.bodyMedium.copy(fontFamily = fontFamily),
    bodySmall = base.bodySmall.copy(fontFamily = fontFamily),
    labelLarge = base.labelLarge.copy(fontFamily = fontFamily),
    labelMedium = base.labelMedium.copy(fontFamily = fontFamily),
    labelSmall = base.labelSmall.copy(fontFamily = fontFamily),
  )
}
