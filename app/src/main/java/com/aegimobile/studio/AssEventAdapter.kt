package com.aegimobile.studio

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/**
 * Event list deliberately keeps the original document index. Filtering must never
 * change which ASS event an edit operation targets.
 */
class AssEventAdapter(
    private var items: List<Row>,
    private val onSelected: (Int) -> Unit
) : RecyclerView.Adapter<AssEventAdapter.EventHolder>() {

    data class Row(val sourceIndex: Int, val event: AssEvent)

    var selectedIndex: Int = -1
        set(value) {
            if (field == value) return
            val old = field
            field = value
            items.indexOfFirst { it.sourceIndex == old }.takeIf { it >= 0 }?.let { notifyItemChanged(it) }
            items.indexOfFirst { it.sourceIndex == value }.takeIf { it >= 0 }?.let { notifyItemChanged(it) }
        }

    fun submit(next: List<Row>) {
        items = next
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): EventHolder {
        val context = parent.context
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(context, 5) }
            isFocusable = true
            isClickable = true
        }
        val top = TextView(context).apply {
            textSize = 11f
            setTextColor(Color.rgb(164, 180, 207))
            typeface = Typeface.MONOSPACE
        }
        val body = TextView(context).apply {
            textSize = 13f
            setTextColor(Color.rgb(239, 242, 249))
            typeface = Typeface.MONOSPACE
            // No maxLines/ellipsize: ASS override blocks and long text stay visible.
            setTextIsSelectable(true)
            setPadding(0, dp(context, 5), 0, 0)
        }
        root.addView(top)
        root.addView(body)
        return EventHolder(root, top, body)
    }

    override fun onBindViewHolder(holder: EventHolder, position: Int) {
        val row = items[position]
        val event = row.event
        val kind = if (event.isComment) "COMENTARIO · NO SE RENDERIZA" else "DIÁLOGO"
        holder.top.text = buildString {
            append("#${row.sourceIndex + 1}  ")
            append(AssTime.formatAss(event.startMs))
            append(" → ")
            append(AssTime.formatAss(event.endMs))
            append("   ·   ")
            append(event.style)
            append("   ·   ")
            append(kind)
            if (event.get("Effect").isNotBlank()) append("   ·   ${event.get("Effect")}")
        }
        holder.body.text = event.text
            .replace("\\\\N", " ↵ ")
            .replace("\\\\n", " ↵ ")
        val selected = row.sourceIndex == selectedIndex
        val background = if (selected) Color.rgb(38, 56, 86) else Color.rgb(27, 32, 42)
        holder.root.background = GradientDrawable().apply {
            setColor(background)
            cornerRadius = dp(holder.root.context, 10).toFloat()
            if (selected) setStroke(dp(holder.root.context, 1), Color.rgb(91, 140, 255))
        }
        holder.root.gravity = Gravity.CENTER_VERTICAL
        holder.root.setOnClickListener { onSelected(row.sourceIndex) }
        holder.root.contentDescription = "Evento ${row.sourceIndex + 1}, $kind, ${event.style}, ${event.text}"
    }

    override fun getItemCount(): Int = items.size

    class EventHolder(
        val root: LinearLayout,
        val top: TextView,
        val body: TextView
    ) : RecyclerView.ViewHolder(root)

    companion object {
        private fun dp(context: android.content.Context, value: Int): Int =
            (value * context.resources.displayMetrics.density).toInt()
    }
}
