package com.notetalker.app.ui.editor

import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.notetalker.app.data.ImageStore
import com.notetalker.app.data.NoteRepository
import com.notetalker.app.data.local.BlockType
import com.notetalker.app.data.local.TagEntity
import com.notetalker.app.tts.PlaybackStatus
import com.notetalker.app.tts.TtsManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class NoteMeta(
    val colorIndex: Int = 0,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val reminderAt: Long? = null,
    val tags: List<TagEntity> = emptyList(),
)

data class FocusRequest(val key: Long, val atStart: Boolean)

@HiltViewModel
class EditorViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repo: NoteRepository,
    private val images: ImageStore,
    private val tts: TtsManager,
) : ViewModel() {

    private val keys = KeyGen(1)
    private val createLock = Mutex()
    private var noteId: Long = savedState.get<Long>("id") ?: -1L
    private var discarded = false

    var loaded by mutableStateOf(false)
        private set
    var content by mutableStateOf(EditorContent())
        private set
    var meta by mutableStateOf(NoteMeta())
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    var focusRequest by mutableStateOf<FocusRequest?>(null)
        private set
    val isNew: Boolean = noteId < 0

    val allTags: StateFlow<List<TagEntity>> =
        repo.tags.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val playback = tts.state

    private val undoStack = ArrayDeque<EditorContent>()
    private val redoStack = ArrayDeque<EditorContent>()
    private var lastTypingAt = 0L
    private var lastWasTyping = false
    private var saveJob: Job? = null
    private var plan: ContentOps.ReadPlan? = null

    init {
        viewModelScope.launch {
            if (noteId >= 0) {
                val d = repo.get(noteId)
                if (d != null) {
                    var blocks = d.blocks.map { it.toEditorBlock(keys) }
                    if (!d.note.isChecklist) blocks = ContentOps.normalizeText(blocks, keys)
                    content = EditorContent(d.note.title, d.note.titleHidden, d.note.isChecklist, blocks)
                    meta = NoteMeta(d.note.colorIndex, d.note.pinned, d.note.archived, d.note.reminderAt, d.tags)
                    observeMeta()
                }
            } else {
                content = EditorContent(blocks = listOf(EditorBlock(keys.next(), BlockType.TEXT)))
            }
            loaded = true
        }
    }

    private fun observeMeta() {
        viewModelScope.launch {
            repo.observe(noteId).collect { d ->
                if (d != null) {
                    meta = NoteMeta(d.note.colorIndex, d.note.pinned, d.note.archived, d.note.reminderAt, d.tags)
                }
            }
        }
    }

    private suspend fun ensureCreated() {
        createLock.withLock {
            if (noteId < 0) {
                noteId = repo.create()
                observeMeta()
            }
        }
    }

    // ---------- content mutations ----------

    private fun commit(new: EditorContent, typing: Boolean = false) {
        if (new == content) return
        if (playback.value.status != PlaybackStatus.IDLE) tts.stop()
        val now = SystemClock.uptimeMillis()
        if (!(typing && lastWasTyping && now - lastTypingAt < 1000)) {
            undoStack.addLast(content)
            if (undoStack.size > 100) undoStack.removeFirst()
        }
        lastTypingAt = now
        lastWasTyping = typing
        redoStack.clear()
        content = new
        refreshUndoFlags()
        scheduleSave()
    }

    private fun blocks(typing: Boolean = false, transform: (List<EditorBlock>) -> List<EditorBlock>) =
        commit(content.copy(blocks = transform(content.blocks)), typing)

    private fun refreshUndoFlags() {
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.addLast(content)
        content = undoStack.removeLast()
        lastWasTyping = false
        refreshUndoFlags()
        scheduleSave()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.addLast(content)
        content = redoStack.removeLast()
        lastWasTyping = false
        refreshUndoFlags()
        scheduleSave()
    }

    fun setTitle(title: String) = commit(content.copy(title = title), typing = true)
    fun hideTitle() = commit(content.copy(title = "", titleHidden = true))
    fun showTitle() = commit(content.copy(titleHidden = false))

    fun setText(key: Long, text: String) =
        blocks(typing = true) { list -> list.map { if (it.key == key) it.copy(text = text) else it } }

    fun addImage(uri: Uri, focusedKey: Long?, offset: Int) {
        viewModelScope.launch {
            val path = images.import(uri) ?: return@launch
            val c = content
            val newBlocks = if (c.isChecklist) {
                val at = c.blocks.indexOfFirst { it.type == BlockType.CHECK }.let { if (it < 0) c.blocks.size else it }
                c.blocks.toMutableList().apply { add(at, EditorBlock(keys.next(), BlockType.IMAGE, imagePath = path)) }
            } else {
                ContentOps.insertImage(c.blocks, focusedKey, offset, path, keys)
            }
            commit(c.copy(blocks = newBlocks))
        }
    }

    fun removeImage(key: Long) = blocks { ContentOps.removeImage(it, key, keys) }
    fun setImageWrap(key: Long, wrap: Int) = blocks { ContentOps.setWrap(it, key, wrap) }

    fun setChecklist(enabled: Boolean) {
        if (enabled == content.isChecklist) return
        val converted = if (enabled) ContentOps.toChecklist(content, keys) else ContentOps.toText(content, keys)
        commit(converted)
        if (enabled) {
            converted.blocks.firstOrNull { it.type == BlockType.CHECK }?.let { first ->
                if (first.text.isEmpty()) focusRequest = FocusRequest(first.key, false)
            }
        }
    }

    // ---------- checklist ----------

    fun setItemText(key: Long, text: String) {
        if (!text.contains('\n')) {
            setText(key, text)
            return
        }
        val lines = text.split('\n')
        val newKeys = lines.drop(1).map { keys.next() }
        blocks { list ->
            var out = list.map { if (it.key == key) it.copy(text = lines.first()) else it }
            var after = key
            lines.drop(1).forEachIndexed { i, line ->
                out = ContentOps.addItemAfter(out, after, newKeys[i]).map {
                    if (it.key == newKeys[i]) it.copy(text = line) else it
                }
                after = newKeys[i]
            }
            out
        }
        focusRequest = FocusRequest(newKeys.last(), atStart = lines.last().isNotEmpty() && lines.size == 2)
    }

    fun addItem(afterKey: Long? = null) {
        val k = keys.next()
        blocks { ContentOps.addItemAfter(it, afterKey, k) }
        focusRequest = FocusRequest(k, false)
    }

    fun deleteItem(key: Long, focusPrevious: Boolean = false) {
        val prev = if (focusPrevious) {
            val rows = ContentOps.uncheckedRows(content.blocks)
            val i = rows.indexOfFirst { it.key == key }
            rows.getOrNull(i - 1)?.key
        } else null
        blocks { ContentOps.deleteItem(it, key) }
        if (prev != null) focusRequest = FocusRequest(prev, false)
    }

    fun setChecked(key: Long, checked: Boolean) = blocks { ContentOps.setChecked(it, key, checked) }
    fun setIndent(key: Long, indent: Int) = blocks { ContentOps.setIndent(it, key, indent) }
    fun moveItem(key: Long, afterKey: Long?) = blocks { ContentOps.moveAfter(it, key, afterKey) }
    fun deleteChecked() = blocks { ContentOps.deleteChecked(it) }
    fun uncheckAll() = blocks { ContentOps.uncheckAll(it) }
    fun childKeys(key: Long): Set<Long> = ContentOps.childKeys(content.blocks, key)

    fun consumeFocus() {
        focusRequest = null
    }

    fun requestFocus(key: Long, atStart: Boolean = false) {
        focusRequest = FocusRequest(key, atStart)
    }

    /** Height / width of a stored image (1 when unknown). */
    fun aspect(path: String): Float =
        images.sizeOf(path)?.let { (w, h) -> h.toFloat() / w } ?: 1f

    // ---------- persistence ----------

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(600)
            persist()
        }
    }

    private suspend fun persist() {
        if (discarded) return
        val c = content
        if (noteId < 0 && c.isEmpty) return
        ensureCreated()
        repo.saveContent(noteId, c.title, c.titleHidden, c.isChecklist, ContentOps.forSave(c).map { it.toEntity() })
    }

    fun flush() {
        saveJob?.cancel()
        viewModelScope.launch { persist() }
    }

    /** Saves (or discards when empty) and stops playback. Safe to call right before navigating away. */
    fun leave() {
        saveJob?.cancel()
        tts.stop()
        if (discarded) return
        viewModelScope.launch {
            withContext(NonCancellable) {
                if (content.isEmpty) {
                    if (noteId >= 0) repo.delete(listOf(noteId))
                } else {
                    persist()
                }
            }
        }
    }

    fun deleteNote() {
        saveJob?.cancel()
        tts.stop()
        discarded = true
        if (noteId >= 0) viewModelScope.launch { withContext(NonCancellable) { repo.delete(listOf(noteId)) } }
    }

    // ---------- note properties ----------

    private fun withNote(block: suspend (Long) -> Unit) {
        viewModelScope.launch {
            withContext(NonCancellable) {
                ensureCreated()
                block(noteId)
            }
        }
    }

    fun setColor(index: Int) {
        meta = meta.copy(colorIndex = index)
        withNote { repo.setColor(listOf(it), index) }
    }

    fun togglePinned() {
        val v = !meta.pinned
        meta = meta.copy(pinned = v, archived = if (v) false else meta.archived)
        withNote { repo.setPinned(listOf(it), v) }
    }

    fun toggleArchived() {
        val v = !meta.archived
        meta = meta.copy(archived = v, pinned = if (v) false else meta.pinned)
        withNote { repo.setArchived(listOf(it), v) }
    }

    fun setReminder(at: Long?) {
        meta = meta.copy(reminderAt = at)
        withNote { repo.setReminder(listOf(it), at) }
    }

    fun toggleTag(tag: TagEntity) {
        val assigned = meta.tags.none { it.id == tag.id }
        meta = meta.copy(tags = if (assigned) meta.tags + tag else meta.tags.filterNot { it.id == tag.id })
        withNote { repo.setTag(listOf(it), tag.id, assigned) }
    }

    fun createTag(name: String) {
        viewModelScope.launch {
            val id = repo.createTag(name) ?: return@launch
            val tag = TagEntity(id, name.trim())
            if (meta.tags.none { it.id == id }) {
                meta = meta.copy(tags = meta.tags + tag)
                withNote { repo.setTag(listOf(it), id, true) }
            }
        }
    }

    fun duplicate() {
        viewModelScope.launch {
            persist()
            if (noteId >= 0) repo.duplicate(listOf(noteId))
        }
    }

    fun shareText(): String = buildString {
        if (!content.titleHidden && content.title.isNotBlank()) appendLine(content.title).appendLine()
        content.blocks.filter { it.type != BlockType.IMAGE && it.text.isNotBlank() }.forEach {
            if (content.isChecklist) append(if (it.checked) "[x] " else "[ ] ")
            appendLine(it.text)
        }
    }.trim()

    // ---------- text to speech ----------

    fun togglePlayback() {
        when (playback.value.status) {
            PlaybackStatus.PLAYING -> tts.pause()
            PlaybackStatus.PAUSED -> tts.resume()
            PlaybackStatus.IDLE -> {
                val p = ContentOps.readPlan(content)
                plan = p
                if (p.text.isNotBlank()) tts.play(p.text)
            }
        }
    }

    fun stopPlayback() = tts.stop()
    fun speakSelection(text: String) = tts.speakSelection(text)

    /** Range within block [key]'s own text currently being spoken, if any. */
    fun highlightFor(key: Long): IntRange? {
        val st = playback.value
        if (st.status == PlaybackStatus.IDLE || st.highlightStart < 0) return null
        val seg = plan?.segments?.firstOrNull { it.key == key } ?: return null
        val s = st.highlightStart - seg.start
        val e = st.highlightEnd - seg.start
        if (e <= 0 || s >= seg.length) return null
        return s.coerceAtLeast(0)..(e.coerceAtMost(seg.length) - 1)
    }

    override fun onCleared() {
        tts.stop()
    }
}
