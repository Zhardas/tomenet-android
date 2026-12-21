package com.tomenet.android.ui.terminal

import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import com.tomenet.android.data.SubWindowResizeMode
import com.tomenet.android.data.WorkspaceGeometry
import com.tomenet.android.engine.TerminalSnapshot
import kotlinx.coroutines.delay

private const val FONT_MAP_VEIN = 1
private const val FONT_MAP_SOLID_X11 = 2
private const val FONT_MAP_SOLID_WIN = 127

/**
 * High-FPS monospace grid renderer for a single TomeNET terminal window (0..9).
 * Supports both FONT_SCALE (fits fixed cols x rows into pane) and GRID_REFLOW
 * (fixed font size in sp, dynamically computes cols x rows and triggers Term_resize).
 */
@Composable
fun TerminalCanvas(
    snapshot: TerminalSnapshot,
    resizeMode: SubWindowResizeMode,
    reflowFontSizeSp: Float,
    isSessionRunning: Boolean,
    onRequestReflowResize: (cols: Int, rows: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current

    val textPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            isSubpixelText = true
        }
    }
    val bgPaint = remember {
        Paint().apply { style = Paint.Style.FILL }
    }
    val cursorPaint = remember {
        Paint().apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = 0xFFEAB308.toInt()
        }
    }
    val cursorFillPaint = remember {
        Paint().apply {
            style = Paint.Style.FILL
            color = 0x55EAB308
        }
    }
    val diamondPath = remember { Path() }
    val rowRunBuffer = remember { CharArray(256) }

    var measuredSize by remember { mutableIntStateOf(0) }
    var panePixelSize by remember { androidx.compose.runtime.mutableStateOf(IntSize.Zero) }

    // Debounced dynamic Term_resize when a sub-window is in GRID_REFLOW mode
    LaunchedEffect(
        isSessionRunning,
        snapshot.termIdx,
        snapshot.visible,
        resizeMode,
        reflowFontSizeSp,
        panePixelSize.width,
        panePixelSize.height
    ) {
        if (!isSessionRunning || !snapshot.visible) return@LaunchedEffect
        if (snapshot.termIdx == 0 || resizeMode != SubWindowResizeMode.GRID_REFLOW) return@LaunchedEffect
        if (panePixelSize.width <= 0 || panePixelSize.height <= 0) return@LaunchedEffect

        val fontPx = with(density) { reflowFontSizeSp * fontScale * this.density }
        textPaint.textSize = fontPx
        textPaint.textScaleX = 1f
        val fm = textPaint.fontMetrics
        val cellH = (fm.descent - fm.ascent).coerceAtLeast(6f)
        val cellW = textPaint.measureText("M").coerceAtLeast(4f)

        val (targetCols, targetRows) = WorkspaceGeometry.computeReflowGrid(
            contentWidthPx = panePixelSize.width.toFloat(),
            contentHeightPx = panePixelSize.height.toFloat(),
            cellWidthPx = cellW,
            cellHeightPx = cellH
        )
        if (targetCols != snapshot.cols || targetRows != snapshot.rows) {
            delay(90L)
            onRequestReflowResize(targetCols, targetRows)
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { newSize ->
                panePixelSize = newSize
                measuredSize++
            }
    ) {
        val canvasW = size.width
        val canvasH = size.height
        val cols = snapshot.cols
        val rows = snapshot.rows
        val chars = snapshot.chars
        val attrs = snapshot.attrs
        val fgPalette = snapshot.fgPalette
        val bgPalette = snapshot.bgPalette

        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas

            // Base black/palette-0 background
            val baseBg = if (bgPalette.isNotEmpty() && bgPalette[0] != 0) bgPalette[0] else 0xFF000000.toInt()
            bgPaint.color = baseBg
            nc.drawRect(0f, 0f, canvasW, canvasH, bgPaint)

            if (cols <= 0 || rows <= 0 || chars.size < cols * rows || attrs.size < cols * rows) {
                return@drawIntoCanvas
            }

            val cellW: Float
            val cellH: Float
            val offsetX: Float
            val offsetY: Float
            val baselineOffset: Float

            if (resizeMode == SubWindowResizeMode.GRID_REFLOW && snapshot.termIdx != 0) {
                val fontPx = reflowFontSizeSp * density.fontScale * density.density
                textPaint.textSize = fontPx
                textPaint.textScaleX = 1f
                val fm = textPaint.fontMetrics
                cellH = (fm.descent - fm.ascent).coerceAtLeast(6f)
                cellW = textPaint.measureText("M").coerceAtLeast(4f)
                offsetX = 0f
                offsetY = 0f
                baselineOffset = -fm.ascent
            } else {
                cellW = canvasW / cols.toFloat()
                cellH = canvasH / rows.toFloat()

                // Size font vertically to cellH, then scale horizontally to match exact cellW
                textPaint.textScaleX = 1f
                textPaint.textSize = cellH * 0.92f
                var fm = textPaint.fontMetrics
                val lineH = (fm.descent - fm.ascent).coerceAtLeast(1f)
                if (lineH > cellH) {
                    textPaint.textSize = textPaint.textSize * (cellH / lineH)
                    fm = textPaint.fontMetrics
                }
                val naturalW = textPaint.measureText("M").coerceAtLeast(1f)
                textPaint.textScaleX = (cellW / naturalW).coerceIn(0.45f, 1.85f)
                offsetX = 0f
                offsetY = 0f
                baselineOffset = ((cellH - (fm.descent - fm.ascent)) * 0.5f) - fm.ascent
            }

            val maxVisibleRows = ((canvasH - offsetY) / cellH).toInt().coerceAtLeast(0).coerceAtMost(rows)
            val maxVisibleCols = ((canvasW - offsetX) / cellW).toInt().coerceAtLeast(0).coerceAtMost(cols)

            for (y in 0 until maxVisibleRows) {
                val rowBase = y * cols
                val top = offsetY + y * cellH
                val bottom = top + cellH
                val baselineY = top + baselineOffset

                var x = 0
                while (x < maxVisibleCols) {
                    val idx = rowBase + x
                    val ch = chars[idx]
                    val attr = attrs[idx].toInt() and 0x3F
                    val fgColor = fgPalette[attr]
                    val bgColor = bgPalette[attr]

                    // Extended background cell fill if different from base background
                    if (bgColor != baseBg && bgColor != 0) {
                        bgPaint.color = bgColor
                        nc.drawRect(offsetX + x * cellW, top, offsetX + (x + 1) * cellW, bottom, bgPaint)
                    }

                    // Special TomeNET X11 solid wall / HP-bar block glyph
                    if (ch == FONT_MAP_SOLID_X11 || ch == FONT_MAP_SOLID_WIN) {
                        bgPaint.color = fgColor
                        nc.drawRect(offsetX + x * cellW, top, offsetX + (x + 1) * cellW, bottom, bgPaint)
                        x++
                        continue
                    }

                    // Special TomeNET vein diamond glyph
                    if (ch == FONT_MAP_VEIN) {
                        val left = offsetX + x * cellW
                        val cx = left + cellW * 0.5f
                        val cy = top + cellH * 0.5f
                        val rx = cellW * 0.36f
                        val ry = cellH * 0.36f
                        diamondPath.reset()
                        diamondPath.moveTo(cx, cy - ry)
                        diamondPath.lineTo(cx + rx, cy)
                        diamondPath.lineTo(cx, cy + ry)
                        diamondPath.lineTo(cx - rx, cy)
                        diamondPath.close()
                        bgPaint.color = fgColor
                        nc.drawPath(diamondPath, bgPaint)
                        x++
                        continue
                    }

                    // Skip blank spaces with base background
                    if (ch == 0 || ch == 32) {
                        x++
                        continue
                    }

                    // Batch contiguous printable ASCII glyphs sharing the same attr into a single drawText call
                    val startX = x
                    var runLen = 0
                    while (x < maxVisibleCols && runLen < rowRunBuffer.size) {
                        val c2 = chars[rowBase + x]
                        val a2 = attrs[rowBase + x].toInt() and 0x3F
                        if (a2 != attr) break
                        if (c2 == FONT_MAP_SOLID_X11 || c2 == FONT_MAP_SOLID_WIN || c2 == FONT_MAP_VEIN) break
                        if (c2 < 32 || c2 > 126) break

                        val bg2 = bgPalette[a2]
                        if (x > startX && bg2 != baseBg && bg2 != 0) {
                            bgPaint.color = bg2
                            nc.drawRect(offsetX + x * cellW, top, offsetX + (x + 1) * cellW, bottom, bgPaint)
                        }
                        rowRunBuffer[runLen++] = c2.toChar()
                        x++
                    }

                    if (runLen > 0) {
                        textPaint.color = fgColor
                        nc.drawText(
                            rowRunBuffer,
                            0,
                            runLen,
                            offsetX + startX * cellW,
                            baselineY,
                            textPaint
                        )
                    } else {
                        // Fallback for non-ASCII character
                        if (ch in 33..0xFFFF) {
                            textPaint.color = fgColor
                            rowRunBuffer[0] = ch.toChar()
                            nc.drawText(rowRunBuffer, 0, 1, offsetX + x * cellW, baselineY, textPaint)
                        }
                        x++
                    }
                }
            }

            // Draw software cursor
            if (snapshot.cursorVisible &&
                snapshot.cursorX in 0 until cols &&
                snapshot.cursorY in 0 until rows
            ) {
                val cx = offsetX + snapshot.cursorX * cellW
                val cy = offsetY + snapshot.cursorY * cellH
                nc.drawRect(cx, cy, cx + cellW, cy + cellH, cursorFillPaint)
                nc.drawRect(cx + 1f, cy + 1f, cx + cellW - 1f, cy + cellH - 1f, cursorPaint)
            }
        }
    }
}
