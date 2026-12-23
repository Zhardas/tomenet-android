import java.io.File
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val repoRoot: File = rootProject.projectDir.parentFile.canonicalFile
val toluaGeneratedDir: File = rootProject.extra["toluaGeneratedDir"] as File
val tomenetAssetsBaseDir: File = layout.buildDirectory.dir("generated/tomenet-assets").get().asFile

android {
    namespace = "com.tomenet.compose"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "com.tomenet.compose"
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
            kotlin.directories.add("src/main/kotlin")
            kotlin.directories.add("../shared/src/main/kotlin")
            assets.directories.add(tomenetAssetsBaseDir.absolutePath)
        }
        getByName("test") {
            kotlin.directories.add("../shared/src/test/kotlin")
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

val generateToluaTask = rootProject.tasks.named("generateToluaBindings")

tasks.named("preBuild").configure {
    dependsOn(generateToluaTask, syncTomenetAssets)
}

tasks.matching {
    it.name.startsWith("configureCMake") || it.name.startsWith("buildCMake")
}.configureEach {
    dependsOn(generateToluaTask)
}

tasks.matching {
    it.name.startsWith("merge") && it.name.endsWith("Assets")
}.configureEach {
    dependsOn(syncTomenetAssets)
}
