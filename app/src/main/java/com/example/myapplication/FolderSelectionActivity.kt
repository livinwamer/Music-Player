package com.example.myapplication

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.myapplication.databinding.ActivityFolderSelectionBinding

class FolderSelectionActivity : AppCompatActivity() {

    private lateinit var binding: ActivityFolderSelectionBinding
    private lateinit var adapter: FolderAdapter
    private val selectedFolders = mutableListOf<String>()

    private val folderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        uri?.let {
            // Take persistent permission
            contentResolver.takePersistableUriPermission(
                it,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            val path = it.toString()
            if (!selectedFolders.contains(path)) {
                selectedFolders.add(path)
                saveFolders()
                adapter.submitList(selectedFolders.toList())
                updateEmptyState()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val sharedPreferences = getSharedPreferences("settings", Context.MODE_PRIVATE)
        val themeMode = sharedPreferences.getInt("theme_mode", 0)
        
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
        binding = ActivityFolderSelectionBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupEdgeToEdge()

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        loadFolders()

        adapter = FolderAdapter { path ->
            selectedFolders.remove(path)
            saveFolders()
            adapter.submitList(selectedFolders.toList())
            updateEmptyState()
        }

        binding.rvFolders.layoutManager = LinearLayoutManager(this)
        binding.rvFolders.adapter = adapter
        adapter.submitList(selectedFolders.toList())
        updateEmptyState()

        binding.fabAddFolder.setOnClickListener {
            folderPickerLauncher.launch(null)
        }
    }

    private fun setupEdgeToEdge() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.appBarLayout.updatePadding(top = insets.top)
            windowInsets
        }
    }

    private fun loadFolders() {
        val sharedPreferences = getSharedPreferences("settings", Context.MODE_PRIVATE)
        val foldersSet = sharedPreferences.getStringSet("music_folders", emptySet())
        selectedFolders.clear()
        selectedFolders.addAll(foldersSet ?: emptySet())
    }

    private fun saveFolders() {
        val sharedPreferences = getSharedPreferences("settings", Context.MODE_PRIVATE)
        sharedPreferences.edit().putStringSet("music_folders", selectedFolders.toSet()).apply()
    }

    private fun updateEmptyState() {
        binding.tvEmpty.visibility = if (selectedFolders.isEmpty()) View.VISIBLE else View.GONE
    }
}