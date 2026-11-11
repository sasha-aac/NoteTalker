package com.notetalker.app.sync

import com.notetalker.app.data.ImageStore
import com.notetalker.app.data.NoteRepository
import com.notetalker.app.data.SettingsRepository
import com.notetalker.app.data.local.BlockEntity
import com.notetalker.app.data.local.BlockType
import com.notetalker.app.data.local.NoteEntity
import com.notetalker.app.data.local.NoteWithDetails
import com.notetalker.app.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SyncStatus {
    /** The "Local Server Sync" toggle is off. */
    data object Off : SyncStatus
    data object NotPaired : SyncStatus
    data object Syncing : SyncStatus
    data class Synced(val at: Long) : SyncStatus
    data class Error(val message: String) : SyncStatus
}

/**
 * Optional two-way sync with the NoteTalker relay. Nothing here runs (no network, no timers) unless the
 * user switched on "Local Server Sync" and paired with a desktop.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@Singleton
class SyncManager @Inject constructor(
    private val repo: NoteRepository,
    private val settings: SettingsRepository,
    private val store: PairingStore,
    private val client: RelayClient,
    private val images: ImageStore,
    private val scope: CoroutineScope,
) {
    private val _status = MutableStateFlow<SyncStatus>(SyncStatus.Off)
    val status: StateFlow<SyncStatus> = _status.asStateFlow()
    val pairing: StateFlow<Pairing?> = store.pairing

    private val trigger = Channel<Unit>(Channel.CONFLATED)
    private val syncLock = Mutex()
    private var started = false

    /** Call once from Application.onCreate. */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            combine(settings.syncEnabled, store.pairing.pairingIdentity()) { enabled, id -> enabled to id }
                .distinctUntilChanged()
                .collectLatest { (enabled, id) ->
                    when {
                        !enabled -> _status.value = SyncStatus.Off
                        id == null -> _status.value = SyncStatus.NotPaired
                        else -> runLoop()
                    }
                }
        }
    }

    /** Asks the running loop to sync soon (app resumed, user pressed "Sync now"). No-op when sync is off. */
    fun requestSync() {
        trigger.trySend(Unit)
    }

    /** Applies a validated pairing: resets per-note sync bookkeeping and switches sync on. */
    suspend fun pair(link: PairingLink) {
        syncLock.withLock {
            repo.resetSyncState()
            store.save(Pairing(relayUrl = link.relayUrl, token = link.token, key = link.key, lastRev = 0))
        }
        settings.setSyncEnabled(true)
        requestSync()
    }

    /** Forgets the pairing on this phone. Notes stay on the phone; the relay copy is left for the desktop. */
    suspend fun unpair() {
        syncLock.withLock { store.clear() }
        settings.setSyncEnabled(false)
    }

    private suspend fun runLoop() = coroutineScope {
        // Sync shortly after local edits settle, plus a periodic poll for changes made on the desktop.
        launch {
            repo.dirtyStamp.distinctUntilChanged().drop(1).debounce(2_000).collectLatest { if (it > 0) requestSync() }
        }
        trigger.trySend(Unit) // initial sync
        while (true) {
            trigger.receive()
            syncOnce()
            // Wake early only when something asks for it; otherwise poll once a minute.
            withTimeoutOrNull(POLL_MS) { trigger.receive() }?.let { trigger.trySend(Unit) }
        }
    }

    private suspend fun syncOnce() = syncLock.withLock {
        val p = store.pairing.value ?: return@withLock
        _status.value = SyncStatus.Syncing
        try {
            val key = SyncCrypto.decodeKey(p.key) ?: throw IOException("Stored encryption key is invalid. Pair again.")
            var rounds = 0
            do {
                pull(key)
                val conflicts = push(key)
                rounds++
            } while (conflicts && rounds < MAX_ROUNDS)
            repo.purgeSyncedTombstones()
            _status.value = SyncStatus.Synced(System.currentTimeMillis())
        } catch (e: CancellationException) {
            throw e
        } catch (e: RelayException) {
            AppLogger.e("SyncManager", "Relay rejected sync (${e.status})", e)
            _status.value = SyncStatus.Error(e.message ?: "Sync failed")
        } catch (e: IOException) {
            AppLogger.e("SyncManager", "Sync failed", e)
            _status.value = SyncStatus.Error("Can't reach the server")
        } catch (e: Exception) {
            AppLogger.e("SyncManager", "Sync failed unexpectedly", e)
            _status.value = SyncStatus.Error("Sync failed")
        }
    }

    // ---------- pull ----------

    private suspend fun pull(key: ByteArray) {
        var more: Boolean
        do {
            val p = store.pairing.value ?: return
            val resp = client.changes(p, p.lastRev)
            resp.records.forEach { applyRecord(key, it) }
            // Only advance past records we have processed.
            val newest = resp.records.maxOfOrNull { it.rev } ?: resp.latest
            if (newest > p.lastRev) store.updateLastRev(newest)
            more = resp.more && resp.records.isNotEmpty()
        } while (more)
    }

    private suspend fun applyRecord(key: ByteArray, rec: RelayRecord) {
        val remote = runCatching {
            SyncJson.decodeFromString<SyncNote>(String(SyncCrypto.decrypt(key, rec.uuid, rec.blob), Charsets.UTF_8))
        }.getOrElse { e ->
            // A record that fails authentication was not produced with our key (or was tampered with): ignore it.
            AppLogger.e("SyncManager", "Ignoring undecryptable record ${rec.uuid}", e)
            return
        }
        if (!remote.uuid.equals(rec.uuid, ignoreCase = true)) return

        val local = repo.noteByUuid(rec.uuid)
        if (local != null && local.note.remoteRev >= rec.rev) return // already have this revision (e.g. our own push)

        if (local != null && local.note.dirty && local.note.modifiedAt > remote.modifiedAt) {
            // Our unsynced edit is newer: keep it and make the next push build on the relay's revision.
            repo.setRemoteRev(rec.uuid, rec.rev)
            return
        }
        if (remote.deleted) {
            repo.applyRemoteDelete(rec.uuid)
            return
        }
        val base = local?.note
        val entity = NoteEntity(
            id = base?.id ?: 0,
            uuid = rec.uuid.lowercase(),
            title = remote.title,
            titleHidden = remote.titleHidden,
            isChecklist = remote.isChecklist,
            colorIndex = remote.colorIndex,
            pinned = remote.pinned,
            archived = remote.archived,
            sortOrder = base?.sortOrder ?: 0,
            createdAt = base?.createdAt?.takeIf { it > 0 } ?: remote.createdAt.takeIf { it > 0 } ?: remote.modifiedAt,
            updatedAt = remote.modifiedAt,
            reminderAt = base?.reminderAt,
            deleted = false,
            dirty = false,
            modifiedAt = remote.modifiedAt,
            remoteRev = rec.rev,
        )
        val blocks = remote.blocks.mapNotNull { b ->
            if (b.t == BlockType.IMAGE) {
                val path = b.img?.let(images::pathFor) ?: return@mapNotNull null
                BlockEntity(noteId = 0, position = 0, type = b.t, imagePath = path, wrap = b.w)
            } else {
                BlockEntity(noteId = 0, position = 0, type = b.t, text = b.x, checked = b.c, indent = b.i)
            }
        }
        repo.applyRemote(entity, blocks, remote.tags)
    }

    // ---------- push ----------

    /** @return true when the relay reported conflicts, so the caller should pull and try again. */
    private suspend fun push(key: ByteArray): Boolean {
        val dirty = repo.dirtyNotes()
        if (dirty.isEmpty()) return false
        var conflicts = false
        for (chunk in dirty.chunked(PUSH_CHUNK)) {
            val p = store.pairing.value ?: return false
            val byUuid = chunk.associateBy { it.note.uuid }
            val records = chunk.map { d ->
                val note = toSyncNote(d)
                val blob = SyncCrypto.encrypt(key, note.uuid, SyncJson.encodeToString(note).toByteArray(Charsets.UTF_8))
                PushRecord(uuid = note.uuid, baseRev = d.note.remoteRev, blob = blob)
            }
            val resp = client.push(p, records)
            for (r in resp.results) {
                val sent = byUuid[r.uuid] ?: continue
                when (r.status) {
                    "ok" -> repo.markSynced(r.uuid, r.rev, sent.note.modifiedAt)
                    "conflict" -> conflicts = true
                    "full" -> throw RelayException(507, "Relay storage is full")
                }
            }
        }
        return conflicts
    }

    private fun toSyncNote(d: NoteWithDetails): SyncNote {
        val n = d.note
        if (n.deleted) {
            return SyncNote(uuid = n.uuid, createdAt = n.createdAt, modifiedAt = n.modifiedAt, deleted = true)
        }
        return SyncNote(
            uuid = n.uuid,
            title = n.title,
            titleHidden = n.titleHidden,
            isChecklist = n.isChecklist,
            colorIndex = n.colorIndex,
            pinned = n.pinned,
            archived = n.archived,
            createdAt = n.createdAt,
            modifiedAt = n.modifiedAt,
            blocks = d.blocks.map { b ->
                if (b.type == BlockType.IMAGE) {
                    SyncBlock(t = b.type, img = b.imagePath?.let { File(it).name }, w = b.wrap)
                } else {
                    SyncBlock(t = b.type, x = b.text, c = b.checked, i = b.indent)
                }
            },
            tags = d.tags.map { it.name },
        )
    }

    /** Only the identity matters for restarting the loop; token refreshes of lastRev must not restart it. */
    private fun StateFlow<Pairing?>.pairingIdentity() =
        kotlinx.coroutines.flow.flow {
            this@pairingIdentity.collect { emit(it?.let { p -> p.relayUrl + "|" + p.token }) }
        }

    private companion object {
        const val POLL_MS = 60_000L
        const val MAX_ROUNDS = 3
        const val PUSH_CHUNK = 100
    }
}
