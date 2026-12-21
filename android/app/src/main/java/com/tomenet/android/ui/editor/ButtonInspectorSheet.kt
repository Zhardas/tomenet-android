package com.tomenet.android.ui.editor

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tomenet.android.data.AppKeyAction
import com.tomenet.android.data.KeyActionType
import com.tomenet.android.data.KeyButtonConfig
import com.tomenet.android.data.KeyboardGeometry
import com.tomenet.android.data.KeyboardLayer
import com.tomenet.android.ui.keyboard.KeyButtonVisual
import kotlin.math.roundToInt

private val colorSwatches = listOf(
    0xFF0F172AL, 0xFF1E293BL, 0xFF334155L, 0xFF475569L,
    0xFF27272AL, 0xFF172554L, 0xFF1D4ED8L, 0xFF0284C7L,
    0xFF14532DL, 0xFF16A34AL, 0xFF713F12L, 0xFFD97706L,
    0xFF7F1D1DL, 0xFFDC2626L, 0xFF581C87L, 0xFFF8FAFC
)

private val specialKeyPresets = listOf(
    "ESC", "ENTER", "TAB", "BKSP", "SPACE",
    "UP", "DOWN", "LEFT", "RIGHT",
    "HOME", "END", "PGUP", "PGDN", "INS",
    "F1", "F2", "F3", "F4", "F5", "F6", "F7", "F8", "F9", "F10", "F11", "F12",
    "KP1", "KP2", "KP3", "KP4", "KP5", "KP6", "KP7", "KP8", "KP9"
)

/**
 * Full visual & key-binding inspector dialog for customizing any button in the in-app keyboard.
 */
