package com.tomenet.compose.engine

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.nativeKeyLocation
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import java.awt.Toolkit
import java.awt.event.KeyEvent as AwtKeyEvent

/**
 * Translates Windows Desktop Compose/AWT physical keyboard events into shared KeyEncoder
 * byte sequences and X11 KeySym triggers (matching lib/user/pref-x11.prf).
 */
object DesktopKeyEncoder {
    fun encodeKeyEvent(
        event: KeyEvent,
        stickyCtrl: Boolean = false,
        stickyShift: Boolean = false,
        stickyAlt: Boolean = false
    ): KeyEncoder.EncodedInput? {
        val isNumpadLocation = event.key.nativeKeyLocation == AwtKeyEvent.KEY_LOCATION_NUMPAD
        val isNumLockOn = if (isNumpadLocation) isNumLockActive() else false
        return encodeComposeKey(
            key = event.key,
            type = event.type,
            utf16CodePoint = event.utf16CodePoint,
            isCtrlPressed = event.isCtrlPressed,
            isShiftPressed = event.isShiftPressed,
            isAltPressed = event.isAltPressed,
            stickyCtrl = stickyCtrl,
            stickyShift = stickyShift,
            stickyAlt = stickyAlt,
            isNumLockOn = isNumLockOn
        )
    }

    fun encodeComposeKey(
        key: Key,
        type: KeyEventType,
        utf16CodePoint: Int = 0,
        isCtrlPressed: Boolean = false,
        isShiftPressed: Boolean = false,
        isAltPressed: Boolean = false,
        stickyCtrl: Boolean = false,
        stickyShift: Boolean = false,
        stickyAlt: Boolean = false,
        isNumLockOn: Boolean = false
    ): KeyEncoder.EncodedInput? {
        if (type != KeyEventType.KeyDown) return null

        val k = key
        if (isModifierOnlyKey(k)) return null

        val ctrl = isCtrlPressed || stickyCtrl
        val shift = isShiftPressed || stickyShift
        val alt = isAltPressed || stickyAlt
        val mask = KeyEncoder.buildShiftMask(ctrl, shift, alt)

        // Windows sends Numpad nav keys (VK_UP/VK_HOME/VK_CLEAR/etc.) at KEY_LOCATION_NUMPAD
        // both when NumLock is OFF and when Shift+Numpad is pressed with NumLock ON (in which
        // case Windows also strips the Shift flag from the event).
        if (k.nativeKeyLocation == AwtKeyEvent.KEY_LOCATION_NUMPAD) {
            val numpadNavSym = numpadNavVkToX11KeySym(k.nativeKeyCode)
            if (numpadNavSym != null) {
                val effectiveShift = shift || isNumLockOn
                return KeyEncoder.encodeX11KeySym(
                    numpadNavSym,
                    ctrl = ctrl,
                    shift = effectiveShift,
                    alt = alt
                )
            }
        }

        when (k) {
            Key.Escape -> return KeyEncoder.EncodedInput(byteArrayOf(KeyEncoder.BYTE_ESCAPE), mask)
            Key.Enter, Key.NumPadEnter ->
                return KeyEncoder.EncodedInput(byteArrayOf(KeyEncoder.BYTE_RETURN), mask)
            Key.Tab -> return KeyEncoder.EncodedInput(byteArrayOf(KeyEncoder.BYTE_TAB), mask)
            Key.Backspace, Key.Delete ->
                return KeyEncoder.EncodedInput(byteArrayOf(KeyEncoder.BYTE_BACKSPACE), mask)
        }

        val specialSym = composeKeyToX11KeySym(k)
        if (specialSym != null) {
            return KeyEncoder.encodeX11KeySym(specialSym, ctrl = ctrl, shift = shift, alt = alt)
        }

        // Ctrl+Letter produces ASCII 1..26 cleanly even if utf16CodePoint is 0 or control-mapped
        val letterChar = composeKeyToLetter(k)
        if (ctrl && letterChar != null) {
            return KeyEncoder.encodeChar(letterChar, ctrl = true, shift = shift, alt = alt)
        }

        val cp = utf16CodePoint
        if (cp in 1..127) {
            val ch = cp.toChar()
            if (alt) {
                return KeyEncoder.encodeX11KeySym(cp, ctrl = ctrl, shift = shift, alt = true)
            }
            if (stickyCtrl || stickyShift) {
                return KeyEncoder.encodeChar(ch, ctrl = ctrl, shift = shift, alt = false)
            }
            val b = if (ch == '\n') KeyEncoder.BYTE_RETURN else cp.toByte()
            return KeyEncoder.EncodedInput(byteArrayOf(b), mask)
        }

        // Fallback for Alt+Letter or other layouts where utf16CodePoint may be 0
        if (letterChar != null) {
            val ch = if (shift) letterChar.uppercaseChar() else letterChar.lowercaseChar()
            return KeyEncoder.encodeChar(ch, ctrl = ctrl, shift = shift, alt = alt)
        }

        return null
    }

