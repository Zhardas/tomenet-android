package com.tomenet.compose.data

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

enum class SubWindowResizeMode {
    FONT_SCALE,
    GRID_REFLOW
}

enum class LayoutSlot {
    LANDSCAPE_KB_OPEN,
    LANDSCAPE_KB_CLOSED,
    PORTRAIT_KB_OPEN,
    PORTRAIT_KB_CLOSED
}

/**
 * Geometry and display configuration for one TomeNET terminal window (0..9).
 * Coordinates (x, y, width, height) are normalized [0f..1f] relative to the workspace bounds
 * (i.e. above the docked keyboard or system IME).
 */
data class WindowPaneConfig(
    val termIdx: Int,
    val visible: Boolean,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val zIndex: Int = termIdx,
    val resizeMode: SubWindowResizeMode = SubWindowResizeMode.FONT_SCALE,
    val reflowFontSizeSp: Float = 11f,
    val showTitleBar: Boolean = (termIdx != 0)
)

data class WindowLayoutProfile(
    val id: String,
    val name: String,
    val showBordersInPlayMode: Boolean = true,
    val showTitleBarsInPlayMode: Boolean = true,
    val bigMap: Boolean = false,
    val panes: List<WindowPaneConfig>
) {
    fun pane(termIdx: Int): WindowPaneConfig =
        panes.firstOrNull { it.termIdx == termIdx } ?: DefaultWindowLayouts.fallbackPane(termIdx)

    fun withUpdatedPane(updated: WindowPaneConfig): WindowLayoutProfile =
        copy(panes = panes.map { if (it.termIdx == updated.termIdx) updated else it })
}

data class WorkspaceProfilesBundle(
    val slotAssignments: Map<LayoutSlot, String>,
    val profiles: List<WindowLayoutProfile>
) {
    fun profileForSlot(slot: LayoutSlot): WindowLayoutProfile {
        val targetId = slotAssignments[slot]
        return profiles.firstOrNull { it.id == targetId }
            ?: profiles.firstOrNull()
            ?: DefaultWindowLayouts.landscapeKeyboardOpen()
    }

    fun updateProfile(updated: WindowLayoutProfile): WorkspaceProfilesBundle {
        val exists = profiles.any { it.id == updated.id }
        val nextList = if (exists) {
            profiles.map { if (it.id == updated.id) updated else it }
        } else {
            profiles + updated
        }
        return copy(profiles = nextList)
    }
}

/**
 * Pure workspace geometry calculations (unit-testable on JVM).
 */
object WorkspaceGeometry {
    const val MIN_PANE_WIDTH_FRAC = 0.12f
    const val MIN_PANE_HEIGHT_FRAC = 0.10f
    const val MIN_SUB_COLS = 16
    const val MAX_SUB_COLS = 160
    const val MIN_SUB_ROWS = 4
    const val MAX_SUB_ROWS = 80

    fun clampAndSnapPane(
        pane: WindowPaneConfig,
        snapStep: Float = 0.0f
    ): WindowPaneConfig {
        fun snap(v: Float): Float =
            if (snapStep > 0f) round(v / snapStep) * snapStep else v

        val w = snap(pane.width).coerceIn(MIN_PANE_WIDTH_FRAC, 1.0f)
        val h = snap(pane.height).coerceIn(MIN_PANE_HEIGHT_FRAC, 1.0f)
        val x = snap(pane.x).coerceIn(0f, max(0f, 1.0f - w))
        val y = snap(pane.y).coerceIn(0f, max(0f, 1.0f - h))
        return pane.copy(x = x, y = y, width = w, height = h)
    }

    /**
     * Computes grid (cols, rows) for a sub-window in GRID_REFLOW mode given pane content pixels
     * and measured monospace cell pixel width & height.
     */
    fun computeReflowGrid(
        contentWidthPx: Float,
        contentHeightPx: Float,
        cellWidthPx: Float,
        cellHeightPx: Float
    ): Pair<Int, Int> {
        if (contentWidthPx <= 0f || contentHeightPx <= 0f || cellWidthPx <= 0f || cellHeightPx <= 0f) {
            return 80 to 24
        }
        val cols = floor(contentWidthPx / cellWidthPx).toInt().coerceIn(MIN_SUB_COLS, MAX_SUB_COLS)
        val rows = floor(contentHeightPx / cellHeightPx).toInt().coerceIn(MIN_SUB_ROWS, MAX_SUB_ROWS)
        return cols to rows
    }

