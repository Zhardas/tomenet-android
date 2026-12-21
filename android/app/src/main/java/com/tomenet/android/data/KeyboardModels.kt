package com.tomenet.android.data

import java.util.UUID
import kotlin.math.max
import kotlin.math.round

enum class KeyboardDisplayMode {
    DOCKED,
    OVERLAY,
    HIDDEN
}

enum class KeyActionType {
    KEY_CHAR,
    KEY_SPECIAL,
    MACRO_SEQUENCE,
    MODIFIER_STICKY,
    DPAD_8WAY,
    APP_ACTION
}

enum class AppKeyAction {
    TOGGLE_IME,
    SWITCH_LAYER,
    TOGGLE_WINDOW_EDIT,
    TOGGLE_KB_EDIT,
    OPEN_WINDOWS_MENU,
    TOGGLE_DOCK_OVERLAY,
    TOGGLE_BIGMAP
}

data class KeyButtonStyle(
    val fontSizeSp: Float = 15f,
    val textColorArgb: Long = 0xFFF1F5F9L,
    val bgColorArgb: Long = 0xFF1E293BL,
    val pressedBgColorArgb: Long = 0xFF3B82F6L,
    val borderColorArgb: Long = 0xFF475569L,
    val borderWidthDp: Float = 1.2f,
    val cornerRadiusDp: Float = 8f,
    val alpha: Float = 0.94f
)

data class KeyButtonConfig(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val subLabel: String = "",
    val xDp: Float,
    val yDp: Float,
    val widthDp: Float,
    val heightDp: Float,
    val zIndex: Int = 0,
    val actionType: KeyActionType,
    /**
     * Action payload:
     * - KEY_CHAR: single character (e.g. "i", "g", ".")
     * - KEY_SPECIAL: token (e.g. "ESC", "ENTER", "TAB", "BKSP", "SPACE", "UP", "F1", "KP8")
     * - MACRO_SEQUENCE: escape sequence (e.g. "\e\e*t", "\e\em1a")
     * - MODIFIER_STICKY: "CTRL", "SHIFT", or "ALT"
     * - DPAD_8WAY: optional center key (default ".")
     * - APP_ACTION: AppKeyAction name, or "SWITCH_LAYER:<layerId>"
     */
    val value: String,
    val ctrl: Boolean = false,
    val shift: Boolean = false,
    val alt: Boolean = false,
    val repeatOnHold: Boolean = false,
    val style: KeyButtonStyle = KeyButtonStyle()
)

data class KeyboardLayer(
    val id: String,
    val name: String,
    val buttons: List<KeyButtonConfig>
)

data class KeyboardProfile(
    val id: String,
    val name: String,
    val displayMode: KeyboardDisplayMode = KeyboardDisplayMode.DOCKED,
    val dockHeightDp: Float = 248f,
    val overlayAlpha: Float = 0.72f,
    val snapGridDp: Float = 4f,
    val activeLayerId: String,
    val layers: List<KeyboardLayer>
) {
    fun currentLayer(): KeyboardLayer =
        layers.firstOrNull { it.id == activeLayerId } ?: layers.first()

    fun updateCurrentLayer(transform: (KeyboardLayer) -> KeyboardLayer): KeyboardProfile {
        val targetId = currentLayer().id
        return copy(layers = layers.map { if (it.id == targetId) transform(it) else it })
    }
}

object KeyboardGeometry {
    const val MIN_BUTTON_W_DP = 32f
    const val MIN_BUTTON_H_DP = 28f
    const val MAX_BUTTON_W_DP = 320f
    const val MAX_BUTTON_H_DP = 280f

