# Cloudy Android V8 交互与渲染复测

2026-12-18，基于 Antigravity 修改后的 V7。源码修改前备份为 `backups/Cloudy-pre-v8-20261218.zip`，安装包、录屏和实测数据位于 `artifacts/Cloudy-Android-20261218-v8/`。

## 使用方法

在「设置 → 外观 → 动效」中调整。

- 「转场动画速度」为 50% 至 200%，步长 5%。100% 为下表时长，150% 将时长缩短至三分之二。保留完整、精简和关闭选项。只作用于自定义转场，音频速度、常驻旋转、系统和 Material 自带的动画独立控制。
- 「高刷屏优先 90 Hz」默认开启。若同分辨率的最高刷新率超过 90 Hz，且有约 90 Hz 的原生档位，优先请求该档。没有该档或关闭开关时请求最高档。应用省电模式下撤销请求，切换显示器时重新评估。Android 15 及以上同时向根视图请求目标帧率。[Android 窗口刷新率参数](https://developer.android.com/reference/android/view/WindowManager.LayoutParams#preferredRefreshRate)由系统调度，无法保证每帧都按目标间隔上屏。
- 「材质」保留各区域的独立选择。Android 13 及以上的液态玻璃使用 AGSL，播放栏中央透视放大，边缘按圆角距离折射，并加入色散和反光。对话框等文字密集的浮层降低中央背景对比度。毛玻璃仍可单独选择。Android 12 使用模糊兼容路径，更早系统使用半透明着色。
- 搜索框默认高度从 56 dp 降到 38 dp，随大字号增高。底部导航去掉按下时的灰色波纹，保留选中位置和无障碍选中语义。
- 推荐列表、最近播放和搜索结果复用详情接口返回的同专辑封面，避免部分图片地址不可达时多处空白。播放服务复用应用图片加载器。

## 动效依据

对照[用户提供的桌面录屏](https://drive.google.com/file/d/1-IX1NKJ29bJNGCIgjQngbfSDUb_ArUct/view?usp=sharing)逐段查看。下表为手机竖屏采用的参数，时间点为参考视频的近似位置。

|动作|参考片段（秒）|默认时长（毫秒）|
|---|---|---|
|设置从齿轮处展开、回收|10.49–10.81、39.44–39.61|350 / 215|
|播放页上移并衔接封面旋转|18.06–18.51|460 / 320|
|对话框缩放淡入、回收|29.57–29.74|210 / 165|
|分页短距离平移和淡入淡出|36.74–36.90|进入 235，退出 112|
|子页面、菜单、抽屉|按竖屏空间调整|330、185、260|

液态玻璃参考 [Kyant0 Lens](https://github.com/Kyant0/AndroidLiquidGlass/blob/kmp/backdrop/src/commonMain/kotlin/com/kyant/backdrop/effects/Lens.kt) 和 [Shaders](https://github.com/Kyant0/AndroidLiquidGlass/blob/kmp/backdrop/src/commonMain/kotlin/com/kyant/backdrop/internal/Shaders.kt) 的折射原理。在现有 GraphicsLayer 采样结构内实现，未添加依赖，保留 V7 的按需窗口采集。

## 构建和安装

```powershell
.\gradlew.bat --offline :app:testDebugUnitTest :app:assembleRelease :app:assembleDebug --console=plain
adb -s 127.0.0.1:16416 install -r artifacts/Cloudy-Android-20261218-v8/Cloudy-release.apk
```

Release 开启 R8，沿用项目本机调试签名供覆盖安装，APK v2 验签通过。V8 为交付目录标识，应用包名 com.cloudy.player 和版本 1.0 (1) 保持不变。设备 base.apk 与本地 Release 的 SHA-256 均为 `0172f1e3b525373c97025ca93d42a3f14b850942300c2956c714a7484094aa29`。

## MuMu 1 号设备实测

Android 15、API 35、1080 × 1920、480 dpi。模拟器只提供 15 Hz 和 120 Hz 两档。已从 dumpsys window 确认主窗口请求值 120.00001 Hz。原生 90 Hz 的选择逻辑有单元测试，未在 90 Hz 真机验证。旧版 Android 的兼容效果也未实机验证。

每次清零 gfxinfo 后，在暂停状态从发现页依次进入搜索、发现、设置、播放页设置、外观设置，返回首页，打开播放页，再返回。每次执行两遍，操作间等待 523–860 ms。性能采样与录屏分开进行。下表采用 gfxinfo 的 Janky frames 字段，另列 legacy 字段以便复核。

|Release 样本|总帧|卡顿帧|legacy 卡顿帧|P50 / P95 / P99（ms）|错过 Vsync|
|---|---:|---:|---:|---:|---:|
|V7 基线|719|10（1.39%）|33（4.59%）|5 / 8 / 18|2|
|V8 最终版第一轮|466|7（1.50%）|31（6.65%）|8 / 8 / 18|0|
|V8 最终版热态重复|467|1（0.21%）|16（3.43%）|5 / 8 / 15|0|
|V8 最终版歌词播放约 3.4 秒|415|0（0%）|27（6.51%）|8 / 8 / 8|0|

播放样本最近 120 条有效帧的 IntendedVsync 时间戳中位间隔为 8.33 ms。该指标反映应用绘制调度节奏，不能据此认定实际屏幕持续呈现 120 fps。切换页面的 P95 持平，首轮卡顿率略高，热态复测较低。两版动画时长、封面加载状态和总帧数有差异，样本不足以断言性能全面提升。

## 回归检查

- 11 组 49 项单元测试通过，包括刷新率回退、速度换算、偏好迁移、封面与专辑匹配。最终版主进程在测试期间未发现 AndroidRuntime 错误或 CloudyScene 着色器告警。
- 覆盖安装保留登录和原设置，浅色透明度 100%、折射 70%。测试转场速度调至 150% 并切换选项卡，确认数值保留后恢复 100%。搜索输入 Dream、键盘提交、清空、按住底部导航、打开并取消确认框均已检查。
- 覆盖安装会中断播放。测试中重新载入 32 首日推，停在第三首 Moment In The Sun，未清空清单。
- 录屏和截图包含模拟器登录昵称与推荐内容，仅供本地验收。录屏使用 720 × 1280，编码帧率与手机屏幕刷新率不同。截图中的搜索、按压与速度调节来自本轮 V8 浮层对比度微调前，最终版重录了操作视频并复测待播清单、弹窗及性能。
