package com.tomenet.compose.ui.keyboard

import android.content.Context
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.tomenet.compose.engine.AndroidKeyEncoder
import com.tomenet.compose.engine.KeyEncoder

class ImeController {
    internal var inputView: TomeNetInputView? = null

    fun requestFocus() {
        inputView?.requestFocus()
    }

    fun showIme() {
        val v = inputView ?: return
        v.requestFocus()
        val imm = v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
    }

    fun hideIme() {
        val v = inputView ?: return
        val imm = v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(v.windowToken, 0)
    }

    fun toggleIme(currentlyVisible: Boolean) {
        if (currentlyVisible) hideIme() else showIme()
    }
}

/**
 * Focusable Android View capturing both soft system IME text/keystrokes and physical
 * Bluetooth/USB hardware keyboard events, translating them into TomeNET key events.
 */
class TomeNetInputView(context: Context) : View(context) {
    var onEncodedInput: ((KeyEncoder.EncodedInput) -> Unit)? = null
    var activeModifiersProvider: (() -> Triple<Boolean, Boolean, Boolean>)? = null
    var onConsumeOneShotModifiers: (() -> Unit)? = null

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or
            EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            EditorInfo.IME_ACTION_NONE
        return TomeNetInputConnection(this)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK ||
            keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
            keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
        ) {
            return super.onKeyDown(keyCode, event)
        }
        val encoded = AndroidKeyEncoder.encodeAndroidKeyEvent(event)
        if (encoded != null && encoded.bytes.isNotEmpty()) {
            onEncodedInput?.invoke(encoded)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private inner class TomeNetInputConnection(targetView: View) : BaseInputConnection(targetView, false) {
        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            if (!text.isNullOrEmpty()) {
                val (ctrl, shift, alt) = activeModifiersProvider?.invoke() ?: Triple(false, false, false)
                val encoded = KeyEncoder.encodeCommittedText(text, ctrl = ctrl, shift = shift, alt = alt)
                if (encoded.bytes.isNotEmpty()) {
                    onEncodedInput?.invoke(encoded)
                    if (ctrl || shift || alt) onConsumeOneShotModifiers?.invoke()
                }
            }
            return true
        }

        override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
            // Immediately commit single ASCII characters so roguelike commands respond without waiting for word end
            if (!text.isNullOrEmpty()) {
                commitText(text, newCursorPosition)
                finishComposingText()
            }
            return true
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            val count = beforeLength.coerceIn(1, 16)
            val bytes = ByteArray(count) { KeyEncoder.BYTE_BACKSPACE }
            onEncodedInput?.invoke(KeyEncoder.EncodedInput(bytes, 0))
            return true
        }

        override fun sendKeyEvent(event: KeyEvent): Boolean {
            if (event.action == KeyEvent.ACTION_DOWN) {
                val encoded = AndroidKeyEncoder.encodeAndroidKeyEvent(event)
                if (encoded != null && encoded.bytes.isNotEmpty()) {
                    onEncodedInput?.invoke(encoded)
                    return true
                }
            }
            return super.sendKeyEvent(event)
        }
    }
}

@Composable
fun ImeInputHost(
    controller: ImeController,
    activeModifiersProvider: () -> Triple<Boolean, Boolean, Boolean>,
    onConsumeOneShotModifiers: () -> Unit,
    onEncodedInput: (KeyEncoder.EncodedInput) -> Unit
) {
    val rememberedCallback = remember { mutableListOf(onEncodedInput) }
    rememberedCallback[0] = onEncodedInput

    AndroidView(
        modifier = Modifier.size(1.dp),
        factory = { ctx ->
            TomeNetInputView(ctx).apply {
                this.onEncodedInput = { rememberedCallback[0].invoke(it) }
                this.activeModifiersProvider = activeModifiersProvider
                this.onConsumeOneShotModifiers = onConsumeOneShotModifiers
                controller.inputView = this
                post { requestFocus() }
            }
        },
        update = { view ->
            view.onEncodedInput = onEncodedInput
            view.activeModifiersProvider = activeModifiersProvider
            view.onConsumeOneShotModifiers = onConsumeOneShotModifiers
            controller.inputView = view
        }
    )
}