    fun clampAndSnapButton(
        btn: KeyButtonConfig,
        canvasWidthDp: Float,
        canvasHeightDp: Float,
        snapGridDp: Float
    ): KeyButtonConfig {
        fun snap(v: Float): Float =
            if (snapGridDp > 0f) round(v / snapGridDp) * snapGridDp else v

        val maxW = max(MIN_BUTTON_W_DP, minOf(MAX_BUTTON_W_DP, canvasWidthDp))
        val maxH = max(MIN_BUTTON_H_DP, minOf(MAX_BUTTON_H_DP, canvasHeightDp))
        val w = snap(btn.widthDp).coerceIn(MIN_BUTTON_W_DP, maxW)
        val h = snap(btn.heightDp).coerceIn(MIN_BUTTON_H_DP, maxH)
        val x = snap(btn.xDp).coerceIn(0f, max(0f, canvasWidthDp - w))
        val y = snap(btn.yDp).coerceIn(0f, max(0f, canvasHeightDp - h))
        return btn.copy(xDp = x, yDp = y, widthDp = w, heightDp = h)
    }
}

/**
 * Ergonomic starter customizable keyboard tailored for the TCL NXTPAPER 14 tablet.
 * Every button can be moved, resized, recolored, edited, duplicated, or deleted in the editor.
 */
object DefaultKeyboardProfiles {
    private val styleAction = KeyButtonStyle(
        fontSizeSp = 15f,
        textColorArgb = 0xFFF8FAFC,
        bgColorArgb = 0xFF1E293B,
        pressedBgColorArgb = 0xFF2563EB,
        borderColorArgb = 0xFF475569
    )

    private val styleSpecial = KeyButtonStyle(
        fontSizeSp = 13f,
        textColorArgb = 0xFFFDE68A,
        bgColorArgb = 0xFF27272A,
        pressedBgColorArgb = 0xFFD97706,
        borderColorArgb = 0xFF52525B
    )

    private val styleModifier = KeyButtonStyle(
        fontSizeSp = 13f,
        textColorArgb = 0xFF93C5FD,
        bgColorArgb = 0xFF172554,
        pressedBgColorArgb = 0xFF1D4ED8,
        borderColorArgb = 0xFF3B82F6
    )

    private val styleApp = KeyButtonStyle(
        fontSizeSp = 12f,
        textColorArgb = 0xFF86EFAC,
        bgColorArgb = 0xFF14532D,
        pressedBgColorArgb = 0xFF16A34A,
        borderColorArgb = 0xFF22C55E
    )

    private val styleDpad = KeyButtonStyle(
        fontSizeSp = 14f,
        textColorArgb = 0xFFE2E8F0,
        bgColorArgb = 0xFF0F172A,
        pressedBgColorArgb = 0xFF0284C7,
        borderColorArgb = 0xFF38BDF8,
        borderWidthDp = 1.5f,
        cornerRadiusDp = 16f
    )

    fun defaultProfile(): KeyboardProfile {
        val playLayer = KeyboardLayer(
            id = "layer_play",
            name = "Play",
            buttons = buildPlayLayerButtons()
        )
        val fnLayer = KeyboardLayer(
            id = "layer_fn",
            name = "F-Keys & Macros",
            buttons = buildFnLayerButtons()
        )
        val utilityLayer = KeyboardLayer(
            id = "layer_util",
            name = "Utility",
            buttons = buildUtilityLayerButtons()
        )
        return KeyboardProfile(
            id = "default_nxtpaper14",
            name = "TomeNET Tablet Default",
            displayMode = KeyboardDisplayMode.DOCKED,
            dockHeightDp = 240f,
            overlayAlpha = 0.75f,
            snapGridDp = 4f,
            activeLayerId = playLayer.id,
            layers = listOf(playLayer, fnLayer, utilityLayer)
        )
    }

