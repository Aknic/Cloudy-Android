package com.cloudy.player.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.KeyEvent
import androidx.core.app.NotificationManagerCompat

internal enum class DeviceOem(val displayName: String) {
  HONOR("荣耀"),
  HUAWEI("华为 / 鸿蒙"),
  XIAOMI("小米 / Redmi"),
  OPPO("OPPO / 一加 / 真我"),
  VIVO("vivo / iQOO"),
  SAMSUNG("三星"),
  MEIZU("魅族"),
  OTHER("系统"),
}

internal fun detectDeviceOem(
  manufacturer: String = Build.MANUFACTURER.orEmpty(),
  brand: String = Build.BRAND.orEmpty(),
): DeviceOem {
  val text = "$manufacturer $brand".lowercase()
  return when {
    "honor" in text || "hihonor" in text -> DeviceOem.HONOR
    "huawei" in text -> DeviceOem.HUAWEI
    "xiaomi" in text || "redmi" in text || "poco" in text -> DeviceOem.XIAOMI
    "oppo" in text || "oneplus" in text || "realme" in text || "oplus" in text -> DeviceOem.OPPO
    "vivo" in text || "iqoo" in text -> DeviceOem.VIVO
    "samsung" in text -> DeviceOem.SAMSUNG
    "meizu" in text -> DeviceOem.MEIZU
    else -> DeviceOem.OTHER
  }
}

internal data class BackgroundProtectionStatus(
  val oem: DeviceOem,
  val ignoringBatteryOptimization: Boolean,
  val backgroundDataUnrestricted: Boolean,
  val notificationsEnabled: Boolean,
) {
  val readyCoreCount: Int
    get() = listOf(
      ignoringBatteryOptimization,
      backgroundDataUnrestricted,
      notificationsEnabled,
    ).count { it }
}

internal fun inspectBackgroundProtection(context: Context): BackgroundProtectionStatus {
  val ignoringBattery = runCatching {
    val pm = context.getSystemService(PowerManager::class.java)
    pm?.isIgnoringBatteryOptimizations(context.packageName) == true
  }.getOrDefault(false)

  val backgroundDataOk = runCatching {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    cm?.restrictBackgroundStatus != ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
  }.getOrDefault(true)

  val notificationsOk = runCatching {
    NotificationManagerCompat.from(context).areNotificationsEnabled()
  }.getOrDefault(true)

  return BackgroundProtectionStatus(
    oem = detectDeviceOem(),
    ignoringBatteryOptimization = ignoringBattery,
    backgroundDataUnrestricted = backgroundDataOk,
    notificationsEnabled = notificationsOk,
  )
}

internal data class ProtectionGuideTexts(
  val autoStartSteps: String,
  val sleepNetworkSteps: String,
  val dataSaverSteps: String,
  val recentTaskLockSteps: String,
)

