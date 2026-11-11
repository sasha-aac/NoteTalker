package com.notetalker.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {

    @Transaction
    @Query("SELECT * FROM notes WHERE deleted = 0 ORDER BY sortOrder ASC")
    fun observeAll(): Flow<List<NoteWithDetails>>

    @Transaction
    @Query("SELECT * FROM notes WHERE deleted = 0 ORDER BY sortOrder ASC")
    suspend fun getAll(): List<NoteWithDetails>

    @Transaction
    @Query("SELECT * FROM notes WHERE id = :id")
    fun observeById(id: Long): Flow<NoteWithDetails?>

    @Transaction
    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun getById(id: Long): NoteWithDetails?

    @Transaction
    @Query("SELECT * FROM notes WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<NoteWithDetails>

    @Insert
    suspend fun insertNote(note: NoteEntity): Long

    @Update
    suspend fun updateNote(note: NoteEntity)

    @Insert
    suspend fun insertBlocks(blocks: List<BlockEntity>)

    @Query("UPDATE notes SET title = :title, titleHidden = :titleHidden, isChecklist = :isChecklist, updatedAt = :now, modifiedAt = :now, dirty = 1 WHERE id = :id")
    suspend fun updateContent(id: Long, title: String, titleHidden: Boolean, isChecklist: Boolean, now: Long)

    @Query("DELETE FROM blocks WHERE noteId = :noteId")
    suspend fun deleteBlocks(noteId: Long)

    @Query("DELETE FROM notes WHERE id IN (:ids)")
    suspend fun deleteNotes(ids: List<Long>)

    @Query("SELECT id FROM notes WHERE id IN (:ids) AND remoteRev = 0")
    suspend fun neverSyncedIds(ids: List<Long>): List<Long>

    /** Keeps the row as a tombstone so the deletion can be pushed to the relay. */
    @Query("UPDATE notes SET deleted = 1, dirty = 1, modifiedAt = :now, reminderAt = NULL WHERE id IN (:ids)")
    suspend fun softDeleteNotes(ids: List<Long>, now: Long)

    @Query("DELETE FROM blocks WHERE noteId IN (:ids)")
    suspend fun deleteBlocksForNotes(ids: List<Long>)

    @Query("DELETE FROM note_tags WHERE noteId IN (:ids)")
    suspend fun deleteCrossRefsForNotes(ids: List<Long>)

    @Query("SELECT MIN(sortOrder) FROM notes")
    suspend fun minSortOrder(): Long?

    @Query("UPDATE notes SET sortOrder = sortOrder + 1 WHERE sortOrder > :order")
    suspend fun shiftSortOrderAfter(order: Long)

    @Query("UPDATE notes SET sortOrder = :order WHERE id = :id")
    suspend fun setSortOrder(id: Long, order: Long)

    @Query("UPDATE notes SET pinned = :pinned, archived = CASE WHEN :pinned THEN 0 ELSE archived END, modifiedAt = :now, dirty = 1 WHERE id IN (:ids)")
    suspend fun setPinned(ids: List<Long>, pinned: Boolean, now: Long)

    @Query("UPDATE notes SET archived = :archived, pinned = CASE WHEN :archived THEN 0 ELSE pinned END, modifiedAt = :now, dirty = 1 WHERE id IN (:ids)")
    suspend fun setArchived(ids: List<Long>, archived: Boolean, now: Long)

    @Query("UPDATE notes SET colorIndex = :colorIndex, modifiedAt = :now, dirty = 1 WHERE id IN (:ids)")
    suspend fun setColor(ids: List<Long>, colorIndex: Int, now: Long)

    @Query("UPDATE notes SET reminderAt = :at WHERE id IN (:ids)")
    suspend fun setReminder(ids: List<Long>, at: Long?)

    @Query("SELECT id FROM notes WHERE deleted = 0 AND reminderAt IS NOT NULL AND reminderAt > :now")
    suspend fun upcomingReminderIds(now: Long): List<Long>

    @Query("SELECT DISTINCT imagePath FROM blocks WHERE imagePath IS NOT NULL")
    suspend fun referencedImagePaths(): List<String>

    // --- Tags ---

    @Query("SELECT * FROM tags ORDER BY name COLLATE NOCASE ASC")
    fun observeTags(): Flow<List<TagEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTag(tag: TagEntity): Long

    @Query("SELECT * FROM tags WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun findTagByName(name: String): TagEntity?

    @Query("UPDATE tags SET name = :name WHERE id = :id")
    suspend fun renameTag(id: Long, name: String)

    @Query("DELETE FROM tags WHERE id = :id")
    suspend fun deleteTag(id: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCrossRefs(refs: List<NoteTagCrossRef>)

    @Query("DELETE FROM note_tags WHERE tagId = :tagId AND noteId IN (:noteIds)")
    suspend fun removeTagFromNotes(tagId: Long, noteIds: List<Long>)

    @Query("UPDATE notes SET dirty = 1, modifiedAt = :now WHERE id IN (:ids)")
    suspend fun markDirty(ids: List<Long>, now: Long)

    @Query("UPDATE notes SET dirty = 1, modifiedAt = :now WHERE id IN (SELECT noteId FROM note_tags WHERE tagId = :tagId)")
    suspend fun markTagNotesDirty(tagId: Long, now: Long)

    @Query("DELETE FROM note_tags WHERE noteId = :noteId")
    suspend fun deleteCrossRefsForNote(noteId: Long)

    // --- Sync ---

    @Transaction
    @Query("SELECT * FROM notes WHERE dirty = 1")
    suspend fun getDirty(): List<NoteWithDetails>

    @Transaction
    @Query("SELECT * FROM notes WHERE uuid = :uuid")
    suspend fun getByUuid(uuid: String): NoteWithDetails?

    /** Emits whenever the newest unsynced edit changes, so the sync loop can react to typing. */
    @Query("SELECT COALESCE(MAX(modifiedAt), 0) FROM notes WHERE dirty = 1")
    fun observeDirtyStamp(): Flow<Long>

    @Query("UPDATE notes SET remoteRev = :rev WHERE uuid = :uuid")
    suspend fun setRemoteRev(uuid: String, rev: Long)

    /** Clears the dirty flag only if the note was not edited again while the push was in flight. */
    @Query("UPDATE notes SET dirty = CASE WHEN modifiedAt = :modifiedAt THEN 0 ELSE dirty END, remoteRev = :rev WHERE uuid = :uuid")
    suspend fun markSynced(uuid: String, rev: Long, modifiedAt: Long)

    /** Tombstones that the relay already knows about are no longer needed locally. */
    @Query("DELETE FROM notes WHERE deleted = 1 AND dirty = 0")
    suspend fun purgeSyncedTombstones()

    /** Forgets every relay revision, used when pairing with a different relay. */
    @Query("UPDATE notes SET remoteRev = 0, dirty = 1 WHERE deleted = 0")
    suspend fun resetSyncState()

    @Query("DELETE FROM notes WHERE deleted = 1")
    suspend fun deleteAllTombstones()

    // --- Composite operations ---

    @Transaction
    suspend fun replaceBlocks(noteId: Long, blocks: List<BlockEntity>) {
        deleteBlocks(noteId)
        if (blocks.isNotEmpty()) insertBlocks(blocks)
    }

    /** Inserts or overwrites a note received from the relay, including its blocks and tags. */
    @Transaction
    suspend fun upsertRemote(note: NoteEntity, blocks: List<BlockEntity>, tagNames: List<String>) {
        val noteId = if (note.id == 0L) insertNote(note) else { updateNote(note); note.id }
        deleteBlocks(noteId)
        if (blocks.isNotEmpty()) insertBlocks(blocks.mapIndexed { i, b -> b.copy(id = 0, noteId = noteId, position = i) })
        deleteCrossRefsForNote(noteId)
        val tagIds = tagNames.mapNotNull { name ->
            val clean = name.trim()
            if (clean.isEmpty()) null else (findTagByName(clean)?.id ?: insertTag(TagEntity(name = clean)))
        }.distinct()
        if (tagIds.isNotEmpty()) insertCrossRefs(tagIds.map { NoteTagCrossRef(noteId, it) })
    }

    /** Deletes notes for good (never synced) or turns them into tombstones (already on the relay). */
    @Transaction
    suspend fun deleteOrTombstone(ids: List<Long>, now: Long) {
        if (ids.isEmpty()) return
        val hard = neverSyncedIds(ids)
        val soft = ids - hard.toSet()
        if (hard.isNotEmpty()) deleteNotes(hard)
        if (soft.isNotEmpty()) {
            deleteBlocksForNotes(soft)
            deleteCrossRefsForNotes(soft)
            softDeleteNotes(soft, now)
        }
    }
}
