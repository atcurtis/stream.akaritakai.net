import test from 'node:test';
import assert from 'node:assert/strict';
import {addSample, bestOffset, clockSample, clockStepped, sampleDelay} from '../../main/javascript/clock.js';

test('offsetAssumesTheServerAnsweredHalfwayThrough', () => {
  assert.deepEqual(clockSample(1000, 6050, 1100), {offset: 5000, roundTrip: 100});
});

test('thereIsNoOffsetBeforeTheFirstSample', () => {
  assert.equal(bestOffset([]), 0);
});

test('trustsTheQuickestAnswer', () => {
  const samples = [{offset: 2500, roundTrip: 5000}, {offset: 10, roundTrip: 80}, {offset: 2400, roundTrip: 4800}];
  assert.equal(bestOffset(samples), 10);
});

test('prefersTheNewestOfEquallyQuickAnswers', () => {
  assert.equal(bestOffset([{offset: 10, roundTrip: 80}, {offset: 12, roundTrip: 80}]), 12);
});

test('keepsTheLatestSamples', () => {
  let samples = [];
  for (let i = 0; i < 20; i++) {
    samples = addSample(samples, {offset: i, roundTrip: 100});
  }
  assert.deepEqual(samples.map(sample => sample.offset), [9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19]);
});

test('asksOftenAtFirstThenOnceAMinute', () => {
  assert.deepEqual([0, 1, 4, 5, 11].map(sampleDelay), [2000, 2000, 2000, 60_000, 60_000]);
});

test('noticesThisClockBeingChanged', () => {
  const before = {wall: 100_000, steady: 500};
  assert.equal(clockStepped(before, {wall: 160_000, steady: 60_500}), false);
  assert.equal(clockStepped(before, {wall: 160_300, steady: 60_500}), false); // a small correction
  assert.equal(clockStepped(before, {wall: 220_000, steady: 60_500}), true);
  assert.equal(clockStepped(before, {wall: 40_000, steady: 60_500}), true);
});
