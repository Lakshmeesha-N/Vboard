package app.vboard.settings

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.vboard.R
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

/**
 * Multi-select bottom sheet: tap rows to toggle checkmarks, one Add button
 * adds everything at once (sheet display order) and closes. No more
 * open-pick-close per language.
 */
class LanguagesAddSheet : BottomSheetDialogFragment() {

    interface Listener {
        fun onLanguagesPicked(names: List<String>)
    }

    companion object {
        private const val ARG_CANDIDATES = "candidates"

        fun new(candidates: List<String>): LanguagesAddSheet = LanguagesAddSheet().apply {
            arguments = Bundle().apply {
                putStringArrayList(ARG_CANDIDATES, ArrayList(candidates))
            }
        }
    }

    private val selected = linkedSetOf<String>()
    private lateinit var adapter: AddAdapter
    private lateinit var addButton: Button

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.sheet_add_language, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val candidates = requireArguments().getStringArrayList(ARG_CANDIDATES).orEmpty()
        adapter = AddAdapter(candidates, selected) { name ->
            if (!selected.add(name)) selected.remove(name)
            adapter.notifyDataSetChanged()
            refreshAddButton()
        }
        val list = view.findViewById<RecyclerView>(R.id.add_language_list)
        list.layoutManager = LinearLayoutManager(requireContext())
        list.adapter = adapter
        addButton = view.findViewById<Button>(R.id.btn_add_selected)
        addButton.setOnClickListener {
            val ordered = candidates.filter { it in selected }
            (activity as? Listener)?.onLanguagesPicked(ordered)
            dismiss()
        }
        refreshAddButton()
    }

    private fun refreshAddButton() {
        val count = selected.size
        addButton.text = if (count == 0) "Add" else "Add ($count)"
        addButton.isEnabled = count > 0
        addButton.background = addBackground(count > 0)
        addButton.backgroundTintList = null
        addButton.setTextColor(
            ContextCompat.getColor(
                requireContext(),
                if (count > 0) android.R.color.black else R.color.setup_ivory_60
            )
        )
    }

    private fun addBackground(enabled: Boolean): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(14).toFloat()
        if (enabled) {
            setColor(ContextCompat.getColor(requireContext(), R.color.setup_ivory))
        } else {
            setColor(ContextCompat.getColor(requireContext(), R.color.setup_bg))
            setStroke(dp(1), ContextCompat.getColor(requireContext(), R.color.setup_border))
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private class AddAdapter(
        private val candidates: List<String>,
        private val selected: Set<String>,
        private val onToggle: (String) -> Unit,
    ) : RecyclerView.Adapter<AddAdapter.Row>() {

        inner class Row(view: View) : RecyclerView.ViewHolder(view) {
            val name: TextView = view.findViewById(R.id.add_lang_name)
            val native: TextView = view.findViewById(R.id.add_lang_native)
            val check: TextView = view.findViewById(R.id.add_lang_check)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Row {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_add_language, parent, false)
            return Row(view)
        }

        override fun getItemCount(): Int = candidates.size

        override fun onBindViewHolder(holder: Row, position: Int) {
            val name = candidates[position]
            holder.name.text = name
            val script = LanguageList.nativeScript(name)
            holder.native.visibility = if (script == null) View.GONE else View.VISIBLE
            holder.native.text = script ?: ""
            val isSelected = name in selected
            holder.check.visibility = if (isSelected) View.VISIBLE else View.GONE
            holder.itemView.background = rowBackground(holder, isSelected)
            holder.itemView.setOnClickListener { onToggle(name) }
        }

        private fun rowBackground(holder: Row, isSelected: Boolean): GradientDrawable =
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = with(holder.itemView.resources.displayMetrics) {
                    12 * density
                }
                val context = holder.itemView.context
                if (isSelected) {
                    setColor(ContextCompat.getColor(context, R.color.setup_card))
                    setStroke(
                        (1 * holder.itemView.resources.displayMetrics.density).toInt(),
                        ContextCompat.getColor(context, R.color.setup_ivory_60)
                    )
                } else {
                    setColor(ContextCompat.getColor(context, android.R.color.transparent))
                }
            }
    }
}
