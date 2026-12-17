package app.vboard.settings

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import app.vboard.R
import kotlin.math.abs

/**
 * One-time 4-card feature tour, shown right after Setup's Continue.
 * Swipe/Next move forward, system Back moves to the previous card (Back on
 * card 1 finishes as skipped). Skip (cards 1-3 only) and Get started mark
 * the tour seen and end exactly like Setup's Continue does today. Reopens
 * never show the tour again. No typed text here — all strings are static.
 */
class TourActivity : AppCompatActivity() {

    private lateinit var store: SettingsStore
    private var index: Int = 0

    private lateinit var skipButton: TextView
    private lateinit var illustration: TourIllustrationView
    private lateinit var titleView: TextView
    private lateinit var helperView: TextView
    private lateinit var dotsRow: LinearLayout
    private lateinit var actionButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = SettingsStore(this)
        if (store.hasSeenTour()) {
            finish()
            return
        }
        setContentView(R.layout.activity_tour)
        skipButton = findViewById(R.id.btn_skip)
        illustration = findViewById(R.id.tour_illustration)
        titleView = findViewById(R.id.tour_title)
        helperView = findViewById(R.id.tour_helper)
        dotsRow = findViewById(R.id.tour_dots)
        actionButton = findViewById(R.id.btn_tour_action)

        index = savedInstanceState?.getInt(KEY_INDEX, 0) ?: 0
        actionButton.background = whiteButtonBackground()
        actionButton.backgroundTintList = null
        actionButton.setTextColor(ContextCompat.getColor(this, android.R.color.black))

        skipButton.setOnClickListener { finishTour() }
        actionButton.setOnClickListener {
            val ahead = TourCards.next(index)
            if (ahead == null) finishTour() else render(ahead)
        }
        findViewById<View>(R.id.tour_root).setOnTouchListener(SwipeListener())
        onBackPressedDispatcher.addCallback(this, TourBackCallback())

        render(index)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_INDEX, index)
    }

    private fun render(position: Int) {
        index = position
        val card = TourCards.cards[position]
        titleView.text = card.title
        helperView.text = card.helper
        illustration.cardIndex = position
        skipButton.visibility = if (TourCards.skipVisible(position)) View.VISIBLE else View.INVISIBLE
        actionButton.text = TourCards.buttonLabel(position)
        renderDots(position)
    }

    private fun renderDots(position: Int) {
        dotsRow.removeAllViews()
        for (dot in 0 until TourCards.COUNT) {
            val filled = dot == position
            val view = View(this)
            val size = dp(9)
            val params = LinearLayout.LayoutParams(size, size)
            params.marginStart = dp(4)
            params.marginEnd = dp(4)
            view.layoutParams = params
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (filled) {
                    setColor(ContextCompat.getColor(this@TourActivity, R.color.setup_ivory))
                } else {
                    setColor(ContextCompat.getColor(this@TourActivity, android.R.color.transparent))
                    setStroke(
                        dp(1),
                        ContextCompat.getColor(this@TourActivity, R.color.setup_ivory_60),
                    )
                }
            }
            dotsRow.addView(view)
        }
    }

    private fun finishTour() {
        if (!store.hasSeenTour()) store.setTourSeen()
        // Consent sits between the tour and Home (tour Skip only skips the tour).
        startActivity(ConsentActivity.beforeHomeIntent(this))
        finish()
    }

    private inner class SwipeListener : View.OnTouchListener {
        private val detector = GestureDetector(
            this@TourActivity,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onFling(
                    start: MotionEvent?,
                    end: MotionEvent,
                    velocityX: Float,
                    velocityY: Float,
                ): Boolean {
                    if (start == null) return false
                    val dx = end.x - start.x
                    if (abs(dx) < dp(SWIPE_MIN_DP).toFloat() || abs(dx) < abs(end.y - start.y)) {
                        return false
                    }
                    if (dx < 0) {
                        val ahead = TourCards.next(index)
                        if (ahead == null) finishTour() else render(ahead)
                    } else {
                        TourCards.back(index)?.let { render(it) }
                    }
                    return true
                }
            },
        )

        override fun onTouch(view: View, event: MotionEvent): Boolean = detector.onTouchEvent(event)
    }

    private inner class TourBackCallback : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            val behind = TourCards.back(index)
            if (behind == null) finishTour() else render(behind)
        }
    }

    private fun whiteButtonBackground(): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(14).toFloat()
            setColor(ContextCompat.getColor(this@TourActivity, android.R.color.white))
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val KEY_INDEX = "tour_index"
        private const val SWIPE_MIN_DP = 80
    }
}
