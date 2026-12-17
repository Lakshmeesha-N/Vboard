package app.vboard

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import app.vboard.settings.MainActivity
import app.vboard.settings.SettingsStore
import app.vboard.settings.AuthStore
import app.vboard.settings.HomeCacheStore
import app.vboard.settings.HomeData
import app.vboard.settings.TokenProvider
import app.vboard.suggest.SuggestionController
import app.vboard.voice.StreamMessages
import app.vboard.voice.VoiceStreamRunner
import java.util.Arrays
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class KeyboardService : InputMethodService(), KeyboardView.Listener, TopBarView.Listener, MinimizeModeView.Listener {

    private var keyboardView: KeyboardView? = null
    private var editor: TextBoxEditor? = null
    private var imeOptions: Int = EditorInfo.IME_NULL
    private var recorder: Recorder? = null
    private var recording = false
        set(value) {
            field = value
            updateScreenAwake()
        }

    /** Minimize mode: keys and top bar hide, only the pill shows and is touchable. */
    private var minimized = false

    /** Pill direction; persisted, restored with the mode and position. */
    private var smallOrientation = MinimizePolicy.Orientation.VERTICAL

    /** Take confirmed with ✓, held in RAM until the send finishes. Zeroed after. */
    private var pendingWav: ByteArray? = null

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var settings: SettingsStore? = null
    private var authStore: AuthStore? = null
    private var tokenProvider: TokenProvider? = null
    private var backend: BackendClient? = null
    private var lastBackendUrl: String? = null
    private var sendJob: Job? = null

    /** WS stream for the current utterance; null when streaming is off/unavailable. */
    private var streamRunner: VoiceStreamRunner? = null

    /** Full box text at ✓, kept for the POST fallback when the stream fails. */
    private var pendingContextText = ""

    /** True while a /v1/process round-trip is in flight; a second ✓ is ignored. */
    private var sending = false
        set(value) {
            field = value
            updateScreenAwake()
        }

    /**
     * Single funnel for the keep-screen-on flag: the IME window (full keys
     * and the small-mode pill live in it) stays awake exactly while a take
     * is recording or its result is sending. Every state change flows
     * through the two setters above, so no end path can miss it; hiding or
     * destroying the window releases the flag on top of that. No WakeLock,
     * no permission: View.keepScreenOn is the official mechanism and IME
     * windows are regular windows to the window manager.
     */
    private fun updateScreenAwake() {
        keyboardView?.keepScreenOn = ScreenAwake.shouldStayAwake(recording, sending)
    }

    /** One-level Undo: full box text saved before an AI insert/rewrite. */
    private var undoText: String? = null

    /** Strip status state: one message at a time, auto-expires, never blocks typing. */
    private var stripStatusActive = false
    private var stripIsOffline = false
    /** Tap action for a later send failure; null means tap only dismisses. */
    private var stripRetry: (() -> Unit)? = null
    /** Failed voice send retained in RAM for the one strip Retry tap. */
    private var retryWav: ByteArray? = null
    private var retryContextText = ""
    /** Failed agent content retained for the one strip Retry tap. */
    private var retryAgentContent: String? = null
    private val stripHandler = Handler(Looper.getMainLooper())
    private val stripExpiry = Runnable { clearStripStatus() }
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var usageCache: HomeCacheStore? = null

    /** Clipboard history: memory only, survives view recreates, cleared on destroy. */
    private var clipboardStore = ClipboardStore()
    private var clipboardManager: ClipboardManager? = null
    private var clipListener: ClipboardManager.OnPrimaryClipChangedListener? = null
    private var clipChipShown = false
    /** One-shot chip state; service-owned so it survives hide/show + rotation. */
    private val chipTracker = ClipTracker()
    /** Clipboard text seen at the last hide; the open read compares against it. */
    private var clipTextAtHide: String? = null

    /** Recent emoji (persisted); service-owned so they survive view recreates. */
    private var emojiRecents = EmojiRecents()

    /** Selected emoji tab; 0 is always Recent. */
    private var emojiTab = 0

    /** English word suggestions; loads words_en.txt lazily, survives view recreates. */
    private var suggestController: SuggestionController? = null

    /** Full box text snapshotted at ✓; rewrite applies only if it still matches. */
    private var snapshotFull = ""

    override fun onCreate() {
        super.onCreate()
        window?.window?.let { WindowCompat.setDecorFitsSystemWindows(it, false) }
        registerNetworkCallback()
    }

    /** Internet return dismisses an offline strip message (no retry loops). */
    private fun registerNetworkCallback() {
        try {
            val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    stripHandler.post {
                        if (stripIsOffline) clearStripStatus()
                    }
                }
            }
            networkCallback = callback
            manager.registerDefaultNetworkCallback(callback)
        } catch (_: Exception) {
            // Teardown must never crash the IME; expiry still dismisses.
            networkCallback = null
        }
    }

    private fun unregisterNetworkCallback() {
        val callback = networkCallback ?: return
        networkCallback = null
        try {
            (getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)
                ?.unregisterNetworkCallback(callback)
        } catch (_: Exception) {
            // Teardown must never crash the IME.
        }
    }

    /** True when a validated internet-capable network is up. Never throws. */
    private fun isOnline(): Boolean {
        return try {
            val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val network = manager.activeNetwork ?: return false
            val caps = manager.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Exception) {
            true
        }
    }

    override fun onCreateInputView(): View {
        editor = TextBoxEditor { currentInputConnection }
        return KeyboardView(this).also {
            it.listener = this
            it.topBarListener = this
            it.minimizeListener = this
            it.onClipboardPick = { text -> onClipboardPick(text) }
            it.onClipboardDelete = { index -> onClipboardDelete(index) }
            it.onClipboardClear = { onClipboardClear() }
            it.onClipboardBack = { onClipboardBack() }
            it.onEmojiPick = { emoji -> onEmojiPick(emoji) }
            it.onEmojiTab = { index -> onEmojiTab(index) }
            it.onEmojiBack = { onEmojiBack() }
            it.onEmojiBackspace = { onEmojiBackspace() }
            it.onEmojiSectionVisible = { index -> onEmojiSectionVisible(index) }
            emojiRecents.setAll(EmojiRecents.parse(store().getEmojiRecent()))
            val controller = suggestController ?: SuggestionController(
                scope = serviceScope,
                openWordList = {
                    try {
                        assets.open("words_en.txt")
                    } catch (_: Exception) {
                        null
                    }
                },
                onSuggestions = { words ->
                    if (!stripStatusActive) {
                        if (words.isEmpty()) keyboardView?.clearSuggestions()
                        else keyboardView?.showSuggestions(words)
                    }
                },
            ).also { created -> suggestController = created }
            it.setOnSuggestionPick { word -> pickSuggestion(word) }
            controller.start()
            keyboardView = it
            // A recreated window loses the view flag; re-apply the live state.
            updateScreenAwake()
            // A fresh view always starts full; re-apply the persisted mode
            // (rotation / app switch recreates the window, not the store).
            syncMinimizedState()
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        imeOptions = info?.imeOptions ?: EditorInfo.IME_NULL
        // A live take must never follow the user into a credential field:
        // kill the mic, wipe RAM audio, leave the pill idle. Typing is
        // untouched; this only aborts an in-flight recording.
        if (recording && passwordBlocked()) {
            stopRecordingSilently()
            cancelStream()
            clearPendingWav()
            keyboardView?.showIdleBar()
        }
        clearUndo()
        keyboardView?.showLetters()
        keyboardView?.refreshInsets()
        if (!restarting) maybeAutoCapitalize()
        updateSuggestions()
        keyboardView?.hideEmojiPanel()
        clearStripStatus()
        clearRetryVoice()
        clearRetryAgent()
        startClipboardCapture()
        maybeShowClipChip()
        syncMinimizedState()
    }

    /**
     * Landscape must stay a half-screen IME; the default fullscreen extract
     * UI would take over the whole screen.
     */
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Rotation rebuilds window metrics while the view may survive: pull
        // the pill on-screen, re-measure the full-height layer, re-send
        // insets. When the keyboard is hidden the view is gone; the
        // onStartInputView restore covers the return.
        keyboardView?.refreshMinimizedLayout()
        keyboardView?.refreshRowHeights()
        keyboardView?.refreshInsets()
    }

    /**
     * Minimize mode: only the pill is touchable and the app keeps its full
     * height behind the keyboard, so it is not pushed up and stays usable.
     */
    override fun onComputeInsets(outInsets: InputMethodService.Insets) {
        super.onComputeInsets(outInsets)
        if (!minimized) return
        val fullHeight = resources.displayMetrics.heightPixels
        outInsets.contentTopInsets = fullHeight
        outInsets.visibleTopInsets = fullHeight
        outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.setEmpty()
        keyboardView?.minimizeTouchableRect()?.let { outInsets.touchableRegion.set(it) }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        keyboardView?.cancelKeyRepeats()
        // Lost-UP insurance: a gap gesture can strand a highlight.
        keyboardView?.clearKeyPresses()
        keyboardView?.resetShift()
        keyboardView?.showLetters()
        stopRecordingSilently()
        cancelSend()
        stopClipboardCapture()
        keyboardView?.hideClipboardPanel()
        keyboardView?.hideEmojiPanel()
        dismissClipChip()
        clearStripStatus()
        clearRetryVoice()
        clearRetryAgent()
        clearUndo()
        keyboardView?.showIdleBar()
    }

    override fun onDestroy() {
        stopRecordingSilently()
        cancelSend()
        stopClipboardCapture()
        clipboardStore.clear()
        clearPendingWav()
        clearRetryVoice()
        clearRetryAgent()
        stripHandler.removeCallbacks(stripExpiry)
        stripStatusActive = false
        stripIsOffline = false
        unregisterNetworkCallback()
        serviceScope.cancel()
        keyboardView?.listener = null
        keyboardView?.topBarListener = null
        keyboardView = null
        editor = null
        suggestController = null
        super.onDestroy()
    }

    /**
     * Cursor moves (tap-to-move) re-query the strip; a new selection hides
     * it via readWordBeforeCursor. Never changes text, so no loops.
     */
    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        updateSuggestions()
    }

    override fun onText(text: String) {
        clearUndo()
        dismissClipChip()
        // Any keypress dismisses a strip message (10s expiry is the fallback).
        clearStripStatus()
        clearRetryVoice()
        clearRetryAgent()
        editor?.commitText(text)
        // Gboard-like: typing space after ". " arms one-shot shift.
        if (text == " ") maybeAutoCapitalize()
        updateSuggestions()
    }

    override fun onBackspace() {
        keyboardView?.clearOneShotShift()
        clearStripStatus()
        deleteBackwards()
        updateSuggestions()
    }

    override fun onBackspaceRepeat(): Boolean {
        val ed = editor ?: return false
        val keepGoing = KeyLayouts.RepeatTiming.shouldContinue(ed.hasTextBeforeCursor())
        if (keepGoing) {
            deleteBackwards()
            updateSuggestions()
        }
        return keepGoing
    }

    override fun onEnter() {
        clearUndo()
        clearStripStatus()
        val inputType = currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL
        editor?.performEnter(inputType, imeOptions)
        // Fresh line after Enter reads as a sentence start.
        maybeAutoCapitalize()
        updateSuggestions()
    }

    override fun onShiftChanged(capsLock: Boolean) = Unit

    override fun onGlobe() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            switchToNextInputMethod(false)
        }
    }

    override fun onSymbolsToggle() {
        keyboardView?.toggleSymbols()
    }

    override fun onVoiceClick() {
        if (passwordBlocked()) return
        if (recording) return
        if (!isOnline()) {
            showStripError(MSG_NO_INTERNET, offline = true)
            return
        }
        if (!hasMicPermission()) {
            toast("Microphone needed for voice. Opening setup.")
            openSetup()
            return
        }
        if (!store().hasLanguages()) {
            toast("Pick your languages in the Vboard app")
            openSetup()
            return
        }
        if (!sessionAllowsNetwork()) {
            toast(MSG_SIGN_IN_REQUIRED)
            openSetup()
            return
        }
        val limitMsg = voiceLimitMessage()
        if (limitMsg != null) {
            showStripError(limitMsg)
            return
        }
        clearPendingWav()
        dismissClipChip()
        clearStripStatus()
        // Stream-first: connect now so mic slices flow live; when the socket
        // never opens the take still records and POSTs at ✓.
        val runner = prepareStream()
        val rec = Recorder(
            onAmplitude = { raw -> keyboardView?.post { keyboardView?.setRecordingAmplitude(raw) } },
            onAutoStop = { keyboardView?.post { finishRecording(auto = true) } },
            onChunk = { chunk -> runner?.offerPcm(chunk) },
        )
        when (rec.start()) {
            Recorder.StartResult.Started -> {
                recorder = rec
                recording = true
                streamRunner = runner
                keyboardView?.showRecordingBar()
            }
            Recorder.StartResult.Failed -> {
                runner?.cancel()
                Toast.makeText(this, "Microphone unavailable. Try again.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onAiClick() {
        if (passwordBlocked()) return
        if (sending || recording) return
        if (!isOnline()) {
            showStripError(MSG_NO_INTERNET, offline = true)
            return
        }
        val ed = editor ?: return
        val inputType = currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL
        if (!sessionAllowsNetwork()) {
            toast(MSG_SIGN_IN_REQUIRED)
            openSetup()
            return
        }
        val limitMsg = cleanupLimitMessage()
        if (limitMsg != null) {
            showStripError(limitMsg)
            return
        }
        val current = ed.readFullText(inputType, ContextPolicy.CONTEXT_MAX_CHARS)
        if (!current.reliable) {
            toast(MSG_SELECTION_UNSURE)
            return
        }
        val full = current.full
        if (full.isEmpty()) {
            toast(MSG_NOTHING_TO_CLEAN)
            return
        }
        if (ActionApplier.isTooLong(full)) {
            toast(MSG_TOO_LONG)
            return
        }
        snapshotFull = full
        dismissClipChip()
        clearStripStatus()
        retryAgentContent = full
        keyboardView?.showAgentWorkingBar()
        sendAgentToBackend(store(), full)
    }

    override fun onCancel() {
        if (!recording) return
        stopRecordingSilently()
        cancelStream()
        clearPendingWav()
        keyboardView?.showIdleBar()
    }

    override fun onConfirm() {
        if (!recording) return
        finishRecording(auto = false)
    }

    override fun onUndo() {
        val ed = editor ?: return
        val restore = undoText ?: return
        clearUndo()
        val inputType = currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL
        val current = ed.readFullText(inputType, ContextPolicy.CONTEXT_MAX_CHARS)
        if (!current.reliable) {
            toast(MSG_SELECTION_UNSURE)
            return
        }
        if (current.selected.isNotEmpty() && !ed.collapseSelectionTo(current.endCharIndex)) {
            toast(MSG_SELECTION_UNSURE)
            return
        }
        val beforeCp = ed.codePointCount(current.before + current.selected)
        val afterCp = ed.codePointCount(current.after)
        if (!ed.rewriteFull(beforeCp, afterCp, restore)) {
            toast(MSG_SELECTION_UNSURE)
            return
        }
        ed.moveCursorToEnd(restore.length)
    }

    override fun onClipboardClick() {
        if (recording || sending) return
        val inputType = currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL
        if (ContextPolicy.isPasswordInputType(inputType)) {
            toast(MSG_PASSWORD_DISABLED)
            return
        }
        keyboardView?.showClipboardPanel(clipboardStore.snapshot())
    }

    override fun onClipboardPick(text: String) {
        if (recording || sending) return
        val ed = editor ?: return
        val inputType = currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL
        if (ContextPolicy.isPasswordInputType(inputType)) {
            toast(MSG_PASSWORD_DISABLED)
            return
        }
        val current = ed.readFullText(inputType, ContextPolicy.CONTEXT_MAX_CHARS)
        if (!current.reliable) {
            toast(MSG_SELECTION_UNSURE)
            return
        }
        val prev = current.full
        clearUndo()
        ed.commitText(text)
        keyboardView?.hideClipboardPanel()
        dismissClipChip()
        showUndo(prev)
        updateSuggestions()
    }

    override fun onClipboardDelete(index: Int) {
        if (clipboardStore.removeAt(index)) {
            keyboardView?.updateClipboardPanel(clipboardStore.snapshot())
        }
    }

    override fun onClipboardClear() {
        clipboardStore.clear()
        keyboardView?.updateClipboardPanel(clipboardStore.snapshot())
    }

    override fun onClipboardBack() {
        keyboardView?.hideClipboardPanel()
    }

    override fun onEmojiClick() {
        if (recording || sending) return
        val sections = emojiSections()
        emojiTab = emojiTab.coerceIn(sections.indices)
        keyboardView?.showEmojiPanel(sections, emojiTab)
    }

    /**
     * Emoji tap: one grapheme committed at the cursor, panel stays open.
     * Same fire-and-forget shape as letter keys: no undo snapshot, no box
     * read, so password fields are safe and picked emoji are never logged.
     */
    private fun onEmojiPick(emoji: String) {
        if (recording || sending) return
        val ed = editor ?: return
        clearUndo()
        ed.commitText(emoji)
        if (emojiRecents.offer(emoji)) {
            store().setEmojiRecent(emojiRecents.serialize())
            if (emojiTab == 0) {
                keyboardView?.updateEmojiPanel(emojiSections(), 0)
            }
        }
        updateSuggestions()
    }

    private fun onEmojiTab(index: Int) {
        if (recording || sending) return
        val sections = emojiSections()
        if (index !in sections.indices) return
        emojiTab = index
        keyboardView?.updateEmojiPanel(sections, index)
    }

    /** Scroll-driven section change: tracks the tab, view already highlighted. */
    private fun onEmojiSectionVisible(index: Int) {
        if (index in emojiTabs().indices) emojiTab = index
    }

    private fun onEmojiBack() {
        keyboardView?.hideEmojiPanel()
    }

    /** Panel backspace: one code point back, panel stays open. */
    private fun onEmojiBackspace() {
        if (recording || sending) return
        keyboardView?.clearOneShotShift()
        deleteBackwards()
        updateSuggestions()
    }

    /** Index 0 is always Recent; the rest mirror EmojiData.categories. */
    private fun emojiTabs(): List<String> = listOf(EMOJI_TAB_RECENT) + EmojiData.categories

    private fun emojisForTab(index: Int): List<String> {
        if (index == 0) return emojiRecents.snapshot()
        return EmojiData.emojisFor(emojiTabs().getOrElse(index) { "" })
    }

    private fun emojiSections(): List<EmojiGridView.EmojiSection> =
        emojiTabs().mapIndexed { index, name -> EmojiGridView.EmojiSection(name, emojisForTab(index)) }

    /**
     * Clipboard capture runs only while the input view is alive. Password
     * fields are never read. The one-time read picks up copies made while
     * the keyboard was hidden; the listener then tracks new copies.
     * Captured text is never logged.
     */
    private fun startClipboardCapture() {
        val inputType = currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL
        if (ContextPolicy.isPasswordInputType(inputType)) {
            stopClipboardCapture()
            keyboardView?.hideClipboardPanel()
            return
        }
        try {
            val manager = clipboardManager
                ?: (getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
                    .also { clipboardManager = it }
            if (manager == null) return
            if (clipListener == null) {
                val created = ClipboardManager.OnPrimaryClipChangedListener {
                    readPrimaryClipOnce()
                }
                clipListener = created
                manager.addPrimaryClipChangedListener(created)
            }
        } catch (_: Exception) {
            // Clipboard must never crash the IME.
            return
        }
        peekPrimaryClipForChip()
    }

    /**
     * Strip chip for the newest copy; replaces suggestions until it is
     * tapped, typed over, or the field changes. Never in password fields,
     * small mode, or while the grid panel owns the UI.
     */
    private fun maybeShowClipChip() {
        if (recording || sending) return
        if (minimized) return
        if (stripStatusActive) return
        // One shot per copy: once shown-then-dismissed, only a different
        // copy event (tracked by ClipTracker) earns the chip again.
        if (chipTracker.isUsed) return
        val inputType = currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL
        if (ContextPolicy.isPasswordInputType(inputType)) return
        if (keyboardView?.isClipboardPanelOpen() == true) return
        val copiedAt = clipboardStore.newestCopyTimeMs() ?: return
        if (System.currentTimeMillis() - copiedAt >= CHIP_MAX_AGE_MS) return
        val newest = clipboardStore.snapshot().firstOrNull() ?: return
        keyboardView?.showClipChip(ClipboardPreview.chip(newest), newest)
        clipChipShown = true
    }

    private fun dismissClipChip() {
        if (!clipChipShown) return
        clipChipShown = false
        // Shown-then-dismissed: this copy never earns the chip again.
        chipTracker.markUsed()
        keyboardView?.clearClipChip()
    }

    private fun stopClipboardCapture() {
        if (!ContextPolicy.isPasswordInputType(
                currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL,
            )
        ) {
            clipTextAtHide = readPrimaryClipText()
        }
        val manager = clipboardManager
        val listener = clipListener
        clipListener = null
        if (manager == null || listener == null) return
        try {
            manager.removePrimaryClipChangedListener(listener)
        } catch (_: Exception) {
            // Teardown must never crash the IME.
        }
    }

    /** Current primary-clip text, or null when empty/unreadable. Never logged. */
    private fun readPrimaryClipText(): String? {
        return try {
            clipboardManager?.primaryClip
                ?.getItemAt(0)
                ?.coerceToText(this)
                ?.toString()
                ?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    /** Reads the current primary clip once; skips non-text, blank, and over-long. */
    private fun readPrimaryClipOnce() {
        val inputType = currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL
        if (ContextPolicy.isPasswordInputType(inputType)) return
        val text = readPrimaryClipText()
        if (text.isNullOrEmpty()) return
        if (clipboardStore.offer(text)) {
            keyboardView?.updateClipboardPanel(clipboardStore.snapshot())
        }
        // Re-arm only for a different stored copy; the same old clip can
        // never reset used-ness, no matter how often it is re-read.
        val newest = clipboardStore.snapshot().firstOrNull()
        val newestTime = clipboardStore.newestCopyTimeMs()
        if (newest != null && newestTime != null &&
            chipTracker.onCopyObserved(newest, newestTime)
        ) {
            maybeShowClipChip()
        }
    }

    /**
     * One-time look at keyboard open. Already-captured clip: chip only, never
     * re-stamped. Same clip as at hide: ignored entirely. Anything else was
     * copied while hidden: captured fresh into history with a chip.
     */
    private fun peekPrimaryClipForChip() {
        val inputType = currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL
        if (ContextPolicy.isPasswordInputType(inputType)) return
        val text = readPrimaryClipText()
        if (text.isNullOrEmpty()) return
        val newest = clipboardStore.snapshot().firstOrNull()
        val newestTime = clipboardStore.newestCopyTimeMs()
        if (text == newest && newestTime != null) {
            // Already captured earlier: chip only if fresh + unused. The
            // stored timestamp is never refreshed by re-reading.
            if (chipTracker.onCopyObserved(text, newestTime)) {
                maybeShowClipChip()
            }
            return
        }
        if (text == clipTextAtHide) {
            // Same clip as when the keyboard hid: nothing new was copied.
            // No history write, no chip, no timestamp refresh.
            return
        }
        // Copied while hidden (or first sight): capture now, fresh.
        if (clipboardStore.offer(text)) {
            keyboardView?.updateClipboardPanel(clipboardStore.snapshot())
        }
        val t = clipboardStore.newestCopyTimeMs() ?: return
        val n = clipboardStore.snapshot().firstOrNull() ?: return
        if (chipTracker.onCopyObserved(n, t)) {
            maybeShowClipChip()
        }
    }

    override fun onMinimizeClick() {
        enterMinimize()
    }

    /**
     * Pill mic lives only in the idle face: start recording and show the
     * recording face. Same guards, Recorder and stream-first path as voice.
     */
    override fun onMicClick() {
        if (passwordBlocked()) return
        if (recording) return
        onVoiceClick()
    }

    /** Pill check: stop, send through the unchanged voice path, stay small. */
    override fun onCheckClick() {
        if (!minimized || !recording) return
        finishRecording(auto = false)
    }

    /** Pill X: cancels the recording only; idle it is not shown. */
    override fun onCancelClick() = onCancel()

    /** Pill delete: selected text goes whole, otherwise one code point back. */
    override fun onDeleteClick() = deleteBackwards()

    /**
     * Backspace for the pill: holding repeats (the view re-fires), and an
     * active selection deletes whole via an empty commit. Password fields
     * delete blindly, exactly like the keyboard key — never read there.
     */
    private fun deleteBackwards() {
        val ed = editor ?: return
        val inputType = currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL
        clearUndo()
        if (!ContextPolicy.isPasswordInputType(inputType)) {
            val selected = try {
                currentInputConnection?.getSelectedText(0)?.toString()
            } catch (_: Exception) {
                null
            }
            if (!selected.isNullOrEmpty()) {
                ed.commitText("")
                return
            }
        }
        ed.deleteCodePointBefore()
    }

    /**
     * Keyboard button cycles: vertical idle flips to horizontal, horizontal
     * idle returns to the full keyboard. The flip key is gone on purpose.
     */
    override fun onKeyboardClick() {
        if (!minimized) return
        if (smallOrientation == MinimizePolicy.Orientation.VERTICAL) {
            smallOrientation = MinimizePolicy.flipped(smallOrientation)
            store().setMinimizeOrientation(smallOrientation)
            keyboardView?.setMinimizeOrientation(smallOrientation)
        } else {
            smallOrientation = MinimizePolicy.Orientation.VERTICAL
            store().setMinimizeOrientation(smallOrientation)
            exitMinimize()
        }
    }

    override fun onPillDragged(dxPx: Int, dyPx: Int) {
        if (!minimized) return
        keyboardView?.moveMinimizeBy(dxPx, dyPx)
    }

    override fun onPillDragEnd() {
        if (!minimized) return
        val pos = keyboardView?.minimizePosition() ?: return
        if (pos.first >= 0 && pos.second >= 0) store().setMinimizePosition(pos.first, pos.second)
    }

    /**
     * Minimize mode: keys and top bar hide, only the pill shows. Blocked
     * mid-flight; the pill owns no send state. Mode persists in SettingsStore.
     */
    private fun enterMinimize() {
        if (minimized || !MinimizePolicy.canEnter(recording, sending)) return
        minimized = true
        store().setMinimized(true)
        keyboardView?.showMinimized()
        smallOrientation = store().getMinimizeOrientation()
        keyboardView?.setMinimizeOrientation(smallOrientation)
        val pos = store().getMinimizePosition()
        if (pos != null) keyboardView?.setMinimizePosition(pos.first, pos.second)
        else keyboardView?.defaultMinimizePosition()
    }

    private fun exitMinimize() {
        if (!minimized) return
        minimized = false
        store().setMinimized(false)
        keyboardView?.showFullKeyboard()
    }

    /**
     * Forces the service flag and the current view to agree with the
     * persisted mode. A recreated window always starts full, so without
     * this the service reports minimized while the view shows full keys —
     * and onComputeInsets then blanks the touchable region. Skipped
     * mid-flight; the pill owns no send state.
     */
    private fun syncMinimizedState() {
        if (recording || sending) return
        val want = store().isMinimized()
        if (want == (keyboardView?.isMinimized() == true) && want == minimized) return
        minimized = want
        if (want) {
            keyboardView?.showMinimized()
            smallOrientation = store().getMinimizeOrientation()
            keyboardView?.setMinimizeOrientation(smallOrientation)
            val pos = store().getMinimizePosition()
            if (pos != null) keyboardView?.setMinimizePosition(pos.first, pos.second)
            else keyboardView?.defaultMinimizePosition()
        } else {
            keyboardView?.showFullKeyboard()
        }
    }

    private fun finishRecording(auto: Boolean) {
        if (!recording) return
        recording = false
        val rec = recorder
        recorder = null
        val wav = try {
            rec?.stop()
        } catch (_: Exception) {
            try {
                rec?.cancel()
            } catch (_: Exception) {
                // Teardown must never crash the IME.
            }
            null
        }
        // Re-check the CURRENT field: a take started elsewhere must never be
        // sent from a credential field. RAM audio is wiped, nothing is sent.
        if (passwordBlocked()) {
            cancelStream()
            if (wav != null) Arrays.fill(wav, 0)
            clearPendingWav()
            keyboardView?.showIdleBar()
            return
        }
        if (wav == null) {
            // Short take: nothing to stream or POST.
            cancelStream()
            keyboardView?.showIdleBar()
            if (!auto) Toast.makeText(this, "Too short. Hold the thought a beat longer.", Toast.LENGTH_SHORT).show()
            return
        }
        pendingWav = wav
        // Retained (zeroed on clear) only for the one strip Retry tap.
        clearRetryVoice()
        retryWav = wav.copyOf()
        val store = store()
        if (!store.hasLanguages()) {
            cancelStream()
            clearPendingWav()
            keyboardView?.showIdleBar()
            toast("Pick your languages in the Vboard app")
            openSetup()
            return
        }
        // Read the full textbox now, on the main thread, at the moment of ✓.
        val inputType = currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL
        val full = editor?.readFullText(inputType, ContextPolicy.CONTEXT_MAX_CHARS)
            ?: TextBoxEditor.FullText("", "", "", "", 0, false)
        if (!full.reliable) {
            cancelStream()
            clearPendingWav()
            keyboardView?.showIdleBar()
            toast(MSG_SELECTION_UNSURE)
            return
        }
        snapshotFull = full.full
        val contextText = capContextText(full)
        keyboardView?.showProcessingBar()
        pendingContextText = contextText
        retryContextText = contextText
        val runner = streamRunner
        streamRunner = null
        if (runner != null && runner.finish()) {
            // Stream path: the final/fallback arrives via the runner events.
            sending = true
        } else {
            // No live socket (never opened, or failed mid-record): the
            // single POST retry path doubles as the plain fallback.
            runner?.cancel()
            sendToBackend(store, contextText)
        }
    }

    /** Source app package for the backend `app` field; null below API 31. Never logged. */
    private fun currentAppName(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return try {
            currentInputEditorInfo?.packageName
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Connects the WS stream at record start so mic slices flow live. The
     * `start` frame mirrors POST /v1/process: same `device_id`, same
     * `languages` CSV, same capped box text (`box_text`), plus the source
     * app package (`app`). The socket handshake carries the login Bearer
     * token. Null when the URL is unusable or no usable memory token exists —
     * recording still proceeds and POSTs at ✓ (the POST path heals the
     * session or asks for sign-in). Never throws.
     */
    private fun prepareStream(): VoiceStreamRunner? {
        return try {
            val store = store()
            val baseUrl = store.getBackendUrl()
            if (StreamMessages.toWebSocketUrl(baseUrl) == null) return null
            val nowMs = System.currentTimeMillis()
            val bearer = auth().accessToken
                ?.takeIf { TokenProvider.isUsable(nowMs, auth().accessExpiresAtMs) }
                ?: return null
            val inputType = currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL
            val full = editor?.readFullText(inputType, ContextPolicy.CONTEXT_MAX_CHARS)
            val boxText = if (full != null && full.reliable) capContextText(full) else ""
            val appName = currentAppName()
            val startJson = StreamMessages.buildStart(
                deviceId = store.getDeviceId(),
                languages = store.getLanguagesCsv(),
                boxText = boxText,
                app = appName,
                isPasswordField = ContextPolicy.isPasswordInputType(inputType),
            )
            val runner = VoiceStreamRunner(
                serviceScope,
                object : VoiceStreamRunner.Events {
                    override fun onStreamFinal(final: StreamMessages.ServerMessage.Final) {
                        handleStreamFinal(final)
                    }

                    override fun onStreamFallback(reason: String) {
                        handleStreamFallback(reason)
                    }
                },
            )
            if (runner.start(baseUrl, startJson, bearer)) runner else null
        } catch (_: Exception) {
            null
        }
    }

    /** Tears down the WS stream without firing events. Callers own the UI. */
    private fun cancelStream() {
        val runner = streamRunner
        streamRunner = null
        try {
            runner?.cancel()
        } catch (_: Exception) {
            // Teardown must never crash the IME.
        }
    }

    /**
     * Stream `final`: identical handling to the POST path — the action is
     * applied, never the interim text. Numbers only in the log.
     */
    private fun handleStreamFinal(final: StreamMessages.ServerMessage.Final) {
        serviceScope.launch {
            sending = false
            sendJob = null
            Log.d(TAG, "stream final usedFallback=" + final.usedFallback + " cut=" + final.cut)
            applyVoiceResult(
                200,
                ProcessResponse(
                    transcript = final.transcript,
                    action = final.action,
                    usedFallback = final.usedFallback,
                    note = final.note,
                ),
            )
            clearPendingWav()
            // A newer recording owns the pill; don't clobber it.
            if (!recording) keyboardView?.showIdleBar()
        }
    }

    /**
     * Any stream failure: the single POST /v1/process retry with the
     * retained WAV. Reason is a code (never content). While still recording
     * the ✓-time `finish()` takes the POST path instead, so this is a no-op.
     */
    private fun handleStreamFallback(reason: String) {
        serviceScope.launch {
            if (recording) return@launch
            Log.d(TAG, "stream fallback reason=" + reason)
            sending = false
            sendJob = null
            if (pendingWav == null) {
                keyboardView?.showIdleBar()
                return@launch
            }
            sendToBackend(store(), pendingContextText)
        }
    }

    /** Wire-length box text, capped nearest-the-cursor-first. */
    private fun capContextText(full: TextBoxEditor.FullText): String {
        return if (full.full.length <= ContextPolicy.CONTEXT_MAX_CHARS) {
            full.full
        } else {
            ContextPolicy.capContext(full.before + full.selected, full.after, ContextPolicy.CONTEXT_MAX_CHARS)
        }
    }

    private fun stopRecordingSilently() {
        recording = false
        val rec = recorder
        recorder = null
        try {
            rec?.cancel()
        } catch (_: Exception) {
            // Teardown must never crash the IME.
        }
    }

    private fun clearPendingWav() {
        val wav = pendingWav
        pendingWav = null
        if (wav != null) Arrays.fill(wav, 0)
        pendingContextText = ""
    }

    private fun showUndo(previousFullText: String) {
        undoText = previousFullText
        keyboardView?.setUndoVisible(true)
    }

    private fun clearUndo() {
        undoText = null
        keyboardView?.setUndoVisible(false)
    }

    private fun usage(): HomeCacheStore =
        usageCache ?: HomeCacheStore(this).also { usageCache = it }

    /**
     * One strip message at a time, auto-expires in 10s (offline text also
     * clears as soon as internet returns). "No internet" is start-only;
     * later send failures show "Retry" and tap retries once. Typing is
     * never blocked. Never stacked, never a toast.
     */
    private fun showStripError(
        text: String,
        retry: (() -> Unit)? = null,
        offline: Boolean = false,
    ) {
        if (minimized) return
        stripStatusActive = true
        stripIsOffline = offline
        stripRetry = retry
        stripHandler.removeCallbacks(stripExpiry)
        stripHandler.postDelayed(stripExpiry, STRIP_STATUS_MS)
        keyboardView?.showStripStatus(text)
    }

    private fun clearStripStatus() {
        stripHandler.removeCallbacks(stripExpiry)
        stripStatusActive = false
        stripIsOffline = false
        stripRetry = null
        keyboardView?.clearStripStatus()
    }

    override fun onStripStatusTap() {
        val retry = stripRetry
        clearStripStatus()
        retry?.invoke()
    }

    private fun clearRetryVoice() {
        val wav = retryWav
        retryWav = null
        retryContextText = ""
        if (wav != null) Arrays.fill(wav, 0)
    }

    private fun clearRetryAgent() {
        retryAgentContent = null
    }

    /** One manual retry of the last voice send; failure shows "Retry" again. */
    private fun retryLastVoice() {
        if (recording || sending) return
        val wav = retryWav ?: return
        if (passwordBlocked()) return
        if (!sessionAllowsNetwork()) {
            toast(MSG_SIGN_IN_REQUIRED)
            openSetup()
            return
        }
        pendingWav = wav.copyOf()
        sendToBackend(store(), retryContextText)
    }

    /** One manual retry of the last cleanup send; failure shows "Retry" again. */
    private fun retryLastAgent() {
        if (recording || sending) return
        val content = retryAgentContent ?: return
        if (passwordBlocked()) return
        if (!sessionAllowsNetwork()) {
            toast(MSG_SIGN_IN_REQUIRED)
            openSetup()
            return
        }
        snapshotFull = content
        sendAgentToBackend(store(), content)
    }

    /**
     * Voice limit from the cached snapshot, or null while usable.
     * Unknown cache (never fetched) means usable — the server enforces.
     */
    private fun voiceLimitMessage(): String? {
        val snap = try {
            usage().load()
        } catch (_: Exception) {
            null
        } ?: return null
        return HomeData.voiceLimitMessage(snap.wordsUsed, snap.wordsLimit, snap.resetsAt)
    }

    /** Cleanup limit from the cached snapshot; separate from voice, never mixed. */
    private fun cleanupLimitMessage(): String? {
        val snap = try {
            usage().load()
        } catch (_: Exception) {
            null
        } ?: return null
        return HomeData.cleanupLimitMessage(
            snap.cleanupUsed,
            snap.cleanupLimit,
            snap.cleanupResetsAt,
        )
    }

    private fun sendToBackend(store: SettingsStore, contextText: String) {
        // Take ownership: null the slot now so the buffer we zero in
        // `finally` is always the one we sent, never a newer take.
        val wav = pendingWav
        pendingWav = null
        if (wav == null || sending) {
            if (wav == null) keyboardView?.showIdleBar()
            return
        }
        sending = true
        val url = store.getBackendUrl()
        if (backend == null || lastBackendUrl != url) {
            backend = BackendClient(url)
            lastBackendUrl = url
        }
        val client = backend
        if (client == null) {
            sending = false
            Arrays.fill(wav, 0)
            keyboardView?.showIdleBar()
            return
        }
        val languages = store.getLanguagesCsv().orEmpty()
        val deviceId = store.getDeviceId()
        val inputType = currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL
        val isPasswordField = ContextPolicy.isPasswordInputType(inputType)
        val appName = currentAppName()
        // TEMPORARY debug: numbers and class names only, never user text.
        val uri = Uri.parse(url)
        Log.d(TAG, "send wavBytes=" + wav.size + " host=" + uri.host + " port=" + uri.port)
        toast("sending")
        sendJob?.cancel()
        sendJob = serviceScope.launch {
            val started = SystemClock.elapsedRealtime()
            val outcome: SendOutcome = try {
                val res = withContext(Dispatchers.IO) {
                    sendProcessWithAuth(client, wav, languages, contextText, deviceId, isPasswordField, appName)
                }
                if (res == null) {
                    SendOutcome.SignInRequired
                } else {
                    Log.d(TAG, "got status=" + res.httpCode + " elapsedMs=" + (SystemClock.elapsedRealtime() - started))
                    SendOutcome.Done(res.httpCode, ProcessResponseParser.parse(res.body))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "fail " + e.javaClass.simpleName + " elapsedMs=" + (SystemClock.elapsedRealtime() - started))
                SendOutcome.Failed
            } finally {
                Arrays.fill(wav, 0)
            }
            sending = false
            sendJob = null
            when (outcome) {
                is SendOutcome.Done -> applyVoiceResult(outcome.code, outcome.response)
                // Later failure: never "No internet" (start-only); Retry instead.
                SendOutcome.Failed -> showStripError(MSG_RETRY, ::retryLastVoice)
                SendOutcome.SignInRequired -> {
                    clearRetryVoice()
                    toast(MSG_SIGN_IN_REQUIRED)
                }
            }
            // A newer recording owns the pill; don't clobber it.
            if (!recording) keyboardView?.showIdleBar()
        }
    }

    /**
     * Shared result handling for the POST path and the stream `final` path.
     * Failures and empty results show in the strip; partial text never
     * reaches here.
     */
    private fun applyVoiceResult(code: Int, resp: ProcessResponse?) {
        // Results must never land in a credential field the user switched to
        // mid-round-trip; the audio for this result stays out of the box.
        if (code == 200 && resp?.action != null && passwordBlocked()) return
        if (code >= 500) {
            showStripError(MSG_RETRY, ::retryLastVoice)
            return
        }
        clearRetryVoice()
        when {
            code != 200 || resp == null ->
                showStripError(MSG_BAD_RECORDING)
            resp.action == null ->
                showStripError(MSG_NOTHING_TO_CHANGE)
            resp.action.action == "insert" -> applyInsert(resp)
            resp.action.action == "rewrite" -> applyRewrite(resp)
            else -> showStripError(MSG_REPLACE_UNSUPPORTED)
        }
    }

    private fun applyInsert(resp: ProcessResponse) {
        val ed = editor ?: return
        val action = resp.action ?: return
        val inputType = currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL
        val prev = ed.readFullText(inputType, ContextPolicy.CONTEXT_MAX_CHARS).full
        ed.commitText(action.text)
        showUndo(prev)
        if (resp.usedFallback) toast(MSG_INSERTED_FALLBACK) else toast(MSG_INSERTED)
    }

    private fun applyRewrite(resp: ProcessResponse) {
        val ed = editor ?: return
        val action = resp.action ?: return
        val inputType = currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL
        val current = ed.readFullText(inputType, ContextPolicy.CONTEXT_MAX_CHARS)
        if (!current.reliable) {
            toast(MSG_SELECTION_UNSURE)
            return
        }
        if (ActionApplier.isTooLong(current.full)) {
            toast(MSG_TOO_LONG)
            return
        }
        if (current.full != snapshotFull) {
            toast(MSG_TEXT_CHANGED)
            return
        }
        when (ActionApplier.applyAction(current.full, action).outcome) {
            ActionApplier.Outcome.NOTHING_CHANGED -> toast(MSG_NOTHING_CHANGED)
            ActionApplier.Outcome.TOO_LONG -> toast(MSG_TOO_LONG)
            ActionApplier.Outcome.REPLACE_UNSUPPORTED -> toast(MSG_REPLACE_UNSUPPORTED)
            ActionApplier.Outcome.NULL_ACTION -> toast(MSG_NOTHING_TO_CHANGE)
            ActionApplier.Outcome.REWRITTEN -> {
                if (current.selected.isNotEmpty() && !ed.collapseSelectionTo(current.endCharIndex)) {
                    toast(MSG_SELECTION_UNSURE)
                    return
                }
                val beforeCp = ed.codePointCount(current.before + current.selected)
                val afterCp = ed.codePointCount(current.after)
                val prev = current.full
                if (!ed.rewriteFull(beforeCp, afterCp, action.text)) {
                    toast(MSG_SELECTION_UNSURE)
                    return
                }
                showUndo(prev)
                toast(MSG_REWRITTEN)
            }
            ActionApplier.Outcome.INSERTED -> {
                // Unreachable: insert is routed to applyInsert. Kept for exhaustiveness.
            }
        }
    }

    private fun cancelSend() {
        cancelStream()
        backend?.cancel()
        sendJob?.cancel()
        sendJob = null
        sending = false
    }

    private fun sendAgentToBackend(store: SettingsStore, content: String) {
        if (sending) return
        sending = true
        val url = store.getBackendUrl()
        if (backend == null || lastBackendUrl != url) {
            backend = BackendClient(url)
            lastBackendUrl = url
        }
        val client = backend
        if (client == null) {
            sending = false
            keyboardView?.showIdleBar()
            return
        }
        val deviceId = store.getDeviceId()
        // TEMPORARY debug: numbers only, never user text.
        Log.d(TAG, "agent send chars=" + content.length + " host=" + Uri.parse(url).host)
        sendJob?.cancel()
        sendJob = serviceScope.launch {
            val started = SystemClock.elapsedRealtime()
            val outcome: AgentOutcome = try {
                val res = withContext(Dispatchers.IO) {
                    sendAgentWithAuth(client, content, deviceId)
                }
                if (res == null) {
                    AgentOutcome.SignInRequired
                } else if (res.httpCode == 422) {
                    Log.d(TAG, "agent got status=" + res.httpCode + " elapsedMs=" + (SystemClock.elapsedRealtime() - started))
                    AgentOutcome.Done(res.httpCode, null, AgentResponseParser.parseErrorDetail(res.body))
                } else {
                    Log.d(TAG, "agent got status=" + res.httpCode + " elapsedMs=" + (SystemClock.elapsedRealtime() - started))
                    AgentOutcome.Done(res.httpCode, AgentResponseParser.parse(res.body), null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "agent fail " + e.javaClass.simpleName + " elapsedMs=" + (SystemClock.elapsedRealtime() - started))
                AgentOutcome.Failed
            }
            sending = false
            sendJob = null
            when (outcome) {
                is AgentOutcome.Done -> {
                    if (outcome.code >= 500) {
                        showStripError(MSG_RETRY, ::retryLastAgent)
                    } else {
                        clearRetryAgent()
                        when {
                            outcome.code == 422 -> showStripError(outcome.errorDetail ?: MSG_AGENT_FAILED)
                            outcome.code != 200 || outcome.response == null ->
                                showStripError(MSG_AGENT_FAILED)
                            outcome.response.text.isEmpty() -> showStripError(MSG_AGENT_FAILED)
                            else -> applyAgentRewrite(outcome.response.text)
                        }
                    }
                }
                AgentOutcome.Failed -> showStripError(MSG_RETRY, ::retryLastAgent)
                AgentOutcome.SignInRequired -> {
                    clearRetryAgent()
                    toast(MSG_SIGN_IN_REQUIRED)
                }
            }
            // A newer recording owns the pill; don't clobber it.
            if (!recording) keyboardView?.showIdleBar()
        }
    }

    private fun applyAgentRewrite(newText: String) {
        val ed = editor ?: return
        val inputType = currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL
        val current = ed.readFullText(inputType, ContextPolicy.CONTEXT_MAX_CHARS)
        if (!current.reliable) {
            toast(MSG_SELECTION_UNSURE)
            return
        }
        if (ActionApplier.isTooLong(current.full)) {
            toast(MSG_TOO_LONG)
            return
        }
        if (current.full != snapshotFull) {
            toast(MSG_TEXT_CHANGED)
            return
        }
        if (current.full == newText) {
            toast(MSG_NOTHING_CHANGED)
            return
        }
        if (current.selected.isNotEmpty() && !ed.collapseSelectionTo(current.endCharIndex)) {
            toast(MSG_SELECTION_UNSURE)
            return
        }
        val beforeCp = ed.codePointCount(current.before + current.selected)
        val afterCp = ed.codePointCount(current.after)
        val prev = current.full
        if (!ed.rewriteFull(beforeCp, afterCp, newText)) {
            toast(MSG_SELECTION_UNSURE)
            return
        }
        showUndo(prev)
        toast(MSG_REWRITTEN)
    }

    /**
     * Refresh the strip after a commit or cursor move. The commit already
     * returned, so typing never waits on this; the strip hides for
     * password fields, unreadable boxes, selections, and non-idle states.
     */
    private fun updateSuggestions() {
        // A strip message owns the strip until it expires; typing itself is
        // never affected (commits happen before this is called).
        if (stripStatusActive) return
        val controller = suggestController ?: return
        if (recording || sending) {
            controller.hide()
            return
        }
        val inputType = currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL
        if (ContextPolicy.isPasswordInputType(inputType)) {
            controller.hide()
            return
        }
        controller.onCommitted(editor?.readWordBeforeCursor(), password = false, idle = true)
    }

    /** Strip tap: swap the current word for the pick, keep initial caps. */
    private fun pickSuggestion(word: String) {
        if (recording || sending) return
        val ed = editor ?: return
        val inputType = currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL
        if (ContextPolicy.isPasswordInputType(inputType)) return
        val current = ed.readWordBeforeCursor() ?: return
        if (current.isEmpty()) return
        dismissClipChip()
        val controller = suggestController ?: return
        clearUndo()
        if (ed.replaceTrailingWord(current.length, controller.buildReplacement(current, word))) {
            updateSuggestions()
        }
    }

    private fun store(): SettingsStore =
        settings ?: SettingsStore(this).also { settings = it }

    private fun auth(): AuthStore = authStore ?: AuthStore(this).also { authStore = it }

    private fun tokens(): TokenProvider =
        tokenProvider ?: TokenProvider(store(), auth()).also { tokenProvider = it }

    /** Memory token usable now, or a refresh token so the POST path can heal silently. */
    private fun sessionAllowsNetwork(): Boolean {
        val a = auth()
        if (a.accessToken?.takeIf { TokenProvider.isUsable(System.currentTimeMillis(), a.accessExpiresAtMs) } != null) {
            return true
        }
        return a.getRefreshToken() != null
    }

    /**
     * Bearer POST with one silent refresh-and-retry on 401. Null when signed
     * out or the session is dead — callers toast the sign-in message.
     * Transport errors propagate to the caller's catch (no-connection toast).
     */
    private suspend fun sendProcessWithAuth(
        client: BackendClient,
        wav: ByteArray,
        languages: String,
        contextText: String,
        deviceId: String,
        isPasswordField: Boolean,
        app: String?,
    ): BackendClient.Result? {
        var bearer = tokens().validAccessToken() ?: return null
        var res = client.processAudio(
            wav, languages, contextText, deviceId,
            isPasswordField = isPasswordField, app = app, bearer = bearer,
        )
        if (res.httpCode == 401) {
            if (tokens().refreshNow() !is TokenProvider.RefreshOutcome.Success) return null
            bearer = tokens().validAccessToken() ?: return null
            res = client.processAudio(
                wav, languages, contextText, deviceId,
                isPasswordField = isPasswordField, app = app, bearer = bearer,
            )
            if (res.httpCode == 401) return null
        }
        return res
    }

    /** Same Bearer + one-refresh-retry rule for the agent call. Null when signed out. */
    private suspend fun sendAgentWithAuth(
        client: BackendClient,
        content: String,
        deviceId: String,
    ): BackendClient.Result? {
        var bearer = tokens().validAccessToken() ?: return null
        var res = client.agent(content, deviceId, bearer)
        if (res.httpCode == 401) {
            if (tokens().refreshNow() !is TokenProvider.RefreshOutcome.Success) return null
            bearer = tokens().validAccessToken() ?: return null
            res = client.agent(content, deviceId, bearer)
            if (res.httpCode == 401) return null
        }
        return res
    }

    /**
     * Gboard-like auto-caps: arms one-shot shift at a sentence start
     * (empty box, fresh line, or after ". "). Reads only a short tail
     * before the cursor; skips password fields and selections; numbers
     * only, never logged by this file's conventions.
     */
    private fun maybeAutoCapitalize() {
        val ed = editor ?: return
        val kv = keyboardView ?: return
        val inputType = currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL
        if (ContextPolicy.isPasswordInputType(inputType)) return
        val cur = ed.readFullText(inputType, AUTOCAPS_LOOKBACK)
        if (!cur.reliable || cur.selected.isNotEmpty()) return
        if (KeyLayouts.sentenceNeedsCaps(cur.before)) kv.setShiftSingle()
    }

    private fun openSetup() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    /**
     * Single password gate for voice start (mic key, small-mode pill),
     * the check/confirm send, and Clean up. True means blocked: shows the
     * hint and the caller must return with nothing recorded or sent. Plain
     * numeric and phone fields are never blocked (see ContextPolicy).
     */
    private fun passwordBlocked(): Boolean {
        val inputType = currentInputEditorInfo?.inputType ?: EditorInfo.TYPE_NULL
        if (!ContextPolicy.isPasswordInputType(inputType)) return false
        toast(MSG_PASSWORD_VOICE)
        return true
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private sealed interface SendOutcome {
        data object Failed : SendOutcome
        data object SignInRequired : SendOutcome
        data class Done(val code: Int, val response: ProcessResponse?) : SendOutcome
    }

    private sealed interface AgentOutcome {
        data object Failed : AgentOutcome
        data object SignInRequired : AgentOutcome
        data class Done(val code: Int, val response: AgentResponse?, val errorDetail: String?) : AgentOutcome
    }

    companion object {
        private const val TAG = "VBOARD_NET"
        /** Chars of lookback for auto-caps; a sentence boundary needs far less. */
        private const val AUTOCAPS_LOOKBACK = 16
        /** A copy older than this never earns the strip chip (panel keeps it). */
        private const val CHIP_MAX_AGE_MS = 60_000L
        /** First emoji tab; index 0 of emojiTabs() is always this. */
        private const val EMOJI_TAB_RECENT = "Recent"
        /** Strip auto-dismiss: 10s, next keypress, or reconnect (offline). */
        private const val STRIP_STATUS_MS = 10_000L
        private const val MSG_NO_INTERNET = "No internet"
        private const val MSG_RETRY = "Retry"
        private const val MSG_BAD_RECORDING = "Couldn't use that recording. Try again."
        private const val MSG_INSERTED = "Inserted"
        private const val MSG_INSERTED_FALLBACK = "Inserted from transcript."
        private const val MSG_REWRITTEN = "Rewritten"
        private const val MSG_NOTHING_CHANGED = "Nothing changed"
        private const val MSG_NOTHING_TO_CHANGE = "Nothing to change"
        private const val MSG_REPLACE_UNSUPPORTED = "That edit isn't supported yet"
        private const val MSG_TOO_LONG = "Text too long to edit"
        private const val MSG_TEXT_CHANGED = "Text changed. Kept current text."
        private const val MSG_SELECTION_UNSURE = "Couldn't replace selected text. Kept current text."
        private const val MSG_NOTHING_TO_CLEAN = "Nothing to clean up"
        private const val MSG_AGENT_FAILED = "Couldn't clean up. Try again."
        private const val MSG_SIGN_IN_REQUIRED = "Please sign in to use voice & AI"
        private const val MSG_PASSWORD_DISABLED = "Voice & AI disabled in password fields"
        private const val MSG_PASSWORD_VOICE = "Voice is off in password fields."
    }
}
