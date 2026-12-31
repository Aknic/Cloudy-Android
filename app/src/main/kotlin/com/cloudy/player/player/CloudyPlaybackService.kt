package com.cloudy.player.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.core.content.IntentCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionResult
import com.cloudy.player.CloudyApplication
import com.cloudy.player.MainActivity
import com.cloudy.player.R
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.nio.ByteBuffer

class CloudyPlaybackService : MediaSessionService() {
  private val cloudyApp get() = application as CloudyApplication
  private val outputs get() = cloudyApp.playbackOutputs
  private val playerController get() = cloudyApp.playerController
  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var mediaSession: MediaSession? = null
  private var headsetClickCount = 0
  private var headsetClickJob: Job? = null

  private fun buildCustomButtons(liked: Boolean, playMode: PlayMode): ImmutableList<CommandButton> {
    val likeButton = CommandButton.Builder(
      if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED,
    )
      .setSessionCommand(SessionCommand(ACTION_TOGGLE_LIKE, Bundle.EMPTY))
      .setDisplayName(if (liked) "取消喜欢" else "喜欢")
      .setSlots(CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW)
      .build()

    val (modeIcon, modeLabel) = when (playMode) {
      PlayMode.ORDER -> CommandButton.ICON_REPEAT_OFF to "顺序播放"
      PlayMode.REPEAT_ALL -> CommandButton.ICON_REPEAT_ALL to "列表循环"
      PlayMode.REPEAT_ONE -> CommandButton.ICON_REPEAT_ONE to "单曲循环"
      PlayMode.SHUFFLE -> CommandButton.ICON_SHUFFLE_ON to "随机播放"
    }
    val playModeButton = CommandButton.Builder(modeIcon)
      .setSessionCommand(SessionCommand(ACTION_CYCLE_PLAY_MODE, Bundle.EMPTY))
      .setDisplayName(modeLabel)
      .setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW)
      .build()

