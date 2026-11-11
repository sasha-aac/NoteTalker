package com.notetalker.app.ui.editor

import com.notetalker.app.data.local.BlockEntity
import com.notetalker.app.data.local.BlockType
import com.notetalker.app.data.local.ImageWrap

/** One editable content block: a text paragraph, an image, or a checklist item. */
data class EditorBlock(
    val key: Long,
    val type: Int,
    val text: String = "",
    val checked: Boolean = false,
    val indent: Int = 0,
    val imagePath: String? = null,
    val wrap: Int = ImageWrap.INLINE,
)

/** The undoable part of the editor state. */
data class EditorContent(
    val title: String = "",
    val titleHidden: Boolean = false,
    val isChecklist: Boolean = false,
    val blocks: List<EditorBlock> = emptyList(),
) {
    val isEmpty: Boolean
        get() = title.isBlank() && blocks.none {
            it.type == BlockType.IMAGE || it.text.isNotBlank()
        }
}

/** A row in the "checked items" section; [context] rows are unchecked parents shown for orientation. */
data class CheckedRow(val block: EditorBlock, val context: Boolean)

class KeyGen(start: Long = 1) {
    private var next = start
    fun next(): Long = next++
}

fun BlockEntity.toEditorBlock(keys: KeyGen) = EditorBlock(
    key = keys.next(), type = type, text = text, checked = checked,
    indent = indent, imagePath = imagePath, wrap = wrap,
)

fun EditorBlock.toEntity() = BlockEntity(
    noteId = 0, position = 0, type = type, text = text, checked = checked,
    indent = indent, imagePath = imagePath, wrap = wrap,
)

/** Pure transformations of the block list. Keeps invariants for both text and checklist modes. */
object ContentOps {

    // ---------- text mode ----------

    /** Text mode: starts/ends with text, no two non-text blocks adjacent, adjacent text merged. */
    fun normalizeText(blocks: List<EditorBlock>, keys: KeyGen): List<EditorBlock> {
        val out = mutableListOf<EditorBlock>()
        for (b in blocks) {
            val last = out.lastOrNull()
            when {
                b.type == BlockType.TEXT && last?.type == BlockType.TEXT -> {
                    val joined = when {
                        last.text.isEmpty() -> b.text
                        b.text.isEmpty() -> last.text
                        else -> last.text + "\n" + b.text
                    }
                    out[out.lastIndex] = last.copy(text = joined)
                }
                b.type == BlockType.IMAGE && (last == null || last.type == BlockType.IMAGE) -> {
                    out += EditorBlock(keys.next(), BlockType.TEXT)
                    out += b
                }
                else -> out += b
            }
        }
        if (out.isEmpty() || out.last().type != BlockType.TEXT) out += EditorBlock(keys.next(), BlockType.TEXT)
        return out
    }

    fun insertImage(
        blocks: List<EditorBlock>,
        focusedKey: Long?,
        offset: Int,
        path: String,
        keys: KeyGen,
    ): List<EditorBlock> {
        val image = EditorBlock(keys.next(), BlockType.IMAGE, imagePath = path)
        val target = blocks.firstOrNull { it.key == focusedKey && it.type == BlockType.TEXT }
            ?: blocks.lastOrNull { it.type == BlockType.TEXT }
        if (target == null) return normalizeText(blocks + image, keys)
        val at = if (target.key == focusedKey) offset.coerceIn(0, target.text.length) else target.text.length
        val before = target.copy(text = target.text.substring(0, at).trimEnd('\n'))
        val after = EditorBlock(keys.next(), BlockType.TEXT, text = target.text.substring(at).trimStart('\n'))
        return blocks.flatMap { if (it.key == target.key) listOf(before, image, after) else listOf(it) }
    }

    fun removeImage(blocks: List<EditorBlock>, key: Long, keys: KeyGen): List<EditorBlock> {
        val rest = blocks.filterNot { it.key == key }
        return if (rest.any { it.type == BlockType.CHECK }) rest else normalizeText(rest, keys)
    }

    fun setWrap(blocks: List<EditorBlock>, key: Long, wrap: Int): List<EditorBlock> =
        blocks.map { if (it.key == key) it.copy(wrap = wrap) else it }

    // ---------- conversion ----------