@Composable
fun ButtonInspectorDialog(
    initialButton: KeyButtonConfig,
    layers: List<KeyboardLayer>,
    onApply: (KeyButtonConfig) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember(initialButton.id) { mutableStateOf(initialButton) }
    var colorTargetTab by remember { mutableIntStateOf(0) } // 0=BG, 1=Pressed, 2=Text, 3=Border

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .padding(vertical = 16.dp),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF0F172A),
            tonalElevation = 8.dp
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
                        text = "Edit Button",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )

                    // Live preview of the button
                    Box(
                        modifier = Modifier
                            .size(
                                width = draft.widthDp.coerceIn(48f, 180f).dp,
                                height = draft.heightDp.coerceIn(36f, 84f).dp
                            )
                    ) {
                        KeyButtonVisual(btn = draft, isPressed = (colorTargetTab == 1))
                    }
                }

                HorizontalDivider(color = Color(0xFF334155))

                // Labels
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draft.label,
                        onValueChange = { draft = draft.copy(label = it) },
                        label = { Text("Label") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = draft.subLabel,
                        onValueChange = { draft = draft.copy(subLabel = it) },
                        label = { Text("Sub-label") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Action Type
                Text("Action Type", color = Color(0xFF94A3B8), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val types = listOf(
                        KeyActionType.KEY_CHAR to "Key Char",
                        KeyActionType.KEY_SPECIAL to "Special Key",
                        KeyActionType.MACRO_SEQUENCE to "Macro",
                        KeyActionType.MODIFIER_STICKY to "Sticky Mod",
                        KeyActionType.DPAD_8WAY to "8-Way Pad",
                        KeyActionType.APP_ACTION to "App Action"
                    )
                    for ((t, name) in types) {
                        val selected = draft.actionType == t
                        SelectableChip(text = name, selected = selected) {
                            val defaultVal = when (t) {
                                KeyActionType.KEY_CHAR -> draft.value.take(1).ifEmpty { "a" }
                                KeyActionType.KEY_SPECIAL -> "ESC"
                                KeyActionType.MACRO_SEQUENCE -> "\\e\\e*t"
                                KeyActionType.MODIFIER_STICKY -> "SHIFT"
                                KeyActionType.DPAD_8WAY -> "."
                                KeyActionType.APP_ACTION -> AppKeyAction.TOGGLE_IME.name
                            }
                            draft = draft.copy(actionType = t, value = defaultVal)
                        }
                    }
                }

                // Action value & quick pickers
                when (draft.actionType) {
                    KeyActionType.KEY_CHAR -> {
                        OutlinedTextField(
                            value = draft.value,
                            onValueChange = { draft = draft.copy(value = it.take(1)) },
                            label = { Text("Character to send (e.g. i, g, *, /, :, ?)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    KeyActionType.KEY_SPECIAL -> {
                        OutlinedTextField(
                            value = draft.value,
                            onValueChange = { draft = draft.copy(value = it) },
                            label = { Text("Special Key Token or 0xKeySym") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            for (preset in specialKeyPresets) {
                                SelectableChip(preset, selected = draft.value.equals(preset, ignoreCase = true)) {
                                    draft = draft.copy(value = preset, label = preset)
                                }
                            }
                        }
                    }
                    KeyActionType.MACRO_SEQUENCE -> {
                        OutlinedTextField(
                            value = draft.value,
                            onValueChange = { draft = draft.copy(value = it) },
                            label = { Text("Macro (supports \\e, \\r, \\t, ^A-^Z, <F1>, <UP>, <S-KP8>)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            for (tok in listOf("\\e", "\\r", "\\t", "^X", "<F1>", "<UP>", "<S-KP8>")) {
                                SelectableChip("+$tok", selected = false) {
                                    draft = draft.copy(value = draft.value + tok)
                                }
                            }
                        }
                    }
                    KeyActionType.MODIFIER_STICKY -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (mod in listOf("SHIFT", "CTRL", "ALT")) {
                                SelectableChip(mod, selected = draft.value.equals(mod, ignoreCase = true)) {
                                    draft = draft.copy(value = mod, label = mod)
                                }
                            }
                        }
                    }
                    KeyActionType.DPAD_8WAY -> {
                        OutlinedTextField(
                            value = draft.value,
                            onValueChange = { draft = draft.copy(value = it.take(1)) },
                            label = { Text("Center tap key (default '.')") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    KeyActionType.APP_ACTION -> {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val items = mutableListOf(
                                AppKeyAction.TOGGLE_IME.name to "Toggle IME",
                                AppKeyAction.TOGGLE_DOCK_OVERLAY.name to "Dock/Overlay",
                                AppKeyAction.OPEN_WINDOWS_MENU.name to "Windows Menu",
                                AppKeyAction.TOGGLE_WINDOW_EDIT.name to "Edit Windows",
                                AppKeyAction.TOGGLE_KB_EDIT.name to "Edit Keys",
                                AppKeyAction.TOGGLE_BIGMAP.name to "Toggle BigMap"
                            )
                            layers.forEach { layer ->
                                items += "${AppKeyAction.SWITCH_LAYER.name}:${layer.id}" to "Layer: ${layer.name}"
                            }
                            for ((code, title) in items) {
                                SelectableChip(title, selected = draft.value == code) {
                                    draft = draft.copy(value = code)
                                }
                            }
                        }
                    }
                }

                // Modifiers & repeat
                if (draft.actionType in listOf(KeyActionType.KEY_CHAR, KeyActionType.KEY_SPECIAL, KeyActionType.DPAD_8WAY)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ModCheckbox("Ctrl", draft.ctrl) { draft = draft.copy(ctrl = it) }
                        ModCheckbox("Shift", draft.shift) { draft = draft.copy(shift = it) }
                        ModCheckbox("Alt", draft.alt) { draft = draft.copy(alt = it) }
                        Spacer(Modifier.weight(1f))
                        Text("Hold Repeat", color = Color(0xFFE2E8F0), fontSize = 12.sp)
                        Switch(checked = draft.repeatOnHold, onCheckedChange = { draft = draft.copy(repeatOnHold = it) })
                    }
                }

                HorizontalDivider(color = Color(0xFF334155))

                // Geometry & Typography sliders
                Text("Size & Visuals", color = Color(0xFF94A3B8), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                LabeledSlider("Width", "${draft.widthDp.roundToInt()} dp", draft.widthDp, KeyboardGeometry.MIN_BUTTON_W_DP..KeyboardGeometry.MAX_BUTTON_W_DP) {
                    draft = draft.copy(widthDp = it)
                }
                LabeledSlider("Height", "${draft.heightDp.roundToInt()} dp", draft.heightDp, KeyboardGeometry.MIN_BUTTON_H_DP..KeyboardGeometry.MAX_BUTTON_H_DP) {
                    draft = draft.copy(heightDp = it)
                }
                LabeledSlider("Font Size", "${draft.style.fontSizeSp.roundToInt()} sp", draft.style.fontSizeSp, 9f..30f) {
                    draft = draft.copy(style = draft.style.copy(fontSizeSp = it))
                }
                LabeledSlider("Corner Radius", "${draft.style.cornerRadiusDp.roundToInt()} dp", draft.style.cornerRadiusDp, 0f..32f) {
                    draft = draft.copy(style = draft.style.copy(cornerRadiusDp = it))
                }
                LabeledSlider("Border Width", "${"%.1f".format(draft.style.borderWidthDp)} dp", draft.style.borderWidthDp, 0f..5f) {
                    draft = draft.copy(style = draft.style.copy(borderWidthDp = it))
                }
                LabeledSlider("Opacity", "${(draft.style.alpha * 100).roundToInt()}%", draft.style.alpha, 0.2f..1f) {
                    draft = draft.copy(style = draft.style.copy(alpha = it))
                }

                // Color target selector + swatches + RGB sliders
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Background", "Pressed", "Text", "Border").forEachIndexed { idx, name ->
                        SelectableChip(name, selected = colorTargetTab == idx) { colorTargetTab = idx }
                    }
                }

                val activeColorArgb = when (colorTargetTab) {
                    0 -> draft.style.bgColorArgb
                    1 -> draft.style.pressedBgColorArgb
                    2 -> draft.style.textColorArgb
                    else -> draft.style.borderColorArgb
                }

                fun updateActiveColor(newArgb: Long) {
                    val s = draft.style
                    draft = draft.copy(
                        style = when (colorTargetTab) {
                            0 -> s.copy(bgColorArgb = newArgb)
                            1 -> s.copy(pressedBgColorArgb = newArgb)
                            2 -> s.copy(textColorArgb = newArgb)
                            else -> s.copy(borderColorArgb = newArgb)
                        }
                    )
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (swatch in colorSwatches) {
                        val selected = (swatch and 0xFFFFFFL) == (activeColorArgb and 0xFFFFFFL)
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(swatch.toInt()))
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) Color(0xFF38BDF8) else Color(0xFF64748B),
                                    shape = CircleShape
                                )
                                .clickable { updateActiveColor(swatch) }
                        )
                    }
                }

                val r = ((activeColorArgb shr 16) and 0xFF).toInt()
                val g = ((activeColorArgb shr 8) and 0xFF).toInt()
                val b = (activeColorArgb and 0xFF).toInt()

                LabeledSlider("Red", "$r", r.toFloat(), 0f..255f) {
                    val nr = it.roundToInt().coerceIn(0, 255)
                    updateActiveColor(0xFF000000L or (nr.toLong() shl 16) or (g.toLong() shl 8) or b.toLong())
                }
                LabeledSlider("Green", "$g", g.toFloat(), 0f..255f) {
                    val ng = it.roundToInt().coerceIn(0, 255)
                    updateActiveColor(0xFF000000L or (r.toLong() shl 16) or (ng.toLong() shl 8) or b.toLong())
                }
                LabeledSlider("Blue", "$b", b.toFloat(), 0f..255f) {
                    val nb = it.roundToInt().coerceIn(0, 255)
                    updateActiveColor(0xFF000000L or (r.toLong() shl 16) or (g.toLong() shl 8) or nb.toLong())
                }

                HorizontalDivider(color = Color(0xFF334155))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    OutlinedButton(onClick = onDelete) {
                        Text("Delete", color = Color(0xFFF87171))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onDismiss) {
                            Text("Cancel", color = Color(0xFFCBD5E1))
                        }
                        Button(onClick = { onApply(draft) }) {
                            Text("Apply")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectableChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) Color(0xFF0284C7) else Color(0xFF1E293B))
            .border(1.dp, if (selected) Color(0xFF7DD3FC) else Color(0xFF475569), RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ModCheckbox(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(label, color = Color(0xFFE2E8F0), fontSize = 12.sp)
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Color(0xFFCBD5E1), fontSize = 12.sp, modifier = Modifier.width(92.dp))
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.weight(1f).height(28.dp)
        )
        Text(valueText, color = Color(0xFF94A3B8), fontSize = 11.sp, modifier = Modifier.width(52.dp))
    }
}
