package com.cloudy.player.ui.catalog

import android.content.*
import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.text.*
import android.widget.Toast
import androidx.core.content.FileProvider
import coil.imageLoader
import coil.request.ImageRequest
import com.cloudy.player.data.netease.Track
import kotlinx.coroutines.*
import java.io.File

internal fun sendMusic(context: Context, target: String, text: String, image: Uri?) {
  val send = Intent(Intent.ACTION_SEND).apply {
    type = if (image == null) "text/plain" else "image/jpeg"
    putExtra(Intent.EXTRA_TEXT,text)
    if (image != null) {
      putExtra(Intent.EXTRA_STREAM,image)
      clipData = ClipData.newUri(context.contentResolver,"Cloudy",image)
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
  }
  val direct = Intent(send)
  when(target) {
    "QQ 好友" -> direct.setPackage("com.tencent.mobileqq")
    "QQ 空间" -> direct.setPackage("com.qzone")
    "微信好友" -> direct.setClassName("com.tencent.mm","com.tencent.mm.ui.tools.ShareImgUI")
    "朋友圈" -> direct.setClassName("com.tencent.mm","com.tencent.mm.ui.tools.ShareToTimeLineUI")
  }
  if (target != "系统分享" && !(image == null && target == "朋友圈") &&
    runCatching { context.startActivity(direct) }.isSuccess) return
  if (target != "系统分享") Toast.makeText(context,"目标不可直接打开，请在系统分享中选择，朋友圈建议使用图片",Toast.LENGTH_LONG).show()
  context.startActivity(Intent.createChooser(send,"分享歌曲"))
}

internal suspend fun musicCard(context: Context, track: Track, lyric: String?): Uri = withContext(Dispatchers.IO) {
  val cover = (context.imageLoader.execute(ImageRequest.Builder(context).data(track.coverUrl(960))
    .allowHardware(false).size(960).build()).drawable as? BitmapDrawable)?.bitmap
  val card = Bitmap.createBitmap(1080,1350,Bitmap.Config.ARGB_8888)
  val canvas = Canvas(card)
  val brush = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
  val tone = cover?.getPixel(cover.width/2,cover.height/3) ?: 0xff563956.toInt()
  brush.shader = LinearGradient(0f,0f,1080f,1350f,tone,0xff12131c.toInt(),Shader.TileMode.CLAMP)
  canvas.drawPaint(brush)
  canvas.drawColor(0x72000000)
  brush.shader = null
  fun label(text: String, y: Float, size: Float, bold: Boolean = false, count: Int = 1) {
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      textSize = size; color = Color.WHITE; isFakeBoldText = bold
    }
    val layout = StaticLayout.Builder.obtain(text,0,text.length,paint,916).setMaxLines(count)
      .setEllipsize(TextUtils.TruncateAt.END).build()
    canvas.save(); canvas.translate(82f,y); layout.draw(canvas); canvas.restore()
  }
  label("C L O U D Y     /     NOW PLAYING",54f,25f,true)
  val side = if (lyric == null) 876f else 482f
  val bounds = RectF(82f,140f,82f + side,140f + side)
  canvas.save()
  canvas.clipPath(Path().apply { addRoundRect(bounds,38f,38f,Path.Direction.CW) })
  if (cover != null) canvas.drawBitmap(cover,null,bounds,brush)
  else { canvas.drawColor(0x30ffffff); label("♫",220f,210f) }
  canvas.restore()
  if (lyric != null) label("“$lyric”",685f,61f,true,4)
  label(track.name,1060f,56f,true)
  label(track.artistNames(),1145f,39f)
  brush.color = 0x75ffffff
  canvas.drawRect(82f,1240f,998f,1244f,brush)
  brush.color = Color.WHITE
  canvas.drawRect(82f,1240f,413f,1244f,brush)
  val dir = File(context.cacheDir,"cards").apply { mkdirs() }
  dir.listFiles()?.filter { it.lastModified() < System.currentTimeMillis()-86400000L }?.forEach { it.delete() }
  val file = File.createTempFile("music-", ".jpg",dir)
  file.outputStream().use { check(card.compress(Bitmap.CompressFormat.JPEG,94,it)) }
  card.recycle()
  FileProvider.getUriForFile(context,context.packageName + ".cards",file)
}
