package com.tomenet.compose.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceGeometryTest {

    @Test
    fun clampAndSnapPane_keepsPaneWithinNormalizedBounds() {
        val outOfBounds = WindowPaneConfig(
            termIdx = 1,
            visible = true,
            x = 0.85f,
            y = -0.2f,
            width = 0.35f,
            height = 0.02f
        )
        val clamped = WorkspaceGeometry.clampAndSnapPane(outOfBounds, snapStep = 0.01f)
        assertTrue(clamped.x >= 0f && clamped.x + clamped.width <= 1.0001f)
        assertEquals(0f, clamped.y, 0.001f)
        assertEquals(WorkspaceGeometry.MIN_PANE_HEIGHT_FRAC, clamped.height, 0.001f)
    }

    @Test
    fun computeReflowGrid_computesBoundedColsAndRows() {
        val (cols, rows) = WorkspaceGeometry.computeReflowGrid(
            contentWidthPx = 640f,
            contentHeightPx = 300f,
            cellWidthPx = 8f,
            cellHeightPx = 15f
        )
        assertEquals(80, cols)
        assertEquals(20, rows)

        val (minCols, minRows) = WorkspaceGeometry.computeReflowGrid(50f, 20f, 10f, 10f)
        assertEquals(WorkspaceGeometry.MIN_SUB_COLS, minCols)
        assertEquals(WorkspaceGeometry.MIN_SUB_ROWS, minRows)
    }

    @Test
    fun computeAvailableWorkspaceHeightDp_reservesRoomForImeOrDockedKeyboard() {
        // Docked in-app keyboard reserves its height
        assertEquals(
            520f,
            WorkspaceGeometry.computeAvailableWorkspaceHeightDp(
                totalUsableHeightDp = 800f,
                topBarHeightDp = 40f,
                imeBottomInsetDp = 0f,
                inAppKeyboardMode = KeyboardDisplayMode.DOCKED,
                inAppDockHeightDp = 240f
            ),
            0.01f
        )

        // Overlay mode does not reduce workspace height
        assertEquals(
            760f,
            WorkspaceGeometry.computeAvailableWorkspaceHeightDp(
                totalUsableHeightDp = 800f,
                topBarHeightDp = 40f,
                imeBottomInsetDp = 0f,
                inAppKeyboardMode = KeyboardDisplayMode.OVERLAY,
                inAppDockHeightDp = 240f
            ),
            0.01f
        )

        // System IME takes precedence over docked keyboard
        assertEquals(
            440f,
            WorkspaceGeometry.computeAvailableWorkspaceHeightDp(
                totalUsableHeightDp = 800f,
                topBarHeightDp = 40f,
                imeBottomInsetDp = 320f,
                inAppKeyboardMode = KeyboardDisplayMode.DOCKED,
                inAppDockHeightDp = 240f
            ),
            0.01f
        )
    }

    @Test
    fun bringToFront_placesSelectedPaneAtHighestZIndex() {
        val profile = DefaultWindowLayouts.landscapeKeyboardOpen()
        val updated = WorkspaceGeometry.bringToFront(profile, 0)
        val maxZ = updated.panes.maxOf { it.zIndex }
        assertEquals(maxZ, updated.pane(0).zIndex)
    }
}
