package com.example.myapplication

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.media.audiofx.AudioEffect
import android.os.Bundle
import android.os.IBinder
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.example.myapplication.databinding.ActivitySettingsBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private var musicService: MusicService? = null
    private var isBound = false

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val musicBinder = binder as MusicService.MusicBinder
            musicService = musicBinder.getService()
            isBound = true
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            isBound = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val sharedPreferences = getSharedPreferences("settings", Context.MODE_PRIVATE)
        val themeMode = sharedPreferences.getInt("theme_mode", 1)
        
        when (themeMode) {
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
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupEdgeToEdge()

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Settings"

        binding.toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        updateThemeText(themeMode)

        binding.layoutTheme.setOnClickListener {
            showThemeDialog(sharedPreferences)
        }

        binding.layoutEqualizer.setOnClickListener {
            openEqualizer()
        }

        binding.layoutMusicFolders.setOnClickListener {
            startActivity(Intent(this, FolderSelectionActivity::class.java))
        }

        bindMusicService()
    }

    override fun onResume() {
        super.onResume()
        updateFoldersCount()
    }

    private fun updateFoldersCount() {
        val sharedPreferences = getSharedPreferences("settings", Context.MODE_PRIVATE)
        val folders = sharedPreferences.getStringSet("music_folders", emptySet()) ?: emptySet()
        if (folders.isEmpty()) {
            binding.tvSelectedFoldersCount.text = getString(R.string.all_folders)
        } else {
            binding.tvSelectedFoldersCount.text = getString(R.string.selected_folders, folders.size)
        }
    }

    private fun bindMusicService() {
        val intent = Intent(this, MusicService::class.java)
        bindService(intent, serviceConnection, BIND_AUTO_CREATE)
    }

    private fun openEqualizer() {
        try {
            val sessionId = musicService?.getAudioSessionId() ?: 0
            val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
            intent.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
            intent.putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
            intent.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId)
            
            if (intent.resolveActivity(packageManager) != null) {
                startActivityForResult(intent, 123)
            } else {
                Toast.makeText(this, "No equalizer found on this device", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Error opening equalizer", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isBound) {
            unbindService(serviceConnection)
            isBound = false
        }
    }

    private fun setupEdgeToEdge() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.appBarLayout.updatePadding(top = insets.top)
            windowInsets
        }
    }

    private fun updateThemeText(themeMode: Int) {
        binding.tvCurrentTheme.text = when (themeMode) {
            0 -> "White Mode"
            1 -> "Dark Mode"
            2 -> "Amoled Mode"
            else -> "Dark Mode"
        }
    }

    private fun showThemeDialog(sharedPreferences: android.content.SharedPreferences) {
        val options = arrayOf("White Mode", "Dark Mode", "Amoled Mode")
        val themeMode = sharedPreferences.getInt("theme_mode", 1)

        MaterialAlertDialogBuilder(this)
            .setTitle("Theme")
            .setSingleChoiceItems(options, themeMode) { dialog, which ->
                sharedPreferences.edit().putInt("theme_mode", which).apply()
                
                when (which) {
                    0 -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
                    1 -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
                    2 -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
                }
                
                updateThemeText(which)
                dialog.dismiss()
                recreate() // Recreate to apply the new theme style immediately
            }
            .show()
    }
}