import test from 'node:test';
import assert from 'node:assert/strict';
import {nick} from '../../main/javascript/store/nick.js';

const fresh = () => ({nick: null, nickError: null});

test('a rejected nick is cleared and the reason kept', () => {
  const state = fresh();
  nick.mutations.setNick(state, 'Alice');
  nick.mutations.nickRejected(state, 'That nick is in use, choose another.');
  assert.equal(state.nick, '');
  assert.equal(state.nickError, 'That nick is in use, choose another.');
});

test('choosing a nick clears the previous error', () => {
  const state = fresh();
  nick.mutations.nickRejected(state, 'in use');
  nick.mutations.setNick(state, 'Alicia');
  assert.equal(state.nick, 'Alicia');
  assert.equal(state.nickError, null);
});
