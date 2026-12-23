package com.tomenet.compose.engine

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Component
import java.awt.event.KeyEvent as AwtKeyEvent
import java.io.File
import java.nio.file.Files

class DesktopNativeBridgeTest {

    private val dummyComponent = object : Component() {}

    @Test
    fun desktopKeyEncoder_mapsComposeKeyEvents() {
        assertArrayEquals(
            byteArrayOf(KeyEncoder.BYTE_RETURN),
            DesktopKeyEncoder.encodeComposeKey(Key.Enter, KeyEventType.KeyDown)!!.bytes
        )
        assertEquals(
            "\u001F_FF52\r",
            String(DesktopKeyEncoder.encodeComposeKey(Key.DirectionUp, KeyEventType.KeyDown)!!.bytes, Charsets.ISO_8859_1)
        )
        assertEquals(
            "\u001FS_FFB8\r",
            String(DesktopKeyEncoder.encodeComposeKey(Key.NumPad8, KeyEventType.KeyDown, isShiftPressed = true)!!.bytes, Charsets.ISO_8859_1)
        )
        assertArrayEquals(
            byteArrayOf(24),
            DesktopKeyEncoder.encodeComposeKey(Key.X, KeyEventType.KeyDown, isCtrlPressed = true)!!.bytes
        )
        assertArrayEquals(
            byteArrayOf('a'.code.toByte()),
            DesktopKeyEncoder.encodeComposeKey(Key.A, KeyEventType.KeyDown, utf16CodePoint = 'a'.code)!!.bytes
        )
        assertArrayEquals(
            byteArrayOf('?'.code.toByte()),
            DesktopKeyEncoder.encodeComposeKey(Key.Slash, KeyEventType.KeyDown, utf16CodePoint = '?'.code, isShiftPressed = true)!!.bytes
        )
        assertArrayEquals(
            byteArrayOf('I'.code.toByte()),
            DesktopKeyEncoder.encodeComposeKey(Key.I, KeyEventType.KeyDown, utf16CodePoint = 'i'.code, stickyShift = true)!!.bytes
        )
    }

    @Test
    fun desktopKeyEncoder_mapsArrowsNumpadFunctionAndCtrlKeys() {
        val up = AwtKeyEvent(dummyComponent, AwtKeyEvent.KEY_PRESSED, 0L, 0, AwtKeyEvent.VK_UP, AwtKeyEvent.CHAR_UNDEFINED)
        assertEquals("\u001F_FF52\r", String(DesktopKeyEncoder.encodeAwtKeyPressed(up)!!.bytes, Charsets.ISO_8859_1))

        val shiftKp8 = AwtKeyEvent(
            dummyComponent, AwtKeyEvent.KEY_PRESSED, 0L,
            AwtKeyEvent.SHIFT_DOWN_MASK, AwtKeyEvent.VK_NUMPAD8, AwtKeyEvent.CHAR_UNDEFINED
        )
        assertEquals("\u001FS_FFB8\r", String(DesktopKeyEncoder.encodeAwtKeyPressed(shiftKp8)!!.bytes, Charsets.ISO_8859_1))

        val ctrlX = AwtKeyEvent(
            dummyComponent, AwtKeyEvent.KEY_PRESSED, 0L,
            AwtKeyEvent.CTRL_DOWN_MASK, AwtKeyEvent.VK_X, '\u0018'
        )
        assertArrayEquals(byteArrayOf(24), DesktopKeyEncoder.encodeAwtKeyPressed(ctrlX)!!.bytes)

        val stickyShift = AwtKeyEvent(dummyComponent, AwtKeyEvent.KEY_PRESSED, 0L, 0, AwtKeyEvent.VK_I, 'i')
        assertArrayEquals(byteArrayOf('I'.code.toByte()), DesktopKeyEncoder.encodeAwtKeyPressed(stickyShift, stickyShift = true)!!.bytes)

        // Windows Shift + Numpad 8 with NumLock ON: Windows sends VK_UP at KEY_LOCATION_NUMPAD with isShiftDown=false
        val winShiftNum8 = AwtKeyEvent(
            dummyComponent, AwtKeyEvent.KEY_PRESSED, 0L, 0,
            AwtKeyEvent.VK_UP, AwtKeyEvent.CHAR_UNDEFINED, AwtKeyEvent.KEY_LOCATION_NUMPAD
        )
        assertEquals(
            "\u001FS_FFB8\r",
            String(DesktopKeyEncoder.encodeAwtKeyPressed(winShiftNum8, isNumLockOn = true)!!.bytes, Charsets.ISO_8859_1)
        )

        // NumLock OFF + plain Numpad 8 -> walk North (no Shift)
        assertEquals(
            "\u001F_FFB8\r",
            String(DesktopKeyEncoder.encodeAwtKeyPressed(winShiftNum8, isNumLockOn = false)!!.bytes, Charsets.ISO_8859_1)
        )

        // NumLock OFF + Shift + Numpad 7 (VK_HOME at KEY_LOCATION_NUMPAD) -> run NW
        val numLockOffShiftNum7 = AwtKeyEvent(
            dummyComponent, AwtKeyEvent.KEY_PRESSED, 0L, AwtKeyEvent.SHIFT_DOWN_MASK,
            AwtKeyEvent.VK_HOME, AwtKeyEvent.CHAR_UNDEFINED, AwtKeyEvent.KEY_LOCATION_NUMPAD
        )
        assertEquals(
            "\u001FS_FFB7\r",
            String(DesktopKeyEncoder.encodeAwtKeyPressed(numLockOffShiftNum7, isNumLockOn = false)!!.bytes, Charsets.ISO_8859_1)
        )

        // NumLock OFF + Numpad 5 (VK_CLEAR at KEY_LOCATION_NUMPAD) -> stay/rest
        val num5Clear = AwtKeyEvent(
            dummyComponent, AwtKeyEvent.KEY_PRESSED, 0L, 0,
            AwtKeyEvent.VK_CLEAR, AwtKeyEvent.CHAR_UNDEFINED, AwtKeyEvent.KEY_LOCATION_NUMPAD
        )
        assertEquals(
            "\u001F_FFB5\r",
            String(DesktopKeyEncoder.encodeAwtKeyPressed(num5Clear, isNumLockOn = false)!!.bytes, Charsets.ISO_8859_1)
        )

        // Compose path with Windows Shift + Numpad 9 (VK_PAGE_UP at KEY_LOCATION_NUMPAD, NumLock ON) -> run NE
        assertEquals(
            "\u001FS_FFB9\r",
            String(
                DesktopKeyEncoder.encodeComposeKey(
                    key = Key(AwtKeyEvent.VK_PAGE_UP, AwtKeyEvent.KEY_LOCATION_NUMPAD),
                    type = KeyEventType.KeyDown,
                    isNumLockOn = true
                )!!.bytes,
                Charsets.ISO_8859_1
            )
        )

        // Compose path with NumLock OFF + Numpad 8 (VK_UP at KEY_LOCATION_NUMPAD) -> walk North
        assertEquals(
            "\u001F_FFB8\r",
            String(
                DesktopKeyEncoder.encodeComposeKey(
                    key = Key(AwtKeyEvent.VK_UP, AwtKeyEvent.KEY_LOCATION_NUMPAD),
                    type = KeyEventType.KeyDown,
                    isNumLockOn = false
                )!!.bytes,
                Charsets.ISO_8859_1
            )
        )
    }

