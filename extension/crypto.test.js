import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { decryptNote, encryptNote, fromB64Url, importKey, randomB64Url, toB64Url } from './crypto.js';

const vector = JSON.parse(readFileSync(new URL('./crypto-vector.json', import.meta.url), 'utf8'));

test('decrypts the shared test vector (the same one the Android tests use)', async () => {
  const key = await importKey(vector.key);
  assert.deepEqual(await decryptNote(key, vector.uuid, vector.blob), JSON.parse(vector.plaintext));
});

test('produces the shared test vector byte for byte with the fixed iv', async () => {
  const key = await importKey(vector.key);
  const iv = new Uint8Array(12).map((_, i) => 0xa0 + i);
  assert.equal(await encryptNote(key, vector.uuid, JSON.parse(vector.plaintext), iv), vector.blob);
});

test('the uuid is authenticated and tampering is detected', async () => {
  const key = await importKey(vector.key);
  await assert.rejects(decryptNote(key, '33333333-3333-4333-8333-333333333333', vector.blob));
  const raw = fromB64Url(vector.blob);
  raw[raw.length - 1] ^= 1;
  await assert.rejects(decryptNote(key, vector.uuid, toB64Url(raw)));
  await assert.rejects(decryptNote(key, vector.uuid, 'AAAA'));
});

test('random ivs make repeated encryptions differ; keys must be 32 bytes', async () => {
  const key = await importKey(randomB64Url(32));
  const a = await encryptNote(key, vector.uuid, { x: 1 });
  const b = await encryptNote(key, vector.uuid, { x: 1 });
  assert.notEqual(a, b);
  assert.throws(() => importKey(randomB64Url(16)), /32 bytes/);
});
