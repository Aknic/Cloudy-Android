// SPDX-FileCopyrightText: 2026 Cloudy contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
// Android port of nya-owo/cloudy-netease src/ncbl.ts (3bf672a).
package com.cloudy.player.data.netease

import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import org.bouncycastle.crypto.engines.ChaCha7539Engine
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.params.ParametersWithIV

internal object Ncbl {
  private val modulus = BigInteger("fd90bd466ff9bc8a3fec2fbcf263b90d5c564879fa5d7aab89b31c1d5cb4139d", 16)

  // The plugin writes one uncompressed, single-segment Zstandard frame.
  private fun pack(body: ByteArray): ByteArray {
    val n = body.size
    require(n <= 32758)
    val buf = ByteBuffer.allocate(n + if (n < 256) 9 else 10).order(LITTLE_ENDIAN)
    buf.putInt(0xfd2fb528.toInt())
    if (n < 256) buf.put(32).put(n.toByte())
    else buf.put(96).putShort((n - 256).toShort())
    val block = (n shl 3) or 1
    return buf.putShort(block.toShort()).put((block ushr 16).toByte()).put(body).array()
  }

  fun encode(meta: ByteArray, body: ByteArray, randomKey: ByteArray, uuid: ByteArray, seq: Int): ByteArray {
    require(meta.size <= 65461 && randomKey.size == 32 && uuid.size == 16 && seq in 0..65535)
    val packed = pack(body)
    val key = randomKey.clone()
    key[0] = minOf(key[0].toInt() and 255, 162).toByte()
    val raw = BigInteger(1, key).modPow(BigInteger.valueOf(65537), modulus).toByteArray()
    val wrapped = ByteArray(32)
    val count = minOf(32, raw.size)
    raw.copyInto(wrapped, 32 - count, raw.size - count)
    val counter = ByteBuffer.wrap(uuid).order(LITTLE_ENDIAN).getInt(12) ushr 2
    fun encrypt(k: ByteArray, bytes: ByteArray): ByteArray {
      val engine = ChaCha7539Engine()
      engine.init(true, ParametersWithIV(KeyParameter(k), uuid, 0, 12))
      engine.seekTo(counter * 64L)
      return ByteArray(bytes.size).also { engine.processBytes(bytes, 0, bytes.size, it, 0) }
    }
    return ByteBuffer.allocate(74 + meta.size + 6 + packed.size).order(LITTLE_ENDIAN)
      .put("NCBL".toByteArray()).putInt(3).putShort((74 + meta.size).toShort())
      .put(uuid).put(wrapped).putInt(seq).putInt(seq).putInt(packed.size + 6)
      .putShort(0x4343).putShort(meta.size.toShort()).put(encrypt(wrapped, meta))
      .putShort(packed.size.toShort()).putInt(seq).put(encrypt(key, packed)).array()
  }
}
