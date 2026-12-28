import { browserStore as store } from './store.js';
import {
  BlockType, COLORS, addItemAfter, deleteItem, isEmptyNote, matchesQuery, newNote, normalizeText,
  removeImage, setChecked, setIndent, speechText, toChecklist, toText,
} from './notes.js';
import { createSyncer, startSyncLoop } from './sync.js';

const api = globalThis.browser ?? globalThis.chrome;
const $ = (id) => document.getElementById(id);

/** Builds an element without ever parsing note content as HTML. */
function el(tag, props = {}, ...children) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(props)) {
    if (value == null || value === false) continue;
    if (key === 'class') node.className = value;
    else if (key === 'text') node.textContent = value;
    else if (key.startsWith('on')) node.addEventListener(key.slice(2), value);
    else if (key === 'value' || key === 'checked' || key === 'disabled') node[key] = value;
    else node.setAttribute(key, value === true ? '' : String(value));
  }
  node.append(...children);
  return node;
}

if (new URLSearchParams(location.search).get('mode') === 'sidebar') document.body.classList.add('sidebar');

// ---------- state ----------

const syncer = createSyncer({ store });
let allNotes = [];
let filter = { kind: 'notes' }; // notes | archive | tag
let query = '';
let editing = null; // { note, isNew, discard }
let persistTimer = null;
let loop = null;

// ---------- helpers ----------

function toast(message) {
  const t = $('toast');
  t.textContent = message;
  t.hidden = false;
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => { t.hidden = true; }, 3500);
}

function debounce(fn, ms) {
  let timer;
  return (...args) => {
    clearTimeout(timer);
    timer = setTimeout(() => fn(...args), ms);
  };
}

async function reload() {
  allNotes = (await store.getAllNotes()).filter((n) => !n.deleted);
  renderNav();
  renderGrid();
}

function visibleNotes() {
  const searching = query.trim().length > 0;
  return allNotes
    .filter((n) => {
      if (searching) return matchesQuery(n, query);
      if (filter.kind === 'archive') return n.archived;
      if (n.archived) return false;
      if (filter.kind === 'tag') return n.tags.includes(filter.tag);
      return true;
    })
    .sort((a, b) => Number(b.pinned) - Number(a.pinned) || b.modifiedAt - a.modifiedAt);
}

/** Synced notes become tombstones so the deletion reaches the other devices; never-synced ones just go. */
async function removeNote(note) {
  if (note.remoteRev > 0) {
    await store.putNote({
      ...note, title: '', blocks: [], tags: [], deleted: true, modifiedAt: Date.now(), dirty: true,
    });
  } else {
    await store.deleteNote(note.uuid);
  }
  loop?.trigger();
}

// ---------- list ----------

function renderNav() {
  const nav = $('nav');
  nav.replaceChildren();
  const item = (label, active, onclick) =>
    nav.append(el('button', { text: label, 'aria-current': active ? 'true' : null, onclick }));
  item('Notes', filter.kind === 'notes' && !query, () => setFilter({ kind: 'notes' }));
  item('Archive', filter.kind === 'archive' && !query, () => setFilter({ kind: 'archive' }));
  const tags = [...new Set(allNotes.flatMap((n) => n.tags))].sort((a, b) => a.localeCompare(b));
  if (tags.length) nav.append(el('div', { class: 'nav-label', text: 'Tags' }));
  for (const tag of tags) item(tag, filter.kind === 'tag' && filter.tag === tag && !query, () => setFilter({ kind: 'tag', tag }));
}

function setFilter(f) {
  filter = f;
  query = '';
  $('search').value = '';
  renderNav();
  renderGrid();
}

function renderGrid() {
  const grid = $('grid');
  grid.replaceChildren();
  const notes = visibleNotes();
  const empty = $('empty');
  empty.hidden = notes.length > 0;
  empty.textContent = query.trim() ? 'No matching notes.'
    : filter.kind === 'archive' ? 'Archived notes appear here.'
    : 'Notes you add appear here.';
  for (const note of notes) grid.append(card(note));
}

