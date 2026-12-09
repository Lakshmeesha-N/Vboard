package app.vboard.settings

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.vboard.BackArrowDrawable
import app.vboard.R

/**
 * Standalone language picker (mockup: dark bg, ranked rows, Primary tag,
 * Add-language row, white Save). Opened from Setup step 4 Edit actions.
 * Saves through SettingsStore in the same CSV format — backend order unchanged.
 * Offline-safe: no network calls. Rotation-safe via saved state.
 */
class LanguagesActivity : AppCompatActivity(), LanguagesAddSheet.Listener {

    private lateinit var store: SettingsStore
    private lateinit var adapter: LanguagesAdapter
    private val items = mutableListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_languages)
        store = SettingsStore(this)
        val restored = savedInstanceState?.getStringArrayList(KEY_ITEMS)
        if (restored != null) items.addAll(restored) else items.addAll(store.getLanguages())

        findViewById<ImageView>(R.id.btn_back).apply {
            setImageDrawable(BackArrowDrawable(this@LanguagesActivity))
            setOnClickListener { finish() }
        }

        val list = findViewById<RecyclerView>(R.id.language_list)
        list.layoutManager = LinearLayoutManager(this)
        adapter = LanguagesAdapter(this, items, onRemove = { removeAt(it) })
        list.adapter = adapter
        val touchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0
        ) {
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder,
            ): Boolean {
                adapter.move(viewHolder.adapterPosition, target.adapterPosition)
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit
            override fun isLongPressDragEnabled(): Boolean = false
        })
        touchHelper.attachToRecyclerView(list)
        adapter.onStartDrag = { touchHelper.startDrag(it) }

        findViewById<View>(R.id.add_language_row).apply {
            background = rowBackground(primary = false)
            setOnClickListener { showAddSheet() }
        }
        findViewById<Button>(R.id.btn_save_languages).setOnClickListener { saveAndClose() }
        refreshChrome()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(KEY_ITEMS, ArrayList(items))
    }

    override fun onLanguagesPicked(names: List<String>) {
        if (names.isEmpty()) return
        var added = 0
        for (name in names) {
            val next = LanguageList.addEnd(items, name)
            if (next.size == items.size) break
            items.clear()
            items.addAll(next)
            added++
        }
        if (added == 0) {
            Toast.makeText(this, "Maximum 5 languages.", Toast.LENGTH_SHORT).show()
            return
        }
        if (added < names.size) {
            Toast.makeText(this, "Added $added (maximum 5).", Toast.LENGTH_SHORT).show()
        }
        adapter.notifyDataSetChanged()
        refreshChrome()
    }

    private fun removeAt(index: Int) {
        if (items.size <= LanguageList.MIN_SELECTION) {
            Toast.makeText(this, "Need at least 1 language.", Toast.LENGTH_SHORT).show()
            return
        }
        val next = LanguageList.removeAt(items, index)
        if (next.size == items.size) return
        items.clear()
        items.addAll(next)
        adapter.notifyDataSetChanged()
        refreshChrome()
    }

    private fun showAddSheet() {
        LanguagesAddSheet.new(LanguageList.addSheetOrder(items))
            .show(supportFragmentManager, TAG_ADD_SHEET)
    }

    private fun refreshChrome() {
        adapter.notifyDataSetChanged()
        findViewById<View>(R.id.add_language_row).visibility =
            if (items.size >= LanguageList.MAX_SELECTION) View.GONE else View.VISIBLE
        val save = findViewById<Button>(R.id.btn_save_languages)
        val ok = LanguageList.isValid(items)
        save.isEnabled = ok
        save.background = saveBackground(ok)
        save.backgroundTintList = null
        save.setTextColor(
            color(if (ok) android.R.color.black else R.color.setup_ivory_60)
        )
    }

    private fun saveAndClose() {
        if (!LanguageList.isValid(items)) {
            Toast.makeText(this, "Pick 1 to 5 languages.", Toast.LENGTH_SHORT).show()
            return
        }
        if (!store.setLanguagesCsv(LanguageList.format(items))) {
            Toast.makeText(this, "Could not save. Try again.", Toast.LENGTH_SHORT).show()
            return
        }
        finish() // MainActivity.onResume refreshSteps() picks up the new order.
    }

    private fun rowBackground(primary: Boolean): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(16).toFloat()
        setColor(color(R.color.setup_card))
        setStroke(dp(1), color(if (primary) R.color.setup_ivory_60 else R.color.setup_border))
    }

    private fun saveBackground(enabled: Boolean): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(14).toFloat()
        if (enabled) {
            setColor(color(R.color.setup_ivory))
        } else {
            setColor(color(R.color.setup_bg))
            setStroke(dp(1), color(R.color.setup_border))
        }
    }

    private fun color(id: Int): Int = ContextCompat.getColor(this, id)

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val KEY_ITEMS = "items"
        private const val TAG_ADD_SHEET = "add_language"
    }
}
