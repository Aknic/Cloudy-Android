# Cloudy Android 界面细节、百科页与页面动效优化修改说明

**修改日期**：2026-12-17  
**修改基线**：在 Codex 上一轮修改（玻璃材质、`EdgeBar`、`PageMotion`、台历与播放页多标签）基础上继续迭代优化  
**参考素材**：用户上传的 4 张对比/参考图、参考录屏 `Desktop 2026.12.17 - 11.15.17.01.mp4` 及上游 PC 仓库 `nya-owo/cloudy`（`.reference/cloudy/internal/`）

---

## 一、修改总览

| 序号 | 需求模块 | 核心改动 | 涉及主要文件 |
|---|---|---|---|
| 1 | 首页顶栏、底部渐隐导航栏与半透明播放栏 | 移除顶栏右上角胶囊玻璃并缩小图标比例；将底部渐隐升级为 12 段余弦缓动渐隐且仅作用于导航区；滚动内容完整穿透至悬浮播放栏后方并接入实时页面玻璃采样 | `HomeScreen.kt`、`LibraryScreen.kt`、`SearchScreen.kt`、`EdgeBar.kt`、`BarGlass.kt`、`GlassSurface.kt`、`CloudyApp.kt` |
| 2 | 歌单详情操作按键居中均宽布局 | 将原 `FlowRow` 左对齐不等宽按钮重构为 3 等宽等高胶囊按钮行（播放 / 随机 / 评论），并补充点击简介弹出玻璃对话框 | `PlaylistDetailScreen.kt` |
| 3 | 播放页删除「律动」并新增「百科」 | 移除移动端冗余的「律动」标签与律动火花开关；1:1 移植 Cloudy 原版网易云双接口歌曲百科（回忆坐标、歌曲详情、创作信息、获奖成就、乐评、关于艺人、相似歌曲、更多版本、相关歌单） | `SongWiki.kt`、`NeteaseApi.kt`、`WikiPane.kt`、`PlaybackEffects.kt`、`NowPlayingScreen.kt`、`LyricsView.kt`、`SettingsScreen.kt` |
| 4 | 各页面打开与弹出动效重构 | 参考录屏与 Cloudy `motion_kit.go` / `ui_expand.go`，全面升级设置页锚点生长弹出、播放页从迷你播放栏展开与共享封面飞行、页面推入/同级切换轻盈缓动、弹窗双向进退场动效 | `PageMotion.kt`、`CloudyApp.kt`、`LoginDialog.kt`、`PlaylistDetailScreen.kt`、`CalendarDeck.kt` |
| 5 | 单元测试与真机验收 | 补充 `SongWikiParserTest` 与平滑渐隐/动效插值单测；在 MuMu `#1`（Android 15 API 35）覆盖安装并逐屏截屏验证 | `SongWikiParserTest.kt`、`EdgeBarTest.kt` |

---

## 二、逐项详细修改说明

### 1. 首页顶栏按键、自然渐变底部导航栏与半透明穿透悬浮播放栏

#### 1.1 顶栏右上角按键去胶囊化与比例协调
- **修改前问题**：[HomeScreen.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/ui/home/HomeScreen.kt) 与 [LibraryScreen.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/ui/library/LibraryScreen.kt) 右上角将自定义、刷新、设置图标包裹在 `GlassSurface(corner = 24.dp, seamless = true)` 胶囊中，且使用默认的 `48.dp` `IconButton` + `24.dp` 图标，相对左侧 `Cloudy` 标题（`titleLarge`）偏大且突兀。
- **修改内容**：
  - 在 `HomeScreen.kt` 中抽离了无底色背景融合的通用组件 `HeaderActionIcon`，移除外层 `GlassSurface` 胶囊容器，使其像底部导航栏一样自然融于页面背景；
  - 缩小按钮视觉尺寸至 `34.dp` 圆形点击区 + `19.dp` 图标、`2.dp` 间距，色值为 `onSurface.copy(alpha = 0.78f)`，与左侧 `Cloudy` 标题比例协调；
  - 同步应用于 `LibraryScreen.kt` 右上角按钮，并记录按钮窗口坐标（`onGloballyPositioned` -> `boundsInWindow()`），供设置页锚点生长动效使用。

