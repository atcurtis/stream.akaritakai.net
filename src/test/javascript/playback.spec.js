import test from 'node:test';
import assert from 'node:assert/strict';
import {choosePreloadLead, expectedPosition, isRunning, playbackOffset, shouldPreload, shouldReload} from '../../main/javascript/playback.js';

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
