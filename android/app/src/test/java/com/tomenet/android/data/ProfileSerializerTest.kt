package com.tomenet.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileSerializerTest {

    @Test
    fun workspaceBundle_roundTripsAllPanesAndModes() {
        val original = DefaultWindowLayouts.defaultBundle().let { bundle ->
            val mod = bundle.profileForSlot(LayoutSlot.LANDSCAPE_KB_OPEN)
                .copy(bigMap = true, showBordersInPlayMode = false)
                .withUpdatedPane(
                    WindowPaneConfig(
                        termIdx = 2,
                        visible = true,
                        x = 0.55f,
                        y = 0.05f,
                        width = 0.42f,
                        height = 0.48f,
                        zIndex = 7,
                        resizeMode = SubWindowResizeMode.GRID_REFLOW,
                        reflowFontSizeSp = 13f,
                        showTitleBar = true
                    )
                )
            bundle.updateProfile(mod)
        }

        val json = ProfileSerializer.workspaceToJson(original)
        val restored = ProfileSerializer.workspaceFromJson(json)

        val p = restored.profileForSlot(LayoutSlot.LANDSCAPE_KB_OPEN)
        assertTrue(p.bigMap)
        assertEquals(false, p.showBordersInPlayMode)
        assertEquals(10, p.panes.size)
        val term2 = p.pane(2)
        assertEquals(SubWindowResizeMode.GRID_REFLOW, term2.resizeMode)
        assertEquals(13f, term2.reflowFontSizeSp, 0.01f)
        assertEquals(0.42f, term2.width, 0.01f)
    }

    @Test
    fun keyboardProfile_roundTripsCustomVisualButtonsAndLayers() {
        val base = DefaultKeyboardProfiles.defaultProfile()
        val customBtn = KeyButtonConfig(
            id = "custom_fireball",
            label = "Ball",
            subLabel = "m1a",
            xDp = 120f,
            yDp = 44f,
            widthDp = 84f,
            heightDp = 52f,
            zIndex = 99,
            actionType = KeyActionType.MACRO_SEQUENCE,
            value = "\\e\\em1a*t",
            ctrl = false,
            shift = false,
            alt = false,
            repeatOnHold = true,
            style = KeyButtonStyle(
                fontSizeSp = 18f,
                textColorArgb = 0xFFFFF000L,
                bgColorArgb = 0xFF7F1D1DL,
                pressedBgColorArgb = 0xFFEF4444L,
                borderColorArgb = 0xFFFCA5A5L,
                borderWidthDp = 2.5f,
                cornerRadiusDp = 14f,
                alpha = 0.85f
            )
        )
        val modified = base.copy(
            displayMode = KeyboardDisplayMode.OVERLAY,
            dockHeightDp = 280f,
            overlayAlpha = 0.65f
        ).updateCurrentLayer { it.copy(buttons = it.buttons + customBtn) }

        val json = ProfileSerializer.keyboardToJson(modified)
        val restored = ProfileSerializer.keyboardFromJson(json)

        assertEquals(KeyboardDisplayMode.OVERLAY, restored.displayMode)
        assertEquals(280f, restored.dockHeightDp, 0.01f)
        assertEquals(0.65f, restored.overlayAlpha, 0.01f)
        val found = restored.currentLayer().buttons.first { it.id == "custom_fireball" }
        assertEquals("Ball", found.label)
        assertEquals("\\e\\em1a*t", found.value)
        assertEquals(KeyActionType.MACRO_SEQUENCE, found.actionType)
        assertTrue(found.repeatOnHold)
        assertEquals(0xFF7F1D1DL, found.style.bgColorArgb)
        assertEquals(14f, found.style.cornerRadiusDp, 0.01f)
        assertEquals(0.85f, found.style.alpha, 0.01f)
    }

    @Test
    fun keyboardGeometry_clampsAndSnapsButtonInsideCanvas() {
        val btn = KeyButtonConfig(
            label = "Test",
            xDp = 999f,
            yDp = -10f,
            widthDp = 62f,
            heightDp = 45f,
            actionType = KeyActionType.KEY_CHAR,
            value = "a"
        )
        val clamped = KeyboardGeometry.clampAndSnapButton(
            btn = btn,
            canvasWidthDp = 400f,
            canvasHeightDp = 200f,
            snapGridDp = 4f
        )
        assertEquals(0f, clamped.yDp, 0.01f)
        assertEquals(64f, clamped.widthDp, 0.01f)
        assertEquals(44f, clamped.heightDp, 0.01f)
        assertTrue(clamped.xDp + clamped.widthDp <= 400.01f)
    }
}
