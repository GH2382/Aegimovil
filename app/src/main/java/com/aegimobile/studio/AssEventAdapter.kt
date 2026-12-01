package com.aegimobile.studio

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class AssEventAdapter(
    private var items: List<AssEvent>,
    private val onSelected: (Int) -> Unit
) : RecyclerView.Adapter<AssEventAdapter.EventHolder>() {
    var selectedIndex: Int = -1
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    fun submit(next: List<AssEvent>) {
        items = next
        if (selectedIndex >= items.size) selectedIndex = items.lastIndex
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): EventHolder {
        val context = parent.context
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 12), dp(context, 9), dp(context, 12), dp(context, 9))
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(context, 5)
            }
        }
        val top = TextView(context).apply {
            textSize = 11f
            setTextColor(Color.rgb(150, 164, 188))
            typeface = Typeface.MONOSPACE
        }
        val body = TextView(context).apply {
            textSize = 14f
            setTextColor(Color.rgb(236, 240, 248))
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(context, 3), 0, 0)
        }
        root.addView(top)
        root.addView(body)
        return EventHolder(root, top, body)
    }

    override fun onBindViewHolder(holder: EventHolder, position: Int) {
        val event = items[position]
        holder.top.text = "${position + 1}  ${AssTime.formatAss(event.startMs)}  →  ${AssTime.formatAss(event.endMs)}   ·   ${event.style}${if (event.isComment) "   ·   COMMENT" else ""}"
        holder.body.text = event.text.replace("\\N", " ↵ ").replace("\\n", " ↵ ")
        val background = if (position == selectedIndex) Color.rgb(38, 56, 86) else Color.rgb(27, 32, 42)
        holder.root.background = GradientDrawable().apply {
            setColor(background)
            cornerRadius = dp(holder.root.context, 10).toFloat()
            if (position == selectedIndex) setStroke(dp(holder.root.context, 1), Color.rgb(91, 140, 255))
        }
        holder.root.gravity = Gravity.CENTER_VERTICAL
        holder.root.setOnClickListener { onSelected(position) }
    }

    override fun getItemCount(): Int = items.size

    class EventHolder(val root: LinearLayout, val top: TextView, val body: TextView) : RecyclerView.ViewHolder(root)

    companion object {
        private fun dp(context: android.content.Context, value: Int): Int =
            (value * context.resources.displayMetrics.density).toInt()
    }
}
