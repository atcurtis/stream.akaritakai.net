import test from 'node:test';
import assert from 'node:assert/strict';
import {ResyncCheck, choosePreloadLead, expectedPosition, isRunning, playbackOffset, shouldPreload, shouldReload} from '../../main/javascript/playback.js';

const START = 1_000_000;
const LEAD = 30_000;
const recorded = {status: 'ONLINE', live: false, startTime: START, endTime: START + 60_000, seekTime: 0};

test('preloadLeadIsSpreadBetween30And45Seconds', () => {
  assert.equal(choosePreloadLead(() => 0), 30_000);
  assert.equal(choosePreloadLead(() => 0.5), 37_500);
  assert.ok(choosePreloadLead(() => 0.999999) < 45_000);
});

test('preloadsOnlyWithinTheLeadTime', () => {
  assert.equal(shouldPreload(recorded, START - LEAD - 1, LEAD), false);
  assert.equal(shouldPreload(recorded, START - LEAD, LEAD), true);
  assert.equal(shouldPreload(recorded, START - 1, LEAD), true);
});

test('preloadGivesWayToRunningAtTheStart', () => {
  assert.equal(isRunning(recorded, START - 1), false);
  assert.equal(shouldPreload(recorded, START, LEAD), false);
  assert.equal(isRunning(recorded, START), true);
});

test('stopsRunningAtTheEnd', () => {
  assert.equal(isRunning(recorded, START + 59_999), true);
  assert.equal(isRunning(recorded, START + 60_000), false);
});

test('liveStreamsRunButDoNotPreload', () => {
  const live = {status: 'ONLINE', live: true, startTime: START};
  assert.equal(shouldPreload(live, START - 1, LEAD), false);
  assert.equal(isRunning(live, START + 1), true);
});

test('offlineAndPausedStreamsNeitherPreloadNorRun', () => {
  for (const status of ['OFFLINE', 'PAUSE']) {
    const stream = {...recorded, status};
    assert.equal(shouldPreload(stream, START - 1, LEAD), false);
    assert.equal(isRunning(stream, START + 1), false);
  }
});

test('positionHoldsAtTheSeekTimeUntilTheStartThenAdvances', () => {
  const stream = {...recorded, seekTime: 12_500};
  assert.equal(expectedPosition(stream, START - 10_000), 12.5);
  assert.equal(expectedPosition(stream, START), 12.5);
  assert.equal(expectedPosition(stream, START + 2_000), 14.5);
});

test('missingSeekTimeMeansTheBeginning', () => {
  assert.equal(expectedPosition({...recorded, seekTime: undefined}, START + 1_000), 1);
});

test('reloadsAtTheStartOnlyWhenNothingIsBufferedAndLoadingFailedOrStalled', () => {
  assert.equal(shouldReload({buffered: false, failed: true, loadingMs: 100}), true);
  assert.equal(shouldReload({buffered: false, failed: false, loadingMs: 10_001}), true);
  assert.equal(shouldReload({buffered: false, failed: false, loadingMs: 10_000}), false);
  assert.equal(shouldReload({buffered: true, failed: true, loadingMs: 40_000}), false);
});

test('offsetIsHowFarAheadOrBehindAViewerIs', () => {
  const now = START + 10_000;
  assert.equal(playbackOffset(recorded, 10, now), 0);
  assert.equal(playbackOffset(recorded, 8.5, now), -1.5);
  assert.equal(playbackOffset(recorded, 10.25, now), 0.25);
  assert.equal(playbackOffset({...recorded, seekTime: 5000}, 15, now), 0);
});

test('thereIsNoOffsetWithoutAPositionToCompare', () => {
  const now = START + 10_000;
  assert.equal(playbackOffset(recorded, null, now), null);
  assert.equal(playbackOffset(recorded, undefined, now), null);
  assert.equal(playbackOffset(recorded, 10, null), null);
  assert.equal(playbackOffset({...recorded, live: true}, 10, now), null);
  assert.equal(playbackOffset({...recorded, status: 'PAUSE'}, 10, now), null);
  assert.equal(playbackOffset(recorded, 0, START - 1), null);
  assert.equal(playbackOffset(recorded, 60, START + 60_000), null);
});

/** Checks once a second from fromSec to toSec, and returns the seconds at which it said to jump. */
function jumps(check, fromSec, toSec, reading) {
  const jumped = [];
  for (let sec = fromSec; sec <= toSec; sec++) {
    if (check.shouldJump({busy: false, at: sec * 1000, ...reading(sec)})) {
      jumped.push(sec);
    }
  }
  return jumped;
}

test('resyncsAfterThreeChecksInARowTooFarOut', () => {
  assert.deepEqual(jumps(new ResyncCheck(), 1, 3, () => ({offset: -20})), [3]);
  assert.deepEqual(jumps(new ResyncCheck(), 1, 3, () => ({offset: 20})), [3]);
});

test('leavesSmallOffsetsAlone', () => {
  assert.deepEqual(jumps(new ResyncCheck(), 1, 60, sec => ({offset: sec % 2 ? -2 : 2})), []);
});

test('aBriefGlitchDoesNotResync', () => {
  assert.deepEqual(jumps(new ResyncCheck(), 1, 60, sec => ({offset: sec % 3 ? -20 : 0})), []);
});

test('doesNotResyncWithoutAnOffset', () => {
  assert.deepEqual(jumps(new ResyncCheck(), 1, 60, () => ({offset: null})), []);
});

test('doesNotResyncWhileBufferingAndCountsAfreshAfterwards', () => {
  const check = new ResyncCheck();
  assert.deepEqual(jumps(check, 1, 2, () => ({offset: -20})), []);
  assert.deepEqual(jumps(check, 3, 30, () => ({offset: -20, busy: true})), []);
  assert.deepEqual(jumps(check, 31, 33, () => ({offset: -20})), [33]);
});

test('waitsLongerBetweenJumpsThatDoNotHelp', () => {
  assert.deepEqual(jumps(new ResyncCheck(), 1, 400, () => ({offset: -20})), [3, 13, 33, 73, 153, 313]);
});

test('waitsTheShortestTimeAgainOnceBackInSync', () => {
  const check = new ResyncCheck();
  assert.deepEqual(jumps(check, 1, 33, () => ({offset: -20})), [3, 13, 33]);
  assert.deepEqual(jumps(check, 34, 80, () => ({offset: 0})), []);
  assert.deepEqual(jumps(check, 81, 100, () => ({offset: -20})), [83, 93]);
});
