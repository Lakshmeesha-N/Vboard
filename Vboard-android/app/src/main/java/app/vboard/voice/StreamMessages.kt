package app.vboard.voice

import app.vboard.ActionModel
import org.json.JSONObject

/**
 * Exact WS /v1/stream frames.
 *
 * Copied from the frozen backend `Vboard_backend/app/api/v1/stream.py`
 * (`stream_endpoint`): the phone sends one `start` dict, then raw PCM binary
 * frames, then an `end` dict; the server replies `partial` (display only),
 * `final`, or `error` + close (4400/4408/4429/4502).
 *
 * Pure Kotlin + org.json, JVM-tested. Never logs content; callers log
 * counts/codes only.
 */
object StreamMessages {

    // --- phone -> server ---------------------------------------------------

    /**
     * `{"type":"start","device_id":..,"box_text":..,"languages":..,"app":..}`.
     * Blank `languages`/`app` become JSON null, which the backend reads as
     * None (same as absent). `device_id`/`languages` mirror POST /v1/process.
     */
    fun buildStart(
        deviceId: String,
        languages: String?,
        boxText: String,
        app: String?,
        isPasswordField: Boolean = false,
    ): String {
        val root = JSONObject()
        root.put("type", "start")
        root.put("device_id", deviceId)
        root.put("box_text", boxText)
        root.put("is_password_field", isPasswordField)
        if (languages.isNullOrBlank()) root.put("languages", JSONObject.NULL)
        else root.put("languages", languages)
        if (app.isNullOrBlank()) root.put("app", JSONObject.NULL)
        else root.put("app", app)
        return root.toString()
    }

    /** `{"type":"end"}`. Unknown text frames are ignored server-side. */
    fun buildEnd(): String = JSONObject().put("type", "end").toString()

    // --- server -> phone ---------------------------------------------------

    sealed interface ServerMessage {
        /** Display-only interim text. Never applied as an action. */
        data class Partial(val text: String) : ServerMessage
        data class Final(
            val transcript: String,
            val action: ActionModel?,
            val usedFallback: Boolean,
            val note: String?,
            val cut: Boolean,
        ) : ServerMessage
        data class Error(val code: Int, val detail: String) : ServerMessage
        /** Malformed JSON or unknown `type`: ignore, never fail the stream. */
        data object Ignored : ServerMessage
    }

    fun parseServer(text: String): ServerMessage {
        val root = try {
            JSONObject(text)
        } catch (_: Exception) {
            return ServerMessage.Ignored
        }
        return when (root.optString("type", "")) {
            "partial" -> ServerMessage.Partial(root.optString("text", ""))
            "final" -> ServerMessage.Final(
                transcript = root.optString("transcript", ""),
                action = root.optJSONObject("action")?.let(::parseAction),
                usedFallback = root.optBoolean("used_fallback", false),
                note = root.optString("note", "").ifEmpty { null },
                cut = root.optBoolean("cut", false),
            )
            "error" -> ServerMessage.Error(
                code = root.optInt("code", 4400),
                detail = root.optString("detail", ""),
            )
            else -> ServerMessage.Ignored
        }
    }

    /**
     * Action shape identical to POST /v1/process (`ActionModel`): unknown
     * kinds or missing `text` degrade to null (change nothing), same rule as
     * `ProcessResponseParser`.
     */
    private fun parseAction(obj: JSONObject): ActionModel? {
        val kind = obj.optString("action", "")
        if (kind != "insert" && kind != "replace" && kind != "rewrite") return null
        val text = obj.optString("text", null as String?) ?: return null
        return ActionModel(
            action = kind,
            text = text,
            find = obj.optString("find", null as String?),
            which = obj.optString("which", null as String?),
        )
    }

    // --- URL ---------------------------------------------------------------

    /**
     * `http://host:8000` -> `ws://host:8000/v1/stream`, `https://..` ->
     * `wss://../v1/stream`. Null when not http(s).
     */
    fun toWebSocketUrl(httpUrl: String): String? {
        val trimmed = httpUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        val ws = when {
            trimmed.startsWith("http://", ignoreCase = true) ->
                "ws://" + trimmed.substring("http://".length)
            trimmed.startsWith("https://", ignoreCase = true) ->
                "wss://" + trimmed.substring("https://".length)
            else -> return null
        }
        return "$ws/v1/stream"
    }
}
