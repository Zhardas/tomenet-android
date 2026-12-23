package com.tomenet.compose.engine

import android.view.KeyEvent

/**
 * Android hardware/IME KeyEvent translation into shared KeyEncoder sequences.
 */
object AndroidKeyEncoder {
    fun encodeAndroidKeyEvent(event: KeyEvent): KeyEncoder.EncodedInput? {
        if (event.action != KeyEvent.ACTION_DOWN) return null

        val keyCode = event.keyCode
        if (isModifierOnlyKey(keyCode)) return null

        val ctrl = event.isCtrlPressed
        val shift = event.isShiftPressed
        val alt = event.isAltPressed
        val mask = KeyEncoder.buildShiftMask(ctrl, shift, alt)

        when (keyCode) {
            KeyEvent.KEYCODE_ESCAPE -> return KeyEncoder.EncodedInput(byteArrayOf(KeyEncoder.BYTE_ESCAPE), mask)
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                return KeyEncoder.EncodedInput(byteArrayOf(KeyEncoder.BYTE_RETURN), mask)
            KeyEvent.KEYCODE_TAB -> return KeyEncoder.EncodedInput(byteArrayOf(KeyEncoder.BYTE_TAB), mask)
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL ->
                return KeyEncoder.EncodedInput(byteArrayOf(KeyEncoder.BYTE_BACKSPACE), mask)
        }

        val specialSym = androidKeyCodeToX11KeySym(keyCode)
        if (specialSym != null) {
            return KeyEncoder.encodeX11KeySym(specialSym, ctrl = ctrl, shift = shift, alt = alt)
        }

        if (ctrl && keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) {
            val ch = ('A'.code + (keyCode - KeyEvent.KEYCODE_A)).toChar()
            return KeyEncoder.encodeChar(ch, ctrl = true, shift = shift, alt = alt)
        }

        val unicode = event.unicodeChar
        if (unicode in 1..127) {
            if (alt) {
                return KeyEncoder.encodeX11KeySym(unicode, ctrl = ctrl, shift = shift, alt = true)
            }
            val b = if (unicode == '\n'.code) KeyEncoder.BYTE_RETURN else unicode.toByte()
            return KeyEncoder.EncodedInput(byteArrayOf(b), mask)
        }

        return null
    }

    private fun androidKeyCodeToX11KeySym(keyCode: Int): Int? = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP -> KeyEncoder.XK_UP
        KeyEvent.KEYCODE_DPAD_DOWN -> KeyEncoder.XK_DOWN
        KeyEvent.KEYCODE_DPAD_LEFT -> KeyEncoder.XK_LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> KeyEncoder.XK_RIGHT
        KeyEvent.KEYCODE_MOVE_HOME -> KeyEncoder.XK_HOME
        KeyEvent.KEYCODE_MOVE_END -> KeyEncoder.XK_END
        KeyEvent.KEYCODE_PAGE_UP -> KeyEncoder.XK_PAGE_UP
        KeyEvent.KEYCODE_PAGE_DOWN -> KeyEncoder.XK_PAGE_DOWN
        KeyEvent.KEYCODE_INSERT -> KeyEncoder.XK_INSERT
        KeyEvent.KEYCODE_NUMPAD_0 -> KeyEncoder.XK_KP_0
        KeyEvent.KEYCODE_NUMPAD_1 -> KeyEncoder.XK_KP_1
        KeyEvent.KEYCODE_NUMPAD_2 -> KeyEncoder.XK_KP_2
        KeyEvent.KEYCODE_NUMPAD_3 -> KeyEncoder.XK_KP_3
        KeyEvent.KEYCODE_NUMPAD_4 -> KeyEncoder.XK_KP_4
        KeyEvent.KEYCODE_NUMPAD_5 -> KeyEncoder.XK_KP_5
        KeyEvent.KEYCODE_NUMPAD_6 -> KeyEncoder.XK_KP_6
        KeyEvent.KEYCODE_NUMPAD_7 -> KeyEncoder.XK_KP_7
        KeyEvent.KEYCODE_NUMPAD_8 -> KeyEncoder.XK_KP_8
        KeyEvent.KEYCODE_NUMPAD_9 -> KeyEncoder.XK_KP_9
        KeyEvent.KEYCODE_F1 -> KeyEncoder.XK_F1
        KeyEvent.KEYCODE_F2 -> KeyEncoder.XK_F2
        KeyEvent.KEYCODE_F3 -> KeyEncoder.XK_F3
        KeyEvent.KEYCODE_F4 -> KeyEncoder.XK_F4
        KeyEvent.KEYCODE_F5 -> KeyEncoder.XK_F5
        KeyEvent.KEYCODE_F6 -> KeyEncoder.XK_F6
        KeyEvent.KEYCODE_F7 -> KeyEncoder.XK_F7
        KeyEvent.KEYCODE_F8 -> KeyEncoder.XK_F8
        KeyEvent.KEYCODE_F9 -> KeyEncoder.XK_F9
        KeyEvent.KEYCODE_F10 -> KeyEncoder.XK_F10
        KeyEvent.KEYCODE_F11 -> KeyEncoder.XK_F11
        KeyEvent.KEYCODE_F12 -> KeyEncoder.XK_F12
        else -> null
    }

    private fun isModifierOnlyKey(keyCode: Int): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT,
        KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT,
        KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT,
        KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT,
        KeyEvent.KEYCODE_CAPS_LOCK, KeyEvent.KEYCODE_NUM_LOCK,
        KeyEvent.KEYCODE_SCROLL_LOCK -> true
        else -> false
    }
}