    private fun buildPlayLayerButtons(): List<KeyButtonConfig> {
        val list = mutableListOf<KeyButtonConfig>()
        var z = 0

        // Left side: 8-way Roguelike D-Pad + Wait (.)
        list += KeyButtonConfig(
            id = "btn_dpad",
            label = "8-WAY",
            subLabel = "Shift=Run",
            xDp = 12f,
            yDp = 12f,
            widthDp = 188f,
            heightDp = 188f,
            zIndex = z++,
            actionType = KeyActionType.DPAD_8WAY,
            value = ".",
            repeatOnHold = true,
            style = styleDpad
        )

        // Modifiers & core control column next to D-pad
        val modX = 212f
        list += KeyButtonConfig("btn_esc", "ESC", "", modX, 12f, 68f, 44f, z++, KeyActionType.KEY_SPECIAL, "ESC", style = styleSpecial)
        list += KeyButtonConfig("btn_shift", "SHIFT", "Run", modX, 62f, 68f, 44f, z++, KeyActionType.MODIFIER_STICKY, "SHIFT", style = styleModifier)
        list += KeyButtonConfig("btn_ctrl", "CTRL", "", modX, 112f, 68f, 44f, z++, KeyActionType.MODIFIER_STICKY, "CTRL", style = styleModifier)
        list += KeyButtonConfig("btn_alt", "ALT", "", modX, 162f, 68f, 44f, z++, KeyActionType.MODIFIER_STICKY, "ALT", style = styleModifier)

        // Main roguelike command grid (4 rows x 6 cols)
        val gridStartX = 292f
        val btnW = 64f
        val btnH = 44f
        val gapX = 6f
        val gapY = 6f

        data class Spec(val label: String, val sub: String, val type: KeyActionType, val value: String, val repeat: Boolean = false, val style: KeyButtonStyle = styleAction)

        val rows = listOf(
            listOf(
                Spec("i", "Inv", KeyActionType.KEY_CHAR, "i"),
                Spec("e", "Equip", KeyActionType.KEY_CHAR, "e"),
                Spec("g", "Get", KeyActionType.KEY_CHAR, "g"),
                Spec("d", "Drop", KeyActionType.KEY_CHAR, "d"),
                Spec("w", "Wield", KeyActionType.KEY_CHAR, "w"),
                Spec("t", "Off", KeyActionType.KEY_CHAR, "t")
            ),
            listOf(
                Spec("m", "Cast", KeyActionType.KEY_CHAR, "m"),
                Spec("p", "Pray", KeyActionType.KEY_CHAR, "p"),
                Spec("f", "Fire", KeyActionType.KEY_CHAR, "f"),
                Spec("*", "Target", KeyActionType.KEY_CHAR, "*"),
                Spec("l", "Look", KeyActionType.KEY_CHAR, "l"),
                Spec("q", "Quaff", KeyActionType.KEY_CHAR, "q")
            ),
            listOf(
                Spec("r", "Read", KeyActionType.KEY_CHAR, "r"),
                Spec("a", "Aim", KeyActionType.KEY_CHAR, "a"),
                Spec("z", "Zap", KeyActionType.KEY_CHAR, "z"),
                Spec("u", "Use", KeyActionType.KEY_CHAR, "u"),
                Spec("A", "Activ", KeyActionType.KEY_CHAR, "A"),
                Spec("E", "Eat", KeyActionType.KEY_CHAR, "E")
            ),
            listOf(
                Spec("<", "Up", KeyActionType.KEY_CHAR, "<"),
                Spec(">", "Down", KeyActionType.KEY_CHAR, ">"),
                Spec("o", "Open", KeyActionType.KEY_CHAR, "o"),
                Spec("c", "Close", KeyActionType.KEY_CHAR, "c"),
                Spec("s", "Srch", KeyActionType.KEY_CHAR, "s", repeat = true),
                Spec("R", "Rest", KeyActionType.KEY_CHAR, "R")
            )
        )

        rows.forEachIndexed { rIdx, row ->
            row.forEachIndexed { cIdx, spec ->
                list += KeyButtonConfig(
                    id = "btn_play_${rIdx}_$cIdx",
                    label = spec.label,
                    subLabel = spec.sub,
                    xDp = gridStartX + cIdx * (btnW + gapX),
                    yDp = 12f + rIdx * (btnH + gapY),
                    widthDp = btnW,
                    heightDp = btnH,
                    zIndex = z++,
                    actionType = spec.type,
                    value = spec.value,
                    repeatOnHold = spec.repeat,
                    style = spec.style
                )
            }
        }

        // Right cluster: Enter, Space, Tab, Backspace, Chat (:), Help (?), Options (=), App actions
        val rightX = gridStartX + 6 * (btnW + gapX) + 8f
        list += KeyButtonConfig("btn_tab", "TAB", "", rightX, 12f, 76f, 44f, z++, KeyActionType.KEY_SPECIAL, "TAB", style = styleSpecial)
        list += KeyButtonConfig("btn_bksp", "BKSP", "", rightX + 82f, 12f, 76f, 44f, z++, KeyActionType.KEY_SPECIAL, "BKSP", repeatOnHold = true, style = styleSpecial)
        list += KeyButtonConfig("btn_space", "SPACE", "", rightX, 62f, 76f, 44f, z++, KeyActionType.KEY_SPECIAL, "SPACE", style = styleSpecial)
        list += KeyButtonConfig("btn_enter", "ENTER", "", rightX + 82f, 62f, 76f, 44f, z++, KeyActionType.KEY_SPECIAL, "ENTER", style = styleSpecial)

        list += KeyButtonConfig("btn_chat", ":", "Chat", rightX, 112f, 50f, 44f, z++, KeyActionType.KEY_CHAR, ":", style = styleAction)
        list += KeyButtonConfig("btn_opt", "=", "Opt", rightX + 54f, 112f, 50f, 44f, z++, KeyActionType.KEY_CHAR, "=", style = styleAction)
        list += KeyButtonConfig("btn_help", "?", "Help", rightX + 108f, 112f, 50f, 44f, z++, KeyActionType.KEY_CHAR, "?", style = styleAction)

        list += KeyButtonConfig("btn_ime", "IME", "Sys KB", rightX, 162f, 76f, 44f, z++, KeyActionType.APP_ACTION, AppKeyAction.TOGGLE_IME.name, style = styleApp)
        list += KeyButtonConfig("btn_layer_fn", "F1-12", "Layer", rightX + 82f, 162f, 76f, 44f, z++, KeyActionType.APP_ACTION, "${AppKeyAction.SWITCH_LAYER.name}:layer_fn", style = styleApp)

        return list
    }