#### 1.2 底部导航栏消除分层与自然渐隐
- **修改前问题**：
  1. [CloudyApp.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/ui/CloudyApp.kt) 使用 `Scaffold(bottomBar = ...)` 并在页面容器上施加 `Modifier.padding(bottom = barHeight)`，导致整个页面在播放栏上方就被硬裁剪，内容完全无法滚动到播放栏后方；
  2. [EdgeBar.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/ui/visual/EdgeBar.kt) 的 `fadePage()` 仅使用 `20.dp` 宽度的 2 节点线性渐变（`Black -> Transparent`），在封面边缘处出现明显断层和硬切边。
- **修改内容**：
  - 在 `EdgeBar.kt` 中新增 `smoothFadeAlpha(t) = 0.5f * (1f - cos(π * t))`（端点导数为 0 的余弦缓动曲线）并生成 **12 段渐变色标**（`smoothFadeStops`）用于 `BlendMode.DstIn` 蒙版，彻底消除渐变分层；
  - 将底部遮罩范围扩大为 `52.dp` 羽化带（`bottomSpan = 52.dp`），并且**仅作用于底部导航栏区域**（`bottom = (navBarHeightDp - 12.dp).coerceAtLeast(0.dp)`），使导航栏文字背后的内容自然消融，而导航栏上方的播放栏区域完全保留原始页面画面；
  - 新增 `LocalBottomContentPadding` CompositionLocal，让各页面（`HomeScreen`、`SearchScreen`、`LibraryScreen`、`PlaylistDetailScreen`）铺满整屏高度的同时通过 `LazyColumn.contentPadding.bottom` 预留底部滚动留白，确保最底部的曲目既能滚动到播放栏后方透出，也能完整滑出便于点击。

#### 1.3 半透明悬浮播放栏实时透出下方内容
- **修改前问题**：`MiniPlayerBar` 此前传入的玻璃采样源为 `background`（仅录制了纯壁纸 `GlassBackdrop`），加之主内容被 `padding(bottom = barHeight)` 裁切，因此播放栏背后无法看到下方歌单封面与歌曲行。
- **修改内容**：
  - 在 `CloudyApp.kt` 中新增 `pageScene = rememberGlassSource(hasText = true)`，将「壁纸 + 全高滚动页面」整体录制成单向采样层，并将 `source = pageScene` 传给悬浮的 `MiniPlayerBar`；
  - 在 [BarGlass.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/ui/visual/BarGlass.kt) 中针对 `bar && dense`（采样真实滚动图文）微调高斯模糊半径为 `density * (5.5f + 7.5f * (1f - clarity))`（默认透明度下约 `8.5dp` 柔焦），同时保留胶囊边缘 AGSL 液态玻璃折射透镜；
  - 在 [GlassSurface.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/ui/visual/GlassSurface.kt) 中为 `GlassPlace.BAR` 调整了 `veil`（浅色 `0.38f` / 深色 `0.30f`）与纯色降级半透明度（`alpha = 0.84f`），既清晰透出下方滚动的专辑封面与歌曲文字（参考图 4 效果），又保证前景歌名与控制图标清晰易读。

---

### 2. 歌单详情页 3 个操作按键居中、大小一致

- **修改文件**：[PlaylistDetailScreen.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/ui/playlist/PlaylistDetailScreen.kt)
- **修改前问题**：原有 `FlowRow` 排布导致「播放」「随机播放」「评论」三个按钮宽度各异、靠左对齐，在窄屏下容易折行。
- **修改内容**：
  - 参照图 2，新增统一风格的胶囊按钮组件 `PlaylistActionPill`，统一高度 `44.dp`、全圆角 `CircleShape`、`18.dp` 图标 + `6.dp` 间距 + `13.5.sp` 半粗体单行居中排版；
  - 使用全宽 `Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp))`，三个按键均分配 `Modifier.weight(1f)`，实现**严格居中、等宽等高、视觉对齐**：
    1. **播放**（`Icons.Rounded.PlayArrow`，主强调色填充）；
    2. **随机**（`Icons.Rounded.Shuffle`，柔和半透明底色）；
    3. **评论**（`Icons.Rounded.ChatBubbleOutline`，有评论数时显示如 `评论 41`，柔和半透明底色）；
  - 歌单简介改为点击弹出带双向动效的 `CloudyGrowDialog` 玻璃弹窗（`歌单简介`），呼应参考录屏 `00:30` 的交互体验。

---

### 3. 删除播放页「律动」页面，新增「百科」页面

