@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.cloudy.player.player

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.widget.Toast
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.*
import com.cloudy.player.CloudyApplication
import com.cloudy.player.data.bilibili.BilibiliMusicApi
import com.cloudy.player.data.netease.*
import com.cloudy.player.data.qq.QqMusicApi
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

private const val MB = 1048576L

// SimpleCache serializes evictor callbacks. The settings screen uses the same lock.
private class AudioLimit(private val limit: () -> Long) : CacheEvictor {
  private val spans = sortedSetOf(compareBy<CacheSpan>({ it.lastTouchTimestamp }, { it.key }, { it.position }))
  override fun requiresCacheSpanTouches() = true
  override fun onCacheInitialized() = Unit
  override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) = Unit
  override fun onSpanAdded(cache: Cache, span: CacheSpan) {
    spans.add(span)
    trim(cache)
  }
  override fun onSpanRemoved(cache: Cache, span: CacheSpan) { spans.remove(span) }
  override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
    spans.remove(oldSpan)
    spans.add(newSpan)
  }
  fun trim(cache: Cache) {
    while (cache.cacheSpace > limit() && spans.isNotEmpty()) cache.removeSpan(spans.first())
  }
}

class MusicStorage(private val app: CloudyApplication) {
  private val evictor = AudioLimit { app.sessionStore.preferences.value.songCacheMb * MB }
  private val cache by lazy { SimpleCache(File(app.cacheDir, "audio"), evictor, StandaloneDatabaseProvider(app)) }
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val downloads = mutableSetOf<Long>()
  private val http = OkHttpClient()

  private fun hostHeadersFor(host: String?): Map<String, String> {
    val lower = host?.lowercase().orEmpty()
    return when {
      lower.endsWith("bilivideo.com") || lower.endsWith("bilivideo.cn") || lower.endsWith("bilibili.com") -> mapOf(
        "Referer" to "https://www.bilibili.com/",
        "Origin" to "https://www.bilibili.com",
        "User-Agent" to BilibiliMusicApi.UA,
      )
      lower.endsWith("qqmusic.qq.com") || lower.endsWith("tc.qq.com") || lower.endsWith("qq.com") -> mapOf(
        "Referer" to "https://y.qq.com/",
        "Origin" to "https://y.qq.com",
        "User-Agent" to QqMusicApi.UA,
      )
      else -> emptyMap()
    }
  }

  fun sources(): DefaultDataSource.Factory {
    val httpFactory = DefaultHttpDataSource.Factory()
      .setConnectTimeoutMs(15_000)
      .setReadTimeoutMs(20_000)
      .setAllowCrossProtocolRedirects(true)
    val headerAware = ResolvingDataSource.Factory(httpFactory) { spec ->
      val headers = hostHeadersFor(spec.uri.host)
      if (headers.isEmpty()) spec else spec.withAdditionalHeaders(headers)
    }
    val audio = CacheDataSource.Factory().setCache(cache)
      .setUpstreamDataSourceFactory(headerAware)
      .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    return DefaultDataSource.Factory(app, audio)
  }

  suspend fun usage(clear: Boolean = false): Long = withContext(Dispatchers.IO) {
    synchronized(cache) {
      if (clear) cache.keys.forEach { cache.removeResource(it) }
      evictor.trim(cache)
      cache.cacheSpace
    }
  }

  fun download(track: Track) = downloadAlbum(listOf(track))

  fun downloadAlbum(tracks: List<Track>) {
    val pending = tracks.filter { !it.isLocal && downloads.add(it.id) }
    if (pending.isEmpty()) return
    val prefs = app.sessionStore.preferences.value
    val owner = app.sessionStore.profile.value?.userId
    Toast.makeText(app, "已加入下载 · ${pending.size} 首", Toast.LENGTH_SHORT).show()
    scope.launch {
      var completed = 0
      var message = ""
      for (track in pending) {
        if (app.sessionStore.profile.value?.userId != owner) {
          message = "账号已切换，已停止下载"
          break
        }
        message = runCatching { saveTrack(track, prefs) }
          .onSuccess { completed++ }
          .getOrElse { it.message ?: "下载失败" }
      }
      withContext(Dispatchers.Main) {
        pending.forEach { downloads.remove(it.id) }
        if (pending.size > 1) message = "下载完成 $completed / ${pending.size} 首" +
          if (completed < pending.size) "，请检查下载权限和存储空间" else ""
        Toast.makeText(app, message, Toast.LENGTH_LONG).show()
      }
    }
  }

  private suspend fun saveTrack(track: Track, prefs: AppPreferences): String {
    val q = prefs.downloadQuality ?: prefs.audioQuality
    val stream = if (track.platform == MusicPlatform.NETEASE) {
      runCatching { app.neteaseApi.downloadSource(track.id, q) }
        .getOrElse { app.multiSource.resolveStream(track, q) }
    } else {
      app.multiSource.resolveStream(track, q)
    }
    val ext = stream.type.filter { it.isLetterOrDigit() }.take(6).ifEmpty { "mp3" }
    val name = "${track.artistNames()} - ${track.name}".map { if (it in "/\\:*?\"<>|" || it.isISOControl()) '_' else it }
      .joinToString("").take(72) + ".$ext"
    val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "audio/mpeg"
    val resolver = app.contentResolver
    val legacy = prefs.downloadTree.isBlank() && Build.VERSION.SDK_INT < 29
    val uri = when {
      prefs.downloadTree.isNotBlank() -> {
        val tree = Uri.parse(prefs.downloadTree)
        DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree,
          DocumentsContract.getTreeDocumentId(tree)), mime, name)
      }
      legacy -> {
        val file = File(app.getExternalFilesDir("Music"), name)
        check(file.createNewFile()) { "文件已存在" }
        Uri.fromFile(file)
      }
      else -> resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
        put("_display_name", name); put("mime_type", mime)
        put("relative_path", "Music/Cloudy Downloads"); put("is_pending", 1)
      })
    } ?: error("无法创建文件，请重新选择目录")
    try {
      val reqBuilder = Request.Builder().url(stream.url)
      stream.headers.forEach { (k, v) -> reqBuilder.header(k, v) }
      http.newCall(reqBuilder.build()).execute().use { response ->
        check(response.isSuccessful && response.header("Content-Type")?.startsWith("text/") != true) { "下载失败" }
        val count = resolver.openOutputStream(uri)?.use { response.body!!.byteStream().copyTo(it) } ?: 0
        check(count > 0 && (stream.size <= 0 || stream.size == count)) { "下载不完整" }
      }
      if (!legacy && prefs.downloadTree.isBlank()) resolver.update(uri, ContentValues().apply { put("is_pending", 0) }, null, null)
    } catch (e: Exception) {
      if (legacy) File(uri.path!!).delete() else resolver.delete(uri, null, null)
      throw e
    }
    return "下载完成 · $name"
  }
}