function card(note) {
  const node = el('article', {
    class: 'card',
    style: `background:${COLORS[note.colorIndex]?.value ?? COLORS[0].value}`,
    tabindex: '0',
    onclick: () => openEditor(note),
    onkeydown: (e) => { if (e.key === 'Enter' && e.target === node) openEditor(note); },
  });
  if (note.pinned) node.append(el('span', { class: 'pin', text: 'Pinned' }));
  if (note.title.trim() && !note.titleHidden) node.append(el('h3', { text: note.title }));
  let shown = 0;
  let images = 0;
  for (const b of note.blocks) {
    if (b.t === BlockType.IMAGE) { images++; continue; }
    if (!(b.x ?? '').trim() || shown >= 8) continue;
    shown++;
    if (note.isChecklist) {
      node.append(el('p', { class: `line${b.i ? ' sub' : ''}${b.c ? ' done' : ''}`, text: `${b.c ? '\u2611' : '\u2610'} ${b.x}` }));
    } else {
      node.append(el('p', { class: 'line', text: b.x.length > 400 ? `${b.x.slice(0, 400)}...` : b.x }));
    }
  }
  if (images) node.append(el('p', { class: 'meta', text: `${images} image${images > 1 ? 's' : ''} (viewable on the phone)` }));
  if (note.tags.length) {
    node.append(el('div', { class: 'chips' }, ...note.tags.map((t) => el('span', { class: 'chip', text: t }))));
  }
  return node;
}

// ---------- editor ----------

function openEditor(note, isNew = false) {
  const copy = structuredClone(note);
  if (!copy.isChecklist) copy.blocks = normalizeText(copy.blocks);
  editing = { note: copy, isNew, discard: false };
  $('ed-title').value = copy.titleHidden && !copy.title ? '' : copy.title;
  syncToolbar();
  renderBody();
  renderTags();
  $('editor').showModal();
  if (isNew) focusBlock(0);
}

function syncToolbar() {
  const n = editing.note;
  $('ed-pin').setAttribute('aria-pressed', String(n.pinned));
  $('ed-list').setAttribute('aria-pressed', String(n.isChecklist));
  $('ed-archive').textContent = n.archived ? 'Unarchive' : 'Archive';
  $('editor').style.background = COLORS[n.colorIndex]?.value ?? COLORS[0].value;
  const swatches = $('ed-swatches');
  swatches.replaceChildren(
    ...COLORS.map((c, i) => el('button', {
      title: c.name,
      'aria-label': c.name,
      'aria-pressed': String(n.colorIndex === i),
      style: `background:${c.value}`,
      onclick: () => { n.colorIndex = i; syncToolbar(); schedulePersist(); },
    })),
  );
}

function schedulePersist() {
  clearTimeout(persistTimer);
  persistTimer = setTimeout(persist, 500);
}

async function persist() {
  clearTimeout(persistTimer);
  if (!editing || editing.discard) return;
  const n = editing.note;
  if (editing.isNew && isEmptyNote(n)) return; // never store a blank new note
  const current = await store.getNote(n.uuid);
  if (current) n.remoteRev = current.remoteRev; // keep sync bookkeeping from background syncs
  n.modifiedAt = Date.now();
  n.dirty = true;
  await store.putNote(n);
  editing.isNew = false;
  loop?.trigger();
}

function renderBody(focus) {
  const n = editing.note;
  const box = $('ed-body');
  box.replaceChildren();
  n.blocks.forEach((b, i) => {
    if (b.t === BlockType.IMAGE) box.append(imageChip(b, i));
    else box.append(n.isChecklist ? checkRow(b, i) : textArea(b, i));
  });
  if (n.isChecklist) {
    box.append(el('button', {
      class: 'link',
      text: '+ List item',
      onclick: () => {
        const last = n.blocks.map((b) => b.t).lastIndexOf(BlockType.CHECK);
        const r = addItemAfter(n.blocks, last);
        n.blocks = r.blocks;
        renderBody({ index: r.index });
        schedulePersist();
      },
    }));
  }
  if (focus) focusBlock(focus.index);
}

