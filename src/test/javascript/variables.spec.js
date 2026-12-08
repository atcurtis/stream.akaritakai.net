import test from 'node:test';
import assert from 'node:assert/strict';
import {validateVariable} from '../../main/javascript/dashboard/scheduling/variables.js';

test('validateVariableRejectsBadJson', () => {
  const r = validateVariable('json', '{a:');
  assert.equal(r.ok, false);
  assert.match(r.message, /JSON/);
});

test('validateVariableRejectsBadNumber', () => {
  for (const bad of ['4x', '4d', 'NaN', '', '1.']) {
    assert.equal(validateVariable('number', bad).ok, false, bad);
  }
});

test('validateVariableAcceptsEachType', () => {
  assert.equal(validateVariable('string', '').ok, true);
  assert.equal(validateVariable('number', '-1.5e3').ok, true);
  assert.equal(validateVariable('number', '42').ok, true);
  assert.equal(validateVariable('boolean', 'true').ok, true);
  assert.equal(validateVariable('boolean', 'yes').ok, false);
  assert.equal(validateVariable('json', '{"a":[1]}').ok, true);
  assert.equal(validateVariable('other', 'x').ok, false);
});
