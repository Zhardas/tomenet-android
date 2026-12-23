package com.tomenet.compose.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.tomenet.compose.data.AppKeyAction
import com.tomenet.compose.data.DefaultKeyboardProfiles
import com.tomenet.compose.data.DefaultWindowLayouts
import com.tomenet.compose.data.KeyButtonConfig
import com.tomenet.compose.data.KeyboardDisplayMode
import com.tomenet.compose.data.KeyboardProfile
import com.tomenet.compose.data.ProfileSerializer
import com.tomenet.compose.data.ProfileStore
import com.tomenet.compose.data.SubWindowResizeMode
import com.tomenet.compose.data.WindowLayoutProfile
import com.tomenet.compose.data.WorkspaceGeometry
import com.tomenet.compose.data.WorkspaceProfilesBundle
import com.tomenet.compose.engine.SessionStatus
import com.tomenet.compose.engine.TomeNetSession
import com.tomenet.compose.ui.editor.ButtonInspectorDialog
import com.tomenet.compose.ui.keyboard.CustomKeyboardHost
import com.tomenet.compose.ui.keyboard.StickyModifiers
import com.tomenet.compose.ui.settings.CompactTopControlBar
import com.tomenet.compose.ui.settings.SessionEndedDialog
import com.tomenet.compose.ui.settings.WindowAndProfileManagerDialog
import com.tomenet.compose.ui.workspace.WorkspaceContainer

class StickyModifiersState {
    var value by mutableStateOf(StickyModifiers())

    fun activeTriple(): Triple<Boolean, Boolean, Boolean> =
        Triple(value.isCtrlActive, value.isShiftActive, value.isAltActive)

    fun toggle(modifierName: String) {
        value = value.toggle(modifierName)
    }

    fun consumeOneShot() {
        value = value.consumeOneShot()
    }
}

/**
 * Shared root UI compiled identically into both the Android APK and Windows Desktop JVM app.
 */
