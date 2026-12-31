package com.cloudy.player.data.netease

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.cloudy.player.ui.visual.BackdropMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class AppPreferences(
  val scrobbleUserId: Long? = null,
  val qqScrobbleEnabled: Boolean = true,
  // Discovery / Home & Navigation (mirroring Cloudy's 首页与侧栏)
  val showCalendarDeck: Boolean = true,
  val deckOrder: List<DeckPageId> = DeckPageId.entries,
  val deckHidden: Set<DeckPageId> = setOf(DeckPageId.DISCOVERY, DeckPageId.CHARTS),
  val homeSectionOrder: List<HomeSectionId> = HomeSectionId.entries,
  val homeSectionHidden: Set<HomeSectionId> = emptySet(),
  val startTab: StartTab = StartTab.HOME,
  val libraryEntryOrder: List<LibraryEntryId> = LibraryEntryId.entries,
  val libraryEntryHidden: Set<LibraryEntryId> = emptySet(),
  val foldedLibraryGroups: Set<LibraryEntryId> = emptySet(),

  // Theme (主题)
  val theme: ThemePreference = ThemePreference.SYSTEM,
  val accentSource: AccentSource = AccentSource.COVER,
  val accentPreset: AccentPreset = AccentPreset.NETEASE_RED,
  val themeTintSurface: Boolean = true,

  // Custom App Background (外观自选背景图)
  val customBgPath: String = "",
  val customBgLabel: String = "",
  val customBgDim: Float = 0.24f,
  val customBgBlur: Float = 0f,

  // Material (材质)
  val mochiGlass: Boolean = true,
  val mainCoverTint: Boolean = true,
  val barFloating: Boolean = true,
  val barGlassKind: GlassKind = GlassKind.LIQUID,
  val panelGlassKind: GlassKind = GlassKind.LIQUID,
  // Older builds stored the opacity, not the user-facing clarity.
  val glassAlpha: Float = 0.40f,
  val glassAlphaDark: Float? = null,
  val glassRefraction: Float = 0.30f,
  val menuGlassKind: GlassKind = panelGlassKind,
  val dialogGlassKind: GlassKind = panelGlassKind,
  val analysisGlassKind: GlassKind = panelGlassKind,
  val powerSaver: Boolean = false,

  // Motion & Now Playing (动效与播放页)
  val motionLevel: MotionLevel = MotionLevel.FULL,
  val motionSpeed: Float = 1f,
  val prefer90Hz: Boolean = true,
  val barSpin: Boolean = true,
  val backdropMode: BackdropMode = BackdropMode.STATIC,
  val sceneCover: Boolean = true,
  val npCalm: Boolean = true,
  val progressSmoke: Boolean = false,
  val stageSparks: Boolean = true,
  val lyricPerspective: Boolean = true,
  val lyricTilt: Float = 0.5f,
  val npGlow: Boolean = true,
  val glowLevel: Float = 0.55f,
  val lyricBlur: Boolean = true,
  val lyricBlurLevel: Float = 0.45f,
  val lyricWholeLine: Boolean = false,

  // Typography (文字)
  val uiFont: FontChoice = FontChoice.SYSTEM,
  val lyricFontFollowUi: Boolean = true,
  val lyricFont: FontChoice = FontChoice.SYSTEM,
  val customUiFontPath: String = "",
  val customUiFontLabel: String = "",
  val customLyricFontPath: String = "",
  val customLyricFontLabel: String = "",
  val uiFontScale: Float = 1.0f,
  val lyricFontScale: Float = 1.0f,
  val lyricTranslationScale: Float = 1.0f,
  val lyricRomanScale: Float = 1.0f,
  val lyricAlign: LyricAlign = LyricAlign.START,
  val showTranslation: Boolean = true,
  val showRoman: Boolean = false,

  // Playback
  val downloadQuality: AudioQuality? = null,
  val downloadTree: String = "",
  val songCacheMb: Int = 1024,
  val coverCacheMb: Int = 256,
  val hiddenAlbumSongs: Set<Long> = emptySet(),
  val audioQuality: AudioQuality = AudioQuality.EXHIGH,
  val externalMediaControl: Boolean = true,
  val allowSimultaneousPlayback: Boolean = false,
) {
  fun normalizedDeckOrder(): List<DeckPageId> =
    CustomizationOrder.normalize(deckOrder, DeckPageId.entries)

  fun visibleDeckPages(): List<DeckPageId> =
    CustomizationOrder.visibleItems(deckOrder, deckHidden, DeckPageId.entries, minVisible = 1)

  fun normalizedHomeOrder(): List<HomeSectionId> =
    CustomizationOrder.normalize(homeSectionOrder, HomeSectionId.entries)

  fun visibleHomeSections(): List<HomeSectionId> =
    CustomizationOrder.visibleItems(homeSectionOrder, homeSectionHidden, HomeSectionId.entries, minVisible = 1)

  fun normalizedLibraryOrder(): List<LibraryEntryId> =
    CustomizationOrder.normalize(libraryEntryOrder, LibraryEntryId.entries)

  fun visibleLibraryEntries(): List<LibraryEntryId> =
    CustomizationOrder.visibleItems(libraryEntryOrder, libraryEntryHidden, LibraryEntryId.entries, minVisible = 1)

  fun glassClarity(dark: Boolean): Float {
    val opacity = if (dark) glassAlphaDark ?: glassAlpha else glassAlpha
    return 1f - opacity.coerceIn(0f, 1f)
  }

  fun withClarity(dark: Boolean, value: Float): AppPreferences {
    val opacity = 1f - value.coerceIn(0f, 1f)
    return if (dark) copy(glassAlphaDark = opacity) else copy(glassAlpha = opacity)
  }

  fun withMaterial(preset: MaterialPreset): AppPreferences {
    val panels = when (preset) {
      MaterialPreset.FLAT -> GlassKind.PLAIN
      MaterialPreset.COVER -> GlassKind.FROSTED
      MaterialPreset.LIQUID_GLASS -> GlassKind.LIQUID
    }
    val flat = preset == MaterialPreset.FLAT
    return copy(mainCoverTint = !flat, powerSaver = flat && powerSaver,
      barGlassKind = if (flat) GlassKind.PLAIN else GlassKind.LIQUID,
      panelGlassKind = panels, menuGlassKind = panels, dialogGlassKind = panels, analysisGlassKind = panels)
  }

  fun activeMaterialPreset(): MaterialPreset? = MaterialPreset.entries.firstOrNull {
    val preset = withMaterial(it)
    mainCoverTint == preset.mainCoverTint && barGlassKind == preset.barGlassKind &&
      panelGlassKind == preset.panelGlassKind && menuGlassKind == preset.menuGlassKind &&
      dialogGlassKind == preset.dialogGlassKind && analysisGlassKind == preset.analysisGlassKind
  }

  val effectiveLyricFont: FontChoice
    get() = if (lyricFontFollowUi) uiFont else lyricFont

  val effectiveLyricCustomFontPath: String
    get() = if (lyricFontFollowUi) customUiFontPath else customLyricFontPath
}

