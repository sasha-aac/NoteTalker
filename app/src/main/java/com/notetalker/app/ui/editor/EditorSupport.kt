package com.notetalker.app.ui.editor

import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

/** Colour used to paint the word that is currently being read aloud. */
val SpeakingHighlight = Color(0xFF3D5A99)

/** Paints [range] (inclusive) of a text field as the currently spoken word. */
class SpeakingTransformation(private val range: IntRange) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val s = range.first.coerceIn(0, text.length)
        val e = (range.last + 1).coerceIn(s, text.length)
        val styled = AnnotatedString(
            text.text,
            spanStyles = text.spanStyles + AnnotatedString.Range(SpanStyle(background = SpeakingHighlight), s, e),
            paragraphStyles = text.paragraphStyles,
        )
        return TransformedText(styled, OffsetMapping.Identity)
    }
}

fun speakingAnnotated(text: String, range: IntRange?): AnnotatedString {
    if (range == null) return AnnotatedString(text)
    val s = range.first.coerceIn(0, text.length)
    val e = (range.last + 1).coerceIn(s, text.length)
    return AnnotatedString(text, spanStyles = listOf(AnnotatedString.Range(SpanStyle(background = SpeakingHighlight), s, e)))
}

/**
 * Text selection toolbar that adds a "Speak" action next to Copy / Cut / Paste / Select all.
 * The selected text is obtained through the regular copy callback and the clipboard is restored.
 */
class SpeakTextToolbar(
    private val context: Context,
    private val speak: (String) -> Unit,
) : TextToolbar {

    var rect by mutableStateOf<Rect?>(null)
        private set
    var onCopy by mutableStateOf<(() -> Unit)?>(null)
        private set
    var onCut by mutableStateOf<(() -> Unit)?>(null)
        private set
    var onPaste by mutableStateOf<(() -> Unit)?>(null)
        private set
    var onSelectAll by mutableStateOf<(() -> Unit)?>(null)
        private set

    override val status: TextToolbarStatus
        get() = if (shown) TextToolbarStatus.Shown else TextToolbarStatus.Hidden

    // Plain (non-snapshot) flag: the text field queries [status] while composing, so reading Compose state
    // there would make it recompose every time the toolbar shows/hides and cause a show/hide flicker loop.
    private var shown = false

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) {
        shown = true
        this.rect = rect
        onCopy = onCopyRequested
        onPaste = onPasteRequested
        onCut = onCutRequested
        onSelectAll = onSelectAllRequested
    }

    override fun hide() {
        shown = false
        if (rect != null) rect = null
    }

    fun speakSelection() {
        val copy = onCopy ?: return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val previous = cm.primaryClip
        copy()
        val selected = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        if (previous != null) {
            cm.setPrimaryClip(previous)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            cm.clearPrimaryClip()
        }
        hide()
        if (!selected.isNullOrBlank()) speak(selected)
    }
}

@Composable
fun SpeakToolbarPopup(toolbar: SpeakTextToolbar) {
    val r = toolbar.rect ?: return
    val provider = object : PopupPositionProvider {
        override fun calculatePosition(
            anchorBounds: IntRect,
            windowSize: IntSize,
            layoutDirection: LayoutDirection,
            popupContentSize: IntSize,
        ): IntOffset {
            val margin = 16
            val x = (r.center.x.toInt() - popupContentSize.width / 2)
                .coerceIn(margin, (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin))
            var y = r.top.toInt() - popupContentSize.height - 12
            if (y < margin) y = r.bottom.toInt() + 64
            return IntOffset(x, y)
        }
    }
    Popup(popupPositionProvider = provider, properties = PopupProperties(focusable = false)) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF3C4043),
            shadowElevation = 6.dp,
        ) {
            Row(Modifier.padding(horizontal = 4.dp)) {
                toolbar.onCut?.let { TextButton(onClick = { it(); toolbar.hide() }) { Text("Cut", color = Color.White, fontSize = 14.sp) } }
                toolbar.onCopy?.let { TextButton(onClick = { it(); toolbar.hide() }) { Text("Copy", color = Color.White, fontSize = 14.sp) } }
                toolbar.onPaste?.let { TextButton(onClick = { it(); toolbar.hide() }) { Text("Paste", color = Color.White, fontSize = 14.sp) } }
                toolbar.onSelectAll?.let { TextButton(onClick = { it() }) { Text("Select all", color = Color.White, fontSize = 14.sp) } }
                if (toolbar.onCopy != null) {
                    TextButton(onClick = { toolbar.speakSelection() }) { Text("Speak", color = Color(0xFF8AB4F8), fontSize = 14.sp) }
                }
            }
        }
    }
}

/** Two-finger pinch zoom that does not interfere with scrolling or single-finger input. */
fun Modifier.pinchZoom(enabled: Boolean, onZoom: (Float) -> Unit): Modifier =
    if (!enabled) this else pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } >= 2) {
                    val zoom = event.calculateZoom()
                    if (zoom != 1f) onZoom(zoom)
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            } while (event.changes.any { it.pressed })
        }
    }

/** Calls [onTap] for a quick single-finger tap (observed without consuming it). */
fun Modifier.tapToEdit(enabled: Boolean, onTap: () -> Unit): Modifier =
    if (!enabled) this else pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var multiTouch = false
            var up: PointerInputChange? = null
            while (up == null) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.size > 1) multiTouch = true
                val first = event.changes.first()
                if ((first.position - down.position).getDistance() > viewConfiguration.touchSlop) return@awaitEachGesture
                if (event.changes.all { it.changedToUp() || !it.pressed }) up = first
            }
            if (!multiTouch && up.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) onTap()
        }
    }
