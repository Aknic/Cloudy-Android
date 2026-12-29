// SPDX-License-Identifier: AGPL-3.0-or-later
package com.cloudy.player.data.netease

import okio.ByteString.Companion.decodeHex
import org.junit.Assert.*
import org.junit.Test

class NcblTest {
  // From cloudy-netease 3bf672a, tests/fixtures/ncbl.json (synthetic data).
  @Test fun matchesPluginFixture() {
    val actual = Ncbl.encode("""{"MUSIC_U":"u","os":"pc"}""".toByteArray(), "x".toByteArray(),
      "6186abd0f51a3f6489aed3f81d42678cb1d6fb20456a8fb4d9fe23486d92b7dc".decodeHex().toByteArray(),
      "05101b26313c47525d68737e89949faa".decodeHex().toByteArray(), 4660)
    assertArrayEquals("4e43424c03000000630005101b26313c47525d68737e89949faad79addc4c8081e11e319e33340883e50a148ba05fa8c051eef36e45e346c7b74341200003412000010000000434319003ae9fac7623bd59695eb749ad33f383e8ea78682927bd352740a0034120000bd72e96aa7cc39b51407".decodeHex().toByteArray(), actual)
  }
}