    fun toChecklist(content: EditorContent, keys: KeyGen): EditorContent {
        val images = content.blocks.filter { it.type == BlockType.IMAGE }.map { it.copy(wrap = ImageWrap.INLINE) }
        val items = content.blocks
            .filter { it.type == BlockType.TEXT }
            .flatMap { it.text.lines() }
            .filter { it.isNotBlank() }
            .map { EditorBlock(keys.next(), BlockType.CHECK, text = it) }
            .ifEmpty { listOf(EditorBlock(keys.next(), BlockType.CHECK)) }
        return content.copy(isChecklist = true, blocks = images + items)
    }

    fun toText(content: EditorContent, keys: KeyGen): EditorContent {
        val images = content.blocks.filter { it.type == BlockType.IMAGE }
        val body = content.blocks
            .filter { it.type == BlockType.CHECK && it.text.isNotBlank() }
            .joinToString("\n") { it.text }
        val blocks = images + EditorBlock(keys.next(), BlockType.TEXT, text = body)
        return content.copy(isChecklist = false, blocks = normalizeText(blocks, keys))
    }

    // ---------- checklist mode ----------

    private fun normalizeList(blocks: List<EditorBlock>): List<EditorBlock> {
        var seenCheck = false
        return blocks.map { b ->
            if (b.type != BlockType.CHECK) b
            else {
                val indent = if (!seenCheck) 0 else b.indent.coerceIn(0, 1)
                seenCheck = true
                if (indent != b.indent) b.copy(indent = indent) else b
            }
        }
    }

    private fun childrenEnd(blocks: List<EditorBlock>, idx: Int): Int {
        var end = idx + 1
        if (blocks[idx].indent == 0) {
            while (end < blocks.size && blocks[end].type == BlockType.CHECK && blocks[end].indent == 1) end++
        }
        return end // exclusive
    }

    fun setChecked(blocks: List<EditorBlock>, key: Long, checked: Boolean): List<EditorBlock> {
        val idx = blocks.indexOfFirst { it.key == key }
        if (idx < 0) return blocks
        val out = blocks.toMutableList()
        if (blocks[idx].indent == 0) {
            for (i in idx until childrenEnd(blocks, idx)) out[i] = out[i].copy(checked = checked)
        } else {
            out[idx] = out[idx].copy(checked = checked)
            if (!checked) {
                val parent = (idx - 1 downTo 0).firstOrNull { blocks[it].type == BlockType.CHECK && blocks[it].indent == 0 }
                if (parent != null && out[parent].checked) out[parent] = out[parent].copy(checked = false)
            }
        }
        return out
    }

    fun addItemAfter(blocks: List<EditorBlock>, afterKey: Long?, newKey: Long): List<EditorBlock> {
        val idx = blocks.indexOfFirst { it.key == afterKey && it.type == BlockType.CHECK }
        val out = blocks.toMutableList()
        if (idx < 0) {
            out += EditorBlock(newKey, BlockType.CHECK)
        } else {
            val indent = blocks[idx].indent
            out.add(childrenEnd(blocks, idx), EditorBlock(newKey, BlockType.CHECK, indent = indent))
        }
        return normalizeList(out)
    }

    fun deleteItem(blocks: List<EditorBlock>, key: Long): List<EditorBlock> =
        normalizeList(blocks.filterNot { it.key == key })

    fun setIndent(blocks: List<EditorBlock>, key: Long, indent: Int): List<EditorBlock> {
        val idx = blocks.indexOfFirst { it.key == key }
        if (idx < 0) return blocks
        val firstCheck = blocks.indexOfFirst { it.type == BlockType.CHECK }
        if (indent == 1 && idx == firstCheck) return blocks
        // A parent that still has children cannot become a child itself.
        if (indent == 1 && childrenEnd(blocks, idx) > idx + 1) return blocks
        return normalizeList(blocks.mapIndexed { i, b -> if (i == idx) b.copy(indent = indent) else b })
    }

