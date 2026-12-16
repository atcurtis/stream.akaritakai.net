import test from 'node:test';
import assert from 'node:assert/strict';
import {overwritesOtherScript, formatRunResult, toTimeoutMs} from '../../main/javascript/dashboard/scheduling/scripts.js';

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

// Results as /quartz/execute returns them (shapes taken from a local server).

test('printedLinesComeBeforeTheResult', () => {
  const result = {success: true, output: '42', outputClassName: 'java.lang.Integer', stdout: 'foo\nbar\n'};
  assert.equal(formatRunResult(result), 'foo\nbar\nsuccess: true\n42\n');
});

test('aScriptThatOnlyPrintsShowsNoUndefined', () => {
  const result = {success: true, output: 'undefined', outputClassName: 'java.lang.String', stdout: 'foo\n'};
  assert.equal(formatRunResult(result), 'foo\nsuccess: true\n');
});

test('aResultWithNoOutputShowsJustTheStatus', () => {
  assert.equal(formatRunResult({success: true, stdout: ''}), 'success: true\n');
});

test('printedTextWithoutATrailingNewlineStillEndsItsLine', () => {
  assert.equal(formatRunResult({success: true, output: '1', stdout: 'foo'}), 'foo\nsuccess: true\n1\n');
});

test('aFailedRunShowsWhatItPrintedAndTheErrorMessage', () => {
  const result = {
    success: false,
    stdout: 'foo\n',
    exception: {message: 'Error: bar (eval#1)', stackTrace: [{fileName: 'eval', lineNumber: 1}]},
  };
  assert.equal(formatRunResult(result), 'foo\nsuccess: false\nerror: Error: bar (eval#1)\n');
});

test('aFailedRunWithoutAnExceptionMessageSaysSo', () => {
  assert.equal(formatRunResult({success: false, stdout: null, exception: {}}), 'success: false\nerror: (no message)\n');
});

test('theTimeoutIsInSecondsAndBlankMeansNoLimit', () => {
  assert.equal(toTimeoutMs('60'), 60000);
  assert.equal(toTimeoutMs(' 1.5 '), 1500);
  assert.equal(toTimeoutMs(''), undefined);
  assert.equal(toTimeoutMs(undefined), undefined);
});

test('aTimeoutThatIsNotAPositiveNumberIsInvalid', () => {
  for (const text of ['0', '-5', 'abc', '0.0001', '1e300']) {
    assert.equal(toTimeoutMs(text), null, text);
  }
});
