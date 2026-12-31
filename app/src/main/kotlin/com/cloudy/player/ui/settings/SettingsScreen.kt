package com.cloudy.player.ui.settings

import com.cloudy.player.data.multi.includes
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.BoxWithConstraints
import com.cloudy.player.ui.visual.CompactTabs
import com.cloudy.player.ui.visual.SingleChoiceChips
import com.cloudy.player.ui.visual.showSettingsTitle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.core.content.pm.PackageInfoCompat
import com.cloudy.player.ui.mochi.canScrollAny
import com.cloudy.player.ui.mochi.cloudyShortListBounce
import com.cloudy.player.ui.mochi.rememberCloudyOverscrollEffect
import com.cloudy.player.ui.visual.EdgeBar
import com.cloudy.player.ui.visual.fadePage
import com.cloudy.player.ui.visual.atSpeed
import ui.feice.mochi.anim.MochiMotionTokens
import ui.feice.mochi.effect.content.MochiBlurCrossfade
import ui.feice.mochi.effect.content.MochiBlurTransitions
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import com.cloudy.player.data.bilibili.BilibiliMusicApi
import com.cloudy.player.data.multi.MultiAccountStore
import com.cloudy.player.data.netease.MusicPlatform
import com.cloudy.player.data.qq.QqMusicApi
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloudy.player.data.netease.AccentPreset
import com.cloudy.player.data.netease.AccentSource
import com.cloudy.player.data.netease.AppPreferences
import com.cloudy.player.data.netease.AudioQuality
import com.cloudy.player.data.netease.DeckPageId
import com.cloudy.player.data.netease.FontChoice
import com.cloudy.player.data.netease.GlassKind
import com.cloudy.player.data.netease.HomeSectionId
import com.cloudy.player.data.netease.LibraryEntryId
import com.cloudy.player.data.netease.LyricAlign
import com.cloudy.player.data.netease.MaterialPreset
import com.cloudy.player.data.netease.MotionLevel
import com.cloudy.player.data.netease.SessionStore
import com.cloudy.player.data.netease.StartTab
import com.cloudy.player.data.netease.ThemePreference
import com.cloudy.player.data.netease.UserProfile
import com.cloudy.player.ui.theme.resolveFontFamily
import com.cloudy.player.ui.visual.BackdropMode
import com.cloudy.player.ui.visual.CloudyBackdrop
import androidx.compose.foundation.layout.heightIn
import ui.feice.mochi.basic.MochiSwitchDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle
import com.cloudy.player.ui.visual.GlassPreview
import com.cloudy.player.ui.visual.GlassPlace
import com.cloudy.player.ui.visual.LocalGlassStyle
import com.cloudy.player.ui.mochi.mochiListBehavior
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiSlider
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import kotlin.math.roundToInt

private val settingsTabs = listOf("外观", "播放页", "首页", "账号", "下载")

