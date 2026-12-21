package com.tomenet.android.engine

import android.content.Context
import android.util.Log
import java.io.File

/**
 * Extracts bundled upstream TomeNET runtime files (lib/, .tomenetrc, TomeNET-Guide.txt)
 * from APK assets into writable app filesDir. Preserves user-modified configs and logs
 * across app upgrades while updating stock game/script files when the manifest hash changes.
 */
object AssetExtractor {
    private const val TAG = "AssetExtractor"
    private const val ASSET_ROOT = "tomenet"
    private const val STAMP_FILE = ".tomenet_assets_hash"

    private val preserveIfExistsPrefixes = listOf(
        ".tomenetrc"
    )

    private val preserveExtensionsInUser = setOf("opt", "prf", "ins", "tmp", "txt", "log")

    fun ensureExtracted(context: Context): File {
        val filesDir = context.filesDir
        val assets = context.assets

        val manifestLines = assets.open("$ASSET_ROOT/manifest.txt").bufferedReader().use { it.readLines() }
        val manifestHash = manifestLines.firstOrNull { it.startsWith("#hash=") }
            ?.removePrefix("#hash=")
            ?.trim()
            .orEmpty()

        val stampFile = File(filesDir, STAMP_FILE)
        val installedHash = if (stampFile.exists()) stampFile.readText().trim() else ""

        // Always ensure mandatory directories exist even if hash matches
        for (relDir in listOf("lib/game", "lib/scpt", "lib/text", "lib/user", "lib/xtra")) {
            File(filesDir, relDir).mkdirs()
        }

        if (manifestHash.isNotEmpty() && manifestHash == installedHash && File(filesDir, "lib/game").exists()) {
            Log.i(TAG, "Assets up to date ($manifestHash)")
            return filesDir
        }

        Log.i(TAG, "Extracting TomeNET assets (old=$installedHash, new=$manifestHash)")
        val fileEntries = manifestLines.filter { it.isNotBlank() && !it.startsWith("#") }
        for (relPath in fileEntries) {
            // AAPT2 ignores dotfile asset names, so .tomenetrc is packaged as tomenetrc.default
            val targetRelPath = if (relPath == "tomenetrc.default") ".tomenetrc" else relPath
            val outFile = File(filesDir, targetRelPath)
            if (outFile.exists() && shouldPreserveUserFile(targetRelPath)) {
                continue
            }
            outFile.parentFile?.mkdirs()
            assets.open("$ASSET_ROOT/$relPath").use { input ->
                outFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        }

        if (manifestHash.isNotEmpty()) {
            stampFile.writeText(manifestHash)
        }
        Log.i(TAG, "Extracted ${fileEntries.size} TomeNET assets to ${filesDir.absolutePath}")
        return filesDir
    }

    private fun shouldPreserveUserFile(relPath: String): Boolean {
        if (preserveIfExistsPrefixes.any { relPath == it }) return true
        // Stock pref files in lib/user/ should still update unless they are personal user saves/options,
        // except global.opt / user-created *.opt/*.ins which are not in stock manifest anyway.
        if (relPath == "lib/user/window.prf") return true
        if (relPath.startsWith("lib/user/") && relPath.substringAfterLast('.', "") in preserveExtensionsInUser) {
            // Only preserve user-editable preferences that players customize; keep system pref-*.prf updated
            val name = relPath.substringAfterLast('/')
            if (name == "global.opt" || name == "global.prf" || name == "options.prf") return true
        }
        return false
    }
}