function focusBlock(index) {
  const target = $('ed-body').querySelector(`[data-index="${index}"]`);
  if (target) {
    target.focus();
    if (target.setSelectionRange) target.setSelectionRange(target.value.length, target.value.length);
  }
}

function imageChip(b, i) {
  return el('div', { class: 'image-chip' },
    el('span', { text: `Image${b.img ? ` (${b.img})` : ''} - shown on the phone` }),
    el('button', {
      text: 'Remove',
      onclick: () => {
        const n = editing.note;
        n.blocks = removeImage(n.blocks, i);
        renderBody();
        schedulePersist();
      },
    }),
  );
}

function textArea(b, i) {
  const area = el('textarea', { 'data-index': i, value: b.x ?? '', placeholder: 'Note', 'aria-label': 'Note text' });
  const fit = () => { area.style.height = 'auto'; area.style.height = `${Math.max(120, area.scrollHeight)}px`; };
  area.addEventListener('input', () => {
    b.x = area.value;
    fit();
    schedulePersist();
  });
  queueMicrotask(fit);
  return area;
}

function checkRow(b, i) {
  const n = editing.note;
  const input = el('input', { type: 'text', 'data-index': i, value: b.x ?? '', class: b.c ? 'done' : null, 'aria-label': 'List item' });
  input.addEventListener('input', () => { b.x = input.value; schedulePersist(); });
  input.addEventListener('keydown', (e) => {
    if (e.key === 'Enter') {
      e.preventDefault();
      const r = addItemAfter(n.blocks, i);
      n.blocks = r.blocks;
      renderBody({ index: r.index });
      schedulePersist();
    } else if (e.key === 'Backspace' && input.value === '' && n.blocks.filter((x) => x.t === BlockType.CHECK).length > 1) {
      e.preventDefault();
      n.blocks = deleteItem(n.blocks, i);
      renderBody({ index: Math.max(0, i - 1) });
      schedulePersist();
    } else if (e.key === 'Tab') {
      e.preventDefault();
      n.blocks = setIndent(n.blocks, i, e.shiftKey ? 0 : 1);
      renderBody({ index: i });
      schedulePersist();
    }
  });
  const box = el('input', { type: 'checkbox', checked: !!b.c, 'aria-label': 'Done' });
  box.addEventListener('change', () => {
    n.blocks = setChecked(n.blocks, i, box.checked);
    renderBody();
    schedulePersist();
  });
  return el('div', { class: `check-row${b.i ? ' sub' : ''}` }, box, input, el('button', {
    text: '\u00d7',
    'aria-label': 'Delete item',
    onclick: () => { n.blocks = deleteItem(n.blocks, i); renderBody(); schedulePersist(); },
  }));
}

function renderTags() {
  const n = editing.note;
  $('ed-tag-list').replaceChildren(
    ...n.tags.map((tag) => el('span', { class: 'chip' }, tag, el('button', {
      text: '\u00d7',
      'aria-label': `Remove tag ${tag}`,
      onclick: () => { n.tags = n.tags.filter((t) => t !== tag); renderTags(); schedulePersist(); },
    }))),
  );
  const known = [...new Set(allNotes.flatMap((x) => x.tags))].filter((t) => !n.tags.includes(t));
  $('tag-options').replaceChildren(...known.map((t) => el('option', { value: t })));
}

function addTag() {
  const input = $('ed-tag-input');
  const name = input.value.replace(/,/g, ' ').trim();
  input.value = '';
  if (!name || editing.note.tags.some((t) => t.toLowerCase() === name.toLowerCase())) return;
  editing.note.tags.push(name);
  renderTags();
  schedulePersist();
}

