package app.vboard.voice

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thin WebSocket wrapper for WS /v1/stream.
 *
 * Server frames are parsed with [StreamMessages]; `partial` is reported for
 * counting only (never applied), `final` and `error`+close resolve the
 * utterance exactly once. Transport failures resolve as failure so the
 * caller can retry once via POST /v1/process. No audio, transcripts, or box
 * text is ever logged.
 *
 * Owns a dedicated OkHttp client with **no callTimeout**: OkHttp's
 * callTimeout spans the whole socket lifetime, so reusing BackendClient's
 * 20 s client would kill a 30 s utterance mid-stream.
 */
class StreamClient(
    httpBaseUrl: String,
    private val listener: Listener,
    client: OkHttpClient? = null,
) {

    interface Listener {
        fun onOpen()
        /** A `partial` arrived. Display-only; the caller counts and drops it. */
        fun onPartial()
        fun onFinal(final: StreamMessages.ServerMessage.Final)
        /** Error frame, close without final, or transport failure. Once only. */
        fun onFailed(code: Int?, detail: String?)
    }

    private val url = StreamMessages.toWebSocketUrl(httpBaseUrl)
    private val http: OkHttpClient = client ?: sharedClient()
    private val done = AtomicBoolean(false)

    @Volatile
    private var socket: WebSocket? = null

    @Volatile
    private var errorCode: Int? = null

    @Volatile
    private var errorDetail: String? = null

    /** Opens the socket and sends `start` on open. False when the URL is unusable. */
    fun connect(startJson: String, bearer: String? = null): Boolean {
        val target = url ?: return false
        val request = Request.Builder().url(target).apply {
            if (bearer != null) header("Authorization", "Bearer $bearer")
        }.build()
        socket = http.newWebSocket(request, socketListener(startJson))
        return true
    }

    /** Sends one ~100 ms PCM slice. Thread-safe; false when not connected. */
    fun sendAudio(pcm: ByteArray): Boolean {
        val ws = socket ?: return false
        return try {
            ws.send(pcm.toByteString())
        } catch (_: Exception) {
            false
        }
    }

    /** Sends `{"type":"end"}`. Thread-safe; false when not connected. */
    fun sendEnd(): Boolean {
        val ws = socket ?: return false
        return try {
            ws.send(StreamMessages.buildEnd())
        } catch (_: Exception) {
            false
        }
    }

    fun close() {
        try {
            socket?.close(NORMAL_CLOSE, null)
        } catch (_: Exception) {
            // Teardown must never throw.
        }
    }

    fun cancel() {
        try {
            socket?.cancel()
        } catch (_: Exception) {
            // Teardown must never throw.
        }
    }

    private fun socketListener(startJson: String) = object : WebSocketListener() {
        override fun onOpen(ws: WebSocket, response: Response) {
            if (!ws.send(startJson)) {
                fail(null, "start_send_failed")
            } else {
                listener.onOpen()
            }
        }

        override fun onMessage(ws: WebSocket, text: String) {
            when (val msg = StreamMessages.parseServer(text)) {
                is StreamMessages.ServerMessage.Partial -> listener.onPartial()
                is StreamMessages.ServerMessage.Final -> {
                    if (done.compareAndSet(false, true)) listener.onFinal(msg)
                }
                is StreamMessages.ServerMessage.Error -> {
                    errorCode = msg.code
                    errorDetail = msg.detail
                    fail(msg.code, msg.detail)
                }
                StreamMessages.ServerMessage.Ignored -> Unit
            }
        }

        override fun onClosing(ws: WebSocket, code: Int, reason: String) {
            ws.close(NORMAL_CLOSE, null)
        }

        override fun onClosed(ws: WebSocket, code: Int, reason: String) {
            if (done.compareAndSet(false, true)) {
                listener.onFailed(errorCode, errorDetail ?: "closed")
            }
        }

        override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
            fail(null, t.javaClass.simpleName)
        }
    }

    private fun fail(code: Int?, detail: String) {
        if (done.compareAndSet(false, true)) listener.onFailed(code, detail)
    }

    companion object {
        private const val NORMAL_CLOSE = 1000

        @Volatile
        private var shared: OkHttpClient? = null

        /**
         * One process-wide client for streams: separate from BackendClient,
         * no callTimeout (a 20 s call timeout would close a 30 s utterance),
         * pings to detect dead peers for the fallback.
         */
        private fun sharedClient(): OkHttpClient {
            return shared ?: synchronized(this) {
                shared ?: OkHttpClient.Builder()
                    .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                    .readTimeout(0L, TimeUnit.MILLISECONDS)
                    .writeTimeout(WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                    .pingInterval(PING_INTERVAL_MS, TimeUnit.MILLISECONDS)
                    .build()
                    .also { shared = it }
            }
        }

        private const val CONNECT_TIMEOUT_MS = 5_000L
        private const val WRITE_TIMEOUT_MS = 5_000L
        private const val PING_INTERVAL_MS = 25_000L
    }
}
