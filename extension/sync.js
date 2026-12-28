// Two-way sync with the NoteTalker relay. Mirrors the phone's SyncManager so both sides resolve conflicts
// the same way: last write wins on `modifiedAt`, per note. Note bodies are AES-256-GCM encrypted
// (see crypto.js); the relay only ever sees opaque blobs.

import { buildPairingLink, decryptNote, encryptNote, importKey, randomB64Url } from './crypto.js';

export class RelayError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

const MAX_ROUNDS = 3;
const PUSH_CHUNK = 100;
export const PAIRING_LIFETIME_MS = 5 * 60_000;

export function normalizeRelayUrl(raw) {
  let u;
  try {
    u = new URL(String(raw).trim());
  } catch {
    return null;
  }
  if (u.protocol !== 'https:' && u.protocol !== 'http:') return null;
  if (u.username || u.password || u.search || u.hash) return null;
  return u.toString().replace(/\/+$/, '');
}

/** Only these fields travel between devices; reminders and ordering stay local to each device. */
export function toWire(note) {
  if (note.deleted) {
    return { v: 1, uuid: note.uuid, createdAt: note.createdAt, modifiedAt: note.modifiedAt, deleted: true };
  }
  return {
    v: 1,
    uuid: note.uuid,
    title: note.title,
    titleHidden: note.titleHidden,
    isChecklist: note.isChecklist,
    colorIndex: note.colorIndex,
    pinned: note.pinned,
    archived: note.archived,
    createdAt: note.createdAt,
    modifiedAt: note.modifiedAt,
    deleted: false,
    blocks: note.blocks.map((b) => {
      const out = { t: b.t };
      if (b.x) out.x = b.x;
      if (b.c) out.c = true;
      if (b.i) out.i = b.i;
      if (b.img) out.img = b.img;
      if (b.w) out.w = b.w;
      return out;
    }),
    tags: note.tags,
  };
}

/** Defensive copy of a decrypted remote note: unknown or malformed fields never reach the UI. */
export function fromWire(w) {
  const num = (v, d = 0) => (Number.isFinite(v) ? v : d);
  return {
    uuid: String(w.uuid).toLowerCase(),
    title: typeof w.title === 'string' ? w.title : '',
    titleHidden: w.titleHidden === true,
    isChecklist: w.isChecklist === true,
    colorIndex: num(w.colorIndex),
    pinned: w.pinned === true,
    archived: w.archived === true,
    createdAt: num(w.createdAt),
    modifiedAt: num(w.modifiedAt),
    deleted: w.deleted === true,
    blocks: (Array.isArray(w.blocks) ? w.blocks : []).map((b) => ({
      t: num(b?.t),
      x: typeof b?.x === 'string' ? b.x : '',
      c: b?.c === true,
      i: num(b?.i),
      img: typeof b?.img === 'string' ? b.img : undefined,
      w: num(b?.w),
    })),
    tags: (Array.isArray(w.tags) ? w.tags : []).filter((t) => typeof t === 'string'),
  };
}

