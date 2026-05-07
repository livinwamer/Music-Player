package com.example.myapplication

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.SeekBar
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.addTextChangedListener
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.myapplication.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity(), MusicService.MusicCallback {

    private lateinit var binding: ActivityMainBinding
    private var musicService: MusicService? = null
    private var isBound = false
    private lateinit var songAdapter: SongAdapter
    private var isSeekBarTracking = false
    private var allSongs: List<Song> = emptyList()
    private var isPlayerTransitioning = false

    companion object {
        const val PERMISSION_REQUEST_CODE = 100
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val musicBinder = binder as MusicService.MusicBinder
            musicService = musicBinder.getService()
            musicService?.setCallback(this@MainActivity)
            isBound = true
            loadSongs()
            updateUIFromService()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            isBound = false
        }
    }

    private var currentThemeMode: Int = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        val sharedPreferences = getSharedPreferences("settings", Context.MODE_PRIVATE)
        currentThemeMode = sharedPreferences.getInt("theme_mode", 1) // Default to Dark
        
        when (currentThemeMode) {
            0 -> {
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
                setTheme(R.style.Theme_MusicPlayer)
            }
            1 -> {
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
                setTheme(R.style.Theme_MusicPlayer)
            }
            2 -> {
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
                setTheme(R.style.Theme_MusicPlayer_Amoled)
            }
        }

        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupEdgeToEdge()
        setupUI()
        setupGestures()
        setupBackNavigation()
        checkPermissions()
        bindMusicService()
    }

    override fun onRestart() {
        super.onRestart()
        val sharedPreferences = getSharedPreferences("settings", Context.MODE_PRIVATE)
        val themeMode = sharedPreferences.getInt("theme_mode", 1)
        if (themeMode != currentThemeMode) {
            recreate()
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.fullPlayer.visibility == View.VISIBLE) {
                    togglePlayerExpansion()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })
    }

    private fun setupGestures() {
        // Full player gesture detector (minimize on swipe down or side swipe)
        val fullPlayerDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (e1 == null || isPlayerTransitioning) return false
                val deltaX = e2.x - e1.x
                val deltaY = e2.y - e1.y
                val isFromEdge = e1.x < 150 || e1.x > resources.displayMetrics.widthPixels - 150

                if (Math.abs(deltaX) > Math.abs(deltaY)) {
                    if (isFromEdge && Math.abs(deltaX) > 100 && Math.abs(vx) > 100) {
                        if (binding.fullPlayer.visibility == View.VISIBLE) {
                            togglePlayerExpansion()
                            isPlayerTransitioning = true
                            return true
                        }
                    }
                } else if (deltaY > 100 && Math.abs(vy) > 100) {
                    if (binding.fullPlayer.visibility == View.VISIBLE) {
                        togglePlayerExpansion()
                        isPlayerTransitioning = true
                        return true
                    }
                }
                return false
            }
        })

        // Mini player gesture detector (maximize on swipe up)
        val miniPlayerDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (e1 == null || isPlayerTransitioning) return false
                val deltaY = e2.y - e1.y
                if (deltaY < -50 && Math.abs(vy) > 50) {
                    if (binding.fullPlayer.visibility == View.GONE) {
                        togglePlayerExpansion()
                        isPlayerTransitioning = true
                        return true
                    }
                }
                return false
            }

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (e1 == null || isPlayerTransitioning) return false
                val deltaY = e2.y - e1.y
                if (deltaY < -80) { // More sensitive to pulling
                    if (binding.fullPlayer.visibility == View.GONE) {
                        togglePlayerExpansion()
                        isPlayerTransitioning = true
                        return true
                    }
                }
                return false
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (isPlayerTransitioning) return false
                togglePlayerExpansion()
                isPlayerTransitioning = true
                return true
            }

            override fun onSingleTapUp(e: MotionEvent): Boolean {
                if (isPlayerTransitioning) return false
                togglePlayerExpansion()
                isPlayerTransitioning = true
                return true
            }
        })

        binding.fullPlayer.setOnTouchListener { v, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                isPlayerTransitioning = false
            }
            fullPlayerDetector.onTouchEvent(event)
            if (event.action == MotionEvent.ACTION_UP && !isPlayerTransitioning) {
                v.performClick()
            }
            true
        }

        binding.miniPlayer.setOnTouchListener { v, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                isPlayerTransitioning = false
            }
            val handled = miniPlayerDetector.onTouchEvent(event)
            // If the gesture detector didn't handle it (like onSingleTapUp which might not trigger in all scenarios),
            // but we want to be safe, we only performClick if nothing else happened.
            // However, onSingleTapUp/Confirmed should handle it.
            if (event.action == MotionEvent.ACTION_UP && !isPlayerTransitioning && !handled) {
                v.performClick()
                isPlayerTransitioning = true
            }
            true
        }
    }

    private fun setupEdgeToEdge() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.appBarLayout.updatePadding(top = insets.top)
            binding.miniPlayer.translationY = -insets.bottom.toFloat()
            windowInsets
        }
    }

    private fun setupUI() {
        // Toolbar
        setSupportActionBar(binding.toolbar)
        supportActionBar?.title = "Music Player"

        // RecyclerView
        songAdapter = SongAdapter { song, position ->
            musicService?.playSong(position)
            if (binding.fullPlayer.visibility != View.VISIBLE) {
                togglePlayerExpansion()
            }
        }
        binding.recyclerView.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = songAdapter
        }

        // Player Controls
        binding.btnPlayPause.setOnClickListener {
            musicService?.togglePlayPause()
        }

        binding.btnNext.setOnClickListener {
            musicService?.playNext()
        }

        binding.btnPrevious.setOnClickListener {
            musicService?.playPrevious()
        }

        binding.btnShuffle.setOnClickListener {
            val isShuffled = musicService?.toggleShuffle() ?: false
            binding.btnShuffle.alpha = if (isShuffled) 1.0f else 0.4f
        }

        binding.btnRepeat.setOnClickListener {
            val repeatMode = musicService?.cycleRepeatMode() ?: MusicService.Companion.REPEAT_NONE
            updateRepeatButton(repeatMode)
        }

        // SeekBar
        binding.seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    binding.tvCurrentTime.text = formatDuration(progress.toLong())
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isSeekBarTracking = true
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isSeekBarTracking = false
                musicService?.seekTo(seekBar?.progress ?: 0)
            }
        })

        binding.btnMiniPlayPause.setOnClickListener {
            musicService?.togglePlayPause()
        }

        // Mini Player click opens full player
        binding.miniPlayer.setOnClickListener {
            togglePlayerExpansion()
        }

        binding.btnCollapse.setOnClickListener {
            togglePlayerExpansion()
        }

        binding.btnSleepTimer.setOnClickListener {
            showSleepTimerDialog()
        }

        // Search functionality
        binding.etSearch.addTextChangedListener { text ->
            filterSongs(text.toString())
        }
    }

    private fun showSleepTimerDialog() {
        val options = arrayOf("Off", "15 Minutes", "30 Minutes", "45 Minutes", "60 Minutes")
        val durations = longArrayOf(0, 15 * 60 * 1000L, 30 * 60 * 1000L, 45 * 60 * 1000L, 60 * 60 * 1000L)

        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Sleep Timer")
            .setIcon(R.drawable.ic_timer)
            .setItems(options) { dialog, which ->
                val duration = durations[which]
                
                // Send intent to service
                val intent = Intent(this, MusicService::class.java).apply {
                    action = MusicService.ACTION_SET_SLEEP_TIMER
                    putExtra(MusicService.EXTRA_TIMER_DURATION, duration)
                }
                startService(intent)

                val message = if (which == 0) "Sleep timer turned off" else "Sleep timer set for ${options[which]}"
                
                // Better UI feedback with a Snackbar instead of Toast if possible, but keeping Toast for consistency
                android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            .show()
    }

    private fun filterSongs(query: String) {
        val filteredList = if (query.isEmpty()) {
            allSongs
        } else {
            allSongs.filter {
                it.title.contains(query, ignoreCase = true) ||
                it.artist.contains(query, ignoreCase = true)
            }
        }
        songAdapter.submitList(filteredList)
    }

    override fun onCreateOptionsMenu(menu: android.view.Menu?): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: android.view.MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_settings -> {
                startActivity(Intent(this, SettingsActivity::class.java))
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun togglePlayerExpansion() {
        if (binding.fullPlayer.visibility == View.VISIBLE) {
            binding.fullPlayer.visibility = View.GONE
            binding.miniPlayer.visibility = View.VISIBLE
        } else {
            binding.fullPlayer.visibility = View.VISIBLE
            binding.miniPlayer.visibility = View.GONE
        }
    }

    private fun checkPermissions() {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

        if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(permission), PERMISSION_REQUEST_CODE)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSION_REQUEST_CODE &&
            grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {
            loadSongs()
        }
    }

    private fun bindMusicService() {
        val intent = Intent(this, MusicService::class.java)
        startService(intent)
        bindService(intent, serviceConnection, BIND_AUTO_CREATE)
    }

    private fun loadSongs() {
        allSongs = SongLoader.loadSongsFromDevice(this)
        
        // Only set songs if the service doesn't have them yet or we aren't playing
        if (musicService?.getCurrentSong() == null) {
            musicService?.setSongs(allSongs)
        }
        
        songAdapter.submitList(allSongs)

        if (allSongs.isEmpty()) {
            binding.tvEmpty.visibility = View.VISIBLE
            binding.recyclerView.visibility = View.GONE
        } else {
            binding.tvEmpty.visibility = View.GONE
            binding.recyclerView.visibility = View.VISIBLE
        }
    }

    private fun updateUIFromService() {
        musicService?.let { service ->
            val currentSong = service.getCurrentSong()
            if (currentSong != null) {
                // Determine position in the original list for the adapter highlight
                val position = allSongs.indexOfFirst { it.id == currentSong.id }
                updateSongUI(currentSong, if (position != -1) position else 0)
                onPlaybackStateChanged(service.isPlaying())
                updateRepeatButton(service.getRepeatMode())
                binding.btnShuffle.alpha = if (service.isShuffled()) 1.0f else 0.4f
            }
        }
    }

    private fun updateSongUI(song: Song, position: Int) {
        binding.tvSongTitleMini.text = song.title
        binding.tvArtistNameMini.text = song.artist
        binding.tvFullTitle.text = song.title
        binding.tvFullArtist.text = song.artist
        binding.seekBar.max = song.duration.toInt()
        binding.tvTotalTime.text = formatDuration(song.duration)
        songAdapter.setCurrentSong(position)

        // Load album art
        song.albumArtUri?.let { uri ->
            binding.ivAlbumArtMini.setImageURI(uri)
            binding.ivAlbumArtFull.setImageURI(uri)
        } ?: run {
            binding.ivAlbumArtMini.setImageResource(android.R.drawable.ic_media_play)
            binding.ivAlbumArtFull.setImageResource(android.R.drawable.ic_media_play)
        }
    }

    // MusicService Callbacks
    override fun onSongChanged(song: Song, position: Int) {
        runOnUiThread {
            updateSongUI(song, position)
        }
    }

    override fun onPlaybackStateChanged(isPlaying: Boolean) {
        runOnUiThread {
            val icon = if (isPlaying) android.R.drawable.ic_media_pause
            else android.R.drawable.ic_media_play
            binding.btnPlayPause.setImageResource(icon)
            binding.btnMiniPlayPause.setImageResource(icon)
        }
    }

    override fun onProgressUpdate(currentPosition: Int) {
        runOnUiThread {
            if (!isSeekBarTracking) {
                binding.seekBar.progress = currentPosition
                binding.tvCurrentTime.text = formatDuration(currentPosition.toLong())
            }
        }
    }

    private fun updateRepeatButton(mode: Int) {
        val (icon, alpha) = when (mode) {
            MusicService.REPEAT_NONE -> Pair(R.drawable.ic_repeat, 0.4f)
            MusicService.REPEAT_ONE -> Pair(R.drawable.ic_repeat_one, 1.0f)
            else -> Pair(R.drawable.ic_repeat, 0.4f)
        }
        
        binding.btnRepeat.setImageResource(icon)
        binding.btnRepeat.alpha = alpha
        
        // Use theme attribute for tinting
        val typedValue = android.util.TypedValue()
        theme.resolveAttribute(com.google.android.material.R.attr.colorOnSurfaceVariant, typedValue, true)
        binding.btnRepeat.imageTintList = android.content.res.ColorStateList.valueOf(typedValue.data)
    }

    private fun formatDuration(ms: Long): String {
        val seconds = (ms / 1000) % 60
        val minutes = (ms / 1000) / 60
        return String.format("%d:%02d", minutes, seconds)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isBound) {
            unbindService(serviceConnection)
            isBound = false
        }
    }
}