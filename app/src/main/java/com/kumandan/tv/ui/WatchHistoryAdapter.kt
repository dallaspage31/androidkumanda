package com.kumandan.tv.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.kumandan.tv.R
import com.kumandan.tv.core.WatchHistoryItem

class WatchHistoryAdapter(
    private val onItemClick: (WatchHistoryItem) -> Unit,
    private val onItemLongClick: (WatchHistoryItem) -> Unit
) : ListAdapter<WatchHistoryItem, WatchHistoryAdapter.ViewHolder>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_watch_history_card, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = getItem(position)
        val density = holder.itemView.resources.displayMetrics.density.coerceAtLeast(1f)
        holder.playIcon.background = GradientDrawable().apply {
            setColor(Color.parseColor("#0F2D46"))
            cornerRadius = 10f * density
            setStroke((1.5f * density).toInt(), Color.parseColor("#38BDF8"))
        }
        holder.titleText.text = item.title
        holder.siteText.text = if (item.positionMs >= 15_000L) {
            val pos = com.kumandan.tv.browser.StreamSniffer.formatTimeMs(item.positionMs)
            "${item.siteName} · $pos'te kaldın"
        } else {
            "${item.siteName} · Devam Et"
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
                .setDuration(110L)
                .start()
        }
        holder.itemView.setOnClickListener { onItemClick(item) }
        holder.itemView.setOnLongClickListener {
            onItemLongClick(item)
            true
        }
    }

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val playIcon: TextView = view.findViewById(R.id.historyPlayIcon)
        val titleText: TextView = view.findViewById(R.id.historyTitleText)
        val siteText: TextView = view.findViewById(R.id.historySiteText)
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<WatchHistoryItem>() {
            override fun areItemsTheSame(oldItem: WatchHistoryItem, newItem: WatchHistoryItem): Boolean {
                return oldItem.url.trimEnd('/').equals(newItem.url.trimEnd('/'), ignoreCase = true)
            }

            override fun areContentsTheSame(oldItem: WatchHistoryItem, newItem: WatchHistoryItem): Boolean {
                return oldItem == newItem
            }
        }
    }
}
