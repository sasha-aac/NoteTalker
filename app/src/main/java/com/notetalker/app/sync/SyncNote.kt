package com.notetalker.app.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The decrypted note body exchanged through the relay. Reminders and sort order stay device-local. */
@Serializable
data class SyncNote(
    val v: Int = 1,
    val uuid: String,
    val title: String = "",
    val titleHidden: Boolean = false,
    val isChecklist: Boolean = false,
    val colorIndex: Int = 0,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val createdAt: Long = 0,
    val modifiedAt: Long = 0,
    val deleted: Boolean = false,
    val blocks: List<SyncBlock> = emptyList(),
    val tags: List<String> = emptyList(),
)

/**
 * [img] is the image's file name. Image bytes are not synced yet: a device only shows an image block
 * when it already has that file (for example because it created the image).
 */
@Serializable
data class SyncBlock(
    val t: Int = 0,
    val x: String = "",
    val c: Boolean = false,
    val i: Int = 0,
    val img: String? = null,
    val w: Int = 0,
)

internal val SyncJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}
