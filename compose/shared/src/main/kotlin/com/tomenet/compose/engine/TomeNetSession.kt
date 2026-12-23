package com.tomenet.compose.engine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class TerminalSnapshot(
    val termIdx: Int,
    val title: String = defaultTermTitle(termIdx),
    val cols: Int = 80,
    val rows: Int = 24,
    val cursorX: Int = 0,
    val cursorY: Int = 0,
    val cursorVisible: Boolean = false,
    val visible: Boolean = (termIdx == 0),
    val chars: IntArray = IntArray(0),
    val attrs: ByteArray = ByteArray(0),
    val fgPalette: IntArray = IntArray(TomeNetNative.PALETTE_SIZE),
    val bgPalette: IntArray = IntArray(TomeNetNative.PALETTE_SIZE),
    val generation: Long = 0L,
    val paletteGeneration: Int = 0
) {
    companion object {
        fun defaultTermTitle(idx: Int): String = when (idx) {
            0 -> "TomeNET"
            1 -> "Msg/Chat"
            2 -> "Inventory"
            3 -> "Character"
            4 -> "Chat"
            5 -> "Equipment"
            6 -> "Bags"
            else -> "Term-$idx"
        }
    }
}

sealed interface SessionStatus {
    data object ExtractingAssets : SessionStatus
    data object Running : SessionStatus
    data class Exited(val code: Int) : SessionStatus
    data class Error(val message: String) : SessionStatus
}

/**
 * Coordinates the native TomeNET client lifecycle, frame-coalesced terminal snapshot polling,
 * and UI-to-native commands across all 10 TomeNET terminal windows.
 */
