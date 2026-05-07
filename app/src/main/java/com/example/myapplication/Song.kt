package com.example.myapplication

import android.net.Uri

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val duration: Long,       // milliseconds
    val path: String,
    val albumArtUri: Uri? = null
) {
    val displayTitle: String
        get() = title.ifBlank { "Unknown Title" }

    val displayArtist: String
        get() = artist.ifBlank { "Unknown Artist" }

    val displayAlbum: String
        get() = album.ifBlank { "Unknown Album" }
}
