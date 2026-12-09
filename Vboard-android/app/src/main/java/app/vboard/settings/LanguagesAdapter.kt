package app.vboard.settings

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import app.vboard.R

/**
 * Ranked language rows: drag handle, number, name + native script, Primary
 * tag on row 0, X to remove. List ops go through [LanguageList] (pure); this
 * class only binds views and forwards events. Dragging is started from the
 * handle; the host wires [onStartDrag] to its ItemTouchHelper.
 */
class LanguagesAdapter(
    private val context: Context,
    val items: MutableList<String>,
    private val onRemove: (Int) -> Unit,
) : RecyclerView.Adapter<LanguagesAdapter.Row>() {

    var onStartDrag: (RecyclerView.ViewHolder) -> Unit = {}

    inner class Row(view: View) : RecyclerView.ViewHolder(view) {
        val handle: ImageView = view.findViewById(R.id.lang_handle)
        val number: TextView = view.findViewById(R.id.lang_number)
        val name: TextView = view.findViewById(R.id.lang_name)
        val native: TextView = view.findViewById(R.id.lang_native)
        val primary: TextView = view.findViewById(R.id.lang_primary_tag)
        val remove: ImageView = view.findViewById(R.id.lang_remove)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Row {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_language, parent, false)
        return Row(view)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: Row, position: Int) {
        val name = items[position]
        holder.number.text = (position + 1).toString()
        holder.name.text = name
        val script = LanguageList.nativeScript(name)
        holder.native.visibility = if (script == null) View.GONE else View.VISIBLE
        holder.native.text = script ?: ""
        val isPrimary = position == 0
        holder.primary.visibility = if (isPrimary) View.VISIBLE else View.GONE
        holder.itemView.background = rowBackground(isPrimary)
        holder.handle.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) onStartDrag(holder)
            false
        }
        holder.remove.setOnClickListener {
            val index = holder.adapterPosition
            if (index != RecyclerView.NO_POSITION) onRemove(index)
        }
    }

    /** Reorder via [LanguageList.move] and rebind the affected range (numbers + Primary). */
    fun move(from: Int, to: Int) {
        if (from !in items.indices || to !in items.indices || from == to) return
        val moved = LanguageList.move(items, from, to)
        items.clear()
        items.addAll(moved)
        notifyItemMoved(from, to)
        notifyItemRangeChanged(minOf(from, to), kotlin.math.abs(from - to) + 1)
    }

    private fun rowBackground(primary: Boolean): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(16).toFloat()
        setColor(color(R.color.setup_card))
        setStroke(dp(1), color(if (primary) R.color.setup_ivory_60 else R.color.setup_border))
    }

    private fun color(id: Int): Int = ContextCompat.getColor(context, id)

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}
