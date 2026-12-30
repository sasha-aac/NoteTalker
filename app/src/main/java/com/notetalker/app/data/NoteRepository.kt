package com.notetalker.app.data

import com.notetalker.app.data.local.BlockEntity
import com.notetalker.app.data.local.NoteDao
import com.notetalker.app.data.local.NoteEntity
import com.notetalker.app.data.local.NoteTagCrossRef
import com.notetalker.app.data.local.NoteWithDetails
import com.notetalker.app.data.local.TagEntity
import com.notetalker.app.reminders.ReminderScheduler
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.UUID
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

    suspend fun setPinned(ids: List<Long>, pinned: Boolean) = dao.setPinned(ids, pinned, System.currentTimeMillis())
    suspend fun setArchived(ids: List<Long>, archived: Boolean) = dao.setArchived(ids, archived, System.currentTimeMillis())
    suspend fun setColor(ids: List<Long>, colorIndex: Int) = dao.setColor(ids, colorIndex, System.currentTimeMillis())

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
            dao.deleteOrTombstone(ids, System.currentTimeMillis())
            images.cleanup(dao.referencedImagePaths().toSet())
        }
    }

    suspend fun exportAllNotes(): String {
        val entries = dao.getAll().map { d ->
            NoteBackupEntry(
                uuid = d.note.uuid,
                title = d.note.title,
                titleHidden = d.note.titleHidden,
                isChecklist = d.note.isChecklist,
                colorIndex = d.note.colorIndex,
                pinned = d.note.pinned,
                archived = d.note.archived,
                sortOrder = d.note.sortOrder,
                createdAt = d.note.createdAt,
                updatedAt = d.note.updatedAt,
                reminderAt = d.note.reminderAt,
                blocks = d.blocks.map { b ->
                    NoteBlockBackup(
                        type = b.type,
                        text = b.text,
                        checked = b.checked,
                        indent = b.indent,
                        imagePath = b.imagePath,
                        wrap = b.wrap,
                    )
                },
                tags = d.tags.map { it.name },
            )
        }
        return NoteBackupSerializer.toJson(entries)
    }

    suspend fun importNotes(json: String): Int {
        val entries = NoteBackupSerializer.fromJson(json)
        if (entries.isEmpty()) return 0

        val baseOrder = dao.minSortOrder() ?: 0L
        var nextOrder = baseOrder - 1
        var imported = 0
        entries.forEach { entry ->
            val now = System.currentTimeMillis()
            val existing = entry.uuid?.takeIf { it.isNotBlank() }?.let { dao.getByUuid(it) }
            // Re-importing a backup must not duplicate notes that are already here.
            if (existing != null && !existing.note.deleted) return@forEach
            val uuid = entry.uuid?.takeIf { it.isNotBlank() && existing == null } ?: UUID.randomUUID().toString()
            val noteId = dao.insertNote(
                NoteEntity(
                    uuid = uuid,
                    title = entry.title,
                    titleHidden = entry.titleHidden,
                    isChecklist = entry.isChecklist,
                    colorIndex = entry.colorIndex,
                    pinned = entry.pinned,
                    archived = entry.archived,
                    sortOrder = nextOrder,
                    createdAt = if (entry.createdAt > 0) entry.createdAt else now,
                    updatedAt = if (entry.updatedAt > 0) entry.updatedAt else now,
                    reminderAt = entry.reminderAt,
                    dirty = true,
                    modifiedAt = now,
                ),
            )
            nextOrder -= 1
            imported++

            // Image paths in a backup are untrusted: only files that already live in this app's image store are kept.
            val blocks = entry.blocks.mapNotNull { block ->
                val path = block.imagePath
                if (path.isNullOrEmpty()) block
                else images.pathFor(path.substringAfterLast('/'))?.let { block.copy(imagePath = it) }
            }
            if (blocks.isNotEmpty()) {
                dao.insertBlocks(
                    blocks.mapIndexed { index, block ->
                        BlockEntity(
                            noteId = noteId,
                            position = index,
                            type = block.type,
                            text = block.text,
                            checked = block.checked,
                            indent = block.indent,
                            imagePath = block.imagePath,
                            wrap = block.wrap,
                        )
                    },
                )
            }

            val tagIds = entry.tags.mapNotNull { name ->
                val clean = name.trim()
                if (clean.isEmpty()) return@mapNotNull null
                val existing = dao.findTagByName(clean)
                existing?.id ?: dao.insertTag(TagEntity(name = clean))
            }.distinct()
            if (tagIds.isNotEmpty()) dao.insertCrossRefs(tagIds.map { NoteTagCrossRef(noteId, it) })
        }
        return imported
    }

    suspend fun duplicate(ids: List<Long>) {
        dao.getByIds(ids).sortedByDescending { it.note.sortOrder }.forEach { d ->
            val now = System.currentTimeMillis()
            dao.shiftSortOrderAfter(d.note.sortOrder)
            val newId = dao.insertNote(
                d.note.copy(
                    id = 0,
                    uuid = UUID.randomUUID().toString(),
                    sortOrder = d.note.sortOrder + 1,
                    createdAt = now,
                    updatedAt = now,
                    reminderAt = null,
                    deleted = false,
                    dirty = true,
                    modifiedAt = now,
                    remoteRev = 0,
                )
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
        if (clean.isNotEmpty()) {
            dao.markTagNotesDirty(id, System.currentTimeMillis())
            dao.renameTag(id, clean)
        }
    }

    suspend fun deleteTag(id: Long) {
        dao.markTagNotesDirty(id, System.currentTimeMillis())
        dao.deleteTag(id)
    }

    suspend fun setTag(noteIds: List<Long>, tagId: Long, assigned: Boolean) {
        if (assigned) dao.insertCrossRefs(noteIds.map { NoteTagCrossRef(it, tagId) })
        else dao.removeTagFromNotes(tagId, noteIds)
        dao.markDirty(noteIds, System.currentTimeMillis())
    }

    // --- Sync primitives (used by SyncRepository) ---

    val dirtyStamp: Flow<Long> = dao.observeDirtyStamp()

    suspend fun dirtyNotes(): List<NoteWithDetails> = dao.getDirty()
    suspend fun noteByUuid(uuid: String): NoteWithDetails? = dao.getByUuid(uuid)
    suspend fun setRemoteRev(uuid: String, rev: Long) = dao.setRemoteRev(uuid, rev)
    suspend fun markSynced(uuid: String, rev: Long, modifiedAt: Long) = dao.markSynced(uuid, rev, modifiedAt)
    suspend fun purgeSyncedTombstones() = dao.purgeSyncedTombstones()
    suspend fun resetSyncState() {
        dao.deleteAllTombstones()
        dao.resetSyncState()
    }

    /** Stores a note received from the relay; sort order and reminder stay device-local. */
    suspend fun applyRemote(note: NoteEntity, blocks: List<BlockEntity>, tagNames: List<String>) {
        withContext(NonCancellable) {
            val newOrder = if (note.id == 0L) (dao.minSortOrder() ?: 0L) - 1 else note.sortOrder
            dao.upsertRemote(note.copy(sortOrder = newOrder), blocks, tagNames)
            images.cleanup(dao.referencedImagePaths().toSet())
        }
    }

    /** Removes a note that was deleted on another device. */
    suspend fun applyRemoteDelete(uuid: String) {
        withContext(NonCancellable) {
            val local = dao.getByUuid(uuid) ?: return@withContext
            scheduler.cancel(local.note.id)
            dao.deleteNotes(listOf(local.note.id))
            images.cleanup(dao.referencedImagePaths().toSet())
        }
    }
}