#### 3.1 删除「律动」页面与相关开关
- [PlaybackEffects.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/ui/nowplaying/PlaybackEffects.kt)：将播放页顶部 5 栏由 `["歌词", "律动", "分析", "封面", "选歌"]` 更新为 **`["歌词", "分析", "封面", "选歌", "百科"]`**，并清理仅用于律动页的 `wordBurst` 绘制函数。
- [LyricsView.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/ui/nowplaying/LyricsView.kt)：移除 `stage` 律动分支、`StagePhrase`（流光 / 云阶 / 倾诉）及火花粒子逻辑，保留纯正流畅的逐字高亮、透视滚筒、翻译/音译切换。
- [SettingsScreen.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/ui/settings/SettingsScreen.kt)：移除播放页设置中的「律动火花」开关（数据模型 `AppPreferences.stageSparks` 保留默认值以保证旧版配置无缝迁移）。
- [NowPlayingScreen.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/ui/nowplaying/NowPlayingScreen.kt)：重排页签索引（`0=歌词`、`1=分析`、`2=封面`、`3=选歌`、`4=百科`），更新黑胶封套显示条件（`pane == 1`）与自动隐藏控件豁免条件（在 `分析`、`选歌`、`百科` 页面保持控件常显不自动收起）。

#### 3.2 完整移植 Cloudy 歌曲「百科」接口与界面（参考图 3）
- **数据模型与解析器**（新增 [SongWiki.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/data/netease/SongWiki.kt)）：1:1 移植原版 `internal/netease/songwiki.go` 与 `songwiki_info.go` 的 `SongWikiParser.parse(blockJson, infoJson)`。
- **并发双接口拉取**（[NeteaseApi.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/data/netease/NeteaseApi.kt) 新增 `getSongWiki(songId)`）：并发请求：
  1. EAPI `/api/song/play/about/block/page`（音乐百科：回忆坐标、乐评、带封面的相似歌曲与相关歌单、基础属性）；
  2. EAPI `/api/link/page/parent/relation/construct/info`（歌曲百科：专辑信息、曲风/语种/发行时间/发行版本/BPM 等完整属性、创作故事、按角色去重合并的作词/作曲/编曲人员、艺人头像/身份标签/简介、更多版本）；
  任一接口成功即可展示并做结构化合并。
- **百科页面 UI**（新增 [WikiPane.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/ui/nowplaying/WikiPane.kt)）：严格参照图 3 视觉层级，在播放页动态背景上采用半透明白色玻璃卡片排版，支持：
  - **回忆坐标**（2 列半透明卡片展示第一次听与累计播放次数）；
  - **歌曲详情**（专辑封面卡片 + `曲风`/`语种`/`发行时间`/`发行版本`/`BPM`/`影视节目` 胶囊标签流）；
  - **创作信息**（可展开/收起的创作介绍 + 带分割线的角色-人员信息表卡片）；
  - **获奖成就**与**乐评**卡片；
  - **关于艺人**（圆形头像、艺人名、身份标签串如 `歌手 · 作曲 · 编曲`、可展开艺人简介）；
  - **相似歌曲**、**更多版本**（点击直接获取详情并切歌播放）与**相关歌单**（点击自动收起播放页并打开对应歌单）；
  - 本地歌曲提示、加载态、失败重试以及按歌曲 ID 缓存（切回标签无需重复请求）。

---

### 4. 各页面打开与弹出动效重构（参考视频 `Desktop 2026.12.17 - 11.15.17.01.mp4`）

核心动效基础设施统一收口在 [PageMotion.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/ui/visual/PageMotion.kt) 与 [CloudyApp.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/ui/CloudyApp.kt) 中，并遵循 Cloudy 的缓动曲线 `CloudyEase = CubicBezierEasing(0.22f, 0.8f, 0.24f, 1f)` 与动效档位（完整 / 精简 / 关闭 / 省电）：

1. **设置页锚点生长弹出（`GrowPanelOverlay`）**：
   - 参考视频 `00:09–00:13` 与 `00:32–00:40`（对应 Cloudy `flyPanel`）；
   - 将设置页从原先的横向滑动移出，改为独立覆盖层；打开时从被点击按钮（右上角设置齿轮、自定义首页图标或台历编辑书签）的屏幕坐标与尺寸以弹簧物理（`dampingRatio = 0.82f, stiffness = 420f`）放大展开、圆角由 `26.dp` 过渡到 `0.dp`，内部内容延迟柔和显现、背景同步压暗；关闭时无回弹平滑缩回原按钮位置（`245ms`）。