    /**
     * Computes effective vertical workspace height (in dp) after reserving space for either
     * the system IME or a docked in-app keyboard (overlay mode reserves 0 dp).
     */
    fun computeAvailableWorkspaceHeightDp(
        totalUsableHeightDp: Float,
        topBarHeightDp: Float,
        imeBottomInsetDp: Float,
        inAppKeyboardMode: KeyboardDisplayMode,
        inAppDockHeightDp: Float
    ): Float {
        val reservedBottom = when {
            imeBottomInsetDp > 0f -> imeBottomInsetDp
            inAppKeyboardMode == KeyboardDisplayMode.DOCKED -> inAppDockHeightDp
            else -> 0f
        }
        return max(120f, totalUsableHeightDp - topBarHeightDp - reservedBottom)
    }

    fun selectLayoutSlot(isLandscape: Boolean, keyboardOccupyingSpace: Boolean): LayoutSlot = when {
        isLandscape && keyboardOccupyingSpace -> LayoutSlot.LANDSCAPE_KB_OPEN
        isLandscape && !keyboardOccupyingSpace -> LayoutSlot.LANDSCAPE_KB_CLOSED
        !isLandscape && keyboardOccupyingSpace -> LayoutSlot.PORTRAIT_KB_OPEN
        else -> LayoutSlot.PORTRAIT_KB_CLOSED
    }

    fun bringToFront(profile: WindowLayoutProfile, termIdx: Int): WindowLayoutProfile {
        val maxZ = profile.panes.maxOfOrNull { it.zIndex } ?: 0
        val current = profile.pane(termIdx)
        if (current.zIndex == maxZ) return profile
        val updated = current.copy(zIndex = maxZ + 1)
        // Re-pack z-indices compactly (0..9) to avoid unbounded growth
        val sorted = profile.withUpdatedPane(updated).panes.sortedBy { it.zIndex }
        val repacked = sorted.mapIndexed { i, p -> p.copy(zIndex = i) }
        return profile.copy(panes = repacked)
    }
}

/**
 * Starter layout presets tailored for the TCL NXTPAPER 14 (14.3" 3:2 2400x1600 display).
 */
object DefaultWindowLayouts {
    fun defaultBundle(): WorkspaceProfilesBundle {
        val landKbOpen = landscapeKeyboardOpen()
        val landKbClosed = landscapeKeyboardClosed()
        val portKbOpen = portraitKeyboardOpen()
        val portKbClosed = portraitKeyboardClosed()
        return WorkspaceProfilesBundle(
            slotAssignments = mapOf(
                LayoutSlot.LANDSCAPE_KB_OPEN to landKbOpen.id,
                LayoutSlot.LANDSCAPE_KB_CLOSED to landKbClosed.id,
                LayoutSlot.PORTRAIT_KB_OPEN to portKbOpen.id,
                LayoutSlot.PORTRAIT_KB_CLOSED to portKbClosed.id
            ),
            profiles = listOf(landKbOpen, landKbClosed, portKbOpen, portKbClosed)
        )
    }

    fun fallbackPane(termIdx: Int): WindowPaneConfig = WindowPaneConfig(
        termIdx = termIdx,
        visible = (termIdx == 0),
        x = min(0.05f * termIdx, 0.55f),
        y = min(0.05f * termIdx, 0.55f),
        width = 0.40f,
        height = 0.35f,
        zIndex = termIdx
    )

