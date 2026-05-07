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
        val oldPosition = currentPlayingPosition
        currentPlayingPosition = position
        notifyItemChanged(oldPosition)
        notifyItemChanged(currentPlayingPosition)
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
            try {
                song.albumArtUri?.let {
                    binding.ivAlbumArt.setImageURI(it)
                } ?: binding.ivAlbumArt.setImageResource(android.R.drawable.ic_menu_gallery)
            } catch (e: Exception) {
                binding.ivAlbumArt.setImageResource(android.R.drawable.ic_menu_gallery)
            }

            // Highlight currently playing song
            val context = binding.root.context
            if (isPlaying) {
                binding.root.setCardBackgroundColor(
                    ContextCompat.getColor(context, R.color.playing_highlight)
                )
                binding.tvSongTitle.setTextColor(
                    ContextCompat.getColor(context, R.color.primary)
                )
                binding.ivPlayingIndicator.visibility = android.view.View.VISIBLE
            } else {
                binding.root.setCardBackgroundColor(
                    ContextCompat.getColor(context, R.color.card_background)
                )
                binding.tvSongTitle.setTextColor(
                    ContextCompat.getColor(context, R.color.onSurface)
                )
                binding.ivPlayingIndicator.visibility = android.view.View.GONE
            }

            binding.root.setOnClickListener {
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
