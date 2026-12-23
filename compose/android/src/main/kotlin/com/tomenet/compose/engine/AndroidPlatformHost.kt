package com.tomenet.compose.engine

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class AndroidPlatformHost(private val appContext: Context) : PlatformHost {
    override fun loadNativeLibrary() {
        System.loadLibrary("tomenet_compose")
    }

    override fun prepareAssets(): File = AssetExtractor.ensureExtracted(appContext)

    override fun cacheDir(): File = appContext.cacheDir

    override fun clipboardCopy(text: String) {
        Handler(Looper.getMainLooper()).post {
            val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("TomeNET", text))
        }
    }

    override fun clipboardPaste(): String {
        val result = AtomicReference("")
        val latch = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            try {
                val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val clip = cm?.primaryClip
                if (clip != null && clip.itemCount > 0) {
                    result.set(clip.getItemAt(0).coerceToText(appContext)?.toString() ?: "")
                }
            } finally {
                latch.countDown()
            }
        }
        latch.await(500, TimeUnit.MILLISECONDS)
        return result.get()
    }

    override fun logInfo(tag: String, msg: String) {
        Log.i(tag, msg)
    }

    override fun logWarn(tag: String, msg: String, throwable: Throwable?) {
        if (throwable != null) Log.w(tag, msg, throwable) else Log.w(tag, msg)
    }

    override fun logError(tag: String, msg: String, throwable: Throwable?) {
        if (throwable != null) Log.e(tag, msg, throwable) else Log.e(tag, msg)
    }
}
