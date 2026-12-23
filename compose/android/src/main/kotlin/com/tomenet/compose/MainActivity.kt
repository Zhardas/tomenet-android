package com.tomenet.compose

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import com.tomenet.compose.data.ProfileStore
import com.tomenet.compose.engine.AndroidPlatformHost
import com.tomenet.compose.engine.TomeNetSession
import com.tomenet.compose.ui.StickyModifiersState
import com.tomenet.compose.ui.TomeNetAppRoot
import com.tomenet.compose.ui.keyboard.ImeController
import com.tomenet.compose.ui.keyboard.ImeInputHost
import kotlin.system.exitProcess

class MainActivity : ComponentActivity() {
    private lateinit var session: TomeNetSession
    private lateinit var profileStore: ProfileStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        profileStore = ProfileStore(applicationContext.filesDir)
        session = TomeNetSession(AndroidPlatformHost(applicationContext))
        session.start()

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                AndroidTomeNetHost(
                    session = session,
                    profileStore = profileStore,
                    onRestartProcess = { restartApplicationProcess() }
                )
            }
        }
    }

    private fun restartApplicationProcess() {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        if (launchIntent != null) {
            startActivity(launchIntent)
        }
        finishAffinity()
        exitProcess(0)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            session.release()
        }
    }
}

@Composable
private fun AndroidTomeNetHost(
    session: TomeNetSession,
    profileStore: ProfileStore,
    onRestartProcess: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val config = LocalConfiguration.current

    val imeController = remember { ImeController() }
    val stickyModifiersState = remember { StickyModifiersState() }

    var pendingExportJson by remember { mutableStateOf<String?>(null) }
    var pendingImportCallback by remember { mutableStateOf<((String) -> Unit)?>(null) }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val json = pendingExportJson
        pendingExportJson = null
        if (uri != null && json != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use {
                    it.write(json.toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(context, "Exported profile", Toast.LENGTH_SHORT).show()
            }.onFailure { Toast.makeText(context, "Export failed: ${it.message}", Toast.LENGTH_LONG).show() }
        }
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val cb = pendingImportCallback
        pendingImportCallback = null
        if (uri != null && cb != null) {
            runCatching {
                val json = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                if (!json.isNullOrBlank()) cb(json)
            }.onFailure { Toast.makeText(context, "Import failed: ${it.message}", Toast.LENGTH_LONG).show() }
        }
    }

    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val imeVisible = imeBottomPx > 0
    val isLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE

    TomeNetAppRoot(
        session = session,
        profileStore = profileStore,
        isLandscape = isLandscape,
        imeVisible = imeVisible,
        stickyModifiersState = stickyModifiersState,
        rootModifier = Modifier.windowInsetsPadding(
            WindowInsets.systemBars.union(WindowInsets.displayCutout).union(WindowInsets.ime)
        ),
        onToggleIme = { imeController.toggleIme(imeVisible) },
        onTapPlaySurface = { imeController.requestFocus() },
        onBeepFeedback = { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) },
        onShowMessage = { msg -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() },
        onExportWorkspaceJson = { json ->
            pendingExportJson = json
            exportJsonLauncher.launch("tomenet_layouts.json")
        },
        onImportWorkspaceJson = { onLoaded ->
            pendingImportCallback = onLoaded
            importJsonLauncher.launch(arrayOf("application/json", "*/*"))
        },
        onExportKeyboardJson = { json ->
            pendingExportJson = json
            exportJsonLauncher.launch("tomenet_keyboard.json")
        },
        onImportKeyboardJson = { onLoaded ->
            pendingImportCallback = onLoaded
            importJsonLauncher.launch(arrayOf("application/json", "*/*"))
        },
        onRestartProcess = onRestartProcess,
        hiddenInputHost = {
            ImeInputHost(
                controller = imeController,
                activeModifiersProvider = { stickyModifiersState.activeTriple() },
                onConsumeOneShotModifiers = { stickyModifiersState.consumeOneShot() },
                onEncodedInput = { session.sendInput(it) }
            )
        }
    )
}
