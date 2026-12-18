package app.vboard.voice

import android.os.SystemClock
import app.vboard.Recorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One-utterance WS streaming session: live PCM in, final action out.
 *
 * Owned by KeyboardService for the duration of one recording. `start()` at
 * record start connects and sends `start`; [offerPcm] forwards each ~100 ms
 * mic slice — slices captured before the socket opens are queued (up to ~2 s)
 * and flushed in order on open, so the first syllable is never clipped; a
 * silence slice is injected when the mic stalls so the server never sees a
 * gap. [finish] at ✓ sends `end` and waits for `final`.
 *
 * Any terminal failure — error frame, close without final, transport
 * failure, or timeout — fires [Events.onStreamFallback] exactly once with a
 * code-only reason; the caller then retries once via POST /v1/process.
 * `partial` frames are counted and dropped, never applied. Counts and codes
 * only; no content is logged.
 */
class VoiceStreamRunner(
    private val scope: CoroutineScope,
    private val events: Events,
) {

    interface Events {
        fun onStreamFinal(final: StreamMessages.ServerMessage.Final)
        fun onStreamFallback(reason: String)
    }

    private var client: StreamClient? = null

    /** Slices captured before the socket opened; flushed FIFO on open. */
    private val preOpen = ConcurrentLinkedQueue<ByteArray>()
    private var pacer: Job? = null
    private var guard: Job? = null

    @Volatile
    private var opened = false

    @Volatile
    private var lastSendMs = 0L
    private var sentChunks = 0
    private var partials = 0
    private val resolved = AtomicBoolean(false)

    /**
     * Connects and sends `start`. False when the URL is unusable — the
     * caller records without streaming and POSTs at ✓.
     */
    fun start(baseUrl: String, startJson: String, bearer: String? = null): Boolean {
        val stream = StreamClient(baseUrl, object : StreamClient.Listener {
            override fun onOpen() {
                opened = true
                lastSendMs = SystemClock.elapsedRealtime()
                // Flush pre-open slices in order before live ones continue.
                val open = client
                if (open != null) {
                    while (true) {
                        if (!opened || resolved.get()) break
                        val pending = preOpen.poll() ?: break
                        try {
                            if (open.sendAudio(pending)) {
                                sentChunks++
                                lastSendMs = SystemClock.elapsedRealtime()
                            }
                        } catch (_: Exception) {
                            break
                        }
                    }
                }
                armPacer()
            }

            override fun onPartial() {
                partials++
            }

            override fun onFinal(final: StreamMessages.ServerMessage.Final) {
                resolve { events.onStreamFinal(final) }
            }

            override fun onFailed(code: Int?, detail: String?) {
                resolve { events.onStreamFallback("ws_" + (code?.toString() ?: "transport")) }
            }
        })
        client = stream
        if (!stream.connect(startJson, bearer)) {
            client = null
            return false
        }
        guard = scope.launch {
            delay(OVERALL_TIMEOUT_MS)
            resolve { events.onStreamFallback("ws_overall_timeout") }
        }
        return true
    }

    /**
     * Forwards one mic slice. Queued while the socket is still opening
     * (capped, oldest dropped); dropped once resolved. Thread-safe.
     */
    fun offerPcm(chunk: ByteArray) {
        val stream = client ?: return
        if (resolved.get()) return
        if (!opened) {
            if (preOpen.size >= PREOPEN_MAX_CHUNKS) preOpen.poll()
            preOpen.offer(chunk)
            return
        }
        try {
            if (stream.sendAudio(chunk)) {
                sentChunks++
                lastSendMs = SystemClock.elapsedRealtime()
            }
        } catch (_: Exception) {
            // A send failure surfaces via onFailed; never throw on mic thread.
        }
    }

    /**
     * Sends `end` at ✓. True when the stream owns the outcome (the result
     * arrives via [Events]); false when the socket never opened — the caller
     * must POST instead. Never throws.
     */
    fun finish(): Boolean {
        val stream = client ?: return false
        if (!opened || resolved.get()) {
            cleanup()
            return false
        }
        pacer?.cancel()
        pacer = null
        val sent = try {
            stream.sendEnd()
        } catch (_: Exception) {
            false
        }
        guard?.cancel()
        guard = scope.launch {
            delay(FINAL_TIMEOUT_MS)
            resolve { events.onStreamFallback("ws_final_timeout") }
        }
        if (!sent) {
            // End never left: resolve the fallback now, but return true so
            // the caller does not also POST (single retry only).
            resolve { events.onStreamFallback("ws_end_send_failed") }
        }
        return true
    }

    /** User abort or view teardown. Fires no events; never throws. */
    fun cancel() {
        resolved.set(true)
        cleanup()
    }

    /** Numbers only, for the service log. */
    fun stats(): String = "sentChunks=" + sentChunks + " partials=" + partials

    private fun armPacer() {
        pacer?.cancel()
        pacer = scope.launch {
            while (!resolved.get()) {
                delay(PACER_INTERVAL_MS)
                val stream = client ?: break
                if (!opened || resolved.get()) break
                if (SystemClock.elapsedRealtime() - lastSendMs >= PACER_GAP_MS) {
                    try {
                        if (stream.sendAudio(SILENCE)) {
                            sentChunks++
                            lastSendMs = SystemClock.elapsedRealtime()
                        }
                    } catch (_: Exception) {
                        // Surfaced via onFailed; keep pacing until resolved.
                    }
                }
            }
        }
    }

    private fun resolve(block: () -> Unit) {
        if (!resolved.compareAndSet(false, true)) return
        cleanup()
        scope.launch {
            try {
                block()
            } catch (_: Exception) {
                // Event delivery must never crash the service scope.
            }
        }
    }

    private fun cleanup() {
        pacer?.cancel()
        pacer = null
        guard?.cancel()
        guard = null
        preOpen.clear()
        try {
            client?.close()
        } catch (_: Exception) {
            // Teardown must never throw.
        }
        client = null
    }

    companion object {
        /** Silence padding slice: 100 ms of zero PCM, same size as a mic chunk. */
        private val SILENCE = ByteArray(Recorder.CHUNK_BYTES)

        /** Pre-open queue cap: ~2 s of audio so the first syllable survives dial-up. */
        private const val PREOPEN_MAX_CHUNKS = 20

        /**
         * Whole-utterance guard from `start`: recorder cap plus the final
         * wait, so long takes are never cut mid-speech. Tied to
         * [Recorder]-side [app.vboard.WavBuilder.MAX_DURATION_MS].
         */
        private const val OVERALL_TIMEOUT_MS = 240_000L // 180s cap + 60s final wait

        /** Wait for `final` after `end` before falling back to POST. */
        private const val FINAL_TIMEOUT_MS = 60_000L

        private const val PACER_INTERVAL_MS = 100L

        /** Inject silence when the mic produced nothing for this long. */
        private const val PACER_GAP_MS = 200L
    }
}