// ---------- read aloud ----------

let speaking = false;
function setSpeaking(on) {
  speaking = on;
  $('ed-speak').textContent = on ? 'Stop' : 'Read aloud';
}

function stopSpeech() {
  if ('speechSynthesis' in window) speechSynthesis.cancel();
  setSpeaking(false);
}

function speak() {
  if (speaking) return stopSpeech();
  if (!('speechSynthesis' in window)) return toast('Speech is not available in this browser.');
  if (speechSynthesis.getVoices().length === 0) {
    toast('No text-to-speech voices found. On Linux, install speech-dispatcher and a voice such as espeak-ng.');
    return;
  }
  const lines = speechText(editing.note).split('\n').filter((l) => l.trim());
  if (!lines.length) return;
  const rate = Number($('ed-rate').value) || 1;
  speechSynthesis.cancel();
  setSpeaking(true);
  lines.forEach((line, idx) => {
    const u = new SpeechSynthesisUtterance(line);
    u.rate = rate;
    if (idx === lines.length - 1) u.onend = u.onerror = () => setSpeaking(false);
    speechSynthesis.speak(u);
  });
}

// ---------- wiring ----------

$('ed-title').addEventListener('input', () => {
  editing.note.title = $('ed-title').value;
  editing.note.titleHidden = false;
  schedulePersist();
});
$('ed-pin').addEventListener('click', () => { editing.note.pinned = !editing.note.pinned; syncToolbar(); schedulePersist(); });
$('ed-list').addEventListener('click', () => {
  editing.note = editing.note.isChecklist ? toText(editing.note) : toChecklist(editing.note);
  syncToolbar();
  renderBody();
  schedulePersist();
});
$('ed-archive').addEventListener('click', async () => {
  editing.note.archived = !editing.note.archived;
  if (editing.note.archived) editing.note.pinned = false;
  await persist();
  $('editor').close();
});
$('ed-speak').addEventListener('click', speak);
$('ed-rate').value = localStorage.getItem('ttsRate') ?? '1';
$('ed-rate').addEventListener('change', () => localStorage.setItem('ttsRate', $('ed-rate').value));
$('ed-delete').addEventListener('click', async () => {
  if (!confirm('Delete this note? This cannot be undone.')) return;
  editing.discard = true;
  clearTimeout(persistTimer);
  const stored = await store.getNote(editing.note.uuid);
  if (stored) await removeNote(stored);
  $('editor').close();
});
$('ed-done').addEventListener('click', () => $('editor').close());
$('ed-tag-input').addEventListener('keydown', (e) => {
  if (e.key === 'Enter' || e.key === ',') { e.preventDefault(); addTag(); }
});
$('ed-tag-input').addEventListener('change', addTag);
$('editor').addEventListener('close', async () => {
  stopSpeech();
  if (editing && !editing.discard) await persist();
  editing = null;
  await reload();
});

$('new-note').addEventListener('click', () => openEditor(newNote(), true));
$('new-list').addEventListener('click', () => openEditor(toChecklist(newNote()), true));
$('search').addEventListener('input', debounce(() => { query = $('search').value; renderNav(); renderGrid(); }, 150));
$('sync-status').addEventListener('click', () => api.runtime.openOptionsPage());
$('sync-now').addEventListener('click', () => loop.trigger(0));

function showSyncStatus(s) {
  $('sync-status').textContent =
    s.state === 'syncing' ? 'Syncing...'
    : s.state === 'synced' ? `Synced ${new Date(s.at).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}`
    : s.state === 'error' ? `Sync problem: ${s.message}`
    : 'Not paired - set up sync';
  $('sync-now').hidden = s.state === 'notpaired';
}

store.onChanged(debounce(() => { if (!editing) reload(); }, 150));
loop = startSyncLoop(syncer, store, { onStatus: showSyncStatus });
reload();
