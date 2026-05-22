package com.example.myapplication

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore

object SongLoader {

    fun loadSongsFromDevice(context: Context): List<Song> {
        val songs = mutableListOf<Song>()

        val sharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val folderUris = sharedPreferences.getStringSet("music_folders", emptySet()) ?: emptySet()

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.ALBUM_ID
        )

        var selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 60000"
        val selectionArgs = mutableListOf<String>()

        if (folderUris.isNotEmpty()) {
            val folderPaths = folderUris.mapNotNull { uriString ->
                getPathFromUri(Uri.parse(uriString))
            }

            if (folderPaths.isNotEmpty()) {
                val pathSelection = folderPaths.joinToString(" OR ") {
                    "${MediaStore.Audio.Media.DATA} LIKE ?"
                }
                selection += " AND ($pathSelection)"
                folderPaths.forEach { selectionArgs.add("$it%") }
            }
        }

        val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"

        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            if (selectionArgs.isEmpty()) null else selectionArgs.toTypedArray(),
            sortOrder
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val albumId = cursor.getLong(albumIdCol)
                val albumArtUri = ContentUris.withAppendedId(
                    Uri.parse("content://media/external/audio/albumart"),
                    albumId
                )

                songs.add(
                    Song(
                        id = id,
                        title = cursor.getString(titleCol) ?: "Unknown",
                        artist = cursor.getString(artistCol) ?: "Unknown Artist",
                        album = cursor.getString(albumCol) ?: "Unknown Album",
                        duration = cursor.getLong(durationCol),
                        path = cursor.getString(dataCol) ?: "",
                        albumArtUri = albumArtUri
                    )
                )
            }
        }

        return songs
    }

    private fun getPathFromUri(uri: Uri): String? {
        if ("com.android.externalstorage.documents" == uri.authority) {
            val docId = DocumentsContract.getTreeDocumentId(uri)
            val split = docId.split(":")
            val type = split[0]
            if ("primary".equals(type, ignoreCase = true)) {
                return if (split.size > 1) {
                    "/storage/emulated/0/${split[1]}/"
                } else {
                    "/storage/emulated/0/"
                }
            } else {
                // Secondary SD card
                return "/storage/$type/${if (split.size > 1) split[1] else ""}/"
            }
        }
        return null
    }

    fun getAlbumArt(context: Context, uri: Uri, reqWidth: Int = 256, reqHeight: Int = 256): Bitmap? {
        return try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }

            fun getStream(): java.io.InputStream? {
                return if (context.contentResolver.getType(uri)?.startsWith("audio/") == true || 
                                     uri.path?.endsWith(".mp3") == true || 
                                     uri.path?.endsWith(".m4a") == true) {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context, uri)
                        val art = retriever.embeddedPicture
                        if (art != null) art.inputStream() else null
                    } catch (_: Exception) {
                        null
                    } finally {
                        retriever.release()
                    }
                } else {
                    context.contentResolver.openInputStream(uri)
                }
            }

            getStream()?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            }

            if (options.outWidth <= 0 || options.outHeight <= 0) return null

            options.inSampleSize = calculateInSampleSize(options, reqWidth, reqHeight)
            options.inJustDecodeBounds = false

            getStream()?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun calculateInSampleSize(options: BitmapFactory.Options, reqWidth: Int, reqHeight: Int): Int {
        val (height: Int, width: Int) = options.run { outHeight to outWidth }
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            val halfHeight: Int = height / 2
            val halfWidth: Int = width / 2
            while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }
}
