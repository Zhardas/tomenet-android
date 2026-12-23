package com.tomenet.compose.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewQuilt
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardHide
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tomenet.compose.data.KeyboardDisplayMode
import com.tomenet.compose.data.KeyboardProfile
import com.tomenet.compose.data.LayoutSlot
import com.tomenet.compose.data.SubWindowResizeMode
import com.tomenet.compose.data.WindowLayoutProfile
import com.tomenet.compose.data.WorkspaceProfilesBundle
import com.tomenet.compose.engine.TomeNetSession
import kotlin.math.roundToInt

/**
 * Compact, collapsible top control bar providing one-tap access to IME, in-app keyboard mode,
 * Window Edit mode, Keyboard Edit mode, and the Window/Profile manager.
 */
@Composable
fun CompactTopControlBar(
    expanded: Boolean,
    imeVisible: Boolean,
    inkeyMsg: Boolean,
    keyboardMode: KeyboardDisplayMode,
    isWindowEditMode: Boolean,
    isKeyboardEditMode: Boolean,
    currentSlot: LayoutSlot,
    onToggleExpanded: () -> Unit,
    onToggleIme: () -> Unit,
    onCycleKeyboardMode: () -> Unit,
    onToggleWindowEdit: () -> Unit,
    onToggleKeyboardEdit: () -> Unit,
    onOpenWindowManager: () -> Unit
) {
    if (!expanded) {
        // Minimal floating corner tab in Play Mode
        Row(
            modifier = Modifier
                .padding(4.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xAA0F172A))
                .border(1.dp, if (inkeyMsg) Color(0xFFF59E0B) else Color(0xFF334155), RoundedCornerShape(8.dp))
                .padding(horizontal = 6.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Menu,
                contentDescription = "Expand toolbar",
                tint = Color(0xFFE2E8F0),
                modifier = Modifier
                    .size(18.dp)
                    .clickable { onToggleExpanded() }
            )
            Icon(
                imageVector = if (imeVisible) Icons.Default.KeyboardHide else Icons.Default.Keyboard,
                contentDescription = "Toggle system keyboard",
                tint = if (inkeyMsg || imeVisible) Color(0xFFFBBF24) else Color(0xFF94A3B8),
                modifier = Modifier
                    .size(18.dp)
                    .clickable { onToggleIme() }
            )
        }
        return
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0B1120))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BarButton(
            icon = Icons.Default.Menu,
            label = "Hide",
            active = false,
            onClick = onToggleExpanded
        )
        BarButton(
            icon = if (imeVisible) Icons.Default.KeyboardHide else Icons.Default.Keyboard,
            label = if (inkeyMsg) "IME (Chat)" else "Sys KB",
            active = imeVisible || inkeyMsg,
            activeBg = Color(0xFFB45309),
            onClick = onToggleIme
        )
        BarButton(
            icon = Icons.Default.Layers,
            label = when (keyboardMode) {
                KeyboardDisplayMode.DOCKED -> "KB: Docked"
                KeyboardDisplayMode.OVERLAY -> "KB: Overlay"
                KeyboardDisplayMode.HIDDEN -> "KB: Off"
            },
            active = keyboardMode != KeyboardDisplayMode.HIDDEN,
            activeBg = Color(0xFF1D4ED8),
            onClick = onCycleKeyboardMode
        )
        BarButton(
            icon = Icons.AutoMirrored.Filled.ViewQuilt,
            label = if (isWindowEditMode) "Done Win" else "Edit Windows",
            active = isWindowEditMode,
            activeBg = Color(0xFF0284C7),
            onClick = onToggleWindowEdit
        )
        BarButton(
            icon = Icons.Default.Edit,
            label = if (isKeyboardEditMode) "Done Keys" else "Edit Keys",
            active = isKeyboardEditMode,
            activeBg = Color(0xFF15803D),
            onClick = onToggleKeyboardEdit
        )
        BarButton(
            icon = Icons.Default.Settings,
            label = "Windows & Profiles",
            active = false,
            onClick = onOpenWindowManager
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = currentSlot.name.replace('_', ' '),
            color = Color(0xFF64748B),
            fontSize = 10.sp
        )
    }
}

@Composable
private fun BarButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    activeBg: Color = Color(0xFF0284C7),
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (active) activeBg else Color(0xFF1E293B))
            .border(1.dp, if (active) Color(0xFF7DD3FC) else Color(0xFF334155), RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(14.dp))
        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/**
 * Window Manager, Layout Presets, Keyboard Display settings, and JSON Import/Export dialog.
 */
