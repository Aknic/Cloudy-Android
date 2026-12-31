package com.cloudy.player.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cloudy.player.player.BackgroundProtectionActions
import com.cloudy.player.player.inspectBackgroundProtection
import com.cloudy.player.player.protectionGuidesFor
import com.cloudy.player.ui.visual.CloudyGrowDialog
import com.cloudy.player.ui.visual.GlassPlace
import com.cloudy.player.ui.visual.GlassSurface
import com.cloudy.player.ui.visual.LocalWindowScene
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton

@Composable
internal fun BackgroundProtectionDialog(
  visible: Boolean,
  anchorBounds: Rect?,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  var refreshTick by remember { mutableIntStateOf(0) }

  DisposableEffect(lifecycleOwner, visible) {
    if (!visible) return@DisposableEffect onDispose {}
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) refreshTick++
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  CloudyGrowDialog(
    visible = visible,
    onDismiss = onDismiss,
    anchorBounds = anchorBounds,
  ) {
    val status = remember(context, refreshTick, visible) { inspectBackgroundProtection(context) }
    val guides = remember(status.oem) { protectionGuidesFor(status.oem) }
    var expandedGuideKey by remember { mutableStateOf<String?>(null) }

    GlassSurface(
      place = GlassPlace.DIALOG,
      source = LocalWindowScene.current,
      corner = 24.dp,
      modifier = Modifier
        .align(Alignment.Center)
        .padding(horizontal = 16.dp, vertical = 24.dp)
        .widthIn(max = 540.dp)
        .fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(max = 640.dp)
          .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "后台播放保护配置",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
          )
          MochiIconButton(onClick = { refreshTick++ }, size = 34.dp, style = MochiButtonStyle.Text) {
            Icon(Icons.Rounded.Refresh, contentDescription = "刷新检测", modifier = Modifier.size(18.dp))
          }
          MochiIconButton(onClick = onDismiss, size = 34.dp, style = MochiButtonStyle.Text) {
            Icon(Icons.Rounded.Close, contentDescription = "关闭", modifier = Modifier.size(18.dp))
          }
        }

        Text(
          text = "由于 Android / 鸿蒙系统对后台进程的限制，Cloudy 在后台或锁屏状态播放时可能出现播放暂停、卡顿或列表循环未自动切歌等问题，可通过以下系统配置优化。",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          lineHeight = 18.sp,
        )

        Column(
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          ProtectionChecklistItem(
            title = "忽略电池优化【重要】",
            description = "允许 Cloudy 忽略系统电池限制，保持后台与息屏稳定运行，减少播停与切歌延迟。",
            actionLabel = if (status.ignoringBatteryOptimization) "已关闭" else "去关闭",
            completed = status.ignoringBatteryOptimization,
            onAction = {
              BackgroundProtectionActions.openBatteryOptimization(context)
              refreshTick++
            },
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))

          ProtectionChecklistItem(
            title = "启动管理【${status.oem.displayName}强烈推荐】",
            description = "建议将 Cloudy 加入后台运行 / 关联启动白名单（系统默认“自动管理”常会挂起后台切歌），仅用于保障播放稳定性。",
            actionLabel = if (expandedGuideKey == "autostart") "收起教程" else "看教程",
            completed = false,
            onAction = { expandedGuideKey = if (expandedGuideKey == "autostart") null else "autostart" },
            guideExpanded = expandedGuideKey == "autostart",
            guideText = guides.autoStartSteps,
            directSettingsLabel = "尝试直达系统启动管理",
            onDirectSettings = { BackgroundProtectionActions.openAutoStartSettings(context, status.oem) },
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))

          ProtectionChecklistItem(
            title = "休眠保持网络连接【重要】",
            description = "若锁屏后出现网络异常或列表循环无法切到下一首，请确认已开启“休眠时始终保持网络连接”。",
            actionLabel = if (expandedGuideKey == "sleepnet") "收起教程" else "看教程",
            completed = false,
            onAction = { expandedGuideKey = if (expandedGuideKey == "sleepnet") null else "sleepnet" },
            guideExpanded = expandedGuideKey == "sleepnet",
            guideText = guides.sleepNetworkSteps,
            directSettingsLabel = "前往电池 / 网络设置",
            onDirectSettings = { BackgroundProtectionActions.openSleepNetworkSettings(context, status.oem) },
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))

          ProtectionChecklistItem(
            title = "智能省流量",
            description = "系统省流量模式可能阻止后台拉取移动网络音频流，导致卡顿或切歌中断，建议将 Cloudy 设为不受限制。",
            actionLabel = if (status.backgroundDataUnrestricted) "已放行" else "去放行",
            completed = status.backgroundDataUnrestricted,
            onAction = {
              if (!status.backgroundDataUnrestricted) {
                BackgroundProtectionActions.openDataSaverWhitelist(context)
                refreshTick++
              } else {
                expandedGuideKey = if (expandedGuideKey == "datasaver") null else "datasaver"
              }
            },
            guideExpanded = expandedGuideKey == "datasaver",
            guideText = guides.dataSaverSteps,
            directSettingsLabel = "打开后台流量白名单",
            onDirectSettings = { BackgroundProtectionActions.openDataSaverWhitelist(context) },
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))

          ProtectionChecklistItem(
            title = "后台任务加锁",
            description = "在系统「最近任务」中为 Cloudy 加锁，可避免一键清理终止后台播放进程。",
            actionLabel = if (expandedGuideKey == "tasklock") "收起教程" else "看教程",
            completed = false,
            onAction = { expandedGuideKey = if (expandedGuideKey == "tasklock") null else "tasklock" },
            guideExpanded = expandedGuideKey == "tasklock",
            guideText = guides.recentTaskLockSteps,
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))

          ProtectionChecklistItem(
            title = "后台播放通知权限【重要】",
            description = "保持媒体前台通知开启，既可让锁屏与下拉控制栏正常展示，也能显著提高后台服务保活优先级。",
            actionLabel = if (status.notificationsEnabled) "已设置" else "去开启",
            completed = status.notificationsEnabled,
            onAction = {
              BackgroundProtectionActions.openNotificationSettings(context)
              refreshTick++
            },
          )
          Spacer(Modifier.height(4.dp))
        }
      }
    }
  }
}

