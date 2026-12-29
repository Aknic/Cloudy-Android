package com.cloudy.player.data.qq

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

// QQ web client interoperability, adapted from Cloudy-Multi ag1.go and
// qmweb-sign © 2024 Jixun Wu (MIT). See assets/licenses/QMWEB-SIGN-LICENSE.txt.
internal object QqPlaylistRequest {
  private val random = SecureRandom()
  private val key = SecretKeySpec(bytes(189,48,95,16,208,255,116,182,239,84,218,184,53,181,225,207), "AES")
  private val responseMask = bytes(122,63,140,29,94,155,47,10,108,77,126,139,31,58,92,157,14,43,111,74,129)
  private val signatureMask = bytes(89,39,179,150,218,82,58,252,177,52,186,123,120,64,242,133,143,161,121,179)

  private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
  private fun applyMask(input: ByteArray, mask: ByteArray) = ByteArray(input.size) {
    (input[it].toInt() xor mask[it % mask.size].toInt()).toByte()
  }

  fun url(body: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-1").digest(body)
    val hex = digest.joinToString("") { "%02x".format(it) }
    fun part(vararg indices: Int) = indices.map { hex[it] }.joinToString("")
    val token = Base64.getEncoder().withoutPadding().encodeToString(applyMask(digest,signatureMask))
      .filter { it.isLetterOrDigit() }.lowercase()
    val sign = "zzc" + part(23,14,6,36,16,7,19) + token + part(16,1,32,12,19,27,8,5)
    return "https://u6.y.qq.com/cgi-bin/musics.fcg?_=${System.currentTimeMillis()}&encoding=ag-1&sign=$sign"
  }

  fun encode(body: ByteArray): ByteArray {
    val iv = ByteArray(12).also(random::nextBytes)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
    return Base64.getEncoder().encode(iv + cipher.doFinal(body))
  }

  fun decode(body: ByteArray) = applyMask(body, responseMask).decodeToString()
}