    private fun buildFnLayerButtons(): List<KeyButtonConfig> {
        val list = mutableListOf<KeyButtonConfig>()
        var z = 0
        val btnW = 68f
        val btnH = 44f
        val gap = 6f

        // F1..F12 in 2 rows of 6
        for (i in 1..12) {
            val row = (i - 1) / 6
            val col = (i - 1) % 6
            list += KeyButtonConfig(
                id = "btn_f$i",
                label = "F$i",
                subLabel = "Macro",
                xDp = 12f + col * (btnW + gap),
                yDp = 12f + row * (btnH + gap),
                widthDp = btnW,
                heightDp = btnH,
                zIndex = z++,
                actionType = KeyActionType.KEY_SPECIAL,
                value = "F$i",
                style = styleAction
            )
        }

        // Digits 1..0 row
        val digits = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
        digits.forEachIndexed { idx, d ->
            list += KeyButtonConfig(
                id = "btn_d_$d",
                label = d,
                xDp = 12f + idx * 54f,
                yDp = 112f,
                widthDp = 48f,
                heightDp = 44f,
                zIndex = z++,
                actionType = KeyActionType.KEY_CHAR,
                value = d,
                style = styleAction
            )
        }

        // Quick roguelike macro examples + return to Play layer
        list += KeyButtonConfig("btn_mac_tgt", "*t", "Nearest", 12f, 162f, 92f, 44f, z++, KeyActionType.MACRO_SEQUENCE, "\\e\\e*t", style = styleSpecial)
        list += KeyButtonConfig("btn_mac_map", "M", "Map", 110f, 162f, 76f, 44f, z++, KeyActionType.KEY_CHAR, "M", style = styleAction)
        list += KeyButtonConfig("btn_mac_char", "C", "Char", 192f, 162f, 76f, 44f, z++, KeyActionType.KEY_CHAR, "C", style = styleAction)
        list += KeyButtonConfig("btn_mac_ctrl_x", "^X", "Quit", 274f, 162f, 76f, 44f, z++, KeyActionType.KEY_CHAR, "x", ctrl = true, style = styleSpecial)
        list += KeyButtonConfig("btn_fn_util", "Util", "Layer", 362f, 162f, 88f, 44f, z++, KeyActionType.APP_ACTION, "${AppKeyAction.SWITCH_LAYER.name}:layer_util", style = styleApp)
        list += KeyButtonConfig("btn_fn_back", "Play", "Layer", 456f, 162f, 92f, 44f, z++, KeyActionType.APP_ACTION, "${AppKeyAction.SWITCH_LAYER.name}:layer_play", style = styleApp)

        return list
    }

