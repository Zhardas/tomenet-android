package com.tomenet.android.data

import android.content.Context
import android.util.Log
import java.io.File

class ProfileStore(context: Context) {
    private val dir = File(context.filesDir, "android_profiles").apply { mkdirs() }
    private val workspaceFile = File(dir, "workspace_profiles.json")
    private val keyboardFile = File(dir, "keyboard_profile.json")

    fun loadWorkspace(): WorkspaceProfilesBundle {
        if (!workspaceFile.exists()) return DefaultWindowLayouts.defaultBundle()
        return runCatching {
            ProfileSerializer.workspaceFromJson(workspaceFile.readText(Charsets.UTF_8))
        }.getOrElse { e ->
            Log.w(TAG, "Failed reading workspace profiles, restoring defaults", e)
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
            Log.e(TAG, "Failed saving workspace profiles", e)
        }
    }

    fun loadKeyboard(): KeyboardProfile {
        if (!keyboardFile.exists()) return DefaultKeyboardProfiles.defaultProfile()
        return runCatching {
            ProfileSerializer.keyboardFromJson(keyboardFile.readText(Charsets.UTF_8))
        }.getOrElse { e ->
            Log.w(TAG, "Failed reading keyboard profile, restoring defaults", e)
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
            Log.e(TAG, "Failed saving keyboard profile", e)
        }
    }

    companion object {
        private const val TAG = "ProfileStore"
    }
}
