import test from 'node:test';
import assert from 'node:assert/strict';
import {overwritesOtherScript} from '../../main/javascript/dashboard/scheduling/scripts.js';

const saved = [{group: 'DEFAULT', name: 'lineup'}, {group: 'shows', name: 'kuma'}];

test('savingOverAnotherSavedScriptNeedsConfirmation', () => {
  assert.equal(overwritesOtherScript({group: 'DEFAULT', name: 'lineup'}, null, saved), true);
  assert.equal(overwritesOtherScript({group: 'shows', name: 'kuma'}, {group: 'DEFAULT', name: 'lineup'}, saved), true);
});

test('savingTheLoadedScriptOrANewNameDoesNot', () => {
  assert.equal(overwritesOtherScript({group: 'DEFAULT', name: 'lineup'}, {group: 'DEFAULT', name: 'lineup'}, saved), false);
  assert.equal(overwritesOtherScript({group: 'DEFAULT', name: 'fresh'}, null, saved), false);
  assert.equal(overwritesOtherScript({group: 'other', name: 'lineup'}, null, saved), false);
});