internal fun protectionGuidesFor(oem: DeviceOem): ProtectionGuideTexts = when (oem) {
  DeviceOem.HONOR, DeviceOem.HUAWEI -> ProtectionGuideTexts(
    autoStartSteps = "1. 打开「设置 → 应用和服务 → 应用启动管理」\n2. 找到 Cloudy 并关闭「自动管理」\n3. 手动开启「允许自启动」「允许关联启动」「允许后台活动」三项并确定。",
    sleepNetworkSteps = "1. 打开「设置 → 电池 → 更多电池设置」\n2. 开启「休眠时始终保持网络连接」\n3. 若使用 Wi-Fi 听歌，建议同步确认「WLAN 高级设置」中保持休眠连接。",
    dataSaverSteps = "1. 打开「设置 → 移动网络 → 流量管理 → 智能省流量」\n2. 若已开启智能省流量，在「不受流量限制的应用」中勾选 Cloudy。",
    recentTaskLockSteps = "从屏幕底部上滑停顿进入「最近任务」，找到 Cloudy 卡片并向下轻拉（或点击卡片右上角锁图标），出现小锁标志即可防清理。",
  )
  DeviceOem.XIAOMI -> ProtectionGuideTexts(
    autoStartSteps = "1. 打开「设置 → 应用设置 → 应用管理 → Cloudy」\n2. 开启「自启动」\n3. 进入「省电策略」选择「无限制」。",
    sleepNetworkSteps = "1. 打开「设置 → 省电与电池 → 电池设置」\n2. 关闭「锁屏后断开数据」与「锁屏后清理内存」。",
    dataSaverSteps = "1. 打开「安全中心 → 网络助手 → 联网控制」\n2. 确保 Cloudy 允许在后台使用移动数据与 WLAN。",
    recentTaskLockSteps = "进入「最近任务」长按 Cloudy 卡片，点击弹出的「锁定」图标即可防止一键清理暂停播放。",
  )
  DeviceOem.OPPO -> ProtectionGuideTexts(
    autoStartSteps = "1. 打开「设置 → 应用 → 应用管理 → Cloudy → 耗电管理」\n2. 开启「允许完全后台行为」与「允许应用自启动」。",
    sleepNetworkSteps = "1. 打开「设置 → 电池 → 更多设置」\n2. 关闭「睡眠待机优化」，避免锁屏断网导致列表循环无法切歌。",
    dataSaverSteps = "1. 打开「设置 → 移动网络 → 流量管理 → 节省流量」\n2. 在白名单中放行 Cloudy 的后台移动数据使用。",
    recentTaskLockSteps = "进入「最近任务」点击 Cloudy 卡片右上角「⋮」→ 选择「锁定」，避免后台任务被清理。",
  )
  DeviceOem.VIVO -> ProtectionGuideTexts(
    autoStartSteps = "1. 打开「设置 → 应用与权限 → 权限管理 → 自启动」并开启 Cloudy\n2. 进入「电池 → 后台耗电管理 → Cloudy」选择「允许后台高耗电」。",
    sleepNetworkSteps = "1. 打开「设置 → 电池 → 更多设置」\n2. 关闭「睡眠待机优化」，保障息屏时持续拉取下一首音频流。",
    dataSaverSteps = "1. 打开「i 管家 → 流量监控 → 省流量模式」\n2. 将 Cloudy 加入「白名单应用」。",
    recentTaskLockSteps = "进入「最近任务」下拉 Cloudy 卡片（或点击右上角向下箭头选择「锁定」），防止后台清理。",
  )
  DeviceOem.SAMSUNG -> ProtectionGuideTexts(
    autoStartSteps = "1. 打开「设置 → 应用程序 → Cloudy → 电池」\n2. 将电池限制设为「不受限制」，并从「深度休眠应用」中移除 Cloudy。",
    sleepNetworkSteps = "1. 打开「设置 → 电池和设备维护 → 电池 → 后台使用限制」\n2. 关闭「将未使用的应用程序置于休眠状态」或将 Cloudy 加入「永不休眠」。",
    dataSaverSteps = "1. 打开「设置 → 连接 → 流量使用 → 流量节省」\n2. 在「流量节省开启时允许使用的应用」中勾选 Cloudy。",
    recentTaskLockSteps = "进入「最近任务」点击顶部 Cloudy 应用图标 → 选择「保持打开」。",
  )
  DeviceOem.MEIZU -> ProtectionGuideTexts(
    autoStartSteps = "1. 打开「手机管家 → 权限管理 → 后台管理」\n2. 将 Cloudy 设为「保持后台运行」。",
    sleepNetworkSteps = "打开「设置 → 电池 → 省电优化」，确保锁屏不断网并放行 Cloudy。",
    dataSaverSteps = "在「手机管家 → 流量管理」中允许 Cloudy 后台联网。",
    recentTaskLockSteps = "进入「最近任务」长按或下拉 Cloudy 卡片并点击「锁定」。",
  )
  DeviceOem.OTHER -> ProtectionGuideTexts(
    autoStartSteps = "在系统「设置 → 应用 → Cloudy → 电池 / 启动管理」中允许后台运行与关联启动，避免息屏后进程被挂起。",
    sleepNetworkSteps = "在系统「设置 → 电池 / 网络」中开启休眠保持网络连接，关闭激进待机断网策略。",
    dataSaverSteps = "在系统「流量节省程序 / 后台数据」中将 Cloudy 设为不受限制。",
    recentTaskLockSteps = "进入「最近任务」界面锁定 Cloudy 卡片，防止一键清理终止后台播放。",
  )
}

internal object BackgroundProtectionActions {
  private fun tryStart(context: Context, intent: Intent): Boolean = runCatching {
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
  }.isSuccess

  fun openAppDetails(context: Context): Boolean = tryStart(
    context,
    Intent(
      Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
      Uri.fromParts("package", context.packageName, null),
    ),
  )