@Composable
fun SettingsScreen(
  reportStatus: String,
  qqReportStatus: String = "",
  prefs: AppPreferences,
  profile: UserProfile?,
  coverPalette: List<Color>,
  sessionStore: SessionStore,
  multiAccountStore: MultiAccountStore? = null,
  qqApi: QqMusicApi? = null,
  bilibiliApi: BilibiliMusicApi? = null,
  initialTab: Int = 0,
  onChooseTheme: (ThemePreference) -> Unit,
  onOpenLogin: (MusicPlatform) -> Unit,
  onLogout: (MusicPlatform) -> Unit,
  onBack: () -> Unit,
) {
  val scope = rememberCoroutineScope()
  val context = LocalContext.current
  val appVersionLabel = remember(context) {
    runCatching {
      val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.getPackageInfo(
          context.packageName,
          android.content.pm.PackageManager.PackageInfoFlags.of(0),
        )
      } else {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0)
      }
      val name = info.versionName.orEmpty().ifBlank { "1.0" }
      val code = PackageInfoCompat.getLongVersionCode(info)
      "Cloudy Mochi v$name ($code)"
    }.getOrDefault("Cloudy Mochi")
  }
  val qqAccount = multiAccountStore?.qqAccount?.collectAsState()?.value
  val biliAccount = multiAccountStore?.bilibiliAccount?.collectAsState()?.value
  val multiConfig = multiAccountStore?.config?.collectAsState()?.value
  var diagnoseMsg by remember { mutableStateOf<String?>(null) }
  val tabScroll = settingsTabs.map { rememberLazyListState() }
  var activeTab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, settingsTabs.lastIndex)) }
  var fontImportHint by remember { mutableStateOf<String?>(null) }
  var bgImportHint by remember { mutableStateOf<String?>(null) }
  var showProtectionDialog by remember { mutableStateOf(false) }
  var protectionAnchor by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
  var protectionRefreshTick by remember { mutableIntStateOf(0) }

  val bgImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) {
      val name = sessionStore.importBackgroundImage(uri)
      bgImportHint = if (name != null) "已设置自定义背景：$name" else "无法读取所选图片，请换一张 JPG/PNG/WebP 图片重试"
    }
  }
  val uiFontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) {
      val name = sessionStore.importFontFile(uri, forLyrics = false)
      fontImportHint = if (name != null) "已导入界面字体：$name" else "导入字体失败，请选择有效的 TTF/OTF 文件"
    }
  }
  val lyricFontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) {
      val name = sessionStore.importFontFile(uri, forLyrics = true)
      fontImportHint = if (name != null) "已导入歌词字体：$name" else "导入字体失败，请选择有效的 TTF/OTF 文件"
    }
  }

  Scaffold(
    containerColor = Color.Transparent,
    contentColor = MaterialTheme.colorScheme.onSurface,
    topBar = {
      EdgeBar {
        BoxWithConstraints(
          Modifier.fillMaxWidth().statusBarsPadding(),
          contentAlignment = Alignment.Center,
        ) {
          val showTitle = maxWidth >= 410.dp && showSettingsTitle(maxWidth, LocalDensity.current.fontScale)
          Row(
            Modifier
              .widthIn(max = 820.dp)
              .fillMaxWidth()
              .padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            MochiIconButton(onClick = onBack, style = MochiButtonStyle.Text) {
              Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
            }
            if (showTitle) {
              Text("设置", modifier = Modifier.padding(end = 10.dp),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            SingleChoiceChips(
              labels = settingsTabs,
              selected = activeTab,
              modifier = Modifier.weight(1f),
              contentPadding = PaddingValues(end = 4.dp),
              spacing = 6.dp,
              onSelect = { activeTab = it },
            )
          }
        }
      }
    },
  ) { innerPadding ->
    val tabTransition = remember(prefs.motionLevel, prefs.powerSaver, prefs.motionSpeed) {
      val animate = !prefs.powerSaver && prefs.motionLevel != MotionLevel.OFF
      MochiBlurTransitions.Subtle.copy(
        blur = if (animate && prefs.motionLevel == MotionLevel.FULL) 3.dp else 0.dp,
        enter = if (animate) MochiMotionTokens.Present.atSpeed(prefs.motionSpeed) else androidx.compose.animation.core.snap(),
        exit = if (animate) MochiMotionTokens.Settle.atSpeed(prefs.motionSpeed) else androidx.compose.animation.core.snap(),
      )
    }
    MochiBlurCrossfade(activeTab, Modifier.fillMaxSize().padding(top = innerPadding.calculateTopPadding()).fadePage(top = 0.dp),
      transition = tabTransition, contentAlignment = Alignment.TopCenter) { tab ->
      val fullMotion = !prefs.powerSaver && prefs.motionLevel == MotionLevel.FULL
      val settingsOverscroll = rememberCloudyOverscrollEffect()
      LazyColumn(
        state = tabScroll[tab],
        overscrollEffect = settingsOverscroll,
        flingBehavior = MochiScrollDefaults.flingBehavior(),
        modifier = Modifier
          .widthIn(max = 820.dp)
          .fillMaxSize()
          .navigationBarsPadding()
          .cloudyShortListBounce(settingsOverscroll, tabScroll[tab]::canScrollAny)
          .mochiListBehavior(tabScroll[tab], velocityBlur = fullMotion),
        contentPadding = PaddingValues(
          start = 16.dp,
          end = 16.dp,
          top = 12.dp,
          bottom = 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        when (tab) {
          0 -> {
            // === 外观：主题 / 背景 / 材质 / 动效 / 文字 ===
            // 1. 主题
            item {
              SettingsGroupCard(title = "主题") {
                SegmentedRow(
                  label = "明暗模式",
                  options = ThemePreference.entries.map { it.label },
                  selectedIndex = ThemePreference.entries.indexOf(prefs.theme),
                  onSelect = { idx -> onChooseTheme(ThemePreference.entries[idx]) },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(.09f))
                val sources = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                  AccentSource.entries
                } else {
                  listOf(AccentSource.PRESET, AccentSource.COVER)
                }
                SegmentedRow(
                  label = "主题色来源",
                  options = sources.map { it.label },
                  selectedIndex = sources.indexOf(prefs.accentSource).coerceAtLeast(0),
                  onSelect = { idx -> sessionStore.updatePreferences { it.copy(accentSource = sources[idx]) } },
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(.09f))
                if (prefs.accentSource == AccentSource.PRESET) {
                  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                      text = "主题色 · ${prefs.accentPreset.label}",
                      style = MaterialTheme.typography.bodyMedium,
                      fontWeight = FontWeight.Medium,
                    )
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                      AccentPreset.entries.forEach { preset ->
                        val selected = prefs.accentPreset == preset
                        Box(
                          modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(preset.color)
                            .then(
                              if (selected) Modifier.border(2.5.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                              else Modifier,
                            )
                            .clickable {
                              sessionStore.updatePreferences {
                                it.copy(accentSource = AccentSource.PRESET, accentPreset = preset)
                              }
                            },
                          contentAlignment = Alignment.Center,
                        ) {
                          if (selected) {
                            Icon(
                              imageVector = Icons.Rounded.Check,
                              contentDescription = preset.label,
                              tint = Color.White,
                              modifier = Modifier.size(16.dp),
                            )
                          }
                        }
                      }
                    }
                  }
                }

                ToggleRow(
                  title = "主题色轻染界面",
                  subtitle = "背景和卡片表面柔和融入一丝主题色调",
                  checked = prefs.themeTintSurface,
                  onCheckedChange = { on -> sessionStore.updatePreferences { it.copy(themeTintSurface = on) } },
                )
              }
            }

            // 1.5 背景（自选图片 / 封面柔化）
            item {
              SettingsGroupCard(
                title = "背景",
                actionLabel = if (prefs.customBgPath.isNotBlank()) "恢复默认" else null,
                onAction = if (prefs.customBgPath.isNotBlank()) ({
                  sessionStore.clearBackgroundImage()
                  bgImportHint = "已恢复默认背景"
                }) else null,
              ) {
                if (prefs.customBgPath.isNotBlank()) {
                  Box(
                    modifier = Modifier
                      .fillMaxWidth()
                      .height(112.dp)
                      .clip(RoundedCornerShape(14.dp))
                      .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f), RoundedCornerShape(14.dp)),
                  ) {
                    AsyncImage(
                      model = java.io.File(prefs.customBgPath),
                      contentDescription = "自定义背景预览",
                      contentScale = ContentScale.Crop,
                      modifier = Modifier.fillMaxSize(),
                    )
                    Surface(
                      shape = RoundedCornerShape(999.dp),
                      color = Color.Black.copy(alpha = 0.56f),
                      modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp),
                    ) {
                      Text(
                        text = prefs.customBgLabel.ifBlank { "自定义图片背景" },
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                      )
                    }
                  }
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                  ) {
                    MochiButton(
                      onClick = { bgImagePicker.launch(arrayOf("image/*")) },
                      modifier = Modifier.weight(1f),
                      style = MochiButtonStyle.Outlined,
                    ) {
                      Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                      Spacer(Modifier.width(6.dp))
                      Text("更换图片")
                    }
                    MochiButton(
                      onClick = {
                        sessionStore.clearBackgroundImage()
                        bgImportHint = "已恢复默认背景"
                      },
                      style = MochiButtonStyle.Outlined,
                    ) {
                      Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                      Spacer(Modifier.width(4.dp))
                      Text("清除")
                    }
                  }
                  SliderRow(
                    title = "背景遮罩强度",
                    valueLabel = "${(prefs.customBgDim.coerceIn(0f, 0.78f) * 100).roundToInt()}%",
                    value = prefs.customBgDim.coerceIn(0f, 0.78f),
                    range = 0f..0.75f,
                    onValueChange = { v -> sessionStore.updatePreferences { it.copy(customBgDim = v) } },
                  )
                  SliderRow(
                    title = "背景柔化模糊",
                    valueLabel = "${(prefs.customBgBlur.coerceIn(0f, 1f) * 100).roundToInt()}%",
                    value = prefs.customBgBlur.coerceIn(0f, 1f),
                    range = 0f..1f,
                    onValueChange = { v -> sessionStore.updatePreferences { it.copy(customBgBlur = v) } },
                  )
                } else {
                  MochiButton(
                    onClick = { bgImagePicker.launch(arrayOf("image/*")) },
                    modifier = Modifier.fillMaxWidth(),
                    style = MochiButtonStyle.Outlined,
                  ) {
                    Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("从相册 / 文件选择图片作为背景")
                  }
                  ToggleRow(
                    title = "主界面封面色背景",
                    subtitle = "未设置自定义图片时，将正在播放的专辑封面柔化为背景",
                    checked = prefs.mainCoverTint,
                    onCheckedChange = { on ->
                      sessionStore.updatePreferences { it.copy(mainCoverTint = on, powerSaver = !on && it.powerSaver) }
                    },
                  )
                }
                if (bgImportHint != null) {
                  Text(
                    text = bgImportHint.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                  )
                }
              }
            }

            // 2. 材质
            item {
              SettingsGroupCard(title = "材质") {
                val activePreset = prefs.activeMaterialPreset()
                val accent = MaterialTheme.colorScheme.primary
                val dark = when (prefs.theme) {
                  ThemePreference.SYSTEM -> isSystemInDarkTheme()
                  ThemePreference.DARK -> true
                  ThemePreference.LIGHT -> false
                }
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  MaterialPreset.entries.forEach { preset ->
                    val selected = activePreset == preset
                    Column(
                      modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .border(
                          width = if (selected) 2.dp else 1.dp,
                          color = if (selected) accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                          shape = RoundedCornerShape(14.dp),
                        )
                        .clickable { sessionStore.applyMaterialPreset(preset) }
                        .padding(8.dp),
                      horizontalAlignment = Alignment.CenterHorizontally,
                      verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                      MaterialThumbCanvas(preset = preset, tint = accent, dark = dark)
                      Text(
                        text = preset.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                      )
                    }
                  }
                }

                SegmentedRow("玻璃渲染", listOf("Mochi", "Cloudy"), if (prefs.mochiGlass) 0 else 1) { index ->
                  sessionStore.updatePreferences { it.copy(mochiGlass = index == 0) }
                }
                GlassPreview(coverPalette.getOrNull(1) ?: accent)
                val clarity = prefs.glassClarity(dark)
                SliderRow(
                  title = "玻璃透明度 · " + if (dark) "深色" else "浅色",
                  valueLabel = "${(clarity * 100).roundToInt()}%",
                  value = clarity, range = 0f..1f,
                  onValueChange = { v -> sessionStore.updatePreferences { it.withClarity(dark, v) } },
                )
                if (!prefs.mochiGlass) SliderRow(
                  title = "折射强度",
                  valueLabel = "${(prefs.glassRefraction.coerceIn(0f, 1f) * 100).roundToInt()}%",
                  value = prefs.glassRefraction, range = 0f..1f,
                  onValueChange = { v -> sessionStore.updatePreferences { it.copy(glassRefraction = v) } },
                )
                val style = LocalGlassStyle.current
                Text(when {
                  prefs.powerSaver -> "省电模式下暂不渲染玻璃。"
                  prefs.mochiGlass && Build.VERSION.SDK_INT < 29 -> "此系统使用半透明底色。"
                  prefs.mochiGlass && Build.VERSION.SDK_INT < 33 -> "此系统使用毛玻璃，实时折射需要 Android 13。"
                  Build.VERSION.SDK_INT < 31 -> "此设备使用半透明底色，实时模糊需要 Android 12。"
                  Build.VERSION.SDK_INT < 33 -> "此设备使用毛玻璃，实时折射需要 Android 13。"
                  style.previewKind == GlassKind.PLAIN -> "当前为纯色，请在下方选择玻璃材质。"
                  style.previewKind != GlassKind.LIQUID -> "毛玻璃只模糊背景。选择液态玻璃可预览折射。"
                  clarity == 0f -> "透明度为零时看不到背景，请提高透明度以查看折射。"
                  prefs.mochiGlass -> "Mochi 使用标准玻璃和加厚弹窗。切到 Cloudy 可手动调节折射强度。"
                  else -> "透明度越高，背景越清晰。折射集中在玻璃边缘。浅色和深色的透明度分别保存。"
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
            }

            item {
              SettingsGroupCard(title = "分区材质") {
                ToggleRow("主界面封面色背景", "将封面柔化为页面底色", prefs.mainCoverTint) { on ->
                  sessionStore.updatePreferences { it.copy(mainCoverTint = on, powerSaver = !on && it.powerSaver) }
                }
                ToggleRow("胶囊悬浮播放栏", "关闭后贴底通栏显示", prefs.barFloating) { on ->
                  sessionStore.updatePreferences { it.copy(barFloating = on) }
                }
                val options = GlassKind.entries.map { if (it == GlassKind.PLAIN) "纯色" else it.label }
                GlassPlace.entries.filterNot { it == GlassPlace.ANALYSIS }.forEach { place ->
                  SegmentedRow(if (place == GlassPlace.DIALOG) "对话框" else place.label, options, place.selected(prefs).ordinal) { idx ->
                    sessionStore.updatePreferences { place.select(it, GlassKind.entries[idx]) }
                  }
                }
                HorizontalDivider()
                ToggleRow(
                  title = "省电模式",
                  subtitle = "一键关闭动态着色器、玻璃叠层、微光与封面旋转",
                  checked = prefs.powerSaver,
                  onCheckedChange = sessionStore::setPowerSaver,
                )
              }
            }

            // 3. 动效
            item {
              SettingsGroupCard(title = "动效") {
                SegmentedRow(
                  label = "界面动画强度",
                  options = MotionLevel.entries.map { it.label },
                  selectedIndex = MotionLevel.entries.indexOf(prefs.motionLevel),
                  onSelect = { idx -> sessionStore.updatePreferences { it.copy(motionLevel = MotionLevel.entries[idx]) } },
                )
                SliderRow(
                  title = "转场动画速度",
                  valueLabel = "${(prefs.motionSpeed * 100).roundToInt()}%",
                  value = prefs.motionSpeed,
                  range = 0.5f..2f,
                ) { value ->
                  val speed = (value * 20).roundToInt() / 20f
                  if (speed != prefs.motionSpeed) sessionStore.updatePreferences { it.copy(motionSpeed = speed) }
                }
                ToggleRow(
                  title = "高刷屏优先 90 Hz",
                  subtitle = "优先请求 90 Hz。无此档且降至 60 Hz 时改用最高档。关闭时请求最高档，实际由系统决定。",
                  checked = prefs.prefer90Hz,
                  onCheckedChange = { on -> sessionStore.updatePreferences { it.copy(prefer90Hz = on) } },
                )
                ToggleRow(
                  title = "播放栏封面旋转",
                  subtitle = "播放时迷你播放栏封面如黑胶唱片般匀速转动",
                  checked = prefs.barSpin,
                  onCheckedChange = { on -> sessionStore.updatePreferences { it.copy(barSpin = on) } },
                )
              }
            }

            // 4. 文字
            item {
              SettingsGroupCard(title = "文字与字体") {
                var fontScaleDraft by remember { mutableStateOf<Float?>(null) }
                val displayFontScale = fontScaleDraft ?: prefs.uiFontScale
                SliderRow(
                  title = "界面字号缩放",
                  valueLabel = "${(displayFontScale * 100).roundToInt()}%",
                  value = displayFontScale,
                  range = 0.85f..1.25f,
                  onValueChange = { v ->
                    fontScaleDraft = (v.coerceIn(0.85f, 1.25f) * 100f).roundToInt() / 100f
                  },
                  onValueChangeFinished = {
                    fontScaleDraft?.let { target ->
                      sessionStore.updatePreferences { it.copy(uiFontScale = target) }
                    }
                    fontScaleDraft = null
                  },
                )

                FontChoiceBlock(
                  title = "界面字体",
                  selected = prefs.uiFont,
                  customLabel = prefs.customUiFontLabel,
                  onSelect = { choice -> sessionStore.updatePreferences { it.copy(uiFont = choice) } },
                  onImportCustom = { uiFontPicker.launch(arrayOf("font/ttf", "font/otf", "application/octet-stream", "*/*")) },
                )

                ToggleRow(
                  title = "歌词字体跟随界面字体",
                  subtitle = "关闭后可为播放页歌词单独挑选字体",
                  checked = prefs.lyricFontFollowUi,
                  onCheckedChange = { on -> sessionStore.updatePreferences { it.copy(lyricFontFollowUi = on) } },
                )

                AnimatedVisibility(visible = !prefs.lyricFontFollowUi) {
                  FontChoiceBlock(
                    title = "歌词独立字体",
                    selected = prefs.lyricFont,
                    customLabel = prefs.customLyricFontLabel,
                    onSelect = { choice -> sessionStore.updatePreferences { it.copy(lyricFont = choice) } },
                    onImportCustom = { lyricFontPicker.launch(arrayOf("font/ttf", "font/otf", "application/octet-stream", "*/*")) },
                  )
                }

                if (fontImportHint != null) {
                  Text(
                    text = fontImportHint.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                  )
                }
              }
            }
          }

          1 -> {
            // === 播放页：实时动态背景预览 + 背景卡片 + 光影 + 歌词排版 ===
            item {
              NowPlayingLivePreviewCard(
                prefs = prefs,
                coverPalette = coverPalette,
              )
            }

            item {
              SettingsGroupCard(title = "播放页背景") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                  ToggleRow(
                    title = "颜色跟随封面",
                    subtitle = "光斑、极光、星空、深海、波纹和月夜采用专辑配色",
                    checked = prefs.sceneCover,
                    onCheckedChange = { on -> sessionStore.updatePreferences { it.copy(sceneCover = on) } },
                  )
                  val modes = BackdropMode.entries
                  val rows = modes.chunked(3)
                  rows.forEach { rowModes ->
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                      rowModes.forEach { mode ->
                        val selected = !prefs.powerSaver && prefs.backdropMode == mode
                        Column(
                          modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .border(
                              width = if (selected) 2.dp else 1.dp,
                              color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                              shape = RoundedCornerShape(14.dp),
                            )
                            .clickable { sessionStore.setBackdropMode(mode) }
                            .padding(6.dp),
                          horizontalAlignment = Alignment.CenterHorizontally,
                          verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                          Box(
                            modifier = Modifier
                              .fillMaxWidth()
                              .height(50.dp)
                              .clip(RoundedCornerShape(10.dp)),
                          ) {
                            CloudyBackdrop(
                              palette = coverPalette,
                              sceneCover = prefs.sceneCover,
                              mode = mode,
                              isPlaying = false,
                              powerSaver = false,
                              motionLevel = MotionLevel.OFF,
                              interactive = false,
                              modifier = Modifier.fillMaxSize(),
                            )
                          }
                          Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                          )
                        }
                      }
                      repeat(3 - rowModes.size) {
                        Spacer(Modifier.weight(1f))
                      }
                    }
                  }
                  Text(
                    text = prefs.backdropMode.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }

            item {
              SettingsGroupCard(title = "播放页动效") {
                ToggleRow("空闲时隐藏控件", "播放时静置 5 秒收起播放控件，轻触屏幕唤回", prefs.npCalm) { on ->
                  sessionStore.updatePreferences { it.copy(npCalm = on) }
                }
                ToggleRow("进度条烟雾", "光点随低频起伏，拖动时显示目标时间", prefs.progressSmoke) { on ->
                  sessionStore.updatePreferences { it.copy(progressSmoke = on) }
                }
                ToggleRow(
                  title = "播放页微光",
                  subtitle = "当前句歌词与播放主按钮周围泛起柔和封面光晕",
                  checked = prefs.npGlow,
                  onCheckedChange = { on -> sessionStore.updatePreferences { it.copy(npGlow = on) } },
                )
                if (prefs.npGlow) {
                  SliderRow(
                    title = "微光强度",
                    valueLabel = "${(prefs.glowLevel * 100).roundToInt()}%",
                    value = prefs.glowLevel,
                    range = 0.1f..1.0f,
                    onValueChange = { v -> sessionStore.updatePreferences { it.copy(glowLevel = v) } },
                  )
                }
              }
            }

            item {
              val hasCustomLyricScale = prefs.lyricFontScale != 1.0f ||
                prefs.lyricTranslationScale != 1.0f ||
                prefs.lyricRomanScale != 1.0f
              SettingsGroupCard(
                title = "歌词排版与内容",
                actionLabel = if (hasCustomLyricScale) "重置字号" else null,
                onAction = if (hasCustomLyricScale) {
                  {
                    sessionStore.updatePreferences {
                      it.copy(
                        lyricFontScale = 1.0f,
                        lyricTranslationScale = 1.0f,
                        lyricRomanScale = 1.0f,
                      )
                    }
                  }
                } else null,
              ) {
                SegmentedRow("歌词排版", listOf("滚动", "透视"), if (prefs.lyricPerspective) 1 else 0) { index ->
                  sessionStore.updatePreferences { it.copy(lyricPerspective = index == 1) }
                }
                if (prefs.lyricPerspective) {
                  SliderRow("倾斜度", "${(prefs.lyricTilt * 100).roundToInt()}%", prefs.lyricTilt, 0f..1f) { value ->
                    sessionStore.updatePreferences { it.copy(lyricTilt = value) }
                  }
                }
                SliderRow(
                  title = "歌词字号",
                  valueLabel = "${(prefs.lyricFontScale * 100).roundToInt()}%",
                  value = prefs.lyricFontScale,
                  range = 0.75f..1.50f,
                  onValueChange = { v ->
                    val next = (v.coerceIn(0.75f, 1.50f) * 100f).roundToInt() / 100f
                    if (next != prefs.lyricFontScale) {
                      sessionStore.updatePreferences { it.copy(lyricFontScale = next) }
                    }
                  },
                )
                SliderRow(
                  title = "翻译歌词字号",
                  valueLabel = "${(prefs.lyricTranslationScale * 100).roundToInt()}%",
                  value = prefs.lyricTranslationScale,
                  range = 0.70f..1.60f,
                  onValueChange = { v ->
                    val next = (v.coerceIn(0.70f, 1.60f) * 100f).roundToInt() / 100f
                    if (next != prefs.lyricTranslationScale) {
                      sessionStore.updatePreferences { it.copy(lyricTranslationScale = next) }
                    }
                  },
                )
                SliderRow(
                  title = "罗马音字号",
                  valueLabel = "${(prefs.lyricRomanScale * 100).roundToInt()}%",
                  value = prefs.lyricRomanScale,
                  range = 0.70f..1.60f,
                  onValueChange = { v ->
                    val next = (v.coerceIn(0.70f, 1.60f) * 100f).roundToInt() / 100f
                    if (next != prefs.lyricRomanScale) {
                      sessionStore.updatePreferences { it.copy(lyricRomanScale = next) }
                    }
                  },
                )
                SegmentedRow(
                  label = "歌词对齐",
                  options = LyricAlign.entries.map { it.label },
                  selectedIndex = LyricAlign.entries.indexOf(prefs.lyricAlign),
                  onSelect = { idx -> sessionStore.updatePreferences { it.copy(lyricAlign = LyricAlign.entries[idx]) } },
                )
                ToggleRow(
                  title = "整行亮起",
                  subtitle = "关闭时逐字推进高亮；开启后整句同时点亮",
                  checked = prefs.lyricWholeLine,
                  onCheckedChange = { on -> sessionStore.updatePreferences { it.copy(lyricWholeLine = on) } },
                )
                ToggleRow(
                  title = "模糊其余歌词",
                  subtitle = "离正在演唱的一句越远越柔和模糊（Android 12+）",
                  checked = prefs.lyricBlur,
                  onCheckedChange = { on -> sessionStore.updatePreferences { it.copy(lyricBlur = on) } },
                )
                if (prefs.lyricBlur) {
                  SliderRow(
                    title = "模糊强度",
                    valueLabel = "${(prefs.lyricBlurLevel * 100).roundToInt()}%",
                    value = prefs.lyricBlurLevel,
                    range = 0.1f..1.0f,
                    onValueChange = { v -> sessionStore.updatePreferences { it.copy(lyricBlurLevel = v) } },
                  )
                }
                ToggleRow(
                  title = "默认显示翻译",
                  subtitle = "在原文歌词下方显示中文意译（支持网易云、QQ 音乐与 B 站）",
                  checked = prefs.showTranslation,
                  onCheckedChange = sessionStore::setShowTranslation,
                )
                ToggleRow(
                  title = "默认显示罗马音",
                  subtitle = "在日文/韩文歌词上方显示罗马音读音（支持网易云、QQ 音乐与 B 站）",
                  checked = prefs.showRoman,
                  onCheckedChange = sessionStore::setShowRoman,
                )
              }
            }

            item {
              val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
              androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
                val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
                  if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) protectionRefreshTick++
                }
                lifecycleOwner.lifecycle.addObserver(obs)
                onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
              }
              val protectionStatus = remember(context, protectionRefreshTick) {
                com.cloudy.player.player.inspectBackgroundProtection(context)
              }
              val protectionRef = remember { com.cloudy.player.ui.visual.BoundsRef() }
              SettingsGroupCard(title = "后台播放与外部设备") {
                ToggleRow(
                  title = "蓝牙及线控设备控制",
                  subtitle = "允许蓝牙耳机与线控进行播放/暂停及切歌（线控单击播停、双击下一首、三击上一首）",
                  checked = prefs.externalMediaControl,
                  onCheckedChange = { on -> sessionStore.updatePreferences { it.copy(externalMediaControl = on) } },
                )
                HorizontalDivider()
                ToggleRow(
                  title = "允许与其他应用同时播放",
                  subtitle = "开启后不再因其他应用抢占音频焦点而自动暂停，可与游戏、视频或导航同时播放",
                  checked = prefs.allowSimultaneousPlayback,
                  onCheckedChange = { on -> sessionStore.updatePreferences { it.copy(allowSimultaneousPlayback = on) } },
                )
                HorizontalDivider()
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { protectionRef.rect = it.boundsInWindow() }
                    .clickable {
                      protectionAnchor = protectionRef.rect
                      showProtectionDialog = true
                    }
                    .padding(vertical = 4.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                      text = "后台播放保护配置",
                      style = MaterialTheme.typography.bodyMedium,
                      fontWeight = FontWeight.Medium,
                    )
                    Text(
                      text = "核心系统项已就绪 ${protectionStatus.readyCoreCount}/3 · 忽略电池优化、启动管理、休眠联网与任务加锁",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  MochiButton(
                    onClick = {
                      protectionAnchor = protectionRef.rect
                      showProtectionDialog = true
                    },
                    style = MochiButtonStyle.Tonal,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                  ) {
                    Text("去配置")
                  }
                }
                HorizontalDivider()
                Text(
                  text = "播放记忆已开启：关闭应用后自动保留当前播放列表、歌曲、播放模式与精确进度，下次打开可直接续播。",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }

          2 -> {
            // === 首页与导航（参考 Cloudy home_custom.go & side_custom.go）===
            item {
              SettingsGroupCard(
                title = "首页台历",
                actionLabel = "恢复默认",
                onAction = sessionStore::resetDeckCustomization,
              ) {
                ToggleRow(
                  title = "显示首页台历",
                  subtitle = "关闭后发现页直接从下方内容模块开始",
                  checked = prefs.showCalendarDeck,
                  onCheckedChange = { on -> sessionStore.updatePreferences { it.copy(showCalendarDeck = on) } },
                )

                if (prefs.showCalendarDeck) {
                  val allPages = prefs.normalizedDeckOrder()
                  val deckOrder = allPages.filter { multiConfig?.includes(it) != false }
                  val visibleCount = deckOrder.count { it !in prefs.deckHidden }
                  deckOrder.forEachIndexed { idx, page ->
                    val shown = page !in prefs.deckHidden
                    ReorderableItemRow(
                      label = page.label,
                      subtitle = if (shown) "台历卡片 · 第 ${idx + 1} 位" else "已隐藏",
                      shown = shown,
                      canHide = !(shown && visibleCount <= 1),
                      canMoveUp = idx > 0,
                      canMoveDown = idx < deckOrder.lastIndex,
                      onMoveUp = { sessionStore.moveDeckPage(page, allPages.indexOf(deckOrder[idx -1]) - allPages.indexOf(page)) },
                      onMoveDown = { sessionStore.moveDeckPage(page, allPages.indexOf(deckOrder[idx +1]) - allPages.indexOf(page)) },
                      onToggleShown = { sessionStore.toggleDeckPage(page, !shown) },
                    )
                  }
                }
              }
            }

            item {
              SettingsGroupCard(
                title = "发现页模块",
                actionLabel = "恢复默认",
                onAction = sessionStore::resetHomeCustomization,
              ) {
                Text(
                  text = "调整下方模块的显示顺序，或隐藏不需要的板块（至少保留 1 个）",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val allSections = prefs.normalizedHomeOrder()
                val homeOrder = allSections.filter { multiConfig?.includes(it) != false }
                val visibleCount = homeOrder.count { it !in prefs.homeSectionHidden }
                homeOrder.forEachIndexed { idx, section ->
                  val shown = section !in prefs.homeSectionHidden
                  ReorderableItemRow(
                    label = section.label,
                    subtitle = if (shown) section.desc else "已隐藏",
                    shown = shown,
                    canHide = !(shown && visibleCount <= 1),
                    canMoveUp = idx > 0,
                    canMoveDown = idx < homeOrder.lastIndex,
                    onMoveUp = { sessionStore.moveHomeSection(section, allSections.indexOf(homeOrder[idx -1]) - allSections.indexOf(section)) },
                    onMoveDown = { sessionStore.moveHomeSection(section, allSections.indexOf(homeOrder[idx +1]) - allSections.indexOf(section)) },
                    onToggleShown = { sessionStore.toggleHomeSection(section, !shown) },
                  )
                }
              }
            }

            item {
              SettingsGroupCard(
                title = "导航与我的页入口",
                actionLabel = "恢复默认",
                onAction = sessionStore::resetLibraryCustomization,
              ) {
                SegmentedRow(
                  label = "启动默认页面",
                  options = StartTab.entries.map { it.label },
                  selectedIndex = StartTab.entries.indexOf(prefs.startTab),
                  onSelect = { idx -> sessionStore.updatePreferences { it.copy(startTab = StartTab.entries[idx]) } },
                )
                HorizontalDivider()
                Text(
                  text = "自定义「我的」页快捷入口与歌单分组的顺序、显隐与默认折叠状态",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val libOrder = prefs.normalizedLibraryOrder()
                val visibleCount = prefs.visibleLibraryEntries().size
                libOrder.forEachIndexed { idx, entry ->
                  val shown = entry !in prefs.libraryEntryHidden
                  val folded = entry in prefs.foldedLibraryGroups
                  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ReorderableItemRow(
                      label = entry.label,
                      subtitle = when {
                        !shown -> "已隐藏"
                        entry.isGroup -> "歌单分组"
                        else -> "快捷入口"
                      },
                      shown = shown,
                      canHide = !(shown && visibleCount <= 1),
                      canMoveUp = idx > 0,
                      canMoveDown = idx < libOrder.lastIndex,
                      onMoveUp = { sessionStore.moveLibraryEntry(entry, -1) },
                      onMoveDown = { sessionStore.moveLibraryEntry(entry, +1) },
                      onToggleShown = { sessionStore.toggleLibraryEntry(entry, !shown) },
                    )
                    if (entry.isGroup && shown) {
                      Row(
                        modifier = Modifier
                          .fillMaxWidth()
                          .padding(start = 12.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                      ) {
                        Text(
                          text = "进入「我的」时默认收起",
                          style = MaterialTheme.typography.bodySmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        MochiSwitch(
                          checked = folded,
                          onCheckedChange = { sessionStore.toggleLibraryGroupFolded(entry, it) },
                          colors = MochiSwitchDefaults.colors(checkedTrack = MaterialTheme.colorScheme.primary),
                        )
                      }
                    }
                  }
                }
              }
            }
          }

          4 -> item { StorageSettings(prefs, sessionStore) }
          else -> {
            // === 多平台账号与多音源管理 ===
            item {
              SettingsGroupCard(title = "多平台账号管理") {
                Text(
                  text = "下方可管理音源插件。停用平台会隐藏相关内容并保留本机登录。",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (multiConfig?.isEnabled(MusicPlatform.NETEASE) != false) {
                PlatformAccountRow(
                  platform = MusicPlatform.NETEASE,
                  nickname = profile?.nickname,
                  detail = profile?.let { "UID: ${it.userId}" } ?: "支持验证码 / 密码 / 扫码",
                  avatarUrl = profile?.avatarUrl.orEmpty(),
                  onLogin = { onOpenLogin(MusicPlatform.NETEASE) },
                  onLogout = { onLogout(MusicPlatform.NETEASE) },
                )

                val scrobbleEnabled = profile != null && prefs.scrobbleUserId == profile.userId
                ToggleRow(
                  title = "网易云上报听歌记录",
                  subtitle = if (profile == null) "登录网易云后可开启，仅上报网易云在线歌曲"
                    else "按 Windows 客户端格式发送播放记录和实听时长",
                  checked = scrobbleEnabled,
                ) { on ->
                  if (profile == null) onOpenLogin(MusicPlatform.NETEASE)
                  else sessionStore.updatePreferences { it.copy(scrobbleUserId = if (on) profile.userId else null) }
                }
                if (scrobbleEnabled) {
                  Text(
                    reportStatus.ifEmpty { "等待播放网易云在线歌曲" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }

                HorizontalDivider()

                }
                if (multiConfig?.isEnabled(MusicPlatform.QQ) != false) {
                PlatformAccountRow(
                  platform = MusicPlatform.QQ,
                  nickname = qqAccount?.nickname,
                  detail = qqAccount?.let {
                    "ID: ${it.accountId}" + if (it.loginChannel.isNotBlank()) " · ${it.loginChannel}" else ""
                  } ?: "支持手机验证码 / 密码 / QQ 或微信扫码",
                  avatarUrl = qqAccount?.avatarUrl.orEmpty(),
                  onLogin = { onOpenLogin(MusicPlatform.QQ) },
                  onDiagnose = if (qqAccount != null && qqApi != null) ({
                    scope.launch {
                      diagnoseMsg = "正在校验 QQ 音乐登录态..."
                      diagnoseMsg = runCatching { qqApi.diagnoseStatus() }.getOrElse { "QQ 状态诊断失败：${it.message}" }
                    }
                  }) else null,
                  onLogout = { onLogout(MusicPlatform.QQ) },
                )

                val qqScrobbleOn = qqAccount != null && prefs.qqScrobbleEnabled
                ToggleRow(
                  title = "QQ 音乐上报听歌记录",
                  subtitle = if (qqAccount == null) "登录 QQ 音乐后可开启，通过播放计数与时长信标上报"
                    else "切歌时通过 y.qq.com 播放计数与时长信标上报实听时长",
                  checked = qqScrobbleOn,
                ) { on ->
                  if (qqAccount == null) onOpenLogin(MusicPlatform.QQ)
                  else sessionStore.updatePreferences { it.copy(qqScrobbleEnabled = on) }
                }
                if (qqScrobbleOn) {
                  Text(
                    qqReportStatus.ifEmpty { "等待播放 QQ 音乐在线歌曲" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                }

                HorizontalDivider()

                if (multiConfig?.isEnabled(MusicPlatform.BILIBILI) != false)
                PlatformAccountRow(
                  platform = MusicPlatform.BILIBILI,
                  nickname = biliAccount?.nickname,
                  detail = biliAccount?.let {
                    "UID: ${it.accountId}" + if (it.loginChannel.isNotBlank()) " · ${it.loginChannel}" else ""
                  } ?: "支持 B 站 App 授权 / 验证码 / 密码",
                  avatarUrl = biliAccount?.avatarUrl.orEmpty(),
                  onLogin = { onOpenLogin(MusicPlatform.BILIBILI) },
                  onDiagnose = if (biliAccount != null && bilibiliApi != null) ({
                    scope.launch {
                      diagnoseMsg = "正在校验哔哩哔哩登录态..."
                      diagnoseMsg = runCatching { bilibiliApi.diagnoseStatus() }.getOrElse { "B 站状态诊断失败：${it.message}" }
                    }
                  }) else null,
                  onLogout = { onLogout(MusicPlatform.BILIBILI) },
                )

                diagnoseMsg?.let { msg ->
                  Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth(),
                  ) {
                    Text(
                      text = msg,
                      style = MaterialTheme.typography.bodySmall,
                      modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                  }
                }
              }
            }

            if (multiAccountStore != null && multiConfig != null) {
              item {
                SettingsGroupCard(title = "音源插件 · 至少启用一个平台") {
                  com.cloudy.player.ui.catalog.LocalCatalog.current.app.multiSource.plugins.forEach { plugin ->
                    ToggleRow(
                      title = plugin.title,
                      subtitle = plugin.description,
                      checked = multiConfig.isEnabled(plugin.platform),
                      onCheckedChange = { multiAccountStore.togglePlatformEnabled(plugin.platform, it) },
                    )
                  }
                  HorizontalDivider()
                  ToggleRow(
                    title = "聚合搜索智能去重",
                    subtitle = "在「全部」搜索结果中按歌名、歌手与时长合并跨平台重复歌曲",
                    checked = multiConfig.mergeSearchDuplicates,
                    onCheckedChange = { on -> multiAccountStore.updateConfig { it.copy(mergeSearchDuplicates = on) } },
                  )
                  ToggleRow(
                    title = "跨源自动补全播放",
                    subtitle = "网易云和 B 站取流失败时尝试其他已启用平台，QQ 歌曲仅使用 QQ 音源",
                    checked = multiConfig.crossSourceFallback,
                    onCheckedChange = { on -> multiAccountStore.updateConfig { it.copy(crossSourceFallback = on) } },
                  )
                }
              }
            }

            item {
              SettingsGroupCard(title = "分音源音质偏好") {
                if (multiConfig?.isEnabled(MusicPlatform.NETEASE) != false) SegmentedRow(
                  label = "网易云音乐音质",
                  options = AudioQuality.entries.map { it.label.substringBefore(" ") },
                  selectedIndex = AudioQuality.entries.indexOf(prefs.audioQuality).coerceAtLeast(0),
                  onSelect = { idx -> sessionStore.setAudioQuality(AudioQuality.entries[idx]) },
                )
                if (multiAccountStore != null && multiConfig != null) {
                  if (multiConfig.isEnabled(MusicPlatform.QQ)) SegmentedRow(
                    label = "QQ 音乐音质",
                    options = AudioQuality.entries.map { it.label.substringBefore(" ") },
                    selectedIndex = AudioQuality.entries.indexOf(multiConfig.qqQuality).coerceAtLeast(0),
                    onSelect = { idx -> multiAccountStore.updateConfig { it.copy(qqQuality = AudioQuality.entries[idx]) } },
                  )
                  val biliQualities = listOf(AudioQuality.STANDARD, AudioQuality.EXHIGH, AudioQuality.LOSSLESS)
                  if (multiConfig.isEnabled(MusicPlatform.BILIBILI)) SegmentedRow(
                    label = "哔哩哔哩音质",
                    options = listOf("64K", "192K", "无损"),
                    selectedIndex = biliQualities.indexOf(multiConfig.bilibiliQuality).coerceAtLeast(1),
                    onSelect = { idx -> multiAccountStore.updateConfig { it.copy(bilibiliQuality = biliQualities[idx]) } },
                  )
                }
              }
            }
          }
        }
        item(key = "settings_app_version_footer") {
          Text(
            text = appVersionLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            textAlign = TextAlign.Center,
            modifier = Modifier
              .fillMaxWidth()
              .padding(top = 6.dp, bottom = 4.dp),
          )
        }
      }
    }
  }

  BackgroundProtectionDialog(
    visible = showProtectionDialog,
    anchorBounds = protectionAnchor,
    onDismiss = {
      showProtectionDialog = false
      protectionRefreshTick++
    },
  )
}

@Composable
private fun NowPlayingLivePreviewCard(
  prefs: AppPreferences,
  coverPalette: List<Color>,
) {
  val lyricFont = remember(
    prefs.lyricFontFollowUi,
    prefs.uiFont,
    prefs.lyricFont,
    prefs.customUiFontPath,
    prefs.customLyricFontPath,
  ) {
    resolveFontFamily(prefs.effectiveLyricFont, prefs.effectiveLyricCustomFontPath)
  }
  val align = if (prefs.lyricAlign == LyricAlign.CENTER) TextAlign.Center else TextAlign.Start
  val sizes = com.cloudy.player.ui.nowplaying.resolveLyricFontSizes(prefs)
  val scale = prefs.lyricFontScale.coerceIn(0.75f, 1.50f)
  val glowColor = coverPalette.getOrNull(1) ?: MaterialTheme.colorScheme.primary

  Box(
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(min = 156.dp)
      .clip(RoundedCornerShape(20.dp))
      .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(20.dp)),
  ) {
    CloudyBackdrop(
      palette = coverPalette,
      sceneCover = prefs.sceneCover,
      mode = prefs.backdropMode,
      isPlaying = true,
      powerSaver = prefs.powerSaver,
      motionLevel = prefs.motionLevel,
      interactive = false,
      modifier = Modifier.matchParentSize(),
    )
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(18.dp),
      verticalArrangement = Arrangement.Center,
    ) {
      if (prefs.showRoman) {
        Text(
          text = "Kaze ga kumo o nuke, kono senritsu o terasu",
          style = TextStyle(
            fontFamily = lyricFont,
            fontSize = sizes.romanSp.coerceAtMost(24f).sp,
            lineHeight = (sizes.romanSp.coerceAtMost(24f) * 1.35f).sp,
            color = Color.White.copy(alpha = 0.72f),
            textAlign = align,
          ),
          modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(3.dp))
      }
      Text(
        text = "风穿过云端，照亮此刻旋律",
        style = TextStyle(
          fontFamily = lyricFont,
          fontSize = (20f * scale.coerceAtMost(1.25f)).sp,
          fontWeight = FontWeight.Bold,
          color = Color.White,
          textAlign = align,
          shadow = if (prefs.npGlow && !prefs.powerSaver) {
            Shadow(glowColor.copy(alpha = 0.5f * prefs.glowLevel), Offset.Zero, 16f * prefs.glowLevel)
          } else null,
        ),
        modifier = Modifier.fillMaxWidth(),
      )
      if (prefs.showTranslation) {
        Spacer(Modifier.height(4.dp))
        Text(
          text = "Through the clouds, illuminating the melody",
          style = TextStyle(
            fontFamily = lyricFont,
            fontSize = sizes.translationActiveSp.coerceAtMost(26f).sp,
            lineHeight = (sizes.translationActiveSp.coerceAtMost(26f) * 1.35f).sp,
            color = Color.White.copy(alpha = 0.80f),
            textAlign = align,
          ),
          modifier = Modifier.fillMaxWidth(),
        )
      }
      Spacer(Modifier.height(8.dp))
      Text(
        text = "下一句歌词将随节奏柔和浮现",
        style = TextStyle(
          fontFamily = lyricFont,
          fontSize = (14f * scale.coerceAtMost(1.2f)).sp,
          color = Color.White.copy(alpha = 0.42f),
          textAlign = align,
        ),
        modifier = Modifier.fillMaxWidth(),
      )
    }
  }
}

@Composable
private fun MaterialThumbCanvas(preset: MaterialPreset, tint: Color, dark: Boolean) {
  Canvas(
    modifier = Modifier
      .fillMaxWidth()
      .height(50.dp)
      .clip(RoundedCornerShape(9.dp)),
  ) {
    val base = if (dark) Color(0xFF282B33) else Color(0xFFECEEF3)
    val main = when (preset) {
      MaterialPreset.FLAT -> base
      MaterialPreset.COVER -> lerp(base, tint, 0.24f)
      MaterialPreset.LIQUID_GLASS -> lerp(base, tint, 0.42f)
    }
    val side = lerp(main, if (dark) Color.White else tint, 0.14f)
    drawRect(color = main)
    drawRect(color = side, size = Size(size.width * 0.30f, size.height))
    val barColor = when (preset) {
      MaterialPreset.FLAT -> if (dark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)
      MaterialPreset.COVER -> Color.White.copy(alpha = if (dark) 0.20f else 0.72f)
      MaterialPreset.LIQUID_GLASS -> Color.White.copy(alpha = 0.34f)
    }
    val pillLeft = size.width * 0.36f
    val pillTop = size.height - 15.dp.toPx()
    val pillSize = Size(size.width * 0.56f, 10.dp.toPx())
    drawRoundRect(
      color = barColor,
      topLeft = Offset(pillLeft, pillTop),
      size = pillSize,
      cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
    )
    if (preset == MaterialPreset.LIQUID_GLASS) {
      drawRoundRect(
        color = Color.White.copy(alpha = 0.75f),
        topLeft = Offset(pillLeft, pillTop),
        size = pillSize,
        cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
        style = Stroke(width = 1.dp.toPx()),
      )
    }
  }
}

@Composable
private fun FontChoiceBlock(
  title: String,
  selected: FontChoice,
  customLabel: String,
  onSelect: (FontChoice) -> Unit,
  onImportCustom: () -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    val builtIns = listOf(FontChoice.SYSTEM, FontChoice.WENKAI, FontChoice.SERIF, FontChoice.MONOSPACE)
    val families = builtIns.map { resolveFontFamily(it) }
    CompactTabs(builtIns.map { it.label }, builtIns.indexOf(selected), Modifier.fillMaxWidth(),
      place = GlassPlace.DIALOG, fontFor = { families[it] }) { onSelect(builtIns[it]) }
    MochiButton(
      onClick = onImportCustom,
      modifier = Modifier.fillMaxWidth(),
      style = MochiButtonStyle.Outlined,
    ) {
      Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(6.dp))
      Text(
        text = if (selected == FontChoice.CUSTOM && customLabel.isNotBlank()) {
          "当前导入字体：$customLabel（点击更换）"
        } else {
          "导入本地字体文件（.ttf / .otf）"
        },
      )
    }
  }
}

@Composable
private fun SettingsGroupCard(
  title: String,
  actionLabel: String? = null,
  onAction: (() -> Unit)? = null,
  content: @Composable () -> Unit,
) {
  Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 15.dp), verticalAlignment = Alignment.CenterVertically) {
      Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface.copy(.66f))
      if (actionLabel != null && onAction != null) Text(actionLabel, Modifier.clickable(onClick = onAction).padding(4.dp),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    }
    SettingsSurface {
      Column(Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }
  }
}

