package app.vboard.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import app.vboard.BuildConfig
import app.vboard.R

class MainActivity : AppCompatActivity() {

    private lateinit var store: SettingsStore
    private lateinit var stepsContainer: LinearLayout
    private lateinit var bottomHint: TextView
    private lateinit var continueButton: Button
    private val rows = mutableListOf<StepRow>()
    private lateinit var auth: AuthStore
    private lateinit var tokens: TokenProvider
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        store = SettingsStore(this)
        stepsContainer = findViewById(R.id.steps_container)
        bottomHint = findViewById(R.id.tv_bottom_hint)
        continueButton = findViewById(R.id.btn_continue)

        for (index in 0 until STEP_COUNT) {
            val rowView = layoutInflater.inflate(
                R.layout.item_setup_step, stepsContainer, false
            )
            stepsContainer.addView(rowView)
            rows.add(StepRow(rowView))
        }
        rows[STEP_SWITCH].wideButton.setOnClickListener { showImePicker() }
        continueButton.setOnClickListener { onContinue() }
        auth = AuthStore(this)
        tokens = TokenProvider(store, auth)
        // Silent heal: cached login opened instantly; only a dead session bounces to Welcome.
        if (auth.getRefreshToken() != null) {
            uiScope.launch {
                if (LoginGate.onBackgroundRefresh(tokens.refreshNow()) ==
                    LoginGate.RefreshAction.GoWelcome && !isFinishing
                ) {
                    Toast.makeText(
                        this@MainActivity,
                        "Session expired. Please sign in again.",
                        Toast.LENGTH_LONG,
                    ).show()
                    startActivity(Intent(this@MainActivity, WelcomeActivity::class.java))
                    finish()
                }
            }
        }