class TomeNetSession(private val platformHost: PlatformHost) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var pollJob: Job? = null
    private val dirtySignals = Channel<Unit>(Channel.CONFLATED)

    private val _status = MutableStateFlow<SessionStatus>(SessionStatus.ExtractingAssets)
    val status: StateFlow<SessionStatus> = _status.asStateFlow()

    private val _inGame = MutableStateFlow(false)
    val inGame: StateFlow<Boolean> = _inGame.asStateFlow()

    private val _inkeyMsg = MutableStateFlow(false)
    val inkeyMsg: StateFlow<Boolean> = _inkeyMsg.asStateFlow()

    private val _bigMap = MutableStateFlow(false)
    val bigMap: StateFlow<Boolean> = _bigMap.asStateFlow()

    private val _beepCounter = MutableStateFlow(0L)
    val beepCounter: StateFlow<Long> = _beepCounter.asStateFlow()

    private val termFlows = Array(TomeNetNative.TERM_COUNT) { idx ->
        MutableStateFlow(TerminalSnapshot(termIdx = idx))
    }

    private val lastGens = LongArray(TomeNetNative.TERM_COUNT) { -1L }
    private val lastPalGens = IntArray(TomeNetNative.TERM_COUNT) { -1 }
    private val metaScratch = IntArray(TomeNetNative.META_INT_COUNT)
    private val charsScratch = Array(TomeNetNative.TERM_COUNT) { IntArray(80 * 46) }
    private val attrsScratch = Array(TomeNetNative.TERM_COUNT) { ByteArray(80 * 46) }
    private val fgPalScratch = IntArray(TomeNetNative.PALETTE_SIZE)
    private val bgPalScratch = IntArray(TomeNetNative.PALETTE_SIZE)

    fun termFlow(termIdx: Int): StateFlow<TerminalSnapshot> = termFlows[termIdx].asStateFlow()

    fun start(extraArgs: Array<String> = emptyArray()) {
        if (pollJob != null) return

        // Load native library synchronously before UI renders so JNI methods are always linked
        runCatching { TomeNetNative.ensureLoaded(platformHost) }
            .onFailure { e ->
                platformHost.logError(TAG, "Failed to load native TomeNET library", e)
                _status.value = SessionStatus.Error("Failed to load native library: ${e.message}")
                return
            }

        scope.launch {
            try {
                _status.value = SessionStatus.ExtractingAssets
                val filesDir = platformHost.prepareAssets()
                TomeNetNative.ensureLoaded(platformHost)
                TomeNetNative.setListeners(
                    onDirty = { dirtySignals.trySend(Unit) },
                    onExit = { code ->
                        platformHost.logInfo(TAG, "Native TomeNET exited with status $code")
                        _status.value = SessionStatus.Exited(code)
                        dirtySignals.close()
                    },
                    onBeep = {
                        _beepCounter.value = _beepCounter.value + 1L
                    }
                )

                val started = TomeNetNative.nativeStartClient(
                    filesDir = filesDir.absolutePath,
                    cacheDir = platformHost.cacheDir().absolutePath,
                    extraArgs = extraArgs
                )
                if (!started) {
                    _status.value = SessionStatus.Error("Native client failed to start (or already started in this process).")
                    return@launch
                }

                dirtySignals.trySend(Unit)
                _status.value = SessionStatus.Running
                startPollingLoop()
            } catch (e: Exception) {
                platformHost.logError(TAG, "Failed to initialize TomeNET session", e)
                _status.value = SessionStatus.Error(e.message ?: e.toString())
            }
        }
    }

    private fun startPollingLoop() {
        pollJob = scope.launch {
            for (signal in dirtySignals) {
                if (!isActive || _status.value !is SessionStatus.Running) break
                TomeNetNative.nativeClearDirtyFlag()
                pollAllTerms()
                // Short post-frame cooldown coalesces multi-packet bursts without adding idle wake latency
                delay(FRAME_PACING_MS)
            }
        }
    }

    private fun pollAllTerms() {
        for (i in 0 until TomeNetNative.TERM_COUNT) {
            var res = TomeNetNative.nativePollTermSnapshot(
                termIdx = i,
                lastGen = lastGens[i],
                lastPalGen = lastPalGens[i],
                metaOut = metaScratch,
                charsOut = charsScratch[i],
                attrsOut = attrsScratch[i],
                fgPalOut = fgPalScratch,
                bgPalOut = bgPalScratch
            )
            if (res == -1) {
                val needed = (metaScratch[0] * metaScratch[1]).coerceAtLeast(1)
                charsScratch[i] = IntArray(needed)
                attrsScratch[i] = ByteArray(needed)
                res = TomeNetNative.nativePollTermSnapshot(
                    termIdx = i,
                    lastGen = lastGens[i],
                    lastPalGen = lastPalGens[i],
                    metaOut = metaScratch,
                    charsOut = charsScratch[i],
                    attrsOut = attrsScratch[i],
                    fgPalOut = fgPalScratch,
                    bgPalOut = bgPalScratch
                )
            }
            if (res == 1) {
                val cols = metaScratch[0]
                val rows = metaScratch[1]
                val cells = (cols * rows).coerceAtLeast(0)
                val gen = (metaScratch[6].toLong() and 0xFFFFFFFFL) or
                    ((metaScratch[7].toLong() and 0xFFFFFFFFL) shl 32)
                val palGen = metaScratch[8]
                lastGens[i] = gen
                lastPalGens[i] = palGen

                _inkeyMsg.value = metaScratch[9] != 0
                _inGame.value = metaScratch[10] != 0
                _bigMap.value = metaScratch[11] != 0

                val title = TomeNetNative.nativeGetTermTitle(i)
                    .ifBlank { TerminalSnapshot.defaultTermTitle(i) }

                termFlows[i].value = TerminalSnapshot(
                    termIdx = i,
                    title = title,
                    cols = cols,
                    rows = rows,
                    cursorX = metaScratch[2],
                    cursorY = metaScratch[3],
                    cursorVisible = metaScratch[4] != 0,
                    visible = metaScratch[5] != 0,
                    chars = charsScratch[i].copyOf(cells),
                    attrs = attrsScratch[i].copyOf(cells),
                    fgPalette = fgPalScratch.copyOf(),
                    bgPalette = bgPalScratch.copyOf(),
                    generation = gen,
                    paletteGeneration = palGen
                )
            }
        }
    }

    private fun canDispatchNative(): Boolean =
        TomeNetNative.isLoaded && _status.value is SessionStatus.Running

    fun sendInput(input: KeyEncoder.EncodedInput) {
        if (input.bytes.isEmpty() || !canDispatchNative()) return
        TomeNetNative.nativeSendKeys(input.bytes, input.shiftMask)
    }

    fun resizeTerm(termIdx: Int, cols: Int, rows: Int) {
        if (!canDispatchNative()) return
        TomeNetNative.nativeResizeTerm(termIdx, cols, rows)
    }

    fun setTermVisible(termIdx: Int, visible: Boolean) {
        if (!canDispatchNative()) return
        if (termIdx in 1 until TomeNetNative.TERM_COUNT) {
            TomeNetNative.nativeSetTermVisible(termIdx, visible)
        }
    }

    fun setBigMap(enabled: Boolean) {
        if (!canDispatchNative()) return
        TomeNetNative.nativeSetBigMap(enabled)
    }

    fun requestQuit() {
        if (!canDispatchNative()) return
        TomeNetNative.nativeRequestQuit()
    }

    fun release() {
        dirtySignals.close()
        pollJob?.cancel()
        pollJob = null
    }

    companion object {
        private const val TAG = "TomeNetSession"
        private const val FRAME_PACING_MS = 8L
    }
}
