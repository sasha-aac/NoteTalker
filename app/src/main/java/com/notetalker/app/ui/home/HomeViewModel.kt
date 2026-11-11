package com.notetalker.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.notetalker.app.BuildConfig
import com.notetalker.app.data.NoteRepository
import com.notetalker.app.data.SettingsRepository
import com.notetalker.app.data.SortMode
import com.notetalker.app.data.local.BlockType
import com.notetalker.app.data.local.NoteWithDetails
import com.notetalker.app.data.local.TagEntity
import com.notetalker.app.sync.PairingLinkParser
import com.notetalker.app.sync.PairingParse
import com.notetalker.app.sync.SyncManager
import com.notetalker.app.sync.SyncStatus
import com.notetalker.app.tts.TtsManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface HomeFilter {
    data object Notes : HomeFilter
    data object Archive : HomeFilter
    data class Tag(val id: Long) : HomeFilter
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val repo: NoteRepository,
    private val settings: SettingsRepository,
    private val tts: TtsManager,
    private val sync: SyncManager,
) : ViewModel() {

    // ---------- Local Server Sync (optional) ----------

    val syncEnabled: StateFlow<Boolean> =
        settings.syncEnabled.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val syncStatus: StateFlow<SyncStatus> = sync.status
    val syncPaired: StateFlow<Boolean> =
        sync.pairing.map { it != null }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), sync.pairing.value != null)

    fun setSyncEnabled(on: Boolean) {
        viewModelScope.launch { settings.setSyncEnabled(on) }
    }

    fun syncNow() = sync.requestSync()

    fun unpairSync() {
        viewModelScope.launch { sync.unpair() }
    }

    /** @return an error message for an unusable QR code, or null when pairing was accepted. */
    fun pairFromScan(text: String): String? =
        when (val r = PairingLinkParser.parse(text, System.currentTimeMillis(), BuildConfig.DEBUG)) {
            is PairingParse.Invalid -> r.reason
            is PairingParse.Ok -> {
                viewModelScope.launch { sync.pair(r.link) }
                null
            }
        }

    val filter = MutableStateFlow<HomeFilter>(HomeFilter.Notes)
    val query = MutableStateFlow("")
    val searching = MutableStateFlow(false)
    val selected = MutableStateFlow<Set<Long>>(emptySet())

    val tags: StateFlow<List<TagEntity>> =
        repo.tags.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val gridView: StateFlow<Boolean> =
        settings.gridView.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)
    val sortMode: StateFlow<SortMode> =
        settings.sortMode.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SortMode.CUSTOM)
    val ttsRate: StateFlow<Float> =
        settings.ttsRate.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1f)
    val ttsPitch: StateFlow<Float> =
        settings.ttsPitch.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1f)

    /** Notes for the current filter/search, in display order. */
    val notes: StateFlow<List<NoteWithDetails>> = combine(
        repo.notes, filter, query, searching, sortMode,
    ) { all, f, q, isSearching, sort ->
        val needle = q.trim()
        val base = when {
            isSearching && needle.isNotEmpty() -> all.filter { matches(it, needle) }
            isSearching -> emptyList()
            else -> when (f) {
                HomeFilter.Notes -> all.filter { !it.note.archived }
                HomeFilter.Archive -> all.filter { it.note.archived }
                is HomeFilter.Tag -> all.filter { n -> !n.note.archived && n.tags.any { it.id == f.id } }
            }
        }
        when (sort) {
            SortMode.CUSTOM -> base
            SortMode.EDITED -> base.sortedByDescending { it.note.updatedAt }
            SortMode.CREATED -> base.sortedByDescending { it.note.createdAt }
            SortMode.TITLE -> base.sortedBy { it.note.title.lowercase() }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val hasAnyNotes: StateFlow<Boolean> = repo.notes.combine(filter) { all, _ -> all.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private fun matches(d: NoteWithDetails, q: String): Boolean =
        d.note.title.contains(q, ignoreCase = true) ||
            d.blocks.any { it.type != BlockType.IMAGE && it.text.contains(q, ignoreCase = true) } ||
            d.tags.any { it.name.contains(q, ignoreCase = true) }

    // ---------- navigation state ----------

    fun setFilter(f: HomeFilter) {
        filter.value = f
        selected.value = emptySet()
    }

    fun startSearch() { searching.value = true; query.value = "" }
    fun stopSearch() { searching.value = false; query.value = "" }
    fun setQuery(q: String) { query.value = q }

    // ---------- selection ----------

    fun toggleSelected(id: Long) = selected.update { if (id in it) it - id else it + id }
    fun select(id: Long) = selected.update { it + id }
    fun clearSelection() { selected.value = emptySet() }

    // ---------- actions on selected notes ----------

    private fun selectedIds() = selected.value.toList()

    fun pinSelected(pin: Boolean) {
        val ids = selectedIds()
        viewModelScope.launch { repo.setPinned(ids, pin) }
        clearSelection()
    }

    fun archiveSelected(archive: Boolean): List<Long> {
        val ids = selectedIds()
        viewModelScope.launch { repo.setArchived(ids, archive) }
        clearSelection()
        return ids
    }

    fun setArchived(ids: List<Long>, archived: Boolean) {
        viewModelScope.launch { repo.setArchived(ids, archived) }
    }

    fun deleteSelected() {
        val ids = selectedIds()
        viewModelScope.launch { repo.delete(ids) }
        clearSelection()
    }

    fun duplicateSelected() {
        val ids = selectedIds()
        viewModelScope.launch { repo.duplicate(ids) }
        clearSelection()
    }

    fun colorSelected(index: Int) {
        val ids = selectedIds()
        viewModelScope.launch { repo.setColor(ids, index) }
    }

    fun reminderSelected(at: Long?) {
        val ids = selectedIds()
        viewModelScope.launch { repo.setReminder(ids, at) }
        clearSelection()
    }

    fun setTagOnSelected(tagId: Long, assigned: Boolean) {
        val ids = selectedIds()
        viewModelScope.launch { repo.setTag(ids, tagId, assigned) }
    }

    fun createTagForSelected(name: String) {
        val ids = selectedIds()
        viewModelScope.launch {
            val id = repo.createTag(name) ?: return@launch
            if (ids.isNotEmpty()) repo.setTag(ids, id, true)
        }
    }

    fun reorder(orderedIds: List<Long>) {
        viewModelScope.launch { repo.reorder(orderedIds) }
    }

    // ---------- tags ----------

    fun createTag(name: String) { viewModelScope.launch { repo.createTag(name) } }
    fun renameTag(id: Long, name: String) { viewModelScope.launch { repo.renameTag(id, name) } }
    fun deleteTag(id: Long) {
        viewModelScope.launch { repo.deleteTag(id) }
        if ((filter.value as? HomeFilter.Tag)?.id == id) filter.value = HomeFilter.Notes
    }

    // ---------- settings ----------

    suspend fun exportAllNotes(): String = repo.exportAllNotes()
    suspend fun importNotes(json: String): Int = repo.importNotes(json)

    fun toggleGrid() { viewModelScope.launch { settings.setGridView(!gridView.value) } }
    fun setSort(mode: SortMode) { viewModelScope.launch { settings.setSortMode(mode) } }
    fun setRate(v: Float) { viewModelScope.launch { settings.setTtsRate(v) } }
    fun setPitch(v: Float) { viewModelScope.launch { settings.setTtsPitch(v) } }
    fun testVoice() = tts.speakSelection("This is how your notes will sound.")
    fun stopVoice() = tts.stop()
}
