# Cloudy Android 移植拆解与架构映射文档

本文档基于对参考仓库 `https://github.com/nya-owo/cloudy`（克隆于 `.reference/cloudy/`）的源码分析，梳理原 PC 桌面端（Go + MyGo）的核心模块，并给出 Android（Kotlin + Jetpack Compose + Media3 + AGSL）1:1 架构映射与分阶段实现方案。

> 完整的环境搭建、MuMu 模拟器测试指南与工程架构详见 [development-guide.md](development-guide.md)。

---

## 一、PC 原版 `nya-owo/cloudy` 模块拆解

| 原仓库目录 / 文件 | 核心职责 | 关键实现细节 |
|---|---|---|
| `internal/netease/eapi.go` | 桌面端 EAPI 加密通道 | 目标域名 `https://interfacepc.music.163.com`；AES-128-ECB + PKCS5Padding（密钥 `e82ckenh8dichen8`）；MD5 摘要 `nobody{path}use{json}md5forencrypt`；桌面 UA `NeteaseMusicDesktop/3.1.17.204416`；持久化 52 位十六进制 `deviceId` |
| `internal/netease/netease.go` | 公共音乐接口、播流、歌词 | `/api/personalized/playlist`（推荐歌单）、`/api/toplist/detail`（榜单）、`/api/v6/playlist/detail` + `/api/v3/song/detail`（分批补全歌单曲目与权限）、`/api/song/enhance/player/url/v1`（EAPI 优先，`-460` 时回退 Web 接口）、`/api/song/lyric` + `/api/song/lyric/v1`（LRC + 翻译 + 音译 + YRC 逐字歌词） |
| `internal/netease/auth.go` | 登录态、用户歌单、最近播放 | 二维码登录 `/api/login/qrcode/unikey` 与 `/api/login/qrcode/client/login`（状态码 `800/801/802/803`）、Cookie 导入（解析 `MUSIC_U` / `__csrf`）、`/api/nuser/account/get`、`/api/user/playlist`、`/api/v3/discovery/recommend/songs`、`/api/v1/discovery/recommend/resource`、`/api/play-record/song/list` |
| `internal/netease/catalog.go`, `search_suggest.go`, `radio.go` | 搜索、搜索建议、私人 FM | `/api/cloudsearch/pc`（单曲 `type=1`、歌单 `type=1000` 等）、`/api/search/suggest/web`、`/api/v1/radio/get` |
| `internal/lyrics/lyrics.go`, `lrcwords.go` | 逐字歌词解析与对齐 | 解析网易云 `YRC` `[start,dur](wStart,wDur,0)word` 与普通 `LRC`；`SpreadWords` 对 CJK 按字拆词并分配 85% 行时长；翻译/罗马音按 1.5s 最近邻时间窗口或文本对齐合并 |
| `internal/app/cover_palette.go` | 封面取色算法 | 缩略图降采样至 32×32，最远点初始化 `k=6` 聚类并迭代 10 轮，合并色差 `< 0.07` 的相近簇；以 `sqrt(share) * (0.35 + 1.6*chroma) * min(1, d/0.25)` 选出主底色 + 最多 4 个亮色 |
| `internal/app/backdrop.go`, `backdrop_silk.go`, `backdrop_pool.go` | 封面驱动的 GPU 动态背景 | 丝绸（Silk：多层 FBM 折叠 + 表面法线高光 + 指针交互）、烟雾（Fog/Smoke：5 层 FBM 云雾 + 微光粒子）、波纹（Ripple/Pool：水面波动 + 涟漪扩散）及静态封面渐变 |
| `internal/app/ui_deck.go`, `ui_nowplaying_portrait.go` | 招牌 UI 与交互 | 首页物理翻页台历（每日推荐/风格漫游/私人 FM/雷达/周报）、玻璃播放栏、竖屏正在播放页（封面 + 控制 + 逐字律动歌词） |
| `internal/player/` | 桌面端音频解码与 DSP | 自研解码管线、10 段 EQ、响度分析（LUFS）、无缝播放、跨曲淡入淡出、AI 自动混音 |
| `internal/local/` | 本地音乐扫描与元数据 | 本地音频扫描、内嵌封面、ID3/FLAC/MP4 标签与 `.lrc` 读取 |

