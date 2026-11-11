package com.notetalker.app.data

import com.notetalker.app.logging.AppLogger
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class NoteBlockBackup(
    val type: Int = 0,
    val text: String = "",
    val checked: Boolean = false,
    val indent: Int = 0,
    val imagePath: String? = null,
    val wrap: Int = 0,
)

@Serializable
data class NoteBackupEntry(
    /** Optional so older backups still import; lets a re-import skip notes that already exist. */
    val uuid: String? = null,
    val title: String = "",
    val titleHidden: Boolean = false,
    val isChecklist: Boolean = false,
    val colorIndex: Int = 0,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val sortOrder: Long = 0,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val reminderAt: Long? = null,
    val blocks: List<NoteBlockBackup> = emptyList(),
    val tags: List<String> = emptyList(),
)

@Serializable
private data class NoteBackupFile(
    val version: Int = 1,
    val exportedAt: Long = 0L,
    val notes: List<NoteBackupEntry> = emptyList(),
)

object NoteBackupSerializer {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    fun toJson(notes: List<NoteBackupEntry>): String =
        json.encodeToString(NoteBackupFile.serializer(), NoteBackupFile(version = 1, exportedAt = System.currentTimeMillis(), notes = notes))

    fun fromJson(raw: String): List<NoteBackupEntry> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val file = json.decodeFromString(NoteBackupFile.serializer(), raw)
            file.notes
        }.recoverCatching {
            json.decodeFromString(ListSerializer(NoteBackupEntry.serializer()), raw)
        }.onFailure { e ->
            AppLogger.e("NoteBackupSerializer", "Failed to parse backup file", e)
        }.getOrElse { emptyList() }
    }
}
