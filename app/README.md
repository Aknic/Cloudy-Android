# Cloudy Mochi 1.0.34-mochi.5

测试版包名为 `com.cloudy.player.mochi`，与正式�?`com.cloudy.player` 分开保存账号和偏好。覆盖安装会重启测试版，临时播放队列可能丢失�?
## 体验

- 底栏使用 MochiTabBar，选中的入口展开图标与文字。点击、横滑和再次点击当前入口沿用原导航逻辑�?- 设置页保留原有封面取色背景，分组标题放在实色圆角卡片外。主题、音质等使用 MochiSegmentedControl，字体预览和不等宽选项单独适配�?- 播放进度条使�?3 dp 轨道�? dp 圆点，拖动时圆点放大�?12 dp。保留进度预览和可选烟雾�?- 播放模式、喜欢、迷你播放栏和设置页使用符号替换、弹跳或模糊转场。更多菜单保留锚点展开与搜索，使用 Mochi 列表行和动态状态文字�?- 从播放页更多菜单或歌单歌曲菜单打开分享。半屏可上拉展开，支持复制链接、生成歌曲卡片和系统分享。播放页有歌词时可选歌词图片。应用内轻提示使用统一�?MochiToastHost，外部跳转和登录窗口仍可用系统提示�?
打开「设�?�?外观 �?材质 �?玻璃渲染」。Mochi 采用 mochi-compose 0.8.5 的背景采样、玻璃胶囊及加厚弹窗。Cloudy 使用原有的玻璃实现和折射强度滑块。两种模式都保留透明度和分区材质，渲染方式会随本机偏好保存。省电模式关闭玻璃�?
在「发现、搜索、我的」之间拖动，检查切换后的选中项是否与页面一致。点播放栏曲目信息或上滑展开，检查播放、下一首和待播操作各自独立。切换动效速度后可对比设置页、播放页及更多菜单�?
## 构建与测�?
使用 Android SDK 36、JDK 17 �?JDK 21。测试工程仅需构建 app (mochi ��֧)。Android 编译目标�?17，主�?JUnit 使用 21 运行 Mochi 的圆角依赖�?
```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:assembleRelease
.\gradlew.bat :app:assembleDebugAndroidTest
```

本地 release 构建使用调试签名，供测试安装。源码不包含个人签名密钥和登录信息。相同包名的覆盖安装要求签名一致�?
## 验证范围

MuMu Android 15 上运行首页横滑与点击、台历翻页、播放栏操作、分段切换、进度跳转、轻提示和更多菜单进入分享再返回的测试。运行设备测试时传入 exportMochi=true 可另存截图。lens、classic、popup、seek、more、share 使用模拟曲目或联系人。home、appearance、quality 来自实际应用。未测试实体机、真实音乐播放、第三方发送、账号登录和收藏写入�?
组件库见 [Mochi Compose](https://github.com/feice11/mochi-compose)，许可文件在 licenses 目录�?