package com.tomenet.compose.data

import java.io.File

class ProfileStore(baseDir: File) {
    private val dir = File(baseDir, "profiles").apply {
        val legacy = File(baseDir, "android_profiles")
        if (!exists() && legacy.isDirectory) {
            legacy.renameTo(this)
        }
        mkdirs()
    }
    private val workspaceFile = File(dir, "workspace_profiles.json")
    private val keyboardFile = File(dir, "keyboard_profile.json")

    fun loadWorkspace(): WorkspaceProfilesBundle {
        if (!workspaceFile.exists()) return DefaultWindowLayouts.defaultBundle()
        return runCatching {
            ProfileSerializer.workspaceFromJson(workspaceFile.readText(Charsets.UTF_8))
        }.getOrElse { e ->
            System.err.println("[$TAG] Failed reading workspace profiles, restoring defaults: ${e.message}")
            DefaultWindowLayouts.defaultBundle()
        }
    }

    fun saveWorkspace(bundle: WorkspaceProfilesBundle) {
        runCatching {
            val tmp = File(dir, "workspace_profiles.json.tmp")
            tmp.writeText(ProfileSerializer.workspaceToJson(bundle), Charsets.UTF_8)
            if (!tmp.renameTo(workspaceFile)) {
                workspaceFile.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
                tmp.delete()
            }
        }.onFailure { e ->
            System.err.println("[$TAG] Failed saving workspace profiles: ${e.message}")
        }
    }

    fun loadKeyboard(): KeyboardProfile {
        if (!keyboardFile.exists()) return DefaultKeyboardProfiles.defaultProfile()
        return runCatching {
            ProfileSerializer.keyboardFromJson(keyboardFile.readText(Charsets.UTF_8))
        }.getOrElse { e ->
            System.err.println("[$TAG] Failed reading keyboard profile, restoring defaults: ${e.message}")
            DefaultKeyboardProfiles.defaultProfile()
        }
    }

    fun saveKeyboard(profile: KeyboardProfile) {
        runCatching {
            val tmp = File(dir, "keyboard_profile.json.tmp")
            tmp.writeText(ProfileSerializer.keyboardToJson(profile), Charsets.UTF_8)
            if (!tmp.renameTo(keyboardFile)) {
                keyboardFile.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
                tmp.delete()
            }
        }.onFailure { e ->
            System.err.println("[$TAG] Failed saving keyboard profile: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "ProfileStore"
    }
}
