import test from 'node:test';
import assert from 'node:assert/strict';
import { createRelay } from '../relay/server.js';
import { createMemoryStore } from './store.js';
import { createSyncer, normalizeRelayUrl, toWire } from './sync.js';
import { newNote } from './notes.js';
import { decryptNote, encryptNote, importKey, randomB64Url } from './crypto.js';

async function withRelay(fn, options = {}) {
  const relay = createRelay({ dbPath: ':memory:', ...options });
  await new Promise((resolve) => relay.server.listen(0, '127.0.0.1', resolve));
  try {
    await fn(`http://127.0.0.1:${relay.server.address().port}`);
  } finally {
    await relay.close();
  }
}

/** Device A creates the pairing; device B receives the same credentials, as a phone would from the QR. */
async function twoDevices(url) {
  const a = { store: createMemoryStore() };
  a.syncer = createSyncer({ store: a.store });
  const pairing = await a.syncer.createPairing({ relayUrl: url, registrationKey: '' });
  const b = { store: createMemoryStore() };
  b.syncer = createSyncer({ store: b.store });
  await b.store.savePairing({ ...pairing, lastRev: 0 });
  return { a, b, pairing };
}

let clock = 1_000;
const tick = () => (clock += 1000);
const make = (title) => ({ ...newNote(tick()), title });

test('a note created on one device appears on the other, and edits travel back', async () => {
  await withRelay(async (url) => {
    const { a, b } = await twoDevices(url);
    const note = make('Hello');
    await a.store.putNote(note);
    await a.syncer.syncOnce();
    assert.equal((await a.store.getNote(note.uuid)).dirty, false);

    await b.syncer.syncOnce();
    const onB = await b.store.getNote(note.uuid);
    assert.equal(onB.title, 'Hello');
    assert.equal(onB.dirty, false);

    await b.store.putNote({ ...onB, title: 'Edited on B', modifiedAt: tick(), dirty: true });
    await b.syncer.syncOnce();
    await a.syncer.syncOnce();
    assert.equal((await a.store.getNote(note.uuid)).title, 'Edited on B');
  });
});

test('concurrent edits resolve to the most recent one on both devices', async () => {
  await withRelay(async (url) => {
    const { a, b } = await twoDevices(url);
    const note = make('base');
    await a.store.putNote(note);
    await a.syncer.syncOnce();
    await b.syncer.syncOnce();

    const onA = await a.store.getNote(note.uuid);
    const onB = await b.store.getNote(note.uuid);
    await a.store.putNote({ ...onA, title: 'older edit on A', modifiedAt: tick(), dirty: true });
    await b.store.putNote({ ...onB, title: 'newer edit on B', modifiedAt: tick(), dirty: true });

    await a.syncer.syncOnce(); // A pushes first
    await b.syncer.syncOnce(); // B is newer: wins the conflict
    await a.syncer.syncOnce();
    assert.equal((await a.store.getNote(note.uuid)).title, 'newer edit on B');
    assert.equal((await b.store.getNote(note.uuid)).title, 'newer edit on B');
    assert.equal((await b.store.getNote(note.uuid)).dirty, false);
  });
});

test('an older remote edit does not overwrite a newer unsynced local edit', async () => {
  await withRelay(async (url) => {
    const { a, b } = await twoDevices(url);
    const note = make('base');
    await a.store.putNote(note);
    await a.syncer.syncOnce();
    await b.syncer.syncOnce();

    const onB = await b.store.getNote(note.uuid);
    await b.store.putNote({ ...onB, title: 'B first', modifiedAt: tick(), dirty: true });
    await b.syncer.syncOnce();
    const onA = await a.store.getNote(note.uuid);
    await a.store.putNote({ ...onA, title: 'A later', modifiedAt: tick(), dirty: true });
    await a.syncer.syncOnce();
    await b.syncer.syncOnce();
    assert.equal((await b.store.getNote(note.uuid)).title, 'A later');
  });
});

test('deleting a note removes it on the other device and the tombstone is purged', async () => {
  await withRelay(async (url) => {
    const { a, b } = await twoDevices(url);
    const note = make('doomed');
    await a.store.putNote(note);
    await a.syncer.syncOnce();
    await b.syncer.syncOnce();
    assert.ok(await b.store.getNote(note.uuid));

    const onA = await a.store.getNote(note.uuid);
    await a.store.putNote({ ...onA, deleted: true, blocks: [], tags: [], modifiedAt: tick(), dirty: true });
    await a.syncer.syncOnce();
    assert.equal(await a.store.getNote(note.uuid), null, 'tombstone is dropped once delivered');
    await b.syncer.syncOnce();
    assert.equal(await b.store.getNote(note.uuid), null);
  });
});

test('records encrypted with a different key are ignored', async () => {
  await withRelay(async (url) => {
    const { a, pairing } = await twoDevices(url);
    const evil = make('forged');
    const wrongKey = await importKey(randomB64Url(32));
    await fetch(`${url}/v1/push`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${pairing.token}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ records: [{ uuid: evil.uuid, baseRev: 0, blob: await encryptNote(wrongKey, evil.uuid, toWire(evil)) }] }),
    });
    await a.syncer.syncOnce();
    assert.equal(await a.store.getNote(evil.uuid), null);
  });
});

test('the relay only stores ciphertext', async () => {
  await withRelay(async (url) => {
    const { a, pairing } = await twoDevices(url);
    await a.store.putNote(make('secret title'));
    await a.syncer.syncOnce();
    const res = await fetch(`${url}/v1/changes?since=0`, { headers: { Authorization: `Bearer ${pairing.token}` } });
    const body = await res.text();
    assert.ok(!body.includes('secret title'));
    const { records } = JSON.parse(body);
    const key = await importKey(pairing.key);
    assert.equal((await decryptNote(key, records[0].uuid, records[0].blob)).title, 'secret title');
  });
});

test('creating a pairing marks existing notes pending; unpair deletes the relay copy', async () => {
  await withRelay(async (url) => {
    const store = createMemoryStore();
    const syncer = createSyncer({ store });
    const old = { ...make('pre-existing'), dirty: false, remoteRev: 7 };
    await store.putNote(old);
    const pairing = await syncer.createPairing({ relayUrl: url, registrationKey: '' });
    const n = await store.getNote(old.uuid);
    assert.equal(n.dirty, true);
    assert.equal(n.remoteRev, 0);

    await syncer.unpair();
    assert.equal(await store.getPairing(), null);
    const res = await fetch(`${url}/v1/changes?since=0`, { headers: { Authorization: `Bearer ${pairing.token}` } });
    assert.equal(res.status, 401);
  });
});

test('registration key is sent when the relay requires one', async () => {
  await withRelay(async (url) => {
    const syncer = createSyncer({ store: createMemoryStore() });
    await assert.rejects(syncer.createPairing({ relayUrl: url, registrationKey: '' }), /Registration key required/);
    await syncer.createPairing({ relayUrl: url, registrationKey: 'hunter2' });
  }, { registrationKey: 'hunter2' });
});

test('normalizeRelayUrl accepts http(s) only and rejects credentials, query and fragments', () => {
  assert.equal(normalizeRelayUrl('https://example.com/'), 'https://example.com');
  assert.equal(normalizeRelayUrl('https://example.com/nt/'), 'https://example.com/nt');
  assert.equal(normalizeRelayUrl('ftp://example.com'), null);
  assert.equal(normalizeRelayUrl('https://u:p@example.com'), null);
  assert.equal(normalizeRelayUrl('https://example.com?x=1'), null);
  assert.equal(normalizeRelayUrl('nonsense'), null);
});
