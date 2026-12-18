package app.vboard

import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Minimal OkHttp client for `POST {baseUrl}/v1/process` (multipart) and
 * `POST {baseUrl}/v1/agent` (JSON `{content, device_id}`, never `languages`).
 * Voice and agent calls carry the login Bearer token; callers refresh it.
 * Network only; parsing lives in [ProcessResponseParser]/[AgentResponseParser].
 * Call [cancel] to abort an in-flight request (IME view going away).
 */
class BackendClient(baseUrl: String, client: OkHttpClient? = null) {

    private val endpoint: String = baseUrl.trimEnd('/') + PATH
    private val agentEndpoint: String = baseUrl.trimEnd('/') + PATH_AGENT
    private val authEndpoint: String = baseUrl.trimEnd('/') + PATH_AUTH
    private val refreshEndpoint: String = baseUrl.trimEnd('/') + PATH_REFRESH
    private val logoutEndpoint: String = baseUrl.trimEnd('/') + PATH_LOGOUT
    private val meEndpoint: String = baseUrl.trimEnd('/') + PATH_ME
    private val consentEndpoint: String = baseUrl.trimEnd('/') + PATH_CONSENT
    private val deleteDataEndpoint: String = baseUrl.trimEnd('/') + PATH_DELETE_DATA
    private val http: OkHttpClient = client ?: OkHttpClient.Builder()
        .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .callTimeout(CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()
    private val agentHttp: OkHttpClient = client ?: OkHttpClient.Builder()
        .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .callTimeout(CALL_TIMEOUT_AGENT_MS, TimeUnit.MILLISECONDS)
        .build()

    @Volatile
    private var active: Call? = null

    data class Result(val httpCode: Int, val body: String)

    /** Blocking; call off the main thread. */
    @Throws(IOException::class)
    fun processAudio(
        wav: ByteArray,
        languages: String,
        contextText: String,
        deviceId: String,
        isPasswordField: Boolean = false,
        app: String? = null,
        bearer: String? = null,
    ): Result {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart(PART_AUDIO, AUDIO_FILE_NAME, wav.toRequestBody(AUDIO_MEDIA_TYPE))
            .addFormDataPart(PART_LANGUAGES, languages)
            .addFormDataPart(PART_DEVICE_ID, deviceId)
            .addFormDataPart(PART_IS_PASSWORD_FIELD, if (isPasswordField) "true" else "false")
            .apply {
                if (contextText.isNotEmpty()) addFormDataPart(PART_CONTEXT, contextText)
                if (!app.isNullOrBlank()) addFormDataPart(PART_APP, app)
            }
            .build()
        val request = Request.Builder().url(endpoint).post(form)
        if (bearer != null) request.header("Authorization", "Bearer $bearer")
        val call = http.newCall(request.build())
        // Long takes need processing time past the audio itself; a flat 20s
        // killed healthy 45s+ sends while the server kept working.
        call.timeout().timeout(callTimeoutMsForAudio(wav.size), TimeUnit.MILLISECONDS)
        active = call
        try {
            call.execute().use { response ->
                val body = try {
                    response.body?.string() ?: ""
                } catch (_: IOException) {
                    ""
                }
                return Result(response.code, body)
            }
        } finally {
            active = null
        }
    }

    fun cancel() {
        active?.cancel()
    }

    /** Blocking; call off the main thread. Sends `{content, device_id}` + Bearer. */
    @Throws(IOException::class)
    fun agent(content: String, deviceId: String, bearer: String? = null): Result {
        val payload = JSONObject().put("content", content).put("device_id", deviceId).toString()
        val request = Request.Builder().url(agentEndpoint).post(payload.toRequestBody(JSON_MEDIA_TYPE))
        if (bearer != null) request.header("Authorization", "Bearer $bearer")
        val call = agentHttp.newCall(request.build())
        active = call
        try {
            call.execute().use { response ->
                val body = try {
                    response.body?.string() ?: ""
                } catch (_: IOException) {
                    ""
                }
                return Result(response.code, body)
            }
        } finally {
            active = null
        }
    }

    /** Blocking; call off the main thread. Sends `{training_consent: bool}` + Bearer. */
    @Throws(IOException::class)
    fun patchConsent(bearer: String, trainingConsent: Boolean): Result {
        val payload = JSONObject().put("training_consent", trainingConsent).toString()
        val call = agentHttp.newCall(
            Request.Builder().url(consentEndpoint)
                .header("Authorization", "Bearer $bearer")
                .patch(payload.toRequestBody(JSON_MEDIA_TYPE)).build(),
        )
        active = call
        try {
            call.execute().use { response ->
                val body = try {
                    response.body?.string() ?: ""
                } catch (_: IOException) {
                    ""
                }
                return Result(response.code, body)
            }
        } finally {
            active = null
        }
    }

    /** Blocking; call off the main thread. DELETE saved voice data + Bearer. */
    @Throws(IOException::class)
    fun deleteMyData(bearer: String): Result {
        val call = agentHttp.newCall(
            Request.Builder().url(deleteDataEndpoint)
                .header("Authorization", "Bearer $bearer")
                .delete().build(),
        )
        active = call
        try {
            call.execute().use { response ->
                val body = try {
                    response.body?.string() ?: ""
                } catch (_: IOException) {
                    ""
                }
                return Result(response.code, body)
            }
        } finally {
            active = null
        }
    }

    /** Blocking; call off the main thread. Sends `{refresh_token, device_id}`, never a Bearer. */
    @Throws(IOException::class)
    fun refresh(refreshToken: String, deviceId: String): Result {
        val payload = JSONObject()
            .put("refresh_token", refreshToken)
            .put("device_id", deviceId)
            .toString()
        val call = agentHttp.newCall(
            Request.Builder().url(refreshEndpoint).post(payload.toRequestBody(JSON_MEDIA_TYPE)).build(),
        )
        active = call
        try {
            call.execute().use { response ->
                val body = try {
                    response.body?.string() ?: ""
                } catch (_: IOException) {
                    ""
                }
                return Result(response.code, body)
            }
        } finally {
            active = null
        }
    }

    /** Blocking; call off the main thread. GET with Bearer. */
    @Throws(IOException::class)
    fun me(bearer: String): Result {
        val call = http.newCall(
            Request.Builder().url(meEndpoint)
                .header("Authorization", "Bearer $bearer")
                .get().build(),
        )
        active = call
        try {
            call.execute().use { response ->
                val body = try {
                    response.body?.string() ?: ""
                } catch (_: IOException) {
                    ""
                }
                return Result(response.code, body)
            }
        } finally {
            active = null
        }
    }

    /** Blocking; call off the main thread. Best effort; callers clear local state regardless. */
    @Throws(IOException::class)
    fun logout(bearer: String, deviceId: String): Result {
        val payload = JSONObject().put("device_id", deviceId).toString()
        val call = agentHttp.newCall(
            Request.Builder().url(logoutEndpoint)
                .header("Authorization", "Bearer $bearer")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE)).build(),
        )
        active = call
        try {
            call.execute().use { response ->
                val body = try {
                    response.body?.string() ?: ""
                } catch (_: IOException) {
                    ""
                }
                return Result(response.code, body)
            }
        } finally {
            active = null
        }
    }

    /** Blocking; call off the main thread. Sends `{id_token, device_id, app_version}`, never a Bearer. */
    @Throws(IOException::class)
    fun googleLogin(idToken: String, deviceId: String, appVersion: String): Result {
        val payload = JSONObject()
            .put("id_token", idToken)
            .put("device_id", deviceId)
            .put("app_version", appVersion)
            .toString()
        val call = agentHttp.newCall(
            Request.Builder().url(authEndpoint).post(payload.toRequestBody(JSON_MEDIA_TYPE)).build(),
        )
        active = call
        try {
            call.execute().use { response ->
                val body = try {
                    response.body?.string() ?: ""
                } catch (_: IOException) {
                    ""
                }
                return Result(response.code, body)
            }
        } finally {
            active = null
        }
    }

    companion object {
        const val PATH = "/v1/process"
        const val PATH_AGENT = "/v1/agent"
        const val PATH_AUTH = "/v1/auth/google"
        const val PATH_REFRESH = "/v1/auth/refresh"
        const val PATH_LOGOUT = "/v1/auth/logout"
        const val PATH_ME = "/v1/me"
        const val PATH_CONSENT = "/v1/me/consent"
        const val PATH_DELETE_DATA = "/v1/me/data"
        const val CONNECT_TIMEOUT_MS = 5_000L
        const val CALL_TIMEOUT_MS = 20_000L
        const val CALL_TIMEOUT_AGENT_MS = 25_000L

        /**
         * Per-call timeout for one WAV take: audio duration (16 kHz mono
         * 16-bit = 32 bytes/ms past the 44-byte header) plus a 60s
         * processing margin, floored at [CALL_TIMEOUT_MS], capped at 240s.
         */
        fun callTimeoutMsForAudio(wavBytes: Int): Long {
            val audioMs = (wavBytes - 44).coerceAtLeast(0) / 32L
            return (audioMs + 60_000L).coerceIn(CALL_TIMEOUT_MS, 240_000L)
        }
        const val PART_AUDIO = "audio"
        const val PART_LANGUAGES = "languages"
        const val PART_CONTEXT = "context_text"
        const val PART_DEVICE_ID = "device_id"
        const val PART_IS_PASSWORD_FIELD = "is_password_field"
        const val PART_APP = "app"
        const val AUDIO_FILE_NAME = "recording.wav"
        private val AUDIO_MEDIA_TYPE = "audio/x-wav".toMediaType()
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
