# Cloudy Android 第二轮界面与动效验收

2026-12-16，按[开发指南](development-guide.md)在 MuMu #1 上覆盖安装并测试。参考 [nya-owo/cloudy 的本地检出版本 6533ed4](https://github.com/nya-owo/cloudy/tree/6533ed4497326a886a49d28653e2a2803969da55/internal/app)，参考仓库工作区保持干净。[首轮验收](cloudy-android-verification-20261216.md)及旧版 APK 均保留。

[安装包](../artifacts/Cloudy-Android-20261216-v2/Cloudy-debug.apk) · [MuMu 操作录屏](../artifacts/Cloudy-Android-20261216-v2/cloudy-motion-v2.mp4) · [截图和校验表](../artifacts/Cloudy-Android-20261216-v2/)

## 对照与操作

| 原版实现 | Android 操作与效果 |
| --- | --- |
| ui_daily.go | 日推首张封面后叠放后两张，播放日推曲目时唱片探出旋转。点封套或立即播放可启动日推。 |
| ui_nowplaying.go、np_calm.go | 五个标签的选中底色弹性滑动。竖屏点缩略图放大封面，再点返回，左右拖动倾斜并切歌。播放时空闲约 3 秒收起控件，保留暂停键。轻点歌词区唤回，选歌与分析页保持常显。 |
| ui_nowplaying_portrait.go、ui_stage_styles.go | 歌词行随视口位置缩放、弯曲和渐隐。律动页支持流光、云阶、倾诉，逐词火花持续约 600 毫秒。没有逐词时间的普通歌词沿用估算时间。 |
| ui_player.go | 进度条显示跟随低频的烟雾和亮点，拖动时改显目标时间。丝绸和波纹背景可接收前景区域的触摸。 |
| ui_wall.go、ui_wall_find.go | 选歌页支持平移、惯性滑动和定位当前曲目。按歌名、歌手或专辑检索时保留队列顺序，弱化未命中项，箭头切换匹配项，点封面播放。 |
| ui_analysis.go | 读取播放端 PCM，显示左右声道、32 频带瀑布图、RMS 轨迹和峰值。竖屏空间足够时另显平衡、相关性与当前歌词。低频空档采用邻近 FFT 频带插值，插值不增加实际频率分辨率。 |
| theme_reveal.go | 设置 → 外观 → 明暗模式，完整动效从触点圆形展开，精简模式淡入，关闭动效或省电时直接切换。 |

设置 → 播放页可分别调整空闲收起、烟雾、火花、歌词排版和透视强度。烟雾、火花和歌词透视需要完整动效。新开关默认开启，旧版已保存配置继续读取。

## 验证结果

- 构建环境为 Microsoft JDK 21、Android SDK 本机离线依赖。Gradle 退出码 0，6 组共 27 项通过，失败、错误和跳过均为 0。新增 PlaybackMotionTest 8 项覆盖选歌定位与搜索、歌词投影、主题揭幕半径、配置迁移、相位、平衡及低频插值。
- MuMu Android 15 API 35，设备 127.0.0.1:16416，竖屏 1080×1920，横屏 1920×1080。最终构建冷启动返回 OK，TotalTime 828 ms，单次测量。系统动画时长缩放为 0.5，未改动。
- 使用 32 首日推队列，实测放大封面、横滑切到 See My Soul (Extended Mix)、缩回、拖动进度、切换三种律动、自动收起和唤回。选歌墙检索 Lynnic 得到 1/1，清除后拖动浏览，定位回当前曲目，点选《也许你愿意》后曲目和封面更新。
- 分析页复测可见连续低频柱和持续刷新的 RMS 轨迹，竖横屏均有实时信号。通过外观设置切换深色并恢复跟随系统。关闭空闲收起和烟雾，播放超过 4.5 秒确认控件仍在、烟雾消失，再恢复两项开关。
- 录屏为 Android screenrecord 的 720×1280 无声视频，解码时长约 23 秒。抽查第 2、5、9、12、16、21 秒，包含三种律动、分析页、选歌墙和收起后的火花。录屏未测量应用实际帧率。
- apksigner v2 签名验证通过。MuMu 安装的 base.apk 与交付包 SHA-256 均为 `0C53229E0B580B4EC066CE85341D01C9E0826218ED14705AD77D1D1CDB831FC0`。最终进程 9875 的 AndroidRuntime:E、CloudyScene:W 日志未见输出。
- 测试结束已暂停并返回首页，保留日推队列，恢复静态背景、跟随系统主题和自由旋转，音质为无损。没有清除应用或系统日志。真实播放可能更新收听历史和本机周报。

## 复测命令

```powershell
$env:JAVA_HOME = 'C:\Program Files\Microsoft\jdk-21.0.13.103-hotspot'
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$adb = "$env:ANDROID_HOME\platform-tools\adb.exe"
$serial = '127.0.0.1:16416'
.\gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug --console=plain
$apk = 'app\build\outputs\apk\debug\app-debug.apk'
& "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" verify --verbose $apk
Get-FileHash $apk -Algorithm SHA256
& $adb devices -l
& $adb -s $serial install -r $apk
& $adb -s $serial shell am start -W -n com.cloudy.player/.MainActivity
$appPid = (& $adb -s $serial shell pidof com.cloudy.player).Trim()
& $adb -s $serial logcat -d --pid=$appPid -s AndroidRuntime:E CloudyScene:W
```

## 本轮边界

保留 Android 底部导航和触摸布局。分析页尚无桌面版 LUFS、调性及 BPM，桌面悬浮歌词、自动混音与完整 DSP 未移植。本次未覆盖实体设备、API 26 至 32、长时后台和蓝牙，未对全部动效档位、输入法或无障碍模式逐一回归。
