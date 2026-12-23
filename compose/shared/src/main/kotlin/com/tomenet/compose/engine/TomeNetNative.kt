package com.tomenet.compose.engine

/**
 * Low-level JNI bridge to libtomenet_compose.so (Android) and tomenet_compose.dll (Windows).
 * Both platforms compile the exact same shared/src/main/cpp/main_jni.c JNI exports.
 */
object TomeNetNative {
    const val TERM_COUNT = 10
    const val PALETTE_SIZE = 64
    const val META_INT_COUNT = 12

    @Volatile
    private var loaded = false

    val isLoaded: Boolean
        get() = loaded

    @Volatile
    private var platformHost: PlatformHost? = null

    private var dirtyListener: (() -> Unit)? = null
    private var exitListener: ((Int) -> Unit)? = null
    private var beepListener: (() -> Unit)? = null

    fun ensureLoaded(host: PlatformHost) {
        platformHost = host
        if (!loaded) {
            synchronized(this) {
                if (!loaded) {
                    host.loadNativeLibrary()
                    nativeInitBridge()
                    loaded = true
                }
            }
        }
    }

    fun setListeners(
        onDirty: (() -> Unit)?,
        onExit: ((Int) -> Unit)?,
        onBeep: (() -> Unit)?
    ) {
        dirtyListener = onDirty
        exitListener = onExit
        beepListener = onBeep
    }

    @JvmStatic
    fun onNativeDirty() {
        dirtyListener?.invoke()
    }

    @JvmStatic
    fun onNativeExit(status: Int) {
        exitListener?.invoke(status)
    }

    @JvmStatic
    fun onNativeBeep() {
        beepListener?.invoke()
    }

    @JvmStatic
    fun onClipboardCopy(text: String) {
        platformHost?.clipboardCopy(text)
    }

    @JvmStatic
    fun onClipboardPaste(): String {
        return platformHost?.clipboardPaste() ?: ""
    }

    @JvmStatic
    external fun nativeInitBridge()

    @JvmStatic
    external fun nativeStartClient(
        filesDir: String,
        cacheDir: String,
        extraArgs: Array<String>
    ): Boolean

    @JvmStatic
    external fun nativeSendKeys(bytes: ByteArray, shiftMask: Int)

    @JvmStatic
    external fun nativeResizeTerm(termIdx: Int, cols: Int, rows: Int)

    @JvmStatic
    external fun nativeSetTermVisible(termIdx: Int, visible: Boolean)

    @JvmStatic
    external fun nativeSetBigMap(enabled: Boolean)

    @JvmStatic
    external fun nativeRequestQuit()

    @JvmStatic
    external fun nativeClearDirtyFlag()

    @JvmStatic
    external fun nativePollTermSnapshot(
        termIdx: Int,
        lastGen: Long,
        lastPalGen: Int,
        metaOut: IntArray,
        charsOut: IntArray,
        attrsOut: ByteArray,
        fgPalOut: IntArray,
        bgPalOut: IntArray
    ): Int

    @JvmStatic
    external fun nativeGetTermTitle(termIdx: Int): String
}