2. **播放页从迷你播放栏展开与共享封面飞行**：
   - 参考视频 `00:17–00:24`（对应 Cloudy `flights`）；
   - 实时记录迷你播放栏与其中专辑封面的窗口坐标（`miniBarBounds` / `miniCoverBounds`）以及播放页封面坐标（`npCoverBounds`）；
   - 打开播放页时，容器以 `CloudyEase`（`380ms`）从播放栏位置缩放淡入展开，同时单独绘制一枚共享飞行封面，实时插值位置与尺寸（`lerpRect`）、圆角（圆形唱片 -> `12.dp` 方圆角）并将旋转角度按最短路径回正；收起时反向平滑缩回播放栏并将封面送回缩略图槽位。
3. **歌单详情推入与同级页签切换（升级 `MovingPage`）**：
   - 参考视频 `00:24–00:31`、`00:34–00:38`（对应 Cloudy `pageMotion`）；
   - 废弃原先 100% 全宽左右硬滑与双页重叠滑出；
   - 退场页面统一采用干脆快速的 `110–140ms` 渐隐退出（避免双页重影）；进入歌单采用轻盈短距位移（`+28.dp` + `0.975 -> 1.0` 微缩放入场，`330ms CloudyEase`），返回时反向轻退；同级 Tab（发现/搜索/我的、设置分栏、搜索分栏、播放页内页签）改为克制的 `14.dp` 微移 + 柔和淡入（`250ms`）。
4. **弹窗、菜单与抽屉双向进退场动效（新增 `CloudyGrowDialog` + 升级 `popIn`）**：
   - 参考视频 `00:15–00:16`、`00:30`（对应 Cloudy `dialogProgress`）；
   - 新增支持**进场弹性生长 + 退场收缩淡出**的 `CloudyGrowDialog`（不再在关闭瞬间闪烁消失），应用于 [LoginDialog.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/ui/login/LoginDialog.kt)、[CloudyApp.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/ui/CloudyApp.kt) 的清空待播确认框以及 [PlaylistDetailScreen.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/ui/playlist/PlaylistDetailScreen.kt) 的歌单简介弹窗；
   - `popIn`（用于下拉菜单 `GlassMenu` 与底部抽屉玻璃容器）升级为弹簧曲线（`stiffness = 540f / 430f`）与 `smoothstep` 透明度揭示；底部导航栏高亮胶囊 `CompactTabs` 切换亦升级为弹性滑动。

---

## 三、测试与 MuMu `#1` 实机验证记录

- **单元测试**：新增 [SongWikiParserTest.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/test/kotlin/com/cloudy/player/data/netease/SongWikiParserTest.kt)（双接口合并、属性覆写、创作人员去重、回忆坐标与异常处理）并在 [EdgeBarTest.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/test/kotlin/com/cloudy/player/ui/EdgeBarTest.kt) 补充 `smoothFadeAlpha`、`smoothstep`、`lerpRect` 单测；执行 `.\gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug` 全部通过。
- **MuMu `#1`（Android 15 / API 35，`127.0.0.1:16416`）实机验证**：
  - 首页右上角自定义/刷新/设置按键无胶囊背景、自然融于画面且尺寸与 `Cloudy` 标题协调；
  - 底部导航栏 `发现 / 搜索 / 我的` 上方滚动封面与文字以 12 段余弦曲线平滑消隐，无分层断层；
  - 播放歌曲时悬浮迷你播放栏半透明液态玻璃清晰透出并柔和折射下方歌单行内容，无底部硬遮盖；
  - 歌单详情页「播放」「随机」「评论」三按钮严格居中、等宽等高，点击简介可弹出玻璃弹窗；
  - 播放页顶部标签更新为「歌词 / 分析 / 封面 / 选歌 / 百科」，实测多首在线歌曲均完整渲染回忆坐标、专辑、曲风/语种/发行时间/发行版本/BPM 胶囊、创作信息卡片与关于艺人卡片；
  - 设置页从右上角齿轮平滑放大弹出、播放页从迷你播放栏展开与共享封面衔接运行流畅，全程 `logcat` 无 `AndroidRuntime:E` 与 `CloudyScene:W` 报错。
