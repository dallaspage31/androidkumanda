package com.kumandan.tv.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.kumandan.tv.R
import com.kumandan.tv.browser.AdBlockEngine
import com.kumandan.tv.core.ConfigJsonCodec
import com.kumandan.tv.core.WebBookmark

class BookmarkAdapter(
    private val showAddCard: Boolean,
    private val onBookmarkClick: (WebBookmark) -> Unit,
    private val onBookmarkLongClick: (WebBookmark) -> Unit,
    private val onAddClick: () -> Unit
) : RecyclerView.Adapter<BookmarkAdapter.ViewHolder>() {

    private val items = mutableListOf<WebBookmark>()

    fun submitList(newItems: List<WebBookmark>) {
        val oldList = items.toList()
        val oldSize = oldList.size + if (showAddCard) 1 else 0
        val newSize = newItems.size + if (showAddCard) 1 else 0

        val diffResult = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldSize
            override fun getNewListSize(): Int = newSize

            override fun areItemsTheSame(oldPos: Int, newPos: Int): Boolean {
                val oldIsAdd = showAddCard && oldPos == oldList.size
                val newIsAdd = showAddCard && newPos == newItems.size
                if (oldIsAdd || newIsAdd) return oldIsAdd && newIsAdd
                return oldList[oldPos].id == newItems[newPos].id
            }

            override fun areContentsTheSame(oldPos: Int, newPos: Int): Boolean {
                val oldIsAdd = showAddCard && oldPos == oldList.size
                val newIsAdd = showAddCard && newPos == newItems.size
                if (oldIsAdd || newIsAdd) return oldIsAdd && newIsAdd
                return oldList[oldPos] == newItems[newPos]
            }
        })

        items.clear()
        items.addAll(newItems)
        diffResult.dispatchUpdatesTo(this)
    }

    override fun getItemCount(): Int = items.size + if (showAddCard) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_bookmark_card, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val density = holder.itemView.resources.displayMetrics.density.coerceAtLeast(1f)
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

        if (showAddCard && position == items.size) {
            holder.badgeText.text = "+"
            holder.badgeText.background = badgeBackground(Color.parseColor("#22C55E"), density)
            holder.titleText.text = "Kısayol Ekle"
            holder.urlText.text = "Yeni web sitesi"
            holder.itemView.setOnClickListener { onAddClick() }
            holder.itemView.setOnLongClickListener {
                onAddClick()
                true
            }
            return
        }

        val bm = items[position]
        val parsedColor = try {
            Color.parseColor(bm.colorHex)
        } catch (_: Throwable) {
            Color.parseColor("#38BDF8")
        }
        holder.badgeText.text = ConfigJsonCodec.monogramForTitle(bm.title)
        holder.badgeText.background = badgeBackground(parsedColor, density)
        holder.titleText.text = bm.title
        holder.urlText.text = AdBlockEngine.extractHost(bm.url) ?: bm.url
        holder.itemView.setOnClickListener { onBookmarkClick(bm) }
        holder.itemView.setOnLongClickListener {
            onBookmarkLongClick(bm)
            true
        }
    }

    private fun badgeBackground(accentColor: Int, density: Float): GradientDrawable {
        val fill = Color.argb(
            48,
            Color.red(accentColor),
            Color.green(accentColor),
            Color.blue(accentColor)
        )
        return GradientDrawable().apply {
            setColor(fill)
            cornerRadius = 11f * density
            setStroke((1.5f * density).toInt(), accentColor)
        }
    }

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val badgeText: TextView = view.findViewById(R.id.bookmarkBadgeText)
        val titleText: TextView = view.findViewById(R.id.bookmarkTitleText)
        val urlText: TextView = view.findViewById(R.id.bookmarkUrlText)
    }
}
