package com.tomenet.compose.engine

import java.io.File

/**
 * Platform-specific runtime services used by the shared TomeNET engine and JNI bridge.
 * Implemented by AndroidPlatformHost (Android) and DesktopPlatformHost (Windows JVM).
 */
interface PlatformHost {
    fun loadNativeLibrary()
    fun prepareAssets(): File
    fun cacheDir(): File
    fun clipboardCopy(text: String)
    fun clipboardPaste(): String
    fun logInfo(tag: String, msg: String)
    fun logWarn(tag: String, msg: String, throwable: Throwable? = null)
    fun logError(tag: String, msg: String, throwable: Throwable? = null)
}
