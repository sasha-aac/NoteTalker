// Run with: node extension/gen-vector.mjs   (prints the cross-platform crypto test vector)
import { encryptNote, importKey, toB64Url } from './crypto.js';

const keyBytes = new Uint8Array(32).map((_, i) => i + 1);
const iv = new Uint8Array(12).map((_, i) => 0xa0 + i);
const uuid = '22222222-2222-4222-8222-222222222222';
const note = { v: 1, uuid, title: 'Héllo ✓', blocks: [{ t: 0, x: 'line one' }], tags: ['a'] };

const key = await importKey(toB64Url(keyBytes));
console.log(JSON.stringify({ key: toB64Url(keyBytes), uuid, plaintext: JSON.stringify(note), blob: await encryptNote(key, uuid, note, iv) }, null, 2));