    fun landscapeKeyboardOpen(): WindowLayoutProfile = WindowLayoutProfile(
        id = "preset_landscape_kb_open",
        name = "Landscape (Keyboard Open)",
        showBordersInPlayMode = true,
        showTitleBarsInPlayMode = true,
        bigMap = false,
        panes = listOf(
            // Main window large on left, Messages & Chat below/right, Inventory + Equipment right
            WindowPaneConfig(0, true, 0.00f, 0.00f, 0.64f, 0.72f, zIndex = 0, showTitleBar = false),
            WindowPaneConfig(1, true, 0.00f, 0.72f, 0.64f, 0.28f, zIndex = 1, resizeMode = SubWindowResizeMode.GRID_REFLOW, reflowFontSizeSp = 11f),
            WindowPaneConfig(2, true, 0.64f, 0.00f, 0.36f, 0.42f, zIndex = 2, resizeMode = SubWindowResizeMode.GRID_REFLOW, reflowFontSizeSp = 10f),
            WindowPaneConfig(3, false, 0.55f, 0.10f, 0.42f, 0.45f, zIndex = 3, resizeMode = SubWindowResizeMode.FONT_SCALE),
            WindowPaneConfig(4, true, 0.64f, 0.72f, 0.36f, 0.28f, zIndex = 4, resizeMode = SubWindowResizeMode.GRID_REFLOW, reflowFontSizeSp = 10f),
            WindowPaneConfig(5, true, 0.64f, 0.42f, 0.36f, 0.30f, zIndex = 5, resizeMode = SubWindowResizeMode.GRID_REFLOW, reflowFontSizeSp = 10f),
            WindowPaneConfig(6, false, 0.50f, 0.45f, 0.45f, 0.35f, zIndex = 6, resizeMode = SubWindowResizeMode.GRID_REFLOW, reflowFontSizeSp = 10f),
            WindowPaneConfig(7, false, 0.10f, 0.10f, 0.45f, 0.45f, zIndex = 7),
            WindowPaneConfig(8, false, 0.15f, 0.15f, 0.40f, 0.45f, zIndex = 8),
            WindowPaneConfig(9, false, 0.75f, 0.02f, 0.24f, 0.18f, zIndex = 9)
        )
    )

    fun landscapeKeyboardClosed(): WindowLayoutProfile = WindowLayoutProfile(
        id = "preset_landscape_kb_closed",
        name = "Landscape (Full / Hardware KB)",
        showBordersInPlayMode = true,
        showTitleBarsInPlayMode = true,
        bigMap = false,
        panes = listOf(
            WindowPaneConfig(0, true, 0.00f, 0.00f, 0.66f, 0.72f, zIndex = 0, showTitleBar = false),
            WindowPaneConfig(1, true, 0.00f, 0.72f, 0.44f, 0.28f, zIndex = 1, resizeMode = SubWindowResizeMode.GRID_REFLOW, reflowFontSizeSp = 11f),
            WindowPaneConfig(4, true, 0.44f, 0.72f, 0.22f, 0.28f, zIndex = 2, resizeMode = SubWindowResizeMode.GRID_REFLOW, reflowFontSizeSp = 10f),
            WindowPaneConfig(2, true, 0.66f, 0.00f, 0.34f, 0.38f, zIndex = 3, resizeMode = SubWindowResizeMode.GRID_REFLOW, reflowFontSizeSp = 10f),
            WindowPaneConfig(5, true, 0.66f, 0.38f, 0.34f, 0.32f, zIndex = 4, resizeMode = SubWindowResizeMode.GRID_REFLOW, reflowFontSizeSp = 10f),
            WindowPaneConfig(3, true, 0.66f, 0.70f, 0.34f, 0.30f, zIndex = 5, resizeMode = SubWindowResizeMode.FONT_SCALE),
            WindowPaneConfig(6, false, 0.50f, 0.40f, 0.44f, 0.32f, zIndex = 6, resizeMode = SubWindowResizeMode.GRID_REFLOW, reflowFontSizeSp = 10f),
            WindowPaneConfig(7, false, 0.10f, 0.10f, 0.45f, 0.45f, zIndex = 7),
            WindowPaneConfig(8, false, 0.15f, 0.15f, 0.40f, 0.45f, zIndex = 8),
            WindowPaneConfig(9, false, 0.75f, 0.02f, 0.24f, 0.18f, zIndex = 9)
        )
    )

