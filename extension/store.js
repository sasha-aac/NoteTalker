// Persistence for the extension. Notes live in browser.storage.local under "n:<uuid>" keys so a single
// edit only rewrites one note. Local-only fields on each note: `dirty` and `remoteRev`.

const api = () => globalThis.browser ?? globalThis.chrome;
const NOTE_PREFIX = 'n:';

export const browserStore = {
  async getSettings() {
    const { settings } = await api().storage.local.get('settings');
    return { relayUrl: '', registrationKey: '', ...settings };
  },
  async saveSettings(settings) {
    await api().storage.local.set({ settings });
  },

  async getPairing() {
    const { pairing } = await api().storage.local.get('pairing');
    return pairing ?? null;
  },
  async savePairing(pairing) {
    await api().storage.local.set({ pairing });
  },
  async clearPairing() {
    await api().storage.local.remove('pairing');
  },

  async getAllNotes() {
    const all = await api().storage.local.get(null);
    return Object.entries(all)
      .filter(([k]) => k.startsWith(NOTE_PREFIX))
      .map(([, v]) => v);
  },
  async getNote(uuid) {
    const key = NOTE_PREFIX + uuid;
    const got = await api().storage.local.get(key);
    return got[key] ?? null;
  },
  async putNote(note) {
    await api().storage.local.set({ [NOTE_PREFIX + note.uuid]: note });
  },
  async deleteNote(uuid) {
    await api().storage.local.remove(NOTE_PREFIX + uuid);
  },

  /** Calls [cb] when notes, pairing or settings change (from any extension page). */
  onChanged(cb) {
    const listener = (changes, area) => {
      if (area === 'local') cb(changes);
    };
    api().storage.onChanged.addListener(listener);
    return () => api().storage.onChanged.removeListener(listener);
  },
};

/** Tiny in-memory store with the same shape, used by tests. */
export function createMemoryStore() {
  const notes = new Map();
  let pairing = null;
  let settings = { relayUrl: '', registrationKey: '' };
  const clone = (v) => (v == null ? v : structuredClone(v));
  return {
    async getSettings() { return clone(settings); },
    async saveSettings(s) { settings = clone(s); },
    async getPairing() { return clone(pairing); },
    async savePairing(p) { pairing = clone(p); },
    async clearPairing() { pairing = null; },
    async getAllNotes() { return [...notes.values()].map(clone); },
    async getNote(uuid) { return clone(notes.get(uuid) ?? null); },
    async putNote(n) { notes.set(n.uuid, clone(n)); },
    async deleteNote(uuid) { notes.delete(uuid); },
    onChanged() { return () => {}; },
  };
}
