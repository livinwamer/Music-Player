package com.example.myapplication

import android.net.Uri
import android.provider.DocumentsContract
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.myapplication.databinding.ItemFolderBinding

class FolderAdapter(
    private val onRemoveClick: (String) -> Unit
) : ListAdapter<String, FolderAdapter.FolderViewHolder>(FolderDiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FolderViewHolder {
        val binding = ItemFolderBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return FolderViewHolder(binding)
    }

    override fun onBindViewHolder(holder: FolderViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class FolderViewHolder(private val binding: ItemFolderBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(path: String) {
            val uri = Uri.parse(path)
            val displayName = try {
                val documentId = DocumentsContract.getTreeDocumentId(uri)
                val parts = documentId.split(":")
                if (parts.size > 1 && parts[1].isNotEmpty()) {
                    parts[1].split("/").last()
                } else {
                    if (parts[0] == "primary") "Internal Storage" else parts[0]
                }
            } catch (_: Exception) {
                uri.lastPathSegment ?: path
            }
            
            binding.tvFolderPath.text = displayName
            binding.btnRemove.setOnClickListener {
                onRemoveClick(path)
            }
        }
    }

    class FolderDiffCallback : DiffUtil.ItemCallback<String>() {
        override fun areItemsTheSame(oldItem: String, newItem: String) = oldItem == newItem
        override fun areContentsTheSame(oldItem: String, newItem: String) = oldItem == newItem
    }
}