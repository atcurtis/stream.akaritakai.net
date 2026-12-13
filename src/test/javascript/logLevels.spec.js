import test from 'node:test';
import assert from 'node:assert/strict';
import {logColourer} from '../../main/javascript/dashboard/logLevels.js';

const ESC = '\x1b';
// The dashboard log's format, from Main: %date{YYYY-MM-dd HH:mm:ss.SSS} %-5level - %msg%n
const line = (level, message) => `2026-12-12 17:00:00.016 ${level.padEnd(5)} - ${message}\n`;

test('eachLevelGetsItsColourAndInfoStaysPlain', () => {
  const colour = logColourer();
  assert.equal(colour(line('ERROR', 'failed')), `${ESC}[91m${line('ERROR', 'failed').trimEnd()}${ESC}[0m\n`);
  assert.equal(colour(line('FATAL', 'dead')), `${ESC}[1;91m${line('FATAL', 'dead').trimEnd()}${ESC}[0m\n`);
  assert.equal(colour(line('WARN', 'hmm')), `${ESC}[93m${line('WARN', 'hmm').trimEnd()}${ESC}[0m\n`);
  assert.equal(colour(line('DEBUG', 'detail')), `${ESC}[36m${line('DEBUG', 'detail').trimEnd()}${ESC}[0m\n`);
  assert.equal(colour(line('TRACE', 'noise')), `${ESC}[90m${line('TRACE', 'noise').trimEnd()}${ESC}[0m\n`);
  assert.equal(colour(line('INFO', 'fine')), line('INFO', 'fine'));
});

test('stackTraceAndContinuationLinesTakeTheirEventsColour', () => {
  const colour = logColourer();
  const text = line('ERROR', 'boom') + 'java.lang.IllegalStateException: x\n\tat a.B.c(B.java:1)\n'
    + line('INFO', 'next') + 'second line of the info message\n';
  assert.equal(colour(text), [
    `${ESC}[91m${line('ERROR', 'boom').trimEnd()}${ESC}[0m`,
    `${ESC}[91mjava.lang.IllegalStateException: x${ESC}[0m`,
    `${ESC}[91m\tat a.B.c(B.java:1)${ESC}[0m`,
    line('INFO', 'next').trimEnd(),
    'second line of the info message',
  ].join('\n') + '\n');
});

test('aLineSplitAcrossChunksIsColouredWhenItEnds', () => {
  const colour = logColourer();
  const whole = line('WARN', 'split across chunks');
  assert.equal(colour(whole.slice(0, 22)), '');
  assert.equal(colour(whole.slice(22, 30)), '');
  assert.equal(colour(whole.slice(30)), `${ESC}[93m${whole.trimEnd()}${ESC}[0m\n`);
});

test('aLevelWordInsideAMessageDoesNotChangeTheColour', () => {
  const colour = logColourer();
  assert.equal(colour(line('INFO', 'ERROR count is 0')), line('INFO', 'ERROR count is 0'));
  assert.equal(colour('WARN at the start of a continuation line\n'), 'WARN at the start of a continuation line\n');
});

test('emptyLinesAndWindowsLineEndsAreKept', () => {
  const colour = logColourer();
  assert.equal(colour(line('ERROR', 'x').replace('\n', '\r\n') + '\n'),
    `${ESC}[91m${line('ERROR', 'x').trimEnd()}${ESC}[0m\r\n\n`);
});

test('flushReturnsALineLeftWithoutItsEndWhenTheStreamCloses', () => {
  const colour = logColourer();
  assert.equal(colour(line('ERROR', 'last').trimEnd()), '');
  assert.equal(colour.flush(), `${ESC}[91m${line('ERROR', 'last').trimEnd()}${ESC}[0m`);
  assert.equal(colour.flush(), '');
});