export function createSyncer({ store, fetch: fetchFn = (...a) => globalThis.fetch(...a), now = () => Date.now() }) {
  let chain = Promise.resolve();

  async function call(pairing, method, path, body, headers = {}) {
    let res;
    try {
      res = await fetchFn(pairing.relayUrl + path, {
        method,
        headers: {
          Authorization: `Bearer ${pairing.token}`,
          Accept: 'application/json',
          ...(body ? { 'Content-Type': 'application/json' } : {}),
          ...headers,
        },
        body: body ? JSON.stringify(body) : undefined,
        redirect: 'error',
        signal: AbortSignal.timeout(20_000),
      });
    } catch (e) {
      throw new RelayError(0, "Can't reach the server");
    }
    const text = await res.text();
    let data = {};
    try { data = text ? JSON.parse(text) : {}; } catch { /* non-JSON error body */ }
    if (!res.ok) {
      const msg = res.status === 401 ? 'Pairing is no longer valid. Pair again.'
        : res.status === 429 ? 'Server is rate limiting requests'
        : data.error || `Server error (${res.status})`;
      throw new RelayError(res.status, msg);
    }
    return data;
  }

  /** Creates a new pairing (fresh key and token) on the relay and makes every local note pending upload. */
  async function createPairing({ relayUrl, registrationKey }) {
    const url = normalizeRelayUrl(relayUrl);
    if (!url) throw new Error('Enter a valid server address (https://...)');
    const pairing = { relayUrl: url, token: randomB64Url(32), key: randomB64Url(32), lastRev: 0 };
    await call(pairing, 'POST', '/v1/pairings', null, registrationKey ? { 'X-Registration-Key': registrationKey } : {});
    await store.savePairing(pairing);
    for (const n of await store.getAllNotes()) {
      if (n.deleted) await store.deleteNote(n.uuid);
      else await store.putNote({ ...n, dirty: true, remoteRev: 0 });
    }
    return pairing;
  }

  /** The QR payload. Re-showing it for the existing pairing lets a second phone join. */
  function pairingLink(pairing, expiresAt = now() + PAIRING_LIFETIME_MS) {
    return buildPairingLink({ relayUrl: pairing.relayUrl, token: pairing.token, key: pairing.key, expiresAt });
  }

  /** Deletes the relay copy, then forgets the pairing. Notes stay in the browser. */
  async function unpair({ force = false } = {}) {
    const pairing = await store.getPairing();
    if (!pairing) return;
    try {
      await call(pairing, 'DELETE', '/v1/pairings');
    } catch (e) {
      if (!(force || (e instanceof RelayError && e.status === 401))) throw e;
    }
    await store.clearPairing();
  }

  async function applyRecord(key, rec) {
    let remote;
    try {
      remote = fromWire(await decryptNote(key, rec.uuid, rec.blob));
    } catch {
      return; // not produced with our key, or tampered with
    }
    if (remote.uuid !== rec.uuid.toLowerCase()) return;

    const local = await store.getNote(remote.uuid);
    if (local && local.remoteRev >= rec.rev) return; // already have this revision (e.g. our own push)
    if (local && local.dirty && local.modifiedAt > remote.modifiedAt) {
      await store.putNote({ ...local, remoteRev: rec.rev }); // our newer unsynced edit wins
      return;
    }
    if (remote.deleted) {
      await store.deleteNote(remote.uuid);
      return;
    }
    await store.putNote({ ...remote, dirty: false, remoteRev: rec.rev });
  }

  async function pull(key) {
    for (;;) {
      const pairing = await store.getPairing();
      if (!pairing) return;
      const resp = await call(pairing, 'GET', `/v1/changes?since=${pairing.lastRev}`);
      for (const rec of resp.records) await applyRecord(key, rec);
      const newest = resp.records.reduce((m, r) => Math.max(m, r.rev), resp.latest ?? 0);
      if (newest > pairing.lastRev) {
        const fresh = await store.getPairing();
        if (fresh) await store.savePairing({ ...fresh, lastRev: newest });
      }
      if (!(resp.more && resp.records.length)) return;
    }
  }

  /** @returns true when the relay reported conflicts and another pull is needed. */
  async function push(key) {
    const dirty = (await store.getAllNotes()).filter((n) => n.dirty);
    let conflicts = false;
    for (let i = 0; i < dirty.length; i += PUSH_CHUNK) {
      const pairing = await store.getPairing();
      if (!pairing) return false;
      const chunk = dirty.slice(i, i + PUSH_CHUNK);
      const records = [];
      for (const n of chunk) {
        records.push({ uuid: n.uuid, baseRev: n.remoteRev, blob: await encryptNote(key, n.uuid, toWire(n)) });
      }
      const resp = await call(pairing, 'POST', '/v1/push', { records });
      for (const r of resp.results) {
        const sent = chunk.find((n) => n.uuid === r.uuid);
        if (!sent) continue;
        if (r.status === 'ok') {
          const current = await store.getNote(r.uuid);
          if (!current) continue;
          if (current.modifiedAt === sent.modifiedAt) {
            if (current.deleted) await store.deleteNote(r.uuid); // tombstone delivered
            else await store.putNote({ ...current, dirty: false, remoteRev: r.rev });
          } else {
            await store.putNote({ ...current, remoteRev: r.rev }); // edited again while pushing: stay dirty
          }
        } else if (r.status === 'conflict') {
          conflicts = true;
        } else if (r.status === 'full') {
          throw new RelayError(507, 'Relay storage is full');
        }
      }
    }
    return conflicts;
  }

  async function runSync() {
    const pairing = await store.getPairing();
    if (!pairing) return { paired: false };
    const key = await importKey(pairing.key);
    let rounds = 0;
    let conflicts;
    do {
      await pull(key);
      conflicts = await push(key);
      rounds++;
    } while (conflicts && rounds < MAX_ROUNDS);
    return { paired: true };
  }

  /** Syncs once; calls are serialised so overlapping triggers never interleave. */
  function syncOnce() {
    const next = chain.then(runSync, runSync);
    chain = next.catch(() => {});
    return next;
  }

  return { createPairing, pairingLink, unpair, syncOnce };
}

/**
 * Keeps [syncer] running while the page is open: once at start, every [intervalMs], and shortly after
 * [trigger] is called. Reports a status object through [onStatus].
 */
export function startSyncLoop(syncer, store, { intervalMs = 20_000, debounceMs = 1500, onStatus = () => {} } = {}) {
  let timer = null;
  let poll = null;
  let stopped = false;

  async function tick() {
    if (stopped) return;
    const pairing = await store.getPairing();
    if (!pairing) return onStatus({ state: 'notpaired' });
    onStatus({ state: 'syncing' });
    try {
      await syncer.syncOnce();
      onStatus({ state: 'synced', at: Date.now() });
    } catch (e) {
      onStatus({ state: 'error', message: e instanceof RelayError || e instanceof Error ? e.message : 'Sync failed' });
    }
  }

  poll = setInterval(() => { if (document.visibilityState !== 'hidden') tick(); }, intervalMs);
  tick();
  return {
    trigger(delayMs = debounceMs) {
      clearTimeout(timer);
      timer = setTimeout(tick, delayMs);
    },
    stop() {
      stopped = true;
      clearTimeout(timer);
      clearInterval(poll);
    },
  };
}
