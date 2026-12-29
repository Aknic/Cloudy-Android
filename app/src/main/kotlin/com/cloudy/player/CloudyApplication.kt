package com.cloudy.player

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import com.cloudy.player.data.bilibili.BilibiliMusicApi
import com.cloudy.player.data.local.LocalMusicRepository
import com.cloudy.player.data.multi.MultiAccountStore
import com.cloudy.player.data.multi.MultiSourceRepository
import com.cloudy.player.data.netease.NeteaseApi
import com.cloudy.player.data.netease.SessionStore
import com.cloudy.player.data.qq.QqMusicApi
import com.cloudy.player.player.PlayerController
import okhttp3.OkHttpClient
import java.io.File

class CloudyApplication : Application(), ImageLoaderFactory {
  internal val together by lazy { com.cloudy.player.player.Together(this) }
  internal val playbackOutputs by lazy { com.cloudy.player.player.PlaybackOutputs(this) }
  val musicStorage by lazy { com.cloudy.player.player.MusicStorage(this) }
  lateinit var sessionStore: SessionStore
    private set
  lateinit var multiAccountStore: MultiAccountStore
    private set
  lateinit var neteaseApi: NeteaseApi
    private set
  lateinit var qqMusicApi: QqMusicApi
    private set
  lateinit var bilibiliMusicApi: BilibiliMusicApi
    private set
  lateinit var multiSource: MultiSourceRepository
    private set
  val playlistScrollStore = com.cloudy.player.data.multi.PlaylistScrollStateStore()
  val libraryDiskCache by lazy { com.cloudy.player.data.multi.LibraryDiskCache(File(cacheDir, "library_snapshots")) }
  lateinit var localMusicRepository: LocalMusicRepository
    private set
  lateinit var playerController: PlayerController
    private set

  override fun onCreate() {
    super.onCreate()
    sessionStore = SessionStore(this)
    multiAccountStore = MultiAccountStore(this)
    neteaseApi = NeteaseApi(sessionStore)
    qqMusicApi = QqMusicApi(multiAccountStore, this)
    bilibiliMusicApi = BilibiliMusicApi(multiAccountStore)
    multiSource = MultiSourceRepository(neteaseApi, qqMusicApi, bilibiliMusicApi, multiAccountStore,
      com.cloudy.player.data.multi.builtInSources(neteaseApi, qqMusicApi, bilibiliMusicApi))
    localMusicRepository = LocalMusicRepository(this)
    playerController = PlayerController(this, neteaseApi, sessionStore, multiSource, multiAccountStore, qqMusicApi)
  }

  fun coverCacheDir(): File = File(cacheDir, "image_cache")

  override fun newImageLoader(): ImageLoader {
    val coverLimitMb = runCatching { sessionStore.preferences.value.coverCacheMb }
      .getOrDefault(256)
      .coerceIn(64, 1024)
    val imageHttp = OkHttpClient.Builder()
      .addInterceptor { chain ->
        val req = chain.request()
        val host = req.url.host.lowercase()
        val builder = req.newBuilder()
        when {
          host.endsWith("hdslb.com") || host.endsWith("biliimg.com") || host.endsWith("bilibili.com") -> {
            builder.header("Referer", "https://www.bilibili.com/")
            builder.header("User-Agent", BilibiliMusicApi.UA)
            builder.header("Accept", "image/webp,image/jpeg,image/png,*/*")
          }
          host.endsWith("gtimg.cn") || host.endsWith("qq.com") -> {
            builder.header("Referer", "https://y.qq.com/")
            builder.header("User-Agent", QqMusicApi.UA)
          }
        }
        val request = builder.build()
        if (host !in setOf("i0.hdslb.com", "i1.hdslb.com", "i2.hdslb.com") ||
          !req.url.encodedPath.startsWith("/bfs/") || req.url.query != null) {
          return@addInterceptor chain.proceed(request)
        }
        // Only public Bilibili image paths are mirrored across these CDN hosts.
        val fast = chain.withConnectTimeout(1800, java.util.concurrent.TimeUnit.MILLISECONDS)
          .withReadTimeout(2500, java.util.concurrent.TimeUnit.MILLISECONDS)
        val response = try {
          fast.proceed(request)
        } catch (e: java.io.IOException) {
          if (chain.call().isCanceled()) throw e
          null
        }
        if (response != null && response.isSuccessful) return@addInterceptor response
        val alternate = if (host == "i0.hdslb.com") "i1.hdslb.com" else "i0.hdslb.com"
        val url = req.url.newBuilder().host(alternate)
        if (response?.code in listOf(400, 404, 415) && req.url.encodedPath.endsWith("_1c_1s.webp")) {
          url.encodedPath(req.url.encodedPath.substringBeforeLast('@'))
        }
        response?.close()
        chain.proceed(builder.url(url.build()).removeHeader("Cookie").removeHeader("Authorization").build())
      }
      .build()
    return ImageLoader.Builder(this)
      .okHttpClient(imageHttp)
      .diskCache {
        DiskCache.Builder()
          .directory(coverCacheDir())
          .maxSizeBytes(coverLimitMb * 1048576L)
          .build()
      }
      .crossfade(false)
      .build()
  }
}
