# Cloudy Android 基于 Codex 版的迭代开发文档

**文档版本**：v1.0（整理截止日期：2026-12-18）  
**代码基线**：Codex 修改版（`2026-12-17 10:55`，已包含液态玻璃基础、`EdgeBar`、`PageMotion`、台历组件与播放页多标签框架）  
**适用对象**：参与 `com.cloudy.player` 后续开发、Code Review、性能调优与发版验证的 Android 开发者  
**关联文档**：
- 基础环境搭建与整体架构：[development-guide.md](development-guide.md)
- PC / Android 模块映射：[architecture-breakdown.md](architecture-breakdown.md)
- 第一阶段 UI / 百科 / 动效专项记录：[ui-motion-wiki-update-20261217.md](ui-motion-wiki-update-20261217.md)

---

## 目录

1. [迭代全景与里程碑](#1-迭代全景与里程碑)
2. [渲染层级与玻璃采样架构演进](#2-渲染层级与玻璃采样架构演进)
3. [界面细节、歌单操作栏与歌曲「百科」子系统](#3-界面细节歌单操作栏与歌曲百科子系统)
4. [全局动效系统设计（绘制期零重组架构）](#4-全局动效系统设计绘制期零重组架构)
5. [全链路性能与帧率优化专题](#5-全链路性能与帧率优化专题)
6. [应用图标全密度与自适应主题适配](#6-应用图标全密度与自适应主题适配)
7. [R8 Release 工程化、单元测试与真机基准](#7-r8-release-工程化单元测试与真机基准)
8. [全量改动文件索引](#8-全量改动文件索引)
9. [后续开发防回归约定（Do / Don't）](#9-后续开发防回归约定do--dont)

---

## 1. 迭代全景与里程碑

在 Codex 修改版之上，本次连续完成了 **3 个阶段**的系统性重构与工程化收口：

| 阶段 | 核心目标 | 关键交付 | 留档 / 产物 |
|---|---|---|---|
| **阶段一**：UI 细节、百科与动效重构 | 顶栏去胶囊化、自然渐隐底栏、半透明穿透悬浮播放栏、歌单三键均宽居中、删除「律动」并完整移植「百科」、重构全局页面与弹窗动效 | `EdgeBar`、`BarGlass`、`SongWiki`、`WikiPane`、`PageMotion`、`CloudyApp` 等 18 个源码与测试文件 | [ui-motion-wiki-update-20261217.md](ui-motion-wiki-update-20261217.md) |
| **阶段二**：应用桌面图标全密度替换 | 基于 `1024×1024` 品牌图标生成全套 Android 8+ 自适应图标、传统兼容图标与 Android 13+ Monochrome 单色图标 | `mipmap-{mdpi..xxxhdpi}`、`drawable-nodpi`、`mipmap-anydpi-v26` 共 19 个资源文件 | `artifacts/Cloudy-Android-20261217-v6/Cloudy-debug.apk` |
| **阶段三**：全链路流畅度优化与 R8 Release | 消除 20–46Hz 高频重组、动画下沉绘制期、后台预模糊壁纸、按需玻璃采录、AGSL 半分辨率与算法降载、开启 R8 裁剪与资源压缩 | 优化前整包备份 + `PlayerController`、`GlassBackdrop`、`CloudyBackdrop`、`proguard-rules.pro` 等 16 个文件 | 备份：`backups/Cloudy-pre-perf-20261217-1505.zip`<br>推荐包：`artifacts/Cloudy-Android-20261217-v7-perf/Cloudy-release.apk`（15.26 MB） |

> **回滚说明**：阶段三优化前已对完整源码、资源、测试、Gradle 配置与文档执行校验备份，路径为 `backups/Cloudy-pre-perf-20261217-1505.zip`（98 个文件，12.8 MB，SHA-256 `57CA77E4172F0FFEED8417CBF4FF55117BB02FD80BE3BC6CD1DD9ED4A37111AE`）。

---

## 2. 渲染层级与玻璃采样架构演进

### 2.1 Codex 版存在的问题

1. **底部硬裁切与渐变分层**：`CloudyApp` 原先使用 `Scaffold(bottomBar = ...)` 并在内容区添加 `padding(bottom = barHeight)`，导致滚动内容无法滑到悬浮播放栏后方；同时 `EdgeBar.fadePage()` 仅用 `20.dp` 宽度的 2 点线性渐变，在专辑封面边缘形成明显的水平断层。
2. **播放栏无法透出真实内容**：`MiniPlayerBar` 采样源此前绑定在纯壁纸层 `background`，视觉上像不透明遮罩。
3. **多层全屏离屏 FBO 常驻录制**：全屏根容器 `window` 即使在无弹窗、无菜单的日常滑动中也每帧录屏，且 `MovingPage` 存在顶部/底部嵌套双 `Offscreen` 合成层，导致 GPU 带宽和帧耗时居高不下。

### 2.2 改造后的单向按需渲染管线

重构后的渲染与玻璃采录严格保持**单向无环 + 按需激活**（定义于 `CloudyApp.kt`、`BarGlass.kt`、`GlassSurface.kt`）：

```mermaid
flowchart TD
    Root["根容器 Box\n.recordGlass(if needsWindowGlass then window else null)"]
    PageBox["Layer 1+2 容器 Box\n.recordGlass(if needsPageScene then pageScene else null)"]
    Bg["GlassBackdrop\n预模糊72x72封面 + 径向光斑\n.recordGlass(background)"]
    Page["MovingPage (单层 Offscreen fadePage)\n全高滚动页 + LocalBottomContentPadding"]
    Bar["Layer 3: MiniPlayerBar\n采样 pageScene (半透明折射下方图文)"]
    Nav["无边框底栏 CompactTabs\n下方仅对导航区 52dp 余弦羽化消融"]
    Overlay["Layer 4: 覆盖层\nSettings GrowPanelOverlay (复用 background)\nNowPlayingOverlayHost (独立 AGSL 背景)"]
    Dialog["Layer 5: 弹窗 / 菜单 / 评论页\n调用 DemandWindowGlass(true) 激活 window 采录"]

    Root --> PageBox
    PageBox --> Bg
    PageBox --> Page
    Root --> Bar
    Root --> Nav
    Root --> Overlay
    Root --> Dialog
```

关键实现细节：

- **12 段余弦缓动蒙版**（`EdgeBar.kt`）：
  - 新增 `smoothFadeAlpha(t) = 0.5f * (1f - cos(π * t))`，两端导数为 0，配合 `smoothFadeStops(steps = 12)` 通过 `BlendMode.DstIn` 绘制，彻底消除横向色带分层。
  - `bottomSpan = 52.dp`，且仅覆盖底部导航区（`bottomTransparentBand = (navBarHeightDp - 12.dp).coerceAtLeast(0.dp)`），使滚动内容完整穿过悬浮播放栏后方，仅在底部导航文字背后柔和消融。
  - 将顶部与底部渐隐合并到 `MovingPage` 节点的**同一个 `CompositingStrategy.Offscreen` 蒙版**，省去一次全屏离屏 FBO。
- **全高内容区滚动留白**（`EdgeBar.kt`）：通过 `LocalBottomContentPadding` 下发 `navBarHeightDp + miniBarHeightDp + 6.dp`，由 `HomeScreen`、`SearchScreen`、`LibraryScreen`、`PlaylistDetailScreen` 注入到 `LazyColumn.contentPadding.bottom`，保证底部条目既可透出播放栏又能完整滑出点击。
- **半透明悬浮播放栏折射调校**（`BarGlass.kt`、`GlassSurface.kt`）：
  - `MiniPlayerBar` 采样 `pageScene`（`hasText = true`）；
  - `BarGlass.GlassSample` 对 `bar && dense` 采用 `radius = density * (5.5f + 7.5f * (1f - clarity))`（柔焦背景文字同时保留胶囊边缘液态折射）；
  - `GlassSurface` 对 `GlassPlace.BAR` 设定轻盈 `veil`（浅色 `0.38f` / 深色 `0.30f`）与纯色降级透明度 `0.84f`。
- **按需采录开关**（`CloudyApp.kt`、`GlassSurface.kt`）：
  - `needsPageScene = pageScene != null && playback.currentTrack != null && !showNowPlaying && !showSettings`：无播放曲目或已进入播放页/设置页时停止录制主页面；
  - `LocalWindowGlassDemand` + `DemandWindowGlass(active: Boolean)`：引用计数控制根级 `window` 采录，仅在 `showQueue`、`showLogin`、`confirmClear`、`GlassMenu(expanded)`、`CloudyGrowDialog`、`CommentsSheet` 打开时才开启录制，日常列表滚动期间为 `null`（零额外录屏开销）。

---

## 3. 界面细节、歌单操作栏与歌曲「百科」子系统

### 3.1 首页与音乐库顶栏按钮去胶囊化

- **文件**：`HomeScreen.kt`、`LibraryScreen.kt`
- **改动**：
  - 移除右上角自定义、刷新、设置图标外层的 `GlassSurface(corner = 24.dp, seamless = true)` 胶囊底框，封装无底色背景融合组件 `HeaderActionIcon`；
  - 将默认 `48.dp` 按钮 / `24.dp` 图标缩小为 **`34.dp` 圆形点击热区 + `19.dp` 图标、`2.dp` 间距**，前景色为 `onSurface.copy(alpha = 0.78f)`，视觉体量与左侧 `Cloudy` 标题协调一致；
  - 按钮位置写入非状态 `BoundsRef`（见第 4 节），供设置页锚点展开动效使用。

### 3.2 歌单详情页操作栏重构

- **文件**：`PlaylistDetailScreen.kt`
- **改动**：
  - 将原左对齐不等宽 `FlowRow` 按钮替换为全宽 `Row(horizontalArrangement = Arrangement.spacedBy(10.dp))`，内置 3 个 `Modifier.weight(1f)` 的等宽等高胶囊组件 `PlaylistActionPill`（高度 `44.dp`、`CircleShape`、`18.dp` 图标 + `13.5.sp` 半粗体居中文本）：
    1. **播放**（主强调色填充）；
    2. **随机**（柔和半透明底色）；
    3. **评论**（有评论数时显示 `评论 <数>`，柔和半透明底色）；
  - 点击歌单简介不再原地撑开或静态弹框，改为弹出双向动效 `CloudyGrowDialog` 玻璃弹窗展示完整介绍。

### 3.3 播放页移除「律动」，移植双接口歌曲「百科」

#### 3.3.1 删除「律动」相关 UI 与开关
- `PlaybackEffects.kt`：顶部 5 个页签调整为 **`["歌词", "分析", "封面", "选歌", "百科"]`**，删除 `wordBurst` 律动绘制逻辑；
- `LyricsView.kt`：删除 `stage` 律动分支、`StagePhrase` 与火花粒子逻辑，保留逐字高亮、透视滚筒与翻译/音译切换；
- `SettingsScreen.kt`：移除「律动火花」开关（数据模型 `AppPreferences.stageSparks` 字段保留默认值，避免老版本持久化 JSON 反序列化失败）；
- `NowPlayingScreen.kt`：页签索引重排为 `0=歌词`、`1=分析`、`2=封面`、`3=选歌`、`4=百科`；黑胶封套判断改为 `page == 1`；自动隐藏顶栏/底栏（`idle`）仅在 `page == 0 || page == 2` 时生效，浏览分析/选歌/百科时控件常显。

#### 3.3.2 双接口并发拉取与结构化合并
1:1 移植上游 PC 版 Cloudy（`internal/netease/songwiki.go`、`songwiki_info.go`、`ui_wiki.go`）：

```mermaid
sequenceDiagram
    participant UI as WikiPane (tab 4)
    participant API as NeteaseApi.getSongWiki
    participant E1 as EAPI /song/play/about/block/page
    participant E2 as EAPI /link/page/parent/relation/construct/info
    participant Parser as SongWikiParser.parse

    UI->>UI: 检查 wikiCache[track.id]
    alt 未命中缓存
        UI->>API: getSongWiki(songId)
        par 并发拉取双接口
            API->>E1: 音乐百科 (回忆坐标/乐评/带封面相似歌与歌单)
            API->>E2: 歌曲百科 (专辑/曲风/语种/发行/BPM/创作/艺人/版本)
        end
        E1-->>API: blockJson (允许单边失败)
        E2-->>API: infoJson (允许单边失败)
        API->>Parser: parse(blockJson, infoJson)
        Parser-->>UI: SongWiki (按标签覆写 + 角色人员去重合并)
        UI->>UI: 写入 wikiCache[track.id]
    end
```

- **数据层**：新增 `SongWiki.kt`（含 `SongWiki`、`WikiFact`、`WikiCredit`、`WikiArtist`、`WikiSong`、`WikiPlaylist`、`WikiLine`、`WikiReview` 及完整 DTO + `SongWikiParser`）并在 `NeteaseApi.kt` 新增 `getSongWiki(songId: Long)`。
- **展示层**：新增 `WikiPane.kt`，在播放页动态背景上采用半透明白色玻璃卡片排版，完整支持：
  - **回忆坐标**（2 列半透明卡片，展示首次收听与累计播放次数）；
  - **歌曲详情**（专辑行 + `FlowRow` 胶囊标签展示曲风、语种、发行时间、发行版本、BPM、影视节目）；
  - **创作信息**（可展开/收起的创作介绍 + 按角色去重合并的作词/作曲/编曲人员表）；
  - **获奖成就**、**乐评**；
  - **关于艺人**（圆形头像、艺人名、身份标签串、可展开简介）；
  - **相似歌曲**、**更多版本**（点击即查详情并切歌）与**相关歌单**（点击自动收起播放页并跳转歌单）；
  - 本地歌曲空态、加载态、失败重试以及 `NowPlayingScreen` 内的 `wikiCache` 按歌曲 ID 缓存。

---

## 4. 全局动效系统设计（绘制期零重组架构）

核心动效基础设施收口于 `PageMotion.kt` 与 `CloudyApp.kt`，统一采用 Cloudy 缓动曲线 `CloudyEase = CubicBezierEasing(0.22f, 0.8f, 0.24f, 1f)`，并全面尊重 4 档动效设置（`FULL / LITE / OFF` 与 `powerSaver`）。

### 4.1 四类页面与弹窗过渡

| 场景 | 组件 / 入口 | 进场表现 | 退场表现 |
|---|---|---|---|
| **设置页覆盖层** | `GrowPanelOverlay` (`PageMotion.kt`) | 从触发按钮坐标（设置齿轮/自定义首页/台历书签）以弹簧 `dampingRatio = 0.82f, stiffness = 420f` 放大，圆角 `26.dp -> 0.dp`，内容延迟柔和显现，背景遮罩渐暗至 `0.28f` | 无回弹 `245ms CloudyEase` 缩回原按钮坐标 |
| **播放页展开与封面飞行** | `NowPlayingOverlayHost` (`CloudyApp.kt`) | `380ms CloudyEase` 从迷你播放栏位置展开；独立共享飞行封面用 `lerpRect` 插值位置与尺寸、圆角由圆形平滑变为 `12.dp` 方圆角，旋转角沿最短路径回正 | `310ms` 反向收缩回迷你播放栏并将封面送回缩略图槽位 |
| **歌单推入 / 同级页签切换** | `MovingPage` (`PageMotion.kt`) | 歌单详情以短距 `+28.dp` + `0.975 -> 1.0` 微缩放（`330ms`）轻盈入场；同级页签（发现/搜索/我的、设置/搜索/播放页子栏）采用克制 `14.dp` 微移 + `250ms` 淡入 | 旧页 `110–140ms` 干脆淡出，彻底避免 100% 宽度双页滑动重影 |
| **弹窗、菜单与底栏胶囊** | `CloudyGrowDialog`、`popIn`、`CompactTabs` | 弹窗弹簧生长（`stiffness = 500f`）+ 背景遮罩渐暗；菜单/抽屉弹性浮现（`stiffness = 540f / 430f`）；底栏选中胶囊弹性滑移 | 弹窗支持双向退场收缩淡出（`175ms`），不再关闭瞬间闪烁消失；覆盖登录弹窗、清空待播确认框、歌单简介弹窗 |

### 4.2 绘制期零重组实现约定

在第三阶段优化中，上述所有高频率动画均已重构为**纯绘制期（Draw / GraphicsLayer Phase）驱动**：

1. **禁止在组合阶段读 `Animatable.value`**：
   - `NowPlayingOverlayHost` 独立管理 `npProgress: Animatable<Float, ...>`，将其读取严格限制在 `graphicsLayer { ... }` 与 `contentAlphaProvider = { ... }` lambda 内；仅通过 `derivedStateOf` 在起飞/落定两个边界瞬间切换 `npFlyingCover` 布尔值。
   - `GrowPanelOverlay` 与 `CloudyGrowDialog` 只在 `drawBehind`（遮罩透明度）与 `graphicsLayer`（缩放、平移、圆角裁剪 `shape = OverlayRoundedShape`）内读取 `progress.value`，并复用了顶层预分配的圆角 `Shape`，杜绝每帧 `RoundedCornerShape(...)` 对象分配与全树重组。
2. **使用非状态 `BoundsRef` 存储布局坐标**：
   - `PageMotion.kt` 新增 `internal class BoundsRef(var rect: Rect? = null)`，用于 `CloudyApp`、`HomeScreen`、`LibraryScreen`、`CalendarDeck`、`PlaylistDetailScreen` 中保存 `onGloballyPositioned { ref.rect = it.boundsInWindow() }` 锚点坐标，避免布局微调引发无效重组。

---

## 5. 全链路性能与帧率优化专题

针对此前版本在真机与模拟器上帧率偏低、滚动与转场卡顿的问题，阶段三定位并系统消除了 **6 大性能瓶颈**：

| 编号 | 根因定位 | 优化方案 | 涉及文件 | 收益 |
|---|---|---|---|---|
| **P1** | `PlayerController` 每 50ms 拷贝整个 `PlaybackUiState`；`NowPlayingScreen` 顶层收集 `LiveSpectrum.frames`（30–46Hz），导致整棵 UI 树每秒重组 20–46 次 | 拆分独立热流 `PlayerController.positionMs: StateFlow<Long>`，仅 `MiniPlayerProgressBar`、`SeekBar`、`LyricsView`、`ActiveLyricCaption` 叶节点订阅；播放页改用无重组回调 `{ LiveSpectrum.frames.value?.bass ?: 0f }` | `PlayerController.kt`、`CloudyApp.kt`、`NowPlayingScreen.kt`、`LyricsView.kt`、`AnalysisPane.kt` | 播放期间主界面、歌单、设置、百科等页面重组次数降至 **0 次/秒** |
| **P2** | 展开/关闭动画在组合阶段读取 `progress.value`，且每帧分配新 `RoundedCornerShape`、`onGloballyPositioned` 写 `MutableState` | 封装 `NowPlayingOverlayHost`、`BoundsRef`、预分配 `OverlayRoundedShape`，动画读写全部下沉至 `graphicsLayer` / `drawBehind` | `PageMotion.kt`、`CloudyApp.kt`、`HomeScreen.kt`、`LibraryScreen.kt`、`CalendarDeck.kt`、`PlaylistDetailScreen.kt` | 展开设置/播放页/弹窗全程动画阶段 **0 重组** |
| **P3** | `GlassBackdrop` 对全屏 `AsyncImage` 施加实时 GPU `Modifier.blur(28.dp)`，滑动每帧重算全屏大半径高斯模糊 | 在 `Dispatchers.Default` 后台线程对 `72×72` 封面执行一次 3-pass 纯 Kotlin 分离盒式模糊（`fastBoxBlurPixels`，耗时约 1ms）并按封面 URL 缓存，渲染时直接 `Image(..., FilterQuality.Medium)` 贴图 | `GlassBackdrop.kt` | 主界面壁纸每帧 GPU 模糊开销降至 **0** |
| **P4** | 根 `window` 玻璃层常驻录制、播放页/设置页打开时仍录制 `pageScene`、`MovingPage` 双层 `Offscreen` 嵌套、设置页重复挂 `GlassBackdrop`、`TrackRow` 预组合所有行菜单 | 引入 `DemandWindowGlass` 引用计数按需激活 `window`；隐藏主页面时关闭 `pageScene`；合并 `fadePage` 为单层 `Offscreen`；设置页直接 `drawLayer(background.layer)`；`TrackRow` 仅在点击展开时懒组合 `GlassMenu` | `CloudyApp.kt`、`GlassSurface.kt`、`TrackRow.kt`、`PlaylistDetailScreen.kt` | 消除日常滑动期间 **2–3 次全屏离屏 FBO 往返**与列表项冗余节点 |
| **P5** | 播放页默认 `SILK_AGSL` 全分辨率运行且每像素调用 15 次 4 层噪声（60 次 Perlin 评估/像素），并每帧无条件录制 `LocalBackdrop` 离屏层 | 仅分析页开启 `recordForGlass = page == 1`；全屏 AGSL 渲染至 `0.5x` `CompositingStrategy.Offscreen` `GraphicsLayer` 后硬件双线性放大（像素数减少 75%）；`SILK_AGSL` 降为 3 层并用已算扭曲场 `(r - q)` + 相位解析推导高光法线（取消 2 次额外 `sampleField`）；`SMOKE_AGSL` 同步降为 3 层；`animateColorAsState` 下沉绘制期读取 | `CloudyBackdrop.kt`、`NowPlayingScreen.kt` | 默认 `SILK` 动态背景单帧片段着色器总算力下降约 **94%（~16× 加速）** |
| **P6** | 此前仅测试 Debug APK（Compose 无 R8 内联优化与 ART Profile，体积 36.63 MB）且 `release` 未开启压缩 | 配置 `app/proguard-rules.pro`，在 `app/build.gradle.kts` 的 `release` 开启 `isMinifyEnabled = true`、`isShrinkResources = true` 并签名 | `app/build.gradle.kts`、`app/proguard-rules.pro` | 体积降至 **15.26 MB（-58.3%）**，Compose 运行与冷启效率显著提升 |

---

## 6. 应用图标全密度与自适应主题适配

基于用户提供的 `1024×1024` 渐变云朵 C 形品牌图标，补齐了符合 Android 8.0+ 自适应图标规范与 Android 13+ 主题单色图标规范的全套资源：

| 资源类别 | 路径 | 说明 |
|---|---|---|
| 自适应图标声明 | `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`<br>`app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml` | 声明 `<background>`、`<foreground>` 与 `<monochrome>` 三层 |
| 矢量线性渐变背景 | `app/src/main/res/drawable/ic_launcher_background.xml` | `315°` 线性渐变（`#EDEBFB -> #F6E7F2 -> #FFE4EA`），确保任意形状桌面裁切无白边 |
| 自适应前景图 | `app/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher_foreground.png` | 严格留出 `66/108` 安全区边距，避免圆形/圆角矩形遮罩切边 |
| Android 13+ 单色层 | `app/src/main/res/drawable-nodpi/ic_launcher_monochrome.png` | 适配系统 Material You 主题图标取色 |
| 传统 & 圆形兼容图标 | `app/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png`<br>`.../ic_launcher_round.png` | 兼容非自适应启动器与通知/系统设置展示 |

---

## 7. R8 Release 工程化、单元测试与真机基准

### 7.1 R8 / ProGuard 规则设计（`app/proguard-rules.pro`）

为防止 R8 裁剪或重命名导致 `kotlinx.serialization` 运行时解析失败，已显式配置：
- 保留注解与泛型签名元数据：`-keepattributes *Annotation*, InnerClasses, EnclosingMethod, Signature`；
- 保留全部网络与偏好模型包：`com.cloudy.player.data.netease.**` 与 `com.cloudy.player.ui.visual.BackdropMode`（含内部类与生成的 `$$serializer`）；
- 保留 `@SerialName` 字段、`$Companion.serializer(...)` 及 `com.cloudy.player.**` 枚举的 `values()` / `valueOf(String)`。

在 `app/build.gradle.kts` 中，`buildTypes.release` 配置为：
```kotlin
release {
  isMinifyEnabled = true
  isShrinkResources = true
  signingConfig = signingConfigs.getByName("debug")
  proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
}
```
> 提示：正式对外发布前，可将 `signingConfig` 替换为独立发布密钥库（`.jks`）；开发/内测阶段复用 `debug` 签名可直接覆盖已有安装，免卸载保留登录态与本地设置。

### 7.2 构建命令（Windows PowerShell 5.1）

```powershell
# 1. 初始化当前会话环境变量
$env:ANDROID_HOME = "C:\Users\Rien\AppData\Local\Android\Sdk"
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:JAVA_HOME = [Environment]::GetEnvironmentVariable("JAVA_HOME","Machine").TrimEnd('\')
$env:Path = [Environment]::GetEnvironmentVariable("Path","Machine") + ";" + [Environment]::GetEnvironmentVariable("Path","User")

# 2. 运行全部单元测试并编译 Release + Debug APK（首次 R8 构建需在线下载 compose-group-mapping，之后可加 --offline）
.\gradlew.bat --offline :app:testDebugUnitTest :app:assembleRelease :app:assembleDebug --console=plain
```

### 7.3 单元测试全量清单（10 套件 / 44 用例，全部通过）

| 测试套件 | 用例数 | 本轮迭代新增 / 覆盖重点 |
|---|---|---|
| `CustomizationModelsTest` | 5 | 首页模块、主题、材质、字体与持久化模型 |
| `EapiCryptoTest` | 4 | 网易云 EAPI 加解密校验 |
| `SongWikiParserTest` *(新增)* | 2 | 双接口合并、属性覆写、人员去重、回忆坐标与单边异常容错 |
| `LyricParserTest` | 3 | 逐字/双语/音译歌词解析与时间索引 |
| `PlayerFeaturesTest` | 5 | 播放队列、插播下一首、移除、循环模式与 `PlaybackUiState` 兼容性 |
| `DeckAndGlassTest` | 5 | 台历卡组切换与玻璃样式配置 |
| `EdgeBarTest` *(扩充)* | 4 | 栏位共享阈值、`smoothFadeAlpha` 余弦渐隐、`smoothstep`、`lerpRect` |
| `GlassTest` *(扩充)* | 6 | 玻璃透明度/折射迁移、省电旁路及新增 `fastBoxBlurSmoothsStepAndPreservesSolidColor` 模糊单测 |
| `PlaybackMotionTest` | 8 | 播放页动效与静息态逻辑 |
| `CoverPaletteTest` | 2 | 封面取色与色调派生 |

### 7.4 MuMu `#1`（Android 15 / API 35，1080×1920）Release 实测结果

实测包：`artifacts/Cloudy-Android-20261217-v7-perf/Cloudy-release.apk`（15.26 MB，`apksigner verify` v2 通过）：

| 实测场景 | 指标结果 |
|---|---|
| **冷启动耗时** (`am start -W`) | **`268 ms`** |
| **首页快速上下滑动 + 设置页展开/收起** (`dumpsys gfxinfo`) | 渲染 131 帧，掉帧 **1 帧（0.76%）**，P50 **5 ms**，P90/P95 **17 ms**，GPU P99 **1 ms** |
| **播放页实时播放 3 秒**（动态 `SILK` 着色器 + 50ms 进度 + 双语歌词） | 渲染 184 帧（~60 FPS 满帧），掉帧 **0 帧（0.00%）**，P99 **18 ms**，GPU P99 **1 ms** |
| **R8 实时网络与反序列化验证** | 已登录账号首页推荐、音频播放、实时歌曲**百科**（歌曲详情/曲风/语种/发行时间/BPM）均正常渲染 |
| **运行时日志检查** (`logcat`) | `AndroidRuntime:E` **0 条**，`CloudyScene:W` **0 条**，Kotlin 编译 **0 警告** |

---

## 8. 全量改动文件索引

### 8.1 新增文件
- 数据与界面：
  - `app/src/main/kotlin/com/cloudy/player/data/netease/SongWiki.kt` — 双接口歌曲百科模型与 `SongWikiParser`
  - `app/src/main/kotlin/com/cloudy/player/ui/nowplaying/WikiPane.kt` — 播放页「百科」页签 UI
- 工程与测试：
  - `app/proguard-rules.pro` — Release R8 混淆与 `kotlinx.serialization` 保留规则
  - `app/src/test/kotlin/com/cloudy/player/data/netease/SongWikiParserTest.kt` — 百科解析器单元测试
- 图标资源：
  - `app/src/main/res/drawable-nodpi/ic_launcher_monochrome.png` — Android 13+ 单色主题图标
  - `app/src/main/res/mipmap-{mdpi..xxxhdpi}/ic_launcher_foreground.png` 等 18 个多密度前景/圆形/传统与自适应 XML 文件

### 8.2 修改文件
- **播放核心**：
  - `app/src/main/kotlin/com/cloudy/player/player/PlayerController.kt` — 拆分 50ms 独立 `positionMs: StateFlow<Long>`
  - `app/src/main/kotlin/com/cloudy/player/data/netease/NeteaseApi.kt` — 新增 `getSongWiki(songId)` 并发双接口拉取
- **视觉、动效与玻璃基础**：
  - `app/src/main/kotlin/com/cloudy/player/ui/visual/EdgeBar.kt` — 12 段余弦 `smoothFadeAlpha`、`fadePage`、`LocalBottomContentPadding`、弹性 `CompactTabs`
  - `app/src/main/kotlin/com/cloudy/player/ui/visual/BarGlass.kt` — 悬浮播放栏 `bar && dense` 柔焦模糊半径调校
  - `app/src/main/kotlin/com/cloudy/player/ui/visual/GlassSurface.kt` — `GlassPlace.BAR` 半透明参数、`LocalWindowGlassDemand` 与 `DemandWindowGlass`、菜单按需激活
  - `app/src/main/kotlin/com/cloudy/player/ui/visual/GlassBackdrop.kt` — `fastBoxBlurPixels` 后台 `72×72` 预模糊缓存替代全屏实时 `Modifier.blur`
  - `app/src/main/kotlin/com/cloudy/player/ui/visual/CloudyBackdrop.kt` — `recordForGlass` 开关、`0.5x` 离屏 AGSL 渲染、`SILK`/`SMOKE` 降载、主题色过渡下沉绘制期
  - `app/src/main/kotlin/com/cloudy/player/ui/visual/PageMotion.kt` — `CloudyEase`、`BoundsRef`、零重组 `GrowPanelOverlay`、`CloudyGrowDialog`、升级版 `MovingPage` 与 `popIn`
- **页面与组件**：
  - `app/src/main/kotlin/com/cloudy/player/ui/CloudyApp.kt` — 全高页面 + `pageScene` 透出播放栏、`NowPlayingOverlayHost`、设置页复用背景、单层 `fadePage`、按需 `windowGlassDemand`、`MiniPlayerProgressBar` 叶节点隔离
  - `app/src/main/kotlin/com/cloudy/player/ui/home/HomeScreen.kt` — `HeaderActionIcon` 去胶囊缩小、`LocalBottomContentPadding`、`BoundsRef`
  - `app/src/main/kotlin/com/cloudy/player/ui/home/CalendarDeck.kt` — 编辑按钮锚点改用 `BoundsRef`
  - `app/src/main/kotlin/com/cloudy/player/ui/library/LibraryScreen.kt` — 顶栏复用 `HeaderActionIcon`、`LocalBottomContentPadding`、`BoundsRef`
  - `app/src/main/kotlin/com/cloudy/player/ui/search/SearchScreen.kt` — 适配 `LocalBottomContentPadding`
  - `app/src/main/kotlin/com/cloudy/player/ui/playlist/PlaylistDetailScreen.kt` — 三等宽居中 `PlaylistActionPill`、歌单简介 `CloudyGrowDialog`、评论区 `DemandWindowGlass`、`LocalBottomContentPadding`
  - `app/src/main/kotlin/com/cloudy/player/ui/components/TrackRow.kt` — 懒组合 `GlassMenu`
  - `app/src/main/kotlin/com/cloudy/player/ui/login/LoginDialog.kt` — 接入 `CloudyGrowDialog` 双向动效
  - `app/src/main/kotlin/com/cloudy/player/ui/settings/SettingsScreen.kt` — 移除「律动火花」开关
  - `app/src/main/kotlin/com/cloudy/player/ui/nowplaying/PlaybackEffects.kt` — 5 页签改为「歌词 / 分析 / 封面 / 选歌 / 百科」，移除 `wordBurst`
  - `app/src/main/kotlin/com/cloudy/player/ui/nowplaying/LyricsView.kt` — 移除律动分支，局部订阅 `positionFlow`
  - `app/src/main/kotlin/com/cloudy/player/ui/nowplaying/AnalysisPane.kt` — `ActiveLyricCaption` 局部订阅 `positionFlow`
  - `app/src/main/kotlin/com/cloudy/player/ui/nowplaying/NowPlayingScreen.kt` — 接入 `WikiPane`、移除顶层频谱订阅、`recordForGlass = page == 1`、`contentAlphaProvider` 绘制期淡入、`SeekBar` 局部订阅 `positionFlow`
- **构建与单测**：
  - `app/build.gradle.kts` — Release 开启 R8 混淆与资源压缩
  - `app/src/test/kotlin/com/cloudy/player/ui/EdgeBarTest.kt` — 补充余弦渐隐与几何插值单测
  - `app/src/test/kotlin/com/cloudy/player/ui/GlassTest.kt` — 补充 `fastBoxBlurPixels` 单测

---

## 9. 后续开发防回归约定（Do / Don't）

1. **高频数据必须叶节点隔离**：任何刷新频率 ≥ 10Hz 的流（播放进度、FFT 频谱、帧时间戳）严禁在 `CloudyApp` 或 `NowPlayingScreen` 顶层 `collectAsState()`，必须传入叶组件单独订阅或在 `Canvas`/`graphicsLayer` 中读取 `.value`。
2. **过渡动画只放绘制期**：新增转场、弹窗或手势缩放时，通过 `() -> Float` 传入进度并在 `graphicsLayer` / `drawBehind` 中读取；锚点位置用 `BoundsRef`，不要把 `onGloballyPositioned` 坐标写入会导致父组件重组的 `MutableState`。
3. **新增弹窗或弹出层时正确申报玻璃需求**：若浮层使用 `LocalWindowScene`，需挂载 `DemandWindowGlass(active = true)`（`CloudyGrowDialog` 与 `GlassMenu` 已自动内置），严禁把根级 `window` 改回常驻录屏。
4. **切勿引入全屏实时 `Modifier.blur`**：大面积动态模糊应优先使用低分辨率后台预模糊（参考 `GlassBackdrop.fastBoxBlurPixels`）或局部小面积 `RenderEffect`。
5. **扩展 AGSL 着色器时遵循半分辨率与低噪声预算**：新增播放页背景模式时应沿用 `CloudyBackdrop` 的 `0.5x` 离屏管线，并将每像素噪声采样次数控制在合理范围（避免嵌套多层有限差分）。
6. **新增网络/持久化模型后务必验收 Release 包**：若在 `com.cloudy.player.data.netease` 包之外新增 `@Serializable` 类，需同步在 `app/proguard-rules.pro` 中补充 `-keep` 规则，并在 MuMu 或真机运行 `:app:assembleRelease` 实测反序列化与 `logcat`。