        wireDevUrlGroup()
        refreshSteps()
    }

    override fun onResume() {
        super.onResume()
        refreshSteps()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // System dialogs (IME picker, permission) don't pause the activity,
        // so onResume never fires on dismiss — focus gain is the refresh signal.
        if (hasFocus) refreshSteps()
    }

    override fun onDestroy() {
        uiScope.cancel()
        super.onDestroy()
    }

    // ---- step state ----

    private fun refreshSteps() {
        val enabled = isImeEnabled()
        val active = isImeActive()
        val mic = micGranted()
        val langs = store.hasLanguages()
        val states = SetupSteps.states(enabled, active, mic, langs)

        bindStep(rows[STEP_ENABLE], states[STEP_ENABLE], "Turn on Vboard",
            "Add it to your keyboards", STEP_ENABLE, isLast = false)
        bindStep(rows[STEP_SWITCH], states[STEP_SWITCH], "Switch to Vboard",
            "Make it your active keyboard to start typing", STEP_SWITCH, isLast = false)
        val micSubtitle = when {
            mic -> "For voice typing and speech-to-text"
            isMicBlocked() -> "Microphone is blocked. Open Settings to allow it."
            else -> "For voice typing and speech-to-text"
        }
        bindStep(rows[STEP_MIC], states[STEP_MIC], "Allow microphone",
            micSubtitle, STEP_MIC, isLast = false)
        val langSubtitle = if (langs) {
            store.getLanguages().joinToString(", ")
        } else {
            "Pick 1 to 5 languages, in your order."
        }
        bindStep(rows[STEP_LANGS], states[STEP_LANGS], "Your languages",
            langSubtitle, STEP_LANGS, isLast = true)

        val allDone = SetupSteps.continueEnabled(enabled, active, mic, langs)
        continueButton.isEnabled = allDone
        continueButton.background = continueBackground(allDone)
        continueButton.backgroundTintList = null
        continueButton.setTextColor(color(
            if (allDone) android.R.color.black else R.color.setup_ivory_60
        ))
        bottomHint.text = if (allDone) {
            "You're all set."
        } else {
            "Complete current step to continue"
        }
    }

    private fun bindStep(
        row: StepRow,
        state: SetupSteps.State,
        title: String,
        subtitle: String,
        step: Int,
        isLast: Boolean,
    ) {
        row.root.alpha = if (state == SetupSteps.State.UPCOMING) 0.45f else 1f
        row.title.text = title
        row.title.setTextColor(color(R.color.setup_ivory))
        row.subtitle.text = subtitle
        row.subtitle.setTextColor(color(R.color.setup_ivory_60))
        row.connector.visibility = if (isLast) View.GONE else View.VISIBLE
        row.connector.setBackgroundColor(color(R.color.setup_border))
        row.divider.visibility = if (isLast) View.GONE else View.VISIBLE

        val number = (step + 1).toString().padStart(2, '0')
        when (state) {
            SetupSteps.State.DONE -> {
                row.circle.text = "✓"
                row.circle.background = circleBackground(
                    fill = color(R.color.setup_done_fill), stroke = 0
                )
                row.circle.setTextColor(color(R.color.setup_bg))
                row.title.setTextColor(color(R.color.setup_ivory_60))
                row.card.background = null
                row.card.setPadding(dp(16), dp(4), dp(8), dp(4))
                row.icon.visibility = View.GONE
                row.trailing.visibility = View.VISIBLE
                row.trailing.text = "✓ Done"
                row.trailing.setTextColor(color(R.color.setup_ivory_60))
                row.trailing.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0)
                if (step == STEP_LANGS) {
                    // Languages stay editable after setup: the Done row keeps its Edit action.
                    row.trailing.text = "Edit"
                    row.trailing.setOnClickListener { openLanguageDialog() }
                    row.trailing.isClickable = true
                } else {
                    row.trailing.setOnClickListener(null)
                    row.trailing.isClickable = false
                }
                row.wideButton.visibility = View.GONE
            }
            SetupSteps.State.CURRENT -> {
                row.circle.text = number
                row.circle.background = dashedCircleBackground(
                    fill = color(R.color.setup_card),
                    stroke = color(R.color.setup_ivory),
                )
                row.circle.setTextColor(color(R.color.setup_ivory))
                row.card.background = cardBackground()
                row.card.setPadding(dp(16), dp(16), dp(16), dp(16))
                bindCurrentAction(row, step)
            }
            SetupSteps.State.UPCOMING -> {
                row.circle.text = number
                row.circle.background = circleBackground(
                    fill = color(R.color.setup_border), stroke = 0
                )
                row.circle.setTextColor(color(R.color.setup_ivory_60))
                row.card.background = null
                row.card.setPadding(dp(16), dp(4), dp(8), dp(4))
                row.icon.visibility = View.GONE
                row.trailing.visibility = View.VISIBLE
                row.trailing.text = upcomingAction(step)
                row.trailing.setTextColor(color(R.color.setup_ivory_60))
                if (step == STEP_MIC || step == STEP_LANGS) {
                    row.trailing.setCompoundDrawablesRelativeWithIntrinsicBounds(
                        R.drawable.ic_setup_edit, 0, 0, 0
                    )
                    row.trailing.compoundDrawablePadding = dp(6)
                } else {
                    row.trailing.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0)
                }
                row.trailing.setOnClickListener(null)
                row.trailing.isClickable = false
                row.wideButton.visibility = View.GONE
            }
        }
    }

    private fun upcomingAction(step: Int): String = when (step) {
        STEP_ENABLE -> "Enable"
        STEP_SWITCH -> "Switch"
        STEP_MIC -> "Allow"
        else -> "Edit"
    }

    private fun bindCurrentAction(row: StepRow, step: Int) {
        // Every current step gets the same wide action button (Switch style).
        row.icon.visibility = View.GONE
        row.trailing.visibility = View.GONE
        row.wideButton.visibility = View.VISIBLE
        row.wideButton.setTextColor(color(R.color.setup_ivory))
        row.wideButton.background = wideButtonBackground()
        row.wideButton.backgroundTintList = null
        when (step) {
            STEP_ENABLE -> {
                row.wideButton.text = "Enable  →"
                row.wideButton.setOnClickListener {
                    startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                }
            }
            STEP_SWITCH -> {
                row.icon.visibility = View.VISIBLE
                row.icon.setImageResource(R.drawable.ic_setup_keyboard)
                row.wideButton.text = "Switch  →"
                row.wideButton.setOnClickListener { showImePicker() }
            }
            STEP_MIC -> {
                if (isMicBlocked()) {
                    row.wideButton.text = "Settings  →"
                    row.wideButton.setOnClickListener { openAppSettings() }
                } else {
                    row.wideButton.text = "Allow  →"
                    row.wideButton.setOnClickListener { requestMic() }
                }
            }
            STEP_LANGS -> {
                row.wideButton.text = "Edit  →"
                row.wideButton.setOnClickListener { openLanguageDialog() }
            }
        }
    }

    // ---- detection: live system state, no stored flags ----

    private fun isImeEnabled(): Boolean {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        return imm.enabledInputMethodList.any { it.packageName == packageName }
    }

    private fun isImeActive(): Boolean {
        return try {
            val current = Settings.Secure.getString(
                contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD
            ) ?: return false
            current.startsWith("$packageName/")
        } catch (_: Exception) {
            false
        }
    }

    private fun micGranted(): Boolean = ContextCompat.checkSelfPermission(
        this, Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED

    private fun isMicBlocked(): Boolean = !micGranted() && store.wasMicRequested() &&
        !ActivityCompat.shouldShowRequestPermissionRationale(
            this, Manifest.permission.RECORD_AUDIO
        )

    // ---- existing actions (unchanged behavior) ----

    private fun showImePicker() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .showInputMethodPicker()
    }

    private fun requestMic() {
        if (micGranted()) {
            refreshSteps()
            return
        }
        store.setMicRequested()
        ActivityCompat.requestPermissions(
            this, arrayOf(Manifest.permission.RECORD_AUDIO), MIC_REQUEST
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == MIC_REQUEST) refreshSteps()
    }

    private fun openAppSettings() {
        startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null)
            )
        )
    }

    private fun openLanguageDialog() {
        // Standalone picker screen; onResume refreshSteps() picks up the saved order.
        startActivity(Intent(this, LanguagesActivity::class.java))
    }

    private fun wireDevUrlGroup() {
        // Hidden for normal users; debug builds keep it for adb-reverse development.
        val group = findViewById<LinearLayout>(R.id.dev_url_group)
        if (!BuildConfig.DEBUG) {
            group.visibility = View.GONE
            return
        }
        group.visibility = View.VISIBLE
        val urlField = findViewById<EditText>(R.id.et_backend_url)
        if (urlField.text.isEmpty()) urlField.setText(store.getBackendUrl())
        val urlStatus = findViewById<TextView>(R.id.tv_url_status)
        val saveButton = findViewById<Button>(R.id.btn_save_url)
        saveButton.background = wideButtonBackground()
        saveButton.backgroundTintList = null
        saveButton.setTextColor(color(R.color.setup_ivory))
        saveButton.setOnClickListener {
            if (store.setBackendUrl(urlField.text.toString())) {
                urlStatus.setTextColor(color(R.color.setup_ivory_60))
                urlStatus.text = "Saved."
            } else {
                urlStatus.setTextColor(color(R.color.setup_error))
                urlStatus.text = "Enter a URL starting with http:// or https://."
            }
        }
    }

    private fun onContinue() {
        Toast.makeText(
            this, "Setup complete — switch to Vboard to start typing.",
            Toast.LENGTH_LONG
        ).show()
        finish()
    }

    // ---- drawables (programmatic; no new drawable XML for shapes) ----

    private fun circleBackground(fill: Int, stroke: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            if (stroke != 0) setStroke(dp(2), stroke)
        }
    }

    private fun dashedCircleBackground(fill: Int, stroke: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            setStroke(dp(2), stroke, dp(6).toFloat(), dp(4).toFloat())
        }
    }

    private fun cardBackground(): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(16).toFloat()
            setColor(color(R.color.setup_card))
            setStroke(dp(1), color(R.color.setup_border))
        }
    }

    private fun wideButtonBackground(): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(color(R.color.setup_bg))
            setStroke(dp(1), color(R.color.setup_border))
        }
    }

    private fun continueBackground(enabled: Boolean): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(14).toFloat()
            if (enabled) {
                setColor(color(R.color.setup_ivory))
            } else {
                setColor(color(R.color.setup_bg))
                setStroke(dp(1), color(R.color.setup_border))
            }
        }
    }

    private fun color(id: Int): Int = ContextCompat.getColor(this, id)

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private class StepRow(root: View) {
        val root: View = root
        val circle: TextView = root.findViewById(R.id.step_circle)
        val connector: View = root.findViewById(R.id.step_connector)
        val divider: View = root.findViewById(R.id.step_divider)
        val card: LinearLayout = root.findViewById(R.id.step_card)
        val title: TextView = root.findViewById(R.id.step_title)
        val subtitle: TextView = root.findViewById(R.id.step_subtitle)
        val trailing: TextView = root.findViewById(R.id.step_trailing)
        val icon: ImageView = root.findViewById(R.id.step_icon)
        val wideButton: Button = root.findViewById(R.id.step_wide_button)
    }

    companion object {
        private const val MIC_REQUEST = 41
        private const val STEP_COUNT = 4
        private const val STEP_ENABLE = 0
        private const val STEP_SWITCH = 1
        private const val STEP_MIC = 2
        private const val STEP_LANGS = 3
    }
}
