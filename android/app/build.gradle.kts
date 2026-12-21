import java.io.File
import java.security.MessageDigest
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val repoRoot: File = rootProject.projectDir.parentFile.canonicalFile
val toluaGeneratedDir: File = layout.buildDirectory.dir("generated/tolua").get().asFile
val tomenetAssetsBaseDir: File = layout.buildDirectory.dir("generated/tomenet-assets").get().asFile

android {
    namespace = "com.tomenet.android"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "com.tomenet.android"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }

        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DTOMENET_REPO_ROOT=${repoRoot.absolutePath.replace('\\', '/')}",
                    "-DTOLUA_OUT_DIR=${toluaGeneratedDir.absolutePath.replace('\\', '/')}",
                    "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON"
                )
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isDebuggable = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "4.4.5"
        }
    }

    sourceSets {
        getByName("main") {
            assets.directories.add(tomenetAssetsBaseDir.absolutePath)
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.08.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.2")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

// ---------------------------------------------------------------------------
// Out-of-tree Lua binding generator (preproc + tolua) — zero writes into src/
// ---------------------------------------------------------------------------

fun toWslPath(winFile: File): String {
    val p = winFile.canonicalPath.replace('\\', '/')
    return if (p.length >= 2 && p[1] == ':') {
        "/mnt/${p[0].lowercaseChar()}${p.substring(2)}"
    } else {
        p
    }
}

fun runCommandCapturing(cmd: List<String>, workDir: File? = null): Pair<Int, String> {
    return try {
        val pb = ProcessBuilder(cmd)
        if (workDir != null) pb.directory(workDir)
        pb.redirectErrorStream(true)
        val isWindows = System.getProperty("os.name").lowercase().contains("win")
        pb.redirectInput(File(if (isWindows) "NUL" else "/dev/null"))
        val proc = pb.start()
        val output = proc.inputStream.bufferedReader().readText()
        val code = proc.waitFor()
        code to output
    } catch (e: Exception) {
        -1 to (e.message ?: e.toString())
    }
}

fun detectWslDistro(): String? {
    val (code, raw) = runCommandCapturing(listOf("wsl.exe", "--list", "--quiet"))
    if (code != 0) return null
    val cleaned = raw.replace("\u0000", "")
        .lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("docker-desktop", ignoreCase = true) }
    return cleaned.firstOrNull { it.equals("Ubuntu", ignoreCase = true) } ?: cleaned.firstOrNull()
}

val generateToluaBindings = tasks.register("generateToluaBindings") {
    group = "tomenet"
    description = "Compiles upstream preproc & tolua out-of-tree and generates w_play.c, w_util.c, w_spells.c"

    val srcDir = File(repoRoot, "src")
    val clientDir = File(srcDir, "client")
    val commonDir = File(srcDir, "common")
    val luaDir = File(srcDir, "server/lua")
    val preprocFile = File(srcDir, "preproc/preproc.c")

    inputs.files(
        File(clientDir, "player.pre"),
        File(clientDir, "util.pre"),
        File(clientDir, "spells.pre"),
        File(srcDir, "config.h"),
        File(srcDir, "h-config.h"),
        preprocFile
    )
    inputs.dir(commonDir)
    inputs.dir(luaDir)
    outputs.dir(toluaGeneratedDir)

    doLast {
        val stageDir = layout.buildDirectory.dir("tmp/tolua-stage").get().asFile
        val hostBinDir = layout.buildDirectory.dir("tmp/tolua-host").get().asFile
        stageDir.deleteRecursively()
        hostBinDir.mkdirs()
        toluaGeneratedDir.mkdirs()

        // Stage read-only LF-normalized copies of upstream headers and .pre files so upstream src/ is never touched
        fun copyLf(src: File, dst: File) {
            dst.writeText(src.readText(Charsets.ISO_8859_1).replace("\r\n", "\n"), Charsets.ISO_8859_1)
        }
        val stageCommon = File(stageDir, "common").apply { mkdirs() }
        val stageClient = File(stageDir, "client").apply { mkdirs() }
        copyLf(File(srcDir, "config.h"), File(stageDir, "config.h"))
        copyLf(File(srcDir, "h-config.h"), File(stageDir, "h-config.h"))
        commonDir.listFiles { f -> f.isFile && f.extension == "h" }?.forEach {
            copyLf(it, File(stageCommon, it.name))
        }
        listOf("player.pre", "util.pre", "spells.pre").forEach { name ->
            copyLf(File(clientDir, name), File(stageClient, name))
        }

        val toluaLuaSources = listOf(
            "lapi.c", "lcode.c", "ldebug.c", "ldo.c", "lfunc.c", "lgc.c",
            "llex.c", "lmem.c", "lobject.c", "lparser.c", "lstate.c", "lstring.c",
            "ltable.c", "ltests.c", "ltm.c", "lundump.c", "lvm.c", "lzio.c",
            "lauxlib.c", "lbaselib.c", "ldblib.c", "liolib.c", "lstrlib.c",
            "tolua_lb.c", "tolua_rg.c", "tolua_tt.c", "tolua_tm.c", "tolua_gp.c",
            "tolua_eh.c", "tolua_bd.c", "lmathlib.c", "tolua.c", "tolualua.c"
        )

        val isWindows = System.getProperty("os.name").lowercase().contains("win")
        val explicitHostCc = (project.findProperty("toluaHostCc") as String?)?.trim()?.ifEmpty { null }

        fun tryNativeHostBuild(cc: String): Boolean {
            val probe = runCommandCapturing(listOf(cc, "--version"))
            if (probe.first != 0) return false

            val ext = if (isWindows) ".exe" else ""
            val preprocBin = File(hostBinDir, "preproc$ext")
            val toluaBin = File(hostBinDir, "tolua$ext")

            val (pCode, pOut) = runCommandCapturing(
                listOf(cc, "-O2", "-o", preprocBin.absolutePath, preprocFile.absolutePath)
            )
            if (pCode != 0) {
                logger.warn("Host $cc failed building preproc: $pOut")
                return false
            }

            val toluaCmd = mutableListOf(
                cc, "-O2", "-std=c99", "-I${luaDir.absolutePath}",
                "-o", toluaBin.absolutePath
            )
            toluaLuaSources.forEach { toluaCmd += File(luaDir, it).absolutePath }
            if (!isWindows) toluaCmd += "-lm"
            val (tCode, tOut) = runCommandCapturing(toluaCmd)
            if (tCode != 0) {
                logger.warn("Host $cc failed building tolua: $tOut")
                return false
            }

            val jobs = listOf(
                Triple("util.pre", "util.pkg", "util" to "w_util.c"),
                Triple("player.pre", "player.pkg", "player" to "w_play.c"),
                Triple("spells.pre", "spells.pkg", "spells" to "w_spells.c")
            )
            for ((preName, pkgName, outPair) in jobs) {
                val (modName, cOutName) = outPair
                val (rc1, out1) = runCommandCapturing(
                    listOf(
                        preprocBin.absolutePath, preName, pkgName,
                        cc, "-x", "c", "-E", "-Wp,-C,-P,-nostdinc"
                    ),
                    workDir = stageClient
                )
                if (rc1 != 0) throw GradleException("preproc failed for $preName:\n$out1")

                val outC = File(toluaGeneratedDir, cOutName)
                val (rc2, out2) = runCommandCapturing(
                    listOf(toluaBin.absolutePath, "-n", modName, "-o", outC.absolutePath, pkgName),
                    workDir = stageClient
                )
                if (rc2 != 0) throw GradleException("tolua failed for $pkgName:\n$out2")
            }
            return true
        }

        fun tryWslBuild(): Boolean {
            val distro = detectWslDistro() ?: return false
            val wslPreprocSrc = toWslPath(preprocFile)
            val wslLuaDir = toWslPath(luaDir)
            val wslStageClient = toWslPath(stageClient)
            val wslHostBinDir = toWslPath(hostBinDir)
            val wslOutDir = toWslPath(toluaGeneratedDir)
            val srcList = toluaLuaSources.joinToString(" ") { "\"$wslLuaDir/$it\"" }

            val scriptFile = File(hostBinDir, "run_tolua.sh")
            val script = """
                #!/bin/sh
                set -eu
                CC=""
                if command -v gcc >/dev/null 2>&1; then
                    CC=gcc
                elif command -v clang >/dev/null 2>&1; then
                    CC=clang
                else
                    echo "No gcc or clang inside WSL ($distro)" >&2
                    exit 127
                fi
                mkdir -p "$wslHostBinDir" "$wslOutDir"
                "${'$'}CC" -O2 -o "$wslHostBinDir/preproc" "$wslPreprocSrc"
                "${'$'}CC" -O2 -std=c99 -I"$wslLuaDir" -o "$wslHostBinDir/tolua" $srcList -lm
                cd "$wslStageClient"
                "$wslHostBinDir/preproc" util.pre util.pkg "${'$'}CC" -x c -E -Wp,-C,-P,-nostdinc
                "$wslHostBinDir/preproc" player.pre player.pkg "${'$'}CC" -x c -E -Wp,-C,-P,-nostdinc
                "$wslHostBinDir/preproc" spells.pre spells.pkg "${'$'}CC" -x c -E -Wp,-C,-P,-nostdinc
                "$wslHostBinDir/tolua" -n util -o "$wslOutDir/w_util.c" util.pkg
                "$wslHostBinDir/tolua" -n player -o "$wslOutDir/w_play.c" player.pkg
                "$wslHostBinDir/tolua" -n spells -o "$wslOutDir/w_spells.c" spells.pkg
            """.trimIndent().replace("\r\n", "\n") + "\n"
            scriptFile.writeText(script, Charsets.UTF_8)

            var result = runCommandCapturing(listOf("wsl.exe", "-d", distro, "--", "sh", toWslPath(scriptFile)))
            if (result.first != 0 && result.second.replace("\u0000", "").contains("WSAETIMEDOUT")) {
                logger.warn("WSL ($distro) timed out on cold wake; retrying once...")
                result = runCommandCapturing(listOf("wsl.exe", "-d", distro, "--", "sh", toWslPath(scriptFile)))
            }
            val (code, out) = result
            if (code != 0) {
                throw GradleException("WSL ($distro) tolua codegen failed (exit $code):\n${out.replace("\u0000", "")}")
            }
            logger.lifecycle("Generated TomeNET Lua bindings via WSL ($distro) -> $toluaGeneratedDir")
            return true
        }

        fun tryMsvcWindowsBuild(): Boolean {
            if (!isWindows) return false
            val vswhere = File("C:\\Program Files (x86)\\Microsoft Visual Studio\\Installer\\vswhere.exe")
            val installPaths = mutableListOf<String>()
            if (vswhere.exists()) {
                val (rc, out) = runCommandCapturing(listOf(vswhere.absolutePath, "-all", "-products", "*", "-sort", "-property", "installationPath"))
                if (rc == 0) {
                    installPaths += out.lines().map { it.trim() }.filter { it.isNotEmpty() }
                }
            }
            installPaths += listOf(
                "C:\\Program Files (x86)\\Microsoft Visual Studio\\2022\\BuildTools",
                "C:\\Program Files\\Microsoft Visual Studio\\2022\\BuildTools",
                "C:\\Program Files\\Microsoft Visual Studio\\2022\\Community",
                "C:\\Program Files\\Microsoft Visual Studio\\2022\\Professional",
                "C:\\Program Files\\Microsoft Visual Studio\\2022\\Enterprise"
            )
            val vcvars = installPaths
                .map { File(it, "VC\\Auxiliary\\Build\\vcvars64.bat") }
                .firstOrNull { it.exists() } ?: return false

            val localProps = Properties().apply {
                val f = File(rootProject.projectDir, "local.properties")
                if (f.exists()) f.inputStream().use { load(it) }
            }
            val sdkDirPath = localProps.getProperty("sdk.dir")
                ?: System.getenv("ANDROID_HOME")
                ?: System.getenv("ANDROID_SDK_ROOT")
                ?: return false
            val ndkBinDir = File(
                File(sdkDirPath, "ndk/30.0.16248370"),
                "toolchains/llvm/prebuilt/windows-x86_64/bin"
            )
            if (!File(ndkBinDir, "clang.exe").exists()) return false

            val batFile = File(hostBinDir, "run_tolua_msvc.bat")
            val objDir = File(hostBinDir, "obj").apply { mkdirs() }
            val preprocExe = File(hostBinDir, "preproc.exe")
            val toluaExe = File(hostBinDir, "tolua.exe")
            val srcArgs = toluaLuaSources.joinToString(" ") { "\"${File(luaDir, it).absolutePath}\"" }

            val batContent = buildString {
                appendLine("@echo off")
                appendLine("setlocal")
                appendLine("call \"${vcvars.absolutePath}\" >nul || exit /b 1")
                appendLine("set \"PATH=${ndkBinDir.absolutePath};%PATH%\"")
                appendLine("cl.exe /nologo /O2 /D_CRT_SECURE_NO_WARNINGS /Fo\"${objDir.absolutePath}\\\\\" /Fe:\"${preprocExe.absolutePath}\" \"${preprocFile.absolutePath}\" || exit /b 2")
                appendLine("cl.exe /nologo /O2 /D_CRT_SECURE_NO_WARNINGS /I\"${luaDir.absolutePath}\" /Fo\"${objDir.absolutePath}\\\\\" /Fe:\"${toluaExe.absolutePath}\" $srcArgs || exit /b 3")
                appendLine("cd /d \"${stageClient.absolutePath}\" || exit /b 4")
                appendLine("\"${preprocExe.absolutePath}\" util.pre util.pkg clang.exe -x c -E -C -P -nostdinc || exit /b 5")
                appendLine("\"${preprocExe.absolutePath}\" player.pre player.pkg clang.exe -x c -E -C -P -nostdinc || exit /b 6")
                appendLine("\"${preprocExe.absolutePath}\" spells.pre spells.pkg clang.exe -x c -E -C -P -nostdinc || exit /b 7")
                appendLine("\"${toluaExe.absolutePath}\" -n util -o \"${File(toluaGeneratedDir, "w_util.c").absolutePath}\" util.pkg || exit /b 8")
                appendLine("\"${toluaExe.absolutePath}\" -n player -o \"${File(toluaGeneratedDir, "w_play.c").absolutePath}\" player.pkg || exit /b 9")
                appendLine("\"${toluaExe.absolutePath}\" -n spells -o \"${File(toluaGeneratedDir, "w_spells.c").absolutePath}\" spells.pkg || exit /b 10")
            }
            batFile.writeText(batContent, Charsets.UTF_8)

            val (code, out) = runCommandCapturing(listOf("cmd.exe", "/c", batFile.absolutePath))
            if (code != 0) {
                throw GradleException("MSVC Windows tolua codegen failed (exit $code):\n$out")
            }
            logger.lifecycle("Generated TomeNET Lua bindings via MSVC + NDK clang -> $toluaGeneratedDir")
            return true
        }

        val ok = when {
            explicitHostCc != null -> tryNativeHostBuild(explicitHostCc)
            !isWindows -> tryNativeHostBuild("gcc") || tryNativeHostBuild("clang")
            else -> tryNativeHostBuild("gcc") || tryNativeHostBuild("clang") || tryMsvcWindowsBuild() || tryWslBuild()
        }

        if (!ok) {
            throw GradleException(
                "Could not find a host C compiler to build TomeNET's preproc/tolua tools.\n" +
                    "Install gcc/clang in WSL (Ubuntu) or on Windows PATH, or pass -PtoluaHostCc=<path-to-cc>."
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Sync upstream runtime assets (lib/, .tomenetrc, TomeNET-Guide.txt) into APK
// ---------------------------------------------------------------------------

val syncTomenetAssets = tasks.register("syncTomenetAssets") {
    group = "tomenet"
    description = "Packages upstream TomeNET runtime assets into Android build assets without duplicating in git"

    val libDir = File(repoRoot, "lib")
    val rcFile = File(repoRoot, ".tomenetrc")
    val guideFile = File(repoRoot, "TomeNET-Guide.txt")

    inputs.dir(File(libDir, "game"))
    inputs.dir(File(libDir, "scpt"))
    inputs.dir(File(libDir, "text"))
    inputs.dir(File(libDir, "user"))
    inputs.file(rcFile)
    if (guideFile.exists()) inputs.file(guideFile)
    outputs.dir(tomenetAssetsBaseDir)

    doLast {
        val targetRoot = File(tomenetAssetsBaseDir, "tomenet")
        targetRoot.deleteRecursively()
        targetRoot.mkdirs()

        val manifestEntries = mutableListOf<String>()
        val digest = MessageDigest.getInstance("SHA-256")

        val textExtensions = setOf("txt", "prf", "lua", "opt", "cfg", "hlp", "ins", "tomenetrc")

        fun copyAssetFile(src: File, relPath: String) {
            val dst = File(targetRoot, relPath)
            dst.parentFile.mkdirs()
            val bytes = if (src.extension.lowercase() in textExtensions || src.name == ".tomenetrc") {
                src.readText(Charsets.ISO_8859_1).replace("\r\n", "\n").toByteArray(Charsets.ISO_8859_1)
            } else {
                src.readBytes()
            }
            dst.writeBytes(bytes)
            manifestEntries += relPath
            digest.update(relPath.toByteArray())
            digest.update(bytes)
        }

        // Core directories required by c-init.c:init_stuff()
        for (sub in listOf("game", "scpt", "text", "user")) {
            val subDir = File(libDir, sub)
            if (!subDir.exists()) continue
            subDir.walkTopDown()
                .filter { it.isFile }
                .sortedBy { it.relativeTo(libDir).path.replace('\\', '/') }
                .forEach { file ->
                    val rel = "lib/" + file.relativeTo(libDir).path.replace('\\', '/')
                    copyAssetFile(file, rel)
                }
        }

        // Lightweight xtra metadata files (skip large desktop fonts/graphics packs for ASCII v1)
        val xtraDir = File(libDir, "xtra")
        if (xtraDir.exists()) {
            xtraDir.listFiles { f -> f.isFile && f.extension == "txt" }
                ?.sortedBy { it.name }
                ?.forEach { file ->
                    copyAssetFile(file, "lib/xtra/${file.name}")
                }
        }

        if (rcFile.exists()) copyAssetFile(rcFile, "tomenetrc.default")
        if (guideFile.exists()) copyAssetFile(guideFile, "TomeNET-Guide.txt")

        val hashHex = digest.digest().joinToString("") { "%02x".format(it) }
        File(targetRoot, "manifest.txt").writeText(
            buildString {
                appendLine("#hash=$hashHex")
                manifestEntries.forEach { appendLine(it) }
            }
        )
    }
}

tasks.named("preBuild").configure {
    dependsOn(generateToluaBindings, syncTomenetAssets)
}

tasks.matching {
    it.name.startsWith("configureCMake") || it.name.startsWith("buildCMake")
}.configureEach {
    dependsOn(generateToluaBindings)
}

tasks.matching {
    it.name.startsWith("merge") && it.name.endsWith("Assets")
}.configureEach {
    dependsOn(syncTomenetAssets)
}
