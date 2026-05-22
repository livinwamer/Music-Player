package com.example.myapplication

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.AudioEffect
import android.graphics.Bitmap
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.content.edit
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver
import android.media.MediaMetadataRetriever
import android.util.LruCache
import android.provider.MediaStore
import android.content.ContentUris

class MusicService : Service(), AudioManager.OnAudioFocusChangeListener {

    companion object {
        const val REPEAT_NONE = 0
        const val REPEAT_ALL = 1
        const val REPEAT_ONE = 2

        const val NOTIFICATION_ID = 1
        const val CHANNEL_ID = "MusicPlayerChannel"

        const val ACTION_PLAY_PAUSE = "ACTION_PLAY_PAUSE"
        const val ACTION_NEXT = "ACTION_NEXT"
        const val ACTION_PREVIOUS = "ACTION_PREVIOUS"
        const val ACTION_STOP = "ACTION_STOP"
        const val ACTION_SET_SLEEP_TIMER = "ACTION_SET_SLEEP_TIMER"
        const val EXTRA_TIMER_DURATION = "EXTRA_TIMER_DURATION"
    }

    interface MusicCallback {
        fun onSongChanged(song: Song, position: Int)
        fun onPlaybackStateChanged(isPlaying: Boolean)
        fun onProgressUpdate(currentPosition: Int)
    }

    private val binder = MusicBinder()
    private var mediaPlayer: MediaPlayer? = null
    private var songs: List<Song> = emptyList()
    private var currentIndex = 0
    private var isShuffled = false
    private var repeatMode = REPEAT_NONE
    private var callback: MusicCallback? = null
    private val handler = Handler(Looper.getMainLooper())
    private var shuffledIndices: MutableList<Int> = mutableListOf()
    
    private var sleepTimerHandler: Handler? = null
    private var sleepTimerRunnable: Runnable? = null

    private lateinit var audioManager: AudioManager
    private var focusRequest: AudioFocusRequest? = null
    
    private var mediaSession: MediaSessionCompat? = null

