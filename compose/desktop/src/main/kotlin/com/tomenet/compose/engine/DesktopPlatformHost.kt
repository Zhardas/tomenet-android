package com.tomenet.compose.engine

import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.io.File

/**
 * Windows Desktop implementation of PlatformHost:
 * - Loads tomenet_compose.dll (built from upstream TomeNET + shared main_jni.c).
 * - Syncs upstream lib/, .tomenetrc, and TomeNET-Guide.txt into a writable local app directory
 *   without ever writing into the git repo's lib/ or .tomenetrc.
 * - Bridges system clipboard copy/paste via AWT Toolkit.
 */
class DesktopPlatformHost(
    val dataDir: File = defaultDataDir(),
    private val dllFile: File = resolveDllFile(),
    private val repoRoot: File = resolveRepoRoot()
) : PlatformHost {

    private val cacheDirectory = File(dataDir, "cache").apply { mkdirs() }

    override fun loadNativeLibrary() {
        require(dllFile.exists()) {
            "Native DLL not found at ${dllFile.absolutePath}. Run ':desktop:buildDesktopNativeDll' first."
        }
        System.load(dllFile.absolutePath)
    }

    override fun prepareAssets(): File {
        dataDir.mkdirs()
        for (relDir in listOf("lib/game", "lib/scpt", "lib/text", "lib/user", "lib/xtra")) {
            File(dataDir, relDir).mkdirs()
        }

        val srcLib = File(repoRoot, "lib")
        if (srcLib.isDirectory) {
            for (sub in listOf("game", "scpt", "text", "user", "xtra")) {
                val srcSub = File(srcLib, sub)
                if (!srcSub.isDirectory) continue
                syncDirectory(srcSub, File(dataDir, "lib/$sub"), preserveUser = (sub == "user"))
            }
        }

        val srcRc = File(repoRoot, ".tomenetrc")
        val dstRc = File(dataDir, ".tomenetrc")
        if (srcRc.isFile && !dstRc.exists()) {
            srcRc.copyTo(dstRc, overwrite = false)
        }

        val srcGuide = File(repoRoot, "TomeNET-Guide.txt")
        val dstGuide = File(dataDir, "TomeNET-Guide.txt")
        if (srcGuide.isFile && (!dstGuide.exists() || srcGuide.lastModified() > dstGuide.lastModified())) {
            srcGuide.copyTo(dstGuide, overwrite = true)
        }

        return dataDir
    }

    private fun syncDirectory(srcDir: File, dstDir: File, preserveUser: Boolean) {
        dstDir.mkdirs()
        srcDir.walkTopDown().forEach { src ->
            if (!src.isFile) return@forEach
            val rel = src.relativeTo(srcDir).path.replace('\\', '/')
            val dst = File(dstDir, rel)
            if (dst.exists()) {
                if (preserveUser && shouldPreserveUserFile(rel)) return@forEach
                if (dst.length() == src.length() && dst.lastModified() >= src.lastModified()) return@forEach
            }
            dst.parentFile?.mkdirs()
            src.copyTo(dst, overwrite = true)
        }
    }

    private fun shouldPreserveUserFile(rel: String): Boolean {
        val name = rel.substringAfterLast('/')
        return name == "window.prf" || name == "global.opt" || name == "global.prf" || name == "options.prf"
    }

    override fun cacheDir(): File = cacheDirectory

    override fun clipboardCopy(text: String) {
        runCatching {
            val cb = Toolkit.getDefaultToolkit().systemClipboard
            cb.setContents(StringSelection(text), null)
        }
    }

    override fun clipboardPaste(): String {
        return runCatching {
            val cb = Toolkit.getDefaultToolkit().systemClipboard
            if (cb.isDataFlavorAvailable(DataFlavor.stringFlavor)) {
                cb.getData(DataFlavor.stringFlavor) as? String ?: ""
            } else {
                ""
            }
        }.getOrDefault("")
    }

    override fun logInfo(tag: String, msg: String) {
        println("[I/$tag] $msg")
    }

    override fun logWarn(tag: String, msg: String, throwable: Throwable?) {
        System.err.println("[W/$tag] $msg" + (throwable?.let { ": ${it.message}" } ?: ""))
    }

    override fun logError(tag: String, msg: String, throwable: Throwable?) {
        System.err.println("[E/$tag] $msg" + (throwable?.let { ": ${it.message}" } ?: ""))
        throwable?.printStackTrace(System.err)
    }

    companion object {
        fun defaultDataDir(): File {
            val override = System.getProperty("tomenet.data.dir")?.takeIf { it.isNotBlank() }
            if (override != null) return File(override).apply { mkdirs() }
            val localAppData = System.getenv("LOCALAPPDATA")
            val base = if (!localAppData.isNullOrBlank()) {
                File(localAppData, "TomeNETCompose")
            } else {
                File(System.getProperty("user.home"), ".tomenet-compose")
            }
            return base.apply { mkdirs() }
        }

        fun resolveDllFile(): File {
            val prop = System.getProperty("tomenet.native.dll")?.takeIf { it.isNotBlank() }
            if (prop != null) return File(prop)
            return File("desktop/build/native-dll/tomenet_compose.dll").canonicalFile
        }

        fun resolveRepoRoot(): File {
            val prop = System.getProperty("tomenet.repo.root")?.takeIf { it.isNotBlank() }
            if (prop != null) return File(prop)
            var dir: File? = File(".").canonicalFile
            while (dir != null) {
                if (File(dir, "lib/game").isDirectory && File(dir, "src/client").isDirectory) {
                    return dir
                }
                dir = dir.parentFile
            }
            return File(".").canonicalFile
        }
    }
}
