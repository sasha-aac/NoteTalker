package com.noteflow.app.data

import com.noteflow.app.data.local.BlockEntity
import com.noteflow.app.data.local.NoteDao
import com.noteflow.app.data.local.NoteEntity
import com.noteflow.app.data.local.NoteTagCrossRef
import com.noteflow.app.data.local.NoteWithDetails
import com.noteflow.app.data.local.TagEntity
import com.noteflow.app.reminders.ReminderScheduler
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NoteRepository @Inject constructor(
    private val dao: NoteDao,
    private val images: ImageStore,
    private val scheduler: ReminderScheduler,
) {
    val notes: Flow<List<NoteWithDetails>> = dao.observeAll()
    val tags: Flow<List<TagEntity>> = dao.observeTags()

    fun observe(id: Long): Flow<NoteWithDetails?> = dao.observeById(id)
    suspend fun get(id: Long): NoteWithDetails? = dao.getById(id)

    suspend fun create(): Long {
        val now = System.currentTimeMillis()
        val order = (dao.minSortOrder() ?: 0L) - 1
        return dao.insertNote(NoteEntity(sortOrder = order, createdAt = now, updatedAt = now))
    }

    suspend fun saveContent(
        noteId: Long,
        title: String,
        titleHidden: Boolean,
        isChecklist: Boolean,
        blocks: List<BlockEntity>,
    ) {
        withContext(NonCancellable) {
            dao.updateContent(noteId, title, titleHidden, isChecklist, System.currentTimeMillis())
            dao.replaceBlocks(noteId, blocks.mapIndexed { i, b -> b.copy(id = 0, noteId = noteId, position = i) })
        }
    }

    suspend fun setPinned(ids: List<Long>, pinned: Boolean) = dao.setPinned(ids, pinned)
    suspend fun setArchived(ids: List<Long>, archived: Boolean) = dao.setArchived(ids, archived)
    suspend fun setColor(ids: List<Long>, colorIndex: Int) = dao.setColor(ids, colorIndex)

    suspend fun setReminder(ids: List<Long>, at: Long?) {
        dao.setReminder(ids, at)
        ids.forEach { if (at != null) scheduler.schedule(it, at) else scheduler.cancel(it) }
    }

    suspend fun clearReminder(id: Long) = dao.setReminder(listOf(id), null)

    suspend fun rescheduleAll() {
        val ids = dao.upcomingReminderIds(System.currentTimeMillis())
        if (ids.isEmpty()) return
        dao.getByIds(ids).forEach { d -> d.note.reminderAt?.let { scheduler.schedule(d.note.id, it) } }
    }

    suspend fun delete(ids: List<Long>) {
        if (ids.isEmpty()) return
        withContext(NonCancellable) {
            ids.forEach { scheduler.cancel(it) }
            dao.deleteNotes(ids)
            images.cleanup(dao.referencedImagePaths().toSet())
        }
    }

    suspend fun duplicate(ids: List<Long>) {
        dao.getByIds(ids).sortedByDescending { it.note.sortOrder }.forEach { d ->
            val now = System.currentTimeMillis()
            dao.shiftSortOrderAfter(d.note.sortOrder)
            val newId = dao.insertNote(
                d.note.copy(id = 0, sortOrder = d.note.sortOrder + 1, createdAt = now, updatedAt = now, reminderAt = null)
            )
            dao.insertBlocks(d.blocks.map { it.copy(id = 0, noteId = newId) })
            dao.insertCrossRefs(d.tags.map { NoteTagCrossRef(newId, it.id) })
        }
    }

    /** Re-assigns the existing sort slots of [orderedIds] so they appear in the given order. */
    suspend fun reorder(orderedIds: List<Long>) {
        val details = dao.getByIds(orderedIds)
        val slots = details.map { it.note.sortOrder }.sorted()
        if (slots.size != orderedIds.size) return
        orderedIds.forEachIndexed { i, id -> dao.setSortOrder(id, slots[i]) }
    }

    // --- Tags ---

    suspend fun createTag(name: String): Long? {
        val clean = name.trim()
        if (clean.isEmpty()) return null
        dao.findTagByName(clean)?.let { return it.id }
        return dao.insertTag(TagEntity(name = clean))
    }

    suspend fun renameTag(id: Long, name: String) {
        val clean = name.trim()
        if (clean.isNotEmpty()) dao.renameTag(id, clean)
    }

    suspend fun deleteTag(id: Long) = dao.deleteTag(id)

    suspend fun setTag(noteIds: List<Long>, tagId: Long, assigned: Boolean) {
        if (assigned) dao.insertCrossRefs(noteIds.map { NoteTagCrossRef(it, tagId) })
        else dao.removeTagFromNotes(tagId, noteIds)
    }
}
