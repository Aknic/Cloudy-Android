package com.cloudy.player.player

import android.content.Context
import android.os.SystemClock
import java.time.LocalDate
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import com.cloudy.player.data.netease.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal fun weekStart(day: LocalDate): LocalDate = day.minusDays((day.dayOfWeek.value % 7).toLong())

internal data class ListenRow(val date: LocalDate, val hour: Int, val ms: Long, val plays: Int, val track: Track?)

internal fun splitHours(end: java.time.ZonedDateTime, duration: Long, emit: (LocalDate,Int,Long) -> Unit) {
  var begin = end.minus(duration, java.time.temporal.ChronoUnit.MILLIS)
  while (begin < end) {
    val next = minOf(end,begin.truncatedTo(java.time.temporal.ChronoUnit.HOURS).plusHours(1))
    emit(begin.toLocalDate(), begin.hour, java.time.Duration.between(begin,next).toMillis())
    begin = next
  }
}

internal class ListeningWeek(context: Context) {
  private val db = object : android.database.sqlite.SQLiteOpenHelper(context, "listening.db", null, 2) {
    override fun onCreate(db: android.database.sqlite.SQLiteDatabase) {
      db.execSQL("CREATE TABLE listens(day TEXT,h INTEGER,k TEXT,ms INTEGER,n INTEGER,song TEXT,PRIMARY KEY(day,h,k))")
      db.execSQL("CREATE TABLE IF NOT EXISTS recent_plays(k TEXT PRIMARY KEY,song TEXT,played_at INTEGER)")
      val old = context.getSharedPreferences("listening_week", Context.MODE_PRIVATE)
      val start = old.getString("week",null)?.let { LocalDate.parse(it) } ?: return
      for (i in 0..6) {
        val duration = old.getLong("day$i",0)
        if (duration > 0) db.execSQL("INSERT INTO listens VALUES(?,-1,'',?,0,NULL)",arrayOf<Any>(start.plusDays(i.toLong()).toString(),duration))
      }
    }
    override fun onUpgrade(db: android.database.sqlite.SQLiteDatabase, oldVersion: Int, newVersion: Int) {
      if (oldVersion < 2) {
        db.execSQL("CREATE TABLE IF NOT EXISTS recent_plays(k TEXT PRIMARY KEY,song TEXT,played_at INTEGER)")
      }
    }
    override fun onDowngrade(db: android.database.sqlite.SQLiteDatabase, oldVersion: Int, newVersion: Int) {
      // Preserve shared listening history across Cloudy (main) and Cloudy Mochi (mochi) overwrites.
      db.execSQL("CREATE TABLE IF NOT EXISTS recent_plays(k TEXT PRIMARY KEY,song TEXT,played_at INTEGER)")
    }
  }
  private val worker = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(1)
  private val scope = kotlinx.coroutines.CoroutineScope(worker + kotlinx.coroutines.SupervisorJob())
  private val totals = MutableStateFlow(List(7) { 0L })
  val days = totals.asStateFlow()
  private var track: Track? = null
  private var since: Long? = null
  private var first = true
  init { scope.launch { refresh() } }

  private fun refresh() {
    val start = weekStart(LocalDate.now())
    val values = MutableList(7) { 0L }
    db.readableDatabase.rawQuery("SELECT day,sum(ms) FROM listens WHERE day BETWEEN ? AND ? GROUP BY day",
      arrayOf(start.toString(),start.plusDays(6).toString())).use { c ->
      while (c.moveToNext()) values[LocalDate.parse(c.getString(0)).dayOfWeek.value % 7] = c.getLong(1)
    }
    totals.value = values
  }

  fun select(next: Track) {
    update(false)
    track = next
    first = true
  }

  fun update(playing: Boolean) {
    val now = SystemClock.elapsedRealtime()
    val previous = since
    if (playing && previous != null && now - previous < 10000L) return
    since = if (playing) now else null
    val song = track ?: return
    if (previous == null || now <= previous) return
    val end = java.time.ZonedDateTime.now()
    val duration = now - previous
    val count = if (first) 1 else 0
    first = false
    scope.launch {
      val key = "${song.effectivePlatform.id}:${song.id}"
      val json = Json.encodeToString(Track.serializer(),song)
      var n = count
      val sql = db.writableDatabase
      sql.beginTransaction()
      try {
        splitHours(end,duration) { date,hour,ms ->
          val day = date.toString()
          sql.execSQL("INSERT OR IGNORE INTO listens VALUES(?,?,?,0,0,?)",arrayOf<Any>(day,hour,key,json))
          sql.execSQL("UPDATE listens SET ms=ms+?,n=n+? WHERE day=? AND h=? AND k=?",arrayOf<Any>(ms,n,day,hour,key))
          n = 0
        }
        sql.setTransactionSuccessful()
      } finally { sql.endTransaction() }
      refresh()
    }
  }

  suspend fun rows() = kotlinx.coroutines.withContext(worker) {
    val result = mutableListOf<ListenRow>()
    db.readableDatabase.rawQuery("SELECT day,h,ms,n,song FROM listens ORDER BY day DESC",null).use { c ->
      while (c.moveToNext()) result.add(ListenRow(LocalDate.parse(c.getString(0)),c.getInt(1),c.getLong(2),c.getInt(3),
        c.getString(4)?.let { runCatching { Json.decodeFromString(Track.serializer(),it) }.getOrNull() }))
    }
    result
  }
}
