# Cloudy Android

面向 Android 的开源多平台音乐播放器（Jetpack Compose + Material 3 / Media3），灵感与视觉/功能设计参考 [nya-owo/cloudy](https://github.com/nya-owo/cloudy)，整合网易云音乐、QQ 音乐、哔哩哔哩音乐与本地音乐。

## 分支说明

本仓库通过两个独立分支维护同一套签名与包名（`com.cloudy.player`）的两个 UI 版本，支持**双向直接覆盖安装**，保留已有登录态、设备标识（`deviceId`）与本地缓存，降低切换版本反复登录触发风控的几率：

| 分支 | 应用名称 | 说明 | 当前版本 |
| --- | --- | --- | --- |
| `main` | **Cloudy** | 标准原版 UI（Material 3 + 自研液态玻璃与动效） | `1.0.35` (`versionCode = 35`) |
| `mochi` | **Cloudy Mochi** | 集成 [mochi-compose](https://github.com/feice11/mochi-compose) 动效、弹性回弹、玻璃组件与交互体验 | `1.0.35-mochi.15` (`versionCode = 35`) |

## 核心特性

- **多平台音源聚合**：支持网易云音乐、QQ 音乐、哔哩哔哩音乐及本地音频，支持聚合歌单、跨平台听歌记录上报与最近播放融合。
- **高速库加载**：参考 `nya-owo/cloudy` 实现歌单/专辑/歌手本地磁盘快照秒开、登录后后台预加载、多页流式渐进渲染、单页失败自动退避重试与收藏本地乐观更新。
- **高度可定制**：支持深浅色主题、封面取色、自选背景图、多种玻璃材质、首页 3:2 交互台历、播放页背景与逐字/翻译/罗马音歌词独立字号缩放。

## 构建与统一签名

1. 切换目标分支：
   ```bash
   git checkout main   # Cloudy 标准版
   git checkout mochi  # Cloudy Mochi 版
   ```
2. （可选）配置两分支共享签名，确保任意机器构建的 APK 均可互相无损覆盖安装：
   - 复制 [keystore.properties.example](keystore.properties.example) 为 `keystore.properties`（已被 `.gitignore` 忽略，**切勿提交私钥**），填入你的 keystore 路径与口令；
   - 或在 CI 中通过环境变量 `CLOUDY_KEYSTORE_PATH` / `CLOUDY_STORE_PASSWORD` / `CLOUDY_KEY_ALIAS` / `CLOUDY_KEY_PASSWORD` 注入；
   - 未配置时默认回退到本机 Android Debug 签名。
3. 构建与测试：
   ```bash
   ./gradlew :app:testDebugUnitTest :app:assembleRelease
   ```