@Composable
internal fun SettingsSurface(content: @Composable () -> Unit) {
  val fill = if (LocalGlassStyle.current.dark) Color(0xFF212126) else Color.White
  Box(Modifier.fillMaxWidth().clip(MochiRoundedRectangle(22.dp)).background(fill)) { content() }
}

@Composable
private fun SegmentedRow(
  label: String,
  options: List<String>,
  selectedIndex: Int,
  onSelect: (Int) -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    CompactTabs(options, selectedIndex, Modifier.fillMaxWidth(), place = GlassPlace.DIALOG, onSelect = onSelect)
  }
}

@Composable
private fun ToggleRow(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
      if (subtitle.isNotBlank()) {
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    Spacer(Modifier.width(12.dp))
    MochiSwitch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      colors = MochiSwitchDefaults.colors(checkedTrack = MaterialTheme.colorScheme.primary),
    )
  }
}

@Composable
private fun SliderRow(
  title: String,
  valueLabel: String,
  value: Float,
  range: ClosedFloatingPointRange<Float>,
  onValueChangeFinished: (() -> Unit)? = null,
  onValueChange: (Float) -> Unit,
) {
  Column {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
      Text(valueLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    }
    MochiSlider(
      value = value.coerceIn(range.start, range.endInclusive),
      onValueChange = onValueChange,
      valueRange = range,
      onValueChangeFinished = onValueChangeFinished,
      modifier = Modifier.fillMaxWidth(),
    )
  }
}

