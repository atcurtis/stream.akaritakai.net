import test from 'node:test';
import assert from 'node:assert/strict';
import {formatBytes, describeStats, followServerStatus} from '../../main/javascript/dashboard/serverStatus.js';

const store = {state: {apiKey: {apiKey: 'secret'}}};
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
const MB = 2 ** 20;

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

const full = {heapUsed: 412 * MB, heapMax: 2 ** 30, nonHeapUsed: 96 * MB, threads: 48, gcCount: 12, gcTimeMs: 210,
  uptimeMs: ((3 * 24 + 4) * 60 + 12) * 60000, version: '0.8.6'};

test('formatBytesUsesBinaryUnits', () => {
  assert.equal(formatBytes(512), '512 B');
  assert.equal(formatBytes(96 * MB), '96 MB');
  assert.equal(formatBytes(2 ** 30), '1.0 GB');
  assert.equal(formatBytes(412 * MB), '412 MB');
});

test('describeStatsFormatsEachRow', () => {
  assert.deepEqual(describeStats(full), {
    heap: '412 MB used of 1.0 GB (40%)',
    nonHeap: '96 MB',
    threads: '48',
    gc: '12 collections, 210 ms total',
    uptime: '3d 4h 12m',
    version: '0.8.6',
  });
});

test('heapWithoutALimitHasNoPercentage', () => {
  assert.equal(describeStats({...full, heapMax: -1}).heap, '412 MB used');
});

test('uptimeLeavesOutLeadingZeroUnits', () => {
  assert.equal(describeStats({...full, uptimeMs: 252 * 60000}).uptime, '4h 12m');
  assert.equal(describeStats({...full, uptimeMs: 12 * 60000}).uptime, '12m');
  assert.equal(describeStats({...full, uptimeMs: 30000}).uptime, '0m');
});

test('describeStatsLeavesMissingValuesEmpty', () => {
  assert.deepEqual(describeStats(null), {heap: '', nonHeap: '', threads: '', gc: '', uptime: '', version: ''});
  assert.equal(describeStats({...full, version: null}).version, '');
});

test('postsTheKeyAndPassesEachSample', async () => {
  const {impl, calls} = fakeFetch([{chunks: ['{"threads":1}\n{"threads":2}\n']}]);
  const seen = [];
  const stop = followServerStatus(store, sample => seen.push(sample), {fetchImpl: impl});
  await sleep(20);
  stop();
  assert.equal(calls[0].url, '/server/status');
  assert.equal(JSON.parse(calls[0].options.body).key, 'secret');
  assert.deepEqual(seen.slice(0, 2).map(s => s.threads), [1, 2]);
});

test('aLineSplitAcrossChunksStillParses', async () => {
  const {impl} = fakeFetch([{chunks: ['{"threads":', '5}\n']}]);
  const seen = [];
  const stop = followServerStatus(store, sample => seen.push(sample), {fetchImpl: impl});
  await sleep(20);
  stop();
  assert.equal(seen.length, 1);
  assert.equal(seen[0].threads, 5);
});

test('emptiesOnDropAndRefillsAfterReconnecting', async () => {
  const {impl} = fakeFetch([{chunks: ['{"threads":1}\n'], end: true}, {chunks: ['{"threads":2}\n']}]);
  const seen = [];
  const stop = followServerStatus(store, sample => seen.push(sample), {fetchImpl: impl, retryMs: 10});
  await sleep(80);
  stop();
  assert.deepEqual(seen.map(s => s && s.threads), [1, null, 2]);
});

test('stopAbortsAndDoesNotReconnect', async () => {
  const {impl, calls} = fakeFetch([{chunks: []}]);
  const stop = followServerStatus(store, () => {}, {fetchImpl: impl, retryMs: 10});
  await sleep(5);
  stop();
  await sleep(50);
  assert.equal(calls.length, 1);
});

test('emptiesWhenAnOpenStreamGoesQuiet', async () => {
  const {impl} = fakeFetch([{chunks: ['{"threads":1}\n']}, {chunks: []}]);
  const seen = [];
  const stop = followServerStatus(store, sample => seen.push(sample), {fetchImpl: impl, retryMs: 1000, staleMs: 30});
  await sleep(80);
  stop();
  assert.deepEqual(seen.map(s => s && s.threads), [1, null]);
});