@Composable
fun TomeNetAppRoot(
    session: TomeNetSession,
    profileStore: ProfileStore,
    isLandscape: Boolean,
    imeVisible: Boolean,
    stickyModifiersState: StickyModifiersState = remember { StickyModifiersState() },
    rootModifier: Modifier = Modifier,
    onToggleIme: () -> Unit,
    onTapPlaySurface: () -> Unit,
    onBeepFeedback: () -> Unit,
    onShowMessage: (String) -> Unit,
    onExportWorkspaceJson: (json: String) -> Unit,
    onImportWorkspaceJson: (onLoaded: (String) -> Unit) -> Unit,
    onExportKeyboardJson: (json: String) -> Unit,
    onImportKeyboardJson: (onLoaded: (String) -> Unit) -> Unit,
    onRestartProcess: () -> Unit,
    onModalDialogOpenChanged: (Boolean) -> Unit = {},
    hiddenInputHost: @Composable () -> Unit = {}
) {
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
    var showExitDialog by remember { mutableStateOf(true) }

    val modalOpen = inspectorButton != null || showWindowManager ||
        (showExitDialog && (sessionStatus is SessionStatus.Exited || sessionStatus is SessionStatus.Error))
    LaunchedEffect(modalOpen) {
        onModalDialogOpenChanged(modalOpen)
    }

    LaunchedEffect(beepCounter) {
        if (beepCounter > 0L) {
            onBeepFeedback()
        }
    }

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

    fun commitWorkspaceBundle(next: WorkspaceProfilesBundle) {
        workspaceBundle = next
        profileStore.saveWorkspace(next)
    }

    fun commitKeyboardProfile(updated: KeyboardProfile) {
        keyboardProfile = updated
        profileStore.saveKeyboard(updated)
    }

    fun handleAppAction(action: AppKeyAction, arg: String?) {
        when (action) {
            AppKeyAction.TOGGLE_IME -> onToggleIme()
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

    Box(
        modifier = rootModifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        hiddenInputHost()

        Column(modifier = Modifier.fillMaxSize()) {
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
                    onToggleIme = onToggleIme,
                    onCycleKeyboardMode = { handleAppAction(AppKeyAction.TOGGLE_DOCK_OVERLAY, null) },
                    onToggleWindowEdit = { handleAppAction(AppKeyAction.TOGGLE_WINDOW_EDIT, null) },
                    onToggleKeyboardEdit = { handleAppAction(AppKeyAction.TOGGLE_KB_EDIT, null) },
                    onOpenWindowManager = { showWindowManager = true }
                )
            }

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
                    onTapPlaySurface = onTapPlaySurface,
                    modifier = Modifier.fillMaxSize()
                )

                if (keyboardProfile.displayMode == KeyboardDisplayMode.OVERLAY && !imeVisible) {
                    CustomKeyboardHost(
                        profile = keyboardProfile,
                        isEditMode = isKeyboardEditMode,
                        selectedButtonId = selectedButtonId,
                        stickyModifiers = stickyModifiersState.value,
                        onSelectButton = { selectedButtonId = it },
                        onOpenInspector = { inspectorButton = it },
                        onUpdateProfile = { commitKeyboardProfile(it) },
                        onToggleModifier = { stickyModifiersState.toggle(it) },
                        onConsumeOneShotModifiers = { stickyModifiersState.consumeOneShot() },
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
                            onToggleIme = onToggleIme,
                            onCycleKeyboardMode = { handleAppAction(AppKeyAction.TOGGLE_DOCK_OVERLAY, null) },
                            onToggleWindowEdit = { handleAppAction(AppKeyAction.TOGGLE_WINDOW_EDIT, null) },
                            onToggleKeyboardEdit = { handleAppAction(AppKeyAction.TOGGLE_KB_EDIT, null) },
                            onOpenWindowManager = { showWindowManager = true }
                        )
                    }
                }
            }

            if (keyboardProfile.displayMode == KeyboardDisplayMode.DOCKED && !imeVisible) {
                CustomKeyboardHost(
                    profile = keyboardProfile,
                    isEditMode = isKeyboardEditMode,
                    selectedButtonId = selectedButtonId,
                    stickyModifiers = stickyModifiersState.value,
                    onSelectButton = { selectedButtonId = it },
                    onOpenInspector = { inspectorButton = it },
                    onUpdateProfile = { commitKeyboardProfile(it) },
                    onToggleModifier = { stickyModifiersState.toggle(it) },
                    onConsumeOneShotModifiers = { stickyModifiersState.consumeOneShot() },
                    onSendInput = { session.sendInput(it) },
                    onAppAction = { action, arg -> handleAppAction(action, arg) },
                    onExitEditMode = {
                        isKeyboardEditMode = false
                        selectedButtonId = null
                    }
                )
            }
        }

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
                commitWorkspaceBundle(next)
            },
            onResetLayouts = {
                commitWorkspaceBundle(DefaultWindowLayouts.defaultBundle())
                onShowMessage("Window layouts reset to defaults")
            },
            onUpdateKeyboardProfile = { commitKeyboardProfile(it) },
            onResetKeyboard = {
                commitKeyboardProfile(DefaultKeyboardProfiles.defaultProfile())
                selectedButtonId = null
                onShowMessage("Keyboard reset to default")
            },
            onExportWorkspaceJson = {
                onExportWorkspaceJson(ProfileSerializer.workspaceToJson(workspaceBundle))
            },
            onImportWorkspaceJson = {
                onImportWorkspaceJson { json ->
                    runCatching {
                        val loaded = ProfileSerializer.workspaceFromJson(json)
                        commitWorkspaceBundle(loaded)
                        onShowMessage("Imported window layouts")
                    }.onFailure { onShowMessage("Import failed: ${it.message}") }
                }
            },
            onExportKeyboardJson = {
                onExportKeyboardJson(ProfileSerializer.keyboardToJson(keyboardProfile))
            },
            onImportKeyboardJson = {
                onImportKeyboardJson { json ->
                    runCatching {
                        val loaded = ProfileSerializer.keyboardFromJson(json)
                        commitKeyboardProfile(loaded)
                        onShowMessage("Imported keyboard profile")
                    }.onFailure { onShowMessage("Import failed: ${it.message}") }
                }
            },
            onRequestQuitGame = {
                showWindowManager = false
                session.requestQuit()
            },
            onDismiss = { showWindowManager = false }
        )
    }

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