    fun encodeAwtKeyPressed(
        awt: AwtKeyEvent,
        stickyCtrl: Boolean = false,
        stickyShift: Boolean = false,
        stickyAlt: Boolean = false,
        isNumLockOn: Boolean = if (awt.keyLocation == AwtKeyEvent.KEY_LOCATION_NUMPAD) isNumLockActive() else false
    ): KeyEncoder.EncodedInput? {
        val vk = awt.keyCode
        if (isModifierOnlyVk(vk)) return null

        val ctrl = awt.isControlDown || stickyCtrl
        val shift = awt.isShiftDown || stickyShift
        val alt = awt.isAltDown || stickyAlt
        val mask = KeyEncoder.buildShiftMask(ctrl, shift, alt)

        if (awt.keyLocation == AwtKeyEvent.KEY_LOCATION_NUMPAD) {
            val numpadNavSym = numpadNavVkToX11KeySym(vk)
            if (numpadNavSym != null) {
                val effectiveShift = shift || isNumLockOn
                return KeyEncoder.encodeX11KeySym(
                    numpadNavSym,
                    ctrl = ctrl,
                    shift = effectiveShift,
                    alt = alt
                )
            }
        }

        when (vk) {
            AwtKeyEvent.VK_ESCAPE -> return KeyEncoder.EncodedInput(byteArrayOf(KeyEncoder.BYTE_ESCAPE), mask)
            AwtKeyEvent.VK_ENTER -> return KeyEncoder.EncodedInput(byteArrayOf(KeyEncoder.BYTE_RETURN), mask)
            AwtKeyEvent.VK_TAB -> return KeyEncoder.EncodedInput(byteArrayOf(KeyEncoder.BYTE_TAB), mask)
            AwtKeyEvent.VK_BACK_SPACE, AwtKeyEvent.VK_DELETE ->
                return KeyEncoder.EncodedInput(byteArrayOf(KeyEncoder.BYTE_BACKSPACE), mask)
        }

        val specialSym = awtVkToX11KeySym(vk)
        if (specialSym != null) {
            return KeyEncoder.encodeX11KeySym(specialSym, ctrl = ctrl, shift = shift, alt = alt)
        }

        if (ctrl && vk in AwtKeyEvent.VK_A..AwtKeyEvent.VK_Z) {
            val ch = ('A'.code + (vk - AwtKeyEvent.VK_A)).toChar()
            return KeyEncoder.encodeChar(ch, ctrl = true, shift = shift, alt = alt)
        }

        val ch = awt.keyChar
        if (ch != AwtKeyEvent.CHAR_UNDEFINED && ch.code in 1..127) {
            if (alt) {
                return KeyEncoder.encodeX11KeySym(ch.code, ctrl = ctrl, shift = shift, alt = true)
            }
            if (stickyCtrl || stickyShift) {
                return KeyEncoder.encodeChar(ch, ctrl = ctrl, shift = shift, alt = false)
            }
            val b = if (ch == '\n') KeyEncoder.BYTE_RETURN else ch.code.toByte()
            return KeyEncoder.EncodedInput(byteArrayOf(b), mask)
        }

        return null
    }

