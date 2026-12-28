// Pure note-model helpers shared by the UI and the tests. Mirrors the phone's block rules
// (EditorModel.kt): text mode = TEXT paragraphs with optional IMAGE blocks; checklist mode = images
// followed by CHECK items with indent 0 or 1.

export const BlockType = { TEXT: 0, IMAGE: 1, CHECK: 2 };

// Same palette order as the phone (colorIndex 0..10).
export const COLORS = [
  { name: 'Default', value: '#1f1f21' },
  { name: 'Coral', value: '#77172e' },
  { name: 'Peach', value: '#692b17' },
  { name: 'Sand', value: '#7c4a03' },
  { name: 'Mint', value: '#264d3b' },
  { name: 'Sage', value: '#0c625d' },
  { name: 'Fog', value: '#256377' },
  { name: 'Storm', value: '#284255' },
  { name: 'Dusk', value: '#472e5b' },
  { name: 'Blossom', value: '#6c394f' },
  { name: 'Clay', value: '#4b443a' },
];

export function newUuid() {
  return crypto.randomUUID();
}

export function newNote(now = Date.now()) {
  return {
    uuid: newUuid(),
    title: '',
    titleHidden: false,
    isChecklist: false,
    colorIndex: 0,
    pinned: false,
    archived: false,
    createdAt: now,
    modifiedAt: now,
    deleted: false,
    blocks: [{ t: BlockType.TEXT, x: '' }],
    tags: [],
    dirty: true,
    remoteRev: 0,
  };
}

export function isEmptyNote(note) {
  return !note.title.trim() && note.blocks.every((b) => b.t !== BlockType.IMAGE && !(b.x ?? '').trim());
}

/** Text mode: ends with text, no two non-text blocks adjacent, adjacent text merged. */
export function normalizeText(blocks) {
  const out = [];
  for (const b of blocks) {
    const last = out[out.length - 1];
    if (b.t === BlockType.TEXT && last?.t === BlockType.TEXT) {
      const x = !last.x ? b.x : !b.x ? last.x : `${last.x}\n${b.x}`;
      out[out.length - 1] = { ...last, x };
    } else if (b.t === BlockType.IMAGE && (!last || last.t === BlockType.IMAGE)) {
      out.push({ t: BlockType.TEXT, x: '' }, b);
    } else {
      out.push(b);
    }
  }
  if (!out.length || out[out.length - 1].t !== BlockType.TEXT) out.push({ t: BlockType.TEXT, x: '' });
  return out;
}

export function removeImage(blocks, index) {
  const rest = blocks.filter((_, i) => i !== index);
  return rest.some((b) => b.t === BlockType.CHECK) ? rest : normalizeText(rest);
}

export function toChecklist(note) {
  const images = note.blocks.filter((b) => b.t === BlockType.IMAGE).map((b) => ({ ...b, w: 0 }));
  const items = note.blocks
    .filter((b) => b.t === BlockType.TEXT)
    .flatMap((b) => (b.x ?? '').split('\n'))
    .filter((line) => line.trim())
    .map((x) => ({ t: BlockType.CHECK, x, c: false, i: 0 }));
  if (!items.length) items.push({ t: BlockType.CHECK, x: '', c: false, i: 0 });
  return { ...note, isChecklist: true, blocks: [...images, ...items] };
}

export function toText(note) {
  const images = note.blocks.filter((b) => b.t === BlockType.IMAGE);
  const body = note.blocks.filter((b) => b.t === BlockType.CHECK && (b.x ?? '').trim()).map((b) => b.x).join('\n');
  return { ...note, isChecklist: false, blocks: normalizeText([...images, { t: BlockType.TEXT, x: body }]) };
}

function normalizeList(blocks) {
  let seenCheck = false;
  return blocks.map((b) => {
    if (b.t !== BlockType.CHECK) return b;
    const indent = !seenCheck ? 0 : Math.min(1, Math.max(0, b.i ?? 0));
    seenCheck = true;
    return indent === (b.i ?? 0) ? b : { ...b, i: indent };
  });
}

function childrenEnd(blocks, idx) {
  let end = idx + 1;
  if ((blocks[idx].i ?? 0) === 0) {
    while (end < blocks.length && blocks[end].t === BlockType.CHECK && blocks[end].i === 1) end++;
  }
  return end; // exclusive
}

/** Checking a parent checks its children; unchecking a child unchecks its parent. */
export function setChecked(blocks, idx, checked) {
  const out = blocks.slice();
  if ((blocks[idx].i ?? 0) === 0) {
    for (let k = idx; k < childrenEnd(blocks, idx); k++) out[k] = { ...out[k], c: checked };
  } else {
    out[idx] = { ...out[idx], c: checked };
    if (!checked) {
      for (let k = idx - 1; k >= 0; k--) {
        if (blocks[k].t === BlockType.CHECK && (blocks[k].i ?? 0) === 0) {
          if (out[k].c) out[k] = { ...out[k], c: false };
          break;
        }
      }
    }
  }
  return out;
}

/** Inserts an empty item after the item at [idx] (and after its children). Returns { blocks, index }. */
export function addItemAfter(blocks, idx) {
  const out = blocks.slice();
  let at;
  let indent = 0;
  if (idx < 0 || blocks[idx]?.t !== BlockType.CHECK) {
    at = out.length;
  } else {
    indent = blocks[idx].i ?? 0;
    at = childrenEnd(blocks, idx);
  }
  out.splice(at, 0, { t: BlockType.CHECK, x: '', c: false, i: indent });
  return { blocks: normalizeList(out), index: at };
}

export function deleteItem(blocks, idx) {
  return normalizeList(blocks.filter((_, i) => i !== idx));
}

export function setIndent(blocks, idx, indent) {
  const firstCheck = blocks.findIndex((b) => b.t === BlockType.CHECK);
  if (indent === 1 && idx === firstCheck) return blocks;
  if (indent === 1 && childrenEnd(blocks, idx) > idx + 1) return blocks; // a parent with children can't become a child
  return normalizeList(blocks.map((b, i) => (i === idx ? { ...b, i: indent } : b)));
}

/** Text spoken by "Read aloud": title, then the body (checklist items prefixed by their state). */
export function speechText(note) {
  const parts = [];
  if (!note.titleHidden && note.title.trim()) parts.push(note.title.trim());
  for (const b of note.blocks) {
    if (b.t === BlockType.IMAGE || !(b.x ?? '').trim()) continue;
    parts.push(note.isChecklist ? `${b.c ? 'Done: ' : ''}${b.x.trim()}` : b.x.trim());
  }
  return parts.join('.\n');
}

/** Case-insensitive match across title, body text and tags. */
export function matchesQuery(note, q) {
  const needle = q.trim().toLowerCase();
  if (!needle) return true;
  return (
    note.title.toLowerCase().includes(needle) ||
    note.tags.some((t) => t.toLowerCase().includes(needle)) ||
    note.blocks.some((b) => b.t !== BlockType.IMAGE && (b.x ?? '').toLowerCase().includes(needle))
  );
}
