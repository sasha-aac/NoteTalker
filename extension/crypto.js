// Wire format shared with the Android app (see SyncCrypto.kt):
//   blob = base64url( iv[12] || AES-256-GCM(ciphertext || tag[16]) ), AAD = the note uuid (lowercase ASCII)
// Keys and tokens travel in the pairing QR code as base64url without padding.

const enc = new TextEncoder();
const dec = new TextDecoder();

export function toB64Url(bytes) {
  let s = '';
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

export function fromB64Url(text) {
  const b64 = text.replace(/-/g, '+').replace(/_/g, '/');
  const s = atob(b64 + '='.repeat((4 - (b64.length % 4)) % 4));
  const out = new Uint8Array(s.length);
  for (let i = 0; i < s.length; i++) out[i] = s.charCodeAt(i);
  return out;
}

export function randomB64Url(byteLength = 32) {
  return toB64Url(crypto.getRandomValues(new Uint8Array(byteLength)));
}

export function importKey(keyB64Url) {
  const raw = fromB64Url(keyB64Url);
  if (raw.length !== 32) throw new Error('Sync key must be 32 bytes');
  return crypto.subtle.importKey('raw', raw, 'AES-GCM', false, ['encrypt', 'decrypt']);
}

/** Encrypts a JSON-serialisable note for [uuid]. [iv] is only injectable for tests. */
export async function encryptNote(key, uuid, note, iv = crypto.getRandomValues(new Uint8Array(12))) {
  const ct = new Uint8Array(
    await crypto.subtle.encrypt(
      { name: 'AES-GCM', iv, additionalData: enc.encode(uuid.toLowerCase()) },
      key,
      enc.encode(JSON.stringify(note)),
    ),
  );
  const out = new Uint8Array(iv.length + ct.length);
  out.set(iv, 0);
  out.set(ct, iv.length);
  return toB64Url(out);
}

/** Returns the decrypted note, or throws when the blob was tampered with or belongs to another uuid. */
export async function decryptNote(key, uuid, blob) {
  const raw = fromB64Url(blob);
  if (raw.length < 12 + 16) throw new Error('Blob too short');
  const plain = await crypto.subtle.decrypt(
    { name: 'AES-GCM', iv: raw.slice(0, 12), additionalData: enc.encode(uuid.toLowerCase()) },
    key,
    raw.slice(12),
  );
  return JSON.parse(dec.decode(plain));
}

export function buildPairingLink({ relayUrl, token, key, expiresAt }) {
  const q = new URLSearchParams({ v: '1', u: relayUrl, t: token, k: key, e: String(expiresAt) });
  return `notetalker://pair?${q.toString()}`;
}
