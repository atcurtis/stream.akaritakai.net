import test from 'node:test';
import assert from 'node:assert/strict';
import {addSample, bestOffset, clockSample, clockStepped, followServerClock, sampleDelay} from '../../main/javascript/clock.js';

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

/** Runs followServerClock on made-up clocks, with a server that answers only when told to. */
function harness() {
  const h = {wall: 1_000_000, steady: 0, requests: [], timers: [], offsets: []};
  h.check = followServerClock({
    readClocks: () => ({wall: h.wall, steady: h.steady}),
    ask: signal => new Promise((resolve, reject) => {
      const request = {signal, open: true};
      const settle = fn => value => { request.open = false; fn(value); };
      request.answer = settle(resolve);
      request.fail = settle(reject);
      signal.addEventListener('abort', () => request.fail(new Error('aborted')));
      h.requests.push(request);
    }),
    onOffset: offset => h.offsets.push(offset),
    setTimer: (fn, ms) => h.timers.push({fn, ms}),
  });
  h.inFlight = () => h.requests.filter(request => request.open).length;
  h.settled = () => new Promise(resolve => setImmediate(resolve));
  return h;
}

test('asksAgainOnlyOnceTheLastRequestIsAnsweredOrFails', async () => {
  const h = harness();
  await h.settled();
  assert.equal(h.requests.length, 1);
  assert.equal(h.timers.length, 0); // nothing is planned while it waits
  h.requests[0].answer(1_000_500);
  await h.settled();
  assert.deepEqual(h.offsets, [500]);
  assert.deepEqual(h.timers.map(timer => timer.ms), [2000]);
  h.timers[0].fn();
  h.requests[1].fail(new Error('timeout'));
  await h.settled();
  assert.deepEqual(h.offsets, [500]);
  assert.equal(h.timers.length, 2);
});

test('aClockChangeReplacesTheRequestInFlight', async () => {
  const h = harness();
  h.wall += 60_000;
  h.check();
  h.check();
  assert.equal(h.requests.length, 2);
  assert.equal(h.requests[0].signal.aborted, true);
  assert.equal(h.inFlight(), 1);
  h.requests[1].answer(1_000_000);
  await h.settled();
  assert.deepEqual(h.offsets, [-60_000]);
  assert.equal(h.timers.length, 1); // only the replacement plans the next
});

test('aClockChangeReplacesTheRequestThatWasPlannedAndDropsOldSamples', async () => {
  const h = harness();
  h.requests[0].answer(1_000_000);
  await h.settled();
  h.wall += 60_000;
  h.check();
  h.timers[0].fn(); // the one planned before the change
  assert.equal(h.requests.length, 2);
  h.wall += 400; // a slower answer than the first, which no longer counts
  h.steady += 400;
  h.requests[1].answer(1_000_200);
  await h.settled();
  assert.deepEqual(h.offsets, [0, -60_000]);
});
