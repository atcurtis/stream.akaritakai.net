import test from 'node:test';
import assert from 'node:assert/strict';
import {DateTime} from 'luxon';
import {parseStartAt} from '../../main/javascript/dashboard/startAt.js';

const NOW = DateTime.local(2027, 1, 31, 15, 30, 20);
const at = text => DateTime.fromMillis(parseStartAt(text, NOW)).toFormat('yyyy-MM-dd HH:mm:ss');

test('readsATimeLaterToday', () => {
  for (const text of ['15:45', '3:45 pm', '03:45 PM', '3:45pm', ' 15:45 ', '15:45 pm']) {
    assert.equal(at(text), '2027-01-31 15:45:00', text);
  }
});

test('aTimeThatHasPassedMeansTomorrow', () => {
  assert.equal(at('15:30'), '2027-02-01 15:30:00');
  assert.equal(at('03:45'), '2027-02-01 03:45:00');
  assert.equal(at('3:45 am'), '2027-02-01 03:45:00');
  assert.equal(at('12:00 am'), '2027-02-01 00:00:00');
});

test('anEmptyBoxMeansNoStartTime', () => {
  for (const text of [null, undefined, '', '  ']) {
    assert.equal(parseStartAt(text, NOW), null);
  }
});

test('saysWhenItCantReadTheTime', () => {
  for (const text of ['tomorrow', '25:00', '15:60', '1545', '15']) {
    assert.throws(() => parseStartAt(text, NOW), {message: `Start At can't be "${text}". Type a time such as 15:45 or 3:45 pm.`});
  }
});
