package com.notetalker.app.ui.home

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.notetalker.app.data.local.BlockType
import com.notetalker.app.data.local.NoteWithDetails
import com.notetalker.app.ui.theme.SearchHighlight

data class PreviewLine(val text: String, val indent: Int = 0, val checked: Boolean = false, val ellipsis: Boolean = false)

data class NotePreview(
    val title: String,
    val body: String?,
    val lines: List<PreviewLine>,
    val checkedCount: Int,
    val imagePath: String?,
)

private const val BUDGET = 200

/** Builds the card contents: ~200 characters of body (or list items) with the search hit kept in view. */
fun buildPreview(d: NoteWithDetails, query: String): NotePreview {
    val q = query.trim()
    val blocks = d.blocks
    val image = blocks.firstOrNull { it.type == BlockType.IMAGE }?.imagePath
    val title = if (d.note.titleHidden) "" else d.note.title

    if (!d.note.isChecklist) {
        val raw = blocks.filter { it.type == BlockType.TEXT }.joinToString("\n") { it.text }
            .replace(Regex("\n{3,}"), "\n\n").trim()
        if (raw.isEmpty()) return NotePreview(title, null, emptyList(), 0, image)
        var start = 0
        if (q.isNotEmpty()) {
            val m = raw.indexOf(q, ignoreCase = true)
            if (m > BUDGET - q.length - 20) {
                start = (m - 40).coerceAtLeast(0)
                val sp = raw.lastIndexOf(' ', start)
                if (sp in 0 until start && start - sp < 20) start = sp + 1
            }
        }
        var slice = raw.substring(start)
        if (slice.length > BUDGET) slice = slice.take(BUDGET).trimEnd() + "…"
        if (start > 0) slice = "…$slice"
        return NotePreview(title, slice, emptyList(), 0, image)
    }

    val items = blocks.filter { it.type == BlockType.CHECK && it.text.isNotBlank() }
    val searching = q.isNotEmpty()
    val shown = if (searching) items else items.filter { !it.checked }
    val checkedCount = if (searching) 0 else items.count { it.checked }

    var first = 0
    if (searching) {
        val m = shown.indexOfFirst { it.text.contains(q, ignoreCase = true) }
        if (m > 0 && shown.take(m + 1).sumOf { it.text.length } > BUDGET) first = (m - 1).coerceAtLeast(0)
    }
    val lines = mutableListOf<PreviewLine>()
    if (first > 0) lines += PreviewLine("…", ellipsis = true)
    var used = 0
    var i = first
    while (i < shown.size) {
        val it = shown[i]
        if (lines.none { l -> !l.ellipsis } || used + it.text.length <= BUDGET) {
            lines += PreviewLine(it.text.take(BUDGET), it.indent, it.checked)
            used += it.text.length
            i++
        } else break
    }
    if (i < shown.size) lines += PreviewLine("…", ellipsis = true)
    return NotePreview(title, null, lines, checkedCount, image)
}

fun highlight(text: String, query: String, color: Color = SearchHighlight): AnnotatedString {
    val q = query.trim()
    if (q.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        var from = 0
        while (true) {
            val i = text.indexOf(q, from, ignoreCase = true)
            if (i < 0) break
            append(text.substring(from, i))
            withStyle(SpanStyle(background = color, color = Color.Black)) { append(text.substring(i, i + q.length)) }
            from = i + q.length
        }
        append(text.substring(from))
    }
}
