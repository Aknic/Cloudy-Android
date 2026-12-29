package com.cloudy.player.player

import com.cloudy.player.data.netease.Track
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class RadioAndWeekTest {
  @Test fun splitAtLocalSundayWithoutLosingTime() {
    val chunks = mutableListOf<Pair<Int,Long>>()
    val weeks = mutableSetOf<String>()
    splitHours(ZonedDateTime.parse("2026-12-20T00:00:03+08:00"), 10000) { date,hour,ms ->
      chunks.add(hour to ms)
      weeks.add(weekStart(date).toString())
    }
    assertEquals(listOf(23 to 7000L,0 to 3000L), chunks)
    assertEquals(setOf("2026-12-13","2026-12-20"),weeks)
  }

  @Test fun fmDoesNotLoopTheLastBatch() {
    val batch = listOf(Track(1),Track(2))
    assertEquals(emptyList<Track>(), radioPicks(batch,batch))
    assertEquals(listOf(Track(3)),radioPicks(batch,batch + listOf(Track(3),Track(3))))
  }
}
