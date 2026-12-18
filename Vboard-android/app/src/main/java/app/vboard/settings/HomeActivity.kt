package app.vboard.settings

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import app.vboard.BackendClient
import app.vboard.BuildConfig
import app.vboard.R
import app.vboard.UsageRingView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Calendar

/**
 * Home + Settings (two tabs, one activity, no new activity for Settings).
 * Opens instantly on the cached /v1/me result, then refreshes in the
 * background (at most every 30s). Counts/plan/name/email only — never logs
 * tokens, names, emails, or any typed text.
 */
class HomeActivity : AppCompatActivity() {

    private lateinit var store: SettingsStore
    private lateinit var auth: AuthStore
    private lateinit var cache: HomeCacheStore
    private lateinit var tokens: TokenProvider
    private var activeClient: BackendClient? = null
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var lastRefreshMs: Long = 0L

    private lateinit var homeTab: ScrollView
    private lateinit var settingsTab: ScrollView
    private lateinit var greetingView: TextView
    private lateinit var badgeView: TextView
    private lateinit var offlineView: TextView
    private lateinit var ringView: UsageRingView
    private lateinit var wordsUsedView: TextView
    private lateinit var wordsOfView: TextView
    private lateinit var resetsView: TextView
    private lateinit var remainingView: TextView
    private lateinit var streakView: TextView
    private lateinit var cleanupView: TextView
    private lateinit var cleanupFill: View
    private lateinit var emptyView: TextView
    private lateinit var cardWords: LinearLayout
    private lateinit var cardStreak: LinearLayout
    private lateinit var cardCleanups: LinearLayout
    private lateinit var accountName: TextView
    private lateinit var accountEmail: TextView
    private lateinit var languagesSummary: TextView
    private lateinit var keyboardHeightSummary: TextView
    private lateinit var planValue: TextView
    private lateinit var versionValue: TextView
    private lateinit var logoutButton: Button
    private lateinit var trainingConsentSwitch: SwitchCompat
    private lateinit var deleteMyDataButton: Button
    private lateinit var dataStatusView: TextView
    private var consentSaving = false
    private var syncingConsentSwitch = false
    private var deleteInFlight = false
    private lateinit var tabHome: LinearLayout
    private lateinit var tabSettings: LinearLayout
    private lateinit var tabHomeIcon: ImageView
    private lateinit var tabHomeLabel: TextView
    private lateinit var tabSettingsIcon: ImageView
    private lateinit var tabSettingsLabel: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)
        store = SettingsStore(this)
        auth = AuthStore(this)
        cache = HomeCacheStore(this)
        tokens = TokenProvider(store, auth)
        lastRefreshMs = savedInstanceState?.getLong(KEY_LAST_REFRESH, 0L) ?: 0L
        bindViews()
        styleStatic()
        selectTab(home = true)
        render(cache.load(), offline = null)
        refresh(force = false)
    }

    override fun onResume() {
        super.onResume()
        languagesSummary.text = store.getLanguages().joinToString(", ")
        keyboardHeightSummary.text = BoardHeight.summary(store.getKeyboardHeightDp())
        refresh(force = false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(KEY_LAST_REFRESH, lastRefreshMs)
    }

    override fun onDestroy() {
        activeClient?.cancel()
        activeClient = null
        uiScope.cancel()
        super.onDestroy()
    }

    // ---- tabs ----

    private fun selectTab(home: Boolean) {
        homeTab.visibility = if (home) View.VISIBLE else View.GONE
        settingsTab.visibility = if (home) View.GONE else View.VISIBLE
        val ivory = color(R.color.setup_ivory)
        val dim = color(R.color.setup_ivory_60)
        tabHomeLabel.setTextColor(if (home) ivory else dim)
        tabSettingsLabel.setTextColor(if (home) dim else ivory)
        tabHomeIcon.imageAlpha = if (home) 255 else 140
        tabSettingsIcon.imageAlpha = if (home) 140 else 255
    }

    // ---- data ----

    private fun refresh(force: Boolean) {
        if (!force && System.currentTimeMillis() - lastRefreshMs < REFRESH_MIN_MS) return
        lastRefreshMs = System.currentTimeMillis()
        uiScope.launch {
            val cached = cache.load()
            val token = tokens.validAccessToken()
            if (token == null) {
                // Dead session is already cleared by the provider; network
                // trouble leaves the login intact — keep showing the cache.
                if (!auth.isLoggedIn()) {
                    goWelcome()
                    return@launch
                }
                render(cached, offline = cached != null)
                return@launch
            }
            fetchWith(token, cached)
        }
    }

    private suspend fun fetchWith(token: String, cached: UsageSnapshot?) {
        val client = BackendClient(store.getBackendUrl())
        activeClient = client
        try {
            val first = withContext(Dispatchers.IO) {
                try {
                    client.me(token)
                } catch (_: IOException) {
                    null
                } catch (_: Exception) {
                    null
                }
            } ?: run {
                render(cached, offline = cached != null)
                return
            }
            when (first.httpCode) {
                200 -> {
                    val snapshot = MeParser.parse(first.body)
                    if (snapshot == null) {
                        render(cached, offline = cached != null, serverError = true)
                    } else {
                        cache.save(snapshot)
                        render(snapshot, offline = null)
                    }
                }
                401 -> {
                    when (tokens.refreshNow()) {
                        is TokenProvider.RefreshOutcome.Success -> {
                            val retryToken = auth.accessToken
                            if (retryToken == null) {
                                render(cached, offline = cached != null)
                                return
                            }
                            val retry = withContext(Dispatchers.IO) {
                                try {
                                    client.me(retryToken)
                                } catch (_: IOException) {
                                    null
                                } catch (_: Exception) {
                                    null
                                }
                            }
                            val parsed = retry
                                ?.takeIf { it.httpCode == 200 }
                                ?.let { MeParser.parse(it.body) }
                            if (parsed != null) {
                                cache.save(parsed)
                                render(parsed, offline = null)
                            } else if (!auth.isLoggedIn()) {
                                goWelcome()
                            } else {
                                render(cached, offline = cached != null)
                            }
                        }
                        TokenProvider.RefreshOutcome.InvalidGrant -> goWelcome()
                        else -> {
                            if (!auth.isLoggedIn()) goWelcome()
                            else render(cached, offline = cached != null)
                        }
                    }
                }
                else -> render(cached, offline = cached != null, serverError = true)
            }
        } finally {
            activeClient = null
        }
    }

    // ---- render (counts and names only, never logged) ----

    private fun render(snapshot: UsageSnapshot?, offline: Boolean?, serverError: Boolean = false) {
        val name = snapshot?.name?.ifBlank { null } ?: auth.getUserName()
        val first = HomeData.firstName(name)
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        greetingView.text = if (first.isEmpty()) {
            HomeData.greeting(hour)
        } else {
            "${HomeData.greeting(hour)}, $first"
        }
        val plan = snapshot?.plan ?: "free"
        badgeView.text = HomeData.planBadge(plan)

        if (snapshot == null) {
            cardWords.visibility = View.GONE
            cardStreak.visibility = View.GONE
            cardCleanups.visibility = View.GONE
            emptyView.visibility = View.VISIBLE
            offlineView.visibility = View.GONE
        } else {
            emptyView.visibility = View.GONE
            cardWords.visibility = View.VISIBLE
            cardStreak.visibility = View.VISIBLE
            cardCleanups.visibility = View.VISIBLE
            ringView.fraction = HomeData.ringFraction(snapshot.wordsUsed, snapshot.wordsLimit)
            wordsUsedView.text = HomeData.formatCount(snapshot.wordsUsed)
            wordsOfView.text = "of ${HomeData.formatCount(snapshot.wordsLimit)} words"
            resetsView.text = HomeData.resetLine(snapshot.resetsAt).orEmpty()
            remainingView.text =
                "${HomeData.formatCount(HomeData.remainingWords(snapshot.wordsUsed, snapshot.wordsLimit))} words remaining"
            streakView.text = "${HomeData.formatCount(snapshot.streakDays)} days"
            cleanupView.text =
                "${HomeData.formatCount(snapshot.cleanupUsed)} / ${HomeData.formatCount(snapshot.cleanupLimit)} this week"
            cleanupFill.post {
                val track = (cleanupFill.parent as View).width
                val params = cleanupFill.layoutParams
                params.width = (track * HomeData.ringFraction(snapshot.cleanupUsed, snapshot.cleanupLimit)).toInt()
                cleanupFill.layoutParams = params
            }
        }

        offlineView.visibility = if (snapshot != null && offline == true) View.VISIBLE else View.GONE
        if (offline == true) {
            offlineView.text = if (serverError) {
                "Couldn't refresh. Showing your last saved numbers."
            } else {
                "Offline. Showing your last saved numbers."
            }
        }

        accountName.text = snapshot?.name?.ifBlank { null } ?: auth.getUserName().orEmpty()
        accountEmail.text = snapshot?.email?.ifBlank { null } ?: auth.getUserEmail().orEmpty()
        if (!consentSaving) {
            setConsentSwitch(snapshot?.trainingConsent ?: false)
        }
        languagesSummary.text = store.getLanguages().joinToString(", ")
        keyboardHeightSummary.text = BoardHeight.summary(store.getKeyboardHeightDp())
        planValue.text = HomeData.planLabel(plan)
        versionValue.text = BuildConfig.VERSION_NAME
    }

    // ---- actions ----

    /** Programmatic switch sync; never fires the toggle handler. */
    private fun setConsentSwitch(value: Boolean) {
        syncingConsentSwitch = true
        trainingConsentSwitch.isChecked = value
        syncingConsentSwitch = false
    }

    private fun showDataStatus(message: String?) {
        if (message == null) {
            dataStatusView.visibility = View.GONE
        } else {
            dataStatusView.text = message
            dataStatusView.visibility = View.VISIBLE
        }
    }

    private fun updateCachedConsent(value: Boolean) {
        val cached = cache.load() ?: return
        cache.save(cached.copy(trainingConsent = value))
    }

    /** Pessimistic toggle: disabled while saving; failure reverts + message. */
    private fun onConsentToggled(desired: Boolean) {
        if (consentSaving || syncingConsentSwitch) return
        consentSaving = true
        trainingConsentSwitch.isEnabled = false
        showDataStatus(null)
        uiScope.launch {
            val saved = patchConsentWithRetry(desired)
            consentSaving = false
            trainingConsentSwitch.isEnabled = true
            if (saved) {
                store.setConsentSeen(auth.getUserId())
                updateCachedConsent(desired)
                setConsentSwitch(desired)
                refresh(force = true)
            } else {
                setConsentSwitch(!desired)
                showDataStatus("Couldn't save your change. Try again.")
            }
        }
    }

    private suspend fun patchConsentWithRetry(choice: Boolean): Boolean {
        val token = tokens.validAccessToken() ?: return false
        val client = BackendClient(store.getBackendUrl())
        activeClient = client
        try {
            var result = withContext(Dispatchers.IO) {
                try {
                    client.patchConsent(token, choice)
                } catch (_: IOException) {
                    null
                } catch (_: Exception) {
                    null
                }
            } ?: return false
            if (result.httpCode == 401) {
                if (tokens.refreshNow() !is TokenProvider.RefreshOutcome.Success) return false
                val retryToken = tokens.validAccessToken() ?: return false
                result = withContext(Dispatchers.IO) {
                    try {
                        client.patchConsent(retryToken, choice)
                    } catch (_: IOException) {
                        null
                    } catch (_: Exception) {
                        null
                    }
                } ?: return false
            }
            return result.httpCode in 200..299
        } finally {
            if (activeClient === client) activeClient = null
        }
    }

    private fun onDeleteMyDataClick() {
        if (deleteInFlight) return
        AlertDialog.Builder(this)
            .setTitle("Delete my data")
            .setMessage("All this will be deleted within 14 days. Consent will be set to OFF. This can't be undone.")
            .setPositiveButton("Delete") { _, _ -> deleteMyData() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun deleteMyData() {
        if (deleteInFlight) return
        deleteInFlight = true
        deleteMyDataButton.isEnabled = false
        showDataStatus("Deleting your data...")
        uiScope.launch {
            val message = deleteWithRetry()
            deleteInFlight = false
            deleteMyDataButton.isEnabled = true
            if (message == null) {
                showDataStatus(DataDeletion.MSG_ERROR)
            } else {
                showDataStatus(message)
                // Backend turns consent off on delete; mirror it locally.
                updateCachedConsent(false)
                setConsentSwitch(false)
                refresh(force = true)
            }
        }
    }

    /** Null = any error (never a fake success); otherwise the result message. */
    private suspend fun deleteWithRetry(): String? {
        val token = tokens.validAccessToken() ?: return null
        val client = BackendClient(store.getBackendUrl())
        activeClient = client
        try {
            var result = withContext(Dispatchers.IO) {
                try {
                    client.deleteMyData(token)
                } catch (_: IOException) {
                    null
                } catch (_: Exception) {
                    null
                }
            } ?: return null
            if (result.httpCode == 401) {
                if (tokens.refreshNow() !is TokenProvider.RefreshOutcome.Success) {
                    return null
                }
                val retryToken = tokens.validAccessToken() ?: return null
                result = withContext(Dispatchers.IO) {
                    try {
                        client.deleteMyData(retryToken)
                    } catch (_: IOException) {
                        null
                    } catch (_: Exception) {
                        null
                    }
                } ?: return null
            }
            if (result.httpCode != 200) return null
            if (!DataDeletion.isDeletionRequested(result.body)) return null
            return DataDeletion.MSG_REQUESTED
        } finally {
            if (activeClient === client) activeClient = null
        }
    }

    private fun onLogout() {
        val bearer = auth.accessToken
        val url = store.getBackendUrl()
        val deviceId = store.getDeviceId()
        auth.clear()
        cache.clear()
        uiScope.launch {
            try {
                // Forget the last Google account so the next sign-in shows the picker.
                CredentialManager.create(this@HomeActivity)
                    .clearCredentialState(ClearCredentialStateRequest())
            } catch (_: Exception) {
                // Best effort; local state is already cleared.
            }
            if (bearer != null) {
                withContext(Dispatchers.IO) {
                    try {
                        BackendClient(url).logout(bearer, deviceId)
                    } catch (_: Exception) {
                    }
                }
            }
            goWelcome()
        }
    }

    private fun goWelcome() {
        if (isFinishing) return
        startActivity(Intent(this, WelcomeActivity::class.java))
        finish()
    }

    // ---- views ----

    private fun bindViews() {
        homeTab = findViewById(R.id.home_tab)
        settingsTab = findViewById(R.id.settings_tab)
        greetingView = findViewById(R.id.home_greeting)
        badgeView = findViewById(R.id.home_badge)
        offlineView = findViewById(R.id.home_offline)
        ringView = findViewById(R.id.ring_view)
        wordsUsedView = findViewById(R.id.words_used)
        wordsOfView = findViewById(R.id.words_of)
        resetsView = findViewById(R.id.words_resets)
        remainingView = findViewById(R.id.words_remaining)
        streakView = findViewById(R.id.streak_value)
        cleanupView = findViewById(R.id.cleanup_value)
        cleanupFill = findViewById(R.id.cleanup_fill)
        emptyView = findViewById(R.id.home_empty)
        cardWords = findViewById(R.id.card_words)
        cardStreak = findViewById(R.id.card_streak)
        cardCleanups = findViewById(R.id.card_cleanups)
        accountName = findViewById(R.id.row_account_name)
        accountEmail = findViewById(R.id.row_account_email)
        languagesSummary = findViewById(R.id.row_languages)
        keyboardHeightSummary = findViewById(R.id.row_keyboard_height)
        planValue = findViewById(R.id.row_plan_value)
        versionValue = findViewById(R.id.row_version_value)
        logoutButton = findViewById(R.id.btn_logout)
        trainingConsentSwitch = findViewById(R.id.switch_training_consent)
        deleteMyDataButton = findViewById(R.id.btn_delete_my_data)
        dataStatusView = findViewById(R.id.tv_data_status)
        tabHome = findViewById(R.id.tab_home)
        tabSettings = findViewById(R.id.tab_settings)
        tabHomeIcon = findViewById(R.id.tab_home_icon)
        tabHomeLabel = findViewById(R.id.tab_home_label)
        tabSettingsIcon = findViewById(R.id.tab_settings_icon)
        tabSettingsLabel = findViewById(R.id.tab_settings_label)

        tabHome.setOnClickListener { selectTab(home = true) }
        tabSettings.setOnClickListener { selectTab(home = false) }
        findViewById<LinearLayout>(R.id.row_languages_box).setOnClickListener {
            startActivity(Intent(this, LanguagesActivity::class.java))
        }
        findViewById<LinearLayout>(R.id.row_keyboard_height_box).setOnClickListener {
            startActivity(Intent(this, KeyboardHeightActivity::class.java))
        }
        logoutButton.setOnClickListener { onLogout() }
        trainingConsentSwitch.setOnCheckedChangeListener { _, isChecked ->
            onConsentToggled(isChecked)
        }
        deleteMyDataButton.setOnClickListener { onDeleteMyDataClick() }
    }

    private fun styleStatic() {
        // Fresh drawable per view: sharing one instance corrupts bounds.
        cardWords.background = cardBackground()
        cardStreak.background = cardBackground()
        cardCleanups.background = cardBackground()
        findViewById<LinearLayout>(R.id.row_account).background = cardBackground()
        findViewById<LinearLayout>(R.id.row_languages_box).background = cardBackground()
        findViewById<LinearLayout>(R.id.row_keyboard_height_box).background = cardBackground()
        findViewById<LinearLayout>(R.id.row_plan).background = cardBackground()
        findViewById<LinearLayout>(R.id.row_version).background = cardBackground()
        findViewById<LinearLayout>(R.id.row_privacy).background = cardBackground()
        badgeView.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(8).toFloat()
            setStroke(dp(1), color(R.color.setup_ivory_60))
        }
        logoutButton.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(14).toFloat()
            setStroke(dp(1), color(R.color.setup_ivory_60))
        }
        logoutButton.backgroundTintList = null
        logoutButton.setTextColor(color(R.color.setup_ivory))
        // Small text-style delete entry (no border box, like a link).
        deleteMyDataButton.background = null
        deleteMyDataButton.backgroundTintList = null
        deleteMyDataButton.setTextColor(color(R.color.setup_error))
        trainingConsentSwitch.thumbTintList =
            ColorStateList.valueOf(color(R.color.setup_ivory))
        trainingConsentSwitch.trackTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(color(R.color.setup_done_fill), color(R.color.setup_card)),
        )
    }

    private fun cardBackground(): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(16).toFloat()
            setColor(color(R.color.setup_card))
            setStroke(dp(1), color(R.color.setup_border))
        }
    }

    private fun color(id: Int): Int = ContextCompat.getColor(this, id)

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val KEY_LAST_REFRESH = "home_last_refresh"
        private const val REFRESH_MIN_MS = 30_000L
    }
}
