package com.tomenet.android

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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.tomenet.android.data.AppKeyAction
import com.tomenet.android.data.DefaultKeyboardProfiles
import com.tomenet.android.data.DefaultWindowLayouts
import com.tomenet.android.data.KeyButtonConfig
import com.tomenet.android.data.KeyboardDisplayMode
import com.tomenet.android.data.ProfileSerializer
import com.tomenet.android.data.ProfileStore
import com.tomenet.android.data.SubWindowResizeMode
import com.tomenet.android.data.WindowLayoutProfile
import com.tomenet.android.data.WorkspaceGeometry
import com.tomenet.android.engine.SessionStatus
import com.tomenet.android.engine.TomeNetSession
import com.tomenet.android.ui.editor.ButtonInspectorDialog
import com.tomenet.android.ui.keyboard.CustomKeyboardHost
import com.tomenet.android.ui.keyboard.ImeController
import com.tomenet.android.ui.keyboard.ImeInputHost
import com.tomenet.android.ui.keyboard.StickyModifiers
import com.tomenet.android.ui.settings.CompactTopControlBar
import com.tomenet.android.ui.settings.SessionEndedDialog
import com.tomenet.android.ui.settings.WindowAndProfileManagerDialog
import com.tomenet.android.ui.workspace.WorkspaceContainer
import kotlin.system.exitProcess

