package com.tomenet.compose.ui.keyboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.tomenet.compose.data.AppKeyAction
import com.tomenet.compose.data.KeyActionType
import com.tomenet.compose.data.KeyButtonConfig
import com.tomenet.compose.data.KeyButtonStyle
import com.tomenet.compose.data.KeyboardDisplayMode
import com.tomenet.compose.data.KeyboardGeometry
import com.tomenet.compose.data.KeyboardLayer
import com.tomenet.compose.data.KeyboardProfile
import com.tomenet.compose.engine.KeyEncoder
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.roundToInt

enum class StickyModifierState {
    OFF,
    ONE_SHOT,
    LOCKED
}

data class StickyModifiers(
    val ctrl: StickyModifierState = StickyModifierState.OFF,
    val shift: StickyModifierState = StickyModifierState.OFF,
    val alt: StickyModifierState = StickyModifierState.OFF
) {
    val isCtrlActive: Boolean get() = ctrl != StickyModifierState.OFF
    val isShiftActive: Boolean get() = shift != StickyModifierState.OFF
    val isAltActive: Boolean get() = alt != StickyModifierState.OFF

    fun consumeOneShot(): StickyModifiers = StickyModifiers(
        ctrl = if (ctrl == StickyModifierState.ONE_SHOT) StickyModifierState.OFF else ctrl,
        shift = if (shift == StickyModifierState.ONE_SHOT) StickyModifierState.OFF else shift,
        alt = if (alt == StickyModifierState.ONE_SHOT) StickyModifierState.OFF else alt
    )

    fun toggle(which: String): StickyModifiers = when (which.uppercase()) {
        "CTRL" -> copy(ctrl = nextState(ctrl))
        "SHIFT" -> copy(shift = nextState(shift))
        "ALT" -> copy(alt = nextState(alt))
        else -> this
    }

    private fun nextState(s: StickyModifierState): StickyModifierState = when (s) {
        StickyModifierState.OFF -> StickyModifierState.ONE_SHOT
        StickyModifierState.ONE_SHOT -> StickyModifierState.LOCKED
        StickyModifierState.LOCKED -> StickyModifierState.OFF
    }
}

/**
 * Customizable in-app keyboard supporting both Docked (resizable bottom height reserving workspace
 * room) and Translucent Overlay modes, plus interactive visual button editing (create, move, resize,
 * duplicate, delete, edit visuals/actions, switch layers).
 */
