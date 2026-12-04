package com.kumandan.tv.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.kumandan.tv.R
import com.kumandan.tv.core.ButtonActionType
import com.kumandan.tv.core.ButtonRule

class RulesAdapter(
    private val onToggle: (ButtonRule) -> Unit,
    private val onEdit: (ButtonRule) -> Unit,
    private val onDelete: (ButtonRule) -> Unit
) : ListAdapter<ButtonRule, RulesAdapter.RuleViewHolder>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RuleViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_button_rule, parent, false)
        return RuleViewHolder(view)
    }

    override fun onBindViewHolder(holder: RuleViewHolder, position: Int) {
        val rule = getItem(position)
        val matchMode = if (rule.matchKeyCodeOnly && rule.keyCode > 0) "key=${rule.keyCode} (IR+BT)" else "key=${rule.keyCode}, scan=${rule.scanCode}"
        val statusPrefix = if (rule.enabled) "" else "[PASİF] "
        holder.titleText.text = "$statusPrefix${rule.label}  ($matchMode)"
        holder.titleText.alpha = if (rule.enabled) 1f else 0.55f

        val shortText = describeAction(rule.actionType, rule.targetAppLabel, rule.targetUrl)
        val longText = rule.longPressActionType?.let {
            "  |  Uzun Basış: ${describeAction(it, rule.longPressTargetAppLabel, rule.longPressTargetUrl)}"
        } ?: ""
        holder.actionText.text = "Kısa: $shortText$longText"
        holder.actionText.alpha = if (rule.enabled) 1f else 0.55f

        holder.toggleBtn.text = if (rule.enabled) "✓ Aktif" else "Pasif"
        holder.toggleBtn.setBackgroundResource(
            if (rule.enabled) R.drawable.tv_btn_success_selector else R.drawable.tv_focus_selector
        )
        holder.toggleBtn.setOnClickListener { onToggle(rule) }
        holder.editBtn.setOnClickListener { onEdit(rule) }
        holder.deleteBtn.setOnClickListener { onDelete(rule) }
    }

    private fun describeAction(
        type: ButtonActionType,
        appLabel: String?,
        url: String?
    ): String {
        return when (type) {
            ButtonActionType.LAUNCH_APP -> if (!appLabel.isNullOrBlank()) "Uygulama ($appLabel)" else type.titleTr
            ButtonActionType.OPEN_BROWSER_URL -> if (!url.isNullOrBlank()) "Site ($url)" else type.titleTr
            else -> type.titleTr
        }
    }

    class RuleViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val titleText: TextView = view.findViewById(R.id.ruleTitleText)
        val actionText: TextView = view.findViewById(R.id.ruleActionText)
        val toggleBtn: Button = view.findViewById(R.id.ruleToggleBtn)
        val editBtn: Button = view.findViewById(R.id.ruleEditBtn)
        val deleteBtn: Button = view.findViewById(R.id.ruleDeleteBtn)
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<ButtonRule>() {
            override fun areItemsTheSame(oldItem: ButtonRule, newItem: ButtonRule): Boolean =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: ButtonRule, newItem: ButtonRule): Boolean =
                oldItem == newItem
        }
    }
}
