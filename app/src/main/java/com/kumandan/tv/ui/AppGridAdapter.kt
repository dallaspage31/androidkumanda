package com.kumandan.tv.ui

import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.kumandan.tv.R

data class LauncherAppItem(
    val packageName: String,
    val label: String,
    val icon: Drawable?,
    val isPinned: Boolean,
    val isHidden: Boolean
)

class AppGridAdapter(
    private val gridMode: Boolean = false,
    private val onAppClick: (LauncherAppItem) -> Unit,
    private val onAppLongClick: (LauncherAppItem) -> Unit
) : ListAdapter<LauncherAppItem, AppGridAdapter.ViewHolder>(DIFF_CALLBACK) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val layoutRes = if (gridMode) R.layout.item_launcher_app_grid else R.layout.item_launcher_app
        val view = LayoutInflater.from(parent.context).inflate(layoutRes, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val app = getItem(position)
        holder.iconImage.setImageDrawable(app.icon)
        holder.nameText.text = when {
            app.isHidden -> "🙈 ${app.label}"
            app.isPinned -> "⭐ ${app.label}"
            else -> app.label
        }

        holder.itemView.animate().cancel()
        val initialScale = if (holder.itemView.isFocused) 1.04f else 1.0f
        holder.itemView.scaleX = initialScale
        holder.itemView.scaleY = initialScale

        holder.itemView.setOnFocusChangeListener { v, hasFocus ->
            v.animate().cancel()
            v.animate()
                .scaleX(if (hasFocus) 1.04f else 1.0f)
                .scaleY(if (hasFocus) 1.04f else 1.0f)
                .setDuration(100L)
                .start()
        }
        holder.itemView.setOnClickListener { onAppClick(app) }
        holder.itemView.setOnLongClickListener {
            onAppLongClick(app)
            true
        }
    }

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val iconImage: ImageView = view.findViewById(R.id.appIconImage)
        val nameText: TextView = view.findViewById(R.id.appNameText)
    }

    companion object {
        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<LauncherAppItem>() {
            override fun areItemsTheSame(oldItem: LauncherAppItem, newItem: LauncherAppItem): Boolean {
                return oldItem.packageName == newItem.packageName
            }

            override fun areContentsTheSame(oldItem: LauncherAppItem, newItem: LauncherAppItem): Boolean {
                return oldItem.label == newItem.label &&
                    oldItem.isPinned == newItem.isPinned &&
                    oldItem.isHidden == newItem.isHidden
            }
        }
    }
}