@Composable
fun CustomKeyboardHost(
    profile: KeyboardProfile,
    isEditMode: Boolean,
    selectedButtonId: String?,
    stickyModifiers: StickyModifiers,
    onSelectButton: (String?) -> Unit,
    onOpenInspector: (KeyButtonConfig) -> Unit,
    onUpdateProfile: (KeyboardProfile) -> Unit,
    onToggleModifier: (String) -> Unit,
    onConsumeOneShotModifiers: () -> Unit,
    onSendInput: (KeyEncoder.EncodedInput) -> Unit,
    onAppAction: (AppKeyAction, String?) -> Unit,
    onExitEditMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val isOverlay = profile.displayMode == KeyboardDisplayMode.OVERLAY
    val currentLayer = profile.currentLayer()
    val latestProfile by rememberUpdatedState(profile)

    val containerBg = when {
        isEditMode -> Color(0xCC0B1120)
        isOverlay -> Color.Transparent
        else -> Color(0xFF0A0F1A)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (isOverlay) Modifier.fillMaxSize() else Modifier.height(profile.dockHeightDp.dp))
            .background(containerBg)
    ) {
        // Resizable dock height drag handle in Docked mode
        if (!isOverlay) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .background(if (isEditMode) Color(0xFF0369A1) else Color(0xFF1E293B))
                    .pointerInput("dock_resize") {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            val deltaDp = with(density) { -dragAmount.y.toDp().value }
                            val cur = latestProfile
                            val nextH = (cur.dockHeightDp + deltaDp).coerceIn(132f, 500f)
                            onUpdateProfile(cur.copy(dockHeightDp = nextH))
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.DragHandle,
                    contentDescription = "Resize keyboard dock height",
                    tint = Color(0xFF94A3B8),
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // Inline Keyboard Editor toolbar
        if (isEditMode) {
            val selectedButton = currentLayer.buttons.firstOrNull { it.id == selectedButtonId }
            KeyboardEditorToolbar(
                profile = profile,
                selectedButton = selectedButton,
                onSelectLayer = { layerId ->
                    onSelectButton(null)
                    onUpdateProfile(profile.copy(activeLayerId = layerId))
                },
                onAddLayer = {
                    val newId = "layer_${UUID.randomUUID().toString().take(6)}"
                    val newLayer = KeyboardLayer(newId, "Layer ${profile.layers.size + 1}", emptyList())
                    onSelectButton(null)
                    onUpdateProfile(profile.copy(layers = profile.layers + newLayer, activeLayerId = newId))
                },
                onAddButton = { isDpad ->
                    val maxZ = (currentLayer.buttons.maxOfOrNull { it.zIndex } ?: 0) + 1
                    val newBtn = if (isDpad) {
                        KeyButtonConfig(
                            label = "8-WAY",
                            subLabel = "Shift=Run",
                            xDp = 24f,
                            yDp = 16f,
                            widthDp = 172f,
                            heightDp = 172f,
                            zIndex = maxZ,
                            actionType = KeyActionType.DPAD_8WAY,
                            value = ".",
                            repeatOnHold = true,
                            style = KeyButtonStyle(
                                fontSizeSp = 14f,
                                bgColorArgb = 0xFF0F172A,
                                borderColorArgb = 0xFF38BDF8,
                                cornerRadiusDp = 16f
                            )
                        )
                    } else {
                        KeyButtonConfig(
                            label = "Key",
                            subLabel = "",
                            xDp = 28f,
                            yDp = 20f,
                            widthDp = 68f,
                            heightDp = 46f,
                            zIndex = maxZ,
                            actionType = KeyActionType.KEY_CHAR,
                            value = "a"
                        )
                    }
                    onUpdateProfile(profile.updateCurrentLayer { it.copy(buttons = it.buttons + newBtn) })
                    onSelectButton(newBtn.id)
                    if (!isDpad) onOpenInspector(newBtn)
                },
                onEditSelected = {
                    if (selectedButton != null) onOpenInspector(selectedButton)
                },
                onDuplicateSelected = {
                    if (selectedButton != null) {
                        val maxZ = (currentLayer.buttons.maxOfOrNull { it.zIndex } ?: 0) + 1
                        val copy = selectedButton.copy(
                            id = UUID.randomUUID().toString(),
                            xDp = selectedButton.xDp + 16f,
                            yDp = selectedButton.yDp + 16f,
                            zIndex = maxZ
                        )
                        onUpdateProfile(profile.updateCurrentLayer { it.copy(buttons = it.buttons + copy) })
                        onSelectButton(copy.id)
                    }
                },
                onDeleteSelected = {
                    if (selectedButton != null) {
                        onUpdateProfile(profile.updateCurrentLayer { layer ->
                            layer.copy(buttons = layer.buttons.filterNot { it.id == selectedButton.id })
                        })
                        onSelectButton(null)
                    }
                },
                onCycleSnap = {
                    val nextSnap = when (profile.snapGridDp.roundToInt()) {
                        0 -> 4f
                        4 -> 8f
                        8 -> 16f
                        else -> 0f
                    }
                    onUpdateProfile(profile.copy(snapGridDp = nextSnap))
                },
                onDone = onExitEditMode
            )
        }

        // Main freeform button canvas
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val canvasWidthDp = maxWidth.value.coerceAtLeast(100f)
            val canvasHeightDp = maxHeight.value.coerceAtLeast(80f)
            val latestCanvasW by rememberUpdatedState(canvasWidthDp)
            val latestCanvasH by rememberUpdatedState(canvasHeightDp)

            // Snap grid dots in Edit Mode
            if (isEditMode && profile.snapGridDp >= 4f) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val stepPx = with(density) { (profile.snapGridDp * 2f).dp.toPx() }.coerceAtLeast(12f)
                    val dotColor = Color(0x3394A3B8)
                    var y = stepPx
                    while (y < size.height) {
                        var x = stepPx
                        while (x < size.width) {
                            drawCircle(dotColor, radius = 1.5f, center = Offset(x, y))
                            x += stepPx
                        }
                        y += stepPx
                    }
                }
            }

            val buttons = currentLayer.buttons.sortedBy { it.zIndex }
            for (btn in buttons) {
                val isSelected = isEditMode && (btn.id == selectedButtonId)
                val latestBtn by rememberUpdatedState(btn)
                val effectiveAlpha = if (isOverlay && !isEditMode) {
                    (btn.style.alpha * profile.overlayAlpha).coerceIn(0.15f, 1f)
                } else {
                    btn.style.alpha
                }

                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                with(density) { btn.xDp.dp.roundToPx() },
                                with(density) { btn.yDp.dp.roundToPx() }
                            )
                        }
                        .size(width = btn.widthDp.dp, height = btn.heightDp.dp)
                        .zIndex(if (isSelected) 1000f else btn.zIndex.toFloat())
                ) {
                    if (isEditMode) {
                        EditableButtonWrapper(
                            btn = btn,
                            isSelected = isSelected,
                            onSelect = { onSelectButton(btn.id) },
                            onDoubleTapEdit = {
                                onSelectButton(btn.id)
                                onOpenInspector(latestBtn)
                            },
                            onDragMove = { dxPx, dyPx ->
                                val cur = latestBtn
                                val prof = latestProfile
                                val dxDp = with(density) { dxPx.toDp().value }
                                val dyDp = with(density) { dyPx.toDp().value }
                                val moved = KeyboardGeometry.clampAndSnapButton(
                                    cur.copy(xDp = cur.xDp + dxDp, yDp = cur.yDp + dyDp),
                                    canvasWidthDp = latestCanvasW,
                                    canvasHeightDp = latestCanvasH,
                                    snapGridDp = 0f
                                )
                                onUpdateProfile(prof.updateCurrentLayer { layer ->
                                    layer.copy(buttons = layer.buttons.map { if (it.id == cur.id) moved else it })
                                })
                            },
                            onDragMoveEnd = {
                                val cur = latestBtn
                                val prof = latestProfile
                                val snapped = KeyboardGeometry.clampAndSnapButton(
                                    cur,
                                    canvasWidthDp = latestCanvasW,
                                    canvasHeightDp = latestCanvasH,
                                    snapGridDp = prof.snapGridDp
                                )
                                onUpdateProfile(prof.updateCurrentLayer { layer ->
                                    layer.copy(buttons = layer.buttons.map { if (it.id == cur.id) snapped else it })
                                })
                            },
                            onDragResize = { dwPx, dhPx ->
                                val cur = latestBtn
                                val prof = latestProfile
                                val dwDp = with(density) { dwPx.toDp().value }
                                val dhDp = with(density) { dhPx.toDp().value }
                                val resized = KeyboardGeometry.clampAndSnapButton(
                                    cur.copy(widthDp = cur.widthDp + dwDp, heightDp = cur.heightDp + dhDp),
                                    canvasWidthDp = latestCanvasW,
                                    canvasHeightDp = latestCanvasH,
                                    snapGridDp = 0f
                                )
                                onUpdateProfile(prof.updateCurrentLayer { layer ->
                                    layer.copy(buttons = layer.buttons.map { if (it.id == cur.id) resized else it })
                                })
                            },
                            onDragResizeEnd = {
                                val cur = latestBtn
                                val prof = latestProfile
                                val snapped = KeyboardGeometry.clampAndSnapButton(
                                    cur,
                                    canvasWidthDp = latestCanvasW,
                                    canvasHeightDp = latestCanvasH,
                                    snapGridDp = prof.snapGridDp
                                )
                                onUpdateProfile(prof.updateCurrentLayer { layer ->
                                    layer.copy(buttons = layer.buttons.map { if (it.id == cur.id) snapped else it })
                                })
                            }
                        ) {
                            KeyButtonVisual(
                                btn = btn,
                                isPressed = false,
                                stickyState = modifierStateFor(btn, stickyModifiers),
                                alphaOverride = effectiveAlpha
                            )
                        }
                    } else if (btn.actionType == KeyActionType.DPAD_8WAY) {
                        RoguelikeDpad8Way(
                            btn = btn,
                            alphaOverride = effectiveAlpha,
                            stickyModifiers = stickyModifiers,
                            onSendDirection = { dir ->
                                val input = if (dir == 5) {
                                    val centerKey = btn.value.ifEmpty { "." }
                                    KeyEncoder.encodeChar(centerKey[0])
                                } else {
                                    KeyEncoder.encodeRoguelikeDirection(
                                        dir = dir,
                                        ctrl = stickyModifiers.isCtrlActive || btn.ctrl,
                                        shift = stickyModifiers.isShiftActive || btn.shift,
                                        alt = stickyModifiers.isAltActive || btn.alt
                                    )
                                }
                                onSendInput(input)
                                onConsumeOneShotModifiers()
                            }
                        )
                    } else {
                        PlayModeKeyButton(
                            btn = btn,
                            alphaOverride = effectiveAlpha,
                            stickyModifiers = stickyModifiers,
                            onTrigger = {
                                dispatchButtonAction(
                                    btn = btn,
                                    stickyModifiers = stickyModifiers,
                                    onToggleModifier = onToggleModifier,
                                    onConsumeOneShotModifiers = onConsumeOneShotModifiers,
                                    onSendInput = onSendInput,
                                    onAppAction = onAppAction
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

private fun modifierStateFor(btn: KeyButtonConfig, sticky: StickyModifiers): StickyModifierState {
    if (btn.actionType != KeyActionType.MODIFIER_STICKY) return StickyModifierState.OFF
    return when (btn.value.uppercase()) {
        "CTRL" -> sticky.ctrl
        "SHIFT" -> sticky.shift
        "ALT" -> sticky.alt
        else -> StickyModifierState.OFF
    }
}

private fun dispatchButtonAction(
    btn: KeyButtonConfig,
    stickyModifiers: StickyModifiers,
    onToggleModifier: (String) -> Unit,
    onConsumeOneShotModifiers: () -> Unit,
    onSendInput: (KeyEncoder.EncodedInput) -> Unit,
    onAppAction: (AppKeyAction, String?) -> Unit
) {
    val ctrl = btn.ctrl || stickyModifiers.isCtrlActive
    val shift = btn.shift || stickyModifiers.isShiftActive
    val alt = btn.alt || stickyModifiers.isAltActive

    when (btn.actionType) {
        KeyActionType.MODIFIER_STICKY -> {
            onToggleModifier(btn.value)
        }
        KeyActionType.KEY_CHAR -> {
            val ch = btn.value.firstOrNull() ?: return
            onSendInput(KeyEncoder.encodeChar(ch, ctrl = ctrl, shift = shift, alt = alt))
            onConsumeOneShotModifiers()
        }
        KeyActionType.KEY_SPECIAL -> {
            onSendInput(KeyEncoder.encodeSpecialToken(btn.value, ctrl = ctrl, shift = shift, alt = alt))
            onConsumeOneShotModifiers()
        }
        KeyActionType.MACRO_SEQUENCE -> {
            onSendInput(KeyEncoder.encodeMacroSequence(btn.value))
            onConsumeOneShotModifiers()
        }
        KeyActionType.APP_ACTION -> {
            val parts = btn.value.split(':', limit = 2)
            val action = runCatching { AppKeyAction.valueOf(parts[0]) }.getOrNull() ?: return
            val arg = parts.getOrNull(1)
            onAppAction(action, arg)
        }
        KeyActionType.DPAD_8WAY -> Unit
    }
}

@Composable
private fun PlayModeKeyButton(
    btn: KeyButtonConfig,
    alphaOverride: Float,
    stickyModifiers: StickyModifiers,
    onTrigger: () -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val latestTrigger by rememberUpdatedState(onTrigger)
    val latestRepeat by rememberUpdatedState(btn.repeatOnHold)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(btn.id) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    pressed = true
                    latestTrigger()

                    var repeatJob: Job? = null
                    if (latestRepeat) {
                        repeatJob = scope.launch {
                            delay(280L)
                            while (isActive) {
                                latestTrigger()
                                delay(75L)
                            }
                        }
                    }

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.all { !it.pressed }) break
                        }
                    } finally {
                        repeatJob?.cancel()
                        pressed = false
                    }
                }
            }
    ) {
        KeyButtonVisual(
            btn = btn,
            isPressed = pressed,
            stickyState = modifierStateFor(btn, stickyModifiers),
            alphaOverride = alphaOverride
        )
    }
}

