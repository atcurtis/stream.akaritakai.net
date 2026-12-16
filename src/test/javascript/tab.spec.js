import test from 'node:test';
import assert from 'node:assert/strict';
import {keepTabId, startingNick, saveNick, nickRefused} from '../../main/javascript/store/tab.js';

/** A Storage, optionally starting as a copy of another, as "Duplicate tab" does with sessionStorage. */
const storage = from => {
  const map = new Map(from ? from.entries() : []);
  return {
    getItem: key => map.has(key) ? map.get(key) : null,
    setItem: (key, value) => map.set(key, String(value)),
    removeItem: key => map.delete(key),
    entries: () => map.entries()
  };
};

let made = 0;
const newId = () => 'id-' + ++made;

const pageEvent = (type, persisted) => Object.assign(new Event(type), {persisted});

test('a tab keeps its id when it reloads', () => {
  const session = storage();
  const page = new EventTarget();
  const id = keepTabId(session, page, newId);
  page.dispatchEvent(pageEvent('pagehide', false));
  assert.equal(keepTabId(session, new EventTarget(), newId), id);
});

test('a duplicated tab gets an id of its own, and so does its duplicate', () => {
  const session = storage();
  const id = keepTabId(session, new EventTarget(), newId);
  const copy = storage(session);
  const copyId = keepTabId(copy, new EventTarget(), newId);
  assert.notEqual(copyId, id);
  assert.notEqual(keepTabId(storage(copy), new EventTarget(), newId), copyId);
});

test('a tab that comes back from the back/forward cache can be duplicated too', () => {
  const session = storage();
  const page = new EventTarget();
  const id = keepTabId(session, page, newId);
  page.dispatchEvent(pageEvent('pagehide', true));
  page.dispatchEvent(pageEvent('pageshow', true));
  assert.notEqual(keepTabId(storage(session), new EventTarget(), newId), id);
});

test('a new tab starts with the last nick chosen in any tab', () => {
  const local = storage();
  saveNick(storage(), local, 'Alice');
  assert.equal(startingNick(storage(), local, null), 'Alice');
});

test('a tab keeps its own nick when it reloads, whatever the others choose', () => {
  const local = storage();
  const first = storage();
  saveNick(first, local, 'Alice');
  saveNick(storage(), local, 'Bob');
  assert.equal(startingNick(first, local, null), 'Alice');
});

test('a refused nick stays refused in that tab but is still remembered', () => {
  const local = storage();
  const second = storage();
  saveNick(storage(), local, 'Alice');
  nickRefused(second);
  assert.equal(startingNick(second, local, null), '');
  assert.equal(startingNick(storage(), local, null), 'Alice');
});

test('the nick saved by earlier versions is taken over', () => {
  const local = storage();
  assert.equal(startingNick(storage(), local, 'Alice'), 'Alice');
  assert.equal(startingNick(storage(), local, null), 'Alice');
});

test('a viewer who never chose a nick has none', () => {
  assert.equal(startingNick(storage(), storage(), null), null);
});

test('a viewer who gives up their nick stays out of the chat, in new tabs too', () => {
  const local = storage();
  const session = storage();
  saveNick(session, local, 'Alice');
  saveNick(session, local, '');
  assert.equal(startingNick(session, local, null), '');
  assert.equal(startingNick(storage(), local, null), null);
});

test('a tab that started with the remembered nick keeps it when another tab chooses a different one', () => {
  const local = storage();
  const first = storage();
  saveNick(storage(), local, 'Alice');
  assert.equal(startingNick(first, local, null), 'Alice');
  saveNick(storage(), local, 'Bob');
  assert.equal(startingNick(first, local, null), 'Alice');
});
