import org.gradle.api.tasks.JavaExec
import java.io.File
import java.util.Properties

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    application
}

val repoRoot: File = rootProject.projectDir.parentFile.canonicalFile
val toluaGeneratedDir: File = rootProject.extra["toluaGeneratedDir"] as File
val sharedCppDir: File = File(rootProject.projectDir, "shared/src/main/cpp")
val nativeBuildDir: File = layout.buildDirectory.dir("native-dll").get().asFile
val nativeDllFile: File = File(nativeBuildDir, "tomenet_compose.dll")

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

sourceSets {
    main {
        kotlin.srcDir("../shared/src/main/kotlin")
    }
    test {
        kotlin.srcDir("../shared/src/test/kotlin")
    }
}

dependencies {
    implementation("org.jetbrains.compose.desktop:desktop-jvm-windows-x64:1.9.3")
    implementation("org.jetbrains.compose.material3:material3-desktop:1.9.0")
    implementation("org.jetbrains.compose.material:material-icons-extended-desktop:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation("org.json:json:20240303")

    testImplementation("junit:junit:4.13.2")
}

application {
    mainClass.set("com.tomenet.compose.DesktopMainKt")
}

fun runCommand(cmd: List<String>, workDir: File? = null): Pair<Int, String> {
    return try {
        val pb = ProcessBuilder(cmd)
        if (workDir != null) pb.directory(workDir)
        pb.redirectErrorStream(true)
        pb.redirectInput(File("NUL"))
        val proc = pb.start()
        val out = proc.inputStream.bufferedReader().readText()
        proc.waitFor() to out
    } catch (e: Exception) {
        -1 to (e.message ?: e.toString())
    }
}

fun resolveSdkDir(): File? {
    val localProps = Properties().apply {
        val f = File(rootProject.projectDir, "local.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    val path = localProps.getProperty("sdk.dir")
        ?: System.getenv("ANDROID_HOME")
        ?: System.getenv("ANDROID_SDK_ROOT")
        ?: return null
    return File(path).takeIf { it.exists() }
}

fun findVsInstallWithClangCl(): Pair<File, File> {
    val candidates = mutableListOf<File>()
    val vswhere = File("C:\\Program Files (x86)\\Microsoft Visual Studio\\Installer\\vswhere.exe")
    if (vswhere.exists()) {
        val (rc, out) = runCommand(
            listOf(vswhere.absolutePath, "-all", "-products", "*", "-sort", "-property", "installationPath")
        )
        if (rc == 0) {
            out.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { candidates += File(it) }
        }
    }
    candidates += listOf(
        File("C:\\Program Files (x86)\\Microsoft Visual Studio\\2022\\BuildTools"),
        File("C:\\Program Files\\Microsoft Visual Studio\\2022\\Community"),
        File("C:\\Program Files\\Microsoft Visual Studio\\2022\\Professional"),
        File("C:\\Program Files\\Microsoft Visual Studio\\2022\\Enterprise"),
        File("C:\\Program Files (x86)\\Microsoft Visual Studio\\18\\BuildTools")
    )

    for (vsDir in candidates.distinct()) {
        val vcvars = File(vsDir, "VC\\Auxiliary\\Build\\vcvars64.bat")
        val clangCl = File(vsDir, "VC\\Tools\\Llvm\\x64\\bin\\clang-cl.exe")
        if (vcvars.exists() && clangCl.exists()) {
            return vcvars to clangCl
        }
    }

    // Fallback: standalone LLVM clang-cl + any vcvars64.bat
    val anyVcvars = candidates.map { File(it, "VC\\Auxiliary\\Build\\vcvars64.bat") }.firstOrNull { it.exists() }
    val standaloneClang = File("C:\\Program Files\\LLVM\\bin\\clang-cl.exe").takeIf { it.exists() }
    if (anyVcvars != null && standaloneClang != null) {
        return anyVcvars to standaloneClang
    }

    throw GradleException(
        "Could not locate Visual Studio vcvars64.bat + clang-cl.exe to build tomenet_compose.dll.\n" +
            "Install Visual Studio Build Tools with 'C++ Clang tools for Windows' (or LLVM)."
    )
}

fun findCmakeBinDir(): File? {
    val sdkDir = resolveSdkDir()
    if (sdkDir != null) {
        val sdkCmakeRoot = File(sdkDir, "cmake")
        val versions = sdkCmakeRoot.listFiles { f -> f.isDirectory }
            ?.sortedByDescending { it.name }
            .orEmpty()
        for (v in versions) {
            val bin = File(v, "bin")
            if (File(bin, "cmake.exe").exists() && File(bin, "ninja.exe").exists()) {
                return bin
            }
        }
    }
    return null
}

fun findJdkIncludeDir(): File {
    val candidates = listOfNotNull(
        System.getProperty("java.home")?.let { File(it, "include") },
        System.getenv("JAVA_HOME")?.let { File(it, "include") },
        File("C:\\Program Files\\OpenJDK\\jdk-21.0.2\\include")
    )
    return candidates.firstOrNull { File(it, "jni.h").exists() && File(it, "win32/jni_md.h").exists() }
        ?: throw GradleException("Could not locate JDK include/jni.h + include/win32/jni_md.h")
}

val buildDesktopNativeDll = tasks.register("buildDesktopNativeDll") {
    group = "tomenet"
    description = "Compiles upstream TomeNET client + Windows JNI bridge into tomenet_compose.dll"
    dependsOn(rootProject.tasks.named("generateToluaBindings"))

    inputs.dir(file("src/main/cpp"))
    inputs.dir(sharedCppDir)
    inputs.dir(toluaGeneratedDir)
    inputs.dir(File(repoRoot, "src/client"))
    inputs.dir(File(repoRoot, "src/common"))
    outputs.file(nativeDllFile)

    doLast {
        val (vcvars, clangCl) = findVsInstallWithClangCl()
        val cmakeBinDir = findCmakeBinDir()
        val jdkIncludeDir = findJdkIncludeDir()
        nativeBuildDir.mkdirs()

        val pathEntries = buildList {
            add(clangCl.parentFile.absolutePath)
            if (cmakeBinDir != null) add(cmakeBinDir.absolutePath)
        }.joinToString(";")

        val batFile = File(nativeBuildDir, "build_tomenet_compose.bat")
        val cppSrcDir = file("src/main/cpp").canonicalPath
        val batContent = buildString {
            appendLine("@echo off")
            appendLine("setlocal")
            appendLine("call \"${vcvars.absolutePath}\" >nul || exit /b 1")
            appendLine("set \"PATH=$pathEntries;%PATH%\"")
            appendLine(
                "cmake -S \"$cppSrcDir\" -B \"${nativeBuildDir.absolutePath}\" -G Ninja " +
                    "-DCMAKE_BUILD_TYPE=Release " +
                    "-DCMAKE_C_COMPILER=clang-cl.exe " +
                    "-DCMAKE_CXX_COMPILER=clang-cl.exe " +
                    "-DTOMENET_REPO_ROOT=\"${repoRoot.absolutePath.replace('\\', '/')}\" " +
                    "-DTOLUA_OUT_DIR=\"${toluaGeneratedDir.absolutePath.replace('\\', '/')}\" " +
                    "-DJDK_INCLUDE_DIR=\"${jdkIncludeDir.absolutePath.replace('\\', '/')}\" || exit /b 2"
            )
            appendLine("cmake --build \"${nativeBuildDir.absolutePath}\" || exit /b 3")
        }
        batFile.writeText(batContent, Charsets.UTF_8)

        val (rc, output) = runCommand(listOf("cmd.exe", "/c", batFile.absolutePath))
        if (rc != 0 || !nativeDllFile.exists()) {
            throw GradleException("Failed building tomenet_compose.dll (exit $rc):\n$output")
        }
        logger.lifecycle("Built Windows native bridge -> ${nativeDllFile.absolutePath} (${nativeDllFile.length()} bytes)")
    }
}

tasks.named<JavaExec>("run") {
    dependsOn(buildDesktopNativeDll)
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    systemProperty("tomenet.native.dll", nativeDllFile.absolutePath)
    systemProperty("tomenet.repo.root", repoRoot.absolutePath)
}

tasks.named<Test>("test") {
    dependsOn(buildDesktopNativeDll)
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    systemProperty("tomenet.native.dll", nativeDllFile.absolutePath)
    systemProperty("tomenet.repo.root", repoRoot.absolutePath)
}