---

## 二、Android 版架构映射（`com.cloudy.player`）

| Android 包 / 文件 | 对应原版模块 | 技术选型与实现说明 |
|---|---|---|
| `data/netease/EapiCrypto.kt` | `internal/netease/eapi.go` | Kotlin `javax.crypto.Cipher("AES/ECB/PKCS5Padding")` + MD5 + 桌面 Header/UA 复刻 |
| `data/netease/SessionStore.kt`, `CustomizationModels.kt` | `internal/netease/auth.go`, `internal/app/settings.go` | `SharedPreferences` + `StateFlow` 持久化 `deviceId`、`MUSIC_U`、`__csrf` 及全部外观/播放页/首页/我的自定义偏好 |
| `data/netease/NeteaseApi.kt`, `NeteaseModels.kt` | `internal/netease/*` | `OkHttp` + `kotlinx.serialization` 协程客户端，含 Cookie 自动捕获、EAPI/Web 回退及移动端验证码/密码/扫码/Cookie 登录 |
| `data/local/LocalMusicRepository.kt` | `internal/local/*` | Android `MediaStore.Audio.Media` 扫描本地音频与专辑封面 URI |
| `lyrics/LyricParser.kt`, `LyricModels.kt` | `internal/lyrics/*` | 完整移植 `parseYRC`、`parseLRC`、`spreadWords`、`buildLyrics` 及翻译/音译对齐 |
| `player/CloudyPlaybackService.kt`, `PlayerController.kt` | `internal/player/*` | `Media3 ExoPlayer` + `MediaSessionService` 前台播放服务，支持后台控播、音频焦点、播放模式与 50ms 逐字歌词进度刷新 |
| `ui/visual/CoverPalette.kt` | `internal/app/cover_palette.go` | 1:1 移植 `coverPalette` k-means 取色（配合 Coil `allowHardware(false)`） |
| `ui/visual/CloudyBackdrop.kt`, `GlassSurface.kt` | `internal/app/backdrop*.go` | Android 13+ 使用 **AGSL `RuntimeShader`** 实时绘制丝绸 / 烟雾 / 波纹 / 隐现背景（含触摸搅动），API 26–32 自动降级为 Canvas 多点渐变；支持纯色/封面色/液态玻璃/毛玻璃材质 |
| `ui/home/CalendarDeck.kt`, `HomeScreen.kt` | `internal/app/ui_deck*.go` | 物理 3D 翻页台历（顶部打孔、层叠露出底条、绕孔上翻动画、右侧竖排书签栏）+ 可排序/显隐发现页板块 |
| `ui/nowplaying/NowPlayingScreen.kt`, `LyricsView.kt` | `internal/app/ui_nowplaying_portrait.go` | 封面取色动态背景 + 封面页 / 逐字律动歌词页切换（单字渐变点亮、翻译/罗马音开关、点击歌词跳转进度） |
| `ui/login/LoginDialog.kt` | `internal/app/ui_login.go` | 移动端 4 方式登录弹窗（手机验证码 / 账号密码 / 扫码 / Cookie） |
| `ui/search/`, `ui/library/`, `ui/playlist/`, `ui/settings/` | 对应各功能页 | 搜索与建议、我的（可排序/折叠分组、喜欢、最近、本地音乐）、歌单详情、4 栏自定义设置中心（外观/播放页/首页/账号） |

---

## 三、分期规划

* **已完成阶段**：完整跑通 NetEase API（免登录发现/榜单/搜索 + 手机验证码/账号密码/扫码/Cookie 登录 + 每日推荐/私人 FM/个人歌单）、本地音频扫描、Media3 前台播放、封面 k-means 取色、AGSL 丝绸/烟雾/波纹/隐现/静态背景、物理 3D 翻页台历、逐字歌词、全量外观与发现页自定义体系，并在 MuMu `#1`（Android 15）实测验证。
* **后续迭代规划**：10 段均衡器与 Android `AudioEffect` / 自定义 `AudioProcessor`、实时频谱/响度（LUFS）分析页、歌曲评论抽屉、播客/听歌识曲与桌面/悬浮歌词。
