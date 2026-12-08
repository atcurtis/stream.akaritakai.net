import test from 'node:test';
import assert from 'node:assert/strict';
import {splitLines, debounce, followSchedulerEvents} from '../../main/javascript/dashboard/scheduling/events.js';

const store = {state: {apiKey: {apiKey: 'secret'}}};
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));

/** A fetch whose responses stream the given chunks, then stay open until aborted (unless end is true). */
function fakeFetch(responses) {
  const calls = [];
  const impl = (url, options) => {
    calls.push({url, options});
    const {chunks, end = false, status = 200} = responses[Math.min(calls.length - 1, responses.length - 1)];
    const encoder = new TextEncoder();
    const body = new ReadableStream({
      start(controller) {
        chunks.forEach(chunk => controller.enqueue(encoder.encode(chunk)));
        if (end) {
          controller.close();
        } else {
          options.signal.addEventListener('abort', () => controller.error(new DOMException('aborted', 'AbortError')));
        }
      },
    });
    return Promise.resolve({ok: status === 200, status, body});
  };
  return {impl, calls};
}

test('splitLinesKeepsAPartialLineForLater', () => {
  assert.deepEqual(splitLines('a\nb\npar'), {lines: ['a', 'b'], rest: 'par'});
  assert.deepEqual(splitLines('a\n\n'), {lines: ['a'], rest: ''});
  assert.deepEqual(splitLines('none'), {lines: [], rest: 'none'});
});

test('debounceRunsOnceAfterABurst', async () => {
  let runs = 0;
  const later = debounce(() => runs++, 20);
  later.call(); later.call(); later.call();
  assert.equal(runs, 0);
  await sleep(50);
  assert.equal(runs, 1);
  later.call(); later.cancel();
  await sleep(50);
  assert.equal(runs, 1);
});

test('followSchedulerEventsRefreshesOnConnectAndOnEvents', async () => {
  const fetch = fakeFetch([{chunks: ['{"event":"connected"}\n']}]);
  let changes = 0;
  const stop = followSchedulerEvents(store, () => changes++, {fetchImpl: fetch.impl, debounceMs: 10});
  await sleep(40);
  assert.equal(changes, 1, 'refreshes once on connect');
  assert.equal(fetch.calls[0].url, '/quartz/events');
  assert.equal(fetch.calls[0].options.method, 'POST');
  assert.deepEqual(JSON.parse(fetch.calls[0].options.body), {key: 'secret'});
  stop();
});

test('followSchedulerEventsTurnsABurstSplitAcrossChunksIntoOneRefresh', async () => {
  const fetch = fakeFetch([{chunks: ['{"event":"conn', 'ected"}\n{"event":"triggerFired","key":"g.t"}\n{"ev',
    'ent":"jobToBeExecuted","key":"g.j"}\n']}]);
  let changes = 0;
  const stop = followSchedulerEvents(store, () => changes++, {fetchImpl: fetch.impl, debounceMs: 10});
  await sleep(40);
  assert.equal(changes, 1);
  stop();
});

test('followSchedulerEventsReconnectsWhenTheStreamEnds', async () => {
  const fetch = fakeFetch([{chunks: ['{"event":"connected"}\n'], end: true}, {chunks: ['{"event":"connected"}\n']}]);
  let changes = 0;
  const stop = followSchedulerEvents(store, () => changes++, {fetchImpl: fetch.impl, debounceMs: 5, retryMs: 20});
  await sleep(100);
  assert.equal(fetch.calls.length, 2, 'reconnects once');
  assert.ok(changes >= 2, 'refreshes again after reconnecting');
  stop();
});

test('followSchedulerEventsRetriesARefusedConnection', async () => {
  const fetch = fakeFetch([{chunks: [], end: true, status: 401}, {chunks: ['{"event":"connected"}\n']}]);
  let changes = 0;
  const stop = followSchedulerEvents(store, () => changes++, {fetchImpl: fetch.impl, debounceMs: 5, retryMs: 20});
  await sleep(100);
  assert.equal(fetch.calls.length, 2);
  assert.equal(changes, 1, 'only the accepted connection refreshes');
  stop();
});

test('stoppingEndsTheStreamAndDoesNotReconnect', async () => {
  const fetch = fakeFetch([{chunks: ['{"event":"connected"}\n']}]);
  let changes = 0;
  const stop = followSchedulerEvents(store, () => changes++, {fetchImpl: fetch.impl, debounceMs: 5, retryMs: 10});
  await sleep(30);
  stop();
  assert.equal(fetch.calls[0].options.signal.aborted, true);
  await sleep(60);
  assert.equal(fetch.calls.length, 1, 'no reconnect after stop');
  assert.equal(changes, 1);
});