@Composable
private fun ReorderableItemRow(
  label: String,
  subtitle: String,
  shown: Boolean,
  canHide: Boolean,
  canMoveUp: Boolean,
  canMoveDown: Boolean,
  onMoveUp: () -> Unit,
  onMoveDown: () -> Unit,
  onToggleShown: () -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (shown) 0.62f else 0.28f),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = label,
          style = MaterialTheme.typography.bodyMedium,
          fontWeight = FontWeight.SemiBold,
          color = if (shown) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      MochiIconButton(onClick = onMoveUp, enabled = canMoveUp, size = 34.dp, style = MochiButtonStyle.Text) {
        Icon(Icons.Rounded.ArrowUpward, contentDescription = "上移", modifier = Modifier.size(18.dp))
      }
      MochiIconButton(onClick = onMoveDown, enabled = canMoveDown, size = 34.dp, style = MochiButtonStyle.Text) {
        Icon(Icons.Rounded.ArrowDownward, contentDescription = "下移", modifier = Modifier.size(18.dp))
      }
      MochiIconButton(onClick = onToggleShown, enabled = !shown || canHide, size = 34.dp, style = MochiButtonStyle.Text) {
        Icon(
          imageVector = if (shown) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
          contentDescription = if (shown) "隐藏" else "显示",
          tint = if (shown) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(18.dp),
        )
      }
    }
  }
}

