package com.tomenet.compose.ui.terminal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import com.tomenet.compose.data.SubWindowResizeMode
import com.tomenet.compose.data.WorkspaceGeometry
import com.tomenet.compose.engine.TerminalSnapshot
import kotlinx.coroutines.delay
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontEdging
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.Path
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Typeface

private const val FONT_MAP_VEIN = 1
private const val FONT_MAP_SOLID_X11 = 2
private const val FONT_MAP_SOLID_WIN = 127

private fun resolveMonospaceTypeface(): Typeface {
    val fm = FontMgr.default
    val candidates = listOf("Consolas", "Cascadia Mono", "DejaVu Sans Mono", "Courier New", "monospace")
    for (name in candidates) {
        val tf = fm.matchFamilyStyle(name, FontStyle.NORMAL)
        if (tf != null) return tf
    }
    return Typeface.makeEmpty()
}

/**
 * High-FPS Skia monospace grid renderer for Windows Desktop.
 * Implements the exact same signature and behavior as the Android TerminalCanvas so
 * WorkspaceContainer is shared 100% verbatim across Android and Windows.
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

    val typeface = remember { resolveMonospaceTypeface() }
    val skiaFont = remember(typeface) {
        Font(typeface, 14f).apply {
            edging = FontEdging.SUBPIXEL_ANTI_ALIAS
            isSubpixel = true
        }
    }
    val textPaint = remember {
        Paint().apply {
            isAntiAlias = true
            mode = PaintMode.FILL
        }
    }
    val bgPaint = remember {
        Paint().apply {
            isAntiAlias = false
            mode = PaintMode.FILL
        }
    }
    val cursorPaint = remember {
        Paint().apply {
            isAntiAlias = false
            mode = PaintMode.STROKE
            strokeWidth = 2.5f
            color = 0xFFEAB308.toInt()
        }
    }
    val cursorFillPaint = remember {
        Paint().apply {
            isAntiAlias = false
            mode = PaintMode.FILL
            color = 0x55EAB308
        }
    }
    val diamondPath = remember { Path() }
    val rowRunBuffer = remember { CharArray(256) }

    var measuredSize by remember { mutableIntStateOf(0) }
    var panePixelSize by remember { mutableStateOf(IntSize.Zero) }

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

        val fontPx = reflowFontSizeSp * density.fontScale * density.density
        skiaFont.size = fontPx
        skiaFont.scaleX = 1f
        val fm = skiaFont.metrics
        val cellH = (fm.descent - fm.ascent).coerceAtLeast(6f)
        val cellW = skiaFont.measureTextWidth("M").coerceAtLeast(4f)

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
            val sc = canvas.nativeCanvas

            val baseBg = if (bgPalette.isNotEmpty() && bgPalette[0] != 0) bgPalette[0] else 0xFF000000.toInt()
            bgPaint.color = baseBg
            sc.drawRect(Rect.makeLTRB(0f, 0f, canvasW, canvasH), bgPaint)

            if (cols <= 0 || rows <= 0 || chars.size < cols * rows || attrs.size < cols * rows) {
                return@drawIntoCanvas
            }

            val cellW: Float
            val cellH: Float
            val baselineOffset: Float

            if (resizeMode == SubWindowResizeMode.GRID_REFLOW && snapshot.termIdx != 0) {
                val fontPx = reflowFontSizeSp * density.fontScale * density.density
                skiaFont.size = fontPx
                skiaFont.scaleX = 1f
                val fm = skiaFont.metrics
                cellH = (fm.descent - fm.ascent).coerceAtLeast(6f)
                cellW = skiaFont.measureTextWidth("M").coerceAtLeast(4f)
                baselineOffset = -fm.ascent
            } else {
                cellW = canvasW / cols.toFloat()
                cellH = canvasH / rows.toFloat()

                skiaFont.scaleX = 1f
                skiaFont.size = cellH * 0.92f
                var fm = skiaFont.metrics
                val lineH = (fm.descent - fm.ascent).coerceAtLeast(1f)
                if (lineH > cellH) {
                    skiaFont.size = skiaFont.size * (cellH / lineH)
                    fm = skiaFont.metrics
                }
                val naturalW = skiaFont.measureTextWidth("M").coerceAtLeast(1f)
                skiaFont.scaleX = (cellW / naturalW).coerceIn(0.45f, 1.85f)
                baselineOffset = ((cellH - (fm.descent - fm.ascent)) * 0.5f) - fm.ascent
            }

            val maxVisibleRows = (canvasH / cellH).toInt().coerceAtLeast(0).coerceAtMost(rows)
            val maxVisibleCols = (canvasW / cellW).toInt().coerceAtLeast(0).coerceAtMost(cols)

            for (y in 0 until maxVisibleRows) {
                val rowBase = y * cols
                val top = y * cellH
                val bottom = top + cellH
                val baselineY = top + baselineOffset

                var x = 0
                while (x < maxVisibleCols) {
                    val idx = rowBase + x
                    val ch = chars[idx]
                    val attr = attrs[idx].toInt() and 0x3F
                    val fgColor = fgPalette[attr]
                    val bgColor = bgPalette[attr]

                    if (bgColor != baseBg && bgColor != 0) {
                        bgPaint.color = bgColor
                        sc.drawRect(Rect.makeLTRB(x * cellW, top, (x + 1) * cellW, bottom), bgPaint)
                    }

                    if (ch == FONT_MAP_SOLID_X11 || ch == FONT_MAP_SOLID_WIN) {
                        bgPaint.color = fgColor
                        sc.drawRect(Rect.makeLTRB(x * cellW, top, (x + 1) * cellW, bottom), bgPaint)
                        x++
                        continue
                    }

                    if (ch == FONT_MAP_VEIN) {
                        val left = x * cellW
                        val cx = left + cellW * 0.5f
                        val cy = top + cellH * 0.5f
                        val rx = cellW * 0.36f
                        val ry = cellH * 0.36f
                        diamondPath.reset()
                        diamondPath.moveTo(cx, cy - ry)
                        diamondPath.lineTo(cx + rx, cy)
                        diamondPath.lineTo(cx, cy + ry)
                        diamondPath.lineTo(cx - rx, cy)
                        diamondPath.closePath()
                        bgPaint.color = fgColor
                        sc.drawPath(diamondPath, bgPaint)
                        x++
                        continue
                    }

                    if (ch == 0 || ch == 32) {
                        x++
                        continue
                    }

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
                            sc.drawRect(Rect.makeLTRB(x * cellW, top, (x + 1) * cellW, bottom), bgPaint)
                        }
                        rowRunBuffer[runLen++] = c2.toChar()
                        x++
                    }

                    if (runLen > 0) {
                        textPaint.color = fgColor
                        sc.drawString(
                            String(rowRunBuffer, 0, runLen),
                            startX * cellW,
                            baselineY,
                            skiaFont,
                            textPaint
                        )
                    } else {
                        if (ch in 33..0xFFFF) {
                            textPaint.color = fgColor
                            sc.drawString(
                                ch.toChar().toString(),
                                x * cellW,
                                baselineY,
                                skiaFont,
                                textPaint
                            )
                        }
                        x++
                    }
                }
            }

            if (snapshot.cursorVisible &&
                snapshot.cursorX in 0 until cols &&
                snapshot.cursorY in 0 until rows
            ) {
                val cx = snapshot.cursorX * cellW
                val cy = snapshot.cursorY * cellH
                sc.drawRect(Rect.makeLTRB(cx, cy, cx + cellW, cy + cellH), cursorFillPaint)
                sc.drawRect(Rect.makeLTRB(cx + 1f, cy + 1f, cx + cellW - 1f, cy + cellH - 1f), cursorPaint)
            }
        }
    }
}
