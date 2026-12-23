package com.tomenet.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.tomenet.compose.data.ProfileStore
import com.tomenet.compose.engine.DesktopKeyEncoder
import com.tomenet.compose.engine.DesktopPlatformHost
import com.tomenet.compose.engine.TomeNetSession
import com.tomenet.compose.ui.StickyModifiersState
import com.tomenet.compose.ui.TomeNetAppRoot
import kotlinx.coroutines.delay
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.io.File
import kotlin.system.exitProcess

fun main(args: Array<String>) = application {
    val platformHost = remember { DesktopPlatformHost() }
    val profileStore = remember { ProfileStore(platformHost.dataDir) }
    val session = remember { TomeNetSession(platformHost) }
    val stickyModifiersState = remember { StickyModifiersState() }

    LaunchedEffect(Unit) {
        session.start(args)
    }

    // Default 3:2 landscape window mirroring TCL NXTPAPER 14 aspect ratio (resize taller to test Portrait layouts)
    val windowState = rememberWindowState(size = DpSize(1440.dp, 960.dp))

    var modalDialogOpen by remember { mutableStateOf(false) }
    var toastMessage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            delay(2500L)
            toastMessage = null
        }
    }

    Window(
        onCloseRequest = {
            session.requestQuit()
            session.release()
            exitApplication()
            exitProcess(0)
        },
        state = windowState,
        title = "TomeNET",
        onPreviewKeyEvent = { keyEvent ->
            if (modalDialogOpen) {
                false
            } else {
                val (sCtrl, sShift, sAlt) = stickyModifiersState.activeTriple()
                val encoded = DesktopKeyEncoder.encodeKeyEvent(
                    event = keyEvent,
                    stickyCtrl = sCtrl,
                    stickyShift = sShift,
                    stickyAlt = sAlt
                )
                if (encoded != null && encoded.bytes.isNotEmpty()) {
                    session.sendInput(encoded)
                    if (sCtrl || sShift || sAlt) {
                        stickyModifiersState.consumeOneShot()
                    }
                    true
                } else {
                    false
                }
            }
        }
    ) {
        LaunchedEffect(window) {
            window.focusTraversalKeysEnabled = false
        }
        MaterialTheme(colorScheme = darkColorScheme()) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isLandscape = maxWidth >= maxHeight

                TomeNetAppRoot(
                    session = session,
                    profileStore = profileStore,
                    isLandscape = isLandscape,
                    imeVisible = false,
                    stickyModifiersState = stickyModifiersState,
                    onToggleIme = {
                        toastMessage = "Physical keyboard is always active on Windows Desktop"
                    },
                    onTapPlaySurface = {},
                    onBeepFeedback = {
                        runCatching { Toolkit.getDefaultToolkit().beep() }
                    },
                    onShowMessage = { msg -> toastMessage = msg },
                    onExportWorkspaceJson = { json ->
                        saveJsonFileDialog("Export TomeNET Layouts", "tomenet_layouts.json", json) {
                            toastMessage = it
                        }
                    },
                    onImportWorkspaceJson = { onLoaded ->
                        openJsonFileDialog("Import TomeNET Layouts", onLoaded) {
                            toastMessage = it
                        }
                    },
                    onExportKeyboardJson = { json ->
                        saveJsonFileDialog("Export TomeNET Keyboard", "tomenet_keyboard.json", json) {
                            toastMessage = it
                        }
                    },
                    onImportKeyboardJson = { onLoaded ->
                        openJsonFileDialog("Import TomeNET Keyboard", onLoaded) {
                            toastMessage = it
                        }
                    },
                    onRestartProcess = {
                        session.release()
                        exitApplication()
                        exitProcess(0)
                    },
                    onModalDialogOpenChanged = { modalDialogOpen = it }
                )

                val msg = toastMessage
                if (msg != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 20.dp)
                            .background(Color(0xE61E293B), RoundedCornerShape(8.dp))
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Text(text = msg, color = Color.White, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

private fun saveJsonFileDialog(
    title: String,
    defaultFileName: String,
    json: String,
    onMessage: (String) -> Unit
) {
    runCatching {
        val dlg = FileDialog(null as Frame?, title, FileDialog.SAVE).apply {
            file = defaultFileName
            isVisible = true
        }
        val dir = dlg.directory
        val file = dlg.file
        if (dir != null && file != null) {
            File(dir, file).writeText(json, Charsets.UTF_8)
            onMessage("Exported $file")
        }
    }.onFailure { onMessage("Export failed: ${it.message}") }
}

private fun openJsonFileDialog(
    title: String,
    onLoaded: (String) -> Unit,
    onMessage: (String) -> Unit
) {
    runCatching {
        val dlg = FileDialog(null as Frame?, title, FileDialog.LOAD).apply {
            isVisible = true
        }
        val dir = dlg.directory
        val file = dlg.file
        if (dir != null && file != null) {
            val content = File(dir, file).readText(Charsets.UTF_8)
            if (content.isNotBlank()) onLoaded(content)
        }
    }.onFailure { onMessage("Import failed: ${it.message}") }
}
