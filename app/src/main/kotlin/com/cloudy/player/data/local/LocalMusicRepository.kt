package com.cloudy.player.data.local

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.cloudy.player.data.netease.Album
import com.cloudy.player.data.netease.Artist
import com.cloudy.player.data.netease.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LocalMusicRepository(private val context: Context) {

  suspend fun scanLocalTracks(): List<Track> = withContext(Dispatchers.IO) {
    val tracks = mutableListOf<Track>()
    val projection = arrayOf(
      MediaStore.Audio.Media._ID,
      MediaStore.Audio.Media.TITLE,
      MediaStore.Audio.Media.ARTIST,
      MediaStore.Audio.Media.ALBUM,
      MediaStore.Audio.Media.ALBUM_ID,
      MediaStore.Audio.Media.DURATION,
      MediaStore.Audio.Media.MIME_TYPE,
    )
    val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
    val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"
    val albumArtBase = Uri.parse("content://media/external/audio/albumart")

    runCatching {
      context.contentResolver.query(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
        projection,
        selection,
        null,
        sortOrder,
      )?.use { cursor ->
        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
        val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
        val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
        val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
        val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
        val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)

        while (cursor.moveToNext()) {
          val id = cursor.getLong(idCol)
          val duration = cursor.getLong(durCol)
          if (duration < 1000L) continue
          val title = cursor.getString(titleCol).orEmpty().ifBlank { "未知曲目" }
          val artist = cursor.getString(artistCol).orEmpty().let {
            if (it == "<unknown>" || it.isBlank()) "未知歌手" else it
          }
          val albumName = cursor.getString(albumCol).orEmpty().let {
            if (it == "<unknown>" || it.isBlank()) "本地音乐" else it
          }
          val albumId = cursor.getLong(albumIdCol)
          val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
          val artUri = ContentUris.withAppendedId(albumArtBase, albumId).toString()

          tracks += Track(
            id = -id,
            name = title,
            artists = listOf(Artist(id = 0, name = artist)),
            album = Album(id = albumId, name = albumName, picUrl = artUri),
            durationMs = duration,
            localUri = contentUri.toString(),
          )
        }
      }
    }
    tracks
  }
}