@Composable
private fun RoguelikeDpad8Way(
    btn: KeyButtonConfig,
    alphaOverride: Float,
    stickyModifiers: StickyModifiers,
    onSendDirection: (Int) -> Unit
) {
    val scope = rememberCoroutineScope()
    val latestSend by rememberUpdatedState(onSendDirection)
    val latestRepeat by rememberUpdatedState(btn.repeatOnHold)
    var activeDir by remember { mutableIntStateOf(0) }

    val shape = RoundedCornerShape(btn.style.cornerRadiusDp.dp)
    val bgColor = Color(btn.style.bgColorArgb.toInt())
    val pressedColor = Color(btn.style.pressedBgColorArgb.toInt())
    val borderColor = Color(btn.style.borderColorArgb.toInt())
    val textColor = Color(btn.style.textColorArgb.toInt())

    // 3x3 sector labels mapping to roguelike keypad 7 8 9 / 4 5 6 / 1 2 3
    val sectors = remember(btn.value) {
        listOf(
            7 to "↖", 8 to "↑", 9 to "↗",
            4 to "←", 5 to btn.value.ifEmpty { "." }, 6 to "→",
            1 to "↙", 2 to "↓", 3 to "↘"
        )
    }

    fun offsetToDir(pos: Offset, w: Float, h: Float): Int {
        if (w <= 0f || h <= 0f) return 5
        val col = ((pos.x / w) * 3f).toInt().coerceIn(0, 2)
        val row = ((pos.y / h) * 3f).toInt().coerceIn(0, 2)
        return when (row * 3 + col) {
            0 -> 7
            1 -> 8
            2 -> 9
            3 -> 4
            4 -> 5
            5 -> 6
            6 -> 1
            7 -> 2
            else -> 3
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .alpha(alphaOverride)
            .clip(shape)
            .background(bgColor)
            .border(btn.style.borderWidthDp.dp, borderColor, shape)
            .pointerInput(btn.id) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    var currentDir = offsetToDir(down.position, size.width.toFloat(), size.height.toFloat())
                    activeDir = currentDir
                    latestSend(currentDir)

                    var repeatJob: Job? = null
                    if (latestRepeat) {
                        repeatJob = scope.launch {
                            delay(250L)
                            while (isActive) {
                                val d = activeDir
                                if (d in 1..9) latestSend(d)
                                delay(80L)
                            }
                        }
                    }

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: break
                            if (!change.pressed) break
                            change.consume()
                            val nextDir = offsetToDir(change.position, size.width.toFloat(), size.height.toFloat())
                            if (nextDir != currentDir) {
                                currentDir = nextDir
                                activeDir = nextDir
                                latestSend(nextDir)
                            }
                        }
                    } finally {
                        repeatJob?.cancel()
                        activeDir = 0
                    }
                }
            }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            for (r in 0..2) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    for (c in 0..2) {
                        val (dir, sym) = sectors[r * 3 + c]
                        val isActive = (activeDir == dir)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .border(0.5.dp, borderColor.copy(alpha = 0.35f))
                                .background(if (isActive) pressedColor else Color.Transparent),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically)
                            ) {
                                val symSize = btn.style.fontSizeSp + 3f
                                Text(
                                    text = sym,
                                    color = if (stickyModifiers.isShiftActive && dir != 5) Color(0xFFFDE047) else textColor,
                                    fontSize = symSize.sp,
                                    lineHeight = (symSize * 1.1f).sp,
                                    fontWeight = FontWeight.Bold,
                                    style = TextStyle(
                                        lineHeightStyle = LineHeightStyle(
                                            alignment = LineHeightStyle.Alignment.Center,
                                            trim = LineHeightStyle.Trim.None
                                        )
                                    )
                                )
                                if (dir == 5 && stickyModifiers.isShiftActive) {
                                    Text(
                                        text = "RUN",
                                        color = Color(0xFFFDE047),
                                        fontSize = 8.5.sp,
                                        lineHeight = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        style = TextStyle(
                                            lineHeightStyle = LineHeightStyle(
                                                alignment = LineHeightStyle.Alignment.Center,
                                                trim = LineHeightStyle.Trim.None
                                            )
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun KeyButtonVisual(
    btn: KeyButtonConfig,
    isPressed: Boolean,
    stickyState: StickyModifierState = StickyModifierState.OFF,
    alphaOverride: Float = btn.style.alpha
) {
    val shape = RoundedCornerShape(btn.style.cornerRadiusDp.dp)
    val bgColor = when {
        isPressed -> Color(btn.style.pressedBgColorArgb.toInt())
        stickyState == StickyModifierState.LOCKED -> Color(0xFF0284C7)
        stickyState == StickyModifierState.ONE_SHOT -> Color(0xFF1D4ED8)
        else -> Color(btn.style.bgColorArgb.toInt())
    }
    val borderColor = when {
        stickyState != StickyModifierState.OFF -> Color(0xFF7DD3FC)
        else -> Color(btn.style.borderColorArgb.toInt())
    }
    val textColor = Color(btn.style.textColorArgb.toInt())

    val centeredLineHeightStyle = remember {
        LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.None
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .alpha(alphaOverride)
            .clip(shape)
            .background(bgColor)
            .border(btn.style.borderWidthDp.dp, borderColor, shape),
        contentAlignment = Alignment.Center
    ) {
        val padV = (maxHeight * 0.08f).coerceIn(2.dp, 5.dp)
        val availH = (maxHeight - padV * 2).value.coerceAtLeast(16f)

        if (btn.actionType == KeyActionType.DPAD_8WAY) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = padV),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)
            ) {
                Text(
                    text = "↖ ↑ ↗\n← ${btn.value.ifEmpty { "." }} →\n↙ ↓ ↘",
                    color = textColor,
                    fontSize = btn.style.fontSizeSp.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = (btn.style.fontSizeSp + 4f).sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(lineHeightStyle = centeredLineHeightStyle)
                )
                if (btn.subLabel.isNotEmpty()) {
                    Text(
                        text = btn.subLabel,
                        color = textColor.copy(alpha = 0.72f),
                        fontSize = 9.5.sp,
                        lineHeight = 11.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(lineHeightStyle = centeredLineHeightStyle)
                    )
                }
            }
        } else {
            val sub = when (stickyState) {
                StickyModifierState.ONE_SHOT -> "1x"
                StickyModifierState.LOCKED -> "LOCK"
                StickyModifierState.OFF -> btn.subLabel
            }
            val hasSub = sub.isNotEmpty()
            val baseLabelSp = btn.style.fontSizeSp
            val baseSubSp = (baseLabelSp * 0.64f).coerceIn(8.5f, 11f)
            val gapDp = if (availH >= 34f) 2.dp else 1.dp

            val scale = if (hasSub) {
                val needed = baseLabelSp * 1.15f + baseSubSp * 1.15f + gapDp.value
                if (needed > availH) (availH / needed).coerceIn(0.55f, 1f) else 1f
            } else {
                val needed = baseLabelSp * 1.15f
                if (needed > availH) (availH / needed).coerceIn(0.55f, 1f) else 1f
            }

            val labelSp = baseLabelSp * scale
            val subSp = baseSubSp * scale

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = padV),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(gapDp, Alignment.CenterVertically)
            ) {
                Text(
                    text = btn.label,
                    color = textColor,
                    fontSize = labelSp.sp,
                    lineHeight = (labelSp * 1.12f).sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    style = TextStyle(lineHeightStyle = centeredLineHeightStyle)
                )
                if (hasSub) {
                    Text(
                        text = sub,
                        color = if (stickyState != StickyModifierState.OFF) {
                            Color(0xFFBAE6FD)
                        } else {
                            textColor.copy(alpha = 0.70f)
                        },
                        fontSize = subSp.sp,
                        lineHeight = (subSp * 1.15f).sp,
                        fontWeight = if (stickyState != StickyModifierState.OFF) {
                            FontWeight.Bold
                        } else {
                            FontWeight.Medium
                        },
                        letterSpacing = 0.15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        style = TextStyle(lineHeightStyle = centeredLineHeightStyle)
                    )
                }
            }
        }
    }
}

