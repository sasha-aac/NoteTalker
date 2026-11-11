package com.notetalker.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteBackupSerializerTest {
    @Test
    fun `serializes and restores notes with tags and blocks`() {
        val notes = listOf(
            NoteBackupEntry(
                title = "Trip ideas",
                titleHidden = false,
                isChecklist = false,
                colorIndex = 2,
                pinned = true,
                archived = false,
                sortOrder = 4L,
                createdAt = 1000L,
                updatedAt = 2000L,
                reminderAt = 3000L,
                blocks = listOf(
                    NoteBlockBackup(type = 0, text = "Book flights", checked = false, indent = 0, imagePath = null, wrap = 0),
                    NoteBlockBackup(type = 2, text = "Pack charger", checked = true, indent = 0, imagePath = null, wrap = 0),
                ),
                tags = listOf("travel", "urgent"),
            )
        )

        val json = NoteBackupSerializer.toJson(notes)
        assertTrue(json.contains("Trip ideas"))
        assertTrue(json.contains("travel"))

        val restored = NoteBackupSerializer.fromJson(json)
        assertEquals(1, restored.size)
        assertEquals("Trip ideas", restored[0].title)
        assertEquals(listOf("travel", "urgent"), restored[0].tags)
        assertEquals(2, restored[0].blocks.size)
    }

    @Test
    fun `uuid survives a round trip and old backups without uuid still load`() {
        val withUuid = NoteBackupEntry(uuid = "11111111-1111-4111-8111-111111111111", title = "A")
        val restored = NoteBackupSerializer.fromJson(NoteBackupSerializer.toJson(listOf(withUuid)))
        assertEquals("11111111-1111-4111-8111-111111111111", restored[0].uuid)

        val legacy = """{"version":1,"notes":[{"title":"Old"}]}"""
        val old = NoteBackupSerializer.fromJson(legacy)
        assertEquals(1, old.size)
        assertEquals("Old", old[0].title)
        assertEquals(null, old[0].uuid)
    }
}
