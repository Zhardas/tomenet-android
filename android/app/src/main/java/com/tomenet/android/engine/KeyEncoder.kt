package com.tomenet.android.engine

import android.view.KeyEvent

/**
 * Encodes Android soft IME input, hardware KeyEvents, and customizable in-app button
 * actions into TomeNET byte sequences and X11 KeySym macro triggers (matching lib/user/pref-x11.prf).
 */
object KeyEncoder {
    const val SHIFT_MASK = 0x01
    const val CTRL_MASK = 0x02
    const val ALT_MASK = 0x04

    const val BYTE_ESCAPE: Byte = 0x1B
    const val BYTE_RETURN: Byte = 0x0D
    const val BYTE_TAB: Byte = 0x09
    const val BYTE_BACKSPACE: Byte = 0x08
    const val BYTE_MACRO_TRIGGER: Byte = 0x1F

    // Standard X11 KeySyms matching lib/user/pref-x11.prf
    const val XK_HOME = 0xFF50
    const val XK_LEFT = 0xFF51
    const val XK_UP = 0xFF52
    const val XK_RIGHT = 0xFF53
    const val XK_DOWN = 0xFF54
    const val XK_PAGE_UP = 0xFF55
    const val XK_PAGE_DOWN = 0xFF56
    const val XK_END = 0xFF57
    const val XK_INSERT = 0xFF63
    const val XK_KP_0 = 0xFFB0
    const val XK_KP_1 = 0xFFB1
    const val XK_KP_2 = 0xFFB2
    const val XK_KP_3 = 0xFFB3
    const val XK_KP_4 = 0xFFB4
    const val XK_KP_5 = 0xFFB5
    const val XK_KP_6 = 0xFFB6
    const val XK_KP_7 = 0xFFB7
    const val XK_KP_8 = 0xFFB8
    const val XK_KP_9 = 0xFFB9
    const val XK_F1 = 0xFFBE
    const val XK_F2 = 0xFFBF
    const val XK_F3 = 0xFFC0
    const val XK_F4 = 0xFFC1
    const val XK_F5 = 0xFFC2
    const val XK_F6 = 0xFFC3
    const val XK_F7 = 0xFFC4
    const val XK_F8 = 0xFFC5
    const val XK_F9 = 0xFFC6
    const val XK_F10 = 0xFFC7
    const val XK_F11 = 0xFFC8
    const val XK_F12 = 0xFFC9