  fun openBatteryOptimization(context: Context): Boolean {
    if (tryStart(
        context,
        Intent(
          Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
          Uri.parse("package:${context.packageName}"),
        ),
      )
    ) return true
    if (tryStart(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) return true
    return openAppDetails(context)
  }

  fun openAutoStartSettings(context: Context, oem: DeviceOem = detectDeviceOem()): Boolean {
    val candidates: List<Pair<String, String>> = when (oem) {
      DeviceOem.HONOR -> listOf(
        "com.hihonor.systemmanager" to "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        "com.hihonor.systemmanager" to "com.hihonor.systemmanager.optimize.process.ProtectActivity",
      )
      DeviceOem.HUAWEI -> listOf(
        "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity",
      )
      DeviceOem.XIAOMI -> listOf(
        "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
        "com.miui.powerkeeper" to "com.miui.powerkeeper.ui.HiddenAppsConfigActivity",
      )
      DeviceOem.OPPO -> listOf(
        "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
        "com.oplus.battery" to "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity",
        "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
      )
      DeviceOem.VIVO -> listOf(
        "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
        "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
      )
      DeviceOem.SAMSUNG -> listOf(
        "com.samsung.android.lool" to "com.samsung.android.sm.battery.ui.BatteryActivity",
        "com.samsung.android.sm" to "com.samsung.android.sm.battery.ui.BatteryActivity",
      )
      DeviceOem.MEIZU -> listOf(
        "com.meizu.safe" to "com.meizu.safe.permission.SmartBGActivity",
      )
      DeviceOem.OTHER -> emptyList()
    }
    for ((pkg, cls) in candidates) {
      if (tryStart(context, Intent().setComponent(ComponentName(pkg, cls)))) return true
    }
    return openAppDetails(context)
  }

  fun openSleepNetworkSettings(context: Context, oem: DeviceOem = detectDeviceOem()): Boolean {
    val oemPower = when (oem) {
      DeviceOem.HONOR -> listOf(
        "com.hihonor.systemmanager" to "com.hihonor.systemmanager.power.ui.HwPowerManagerActivity",
        "com.huawei.systemmanager" to "com.huawei.systemmanager.power.ui.HwPowerManagerActivity",
      )
      DeviceOem.HUAWEI -> listOf(
        "com.huawei.systemmanager" to "com.huawei.systemmanager.power.ui.HwPowerManagerActivity",
      )
      else -> emptyList()
    }
    for ((pkg, cls) in oemPower) {
      if (tryStart(context, Intent().setComponent(ComponentName(pkg, cls)))) return true
    }
    if (tryStart(context, Intent(Settings.ACTION_WIFI_SETTINGS))) return true
    return tryStart(context, Intent(Settings.ACTION_SETTINGS))
  }

  fun openDataSaverWhitelist(context: Context): Boolean {
    if (tryStart(
        context,
        Intent(
          Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS,
          Uri.parse("package:${context.packageName}"),
        ),
      )
    ) return true
    return openAppDetails(context)
  }

  fun openNotificationSettings(context: Context): Boolean {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
      .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    if (tryStart(context, intent)) return true
    return openAppDetails(context)
  }
}

internal enum class MediaKeyAction {
  NONE,
  PLAY,
  PAUSE,
  NEXT,
  PREVIOUS,
  HEADSET_TOGGLE,
}

internal fun classifyMediaKeyCode(keyCode: Int): MediaKeyAction = when (keyCode) {
  KeyEvent.KEYCODE_MEDIA_NEXT -> MediaKeyAction.NEXT
  KeyEvent.KEYCODE_MEDIA_PREVIOUS -> MediaKeyAction.PREVIOUS
  KeyEvent.KEYCODE_MEDIA_PLAY -> MediaKeyAction.PLAY
  KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> MediaKeyAction.PAUSE
  KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> MediaKeyAction.HEADSET_TOGGLE
  else -> MediaKeyAction.NONE
}

internal enum class HeadsetMultiClickAction {
  TOGGLE_PLAY_PAUSE,
  NEXT,
  PREVIOUS,
}

internal fun resolveHeadsetClickAction(clickCount: Int): HeadsetMultiClickAction = when {
  clickCount >= 3 -> HeadsetMultiClickAction.PREVIOUS
  clickCount == 2 -> HeadsetMultiClickAction.NEXT
  else -> HeadsetMultiClickAction.TOGGLE_PLAY_PAUSE
}

/**
 * Identifies external Bluetooth / AVRCP / automotive / headset hardware controllers so the
 * "蓝牙及线控设备控制" setting can cleanly enable or mute external remote commands without
 * affecting in-app UI or the system notification shade.
 */
internal fun isExternalHardwareController(packageName: String?): Boolean {
  val lower = packageName?.lowercase().orEmpty()
  if (lower.isBlank()) return false
  return "bluetooth" in lower || "avrcp" in lower || "headset" in lower || "projection.gearhead" in lower
}