    private fun composeKeyToX11KeySym(k: Key): Int? = when (k) {
        Key.DirectionUp -> KeyEncoder.XK_UP
        Key.DirectionDown -> KeyEncoder.XK_DOWN
        Key.DirectionLeft -> KeyEncoder.XK_LEFT
        Key.DirectionRight -> KeyEncoder.XK_RIGHT
        Key.MoveHome -> KeyEncoder.XK_HOME
        Key.MoveEnd -> KeyEncoder.XK_END
        Key.PageUp -> KeyEncoder.XK_PAGE_UP
        Key.PageDown -> KeyEncoder.XK_PAGE_DOWN
        Key.Insert -> KeyEncoder.XK_INSERT
        Key.NumPad0 -> KeyEncoder.XK_KP_0
        Key.NumPad1 -> KeyEncoder.XK_KP_1
        Key.NumPad2 -> KeyEncoder.XK_KP_2
        Key.NumPad3 -> KeyEncoder.XK_KP_3
        Key.NumPad4 -> KeyEncoder.XK_KP_4
        Key.NumPad5 -> KeyEncoder.XK_KP_5
        Key.NumPad6 -> KeyEncoder.XK_KP_6
        Key.NumPad7 -> KeyEncoder.XK_KP_7
        Key.NumPad8 -> KeyEncoder.XK_KP_8
        Key.NumPad9 -> KeyEncoder.XK_KP_9
        Key.F1 -> KeyEncoder.XK_F1
        Key.F2 -> KeyEncoder.XK_F2
        Key.F3 -> KeyEncoder.XK_F3
        Key.F4 -> KeyEncoder.XK_F4
        Key.F5 -> KeyEncoder.XK_F5
        Key.F6 -> KeyEncoder.XK_F6
        Key.F7 -> KeyEncoder.XK_F7
        Key.F8 -> KeyEncoder.XK_F8
        Key.F9 -> KeyEncoder.XK_F9
        Key.F10 -> KeyEncoder.XK_F10
        Key.F11 -> KeyEncoder.XK_F11
        Key.F12 -> KeyEncoder.XK_F12
        else -> null
    }

    private fun composeKeyToLetter(k: Key): Char? = when (k) {
        Key.A -> 'a'; Key.B -> 'b'; Key.C -> 'c'; Key.D -> 'd'; Key.E -> 'e'; Key.F -> 'f'
        Key.G -> 'g'; Key.H -> 'h'; Key.I -> 'i'; Key.J -> 'j'; Key.K -> 'k'; Key.L -> 'l'
        Key.M -> 'm'; Key.N -> 'n'; Key.O -> 'o'; Key.P -> 'p'; Key.Q -> 'q'; Key.R -> 'r'
        Key.S -> 's'; Key.T -> 't'; Key.U -> 'u'; Key.V -> 'v'; Key.W -> 'w'; Key.X -> 'x'
        Key.Y -> 'y'; Key.Z -> 'z'
        else -> null
    }

    private fun isModifierOnlyKey(k: Key): Boolean = when (k) {
        Key.ShiftLeft, Key.ShiftRight,
        Key.CtrlLeft, Key.CtrlRight,
        Key.AltLeft, Key.AltRight,
        Key.MetaLeft, Key.MetaRight,
        Key.CapsLock, Key.NumLock, Key.ScrollLock -> true
        else -> false
    }

    private fun isNumLockActive(): Boolean = runCatching {
        Toolkit.getDefaultToolkit().getLockingKeyState(AwtKeyEvent.VK_NUM_LOCK)
    }.getOrDefault(false)

    private fun numpadNavVkToX11KeySym(vk: Int): Int? = when (vk) {
        AwtKeyEvent.VK_INSERT -> KeyEncoder.XK_KP_0
        AwtKeyEvent.VK_END -> KeyEncoder.XK_KP_1
        AwtKeyEvent.VK_DOWN, AwtKeyEvent.VK_KP_DOWN -> KeyEncoder.XK_KP_2
        AwtKeyEvent.VK_PAGE_DOWN -> KeyEncoder.XK_KP_3
        AwtKeyEvent.VK_LEFT, AwtKeyEvent.VK_KP_LEFT -> KeyEncoder.XK_KP_4
        AwtKeyEvent.VK_CLEAR, AwtKeyEvent.VK_BEGIN -> KeyEncoder.XK_KP_5
        AwtKeyEvent.VK_RIGHT, AwtKeyEvent.VK_KP_RIGHT -> KeyEncoder.XK_KP_6
        AwtKeyEvent.VK_HOME -> KeyEncoder.XK_KP_7
        AwtKeyEvent.VK_UP, AwtKeyEvent.VK_KP_UP -> KeyEncoder.XK_KP_8
        AwtKeyEvent.VK_PAGE_UP -> KeyEncoder.XK_KP_9
        else -> null
    }

