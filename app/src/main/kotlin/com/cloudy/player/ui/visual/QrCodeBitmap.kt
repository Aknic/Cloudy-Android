package com.cloudy.player.ui.visual

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

fun generateQrBitmap(content: String, sizePx: Int = 512): ImageBitmap {
  val hints = mapOf(
    EncodeHintType.MARGIN to 1,
    EncodeHintType.CHARACTER_SET to "UTF-8",
  )
  val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
  val pixels = IntArray(sizePx * sizePx)
  for (y in 0 until sizePx) {
    val offset = y * sizePx
    for (x in 0 until sizePx) {
      pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
    }
  }
  val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
  bmp.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
  return bmp.asImageBitmap()
}