@Composable
private fun PlatformAccountRow(
  platform: MusicPlatform,
  nickname: String?,
  detail: String,
  avatarUrl: String,
  onLogin: () -> Unit,
  onLogout: () -> Unit,
  onDiagnose: (() -> Unit)? = null,
) {
  val signedIn = !nickname.isNullOrBlank()
  val brand = Color(platform.brandColor)
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Box(
      modifier = Modifier
        .size(40.dp)
        .clip(CircleShape)
        .background(brand.copy(alpha = 0.16f)),
      contentAlignment = Alignment.Center,
    ) {
      if (signedIn && avatarUrl.isNotBlank()) {
        AsyncImage(
          model = avatarUrl,
          contentDescription = nickname,
          contentScale = ContentScale.Crop,
          modifier = Modifier.matchParentSize(),
        )
      } else {
        Text(
          text = platform.shortName.take(1),
          color = brand,
          fontWeight = FontWeight.Bold,
          style = MaterialTheme.typography.titleSmall,
        )
      }
    }
    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          text = if (signedIn) nickname.orEmpty() else "未登录${platform.displayName}",
          style = MaterialTheme.typography.bodyLarge,
          fontWeight = FontWeight.SemiBold,
          maxLines = 1,
          overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f, fill = false),
        )
        Surface(
          shape = RoundedCornerShape(4.dp),
          color = brand.copy(alpha = 0.14f),
        ) {
          Text(
            text = platform.shortName,
            color = brand,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
          )
        }
      }
      Text(
        text = detail,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    if (signedIn) {
      if (onDiagnose != null) {
        MochiButton(onClick = onDiagnose, style = MochiButtonStyle.Text, contentPadding = PaddingValues(horizontal = 8.dp)) {
          Text("诊断")
        }
      }
      MochiButton(onClick = onLogout, style = MochiButtonStyle.Text, contentPadding = PaddingValues(horizontal = 8.dp)) {
        Text("退出")
      }
    } else {
      MochiButton(onClick = onLogin, style = MochiButtonStyle.Tonal, contentPadding = PaddingValues(horizontal = 12.dp)) {
        Text("登录")
      }
    }
  }
}
