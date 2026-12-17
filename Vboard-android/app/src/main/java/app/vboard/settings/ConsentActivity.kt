package app.vboard.settings

import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import app.vboard.BackendClient
import app.vboard.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * One-time data-consent prompt, shown after Setup + tour and before Home
 * (and on later launches for accounts that never answered). The matching
 * card is preselected by product decision; the user can tap the other card
 * to say no before Next. Next saves
 * via PATCH /v1/me/consent. On failure the choice stays OFF, the prompt is
 * NOT marked seen for this account, and the user is let into Home anyway.
 * Never logs text, audio, tokens, or the choice.
 */
class ConsentActivity : AppCompatActivity() {

    private lateinit var store: SettingsStore
    private lateinit var auth: AuthStore
    private lateinit var tokens: TokenProvider
    private var activeClient: BackendClient? = null
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var cardShare: LinearLayout
    private lateinit var cardDontShare: LinearLayout
    private lateinit var dotShare: View
    private lateinit var dotDontShare: View
    private lateinit var nextButton: Button

    /** True = "Improve Vboard for everyone" (preselected); false = "Don't share data". */
    private var shareSelected = true
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_consent)
        store = SettingsStore(this)
        auth = AuthStore(this)
        tokens = TokenProvider(store, auth)
        cardShare = findViewById(R.id.card_share)
        cardDontShare = findViewById(R.id.card_dont_share)
        dotShare = findViewById(R.id.dot_share)
        dotDontShare = findViewById(R.id.dot_dont_share)
        nextButton = findViewById(R.id.btn_next)
        nextButton.background = whiteButtonBackground()
        nextButton.backgroundTintList = null
        nextButton.setTextColor(ContextCompat.getColor(this, android.R.color.black))
        cardShare.setOnClickListener { select(share = true) }
        cardDontShare.setOnClickListener { select(share = false) }
        nextButton.setOnClickListener { onNext() }
        renderSelection()
    }

    override fun onDestroy() {
        activeClient?.cancel()
        activeClient = null
        uiScope.cancel()
        super.onDestroy()
    }

    private fun select(share: Boolean) {
        if (busy) return
        shareSelected = share
        renderSelection()
    }

    /** Card + dot styling mirrors Home cards and Tour dots (programmatic). */
    private fun renderSelection() {
        cardShare.background = cardBackground(selected = shareSelected)
        cardDontShare.background = cardBackground(selected = !shareSelected)
        dotShare.background = dotBackground(selected = shareSelected)
        dotDontShare.background = dotBackground(selected = !shareSelected)
    }

    private fun onNext() {
        if (busy) return
        busy = true
        nextButton.isEnabled = false
        nextButton.alpha = 0.6f
        val choice = shareSelected
        uiScope.launch {
            val saved = saveChoice(choice)
            if (saved) {
                store.setConsentSeen(auth.getUserId())
                refreshCache()
            } else {
                Toast.makeText(
                    this@ConsentActivity,
                    "Couldn't save your choice. We'll ask again next time.",
                    Toast.LENGTH_LONG,
                ).show()
            }
            goHome()
        }
    }

    /** PATCH with one silent refresh-and-retry on 401. Any 2xx is success. */
    private suspend fun saveChoice(choice: Boolean): Boolean {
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
            activeClient = null
        }
    }

    /** Best effort: refresh the cached /v1/me snapshot after a saved choice. */
    private suspend fun refreshCache() {
        val token = tokens.validAccessToken() ?: return
        val client = BackendClient(store.getBackendUrl())
        activeClient = client
        try {
            val result = withContext(Dispatchers.IO) {
                try {
                    client.me(token)
                } catch (_: IOException) {
                    null
                } catch (_: Exception) {
                    null
                }
            } ?: return
            if (result.httpCode == 200) {
                MeParser.parse(result.body)?.let { HomeCacheStore(this).save(it) }
            }
        } finally {
            activeClient = null
        }
    }

    private fun goHome() {
        if (isFinishing) return
        startActivity(Intent(this, HomeActivity::class.java))
        finish()
    }

    private fun cardBackground(selected: Boolean): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(16).toFloat()
            setColor(color(R.color.setup_card))
            setStroke(
                dp(if (selected) 2 else 1),
                color(if (selected) R.color.setup_ivory else R.color.setup_border),
            )
        }
    }

    private fun dotBackground(selected: Boolean): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (selected) {
                setColor(color(R.color.setup_ivory))
            } else {
                setColor(ContextCompat.getColor(this@ConsentActivity, android.R.color.transparent))
                setStroke(dp(1), color(R.color.setup_ivory_60))
            }
        }
    }

    private fun whiteButtonBackground(): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(14).toFloat()
            setColor(ContextCompat.getColor(this@ConsentActivity, android.R.color.white))
        }
    }

    private fun color(id: Int): Int = ContextCompat.getColor(this, id)

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    companion object {
        /**
         * Intent for the step right before Home: the consent prompt when
         * this account never answered, else Home directly. A cached server
         * choice (`consent_updated_at` set) is adopted as seen locally.
         */
        fun beforeHomeIntent(context: Context): Intent {
            val store = SettingsStore(context)
            val userId = AuthStore(context).getUserId()
            val cachedUpdatedAt = HomeCacheStore(context).load()?.consentUpdatedAt
            val seen = store.hasSeenConsent(userId)
            if (!seen && !cachedUpdatedAt.isNullOrBlank()) {
                store.setConsentSeen(userId)
            }
            val show = ConsentGate.shouldShow(seen, cachedUpdatedAt)
            return Intent(context, if (show) ConsentActivity::class.java else HomeActivity::class.java)
        }
    }
}