    @Test
    fun liveNativeDll_bootsTomeNetRendersMainTermAndExitsCleanly() {
        val tempDir = Files.createTempDirectory("tomenet_desktop_test").toFile()
        try {
            val host = DesktopPlatformHost(dataDir = tempDir)
            val session = TomeNetSession(host)
            session.start()

            // Wait up to 8 seconds for asset sync + native TomeNET init_x11() + first rendered Term-0 frame
            val deadline = System.currentTimeMillis() + 8000L
            var rendered = false
            while (System.currentTimeMillis() < deadline) {
                val snap = session.termFlow(0).value
                if (snap.generation > 0L && snap.visible && snap.cols == 80 && snap.rows >= 24 && snap.chars.isNotEmpty()) {
                    val nonSpace = snap.chars.count { it > 32 }
                    if (nonSpace > 20) {
                        rendered = true
                        break
                    }
                }
                val st = session.status.value
                if (st is SessionStatus.Error) {
                    throw AssertionError("Desktop native session failed: ${st.message}")
                }
                Thread.sleep(50L)
            }

            assertTrue("Expected Term-0 to render TomeNET output via tomenet_compose.dll", rendered)
            val snap0 = session.termFlow(0).value
            assertEquals(80, snap0.cols)
            assertNotNull(snap0.title)

            // Verify toggling sub-window visibility and clean quit does not crash the JVM
            session.setTermVisible(1, true)
            Thread.sleep(150L)
            session.requestQuit()

            val quitDeadline = System.currentTimeMillis() + 4000L
            while (System.currentTimeMillis() < quitDeadline && session.status.value !is SessionStatus.Exited) {
                Thread.sleep(50L)
            }
            session.release()
            assertTrue(
                "Expected clean worker thread exit via tomenet_host_exit (got ${session.status.value})",
                session.status.value is SessionStatus.Exited
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun prepareAssets_preservesServerUpdatedFilesAndCleansOrphanXferTemps() {
        val fakeRepo = Files.createTempDirectory("tomenet_fake_repo").toFile()
        val dataDir = Files.createTempDirectory("tomenet_fake_data").toFile()
        try {
            val repoScpt = File(fakeRepo, "lib/scpt/audio.lua").apply {
                parentFile.mkdirs()
                writeText("-- old stock audio.lua")
                setLastModified(1_700_000_000_000L)
            }
            val host = DesktopPlatformHost(dataDir = dataDir, repoRoot = fakeRepo)

            // First boot copies stock file
            host.prepareAssets()
            val localScpt = File(dataDir, "lib/scpt/audio.lua")
            assertEquals("-- old stock audio.lua", localScpt.readText())

            // Simulate TomeNET server pushing an updated Lua file with different length + orphan xfer temp file
            localScpt.writeText("-- server pushed newer audio.lua with extra content!")
            localScpt.setLastModified(1_700_000_100_000L)
            val orphanXfer = File(dataDir, "lib/xfer_4d.f1I").apply { writeText("temp") }

            // Second boot (restart) must NOT clobber the server-updated file and should clean up xfer_*
            host.prepareAssets()
            assertEquals("-- server pushed newer audio.lua with extra content!", localScpt.readText())
            assertFalse("Expected orphan xfer_* temp file to be removed", orphanXfer.exists())

            // Also verify pre-manifest upgrade (no manifest file yet) still preserves newer server files
            File(dataDir, ".tomenet_desktop_sync_manifest").delete()
            host.prepareAssets()
            assertEquals("-- server pushed newer audio.lua with extra content!", localScpt.readText())

            // If upstream repo file actually changes to an even newer timestamp, sync applies the update
            repoScpt.writeText("-- upstream repo updated audio.lua")
            repoScpt.setLastModified(1_700_000_200_000L)
            host.prepareAssets()
            assertEquals("-- upstream repo updated audio.lua", localScpt.readText())
        } finally {
            fakeRepo.deleteRecursively()
            dataDir.deleteRecursively()
        }
    }
}
