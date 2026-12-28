import test from 'node:test';
import assert from 'node:assert/strict';
import {
  BlockType, addItemAfter, deleteItem, isEmptyNote, matchesQuery, newNote, normalizeText,
  removeImage, setChecked, setIndent, speechText, toChecklist, toText,
} from './notes.js';

const text = (x) => ({ t: BlockType.TEXT, x });
const check = (x, i = 0, c = false) => ({ t: BlockType.CHECK, x, i, c });
const image = (img) => ({ t: BlockType.IMAGE, img });

test('text to checklist and back keeps lines and images', () => {
  const note = { ...newNote(), blocks: [text('milk\neggs'), image('a.jpg'), text('bread')] };
  const list = toChecklist(note);
  assert.equal(list.isChecklist, true);
  assert.deepEqual(list.blocks.map((b) => b.t), [BlockType.IMAGE, BlockType.CHECK, BlockType.CHECK, BlockType.CHECK]);
  const back = toText(list);
  assert.equal(back.isChecklist, false);
  assert.ok(back.blocks.some((b) => b.t === BlockType.IMAGE));
  assert.equal(back.blocks.at(-1).x, 'milk\neggs\nbread');
});

test('normalizeText merges adjacent text and keeps a trailing text block', () => {
  assert.deepEqual(normalizeText([text('a'), text('b')]), [text('a\nb')]);
  const out = normalizeText([image('x.jpg')]);
  assert.equal(out[0].t, BlockType.TEXT);
  assert.equal(out.at(-1).t, BlockType.TEXT);
  assert.deepEqual(removeImage([text('a'), image('x.jpg'), text('b')], 1), [text('a\nb')]);
});

test('checking a parent checks children; unchecking a child unchecks the parent', () => {
  let blocks = [check('p'), check('c1', 1), check('c2', 1), check('q')];
  blocks = setChecked(blocks, 0, true);
  assert.deepEqual(blocks.map((b) => b.c), [true, true, true, false]);
  blocks = setChecked(blocks, 1, false);
  assert.deepEqual(blocks.map((b) => b.c), [false, false, true, false]);
});

test('indent rules: the first item and parents with children cannot be indented', () => {
  const blocks = [check('p'), check('c', 1), check('q')];
  assert.equal(setIndent(blocks, 0, 1), blocks);
  assert.equal(setIndent(blocks, 0, 1)[0].i, 0);
  assert.equal(setIndent(blocks, 2, 1)[2].i, 1);
  assert.equal(deleteItem([check('a'), check('b', 1)], 0)[0].i, 0); // promoted to a top-level item
});

test('addItemAfter inserts after the children of a parent', () => {
  const { blocks, index } = addItemAfter([check('p'), check('c', 1), check('q')], 0);
  assert.equal(index, 2);
  assert.equal(blocks[2].x, '');
  assert.equal(blocks[2].i, 0);
});

test('speech text, emptiness and search', () => {
  const note = { ...newNote(), title: 'Groceries', isChecklist: true, tags: ['home'], blocks: [check('milk', 0, true), check('eggs'), image('i.jpg')] };
  assert.equal(speechText(note), 'Groceries.\nDone: milk.\neggs');
  assert.equal(isEmptyNote(newNote()), true);
  assert.equal(isEmptyNote(note), false);
  assert.equal(matchesQuery(note, 'EGG'), true);
  assert.equal(matchesQuery(note, 'home'), true);
  assert.equal(matchesQuery(note, 'nope'), false);
});