    data class EncodedInput(
        val bytes: ByteArray,
        val shiftMask: Int = 0
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is EncodedInput) return false
            return shiftMask == other.shiftMask && bytes.contentEquals(other.bytes)
        }

        override fun hashCode(): Int = 31 * bytes.contentHashCode() + shiftMask
    }

    fun buildShiftMask(ctrl: Boolean, shift: Boolean, alt: Boolean): Int {
        var mask = 0
        if (shift) mask = mask or SHIFT_MASK
        if (ctrl) mask = mask or CTRL_MASK
        if (alt) mask = mask or ALT_MASK
        return mask
    }

    /**
     * Encodes an X11 KeySym trigger sequence identical to src/client/main-x11.c:
     *   \x1F [N][S][O] _ <UPPER_HEX_KEYSYM> \r
     */
    fun encodeX11KeySym(
        keySym: Int,
        ctrl: Boolean = false,
        shift: Boolean = false,
        alt: Boolean = false
    ): EncodedInput {
        val sb = StringBuilder(16)
        sb.append(BYTE_MACRO_TRIGGER.toInt().toChar())
        if (ctrl) sb.append('N')
        if (shift) sb.append('S')
        if (alt) sb.append('O')
        sb.append('_')
        sb.append(keySym.toString(16).uppercase())
        sb.append('\r')
        return EncodedInput(
            bytes = sb.toString().toByteArray(Charsets.ISO_8859_1),
            shiftMask = buildShiftMask(ctrl, shift, alt)
        )
    }

    /**
     * Encodes a single printable or control character with optional modifiers.
     */
    fun encodeChar(
        ch: Char,
        ctrl: Boolean = false,
        shift: Boolean = false,
        alt: Boolean = false
    ): EncodedInput {
        val mask = buildShiftMask(ctrl, shift, alt)
        if (ctrl && !alt) {
            val upper = ch.uppercaseChar()
            if (upper in '@'..'_' || upper in 'A'..'Z') {
                val ctrlByte = (upper.code and 0x1F).toByte()
                return EncodedInput(byteArrayOf(ctrlByte), mask)
            }
        }

        if (alt) {
            // Alt-modified keys use X11 macro trigger format with ASCII KeySym
            return encodeX11KeySym(ch.code, ctrl = ctrl, shift = shift, alt = true)
        }

        val effective = when {
            shift && ch in 'a'..'z' -> ch.uppercaseChar()
            shift -> shiftedAscii(ch)
            else -> ch
        }

        val b = when (effective) {
            '\n' -> BYTE_RETURN
            else -> (effective.code and 0xFF).toByte()
        }
        return EncodedInput(byteArrayOf(b), mask)
    }

    /**
     * Encodes a named special key token (e.g., "UP", "F1", "KP8", "ESC", "ENTER", "TAB", "BKSP", "SPACE")
     * or hex KeySym ("0xFF52").
     */
    fun encodeSpecialToken(
        token: String,
        ctrl: Boolean = false,
        shift: Boolean = false,
        alt: Boolean = false
    ): EncodedInput {
        val norm = token.trim().uppercase()
        val mask = buildShiftMask(ctrl, shift, alt)
        when (norm) {
            "ESC", "ESCAPE" -> return EncodedInput(byteArrayOf(BYTE_ESCAPE), mask)
            "ENTER", "RETURN", "RET" -> return EncodedInput(byteArrayOf(BYTE_RETURN), mask)
            "TAB" -> return EncodedInput(byteArrayOf(BYTE_TAB), mask)
            "BKSP", "BACKSPACE", "BS", "DEL", "DELETE" -> return EncodedInput(byteArrayOf(BYTE_BACKSPACE), mask)
            "SPACE", "SPC" -> return EncodedInput(byteArrayOf(' '.code.toByte()), mask)
        }

        val keySym = namedSpecialKeySym(norm)
        if (keySym != null) {
            return encodeX11KeySym(keySym, ctrl = ctrl, shift = shift, alt = alt)
        }

        if (norm.startsWith("0X")) {
            val parsed = norm.removePrefix("0X").toIntOrNull(16)
            if (parsed != null) {
                return encodeX11KeySym(parsed, ctrl = ctrl, shift = shift, alt = alt)
            }
        }

        if (token.length == 1) {
            return encodeChar(token[0], ctrl = ctrl, shift = shift, alt = alt)
        }

        return EncodedInput(ByteArray(0), 0)
    }

    /**
     * Parses a user-authored macro string into TomeNET bytes.
     * Supports:
     *   \e (ESC), \r (Enter), \n (Enter), \t (Tab), \b (Backspace), \\ (literal backslash)
     *   ^A..^Z (Control-A..Z), ^_ (0x1F)
     *   <ESC>, <ENTER>, <TAB>, <BKSP>, <SPACE>, <UP>, <DOWN>, <LEFT>, <RIGHT>,
     *   <HOME>, <END>, <PGUP>, <PGDN>, <INS>, <F1>..<F12>, <KP0>..<KP9>,
     *   and modified angle tags like <S-KP8>, <C-F1>, <A-UP>.
     */
    fun encodeMacroSequence(sequence: String): EncodedInput {
        val out = ArrayList<Byte>(sequence.length + 8)
        var i = 0
        while (i < sequence.length) {
            val c = sequence[i]
            when {
                c == '\\' && i + 1 < sequence.length -> {
                    when (sequence[i + 1]) {
                        'e', 'E' -> out.add(BYTE_ESCAPE)
                        'r', 'n' -> out.add(BYTE_RETURN)
                        't' -> out.add(BYTE_TAB)
                        'b' -> out.add(BYTE_BACKSPACE)
                        '\\' -> out.add('\\'.code.toByte())
                        else -> out.add(sequence[i + 1].code.toByte())
                    }
                    i += 2
                }
                c == '^' && i + 1 < sequence.length -> {
                    val next = sequence[i + 1].uppercaseChar()
                    if (next == '^') {
                        out.add('^'.code.toByte())
                    } else if (next in '@'..'_' || next in 'A'..'Z') {
                        out.add((next.code and 0x1F).toByte())
                    } else {
                        out.add('^'.code.toByte())
                        out.add(sequence[i + 1].code.toByte())
                    }
                    i += 2
                }
                c == '<' -> {
                    val close = sequence.indexOf('>', i + 1)
                    if (close > i + 1) {
                        val tag = sequence.substring(i + 1, close)
                        val encoded = parseAngleTag(tag)
                        if (encoded != null) {
                            encoded.bytes.forEach { out.add(it) }
                            i = close + 1
                            continue
                        }
                    }
                    out.add('<'.code.toByte())
                    i++
                }
                c == '\n' -> {
                    out.add(BYTE_RETURN)
                    i++
                }
                else -> {
                    out.add((c.code and 0xFF).toByte())
                    i++
                }
            }
        }
        return EncodedInput(out.toByteArray(), 0)
    }

    /**
     * Translates an Android KeyEvent (hardware keyboard or IME KeyEvent) to TomeNET bytes.
     * Returns null for pure modifier keys or unhandled system keys (volume, back, etc.).
     */
    fun encodeAndroidKeyEvent(event: KeyEvent): EncodedInput? {
        if (event.action != KeyEvent.ACTION_DOWN) return null

        val keyCode = event.keyCode
        if (isModifierOnlyKey(keyCode)) return null

        val ctrl = event.isCtrlPressed
        val shift = event.isShiftPressed
        val alt = event.isAltPressed
        val mask = buildShiftMask(ctrl, shift, alt)

        when (keyCode) {
            KeyEvent.KEYCODE_ESCAPE -> return EncodedInput(byteArrayOf(BYTE_ESCAPE), mask)
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                return EncodedInput(byteArrayOf(BYTE_RETURN), mask)
            KeyEvent.KEYCODE_TAB -> return EncodedInput(byteArrayOf(BYTE_TAB), mask)
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL ->
                return EncodedInput(byteArrayOf(BYTE_BACKSPACE), mask)
        }

        val specialSym = androidKeyCodeToX11KeySym(keyCode)
        if (specialSym != null) {
            return encodeX11KeySym(specialSym, ctrl = ctrl, shift = shift, alt = alt)
        }

        // Ctrl+Letter produces ASCII 1..26 cleanly even if getUnicodeChar() returns 0
        if (ctrl && keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) {
            val ch = ('A'.code + (keyCode - KeyEvent.KEYCODE_A)).toChar()
            return encodeChar(ch, ctrl = true, shift = shift, alt = alt)
        }

        val unicode = event.unicodeChar
        if (unicode in 1..127) {
            if (alt) {
                return encodeX11KeySym(unicode, ctrl = ctrl, shift = shift, alt = true)
            }
            val b = if (unicode == '\n'.code) BYTE_RETURN else unicode.toByte()
            return EncodedInput(byteArrayOf(b), mask)
        }

        return null
    }

    /**
     * Translates text committed from a soft IME (e.g., Gboard typing chat or single keys).
     */
    fun encodeCommittedText(
        text: CharSequence,
        ctrl: Boolean = false,
        shift: Boolean = false,
        alt: Boolean = false
    ): EncodedInput {
        if (text.isEmpty()) return EncodedInput(ByteArray(0), 0)
        if (text.length == 1 && (ctrl || shift || alt)) {
            return encodeChar(text[0], ctrl = ctrl, shift = shift, alt = alt)
        }
        val out = ArrayList<Byte>(text.length)
        for (idx in 0 until text.length) {
            val ch = text[idx]
            when {
                ch == '\n' -> out.add(BYTE_RETURN)
                ch.code in 1..127 -> out.add(ch.code.toByte())
            }
        }
        return EncodedInput(out.toByteArray(), buildShiftMask(ctrl, shift, alt))
    }

    /**
     * Maps a roguelike keypad direction (1..9) to either digit or X11 keypad KeySym
     * (using Shift+KP -> Run via lib/user/pref-x11.prf when shift/ctrl/alt is held).
     */
    fun encodeRoguelikeDirection(
        dir: Int,
        ctrl: Boolean = false,
        shift: Boolean = false,
        alt: Boolean = false
    ): EncodedInput {
        if (dir !in 1..9) return EncodedInput(ByteArray(0), 0)
        if (ctrl || shift || alt) {
            return encodeX11KeySym(XK_KP_0 + dir, ctrl = ctrl, shift = shift, alt = alt)
        }
        return EncodedInput(byteArrayOf(('0'.code + dir).toByte()), 0)
    }

    private fun parseAngleTag(rawTag: String): EncodedInput? {
        val parts = rawTag.trim().uppercase().split('-')
        var ctrl = false
        var shift = false
        var alt = false
        val keyToken = if (parts.size > 1) {
            for (i in 0 until parts.size - 1) {
                when (parts[i]) {
                    "C", "CTRL" -> ctrl = true
                    "S", "SHIFT" -> shift = true
                    "A", "ALT", "M" -> alt = true
                    else -> return null
                }
            }
            parts.last()
        } else {
            parts.first()
        }

        val encoded = encodeSpecialToken(keyToken, ctrl = ctrl, shift = shift, alt = alt)
        return if (encoded.bytes.isNotEmpty()) encoded else null
    }

    private fun namedSpecialKeySym(norm: String): Int? = when (norm) {
        "HOME" -> XK_HOME
        "LEFT" -> XK_LEFT
        "UP" -> XK_UP
        "RIGHT" -> XK_RIGHT
        "DOWN" -> XK_DOWN
        "PGUP", "PAGE_UP", "PAGEUP" -> XK_PAGE_UP
        "PGDN", "PAGE_DOWN", "PAGEDOWN" -> XK_PAGE_DOWN
        "END" -> XK_END
        "INS", "INSERT" -> XK_INSERT
        "KP0", "KP_0" -> XK_KP_0
        "KP1", "KP_1" -> XK_KP_1
        "KP2", "KP_2" -> XK_KP_2
        "KP3", "KP_3" -> XK_KP_3
        "KP4", "KP_4" -> XK_KP_4
        "KP5", "KP_5" -> XK_KP_5
        "KP6", "KP_6" -> XK_KP_6
        "KP7", "KP_7" -> XK_KP_7
        "KP8", "KP_8" -> XK_KP_8
        "KP9", "KP_9" -> XK_KP_9
        "F1" -> XK_F1
        "F2" -> XK_F2
        "F3" -> XK_F3
        "F4" -> XK_F4
        "F5" -> XK_F5
        "F6" -> XK_F6
        "F7" -> XK_F7
        "F8" -> XK_F8
        "F9" -> XK_F9
        "F10" -> XK_F10
        "F11" -> XK_F11
        "F12" -> XK_F12
        else -> null
    }

    private fun androidKeyCodeToX11KeySym(keyCode: Int): Int? = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP -> XK_UP
        KeyEvent.KEYCODE_DPAD_DOWN -> XK_DOWN
        KeyEvent.KEYCODE_DPAD_LEFT -> XK_LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> XK_RIGHT
        KeyEvent.KEYCODE_MOVE_HOME -> XK_HOME
        KeyEvent.KEYCODE_MOVE_END -> XK_END
        KeyEvent.KEYCODE_PAGE_UP -> XK_PAGE_UP
        KeyEvent.KEYCODE_PAGE_DOWN -> XK_PAGE_DOWN
        KeyEvent.KEYCODE_INSERT -> XK_INSERT
        KeyEvent.KEYCODE_NUMPAD_0 -> XK_KP_0
        KeyEvent.KEYCODE_NUMPAD_1 -> XK_KP_1
        KeyEvent.KEYCODE_NUMPAD_2 -> XK_KP_2
        KeyEvent.KEYCODE_NUMPAD_3 -> XK_KP_3
        KeyEvent.KEYCODE_NUMPAD_4 -> XK_KP_4
        KeyEvent.KEYCODE_NUMPAD_5 -> XK_KP_5
        KeyEvent.KEYCODE_NUMPAD_6 -> XK_KP_6
        KeyEvent.KEYCODE_NUMPAD_7 -> XK_KP_7
        KeyEvent.KEYCODE_NUMPAD_8 -> XK_KP_8
        KeyEvent.KEYCODE_NUMPAD_9 -> XK_KP_9
        KeyEvent.KEYCODE_F1 -> XK_F1
        KeyEvent.KEYCODE_F2 -> XK_F2
        KeyEvent.KEYCODE_F3 -> XK_F3
        KeyEvent.KEYCODE_F4 -> XK_F4
        KeyEvent.KEYCODE_F5 -> XK_F5
        KeyEvent.KEYCODE_F6 -> XK_F6
        KeyEvent.KEYCODE_F7 -> XK_F7
        KeyEvent.KEYCODE_F8 -> XK_F8
        KeyEvent.KEYCODE_F9 -> XK_F9
        KeyEvent.KEYCODE_F10 -> XK_F10
        KeyEvent.KEYCODE_F11 -> XK_F11
        KeyEvent.KEYCODE_F12 -> XK_F12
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

    private fun shiftedAscii(ch: Char): Char = when (ch) {
        '1' -> '!'
        '2' -> '@'
        '3' -> '#'
        '4' -> '$'
        '5' -> '%'
        '6' -> '^'
        '7' -> '&'
        '8' -> '*'
        '9' -> '('
        '0' -> ')'
        '-' -> '_'
        '=' -> '+'
        '[' -> '{'
        ']' -> '}'
        '\\' -> '|'
        ';' -> ':'
        '\'' -> '"'
        ',' -> '<'
        '.' -> '>'
        '/' -> '?'
        '`' -> '~'
        else -> ch
    }
}