@Composable
private fun EditableButtonWrapper(
    btn: KeyButtonConfig,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onDoubleTapEdit: () -> Unit,
    onDragMove: (Float, Float) -> Unit,
    onDragMoveEnd: () -> Unit,
    onDragResize: (Float, Float) -> Unit,
    onDragResizeEnd: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (isSelected) {
                    Modifier.border(2.dp, Color(0xFF38BDF8), RoundedCornerShape(btn.style.cornerRadiusDp.dp))
                } else {
                    Modifier
                }
            )
            .clickable {
                if (isSelected) onDoubleTapEdit() else onSelect()
            }
            .pointerInput(btn.id, "move") {
                detectDragGestures(
                    onDragStart = { onSelect() },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        onDragMove(dragAmount.x, dragAmount.y)
                    },
                    onDragEnd = { onDragMoveEnd() }
                )
            }
    ) {
        content()

        if (isSelected) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(22.dp)
                    .background(Color(0xEE0284C7), RoundedCornerShape(topStart = 6.dp))
                    .pointerInput(btn.id, "resize") {
                        detectDragGestures(
                            onDragStart = { onSelect() },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                onDragResize(dragAmount.x, dragAmount.y)
                            },
                            onDragEnd = { onDragResizeEnd() }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.OpenWith,
                    contentDescription = "Resize button",
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

@Composable
private fun KeyboardEditorToolbar(
    profile: KeyboardProfile,
    selectedButton: KeyButtonConfig?,
    onSelectLayer: (String) -> Unit,
    onAddLayer: () -> Unit,
    onAddButton: (Boolean) -> Unit,
    onEditSelected: () -> Unit,
    onDuplicateSelected: () -> Unit,
    onDeleteSelected: () -> Unit,
    onCycleSnap: () -> Unit,
    onDone: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xEE0F172A))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        EditorChip(Icons.Default.Add, "Button", Color(0xFF0284C7)) { onAddButton(false) }
        EditorChip(Icons.Default.Gamepad, "+8-Way", Color(0xFF0369A1)) { onAddButton(true) }

        if (selectedButton != null) {
            EditorChip(Icons.Default.Edit, "Edit '${selectedButton.label}'", Color(0xFFD97706), onEditSelected)
            EditorChip(Icons.Default.ContentCopy, "Dup", Color(0xFF334155), onDuplicateSelected)
            EditorChip(Icons.Default.Delete, "Del", Color(0xFF991B1B), onDeleteSelected)
        }

        EditorChip(
            Icons.Default.GridOn,
            if (profile.snapGridDp > 0f) "Snap ${profile.snapGridDp.roundToInt()}dp" else "Snap Off",
            Color(0xFF334155),
            onCycleSnap
        )

        // Layer switcher chips
        for (layer in profile.layers) {
            val active = layer.id == profile.activeLayerId
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (active) Color(0xFF166534) else Color(0xFF1E293B))
                    .border(1.dp, if (active) Color(0xFF4ADE80) else Color(0xFF475569), RoundedCornerShape(6.dp))
                    .clickable { onSelectLayer(layer.id) }
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            ) {
                Text(layer.name, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
        }
        EditorChip(Icons.Default.Add, "Layer", Color(0xFF1E293B), onAddLayer)

        EditorChip(Icons.Default.Check, "Done", Color(0xFF15803D), onDone)
    }
}

@Composable
private fun EditorChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    bg: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(14.dp))
        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