    return ImmutableList.of(likeButton, playModeButton)
  }

  private fun currentCustomButtons(): ImmutableList<CommandButton> {
    val state = playerController.state.value
    return buildCustomButtons(state.isCurrentTrackLiked, state.playMode)
  }

  @OptIn(UnstableApi::class)
  private fun ensurePlaybackNotificationChannel() {
    val nm = getSystemService(NotificationManager::class.java) ?: return
    runCatching {
      if (nm.getNotificationChannel(DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID) != null) {
        nm.deleteNotificationChannel(DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID)
      }
    }
    if (nm.getNotificationChannel(PLAYBACK_CHANNEL_ID) != null) return
    val channel = NotificationChannel(
      PLAYBACK_CHANNEL_ID,
      getString(R.string.playback_notification_channel_name),
      NotificationManager.IMPORTANCE_DEFAULT,
    ).apply {
      description = "显示后台音乐播放与切歌控制卡片"
      setShowBadge(false)
      setSound(null, null)
      enableVibration(false)
      enableLights(false)
      lockscreenVisibility = Notification.VISIBILITY_PUBLIC
    }
    nm.createNotificationChannel(channel)
  }

  /**
   * Upgrades Media3's MediaStyle notification so OEM shades (e.g. HarmonyOS 4.2 / MIUI / ColorOS)
   * recognize it as an active top-level transport control instead of a low-priority grouped card.
   */
  @OptIn(UnstableApi::class)
  private fun enhancePlaybackNotification(
    session: MediaSession,
    mediaNotification: MediaNotification,
  ): MediaNotification {
    val player = session.player
    val activePlayback = (player.playWhenReady &&
      player.playbackState != Player.STATE_ENDED &&
      player.playbackState != Player.STATE_IDLE) ||
      playerController.isTransitioning
    val upgraded = runCatching {
      Notification.Builder.recoverBuilder(this, mediaNotification.notification)
        .setCategory(Notification.CATEGORY_TRANSPORT)
        .setOngoing(activePlayback)
        .setOnlyAlertOnce(true)
        .setVisibility(Notification.VISIBILITY_PUBLIC)
        .setGroup(null)
        .build()
    }.getOrElse {
      mediaNotification.notification.apply {
        category = Notification.CATEGORY_TRANSPORT
        visibility = Notification.VISIBILITY_PUBLIC
        flags = (flags or Notification.FLAG_ONLY_ALERT_ONCE).let { f ->
          if (activePlayback) f or Notification.FLAG_ONGOING_EVENT
          else f and Notification.FLAG_ONGOING_EVENT.inv()
        }
      }
    }
    return MediaNotification(mediaNotification.notificationId, upgraded)
  }

  @OptIn(UnstableApi::class)
  override fun onCreate() {
    super.onCreate()
    ensurePlaybackNotificationChannel()
    val audioAttributes = AudioAttributes.Builder()
      .setUsage(C.USAGE_MEDIA)
      .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
      .build()

    val renderers = object : DefaultRenderersFactory(this) {
      override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
      ): AudioSink {
        val tap = TeeAudioProcessor(object : TeeAudioProcessor.AudioBufferSink {
          override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
            LiveSpectrum.reset(sampleRateHz, if (encoding == C.ENCODING_PCM_16BIT) channelCount else 0)
          }

          override fun handleBuffer(buffer: ByteBuffer) = LiveSpectrum.accept(buffer)
        })
        return DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(tap)).build()
      }
    }

    val loadControl = DefaultLoadControl.Builder()
      .setBufferDurationsMs(
        /* minBufferMs = */ 20_000,
        /* maxBufferMs = */ 60_000,
        /* bufferForPlaybackMs = */ 1_500,
        /* bufferForPlaybackAfterRebufferMs = */ 3_000,
      )
      .build()

    val initialAllowSimultaneous = cloudyApp.sessionStore.preferences.value.allowSimultaneousPlayback
    val exoPlayer = ExoPlayer.Builder(this, renderers)
      .setMediaSourceFactory(DefaultMediaSourceFactory(cloudyApp.musicStorage.sources()))
      .setLoadControl(loadControl)
      .setAudioAttributes(audioAttributes, !initialAllowSimultaneous)
      .setHandleAudioBecomingNoisy(true)
      .setWakeMode(C.WAKE_MODE_NETWORK)
      .build()

    outputs.attach(exoPlayer)

    // Wrap ExoPlayer so system media notification, lock screen, and Bluetooth controls
    // ALWAYS expose Previous & Next and route them through PlayerController's queue,
    // and seamlessly resume a restored track on cold start when Play is pressed.
    val sessionPlayer = object : ForwardingPlayer(exoPlayer) {
      override fun getAvailableCommands(): Player.Commands =
        super.getAvailableCommands().buildUpon()
          .add(Player.COMMAND_SEEK_TO_PREVIOUS)
          .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
          .add(Player.COMMAND_SEEK_TO_NEXT)
          .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
          .build()

      override fun isCommandAvailable(command: Int): Boolean = when (command) {
        Player.COMMAND_SEEK_TO_PREVIOUS,
        Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
        Player.COMMAND_SEEK_TO_NEXT,
        Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> true
        else -> super.isCommandAvailable(command)
      }

      override fun hasPreviousMediaItem(): Boolean = playerController.state.value.queue.isNotEmpty()
      override fun hasNextMediaItem(): Boolean = playerController.state.value.queue.isNotEmpty()

      override fun play() {
        if (mediaItemCount == 0 && playerController.hasRestoredTrack()) {
          playerController.resumeRestoredOrPlay()
        } else {
          super.play()
        }
      }

      override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (playWhenReady && mediaItemCount == 0 && playerController.hasRestoredTrack()) {
          playerController.resumeRestoredOrPlay()
        } else {
          super.setPlayWhenReady(playWhenReady)
        }
      }

      override fun seekToPrevious() {
        playerController.playPrevious()
      }

      override fun seekToPreviousMediaItem() {
        playerController.playPrevious()
      }

      override fun seekToNext() {
        playerController.playNext()
      }

      override fun seekToNextMediaItem() {
        playerController.playNext()
      }
    }

    val openAppIntent = PendingIntent.getActivity(
      this,
      0,
      Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      },
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    val sessionExtras = Bundle().apply {
      putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_PREV, true)
      putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_NEXT, true)
    }

    val defaultSessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
      .add(SessionCommand(ACTION_TOGGLE_LIKE, Bundle.EMPTY))
      .add(SessionCommand(ACTION_CYCLE_PLAY_MODE, Bundle.EMPTY))
      .build()

    val callback = object : MediaSession.Callback {
      override fun onConnect(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
      ): MediaSession.ConnectionResult {
        val externalEnabled = cloudyApp.sessionStore.preferences.value.externalMediaControl
        if (!externalEnabled && isExternalHardwareController(controller.packageName)) {
          return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailableSessionCommands(SessionCommands.EMPTY)
            .setAvailablePlayerCommands(Player.Commands.EMPTY)
            .build()
        }
        val buttons = currentCustomButtons()
        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
          .setAvailableSessionCommands(defaultSessionCommands)
          .setMediaButtonPreferences(buttons)
          .setSessionExtras(sessionExtras)
          .build()
      }

      override fun onMediaButtonEvent(
        session: MediaSession,
        controllerInfo: MediaSession.ControllerInfo,
        intent: Intent,
      ): Boolean {
        val event = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
          ?: return super.onMediaButtonEvent(session, controllerInfo, intent)
        val action = classifyMediaKeyCode(event.keyCode)
        if (action == MediaKeyAction.NONE) {
          return super.onMediaButtonEvent(session, controllerInfo, intent)
        }
        if (!cloudyApp.sessionStore.preferences.value.externalMediaControl) {
          // Consume hardware Bluetooth/wired media keys when external control is disabled.
          return true
        }
        if (event.action != KeyEvent.ACTION_DOWN) return true
        if (event.repeatCount > 0) return true

        when (action) {
          MediaKeyAction.NEXT -> {
            headsetClickJob?.cancel()
            headsetClickCount = 0
            playerController.playNext()
          }
          MediaKeyAction.PREVIOUS -> {
            headsetClickJob?.cancel()
            headsetClickCount = 0
            playerController.playPrevious()
          }
          MediaKeyAction.PLAY -> {
            headsetClickJob?.cancel()
            headsetClickCount = 0
            if (playerController.hasRestoredTrack()) playerController.resumeRestoredOrPlay()
            else session.player.play()
          }
          MediaKeyAction.PAUSE -> {
            headsetClickJob?.cancel()
            headsetClickCount = 0
            session.player.pause()
          }
          MediaKeyAction.HEADSET_TOGGLE -> {
            headsetClickCount++
            headsetClickJob?.cancel()
            if (headsetClickCount >= 3) {
              headsetClickCount = 0
              playerController.playPrevious()
            } else {
              val clicks = headsetClickCount
              headsetClickJob = serviceScope.launch {
                delay(HEADSET_MULTI_CLICK_WINDOW_MS)
                headsetClickCount = 0
                when (resolveHeadsetClickAction(clicks)) {
                  HeadsetMultiClickAction.TOGGLE_PLAY_PAUSE -> playerController.togglePlayPause()
                  HeadsetMultiClickAction.NEXT -> playerController.playNext()
                  HeadsetMultiClickAction.PREVIOUS -> playerController.playPrevious()
                }
              }
            }
          }
          MediaKeyAction.NONE -> return false
        }
        return true
      }

      override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle,
      ): ListenableFuture<SessionResult> {
        when (customCommand.customAction) {
          ACTION_TOGGLE_LIKE -> playerController.toggleCurrentTrackLike()
          ACTION_CYCLE_PLAY_MODE -> playerController.cycleNotificationPlayMode()
          else -> return super.onCustomCommand(session, controller, customCommand, args)
        }
        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
      }
    }

    // Order the 5 notification controls left-to-right:
    // [喜欢] [上一首] [暂停/播放] [下一首] [播放顺序切换]
    val baseNotificationProvider = object : DefaultMediaNotificationProvider(
      this,
      { PLAYBACK_NOTIFICATION_ID },
      PLAYBACK_CHANNEL_ID,
      R.string.playback_notification_channel_name,
    ) {
      override fun getMediaButtons(
        session: MediaSession,
        playerCommands: Player.Commands,
        mediaButtonPreferences: ImmutableList<CommandButton>,
        showPauseButton: Boolean,
      ): ImmutableList<CommandButton> {
        val likeBtn = mediaButtonPreferences.firstOrNull {
          it.sessionCommand?.customAction == ACTION_TOGGLE_LIKE
        }
        val modeBtn = mediaButtonPreferences.firstOrNull {
          it.sessionCommand?.customAction == ACTION_CYCLE_PLAY_MODE
        }
        val prevBtn = CommandButton.Builder(CommandButton.ICON_PREVIOUS)
          .setPlayerCommand(Player.COMMAND_SEEK_TO_PREVIOUS)
          .setDisplayName("上一首")
          .setExtras(Bundle().apply { putInt(COMMAND_KEY_COMPACT_VIEW_INDEX, 0) })
          .build()
        val playPauseBtn = CommandButton.Builder(
          if (showPauseButton) CommandButton.ICON_PAUSE else CommandButton.ICON_PLAY,
        )
          .setPlayerCommand(Player.COMMAND_PLAY_PAUSE)
          .setDisplayName(if (showPauseButton) "暂停" else "播放")
          .setExtras(Bundle().apply { putInt(COMMAND_KEY_COMPACT_VIEW_INDEX, 1) })
          .build()
        val nextBtn = CommandButton.Builder(CommandButton.ICON_NEXT)
          .setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT)
          .setDisplayName("下一首")
          .setExtras(Bundle().apply { putInt(COMMAND_KEY_COMPACT_VIEW_INDEX, 2) })
          .build()

        return ImmutableList.builder<CommandButton>().apply {
          if (likeBtn != null) add(likeBtn)
          add(prevBtn)
          add(playPauseBtn)
          add(nextBtn)
          if (modeBtn != null) add(modeBtn)
        }.build()
      }
    }

    setMediaNotificationProvider(object : MediaNotification.Provider {
      override fun createNotification(
        mediaSession: MediaSession,
        customLayout: ImmutableList<CommandButton>,
        actionFactory: MediaNotification.ActionFactory,
        onNotificationChangedCallback: MediaNotification.Provider.Callback,
      ): MediaNotification {
        ensurePlaybackNotificationChannel()
        val wrappedCallback = MediaNotification.Provider.Callback { updated ->
          onNotificationChangedCallback.onNotificationChanged(
            enhancePlaybackNotification(mediaSession, updated),
          )
        }
        val built = baseNotificationProvider.createNotification(
          mediaSession,
          customLayout,
          actionFactory,
          wrappedCallback,
        )
        return enhancePlaybackNotification(mediaSession, built)
      }

      override fun handleCustomCommand(
        session: MediaSession,
        action: String,
        extras: Bundle,
      ): Boolean = baseNotificationProvider.handleCustomCommand(session, action, extras)
    })

    mediaSession = MediaSession.Builder(this, sessionPlayer)
      .setSessionActivity(openAppIntent)
      .setCallback(callback)
      .setSessionExtras(sessionExtras)
      .setMediaButtonPreferences(currentCustomButtons())
      .build()

    // Keep system media notification Like & PlayMode buttons live-synced with playback state.
    serviceScope.launch {
      playerController.state
        .map { Triple(it.currentTrack?.id, it.isCurrentTrackLiked, it.playMode) }
        .distinctUntilChanged()
        .collect { (_, liked, mode) ->
          mediaSession?.setMediaButtonPreferences(buildCustomButtons(liked, mode))
        }
    }

    // Dynamically update ExoPlayer AudioFocus handling when "允许与其他应用同时播放" toggles.
    serviceScope.launch {
      cloudyApp.sessionStore.preferences
        .map { it.allowSimultaneousPlayback }
        .distinctUntilChanged()
        .collect { allowSimultaneous ->
          exoPlayer.setAudioAttributes(audioAttributes, !allowSimultaneous)
        }
    }

    // Dynamically update already-connected Bluetooth / AVRCP controllers when external control toggles.
    serviceScope.launch {
      cloudyApp.sessionStore.preferences
        .map { it.externalMediaControl }
        .distinctUntilChanged()
        .collect { enabled ->
          val session = mediaSession ?: return@collect
          if (!enabled) {
            headsetClickJob?.cancel()
            headsetClickCount = 0
          }
          val playerCmds = if (enabled) sessionPlayer.availableCommands else Player.Commands.EMPTY
          val sessionCmds = if (enabled) defaultSessionCommands else SessionCommands.EMPTY
          session.connectedControllers
            .filter { isExternalHardwareController(it.packageName) }
            .forEach { ctrl ->
              runCatching { session.setAvailableCommands(ctrl, sessionCmds, playerCmds) }
            }
        }
    }
  }

  override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

  override fun onTaskRemoved(rootIntent: Intent?) {
    playerController.persistPlaybackSnapshotSync()
    val player = mediaSession?.player
    val keepAlive = playerController.isTransitioning ||
      (player != null && player.playWhenReady && player.mediaItemCount > 0)
    if (!keepAlive) {
      stopSelf()
    }
  }

  override fun onDestroy() {
    playerController.persistPlaybackSnapshotSync()
    serviceScope.cancel()
    playerController.reports.finish()
    outputs.detach()
    mediaSession?.run {
      player.release()
      release()
    }
    mediaSession = null
    super.onDestroy()
  }

  companion object {
    const val PLAYBACK_CHANNEL_ID = "cloudy_media_playback_v2"
    private const val PLAYBACK_NOTIFICATION_ID = 1001
    private const val HEADSET_MULTI_CLICK_WINDOW_MS = 420L
    const val ACTION_TOGGLE_LIKE = "com.cloudy.player.action.TOGGLE_LIKE"
    const val ACTION_CYCLE_PLAY_MODE = "com.cloudy.player.action.CYCLE_PLAY_MODE"
  }
}
