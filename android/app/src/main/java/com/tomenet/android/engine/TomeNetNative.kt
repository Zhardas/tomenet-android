package com.tomenet.android.engine

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Low-level JNI bridge to libtomenet_android.so (main_android.c).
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
    private var appContext: Context? = null

    private var dirtyListener: (() -> Unit)? = null
    private var exitListener: ((Int) -> Unit)? = null
    private var beepListener: (() -> Unit)? = null

    fun ensureLoaded(context: Context) {
        appContext = context.applicationContext
        if (!loaded) {
            synchronized(this) {
                if (!loaded) {
                    System.loadLibrary("tomenet_android")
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
        val ctx = appContext ?: return
        Handler(Looper.getMainLooper()).post {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("TomeNET", text))
        }
    }

    @JvmStatic
    fun onClipboardPaste(): String {
        val ctx = appContext ?: return ""
        val result = AtomicReference("")
        val latch = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            try {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val clip = cm?.primaryClip
                if (clip != null && clip.itemCount > 0) {
                    result.set(clip.getItemAt(0).coerceToText(ctx)?.toString() ?: "")
                }
            } finally {
                latch.countDown()
            }
        }
        latch.await(500, TimeUnit.MILLISECONDS)
        return result.get()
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
