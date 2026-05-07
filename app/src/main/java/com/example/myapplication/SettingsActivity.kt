package com.example.myapplication

import android.content.Context
import android.os.Bundle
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

    override fun onCreate(savedInstanceState: Bundle?) {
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

        val sharedPreferences = getSharedPreferences("settings", Context.MODE_PRIVATE)
        updateThemeText(sharedPreferences.getBoolean("white_mode", false))

        binding.layoutTheme.setOnClickListener {
            showThemeDialog(sharedPreferences)
        }
    }

    private fun setupEdgeToEdge() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.appBarLayout.updatePadding(top = insets.top)
            windowInsets
        }
    }

    private fun updateThemeText(isWhiteMode: Boolean) {
        binding.tvCurrentTheme.text = if (isWhiteMode) "White Mode" else "Dark Mode"
    }

    private fun showThemeDialog(sharedPreferences: android.content.SharedPreferences) {
        val options = arrayOf("White Mode", "Dark Mode")
        val currentIsWhite = sharedPreferences.getBoolean("white_mode", false)
        val checkedItem = if (currentIsWhite) 0 else 1

        MaterialAlertDialogBuilder(this)
            .setTitle("Theme")
            .setSingleChoiceItems(options, checkedItem) { dialog, which ->
                val whiteModeSelected = which == 0
                sharedPreferences.edit().putBoolean("white_mode", whiteModeSelected).apply()
                
                if (whiteModeSelected) {
                    AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
                } else {
                    AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
                }
                
                updateThemeText(whiteModeSelected)
                dialog.dismiss()
            }
            .show()
    }
}