@Composable
private fun ProtectionChecklistItem(
  title: String,
  description: String,
  actionLabel: String,
  completed: Boolean,
  onAction: () -> Unit,
  guideExpanded: Boolean = false,
  guideText: String? = null,
  directSettingsLabel: String? = null,
  onDirectSettings: (() -> Unit)? = null,
) {
  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.weight(1f),
      )
      val pillColor = if (completed) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
      } else {
        MaterialTheme.colorScheme.primary
      }
      val pillInk = if (completed) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.78f)
      } else {
        MaterialTheme.colorScheme.onPrimary
      }
      Box(
        modifier = Modifier
          .clip(RoundedCornerShape(999.dp))
          .background(pillColor)
          .clickable(onClick = onAction)
          .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = actionLabel,
          color = pillInk,
          fontSize = 12.sp,
          fontWeight = FontWeight.SemiBold,
        )
      }
    }

    Text(
      text = description,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      lineHeight = 18.sp,
    )

    AnimatedVisibility(visible = guideExpanded && !guideText.isNullOrBlank()) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(12.dp))
          .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
          .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = guideText.orEmpty(),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurface,
          lineHeight = 19.sp,
        )
        if (directSettingsLabel != null && onDirectSettings != null) {
          MochiButton(
            onClick = onDirectSettings,
            style = MochiButtonStyle.Tonal,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          ) {
            Text(directSettingsLabel, fontSize = 12.sp)
          }
        }
      }
    }
  }
}