data class SessionCookies(
  val musicU: String = "",
  val csrf: String = "",
  val nmtid: String = "",
) {
  val hasSession: Boolean
    get() = musicU.isNotEmpty()
}

class SessionStore(private val context: Context) {
  private val prefs: SharedPreferences =
    context.getSharedPreferences("cloudy_session", Context.MODE_PRIVATE)

  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    coerceInputValues = true
  }

  private val _cookies = MutableStateFlow(loadCookies())
  val cookies: StateFlow<SessionCookies> = _cookies.asStateFlow()

  private val _preferences = MutableStateFlow(loadPreferences())
  val preferences: StateFlow<AppPreferences> = _preferences.asStateFlow()

  private val _profile = MutableStateFlow(loadCachedProfile())
  val profile: StateFlow<UserProfile?> = _profile.asStateFlow()

  fun searchHistory(userId: Long?): List<String> = runCatching {
    json.decodeFromString<List<String>>(prefs.getString("search_history_${userId ?: 0}", null) ?: "[]")
  }.getOrDefault(emptyList())

  fun saveSearchHistory(userId: Long?, entries: List<String>) {
    val key = "search_history_${userId ?: 0}"
    if (entries.isEmpty()) prefs.edit().remove(key).apply()
    else prefs.edit().putString(key, json.encodeToString(entries)).apply()
  }

  val deviceId: String by lazy {
    val existing = prefs.getString(KEY_DEVICE_ID, null)
    if (existing != null && existing.length == 52) {
      existing
    } else {
      EapiCrypto.generateDeviceId().also { generated ->
        prefs.edit().putString(KEY_DEVICE_ID, generated).apply()
      }
    }
  }

  private fun loadCookies(): SessionCookies = SessionCookies(
    musicU = prefs.getString(KEY_MUSIC_U, "").orEmpty(),
    csrf = prefs.getString(KEY_CSRF, "").orEmpty(),
    nmtid = prefs.getString(KEY_NMTID, "").orEmpty(),
  )

  private fun loadPreferences(): AppPreferences {
    val raw = prefs.getString(KEY_PREFS_JSON, null)
    if (!raw.isNullOrBlank()) {
      runCatching { json.decodeFromString<AppPreferences>(raw) }.getOrNull()?.let { return it }
    }
    return AppPreferences(
      backdropMode = BackdropMode.fromName(prefs.getString(KEY_BACKDROP_MODE, null)),
      powerSaver = prefs.getBoolean(KEY_POWER_SAVER, false),
      audioQuality = AudioQuality.fromLevel(prefs.getString(KEY_AUDIO_QUALITY, null)),
      theme = ThemePreference.fromName(prefs.getString(KEY_THEME, null)),
      showTranslation = prefs.getBoolean(KEY_SHOW_TRANSLATION, true),
      showRoman = prefs.getBoolean(KEY_SHOW_ROMAN, false),
    )
  }

  private fun loadCachedProfile(): UserProfile? {
    val uid = prefs.getLong(KEY_USER_ID, 0L)
    val nick = prefs.getString(KEY_USER_NICKNAME, null)
    if (uid <= 0L || nick.isNullOrBlank()) return null
    return UserProfile(
      userId = uid,
      nickname = nick,
      avatarUrl = prefs.getString(KEY_USER_AVATAR, "").orEmpty(),
    )
  }

  fun updateCookies(musicU: String? = null, csrf: String? = null, nmtid: String? = null) {
    val current = _cookies.value
    val updated = SessionCookies(
      musicU = musicU ?: current.musicU,
      csrf = csrf ?: current.csrf,
      nmtid = nmtid ?: current.nmtid,
    )
    _cookies.value = updated
    prefs.edit()
      .putString(KEY_MUSIC_U, updated.musicU)
      .putString(KEY_CSRF, updated.csrf)
      .putString(KEY_NMTID, updated.nmtid)
      .apply()
  }

  fun setProfile(profile: UserProfile?) {
    _profile.value = profile
    prefs.edit().apply {
      if (profile == null) {
        remove(KEY_USER_ID)
        remove(KEY_USER_NICKNAME)
        remove(KEY_USER_AVATAR)
      } else {
        putLong(KEY_USER_ID, profile.userId)
        putString(KEY_USER_NICKNAME, profile.nickname)
        putString(KEY_USER_AVATAR, profile.avatarUrl)
      }
    }.apply()
  }

  fun clearSession() {
    _cookies.value = SessionCookies()
    _profile.value = null
    prefs.edit()
      .remove(KEY_MUSIC_U)
      .remove(KEY_CSRF)
      .remove(KEY_NMTID)
      .remove(KEY_USER_ID)
      .remove(KEY_USER_NICKNAME)
      .remove(KEY_USER_AVATAR)
      .apply()
  }

  fun updatePreferences(transform: (AppPreferences) -> AppPreferences) {
    _preferences.update { prev ->
      transform(prev).also { next ->
        val encoded = json.encodeToString(AppPreferences.serializer(), next)
        prefs.edit().putString(KEY_PREFS_JSON, encoded).apply()
      }
    }
  }

  // Convenience setters
  fun setBackdropMode(mode: BackdropMode) = updatePreferences {
    it.copy(backdropMode = mode, powerSaver = if (mode != BackdropMode.STATIC) false else it.powerSaver)
  }
  fun setPowerSaver(enabled: Boolean) = updatePreferences { it.copy(powerSaver = enabled) }
  fun setAudioQuality(quality: AudioQuality) = updatePreferences { it.copy(audioQuality = quality) }
  fun setTheme(theme: ThemePreference) = updatePreferences { it.copy(theme = theme) }
  fun setShowTranslation(show: Boolean) = updatePreferences { it.copy(showTranslation = show) }
  fun setShowRoman(show: Boolean) = updatePreferences { it.copy(showRoman = show) }

  fun applyMaterialPreset(preset: MaterialPreset) = updatePreferences { it.withMaterial(preset) }

  fun moveDeckPage(page: DeckPageId, delta: Int) = updatePreferences {
    it.copy(deckOrder = CustomizationOrder.move(it.deckOrder, DeckPageId.entries, page, delta))
  }

  fun toggleDeckPage(page: DeckPageId, show: Boolean) = updatePreferences {
    it.copy(
      deckHidden = CustomizationOrder.toggleHidden(
        it.deckOrder,
        it.deckHidden,
        DeckPageId.entries,
        page,
        show,
        minVisible = 1,
      ),
    )
  }

  fun resetDeckCustomization() = updatePreferences {
    it.copy(showCalendarDeck = true, deckOrder = DeckPageId.entries, deckHidden = AppPreferences().deckHidden)
  }

  fun moveHomeSection(section: HomeSectionId, delta: Int) = updatePreferences {
    it.copy(homeSectionOrder = CustomizationOrder.move(it.homeSectionOrder, HomeSectionId.entries, section, delta))
  }

  fun toggleHomeSection(section: HomeSectionId, show: Boolean) = updatePreferences {
    it.copy(
      homeSectionHidden = CustomizationOrder.toggleHidden(
        it.homeSectionOrder,
        it.homeSectionHidden,
        HomeSectionId.entries,
        section,
        show,
        minVisible = 1,
      ),
    )
  }

  fun resetHomeCustomization() = updatePreferences {
    it.copy(homeSectionOrder = HomeSectionId.entries, homeSectionHidden = emptySet())
  }

  fun moveLibraryEntry(entry: LibraryEntryId, delta: Int) = updatePreferences {
    it.copy(libraryEntryOrder = CustomizationOrder.move(it.libraryEntryOrder, LibraryEntryId.entries, entry, delta))
  }

  fun toggleLibraryEntry(entry: LibraryEntryId, show: Boolean) = updatePreferences {
    it.copy(
      libraryEntryHidden = CustomizationOrder.toggleHidden(
        it.libraryEntryOrder,
        it.libraryEntryHidden,
        LibraryEntryId.entries,
        entry,
        show,
        minVisible = 1,
      ),
    )
  }

  fun toggleLibraryGroupFolded(entry: LibraryEntryId, folded: Boolean) = updatePreferences {
    val next = if (folded) it.foldedLibraryGroups + entry else it.foldedLibraryGroups - entry
    it.copy(foldedLibraryGroups = next)
  }

  fun resetLibraryCustomization() = updatePreferences {
    it.copy(
      startTab = StartTab.HOME,
      libraryEntryOrder = LibraryEntryId.entries,
      libraryEntryHidden = emptySet(),
      foldedLibraryGroups = emptySet(),
    )
  }

  fun importFontFile(uri: Uri, forLyrics: Boolean): String? {
    val displayName = runCatching {
      context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
      }
    }.getOrNull().orEmpty().ifBlank { "custom_font.ttf" }

    val fontsDir = File(context.filesDir, "fonts").apply { mkdirs() }
    val dest = File(fontsDir, if (forLyrics) "lyric_custom.ttf" else "ui_custom.ttf")
    val copied = runCatching {
      context.contentResolver.openInputStream(uri)?.use { input ->
        dest.outputStream().use { output -> input.copyTo(output) }
      }
      dest.exists() && dest.length() > 1024L
    }.getOrDefault(false)
    if (!copied) return null

    val label = displayName.substringBeforeLast('.')
    updatePreferences { cur ->
      if (forLyrics) {
        cur.copy(
          lyricFontFollowUi = false,
          lyricFont = FontChoice.CUSTOM,
          customLyricFontPath = dest.absolutePath,
          customLyricFontLabel = label,
        )
      } else {
        cur.copy(
          uiFont = FontChoice.CUSTOM,
          customUiFontPath = dest.absolutePath,
          customUiFontLabel = label,
        )
      }
    }
    return label
  }

  fun importBackgroundImage(uri: Uri): String? {
    val displayName = runCatching {
      context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
      }
    }.getOrNull().orEmpty().ifBlank { "自定义背景.jpg" }

    val bgDir = File(context.filesDir, "backgrounds").apply { mkdirs() }
    val dest = File(bgDir, "custom_bg_${System.currentTimeMillis()}.jpg")
    val saved = runCatching {
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      context.contentResolver.openInputStream(uri)?.use { input ->
        BitmapFactory.decodeStream(input, null, bounds)
      }
      if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching false
      var sample = 1
      val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
      while (maxDim / sample > 1920) sample *= 2
      val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
      val decoded = context.contentResolver.openInputStream(uri)?.use { input ->
        BitmapFactory.decodeStream(input, null, decodeOpts)
      } ?: return@runCatching false
      try {
        dest.outputStream().use { out ->
          decoded.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
      } finally {
        decoded.recycle()
      }
      dest.exists() && dest.length() > 1024L
    }.getOrDefault(false)
    if (!saved) {
      dest.delete()
      return null
    }
    bgDir.listFiles()?.filter { it.absolutePath != dest.absolutePath }?.forEach { it.delete() }
    val label = displayName.substringBeforeLast('.').ifBlank { "自定义图片" }
    updatePreferences { cur ->
      cur.copy(
        customBgPath = dest.absolutePath,
        customBgLabel = label,
      )
    }
    return label
  }

  fun clearBackgroundImage() {
    runCatching {
      File(context.filesDir, "backgrounds").listFiles()?.forEach { it.delete() }
    }
    updatePreferences { cur ->
      cur.copy(customBgPath = "", customBgLabel = "")
    }
  }

  companion object {
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_MUSIC_U = "music_u"
    private const val KEY_CSRF = "csrf"
    private const val KEY_NMTID = "nmtid"
    private const val KEY_USER_ID = "user_id"
    private const val KEY_USER_NICKNAME = "user_nickname"
    private const val KEY_USER_AVATAR = "user_avatar"
    private const val KEY_PREFS_JSON = "prefs_json"
    private const val KEY_BACKDROP_MODE = "backdrop_mode"
    private const val KEY_POWER_SAVER = "power_saver"
    private const val KEY_AUDIO_QUALITY = "audio_quality"
    private const val KEY_THEME = "theme"
    private const val KEY_SHOW_TRANSLATION = "show_translation"
    private const val KEY_SHOW_ROMAN = "show_roman"

    fun parseCookieInput(raw: String): SessionCookies? {
      var text = raw.trim()
      val colonIdx = text.indexOf(':')
      if (colonIdx > 0 && text.substring(0, colonIdx).trim().equals("cookie", ignoreCase = true)) {
        text = text.substring(colonIdx + 1).trim()
      }
      text = text.trim('"', '\'')
      if (text.isEmpty()) return null

      if (!text.contains('=')) {
        if (text.any { it == ';' || it.isWhitespace() }) return null
        return SessionCookies(musicU = text)
      }

      var musicU = ""
      var csrf = ""
      var nmtid = ""
      text.split(';', '\n', '\r').forEach { part ->
        val trimmed = part.trim()
        val eqIdx = trimmed.indexOf('=')
        if (eqIdx <= 0) return@forEach
        val name = trimmed.substring(0, eqIdx).trim()
        val value = trimmed.substring(eqIdx + 1).trim().trim('"')
        if (value.isEmpty()) return@forEach
        when (name) {
          "MUSIC_U" -> musicU = value
          "__csrf" -> csrf = value
          "NMTID" -> nmtid = value
        }
      }
      return if (musicU.isNotEmpty()) SessionCookies(musicU = musicU, csrf = csrf, nmtid = nmtid) else null
    }
  }
}
