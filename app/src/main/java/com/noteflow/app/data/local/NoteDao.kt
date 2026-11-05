package com.noteflow.app.data.local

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
    @Query("SELECT * FROM notes ORDER BY sortOrder ASC")
    fun observeAll(): Flow<List<NoteWithDetails>>

    @Transaction
    @Query("SELECT * FROM notes ORDER BY sortOrder ASC")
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

    @Query("UPDATE notes SET title = :title, titleHidden = :titleHidden, isChecklist = :isChecklist, updatedAt = :now WHERE id = :id")
    suspend fun updateContent(id: Long, title: String, titleHidden: Boolean, isChecklist: Boolean, now: Long)

    @Query("DELETE FROM blocks WHERE noteId = :noteId")
    suspend fun deleteBlocks(noteId: Long)

    @Query("DELETE FROM notes WHERE id IN (:ids)")
    suspend fun deleteNotes(ids: List<Long>)

    @Query("SELECT MIN(sortOrder) FROM notes")
    suspend fun minSortOrder(): Long?

    @Query("UPDATE notes SET sortOrder = sortOrder + 1 WHERE sortOrder > :order")
    suspend fun shiftSortOrderAfter(order: Long)

    @Query("UPDATE notes SET sortOrder = :order WHERE id = :id")
    suspend fun setSortOrder(id: Long, order: Long)

    @Query("UPDATE notes SET pinned = :pinned, archived = CASE WHEN :pinned THEN 0 ELSE archived END WHERE id IN (:ids)")
    suspend fun setPinned(ids: List<Long>, pinned: Boolean)

    @Query("UPDATE notes SET archived = :archived, pinned = CASE WHEN :archived THEN 0 ELSE pinned END WHERE id IN (:ids)")
    suspend fun setArchived(ids: List<Long>, archived: Boolean)

    @Query("UPDATE notes SET colorIndex = :colorIndex WHERE id IN (:ids)")
    suspend fun setColor(ids: List<Long>, colorIndex: Int)

    @Query("UPDATE notes SET reminderAt = :at WHERE id IN (:ids)")
    suspend fun setReminder(ids: List<Long>, at: Long?)

    @Query("SELECT id FROM notes WHERE reminderAt IS NOT NULL AND reminderAt > :now")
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

    // --- Composite operations ---

    @Transaction
    suspend fun replaceBlocks(noteId: Long, blocks: List<BlockEntity>) {
        deleteBlocks(noteId)
        if (blocks.isNotEmpty()) insertBlocks(blocks)
    }
}
