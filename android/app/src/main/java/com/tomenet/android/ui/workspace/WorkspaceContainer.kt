package com.tomenet.android.ui.workspace

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.tomenet.android.data.SubWindowResizeMode
import com.tomenet.android.data.WindowLayoutProfile
import com.tomenet.android.data.WindowPaneConfig
import com.tomenet.android.data.WorkspaceGeometry
import com.tomenet.android.engine.SessionStatus
import com.tomenet.android.engine.TomeNetSession
import com.tomenet.android.ui.terminal.TerminalCanvas
import kotlin.math.roundToInt

/**
 * Multi-window workspace hosting TomeNET's 10 terminal windows (Term-0..Term-9).
 * Occupies the exact available area above the active keyboard / IME.
 */
@Composable
fun WorkspaceContainer(
    session: TomeNetSession,
    profile: WindowLayoutProfile,
    isEditMode: Boolean,
    selectedTermIdx: Int,
    onSelectTerm: (Int) -> Unit,
    onUpdatePane: (WindowPaneConfig) -> Unit,
    onBringToFront: (Int) -> Unit,
    onHideSubWindow: (Int) -> Unit,
    onToggleBigMap: () -> Unit,
    onTapPlaySurface: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val sessionStatus by session.status.collectAsState()
    val isSessionRunning = sessionStatus is SessionStatus.Running

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val workspaceWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val workspaceHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

        // Subtle alignment grid in Window Edit Mode
        if (isEditMode) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val steps = 20
                val gridColor = Color(0x2838BDF8)
                for (i in 1 until steps) {
                    val x = size.width * i / steps
                    val y = size.height * i / steps
                    drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                }
            }
        }

        val visiblePanes = profile.panes
            .filter { it.visible }
            .sortedBy { it.zIndex }

        for (pane in visiblePanes) {
            val snapshot by session.termFlow(pane.termIdx).collectAsState()
            val isSelected = isEditMode && (selectedTermIdx == pane.termIdx)

            val leftPx = (pane.x * workspaceWidthPx).roundToInt()
            val topPx = (pane.y * workspaceHeightPx).roundToInt()
            val widthDp = with(density) { (pane.width * workspaceWidthPx).toDp() }
            val heightDp = with(density) { (pane.height * workspaceHeightPx).toDp() }

            val latestPane by rememberUpdatedState(pane)
            val latestW by rememberUpdatedState(workspaceWidthPx)
            val latestH by rememberUpdatedState(workspaceHeightPx)

            val borderColor = when {
                isSelected -> Color(0xFF38BDF8)
                isEditMode -> Color(0xAA94A3B8)
                profile.showBordersInPlayMode -> Color(0xFF1E293B)
                else -> Color.Transparent
            }
            val borderWidth = if (isSelected) 2.dp else if (isEditMode) 1.5.dp else 1.dp

            val showHeader = isEditMode || (profile.showTitleBarsInPlayMode && pane.showTitleBar)

            Box(
                modifier = Modifier
                    .offset { IntOffset(leftPx, topPx) }
                    .size(width = widthDp, height = heightDp)
                    .zIndex(pane.zIndex.toFloat())
                    .clip(RoundedCornerShape(if (isEditMode) 4.dp else 2.dp))
                    .border(borderWidth, borderColor, RoundedCornerShape(if (isEditMode) 4.dp else 2.dp))
                    .background(Color.Black)
                    .then(
                        if (isEditMode) {
                            Modifier.pointerInput(pane.termIdx) {
                                detectDragGestures(
                                    onDragStart = {
                                        onSelectTerm(pane.termIdx)
                                        onBringToFront(pane.termIdx)
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        val cur = latestPane
                                        val dx = dragAmount.x / latestW
                                        val dy = dragAmount.y / latestH
                                        val moved = WorkspaceGeometry.clampAndSnapPane(
                                            cur.copy(x = cur.x + dx, y = cur.y + dy),
                                            snapStep = 0f
                                        )
                                        onUpdatePane(moved)
                                    },
                                    onDragEnd = {
                                        val cur = latestPane
                                        onUpdatePane(
                                            WorkspaceGeometry.clampAndSnapPane(cur, snapStep = 0.01f)
                                        )
                                    }
                                )
                            }
                        } else {
                            Modifier.clickable(
                                interactionSource = null,
                                indication = null
                            ) {
                                onTapPlaySurface()
                            }
                        }
                    )
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (showHeader) {
                        WindowPaneHeader(
                            pane = pane,
                            title = snapshot.title,
                            cols = snapshot.cols,
                            rows = snapshot.rows,
                            isEditMode = isEditMode,
                            isSelected = isSelected,
                            isBigMap = profile.bigMap,
                            onToggleResizeMode = {
                                val nextMode = if (pane.resizeMode == SubWindowResizeMode.FONT_SCALE) {
                                    SubWindowResizeMode.GRID_REFLOW
                                } else {
                                    SubWindowResizeMode.FONT_SCALE
                                }
                                onUpdatePane(pane.copy(resizeMode = nextMode))
                            },
                            onAdjustFontSp = { delta ->
                                val nextSp = (pane.reflowFontSizeSp + delta).coerceIn(7f, 24f)
                                onUpdatePane(pane.copy(reflowFontSizeSp = nextSp))
                            },
                            onToggleBigMap = onToggleBigMap,
                            onHide = { onHideSubWindow(pane.termIdx) },
                            onClickHeader = {
                                onSelectTerm(pane.termIdx)
                                onBringToFront(pane.termIdx)
                            }
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        TerminalCanvas(
                            snapshot = snapshot,
                            resizeMode = if (pane.termIdx == 0) SubWindowResizeMode.FONT_SCALE else pane.resizeMode,
                            reflowFontSizeSp = pane.reflowFontSizeSp,
                            isSessionRunning = isSessionRunning,
                            onRequestReflowResize = { cols, rows ->
                                session.resizeTerm(pane.termIdx, cols, rows)
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                // Bottom-right corner resize handle in Window Edit Mode
                if (isEditMode) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(30.dp)
                            .background(
                                if (isSelected) Color(0xDD0284C7) else Color(0xBB334155),
                                RoundedCornerShape(topStart = 8.dp)
                            )
                            .pointerInput(pane.termIdx, "resize") {
                                detectDragGestures(
                                    onDragStart = {
                                        onSelectTerm(pane.termIdx)
                                        onBringToFront(pane.termIdx)
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        val cur = latestPane
                                        val dw = dragAmount.x / latestW
                                        val dh = dragAmount.y / latestH
                                        val resized = WorkspaceGeometry.clampAndSnapPane(
                                            cur.copy(
                                                width = (cur.width + dw).coerceIn(
                                                    WorkspaceGeometry.MIN_PANE_WIDTH_FRAC,
                                                    1f - cur.x
                                                ),
                                                height = (cur.height + dh).coerceIn(
                                                    WorkspaceGeometry.MIN_PANE_HEIGHT_FRAC,
                                                    1f - cur.y
                                                )
                                            ),
                                            snapStep = 0f
                                        )
                                        onUpdatePane(resized)
                                    },
                                    onDragEnd = {
                                        val cur = latestPane
                                        onUpdatePane(
                                            WorkspaceGeometry.clampAndSnapPane(cur, snapStep = 0.01f)
                                        )
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.OpenWith,
                            contentDescription = "Resize window",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WindowPaneHeader(
    pane: WindowPaneConfig,
    title: String,
    cols: Int,
    rows: Int,
    isEditMode: Boolean,
    isSelected: Boolean,
    isBigMap: Boolean,
    onToggleResizeMode: () -> Unit,
    onAdjustFontSp: (Float) -> Unit,
    onToggleBigMap: () -> Unit,
    onHide: () -> Unit,
    onClickHeader: () -> Unit
) {
    val bg = when {
        isSelected -> Color(0xFF0369A1)
        isEditMode -> Color(0xFF1E293B)
        else -> Color(0xFF0F172A)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (isEditMode) 28.dp else 18.dp)
            .background(bg)
            .clickable { onClickHeader() }
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = if (isEditMode) "T${pane.termIdx}: $title (${cols}x${rows})" else title,
            color = Color(0xFFE2E8F0),
            fontSize = if (isEditMode) 11.sp else 10.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        if (isEditMode) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (pane.termIdx == 0) {
                    HeaderChip(
                        text = if (isBigMap) "80x46" else "80x24",
                        bg = Color(0xFF1E3A8A),
                        onClick = onToggleBigMap
                    )
                } else {
                    HeaderChip(
                        text = if (pane.resizeMode == SubWindowResizeMode.GRID_REFLOW) "Reflow" else "Scale",
                        bg = if (pane.resizeMode == SubWindowResizeMode.GRID_REFLOW) Color(0xFF065F46) else Color(0xFF334155),
                        onClick = onToggleResizeMode
                    )
                    if (pane.resizeMode == SubWindowResizeMode.GRID_REFLOW) {
                        HeaderChip(text = "A-", bg = Color(0xFF334155), onClick = { onAdjustFontSp(-1f) })
                        HeaderChip(text = "${pane.reflowFontSizeSp.roundToInt()}", bg = Color(0xFF1E293B), onClick = {})
                        HeaderChip(text = "A+", bg = Color(0xFF334155), onClick = { onAdjustFontSp(+1f) })
                    }
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Hide window",
                        tint = Color(0xFFFCA5A5),
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { onHide() }
                    )
                }
            }
        }
    }
}

@Composable
private fun HeaderChip(
    text: String,
    bg: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .clickable { onClick() }
            .padding(horizontal = 5.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}