    private val albumArtCache = LruCache<String, Bitmap>(10)

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                if (isPlaying()) togglePlayPause()
            }
        }
    }

    inner class MusicBinder : Binder() {
        fun getService(): MusicService = this@MusicService
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        
        // Load shuffle state
        val sharedPreferences = getSharedPreferences("settings", Context.MODE_PRIVATE)
        isShuffled = sharedPreferences.getBoolean("shuffle_state", false)
        
        setupMediaSession()
        createNotificationChannel()
        startProgressUpdater()
        
        registerReceiver(becomingNoisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
    }

    private fun saveShuffleState() {
        val sharedPreferences = getSharedPreferences("settings", Context.MODE_PRIVATE)
        sharedPreferences.edit {
            putBoolean("shuffle_state", isShuffled)
        }
    }

    private fun saveLastPlayedState() {
        val sharedPreferences = getSharedPreferences("settings", Context.MODE_PRIVATE)
        val song = songs.getOrNull(currentIndex)
        sharedPreferences.edit {
            putLong("last_song_id", song?.id ?: -1L)
            putInt("last_position", mediaPlayer?.currentPosition ?: 0)
        }
    }

    private fun setupMediaSession() {
        val mediaButtonIntent = Intent(Intent.ACTION_MEDIA_BUTTON, null, this, MediaButtonReceiver::class.java)
        val mediaButtonPendingIntent = PendingIntent.getBroadcast(this, 0, mediaButtonIntent, PendingIntent.FLAG_IMMUTABLE)

        mediaSession = MediaSessionCompat(this, "MusicService").apply {
            setMediaButtonReceiver(mediaButtonPendingIntent)
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    if (!isPlaying()) togglePlayPause()
                }
                override fun onPause() {
                    if (isPlaying()) togglePlayPause()
                }
                override fun onSkipToNext() = playNext()
                override fun onSkipToPrevious() = playPrevious()
                override fun onSeekTo(pos: Long) = seekTo(pos.toInt())
            })
            isActive = true
        }
    }

    private fun updateMediaSessionMetadata(song: Song) {
        val builder = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, song.title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, song.artist)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, song.album)
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, song.duration)

        song.albumArtUri?.let { uri ->
            builder.putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI, uri.toString())
        }

        val metadata = builder.build()
        mediaSession?.setMetadata(metadata)
    }

    private fun updatePlaybackState() {
        val state = when {
            isPlaying() -> PlaybackStateCompat.STATE_PLAYING
            mediaPlayer == null -> PlaybackStateCompat.STATE_STOPPED
            else -> PlaybackStateCompat.STATE_PAUSED
        }
        val playbackState = PlaybackStateCompat.Builder()
            .setState(state, getCurrentPosition().toLong(), 1.0f)
            .setActions(
                PlaybackStateCompat.ACTION_PLAY or
                PlaybackStateCompat.ACTION_PAUSE or
                PlaybackStateCompat.ACTION_PLAY_PAUSE or
                PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                PlaybackStateCompat.ACTION_SEEK_TO
            )
            .build()
        mediaSession?.setPlaybackState(playbackState)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == Intent.ACTION_MEDIA_BUTTON) {
            MediaButtonReceiver.handleIntent(mediaSession, intent)
            return START_STICKY
        }

        when (intent?.action) {
            ACTION_PLAY_PAUSE -> togglePlayPause()
            ACTION_NEXT -> playNext()
            ACTION_PREVIOUS -> playPrevious()
            ACTION_STOP -> {
                stopPlayback()
                stopSelf()
            }
            ACTION_SET_SLEEP_TIMER -> {
                val durationMs = intent.getLongExtra(EXTRA_TIMER_DURATION, 0L)
                setSleepTimer(durationMs)
            }
        }
        return START_STICKY
    }

    fun setCallback(callback: MusicCallback) {
        this.callback = callback
    }

    fun setSongs(songs: List<Song>) {
        val sizeChanged = this.songs.size != songs.size
        // Only consider it a "change" for shuffling purposes if the IDs have changed
        val idsChanged = if (!sizeChanged) {
            this.songs.map { it.id } != songs.map { it.id }
        } else true

        this.songs = songs
        if (idsChanged || shuffledIndices.size != songs.size) {
            shuffledIndices = songs.indices.toMutableList()
            shuffledIndices.shuffle()
        }
    }

    fun setSongsPreservingCurrent(newSongs: List<Song>) {
        val currentSongId = songs.getOrNull(currentIndex)?.id
        val wasPlaying = isPlaying()
        
        setSongs(newSongs)

        val newIndex = currentSongId?.let { id ->
            newSongs.indexOfFirst { it.id == id }
        }

        if (newIndex != null && newIndex != -1) {
            currentIndex = newIndex
        } else if (!wasPlaying) {
            // Try to restore from preferences if nothing was playing
            val sharedPreferences = getSharedPreferences("settings", Context.MODE_PRIVATE)
            val lastId = sharedPreferences.getLong("last_song_id", -1L)
            val restoredIndex = newSongs.indexOfFirst { it.id == lastId }
            if (restoredIndex != -1) {
                currentIndex = restoredIndex
                prepareLastSong(sharedPreferences.getInt("last_position", 0))
            } else {
                currentIndex = 0
            }
        } else {
            currentIndex = 0
        }
    }

    private fun prepareLastSong(position: Int) {
        if (songs.isEmpty() || currentIndex !in songs.indices) return
        val song = songs[currentIndex]
        
        mediaPlayer?.release()
        mediaPlayer = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            setDataSource(applicationContext, Uri.parse(song.path))
            prepare()
            seekTo(position)
        }
        
        updateMediaSessionMetadata(song)
        updatePlaybackState()
        callback?.onSongChanged(song, currentIndex)
        callback?.onPlaybackStateChanged(false)
        showNotification(song)
    }

    fun playSongById(songId: Long) {
        val index = songs.indexOfFirst { it.id == songId }
        if (index != -1) {
            playSong(index)
        }
    }

    fun playFromUri(uri: Uri) {
        // Try to find the song in the current list first
        val index = songs.indexOfFirst { it.path == uri.toString() || it.path == uri.path }
        if (index != -1) {
            playSong(index)
            return
        }

        // Try to find it in MediaStore to get full metadata and album art
        var foundSong: Song? = null
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.ALBUM_ID
        )

        // Query by path or ID if possible
        val selection = "${MediaStore.Audio.Media.DATA} = ? OR ${MediaStore.Audio.Media._ID} = ?"
        val selectionArgs = arrayOf(uri.path ?: "", uri.lastPathSegment ?: "")

        contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID))
                val albumId = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID))
                val albumArtUri = ContentUris.withAppendedId(
                    Uri.parse("content://media/external/audio/albumart"),
                    albumId
                )

                foundSong = Song(
                    id = id,
                    title = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)) ?: "Unknown",
                    artist = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)) ?: "Unknown Artist",
                    album = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)) ?: "Unknown Album",
                    duration = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)),
                    path = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)) ?: "",
                    albumArtUri = albumArtUri
                )
            }
        }

        if (foundSong != null) {
            // Check if this song is already in our loaded list but with different path format
            val existingIndex = songs.indexOfFirst { it.id == foundSong?.id }
            if (existingIndex != -1) {
                playSong(existingIndex)
                return
            }
        }

        if (!requestAudioFocus()) return

        mediaPlayer?.release()
        mediaPlayer = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            setDataSource(applicationContext, uri)
            prepare()
            
            val intent = Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            intent.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
            intent.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
            sendBroadcast(intent)
            
            start()
            setOnCompletionListener { onSongCompleted() }
        }

        val finalSong = foundSong ?: run {
            // Fallback to MediaMetadataRetriever if not in MediaStore
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(this, uri)
                val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                
                Song(
                    id = -1,
                    title = title ?: uri.lastPathSegment ?: "External Audio",
                    artist = artist ?: "Unknown Artist",
                    album = album ?: "Unknown Album",
                    duration = mediaPlayer?.duration?.toLong() ?: 0L,
                    path = uri.toString(),
                    albumArtUri = uri // Set the song URI as albumArtUri to extract embedded art
                )
            } catch (_: Exception) {
                Song(
                    id = -1,
                    title = uri.lastPathSegment ?: "External Audio",
                    artist = "Unknown Artist",
                    album = "Unknown Album",
                    duration = mediaPlayer?.duration?.toLong() ?: 0L,
                    path = uri.toString(),
                    albumArtUri = uri
                )
            } finally {
                retriever.release()
            }
        }

        updateMediaSessionMetadata(finalSong)
        updatePlaybackState()
        callback?.onSongChanged(finalSong, -1)
        callback?.onPlaybackStateChanged(true)
        showNotification(finalSong)
    }

    fun playSong(index: Int) {
        if (songs.isEmpty() || index !in songs.indices) return
        
        if (!requestAudioFocus()) return

        currentIndex = index
        val song = songs[currentIndex]

        mediaPlayer?.release()
        mediaPlayer = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            setDataSource(applicationContext, Uri.parse(song.path))
            prepare()

            // Notify system about the new audio session for the equalizer
            val intent = Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            intent.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
            intent.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
            sendBroadcast(intent)

            start()
            setOnCompletionListener { onSongCompleted() }
        }

        saveLastPlayedState()
        updateMediaSessionMetadata(song)
        updatePlaybackState()
        callback?.onSongChanged(song, currentIndex)
        callback?.onPlaybackStateChanged(true)
        showNotification(song)
    }

    fun togglePlayPause() {
        val player = mediaPlayer
        if (player == null) {
            if (songs.isNotEmpty()) playSong(0)
            return
        }
        if (player.isPlaying) {
            player.pause()
            saveLastPlayedState()
            updatePlaybackState()
            callback?.onPlaybackStateChanged(false)
            abandonAudioFocus()
        } else {
            if (requestAudioFocus()) {
                player.start()
                updatePlaybackState()
                callback?.onPlaybackStateChanged(true)
            }
        }
        songs.getOrNull(currentIndex)?.let { showNotification(it) }
    }

    fun playNext() {
        if (songs.isEmpty()) return
        currentIndex = getNextIndex()
        playSong(currentIndex)
    }

    fun playPrevious() {
        if (songs.isEmpty()) return
        val position = mediaPlayer?.currentPosition ?: 0
        if (position > 3000) {
            seekTo(0)
        } else {
            currentIndex = getPreviousIndex()
            playSong(currentIndex)
        }
    }

    fun seekTo(position: Int) {
        mediaPlayer?.seekTo(position)
    }

    fun toggleShuffle(): Boolean {
        isShuffled = !isShuffled
        saveShuffleState()
        if (isShuffled && songs.isNotEmpty()) {
            shuffledIndices = songs.indices.toMutableList()
            val currentPos = if (currentIndex in songs.indices) currentIndex else 0
            shuffledIndices.remove(currentPos)
            shuffledIndices.shuffle()
            shuffledIndices.add(0, currentPos)
        }
        return isShuffled
    }

    fun shuffleAndPlay() {
        if (songs.isEmpty()) return
        isShuffled = true
        saveShuffleState()
        shuffledIndices = songs.indices.toMutableList()
        shuffledIndices.shuffle()
        playSong(shuffledIndices[0])
    }

    fun cycleRepeatMode(): Int {
        repeatMode = if (repeatMode == REPEAT_NONE) REPEAT_ONE else REPEAT_NONE
        return repeatMode
    }

    fun isShuffled(): Boolean = isShuffled

    fun getRepeatMode(): Int = repeatMode

    fun isPlaying(): Boolean = mediaPlayer?.isPlaying ?: false

    fun getCurrentPosition(): Int = mediaPlayer?.currentPosition ?: 0

    fun getAudioSessionId(): Int = mediaPlayer?.audioSessionId ?: 0

    fun getCurrentSong(): Song? = songs.getOrNull(currentIndex)

    private fun setSleepTimer(durationMs: Long) {
        // Clear existing timer
        sleepTimerRunnable?.let { sleepTimerHandler?.removeCallbacks(it) }
        sleepTimerHandler = null
        sleepTimerRunnable = null

        if (durationMs > 0) {
            sleepTimerHandler = Handler(Looper.getMainLooper())
            sleepTimerRunnable = Runnable {
                stopPlayback()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } else {
                    @Suppress("DEPRECATION")
                    stopForeground(true)
                }
                stopSelf()
            }
            sleepTimerHandler?.postDelayed(sleepTimerRunnable!!, durationMs)
        }
    }

    private fun getNextIndex(): Int {
        if (songs.isEmpty()) return 0
        return when {
            isShuffled -> {
                val currentShuffledPos = shuffledIndices.indexOf(currentIndex)
                if (currentShuffledPos == -1 || currentShuffledPos == shuffledIndices.size - 1) {
                    // If we reached the end of the shuffled list, reshuffle it for the next cycle
                    // to avoid playing the exact same sequence again.
                    if (repeatMode == REPEAT_ALL) {
                        val lastSongIndex = currentIndex
                        shuffledIndices.shuffle()
                        // Avoid playing the same song immediately if it was reshuffled to the first position
                        if (shuffledIndices.size > 1 && shuffledIndices[0] == lastSongIndex) {
                            val temp = shuffledIndices[0]
                            shuffledIndices[0] = shuffledIndices[1]
                            shuffledIndices[1] = temp
                        }
                        shuffledIndices[0]
                    } else {
                        // For REPEAT_NONE, wrap around (onSongCompleted will handle stopping if needed)
                        shuffledIndices[0]
                    }
                } else {
                    shuffledIndices[currentShuffledPos + 1]
                }
            }
            else -> (currentIndex + 1) % songs.size
        }
    }

    private fun getPreviousIndex(): Int {
        return when {
            isShuffled -> {
                val currentShuffledPos = shuffledIndices.indexOf(currentIndex)
                val prevPos = if (currentShuffledPos <= 0) shuffledIndices.size - 1
                             else currentShuffledPos - 1
                shuffledIndices[prevPos]
            }
            else -> if (currentIndex == 0) songs.size - 1 else currentIndex - 1
        }
    }

    override fun onAudioFocusChange(focusChange: Int) {
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                if (isPlaying()) togglePlayPause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (isPlaying()) {
                    mediaPlayer?.pause()
                    updatePlaybackState()
                    callback?.onPlaybackStateChanged(false)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                mediaPlayer?.setVolume(0.3f, 0.3f)
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                mediaPlayer?.setVolume(1.0f, 1.0f)
                if (mediaPlayer != null && !isPlaying()) {
                    if (requestAudioFocus()) {
                        mediaPlayer?.start()
                        updatePlaybackState()
                        callback?.onPlaybackStateChanged(true)
                    }
                }
            }
        }
    }

    private fun requestAudioFocus(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val playbackAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(playbackAttributes)
                .setAcceptsDelayedFocusGain(true)
                .setOnAudioFocusChangeListener(this)
                .build()
            audioManager.requestAudioFocus(focusRequest!!) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                this,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(this)
        }
    }

    private fun onSongCompleted() {
        when (repeatMode) {
            REPEAT_ONE -> playSong(currentIndex)
            REPEAT_ALL -> playNext()
            REPEAT_NONE -> {
                if (isShuffled) {
                    val currentShuffledPos = shuffledIndices.indexOf(currentIndex)
                    if (currentShuffledPos != -1 && currentShuffledPos < shuffledIndices.size - 1) {
                        playNext()
                    } else {
                        // End of shuffled playlist
                        updatePlaybackState()
                        callback?.onPlaybackStateChanged(false)
                    }
                } else {
                    if (currentIndex < songs.size - 1) {
                        playNext()
                    } else {
                        // End of sequential playlist
                        updatePlaybackState()
                        callback?.onPlaybackStateChanged(false)
                    }
                }
            }
        }
    }

    private fun stopPlayback() {
        mediaPlayer?.let {
            val intent = Intent(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
            intent.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, it.audioSessionId)
            intent.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
            sendBroadcast(intent)
            it.release()
        }
        mediaPlayer = null
        updatePlaybackState()
        callback?.onPlaybackStateChanged(false)
    }

    private val progressRunnable = object : Runnable {
        private var lastSaveTime = 0L

        override fun run() {
            mediaPlayer?.let { player ->
                if (player.isPlaying) {
                    callback?.onProgressUpdate(player.currentPosition)
                    
                    // Save position every 5 seconds
                    val currentTime = System.currentTimeMillis()
                    if (currentTime - lastSaveTime > 5000) {
                        saveLastPlayedState()
                        lastSaveTime = currentTime
                    }
                }
            }
            handler.postDelayed(this, 500)
        }
    }

    private fun startProgressUpdater() {
        handler.post(progressRunnable)
    }

    // Notification
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Music Player",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Music playback controls"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun showNotification(song: Song) {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val albumArtBitmap = song.albumArtUri?.let { getAlbumArtBitmap(it) }

        fun actionIntent(action: String, icon: Int, title: String): NotificationCompat.Action {
            val intent = PendingIntent.getService(
                this,
                action.hashCode(),
                Intent(this, MusicService::class.java).also { it.action = action },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            return NotificationCompat.Action(icon, title, intent)
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(song.title)
            .setContentText(song.artist)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(openIntent)
            .addAction(actionIntent(ACTION_PREVIOUS, android.R.drawable.ic_media_previous, "Previous"))
            .addAction(
                actionIntent(
                    ACTION_PLAY_PAUSE,
                    if (isPlaying()) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    if (isPlaying()) "Pause" else "Play"
                )
            )
            .addAction(actionIntent(ACTION_NEXT, android.R.drawable.ic_media_next, "Next"))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(isPlaying())

        albumArtBitmap?.let { builder.setLargeIcon(it) }

        val notification = builder
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession?.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()

        startForeground(NOTIFICATION_ID, notification)
    }

    private fun getAlbumArtBitmap(uri: Uri, reqWidth: Int = 256, reqHeight: Int = 256): Bitmap? {
        val key = uri.toString()
        albumArtCache.get(key)?.let { return it }

        val bitmap = SongLoader.getAlbumArt(this, uri, reqWidth, reqHeight)
        if (bitmap != null) {
            albumArtCache.put(key, bitmap)
        }
        return bitmap
    }

    override fun onDestroy() {
        saveLastPlayedState()
        try {
            unregisterReceiver(becomingNoisyReceiver)
        } catch (_: Exception) { }
        handler.removeCallbacks(progressRunnable)
        mediaSession?.release()
        mediaPlayer?.release()
        mediaPlayer = null
        super.onDestroy()
    }
}
