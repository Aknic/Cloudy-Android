# Cloudy Android 开发文档

本文档面向参与 **Cloudy Android (`com.cloudy.player`)** 开发与测试的开发者，完整覆盖 **Windows 本地环境搭建**、**编译与单元测试**、**MuMu 模拟器启动与实机调试**、**软件整体架构与核心模块设计** 以及 **日常扩展规范**。

> 参考上游桌面端仓库：`https://github.com/nya-owo/cloudy`（原版采用 Go + MyGo 构建；本项目为纯 Kotlin + Jetpack Compose + Media3 + AGSL 的原生 Android 移植与移动端适配实现）。
> 关于原 PC 版与 Android 版的模块对照表，可配合阅读 [architecture-breakdown.md](architecture-breakdown.md)。
> **最新迭代文档**：基于 Codex 修改版之后完成的 UI 细节、歌单操作栏、歌曲百科、全局零重组动效、应用图标适配、全链路帧率优化与 R8 Release 工程化整理，请详见 [codex-iteration-dev-guide.md](codex-iteration-dev-guide.md)。

---

## 目录

1. [项目概览与技术栈](#1-项目概览与技术栈)
2. [开发环境搭建（Windows）](#2-开发环境搭建windows)
3. [构建、运行与单元测试](#3-构建运行与单元测试)
4. [MuMu 模拟器启动与测试指南](#4-mumu-模拟器启动与测试指南)
5. [软件整体架构](#5-软件整体架构)
6. [核心子系统设计详解](#6-核心子系统设计详解)
7. [权限、安全与兼容性说明](#7-权限安全与兼容性说明)
8. [日常开发规范与排错手册](#8-日常开发规范与排错手册)

---

## 1. 项目概览与技术栈

| 项目属性 | 当前配置 |
|---|---|
| 应用包名 (`applicationId`) | `com.cloudy.player` |
| 支持系统范围 | `minSdk = 26` (Android 8.0) / `targetSdk = 35` (Android 15) / `compileSdk = 36` |
| 语言与编译链 | Kotlin `2.3.20` (`jvmToolchain(17)`) / JDK 21 运行 Gradle |
| 构建系统 | Gradle `9.1.0` / Android Gradle Plugin `9.0.1`（版本目录 `gradle/libs.versions.toml`） |
| UI 框架 | Jetpack Compose BOM `2026.03.01` + Material 3 + Material Icons Extended |
| 音频播放 | AndroidX Media3 (`media3-exoplayer` / `media3-session` / `media3-common` `1.5.1`) |
| 网络与序列化 | OkHttp `4.12.0` + `kotlinx-serialization-json` `1.8.0` |
| 图片与二维码 | Coil Compose `2.7.0` + ZXing Core `3.5.3` |
| 动态背景渲染 | Android 13+ (API 33+) AGSL `RuntimeShader`，API 26–32 自动降级 Canvas 渐变 |
| 字体资源 | 内置 `LXGWWenKai-Regular.ttf`（霞鹜文楷）+ 支持用户导入 `.ttf`/`.otf` |
| 单元测试 | JUnit `4.13.2` + `kotlinx-coroutines-test` `1.10.2` |

---

## 2. 开发环境搭建（Windows）

本项目既可直接在 **Android Studio** 中打开开发，也完全支持纯命令行（**JDK + Android SDK + Gradle CLI + MuMu 模拟器**）轻量级开发流程。

### 2.1 安装 JDK（推荐 Microsoft OpenJDK 21）

```powershell
winget install --id Microsoft.OpenJDK.21 -e
```

安装完成后默认路径为：
`C:\Program Files\Microsoft\jdk-21.0.13.103-hotspot`（实际版本号以本机为准）。

> 注意：`app/build.gradle.kts` 中指定了 `kotlin { jvmToolchain(17) }` 与 `JavaVersion.VERSION_17`，运行 Gradle 9.x 需 JDK 17+（推荐 JDK 21，兼顾 AGP 9.0.1 要求）。

### 2.2 安装 Android SDK 与 `android` CLI

如果未安装 Android Studio，可直接安装 Google 官方 `android` CLI 管理 SDK 组件，或通过 Android Studio 的 **SDK Manager** 安装以下必备组件：

- `platform-tools`（含 `adb.exe`，版本 37.x）
- `platforms;android-35`（对应目标设备 Android 15）
- `platforms;android-36`（满足 `compileSdk = 36` 与最新 AndroidX 依赖要求）
- `build-tools;35.0.1` 与 `build-tools;36.0.0`

若使用 `android` CLI（默认安装于 `C:\Users\<用户名>\AppData\AndroidCLI`）：

```powershell
android sdk install "platform-tools" "platforms;android-35" "platforms;android-36" "build-tools;35.0.1" "build-tools;36.0.0"
```

### 2.3 配置环境变量

建议将以下变量写入系统环境变量（或在每次新开 PowerShell 时刷新）：

| 变量名 | 推荐值 |
|---|---|
| `JAVA_HOME` | `C:\Program Files\Microsoft\jdk-21.0.13.103-hotspot` |
| `ANDROID_HOME` | `C:\Users\<用户名>\AppData\Local\Android\Sdk` |
| `ANDROID_SDK_ROOT` | 同 `ANDROID_HOME` |
| `Path` 追加 | `%JAVA_HOME%\bin`、`%ANDROID_HOME%\platform-tools`、`%LOCALAPPDATA%\..\AndroidCLI`（如有） |

在当前 PowerShell 5.1 会话中快速生效（适用于刚安装完工具尚未重启终端时）：

```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:JAVA_HOME = [Environment]::GetEnvironmentVariable("JAVA_HOME", "Machine").TrimEnd('\')
$env:Path = [Environment]::GetEnvironmentVariable("Path", "Machine") + ";" + [Environment]::GetEnvironmentVariable("Path", "User")
```

验证工具链就绪：

```powershell
java -version
adb version
```

### 2.4 可选：拉取上游参考源码

如需对照原版 PC 客户端逻辑，可将上游仓库浅克隆至 `.reference/cloudy`（已加入 `.gitignore`，不会污染本项目 Git 状态）：

```powershell
git clone --depth 1 https://github.com/nya-owo/cloudy.git .reference/cloudy
```

---

## 3. 构建、运行与单元测试

所有命令均在仓库根目录 `d:\Project\AntiPrj\Cloudy` 下执行。

> **Windows PowerShell 5.1 提示**：PowerShell 5.1 不支持 bash 风格的 `&&` 链式执行，请使用 `;` 分隔命令，并通过 `$LASTEXITCODE` 判断上一步是否成功。

### 3.1 运行本地单元测试

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

当前已覆盖的核心单测位于 `app/src/test/kotlin/com/cloudy/player/`：

| 测试文件 | 覆盖内容 |
|---|---|
| `data/netease/EapiCryptoTest.kt` | EAPI AES-128-ECB 加密确定性与块对齐、桌面 Header 构造、Cookie 解析、标准 MD5 向量 |
| `data/netease/CustomizationModelsTest.kt` | 首页/台历排序归一化、防全部隐藏保底、偏好 JSON 往返序列化、台历翻页角度曲线 `deckLiftDegrees` 与短标签 |
| `lyrics/LyricParserTest.kt` | YRC 逐字解析、LRC 解析、CJK `spreadWords` 85% 时长分配、翻译与罗马音时间窗对齐 |
| `ui/visual/CoverPaletteTest.kt` | 封面 k-means 聚类提取主底色与强调色、纯色/低饱和兜底策略 |

### 3.2 编译 Debug / Release APK

```powershell
# 编译 Debug 包（同时跑单测）
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug

# 输出路径：
# app\build\outputs\apk\debug\app-debug.apk
```

```powershell
# 编译 Release 包（如需签名发布，请先在 app/build.gradle.kts 配置 signingConfigs）
.\gradlew.bat :app:assembleRelease
```

---

## 4. MuMu 模拟器启动与测试指南

本项目使用本机 **MuMu 模拟器 12 / 5.x（Android 15，设备编号 `#1`：`MuMu安卓设备-1`）** 进行常规真机调试与 UI 验收。启动与端口探测策略参考了 MAA 对 MuMu 的集成方式。

### 4.1 MuMu 关键路径与端口规律

- 安装目录（本机默认）：`D:\ProgramFile\MuMuPlayer\nx_device\15.0\shell`
- 管理命令行：`MuMuManager.exe`
- 虚拟机主进程：`MuMuNxDevice.exe`
- **ADB 端口规律**：设备索引 `index` 对应的默认本地端口为 `16384 + index * 32`：
  - 设备 `#0` -> `127.0.0.1:16384`
  - 设备 `#1` -> `127.0.0.1:16416`
  - 设备 `#2` -> `127.0.0.1:16448`

### 4.2 查询设备状态与真实 ADB 端口

始终建议先用 `MuMuManager.exe info` 确认目标设备的实际运行状态与端口：

```powershell
& "D:\ProgramFile\MuMuPlayer\nx_device\15.0\shell\MuMuManager.exe" info -v 1
```

返回 JSON 中关注以下字段：
- `is_process_started`：进程是否已启动
- `is_android_started`：Android 系统是否已完成引导
- `adb_host_ip` / `adb_port`：精确的 ADB 连接地址（设备 `#1` 为 `127.0.0.1:16416`）

### 4.3 启动模拟器（重要避坑说明）

1. **常规人工开发**：直接通过 **MuMu 多开器** 启动 `#1` 号设备即可。
2. **命令行启动设备 `#1`**：
   ```powershell
   Start-Process -FilePath "D:\ProgramFile\MuMuPlayer\nx_device\15.0\shell\MuMuNxDevice.exe" `
     -ArgumentList "-v", "1" `
     -WorkingDirectory "D:\ProgramFile\MuMuPlayer\nx_device\15.0\shell"
   ```
   > **避坑提示**：在自动化脚本或受 Windows Job Object 托管的子进程中直接调用 `MuMuManager.exe control -v 1 launch` 或不等待的 `Start-Process`，父进程退出时会连带终止刚刚拉起的 `MuMuNxDevice.exe`。若在后台任务中托管启动，必须使用常驻进程（加 `-Wait` 并作为独立守护任务运行）。

### 4.4 ADB 连接、安装与启动应用

请统一使用 **Android SDK 自带的 `adb.exe`**（避免与 MuMu 内置 `adb.exe` 版本冲突导致 `adb server` 反复重启）：

```powershell
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
$serial = "127.0.0.1:16416"

# 1. 连接 MuMu #1 并确认设备在线
& $adb connect $serial
& $adb devices -l

# 2. 覆盖安装 Debug APK
& $adb -s $serial install -r "app\build\outputs\apk\debug\app-debug.apk"

# 3. 清空旧日志并冷启动 Cloudy
& $adb -s $serial logcat -c
& $adb -s $serial shell am force-stop com.cloudy.player
& $adb -s $serial shell monkey -p com.cloudy.player -c android.intent.category.LAUNCHER 1
```

### 4.5 日志排查、截屏与交互测试

```powershell
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
$serial = "127.0.0.1:16416"

# 检查是否发生未捕获崩溃
& $adb -s $serial logcat -d -s AndroidRuntime:E

# 实时跟踪应用日志（按 Ctrl+C 结束）
$appPid = (& $adb -s $serial shell pidof com.cloudy.player).Trim()
& $adb -s $serial logcat --pid=$appPid
```

**无损截屏（推荐写法）**：

> 不要在 Windows PowerShell 5.1 中使用 `adb exec-out screencap -p > out.png`——PowerShell 的文本重定向会对二进制流做换行/编码转换导致 PNG 损坏。请务必先写入设备 `/sdcard/` 再 `adb pull`：

```powershell
& $adb -s $serial shell screencap -p /sdcard/screen.png
& $adb -s $serial pull /sdcard/screen.png .\screen.png
& $adb -s $serial shell rm /sdcard/screen.png
```

**常用 ADB 自动化验证命令**（以 MuMu `#1` 分辨率 `1080x1920 @ 480dpi` 为例）：

```powershell
# 点击屏幕坐标 (x, y)
& $adb -s $serial shell input tap 480 940

# 上滑翻动台历（从下往上拖动）
& $adb -s $serial shell input swipe 460 760 460 320 260

# 模拟系统返回键
& $adb -s $serial shell input keyevent 4
```

---

## 5. 软件整体架构

### 5.1 分层架构图

```mermaid
flowchart TD
    subgraph UI["UI 表现层 (Jetpack Compose)"]
        App["CloudyApp<br/>全局导航 / 迷你播放栏 / 队列抽屉"]
        Home["HomeScreen + CalendarDeck<br/>3D 物理翻页台历 & 可自定义发现页"]
        Search["SearchScreen<br/>单曲/歌单搜索 & 实时建议"]
        Lib["LibraryScreen<br/>个人歌单 / 喜欢 / 最近 / 本地"]
        NP["NowPlayingScreen + LyricsView<br/>动态背景 & 逐字律动歌词"]
        Detail["PlaylistDetailScreen<br/>歌单详情"]
        Login["LoginDialog<br/>验证码 / 密码 / 扫码 / Cookie"]
        Settings["SettingsScreen<br/>外观 / 播放页 / 首页 / 账号"]
    end

    subgraph Visual["视觉与主题引擎 (ui/theme, ui/visual)"]
        Theme["CloudyTheme & CloudyFonts<br/>8 预设色 / 封面取色 / 系统动态色 / 霞鹜文楷"]
        Palette["CoverPalette<br/>32x32 k-means 封面取色"]
        Backdrop["CloudyBackdrop<br/>AGSL RuntimeShader (丝绸/烟雾/波纹/隐现)"]
        Glass["GlassSurface<br/>纯色 / 封面色 / 液态玻璃 / 毛玻璃"]
    end

    subgraph Engine["播放与歌词引擎 (player, lyrics)"]
        Ctrl["PlayerController<br/>队列管理 / 播流解析 / 50ms 歌词进度"]
        Svc["CloudyPlaybackService<br/>Media3 MediaSessionService + ExoPlayer"]
        Lrc["LyricParser<br/>YRC/LRC 解析 + 逐字拆词 + 翻译对齐"]
    end

    subgraph Data["数据与持久化层 (data)"]
        Api["NeteaseApi + EapiCrypto<br/>OkHttp + EAPI AES-128-ECB + Web 回退"]
        Store["SessionStore<br/>SharedPreferences + StateFlow<br/>Cookie / Profile / AppPreferences"]
        Local["LocalMusicRepository<br/>Android MediaStore 音频扫描"]
    end

    App --> Home & Search & Lib & NP & Detail & Login & Settings
    App --> Theme & Glass
    NP --> Backdrop & Palette
    App --> Ctrl
    Ctrl --> Svc & Lrc & Api & Store
    Home & Search & Lib & Detail & Login --> Api
    Lib --> Local
    Settings --> Store & Theme
```

### 5.2 依赖注入与单向数据流

项目保持零重型框架开销，采用清晰的**手工依赖容器 + `StateFlow` 单向数据流**：

- [CloudyApplication.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/CloudyApplication.kt) 在应用启动时顺序初始化 4 个全局单例：
  1. `sessionStore: SessionStore`
  2. `neteaseApi: NeteaseApi`
  3. `localMusicRepository: LocalMusicRepository`
  4. `playerController: PlayerController`
- [MainActivity.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/MainActivity.kt) 开启 Edge-to-Edge 并将 `CloudyApplication` 传入根组合函数 [CloudyApp.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/ui/CloudyApp.kt)。
- 所有全局状态（`preferences`、`profile`、`cookies`、`playback`）均通过 `StateFlow.collectAsState()` 驱动 UI 自动重组；用户操作通过回调流向 `SessionStore` / `NeteaseApi` / `PlayerController`。

### 5.3 源码目录与文件职责清单

```text
app/src/main/kotlin/com/cloudy/player/
├── CloudyApplication.kt                # 全局依赖装配（SessionStore / Api / Local / Player）
├── MainActivity.kt                     # 入口 Activity（Edge-to-Edge、系统栏适配）
├── data/
│   ├── local/
│   │   └── LocalMusicRepository.kt     # MediaStore 本地音频扫描与专辑封面 URI 组装
│   └── netease/
│       ├── EapiCrypto.kt               # AES-128-ECB EAPI 加密、MD5 摘要、桌面端 Header/UA
│       ├── NeteaseApi.kt               # 网易云 EAPI & Web 协程接口封装、Cookie 捕获、风控映射
│       ├── NeteaseModels.kt            # Track / Playlist / UserProfile / AudioQuality / AppPreferences 等模型
│       ├── CustomizationModels.kt      # 首页/台历/我的排序与显隐、预设色/材质/动效/字体枚举
│       └── SessionStore.kt             # SharedPreferences 持久化 + StateFlow 状态源 + Cookie 解析
├── lyrics/
│   ├── LyricModels.kt                  # LyricLine / LyricWord / ParsedLyrics 数据结构
│   └── LyricParser.kt                  # YRC 逐字、LRC、CJK spreadWords、翻译/音译时间窗对齐
├── player/
│   ├── CloudyPlaybackService.kt        # Media3 MediaSessionService（前台通知、音频焦点、蓝牙线控）
│   └── PlayerController.kt             # 播放队列、播流解析、50ms 逐字进度轮询、歌词加载与封面取色
└── ui/
    ├── CloudyApp.kt                    # 根容器、底部导航、浮动/贴底迷你播放栏、播放队列 BottomSheet
    ├── components/
    │   └── TrackRow.kt                 # 通用曲目行（封面、歌手、VIP 标识、时长、当前播放高亮）
    ├── home/
    │   ├── CalendarDeck.kt             # Cloudy 物理 3D 翻页台历（打孔、层叠底条、绕孔翻转、右侧书签）
    │   └── HomeScreen.kt               # 发现页（按偏好动态拼装台历/日推/推荐歌单/精品歌单/官方榜单）
    ├── search/
    │   └── SearchScreen.kt             # 实时搜索建议、单曲/歌单分栏结果
    ├── library/
    │   └── LibraryScreen.kt            # 我的音乐（账号卡片、可排序/折叠分组、本地音乐权限与扫描）
    ├── playlist/
    │   └── PlaylistDetailScreen.kt     # 歌单头图、简介、一键播放全部与完整曲目列表
    ├── nowplaying/
    │   ├── NowPlayingScreen.kt         # 全屏播放页（动态背景、封面/歌词页切换、切歌与音质/模式控制）
    │   └── LyricsView.kt               # 逐字渐变高亮歌词列表（支持居中/左对齐、翻译/罗马音、点击跳转）
    ├── login/
    │   └── LoginDialog.kt              # 移动端 4 方式登录弹窗（验证码 / 密码 / 扫码 / Cookie）
    ├── settings/
    │   └── SettingsScreen.kt           # 4 栏自定义设置中心（外观 / 播放页 / 首页 / 账号）
    ├── theme/
    │   ├── CloudyFonts.kt              # 霞鹜文楷内置字体与外部 .ttf/.otf 导入缓存管理
    │   ├── Color.kt / Type.kt / Theme.kt # 动态色板生成、字号缩放、明暗主题切换
    └── visual/
        ├── BackdropMode.kt             # 动态背景模式枚举（丝绸 / 烟雾 / 波纹 / 隐现 / 静态）
        ├── CoverPalette.kt             # 32x32 降采样 + k=6 最远点聚类封面取色
        ├── CloudyBackdrop.kt           # Android 13+ AGSL RuntimeShader 实现 + 低版本 Canvas 降级
        ├── GlassSurface.kt             # 纯色 / 封面色 / 液态玻璃 / 毛玻璃容器
        └── QrCodeBitmap.kt             # ZXing 二维码位图生成
```

---

## 6. 核心子系统设计详解

### 6.1 网易云 EAPI 加密与多方式移动端认证

- **EAPI 加密（`EapiCrypto.kt`）**：
  - 每次请求构造含持久化 52 位 `deviceId`、`MUSIC_U`、`__csrf`、`requestId` 的桌面端 `header` 字段；
  - 计算 `MD5("nobody${path}use${json}md5forencrypt")`，拼装 `${path}-36cd479b6b5-${json}-36cd479b6b5-${md5}`，使用固定密钥 `e82ckenh8dichen8` 做 `AES/ECB/PKCS5Padding` 加密并转大写十六进制，作为表单 `params` 发往 `https://interfacepc.music.163.com/eapi/...`。
- **双路播流回退（`NeteaseApi.kt`）**：
  - 获取音频直链 `getSongStream()` 优先走桌面 EAPI `/api/song/enhance/player/url/v1`；当遇到风控（如 `-460`）或接口异常时自动回退 Web 接口；若请求无损失败还会自动降级 `EXHIGH` 保障可播性。
  - 响应中的 `Set-Cookie` 与登录体中的 `cookie` 字段均会被自动解析并持久化到 `SessionStore`。
- **4 种移动端友好登录方式（`LoginDialog.kt` + `NeteaseApi.kt`）**：
  1. **手机验证码登录（默认）**：`/api/sms/captcha/sent`（带 `secrete = music_middleuser_pclogin`）+ `/api/w/login/cellphone`（失败回退 `/api/login/cellphone`），含区号输入与 60s 重发倒计时。
  2. **账号密码登录**：支持手机号与网易邮箱（检测 `@` 自动路由 `/api/w/login`），密码先经 `EapiCrypto.md5HexLower` 摘要再加密传输。
  3. **扫码登录**：`/api/login/qrcode/unikey` 生成二维码，每 2 秒轮询 `/api/login/qrcode/client/login` 处理 `800/801/802/803` 状态机。
  4. **Cookie 导入**：自动兼容完整 `Cookie:` 请求头或裸 `MUSIC_U` 值。

### 6.2 Media3 后台播放与 50ms 逐字同步

- [CloudyPlaybackService.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/player/CloudyPlaybackService.kt) 继承 `MediaSessionService`，内置 `ExoPlayer` 并配置 `AudioAttributes` 自动处理音频焦点与拔耳机暂停，支持锁屏通知栏与蓝牙媒体键控制。
- [PlayerController.kt](file:///d:/Project/AntiPrj/Cloudy/app/src/main/kotlin/com/cloudy/player/player/PlayerController.kt) 通过 `MediaController.Builder` 绑定服务，维护：
  - 播放队列、循环模式（列表循环 / 单曲循环 / 随机播放）；
  - 切歌时并发拉取音频直链、歌词（Web + EAPI 双源合并 YRC/LRC/翻译/音译）与封面取色；
  - 播放期间按 **50ms 周期** 刷新 `positionMs`，驱动逐字歌词平滑渐变点亮；
  - 本地音乐（`track.localUri != null`）直接跳过网络请求交由 `ExoPlayer` 解码播放。

### 6.3 逐字歌词解析（`LyricParser.kt`）

完整复刻原版 `internal/lyrics/`：
1. 优先解析网易云逐字 `YRC`（`[lineStart,lineDur](wordStart,wordDur,0)字`），无 YRC 时回退普通 `LRC`；
2. 对无逐字时间戳的 LRC 行执行 `spreadWords()`：中文/日文/韩文按单字拆分、西文按单词拆分，将 85% 的行持续时长按字符权重平滑分配；
3. 翻译（`tlyric`/`ytlrc`）与罗马音（`romalrc`/`yromlrc`）按 `±1.5s` 最近邻时间窗精准归并到对应原词行。

### 6.4 封面取色与 AGSL 动态背景

- **封面取色（`CoverPalette.kt`）**：通过 Coil（`allowHardware(false)`）获取软件位图，缩放到 `32×32` 像素，执行最远点初始化的 `k=6` k-means 聚类（10 轮迭代 + 合并色差 `< 0.07` 的相近簇），综合占比与色度提取 1 个主底色 + 最多 4 个亮色，同时喂给动态背景与「跟随封面」主题色。
- **动态背景（`CloudyBackdrop.kt`）**：
  - 在 **Android 13+ (API 33+)** 使用 AGSL `RuntimeShader` 实时渲染 **丝绸（Silk）**、**烟雾（Smoke）**、**波纹（Ripple）**、**隐现（Latent）** 四种 GPU 流体着色器，并响应手指触摸搅动；
  - 在 **API 26–32** 或省电模式 / 静态模式下自动回落为轻量级 Canvas 多点径向渐变，确保全机型流畅。

### 6.5 3D 物理翻页台历（`CalendarDeck.kt`）

- 布局由 **左侧层叠页卡栈**（占满宽度减 `DeckTabWidth`）与 **右侧竖排书签栏**（向页卡圆角内缩重叠，消除拼接缝）构成；
- 每张页卡顶部使用 `Canvas` 绘制等距打孔圆洞与底部受光边；下方露出最多 2 层压暗页卡及底板，其中第 2 层底部露出条承载 `↑ 下一页` 与 `当前 / 总数` 提示（且底层正文在静止时透明，避免透字重叠）；
- 向上拖拽或点击底条/书签时，顶层页卡以顶部孔洞行作为 `TransformOrigin(0.5f, holePivotY)`，通过 `deckLiftDegrees(p) = acos(1 - p) * 180 / π` 映射 `[0°, 90°]` 的 3D `rotationX` 上翻效果，同时同步上浮下层页卡、淡入下层内容并投射动态阴影。

### 6.6 外观与结构自定义体系（`SessionStore.kt` + `SettingsScreen.kt`）

所有偏好统一收口在可序列化的 `AppPreferences` 中，并以 JSON 持久化于 `SharedPreferences`：
- **外观**：浅色 / 深色 / 跟随系统；8 种 Cloudy 预设色 / 跟随封面 / Android 12+ 系统动态色；材质预设（纯色 / 封面色 / 液态玻璃）与迷你栏形态、玻璃透明度/折射率细调；动效档位（完整 / 精简 / 关闭）与封面旋转开关；界面字体（系统 / 霞鹜文楷 / 衬线 / 等宽 / 导入 `.ttf`/`.otf`）与字号缩放。
- **播放页**：AGSL 背景风格、省电模式、默认音质、歌词字体（跟随界面或独立）、字号缩放、对齐方式与整行高亮模式。
- **首页与我的**：台历总开关、台历页卡显隐与排序、发现页板块显隐与排序、启动默认页、我的页面分组排序与默认折叠。

---

## 7. 权限、安全与兼容性说明

| 权限 | 用途与处理策略 |
|---|---|
| `INTERNET` | 网易云音乐 API 请求、封面加载与音频流播放 |
| `FOREGROUND_SERVICE` & `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Android 14+ 媒体前台播放服务必需声明 |
| `POST_NOTIFICATIONS` | Android 13+ 显示媒体播放控制通知 |
| `READ_MEDIA_AUDIO` / `READ_EXTERNAL_STORAGE` (`maxSdkVersion=32`) | 仅在用户进入「我的 -> 本地音乐」点击扫描时动态申请，拒绝不影响在线功能 |

- **明文流量 (`usesCleartextTraffic="true"`)**：仅用于兼容网易云部分以裸 IP 返回的 HTTP 音频分发节点；其余域名链接在 `NeteaseApi.upgradeStreamUrl()` 中自动升级为 HTTPS。
- **凭据安全**：密码不在本地明文存储，仅在登录瞬间本地计算 MD5；登录态仅持久化 `MUSIC_U` / `__csrf` / `NMTID` 至应用私有目录 `SharedPreferences`，退出登录时一键清空。

---

## 8. 日常开发规范与排错手册

### 8.1 常见扩展套路

- **新增一个网易云接口**：
  1. 在 `NeteaseModels.kt` 添加领域模型（或在 `NeteaseApi.kt` 底部添加私有 `@Serializable` DTO）；
  2. 在 `NeteaseApi.kt` 内按需选用 `eapiPost()` 或 `webGet()`，统一在 `Dispatchers.IO` 执行并返回领域模型；
  3. 补充对应序列化或加密单元测试。
- **新增一个用户自定义开关/枚举**：
  1. 在 `CustomizationModels.kt` 定义 `@Serializable` 枚举，并在 `NeteaseModels.kt` 的 `AppPreferences` 增加带默认值的字段（保证旧版 JSON 向下兼容）；
  2. 在 `SettingsScreen.kt` 对应分栏挂载控件并调用 `sessionStore.updatePreferences { it.copy(...) }`；
  3. 在 `CustomizationModelsTest.kt` 验证 JSON 往返序列化。

### 8.2 高频问题排查

| 现象 | 原因 | 解决方法 |
|---|---|---|
| PowerShell 报错 `JAVA_HOME is not set` 或找不到 `adb` | 新装工具后当前终端未重载系统环境变量 | 执行第 2.3 节环境变量刷新命令，或重开终端 |
| `gradlew` 报 `compileSdk 35` 不满足依赖要求 | 新版 AndroidX 需要 API 36 编译 | 保持 `compileSdk = 36`，安装 `platforms;android-36` |
| `adb devices` 中 MuMu 频繁 `offline` | SDK `adb` 与 MuMu 目录 `adb` 版本冲突 | 统一使用 `%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe`，避免混用 |
| `adb exec-out screencap -p > a.png` 图片打不开 | PowerShell 5.1 重定向破坏二进制 PNG 字节 | 改为 `adb shell screencap -p /sdcard/a.png` + `adb pull` |
| 密码登录提示风控码 `-462` / `8821` | 网易云服务端触发异地/新设备行为风控 | 改用登录弹窗的「验证码」「扫码」或「Cookie」登录 |
| 模拟器内听不到声音或音频卡顿 | 宿主机声卡路由或音频焦点被占用 | 检查 MuMu 模拟器设置 -> 音频输出设备，确认非静音状态 |