    private fun buildUtilityLayerButtons(): List<KeyButtonConfig> {
        var z = 0
        return listOf(
            KeyButtonConfig("btn_u_y", "y", "Yes", 12f, 12f, 68f, 46f, z++, KeyActionType.KEY_CHAR, "y", style = styleAction),
            KeyButtonConfig("btn_u_n", "n", "No", 86f, 12f, 68f, 46f, z++, KeyActionType.KEY_CHAR, "n", style = styleAction),
            KeyButtonConfig("btn_u_esc", "ESC", "", 160f, 12f, 76f, 46f, z++, KeyActionType.KEY_SPECIAL, "ESC", style = styleSpecial),
            KeyButtonConfig("btn_u_ret", "ENTER", "", 242f, 12f, 88f, 46f, z++, KeyActionType.KEY_SPECIAL, "ENTER", style = styleSpecial),
            KeyButtonConfig("btn_u_pgup", "PGUP", "", 12f, 66f, 76f, 46f, z++, KeyActionType.KEY_SPECIAL, "PGUP", repeatOnHold = true, style = styleSpecial),
            KeyButtonConfig("btn_u_pgdn", "PGDN", "", 94f, 66f, 76f, 46f, z++, KeyActionType.KEY_SPECIAL, "PGDN", repeatOnHold = true, style = styleSpecial),
            KeyButtonConfig("btn_u_home", "HOME", "", 176f, 66f, 76f, 46f, z++, KeyActionType.KEY_SPECIAL, "HOME", style = styleSpecial),
            KeyButtonConfig("btn_u_end", "END", "", 258f, 66f, 76f, 46f, z++, KeyActionType.KEY_SPECIAL, "END", style = styleSpecial),
            KeyButtonConfig("btn_u_slash", "/", "Ident", 12f, 120f, 76f, 46f, z++, KeyActionType.KEY_CHAR, "/", style = styleAction),
            KeyButtonConfig("btn_u_tilde", "~", "Know", 94f, 120f, 76f, 46f, z++, KeyActionType.KEY_CHAR, "~", style = styleAction),
            KeyButtonConfig("btn_u_at", "@", "Players", 176f, 120f, 76f, 46f, z++, KeyActionType.KEY_CHAR, "@", style = styleAction),
            KeyButtonConfig("btn_u_pct", "%", "Macros", 258f, 120f, 76f, 46f, z++, KeyActionType.KEY_CHAR, "%", style = styleAction),
            KeyButtonConfig("btn_u_win", "Windows", "Manage", 356f, 12f, 100f, 46f, z++, KeyActionType.APP_ACTION, AppKeyAction.OPEN_WINDOWS_MENU.name, style = styleApp),
            KeyButtonConfig("btn_u_wedit", "Edit Win", "Move/Sz", 356f, 66f, 100f, 46f, z++, KeyActionType.APP_ACTION, AppKeyAction.TOGGLE_WINDOW_EDIT.name, style = styleApp),
            KeyButtonConfig("btn_u_kedit", "Edit Keys", "Custom", 356f, 120f, 100f, 46f, z++, KeyActionType.APP_ACTION, AppKeyAction.TOGGLE_KB_EDIT.name, style = styleApp),
            KeyButtonConfig("btn_u_dock", "Dock/Ovl", "KB Mode", 464f, 12f, 100f, 46f, z++, KeyActionType.APP_ACTION, AppKeyAction.TOGGLE_DOCK_OVERLAY.name, style = styleApp),
            KeyButtonConfig("btn_u_bigmap", "BigMap", "80x46", 464f, 66f, 100f, 46f, z++, KeyActionType.APP_ACTION, AppKeyAction.TOGGLE_BIGMAP.name, style = styleApp),
            KeyButtonConfig("btn_u_back", "Play", "Layer", 464f, 120f, 100f, 46f, z++, KeyActionType.APP_ACTION, "${AppKeyAction.SWITCH_LAYER.name}:layer_play", style = styleApp)
        )
    }
}
