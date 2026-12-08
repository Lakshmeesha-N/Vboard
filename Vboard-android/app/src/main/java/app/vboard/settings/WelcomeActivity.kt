package app.vboard.settings

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import app.vboard.AuthResponseParser
import app.vboard.BackendClient
import app.vboard.BuildConfig
import app.vboard.R
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * First app screen. When not logged in: Welcome + "Continue with Google".
 * On success: placeholder "Logged in as <name>" + Continue to [MainActivity].
 * No Bearer is ever attached to voice calls here; AUTH_REQUIRED stays false.
 * Never logs id_token, tokens, emails, or names.
 */
class WelcomeActivity : AppCompatActivity() {

    private lateinit var store: SettingsStore
    private lateinit var auth: AuthStore
    private lateinit var welcomeGroup: View
    private lateinit var loggedInGroup: View
    private lateinit var googleButton: LinearLayout
    private lateinit var buttonSpinner: ProgressBar
    private lateinit var errorText: TextView
    private lateinit var loggedInText: TextView
    private lateinit var tokens: TokenProvider
    private var activeClient: BackendClient? = null
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_welcome)
        store = SettingsStore(this)
        auth = AuthStore(this)
        welcomeGroup = findViewById(R.id.welcome_group)
        loggedInGroup = findViewById(R.id.logged_in_group)
        googleButton = findViewById(R.id.btn_google)
        buttonSpinner = findViewById(R.id.google_spinner)
        errorText = findViewById(R.id.tv_auth_error)
        loggedInText = findViewById(R.id.tv_logged_in)
        tokens = TokenProvider(store, auth)
        googleButton.setOnClickListener { signIn() }
        findViewById<Button>(R.id.btn_continue).setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java))
        }
        findViewById<Button>(R.id.btn_logout).setOnClickListener { logout() }
        if (auth.getRefreshToken() != null) {
            setBusy(true)
            uiScope.launch {
                when (tokens.refreshNow()) {
                    is TokenProvider.RefreshOutcome.Success -> showLoggedIn()
                    TokenProvider.RefreshOutcome.InvalidGrant -> {
                        setBusy(false)
                        showWelcome()
                    }
                    else -> {
                        setBusy(false)
                        showError("No connection. Try again.")
                        showWelcome()
                    }
                }
            }
        } else {
            auth.clear()
            showWelcome()
        }
    }

    override fun onDestroy() {
        activeClient?.cancel()
        activeClient = null
        uiScope.cancel()
        super.onDestroy()
    }

    private fun showWelcome() {
        welcomeGroup.visibility = View.VISIBLE
        loggedInGroup.visibility = View.GONE
    }

    private fun showLoggedIn() {
        welcomeGroup.visibility = View.GONE
        loggedInGroup.visibility = View.VISIBLE
        loggedInText.text = "Logged in as ${auth.getUserName() ?: ""}"
    }

    private fun setBusy(busy: Boolean) {
        googleButton.isEnabled = !busy
        googleButton.alpha = if (busy) 0.6f else 1f
        buttonSpinner.visibility = if (busy) View.VISIBLE else View.GONE
    }

    private fun showError(message: String) {
        errorText.text = message
        errorText.visibility = View.VISIBLE
    }

    private fun signIn() {
        val serverId = BuildConfig.GOOGLE_WEB_CLIENT_ID
        if (serverId.isBlank() || serverId == PLACEHOLDER_CLIENT_ID) {
            showError("Sign-in not configured yet.")
            return
        }
        errorText.visibility = View.GONE
        setBusy(true)
        uiScope.launch {
            try {
                if (auth.getRefreshToken() != null) {
                    when (tokens.refreshNow()) {
                        is TokenProvider.RefreshOutcome.Success -> {
                            showLoggedIn()
                            return@launch
                        }
                        TokenProvider.RefreshOutcome.InvalidGrant -> {
                            // Grant is dead; fall through to the Google flow.
                        }
                        else -> {
                            showError("No connection. Try again.")
                            return@launch
                        }
                    }
                }
                val option = GetSignInWithGoogleOption.Builder(serverId).build()
                val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
                val response = CredentialManager.create(this@WelcomeActivity)
                    .getCredential(this@WelcomeActivity, request)
                val credential = try {
                    GoogleIdTokenCredential.createFrom(response.credential.data)
                } catch (_: Exception) {
                    showError("Google sign-in failed. Try again.")
                    return@launch
                }
                val client = BackendClient(store.getBackendUrl())
                activeClient = client
                val result = withContext(Dispatchers.IO) {
                    client.googleLogin(
                        credential.idToken,
                        store.getDeviceId(),
                        BuildConfig.VERSION_NAME,
                    )
                }
                handleResult(result.httpCode, result.body)
            } catch (_: GetCredentialCancellationException) {
                showError("Sign-in cancelled.")
            } catch (_: GetCredentialException) {
                showError("Google sign-in failed. Try again.")
            } catch (_: IOException) {
                showError("No connection. Try again.")
            } catch (_: Exception) {
                showError("Something went wrong. Try again.")
            } finally {
                activeClient = null
                setBusy(false)
            }
        }
    }

    /** Snapshot tokens, clear local state, show Welcome, then best-effort logout POST. */
    private fun logout() {
        uiScope.launch {
            val bearer = auth.accessToken ?: auth.getRefreshToken()
            auth.clear()
            showWelcome()
            if (bearer == null) return@launch
            try {
                withContext(Dispatchers.IO) {
                    BackendClient(store.getBackendUrl()).logout(bearer, store.getDeviceId())
                }
            } catch (_: Exception) {
                // Best effort; local state is already cleared.
            }
        }
    }

    private fun handleResult(code: Int, body: String) {
        when (code) {
            200 -> {
                val tokens = AuthResponseParser.parse(body)
                if (tokens == null) {
                    showError("Login failed. Try again.")
                    return
                }
                auth.saveLogin(tokens)
                showLoggedIn()
            }
            401 -> showError(AuthResponseParser.parseErrorDetail(body) ?: "Invalid Google token")
            501 -> showError("Login isn't available right now.")
            429 -> showError("Too many tries. Wait a minute.")
            else -> showError("Login failed. Try again.")
        }
    }

    companion object {
        const val PLACEHOLDER_CLIENT_ID = "REPLACE_WITH_WEB_CLIENT_ID"
    }
}