    private fun awtVkToX11KeySym(vk: Int): Int? = when (vk) {
        AwtKeyEvent.VK_UP, AwtKeyEvent.VK_KP_UP -> KeyEncoder.XK_UP
        AwtKeyEvent.VK_DOWN, AwtKeyEvent.VK_KP_DOWN -> KeyEncoder.XK_DOWN
        AwtKeyEvent.VK_LEFT, AwtKeyEvent.VK_KP_LEFT -> KeyEncoder.XK_LEFT
        AwtKeyEvent.VK_RIGHT, AwtKeyEvent.VK_KP_RIGHT -> KeyEncoder.XK_RIGHT
        AwtKeyEvent.VK_HOME -> KeyEncoder.XK_HOME
        AwtKeyEvent.VK_END -> KeyEncoder.XK_END
        AwtKeyEvent.VK_PAGE_UP -> KeyEncoder.XK_PAGE_UP
        AwtKeyEvent.VK_PAGE_DOWN -> KeyEncoder.XK_PAGE_DOWN
        AwtKeyEvent.VK_INSERT -> KeyEncoder.XK_INSERT
        AwtKeyEvent.VK_NUMPAD0 -> KeyEncoder.XK_KP_0
        AwtKeyEvent.VK_NUMPAD1 -> KeyEncoder.XK_KP_1
        AwtKeyEvent.VK_NUMPAD2 -> KeyEncoder.XK_KP_2
        AwtKeyEvent.VK_NUMPAD3 -> KeyEncoder.XK_KP_3
        AwtKeyEvent.VK_NUMPAD4 -> KeyEncoder.XK_KP_4
        AwtKeyEvent.VK_NUMPAD5 -> KeyEncoder.XK_KP_5
        AwtKeyEvent.VK_NUMPAD6 -> KeyEncoder.XK_KP_6
        AwtKeyEvent.VK_NUMPAD7 -> KeyEncoder.XK_KP_7
        AwtKeyEvent.VK_NUMPAD8 -> KeyEncoder.XK_KP_8
        AwtKeyEvent.VK_NUMPAD9 -> KeyEncoder.XK_KP_9
        AwtKeyEvent.VK_F1 -> KeyEncoder.XK_F1
        AwtKeyEvent.VK_F2 -> KeyEncoder.XK_F2
        AwtKeyEvent.VK_F3 -> KeyEncoder.XK_F3
        AwtKeyEvent.VK_F4 -> KeyEncoder.XK_F4
        AwtKeyEvent.VK_F5 -> KeyEncoder.XK_F5
        AwtKeyEvent.VK_F6 -> KeyEncoder.XK_F6
        AwtKeyEvent.VK_F7 -> KeyEncoder.XK_F7
        AwtKeyEvent.VK_F8 -> KeyEncoder.XK_F8
        AwtKeyEvent.VK_F9 -> KeyEncoder.XK_F9
        AwtKeyEvent.VK_F10 -> KeyEncoder.XK_F10
        AwtKeyEvent.VK_F11 -> KeyEncoder.XK_F11
        AwtKeyEvent.VK_F12 -> KeyEncoder.XK_F12
        else -> null
    }

    private fun isModifierOnlyVk(vk: Int): Boolean = when (vk) {
        AwtKeyEvent.VK_SHIFT,
        AwtKeyEvent.VK_CONTROL,
        AwtKeyEvent.VK_ALT,
        AwtKeyEvent.VK_ALT_GRAPH,
        AwtKeyEvent.VK_META,
        AwtKeyEvent.VK_WINDOWS,
        AwtKeyEvent.VK_CAPS_LOCK,
        AwtKeyEvent.VK_NUM_LOCK,
        AwtKeyEvent.VK_SCROLL_LOCK -> true
        else -> false
    }
}