    fun portraitKeyboardOpen(): WindowLayoutProfile = WindowLayoutProfile(
        id = "preset_portrait_kb_open",
        name = "Portrait (Keyboard Open)",
        showBordersInPlayMode = true,
        showTitleBarsInPlayMode = true,
        bigMap = false,
        panes = listOf(
            WindowPaneConfig(0, true, 0.00f, 0.00f, 1.00f, 0.54f, zIndex = 0, showTitleBar = false),
            WindowPaneConfig(1, true, 0.00f, 0.54f, 0.55f, 0.46f, zIndex = 1, resizeMode = SubWindowResizeMode.GRID_REFLOW, reflowFontSizeSp = 10f),
            WindowPaneConfig(2, true, 0.55f, 0.54f, 0.45f, 0.46f, zIndex = 2, resizeMode = SubWindowResizeMode.GRID_REFLOW, reflowFontSizeSp = 10f),
            WindowPaneConfig(3, false, 0.10f, 0.55f, 0.80f, 0.40f, zIndex = 3),
            WindowPaneConfig(4, false, 0.00f, 0.76f, 1.00f, 0.24f, zIndex = 4, resizeMode = SubWindowResizeMode.GRID_REFLOW, reflowFontSizeSp = 10f),
            WindowPaneConfig(5, false, 0.50f, 0.54f, 0.50f, 0.46f, zIndex = 5, resizeMode = SubWindowResizeMode.GRID_REFLOW, reflowFontSizeSp = 10f),
            WindowPaneConfig(6, false, 0.15f, 0.55f, 0.75f, 0.40f, zIndex = 6),
            WindowPaneConfig(7, false, 0.10f, 0.55f, 0.80f, 0.40f, zIndex = 7),
            WindowPaneConfig(8, false, 0.10f, 0.55f, 0.80f, 0.40f, zIndex = 8),
            WindowPaneConfig(9, false, 0.70f, 0.02f, 0.28f, 0.14f, zIndex = 9)
        )
    )

    fun portraitKeyboardClosed(): WindowLayoutProfile = WindowLayoutProfile(
        id = "preset_portrait_kb_closed",
        name = "Portrait (Full / Hardware KB)",
        showBordersInPlayMode = true,
        showTitleBarsInPlayMode = true,
        bigMap = false,
        panes = listOf(
            WindowPaneConfig(0, true, 0.00f, 0.00f, 1.00f, 0.48f, zIndex = 0, showTitleBar = false),
            WindowPaneConfig(1, true, 0.00f, 0.48f, 0.55f, 0.28f, zIndex = 1, resizeMode = SubWindowResizeMode.GRID_REFLOW, reflowFontSizeSp = 11f),
            WindowPaneConfig(4, true, 0.00f, 0.76f, 0.55f, 0.24f, zIndex = 2, resizeMode = SubWindowResizeMode.GRID_REFLOW, reflowFontSizeSp = 10f),
            WindowPaneConfig(2, true, 0.55f, 0.48f, 0.45f, 0.28f, zIndex = 3, resizeMode = SubWindowResizeMode.GRID_REFLOW, reflowFontSizeSp = 10f),
            WindowPaneConfig(5, true, 0.55f, 0.76f, 0.45f, 0.24f, zIndex = 4, resizeMode = SubWindowResizeMode.GRID_REFLOW, reflowFontSizeSp = 10f),
            WindowPaneConfig(3, false, 0.05f, 0.50f, 0.90f, 0.45f, zIndex = 5),
            WindowPaneConfig(6, false, 0.10f, 0.50f, 0.80f, 0.40f, zIndex = 6),
            WindowPaneConfig(7, false, 0.10f, 0.50f, 0.80f, 0.40f, zIndex = 7),
            WindowPaneConfig(8, false, 0.10f, 0.50f, 0.80f, 0.40f, zIndex = 8),
            WindowPaneConfig(9, false, 0.72f, 0.02f, 0.26f, 0.12f, zIndex = 9)
        )
    )
}