@Composable
fun WindowAndProfileManagerDialog(
    session: TomeNetSession,
    workspaceBundle: WorkspaceProfilesBundle,
    activeSlot: LayoutSlot,
    activeProfile: WindowLayoutProfile,
    keyboardProfile: KeyboardProfile,
    onToggleWindowVisible: (Int, Boolean) -> Unit,
    onToggleSubWindowMode: (Int) -> Unit,
    onToggleBigMap: (Boolean) -> Unit,
    onUpdateWindowProfile: (WindowLayoutProfile) -> Unit,
    onAssignProfileToSlot: (LayoutSlot, String) -> Unit,
    onResetLayouts: () -> Unit,
    onUpdateKeyboardProfile: (KeyboardProfile) -> Unit,
    onResetKeyboard: () -> Unit,
    onExportWorkspaceJson: () -> Unit,
    onImportWorkspaceJson: () -> Unit,
    onExportKeyboardJson: () -> Unit,
    onImportKeyboardJson: () -> Unit,
    onRequestQuitGame: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .padding(vertical = 16.dp),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF0F172A)
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Windows, Layouts & Profiles",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(onClick = onDismiss) { Text("Close") }
                }

                HorizontalDivider(color = Color(0xFF334155))

                // 10 TomeNET Windows Roster
                Text(
                    "TomeNET Windows (Term-0 .. Term-9)",
                    color = Color(0xFF38BDF8),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )

                for (idx in 0..9) {
                    val pane = activeProfile.pane(idx)
                    val snap by session.termFlow(idx).collectAsState()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF1E293B))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Term-$idx: ${snap.title}",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (idx == 0) {
                                    "Main (${snap.cols}x${snap.rows}) — Fixed Grid, Font Scaled"
                                } else {
                                    "${snap.cols}x${snap.rows} — ${if (pane.resizeMode == SubWindowResizeMode.GRID_REFLOW) "Grid Reflow (${pane.reflowFontSizeSp.roundToInt()}sp)" else "Font Scale"}"
                                },
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp
                            )
                        }

                        if (idx == 0) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("BigMap (80x46)", color = Color(0xFFE2E8F0), fontSize = 11.sp)
                                Spacer(Modifier.width(6.dp))
                                Switch(
                                    checked = activeProfile.bigMap,
                                    onCheckedChange = { onToggleBigMap(it) }
                                )
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0xFF334155))
                                        .clickable { onToggleSubWindowMode(idx) }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = if (pane.resizeMode == SubWindowResizeMode.GRID_REFLOW) "Reflow" else "Scale",
                                        color = Color.White,
                                        fontSize = 11.sp
                                    )
                                }
                                Switch(
                                    checked = pane.visible,
                                    onCheckedChange = { onToggleWindowVisible(idx, it) }
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = Color(0xFF334155))

                // Workspace display toggles
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Show Borders in Play Mode", color = Color(0xFFE2E8F0), fontSize = 13.sp)
                    Switch(
                        checked = activeProfile.showBordersInPlayMode,
                        onCheckedChange = {
                            onUpdateWindowProfile(activeProfile.copy(showBordersInPlayMode = it))
                        }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Show Sub-Window Title Bars in Play Mode", color = Color(0xFFE2E8F0), fontSize = 13.sp)
                    Switch(
                        checked = activeProfile.showTitleBarsInPlayMode,
                        onCheckedChange = {
                            onUpdateWindowProfile(activeProfile.copy(showTitleBarsInPlayMode = it))
                        }
                    )
                }

                // Active Slot Preset Switcher
                Text(
                    "Layout Preset for ${activeSlot.name.replace('_', ' ')}",
                    color = Color(0xFF38BDF8),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (p in workspaceBundle.profiles) {
                        val selected = p.id == activeProfile.id
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (selected) Color(0xFF0284C7) else Color(0xFF1E293B))
                                .clickable { onAssignProfileToSlot(activeSlot, p.id) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(p.name, color = Color.White, fontSize = 12.sp)
                        }
                    }
                }

                HorizontalDivider(color = Color(0xFF334155))

                // Keyboard display & overlay opacity
                Text(
                    "In-App Keyboard Settings",
                    color = Color(0xFF38BDF8),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (mode in KeyboardDisplayMode.entries) {
                        val selected = keyboardProfile.displayMode == mode
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (selected) Color(0xFF1D4ED8) else Color(0xFF1E293B))
                                .clickable { onUpdateKeyboardProfile(keyboardProfile.copy(displayMode = mode)) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(mode.name, color = Color.White, fontSize = 12.sp)
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Overlay Opacity (${(keyboardProfile.overlayAlpha * 100).roundToInt()}%)",
                        color = Color(0xFFCBD5E1),
                        fontSize = 12.sp,
                        modifier = Modifier.width(156.dp)
                    )
                    Slider(
                        value = keyboardProfile.overlayAlpha,
                        onValueChange = { onUpdateKeyboardProfile(keyboardProfile.copy(overlayAlpha = it)) },
                        valueRange = 0.25f..1.0f,
                        modifier = Modifier.weight(1f).height(28.dp)
                    )
                }

                HorizontalDivider(color = Color(0xFF334155))

                // Import / Export / Reset
                Text("Profiles Backup & Reset", color = Color(0xFF38BDF8), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    OutlinedButton(onClick = onExportWorkspaceJson) { Text("Export Layouts") }
                    OutlinedButton(onClick = onImportWorkspaceJson) { Text("Import Layouts") }
                    OutlinedButton(onClick = onExportKeyboardJson) { Text("Export Keyboard") }
                    OutlinedButton(onClick = onImportKeyboardJson) { Text("Import Keyboard") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onResetLayouts) { Text("Reset Layouts", color = Color(0xFFFBBF24)) }
                    OutlinedButton(onClick = onResetKeyboard) { Text("Reset Keyboard", color = Color(0xFFFBBF24)) }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = onRequestQuitGame) { Text("Quit Client") }
                }
            }
        }
    }
}

@Composable
fun SessionEndedDialog(
    title: String,
    message: String,
    onRestartProcess: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            Button(onClick = onRestartProcess) {
                Text("Restart TomeNET")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}
