package com.example.myapplication

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.myapplication.databinding.ItemSongBinding

class SongAdapter(
    private val onSongClick: (Song, Int) -> Unit
) : ListAdapter<Song, SongAdapter.SongViewHolder>(SongDiffCallback()) {

    private var currentPlayingPosition = -1

    fun setCurrentSong(position: Int) {
        if (position == currentPlayingPosition) return

        val oldPosition = currentPlayingPosition
        currentPlayingPosition = position

        // Guard against invalid RecyclerView indices.
        if (oldPosition >= 0) notifyItemChanged(oldPosition)
        if (currentPlayingPosition >= 0) notifyItemChanged(currentPlayingPosition)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SongViewHolder {
        val binding = ItemSongBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return SongViewHolder(binding)
    }

    override fun onBindViewHolder(holder: SongViewHolder, position: Int) {
        holder.bind(getItem(position), position == currentPlayingPosition)
    }

    inner class SongViewHolder(private val binding: ItemSongBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(song: Song, isPlaying: Boolean) {
            binding.tvSongTitle.text = song.displayTitle
            binding.tvArtistAlbum.text = "${song.displayArtist} • ${song.displayAlbum}"
            binding.tvDuration.text = formatDuration(song.duration)

            // Load album art
            binding.ivAlbumArt.setImageResource(android.R.drawable.ic_menu_gallery)
            song.albumArtUri?.let { uri ->
                Thread {
                    val bitmap = SongLoader.getAlbumArt(binding.root.context, uri)
                    if (bitmap != null) {
                        binding.root.post {
                            binding.ivAlbumArt.alpha = 0f
                            binding.ivAlbumArt.setImageBitmap(bitmap)
                            binding.ivAlbumArt.animate().alpha(1f).setDuration(150).start()
                        }
                    }
                }.start()
            }

            // Highlight currently playing song
            val context = binding.root.context
            val typedValue = android.util.TypedValue()
            
            if (isPlaying) {
                context.theme.resolveAttribute(com.google.android.material.R.attr.colorPrimaryContainer, typedValue, true)
                binding.root.setCardBackgroundColor(typedValue.data)
                
                context.theme.resolveAttribute(androidx.appcompat.R.attr.colorPrimary, typedValue, true)
                binding.tvSongTitle.setTextColor(typedValue.data)
                
                binding.ivPlayingIndicator.visibility = android.view.View.VISIBLE
            } else {
                context.theme.resolveAttribute(com.google.android.material.R.attr.colorSurfaceVariant, typedValue, true)
                binding.root.setCardBackgroundColor(typedValue.data)
                
                context.theme.resolveAttribute(com.google.android.material.R.attr.colorOnSurface, typedValue, true)
                binding.tvSongTitle.setTextColor(typedValue.data)

                binding.ivPlayingIndicator.visibility = android.view.View.GONE
            }

            binding.root.setOnClickListener {
                it.animate()
                    .scaleX(0.96f)
                    .scaleY(0.96f)
                    .setDuration(60)
                    .withEndAction {
                        it.animate()
                            .scaleX(1.0f)
                            .scaleY(1.0f)
                            .setDuration(60)
                            .start()
                    }
                    .start()
                onSongClick(song, adapterPosition)
            }
        }

        private fun formatDuration(ms: Long): String {
            val seconds = (ms / 1000) % 60
            val minutes = (ms / 1000) / 60
            return String.format("%d:%02d", minutes, seconds)
        }
    }

    class SongDiffCallback : DiffUtil.ItemCallback<Song>() {
        override fun areItemsTheSame(oldItem: Song, newItem: Song) = oldItem.id == newItem.id
        override fun areContentsTheSame(oldItem: Song, newItem: Song) = oldItem == newItem
    }
}
