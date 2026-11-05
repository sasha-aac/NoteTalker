package com.noteflow.app.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Junction
import androidx.room.PrimaryKey
import androidx.room.Relation

/**
 * A note. Its content (text paragraphs, images, checklist items) lives in [BlockEntity] rows so a
 * checklist is simply a mode of the note editor rather than a separate feature.
 */
@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String = "",
    /** True when the user dismissed the optional title field. */
    val titleHidden: Boolean = false,
    /** True when the editor shows the body as a checklist ("Show checkboxes"). */
    val isChecklist: Boolean = false,
    val colorIndex: Int = 0,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    /** Ascending = display order on the index page (new notes get the lowest value). */
    val sortOrder: Long = 0,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val reminderAt: Long? = null,
)

object BlockType {
    const val TEXT = 0
    const val IMAGE = 1
    const val CHECK = 2
}

object ImageWrap {
    const val INLINE = 0
    const val LEFT = 1
    const val RIGHT = 2
}

@Entity(
    tableName = "blocks",
    foreignKeys = [
        ForeignKey(
            entity = NoteEntity::class,
            parentColumns = ["id"],
            childColumns = ["noteId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("noteId")],
)
data class BlockEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val noteId: Long,
    val position: Int,
    val type: Int,
    val text: String = "",
    val checked: Boolean = false,
    /** 0 = top level item, 1 = sub-item. */
    val indent: Int = 0,
    val imagePath: String? = null,
    val wrap: Int = ImageWrap.INLINE,
)

@Entity(tableName = "tags", indices = [Index(value = ["name"], unique = true)])
data class TagEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
)

@Entity(
    tableName = "note_tags",
    primaryKeys = ["noteId", "tagId"],
    foreignKeys = [
        ForeignKey(
            entity = NoteEntity::class,
            parentColumns = ["id"],
            childColumns = ["noteId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["id"],
            childColumns = ["tagId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("tagId")],
)
data class NoteTagCrossRef(
    val noteId: Long,
    val tagId: Long,
)

data class NoteWithDetails(
    @Embedded val note: NoteEntity,
    @Relation(parentColumn = "id", entityColumn = "noteId")
    val rawBlocks: List<BlockEntity>,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = NoteTagCrossRef::class,
            parentColumn = "noteId",
            entityColumn = "tagId",
        ),
    )
    val tags: List<TagEntity>,
) {
    val blocks: List<BlockEntity> get() = rawBlocks.sortedBy { it.position }
}
