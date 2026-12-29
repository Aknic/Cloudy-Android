# Cloudy Android 播放体验更新与验收记录

2026-12-16 · 包名 `com.cloudy.player` · MuMu #1，Android 15 / API 35

对照本地 `.reference/cloudy` 的 [nya-owo/cloudy 6533ed4](https://github.com/nya-owo/cloudy/tree/6533ed4497326a886a49d28653e2a2803969da55) 源码与仓库内演示图。保留原生 Kotlin、Compose、Media3 结构。本文补充[开发指南](development-guide.md)和[架构对照](architecture-breakdown.md)中旧版背景、台历、队列及分析页的说明。

## 安装与验收材料

- [更新版 Debug APK](../artifacts/Cloudy-Android-20261216/Cloudy-debug.apk) · 37,596,390 字节，已用 apksigner 验证 v2 签名。
- [修改前的 Debug APK](../artifacts/Cloudy-Android-20261216/Cloudy-before.apk) · 保留原始构建产物。该文件不含模拟器账号或偏好备份。
- [最终版竖屏歌词](../artifacts/Cloudy-Android-20261216/lyrics-final.png) · [开发过程中的横屏双栏](../artifacts/Cloudy-Android-20261216/wide.png) · [云阶](../artifacts/Cloudy-Android-20261216/steps.png) · [实时频谱](../artifacts/Cloudy-Android-20261216/spectrum.png) · [背景切换记录](../artifacts/Cloudy-Android-20261216/scenes.txt)。部分截图采集于添加音质按钮之前。

最终文件 SHA-256 为 `B25CE3B9281373779662936B356EB0FE1C11AED3409C28AA7286F12D673BC90D`。通过设备 `pm path` 定位的 base.apk 与此一致。

## 交互及实测

| 位置 | 用法与设计 | MuMu 验收 |
|---|---|---|
| 发现 | 上拉台历、点底条或书签翻页。新安装默认日推、风格、雷达、FM、周报。原有显隐和顺序保留，新增页接在旧配置后面。需要上游顺序时可在首页自定义中恢复台历默认值 | 上滑从第 1 页到第 2 页，书签进入风格推荐并显示歌曲。点私人雷达进入对应歌单 |
| 周报 | 按北京时间周日至周六统计本机播放时间，使用单调时钟，暂停时结算。仅持久化本周日期和七天时长，同一安装内不同账号共用 | 已看到本周三时长柱和累计时长。未用云端历史补算安装前的听歌时间 |
| 迷你栏 | 点击展开，左右滑动切歌，右侧直接打开待播清单。API 31 起对背后页面模糊采样，API 33 起为液态玻璃增加边缘折射 | 复查截图确认不再透出底层列表文字。已测试展开与队列入口 |
| 播放页 | 竖屏上方封面和进度，下方歌词与播放控制。横屏双栏。轻点封面切换大图，横滑切歌。拖动进度，点歌词跳转。顶部下滑或返回键收起 | 竖屏与横屏布局已截图。拖动进度和封面左滑切歌生效 |
| 音质 | 点击歌名旁音质按钮切换，切换成功后保存为默认请求音质。流地址请求失败时保留当前音源。能否获得指定音质取决于服务端 | 无损切到极高，再切回无损，进度读数从 01:50 到 01:59。只确认客户端返回档位与续播，未做音频编码鉴定 |
| 律动 | 流光按排版字形裁切已唱部分，云阶分组错落出现，倾诉按词放大。手动浏览后约 3.2 秒恢复跟随。开启整行亮起后关闭逐字效果 | 已操作三种模式，查看双语歌词和云阶分组 |
| 播放页背景 | 点右上角循环切换。设置中可选择静态、烟雾、丝绸、隐现、光斑、极光、星空、深海、波纹、月夜。后六种可选跟随封面。开启省电时回到静态渲染 | 逐次读取 10 个模式名称，查看极光等画面，进程日志未见 CloudyScene 编译警告。未做逐帧一致性或功耗基准 |
| 分析 | Media3 的 TeeAudioProcessor 读取 16 位 PCM，1024 点 Hann 窗 FFT，显示每声道 32 个对数频带、采样率、峰值与 RMS。仅在界面订阅时计算，不申请麦克风权限 | 播放时看到 48 kHz 和变化的左右声道、峰值、RMS。音频分析位置在解码缓冲区，可能略早于听到的声音 |
| 待播清单 | 长按非当前歌曲选择下一首播放。按歌名或歌手筛选，可移除非当前项。清空会二次确认并停止播放 | 插播后 32 → 33，移除后 33 → 32。搜索歌手返回原队列第 2 首。未实际确认清空 |

## 可复查命令

在工程根目录运行 PowerShell。当前机器的 MuMuManager 位于 `D:\ProgramFile\MuMuPlayer\nx_main\MuMuManager.exe`。本次通过 SDK 的 adb 确认已有设备在线，无需重新启动模拟器。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Microsoft\jdk-21.0.13.103-hotspot'
$env:ANDROID_HOME = 'C:\Users\Rien\AppData\Local\Android\Sdk'
$adb = "$env:ANDROID_HOME\platform-tools\adb.exe"
$serial = '127.0.0.1:16416'
.\gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug --console=plain
if ($LASTEXITCODE -ne 0) { throw '构建或单测失败' }
$apk = 'app\build\outputs\apk\debug\app-debug.apk'
& "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" verify --verbose $apk
Get-FileHash $apk -Algorithm SHA256
& $adb devices -l
& $adb -s $serial install -r $apk
& $adb -s $serial shell am start -W -n com.cloudy.player/.MainActivity
$appPid = (& $adb -s $serial shell pidof com.cloudy.player).Trim()
& $adb -s $serial logcat -d --pid=$appPid -s AndroidRuntime:E CloudyScene:W
```

Gradle 最终退出码为 0，5 组共 19 项测试通过，失败与错误均为 0。覆盖原有加密、解析、配色等，以及旧版偏好兼容、背景轮换、队列位置、立体声频带、静音分块、逐词进度和周起点。最终冷启动状态为 OK，进程日志未见 AndroidRuntime 错误或 CloudyScene 警告。未清除应用数据或系统日志。测试结束已暂停播放并恢复静态背景、无损档位和设备自动旋转。

## 范围

本次为 Android 交互适配，仍保留移动端底部导航。台历读取账号已有风格和六种雷达，未加入云端风格标签编辑。周报只展示本机本周时长。分析页未实现桌面端 LUFS、瀑布图、调性及 BPM，也未移植桌面悬浮歌词、自动混音和完整 DSP。API 26 至 32 的渐变降级路径、实体设备、长时后台播放、蓝牙和全部登录方式尚未在本轮回归。