    /** Moves an item (with its children when top level) so it directly follows [afterKey]'s row. */
    fun moveAfter(blocks: List<EditorBlock>, key: Long, afterKey: Long?): List<EditorBlock> {
        val idx = blocks.indexOfFirst { it.key == key }
        if (idx < 0 || key == afterKey) return blocks
        val end = childrenEnd(blocks, idx)
        val moving = blocks.subList(idx, end).toList()
        val rest = blocks.filterIndexed { i, _ -> i < idx || i >= end }
        val firstCheck = rest.indexOfFirst { it.type == BlockType.CHECK }.let { if (it < 0) rest.size else it }
        var insertAt: Int
        var movingFixed = moving
        if (afterKey == null) {
            insertAt = firstCheck
            movingFixed = moving.mapIndexed { i, b -> if (i == 0) b.copy(indent = 0) else b }
        } else {
            val prev = rest.indexOfFirst { it.key == afterKey }
            if (prev < 0) return blocks
            insertAt = if (moving.first().indent == 0) childrenEnd(rest, prev) else prev + 1
            if (moving.first().indent == 0 && rest[prev].indent == 1) {
                // keep top-level items out of the middle of another group
                var e = prev + 1
                while (e < rest.size && rest[e].type == BlockType.CHECK && rest[e].indent == 1) e++
                insertAt = e
            }
        }
        val out = rest.toMutableList().apply { addAll(insertAt, movingFixed) }
        return normalizeList(out)
    }

    fun deleteChecked(blocks: List<EditorBlock>): List<EditorBlock> =
        normalizeList(blocks.filterNot { it.type == BlockType.CHECK && it.checked })

    fun uncheckAll(blocks: List<EditorBlock>): List<EditorBlock> =
        blocks.map { if (it.type == BlockType.CHECK && it.checked) it.copy(checked = false) else it }

    // ---------- derived views ----------

    fun uncheckedRows(blocks: List<EditorBlock>): List<EditorBlock> =
        blocks.filter { it.type == BlockType.CHECK && !it.checked }

    fun checkedRows(blocks: List<EditorBlock>): List<CheckedRow> {
        val items = blocks.filter { it.type == BlockType.CHECK }
        val out = mutableListOf<CheckedRow>()
        var i = 0
        while (i < items.size) {
            val top = items[i]
            var j = i + 1
            while (j < items.size && items[j].indent == 1) j++
            val children = items.subList(i + 1, j)
            if (top.checked) {
                out += CheckedRow(top, false)
                children.forEach { out += CheckedRow(it, false) }
            } else if (children.any { it.checked }) {
                out += CheckedRow(top, true)
                children.filter { it.checked }.forEach { out += CheckedRow(it, false) }
            }
            i = j
        }
        return out
    }

    fun checkedCount(blocks: List<EditorBlock>): Int = blocks.count { it.type == BlockType.CHECK && it.checked }

    /** Children (sub-items) that follow the top level item with [key]. */
    fun childKeys(blocks: List<EditorBlock>, key: Long): Set<Long> {
        val idx = blocks.indexOfFirst { it.key == key }
        if (idx < 0 || blocks[idx].indent != 0) return emptySet()
        return blocks.subList(idx + 1, childrenEnd(blocks, idx)).map { it.key }.toSet()
    }

    // ---------- persistence ----------

    /** Blocks as they should be stored: blank list items / empty text paragraphs are dropped. */
    fun forSave(content: EditorContent): List<EditorBlock> =
        if (content.isChecklist) {
            content.blocks.filter { it.type == BlockType.IMAGE || it.text.isNotBlank() }
        } else {
            content.blocks.filter { it.type == BlockType.IMAGE || it.text.isNotEmpty() }
        }

    // ---------- read aloud ----------

    const val TITLE_KEY = -1L

    data class Segment(val key: Long, val start: Int, val length: Int)
    data class ReadPlan(val text: String, val segments: List<Segment>)

    fun readPlan(content: EditorContent): ReadPlan {
        val sb = StringBuilder()
        val segs = mutableListOf<Segment>()
        fun add(key: Long, text: String, separator: String) {
            if (text.isBlank()) return
            if (sb.isNotEmpty()) sb.append(separator)
            segs += Segment(key, sb.length, text.length)
            sb.append(text)
        }
        if (!content.titleHidden) add(TITLE_KEY, content.title, "\n\n")
        if (content.isChecklist) {
            uncheckedRows(content.blocks).forEach { add(it.key, it.text, "\n") }
            checkedRows(content.blocks).filter { !it.context }.forEach { add(it.block.key, it.block.text, "\n") }
        } else {
            content.blocks.filter { it.type == BlockType.TEXT }.forEach { add(it.key, it.text, "\n\n") }
        }
        return ReadPlan(sb.toString(), segs)
    }
}
