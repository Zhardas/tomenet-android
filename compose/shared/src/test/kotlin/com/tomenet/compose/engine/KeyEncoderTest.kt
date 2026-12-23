package com.tomenet.compose.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class KeyEncoderTest {

    @Test
    fun encodeChar_handlesPrintableControlAndShift() {
        val plain = KeyEncoder.encodeChar('i')
        assertArrayEquals(byteArrayOf('i'.code.toByte()), plain.bytes)
        assertEquals(0, plain.shiftMask)

        val shiftedLetter = KeyEncoder.encodeChar('r', shift = true)
        assertArrayEquals(byteArrayOf('R'.code.toByte()), shiftedLetter.bytes)
        assertEquals(KeyEncoder.SHIFT_MASK, shiftedLetter.shiftMask)

        val shiftedSymbol = KeyEncoder.encodeChar('8', shift = true)
        assertArrayEquals(byteArrayOf('*'.code.toByte()), shiftedSymbol.bytes)

        val ctrlX = KeyEncoder.encodeChar('x', ctrl = true)
        assertArrayEquals(byteArrayOf(24), ctrlX.bytes) // Ctrl+X = 0x18
        assertEquals(KeyEncoder.CTRL_MASK, ctrlX.shiftMask)
    }

    @Test
    fun encodeSpecialToken_matchesX11PrefTriggers() {
        val up = KeyEncoder.encodeSpecialToken("UP")
        assertEquals("\u001F_FF52\r", String(up.bytes, Charsets.ISO_8859_1))

        val shiftKp8 = KeyEncoder.encodeSpecialToken("KP8", shift = true)
        assertEquals("\u001FS_FFB8\r", String(shiftKp8.bytes, Charsets.ISO_8859_1))
        assertEquals(KeyEncoder.SHIFT_MASK, shiftKp8.shiftMask)

        val ctrlF1 = KeyEncoder.encodeSpecialToken("F1", ctrl = true)
        assertEquals("\u001FN_FFBE\r", String(ctrlF1.bytes, Charsets.ISO_8859_1))
        assertEquals(KeyEncoder.CTRL_MASK, ctrlF1.shiftMask)

        assertArrayEquals(byteArrayOf(0x1B), KeyEncoder.encodeSpecialToken("ESC").bytes)
        assertArrayEquals(byteArrayOf(0x0D), KeyEncoder.encodeSpecialToken("ENTER").bytes)
        assertArrayEquals(byteArrayOf(0x09), KeyEncoder.encodeSpecialToken("TAB").bytes)
        assertArrayEquals(byteArrayOf(0x08), KeyEncoder.encodeSpecialToken("BKSP").bytes)
    }

    @Test
    fun encodeRoguelikeDirection_plainAndShiftRun() {
        val walkNorth = KeyEncoder.encodeRoguelikeDirection(8)
        assertArrayEquals(byteArrayOf('8'.code.toByte()), walkNorth.bytes)

        val runNorth = KeyEncoder.encodeRoguelikeDirection(8, shift = true)
        assertEquals("\u001FS_FFB8\r", String(runNorth.bytes, Charsets.ISO_8859_1))
    }

    @Test
    fun encodeMacroSequence_parsesEscapesControlAndAngleTags() {
        val targetNearest = KeyEncoder.encodeMacroSequence("\\e\\e*t")
        assertArrayEquals(byteArrayOf(0x1B, 0x1B, '*'.code.toByte(), 't'.code.toByte()), targetNearest.bytes)

        val quitMacro = KeyEncoder.encodeMacroSequence("\\e^X")
        assertArrayEquals(byteArrayOf(0x1B, 24), quitMacro.bytes)

        val composite = KeyEncoder.encodeMacroSequence("<ESC><S-KP6>\\r")
        assertEquals("\u001B\u001FS_FFB6\r\r", String(composite.bytes, Charsets.ISO_8859_1))
    }
}
