import test from 'node:test';
import assert from 'node:assert/strict';
import {followServerLog} from '../../main/javascript/dashboard/serverLog.js';

const store = {state: {apiKey: {apiKey: 'secret'}}};
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));

/**
 * A fetch whose responses stream the given chunks (strings, or Uint8Arrays sent as they are), then stay open
 * until aborted (unless end is true).
 */
function fakeFetch(responses) {
  const calls = [];
  const impl = (url, options) => {
    calls.push({url, options});
    const {chunks, end = false, status = 200} = responses[Math.min(calls.length - 1, responses.length - 1)];
    const encoder = new TextEncoder();
    const body = new ReadableStream({
      start(controller) {
        chunks.forEach(chunk => controller.enqueue(typeof chunk === 'string' ? encoder.encode(chunk) : chunk));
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

function follow(responses, options = {}) {
  const {impl, calls} = fakeFetch(responses);
  const states = [];
  const texts = [];
  const stop = followServerLog(store, {onText: t => texts.push(t), onState: s => states.push(s)},
    {fetchImpl: impl, ...options});
  return {calls, states, texts, stop};
}

test('reportsConnectingThenConnectedAndPassesText', async () => {
  const {calls, states, texts, stop} = follow([{chunks: ['a\n', 'b\n']}]);
  await sleep(20);
  stop();
  assert.deepEqual(states, ['connecting', 'connected']);
  assert.equal(texts.join(''), 'a\nb\n');
  assert.equal(calls[0].url, '/log/fetch');
  assert.equal(JSON.parse(calls[0].options.body).key, 'secret');
});

test('refusedShowsRefusedAndKeepsTheReplyOutOfTheLog', async () => {
  const {calls, states, texts, stop} = follow([{status: 401, chunks: ['Unauthorized']}], {retryMs: 10});
  await sleep(35);
  stop();
  assert.deepEqual(states.slice(0, 3), ['connecting', 'refused', 'refused']);
  assert.deepEqual(texts, []);
  assert.ok(calls.length >= 2);
});

test('reconnectsAfterRetryMsWhenTheStreamEnds', async () => {
  const {calls, states, stop} = follow([{chunks: ['x\n'], end: true}, {chunks: []}], {retryMs: 30});
  await sleep(10);
  assert.equal(calls.length, 1);
  assert.deepEqual(states, ['connecting', 'connected', 'reconnecting']);
  await sleep(50);
  stop();
  assert.equal(calls.length, 2);
  assert.equal(states[states.length - 1], 'connected');
});

test('aCharacterSplitAcrossChunksDecodes', async () => {
  const bytes = new TextEncoder().encode('é\n');
  const {texts, stop} = follow([{chunks: [bytes.slice(0, 1), bytes.slice(1)]}]);
  await sleep(20);
  stop();
  assert.equal(texts.join(''), 'é\n');
});

test('stopAbortsAndDoesNotReconnect', async () => {
  const {calls, states, stop} = follow([{chunks: []}], {retryMs: 10});
  await sleep(5);
  const before = states.length;
  stop();
  await sleep(50);
  assert.equal(calls.length, 1);
  assert.equal(states.length, before);
});