class MainActivity : ComponentActivity() {
    private lateinit var session: TomeNetSession
    private lateinit var profileStore: ProfileStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        profileStore = ProfileStore(applicationContext)
        session = TomeNetSession(applicationContext)
        session.start()

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                TomeNetAppRoot(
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
private fun TomeNetAppRoot(
    session: TomeNetSession,
    profileStore: ProfileStore,
    onRestartProcess: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val config = LocalConfiguration.current

    val sessionStatus by session.status.collectAsState()
    val inkeyMsg by session.inkeyMsg.collectAsState()
    val beepCounter by session.beepCounter.collectAsState()

    var workspaceBundle by remember { mutableStateOf(profileStore.loadWorkspace()) }
    var keyboardProfile by remember { mutableStateOf(profileStore.loadKeyboard()) }

    var toolbarExpanded by remember { mutableStateOf(true) }
    var isWindowEditMode by remember { mutableStateOf(false) }
    var isKeyboardEditMode by remember { mutableStateOf(false) }
    var selectedTermIdx by remember { mutableStateOf(0) }
    var selectedButtonId by remember { mutableStateOf<String?>(null) }
    var inspectorButton by remember { mutableStateOf<KeyButtonConfig?>(null) }
    var showWindowManager by remember { mutableStateOf(false) }
    var stickyModifiers by remember { mutableStateOf(StickyModifiers()) }
    var showExitDialog by remember { mutableStateOf(true) }

    val imeController = remember { ImeController() }

    // Haptic tick on in-game beep
    LaunchedEffect(beepCounter) {
        if (beepCounter > 0L) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    // Detect IME height via WindowInsets
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val imeVisible = imeBottomPx > 0
    val isLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE

    val keyboardOccupyingSpace = imeVisible || (keyboardProfile.displayMode == KeyboardDisplayMode.DOCKED)
    val activeSlot = WorkspaceGeometry.selectLayoutSlot(
        isLandscape = isLandscape,
        keyboardOccupyingSpace = keyboardOccupyingSpace
    )
    val activeWindowProfile = workspaceBundle.profileForSlot(activeSlot)

    // Sync initial & slot-changed sub-window visibility and big_map to native client once running
    LaunchedEffect(sessionStatus, activeWindowProfile.id) {
        if (sessionStatus is SessionStatus.Running) {
            for (idx in 1..9) {
                session.setTermVisible(idx, activeWindowProfile.pane(idx).visible)
            }
            session.setBigMap(activeWindowProfile.bigMap)
        }
    }

    fun commitWorkspaceProfile(updated: WindowLayoutProfile) {
        val next = workspaceBundle.updateProfile(updated)
        workspaceBundle = next
        profileStore.saveWorkspace(next)
    }

    fun commitKeyboardProfile(updated: com.tomenet.android.data.KeyboardProfile) {
        keyboardProfile = updated
        profileStore.saveKeyboard(updated)
    }

    // SAF Import / Export launchers
    val exportWorkspaceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use {
                    it.write(ProfileSerializer.workspaceToJson(workspaceBundle).toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(context, "Exported window layouts", Toast.LENGTH_SHORT).show()
            }.onFailure { Toast.makeText(context, "Export failed: ${it.message}", Toast.LENGTH_LONG).show() }
        }
    }

    val importWorkspaceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val json = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                if (!json.isNullOrBlank()) {
                    val loaded = ProfileSerializer.workspaceFromJson(json)
                    workspaceBundle = loaded
                    profileStore.saveWorkspace(loaded)
                    Toast.makeText(context, "Imported window layouts", Toast.LENGTH_SHORT).show()
                }
            }.onFailure { Toast.makeText(context, "Import failed: ${it.message}", Toast.LENGTH_LONG).show() }
        }
    }

    val exportKeyboardLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use {
                    it.write(ProfileSerializer.keyboardToJson(keyboardProfile).toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(context, "Exported keyboard profile", Toast.LENGTH_SHORT).show()
            }.onFailure { Toast.makeText(context, "Export failed: ${it.message}", Toast.LENGTH_LONG).show() }
        }
    }

    val importKeyboardLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val json = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                if (!json.isNullOrBlank()) {
                    val loaded = ProfileSerializer.keyboardFromJson(json)
                    commitKeyboardProfile(loaded)
                    Toast.makeText(context, "Imported keyboard profile", Toast.LENGTH_SHORT).show()
                }
            }.onFailure { Toast.makeText(context, "Import failed: ${it.message}", Toast.LENGTH_LONG).show() }
        }
    }

    fun handleAppAction(action: AppKeyAction, arg: String?) {
        when (action) {
            AppKeyAction.TOGGLE_IME -> imeController.toggleIme(imeVisible)
            AppKeyAction.SWITCH_LAYER -> {
                if (!arg.isNullOrBlank() && keyboardProfile.layers.any { it.id == arg }) {
                    commitKeyboardProfile(keyboardProfile.copy(activeLayerId = arg))
                }
            }
            AppKeyAction.TOGGLE_WINDOW_EDIT -> {
                isWindowEditMode = !isWindowEditMode
                if (isWindowEditMode) isKeyboardEditMode = false
            }
            AppKeyAction.TOGGLE_KB_EDIT -> {
                isKeyboardEditMode = !isKeyboardEditMode
                if (isKeyboardEditMode) {
                    isWindowEditMode = false
                    if (keyboardProfile.displayMode == KeyboardDisplayMode.HIDDEN) {
                        commitKeyboardProfile(keyboardProfile.copy(displayMode = KeyboardDisplayMode.DOCKED))
                    }
                }
            }
            AppKeyAction.OPEN_WINDOWS_MENU -> showWindowManager = true
            AppKeyAction.TOGGLE_DOCK_OVERLAY -> {
                val nextMode = when (keyboardProfile.displayMode) {
                    KeyboardDisplayMode.DOCKED -> KeyboardDisplayMode.OVERLAY
                    KeyboardDisplayMode.OVERLAY -> KeyboardDisplayMode.HIDDEN
                    KeyboardDisplayMode.HIDDEN -> KeyboardDisplayMode.DOCKED
                }
                commitKeyboardProfile(keyboardProfile.copy(displayMode = nextMode))
            }
            AppKeyAction.TOGGLE_BIGMAP -> {
                val nextBig = !activeWindowProfile.bigMap
                commitWorkspaceProfile(activeWindowProfile.copy(bigMap = nextBig))
                session.setBigMap(nextBig)
            }
        }
    }

    // Root container handles Android 16 edge-to-edge system bars, cutouts, AND IME inset!
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).union(WindowInsets.ime))
    ) {
        // Hidden focusable IME & physical hardware keyboard bridge
        ImeInputHost(
            controller = imeController,
            activeModifiersProvider = {
                Triple(stickyModifiers.isCtrlActive, stickyModifiers.isShiftActive, stickyModifiers.isAltActive)
            },
            onConsumeOneShotModifiers = {
                stickyModifiers = stickyModifiers.consumeOneShot()
            },
            onEncodedInput = { session.sendInput(it) }
        )

        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar (when expanded, reserves its own thin strip; when collapsed, floats in corner below)
            if (toolbarExpanded) {
                CompactTopControlBar(
                    expanded = true,
                    imeVisible = imeVisible,
                    inkeyMsg = inkeyMsg,
                    keyboardMode = keyboardProfile.displayMode,
                    isWindowEditMode = isWindowEditMode,
                    isKeyboardEditMode = isKeyboardEditMode,
                    currentSlot = activeSlot,
                    onToggleExpanded = { toolbarExpanded = false },
                    onToggleIme = { imeController.toggleIme(imeVisible) },
                    onCycleKeyboardMode = { handleAppAction(AppKeyAction.TOGGLE_DOCK_OVERLAY, null) },
                    onToggleWindowEdit = { handleAppAction(AppKeyAction.TOGGLE_WINDOW_EDIT, null) },
                    onToggleKeyboardEdit = { handleAppAction(AppKeyAction.TOGGLE_KB_EDIT, null) },
                    onOpenWindowManager = { showWindowManager = true }
                )
            }

            // Multi-window workspace area (automatically shrinks above docked keyboard or system IME!)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                WorkspaceContainer(
                    session = session,
                    profile = activeWindowProfile,
                    isEditMode = isWindowEditMode,
                    selectedTermIdx = selectedTermIdx,
                    onSelectTerm = { selectedTermIdx = it },
                    onUpdatePane = { pane -> commitWorkspaceProfile(activeWindowProfile.withUpdatedPane(pane)) },
                    onBringToFront = { idx ->
                        commitWorkspaceProfile(WorkspaceGeometry.bringToFront(activeWindowProfile, idx))
                    },
                    onHideSubWindow = { idx ->
                        if (idx > 0) {
                            val updated = activeWindowProfile.pane(idx).copy(visible = false)
                            commitWorkspaceProfile(activeWindowProfile.withUpdatedPane(updated))
                            session.setTermVisible(idx, false)
                        }
                    },
                    onToggleBigMap = { handleAppAction(AppKeyAction.TOGGLE_BIGMAP, null) },
                    onTapPlaySurface = { imeController.requestFocus() },
                    modifier = Modifier.fillMaxSize()
                )

                // Translucent Overlay Keyboard (when user chooses OVERLAY mode & system IME is closed)
                if (keyboardProfile.displayMode == KeyboardDisplayMode.OVERLAY && !imeVisible) {
                    CustomKeyboardHost(
                        profile = keyboardProfile,
                        isEditMode = isKeyboardEditMode,
                        selectedButtonId = selectedButtonId,
                        stickyModifiers = stickyModifiers,
                        onSelectButton = { selectedButtonId = it },
                        onOpenInspector = { inspectorButton = it },
                        onUpdateProfile = { commitKeyboardProfile(it) },
                        onToggleModifier = { stickyModifiers = stickyModifiers.toggle(it) },
                        onConsumeOneShotModifiers = { stickyModifiers = stickyModifiers.consumeOneShot() },
                        onSendInput = { session.sendInput(it) },
                        onAppAction = { action, arg -> handleAppAction(action, arg) },
                        onExitEditMode = {
                            isKeyboardEditMode = false
                            selectedButtonId = null
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(50f)
                    )
                }

                // Collapsed floating corner bar
                if (!toolbarExpanded) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .zIndex(80f)
                    ) {
                        CompactTopControlBar(
                            expanded = false,
                            imeVisible = imeVisible,
                            inkeyMsg = inkeyMsg,
                            keyboardMode = keyboardProfile.displayMode,
                            isWindowEditMode = isWindowEditMode,
                            isKeyboardEditMode = isKeyboardEditMode,
                            currentSlot = activeSlot,
                            onToggleExpanded = { toolbarExpanded = true },
                            onToggleIme = { imeController.toggleIme(imeVisible) },
                            onCycleKeyboardMode = { handleAppAction(AppKeyAction.TOGGLE_DOCK_OVERLAY, null) },
                            onToggleWindowEdit = { handleAppAction(AppKeyAction.TOGGLE_WINDOW_EDIT, null) },
                            onToggleKeyboardEdit = { handleAppAction(AppKeyAction.TOGGLE_KB_EDIT, null) },
                            onOpenWindowManager = { showWindowManager = true }
                        )
                    }
                }
            }

            // Resizable Docked In-App Keyboard (reserves dedicated room below the workspace; hidden while system IME is up)
            if (keyboardProfile.displayMode == KeyboardDisplayMode.DOCKED && !imeVisible) {
                CustomKeyboardHost(
                    profile = keyboardProfile,
                    isEditMode = isKeyboardEditMode,
                    selectedButtonId = selectedButtonId,
                    stickyModifiers = stickyModifiers,
                    onSelectButton = { selectedButtonId = it },
                    onOpenInspector = { inspectorButton = it },
                    onUpdateProfile = { commitKeyboardProfile(it) },
                    onToggleModifier = { stickyModifiers = stickyModifiers.toggle(it) },
                    onConsumeOneShotModifiers = { stickyModifiers = stickyModifiers.consumeOneShot() },
                    onSendInput = { session.sendInput(it) },
                    onAppAction = { action, arg -> handleAppAction(action, arg) },
                    onExitEditMode = {
                        isKeyboardEditMode = false
                        selectedButtonId = null
                    }
                )
            }
        }

        // Loading overlay during initial asset extraction
        if (sessionStatus is SessionStatus.ExtractingAssets) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xDD000000)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color(0xFF38BDF8))
                    Text(
                        text = "Preparing TomeNET assets...",
                        color = Color.White,
                        fontSize = 15.sp,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
            }
        }
    }

    // Visual Button Editor Dialog
    val editingBtn = inspectorButton
    if (editingBtn != null) {
        ButtonInspectorDialog(
            initialButton = editingBtn,
            layers = keyboardProfile.layers,
            onApply = { updated ->
                commitKeyboardProfile(keyboardProfile.updateCurrentLayer { layer ->
                    layer.copy(buttons = layer.buttons.map { if (it.id == updated.id) updated else it })
                })
                inspectorButton = null
            },
            onDelete = {
                commitKeyboardProfile(keyboardProfile.updateCurrentLayer { layer ->
                    layer.copy(buttons = layer.buttons.filterNot { it.id == editingBtn.id })
                })
                selectedButtonId = null
                inspectorButton = null
            },
            onDismiss = { inspectorButton = null }
        )
    }

    // Window Manager & Profiles Dialog
    if (showWindowManager) {
        WindowAndProfileManagerDialog(
            session = session,
            workspaceBundle = workspaceBundle,
            activeSlot = activeSlot,
            activeProfile = activeWindowProfile,
            keyboardProfile = keyboardProfile,
            onToggleWindowVisible = { idx, visible ->
                val updated = activeWindowProfile.pane(idx).copy(visible = visible)
                commitWorkspaceProfile(activeWindowProfile.withUpdatedPane(updated))
                session.setTermVisible(idx, visible)
            },
            onToggleSubWindowMode = { idx ->
                val pane = activeWindowProfile.pane(idx)
                val nextMode = if (pane.resizeMode == SubWindowResizeMode.GRID_REFLOW) {
                    SubWindowResizeMode.FONT_SCALE
                } else {
                    SubWindowResizeMode.GRID_REFLOW
                }
                commitWorkspaceProfile(activeWindowProfile.withUpdatedPane(pane.copy(resizeMode = nextMode)))
            },
            onToggleBigMap = { enabled ->
                commitWorkspaceProfile(activeWindowProfile.copy(bigMap = enabled))
                session.setBigMap(enabled)
            },
            onUpdateWindowProfile = { commitWorkspaceProfile(it) },
            onAssignProfileToSlot = { slot, id ->
                val next = workspaceBundle.copy(slotAssignments = workspaceBundle.slotAssignments + (slot to id))
                workspaceBundle = next
                profileStore.saveWorkspace(next)
            },
            onResetLayouts = {
                val defaults = DefaultWindowLayouts.defaultBundle()
                workspaceBundle = defaults
                profileStore.saveWorkspace(defaults)
                Toast.makeText(context, "Window layouts reset to defaults", Toast.LENGTH_SHORT).show()
            },
            onUpdateKeyboardProfile = { commitKeyboardProfile(it) },
            onResetKeyboard = {
                commitKeyboardProfile(DefaultKeyboardProfiles.defaultProfile())
                selectedButtonId = null
                Toast.makeText(context, "Keyboard reset to default", Toast.LENGTH_SHORT).show()
            },
            onExportWorkspaceJson = { exportWorkspaceLauncher.launch("tomenet_layouts.json") },
            onImportWorkspaceJson = { importWorkspaceLauncher.launch(arrayOf("application/json", "*/*")) },
            onExportKeyboardJson = { exportKeyboardLauncher.launch("tomenet_keyboard.json") },
            onImportKeyboardJson = { importKeyboardLauncher.launch(arrayOf("application/json", "*/*")) },
            onRequestQuitGame = {
                showWindowManager = false
                session.requestQuit()
            },
            onDismiss = { showWindowManager = false }
        )
    }

    // Disconnected / Exited Dialog
    if (showExitDialog) {
        when (val st = sessionStatus) {
            is SessionStatus.Exited -> {
                SessionEndedDialog(
                    title = "TomeNET Client Exited",
                    message = "The TomeNET client closed (exit code ${st.code}). Restart to connect again.",
                    onRestartProcess = onRestartProcess,
                    onDismiss = { showExitDialog = false }
                )
            }
            is SessionStatus.Error -> {
                SessionEndedDialog(
                    title = "Startup Error",
                    message = st.message,
                    onRestartProcess = onRestartProcess,
                    onDismiss = { showExitDialog = false }
                )
            }
            else -> Unit
        }
    }
}
