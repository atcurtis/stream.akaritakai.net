import test from 'node:test';
import assert from 'node:assert/strict';
import {toCreateTriggerRequest, toTriggerForm, toJobForm, toUpdateJobRequest, zonedToEpochMs, describeSchedule, nearbyTriggers, todayIn, keyId, formatDuration, formatLocal, triggerRows, keepExpanded, jobRows, jobLabel, formatNextFire, NEVER}
  from '../../main/javascript/dashboard/scheduling/schedule.js';

const base = {
  name: 'lineup', group: '', job: {name: 'SetVariables', group: 'DEFAULT'}, description: '',
  when: 'once', date: '2026-12-10', time: '17:00', days: [], cron: '',
  timeZone: 'America/Los_Angeles', data: [{key: 'slot1.title', value: 'Kuma EP 7'}],
};

test('onceUsesZoneForStartAt', () => {
  assert.equal(zonedToEpochMs('2026-12-10', '17:00', 'America/Los_Angeles'), Date.UTC(2026, 11, 11, 1, 0));
});

test('onceAcrossDst', () => {
  assert.equal(zonedToEpochMs('2026-07-09', '17:00', 'America/Los_Angeles'), Date.UTC(2026, 6, 10, 0, 0));
});

const NOW = Date.UTC(2026, 11, 8, 12, 0);

test('onceInThePastIsRejected', () => {
  // 2026-12-10 17:00 PT is 2026-12-11 01:00 UTC; one minute later it has passed.
  assert.throws(() => toCreateTriggerRequest(base, Date.UTC(2026, 11, 11, 1, 1)), /in the past/);
});

test('onceBuildsSimpleTriggerAtZonedTime', () => {
  const req = toCreateTriggerRequest(base, NOW);
  assert.deepEqual(req.triggerKey, {name: 'lineup', group: 'DEFAULT'});
  assert.deepEqual(req.jobKey, {name: 'SetVariables', group: 'DEFAULT'});
  assert.equal(req.schedule.type, 'SIMPLE');
  assert.equal(req.schedule.interval, undefined);
  assert.equal(req.startAt, Date.UTC(2026, 11, 11, 1, 0));
  assert.deepEqual(req.jobDataMap, {'slot1.title': 'Kuma EP 7'});
  assert.equal(req.priority, 5);
});

test('dailyBecomesCron', () => {
  const req = toCreateTriggerRequest({...base, when: 'daily', time: '09:30'});
  assert.equal(req.schedule.type, 'CRON');
  assert.equal(req.schedule.cronExpression, '0 30 9 * * ?');
  assert.equal(req.schedule.timeZone, 'America/Los_Angeles');
  assert.equal(req.startAt, undefined);
});

test('weeklyBecomesCronInZone', () => {
  const req = toCreateTriggerRequest({...base, when: 'weekly', days: ['THU'], time: '17:00'});
  assert.equal(req.schedule.cronExpression, '0 0 17 ? * THU');
  assert.equal(req.schedule.timeZone, 'America/Los_Angeles');
  const two = toCreateTriggerRequest({...base, when: 'weekly', days: ['THU', 'MON'], time: '17:05'});
  assert.equal(two.schedule.cronExpression, '0 5 17 ? * MON,THU');
});

test('weeklyRequiresADay', () => {
  assert.throws(() => toCreateTriggerRequest({...base, when: 'weekly', days: []}), /day/);
});

test('cronPassesThrough', () => {
  const req = toCreateTriggerRequest({...base, when: 'cron', cron: '0 0 12 ? * SUN'});
  assert.equal(req.schedule.cronExpression, '0 0 12 ? * SUN');
});

test('setVariablesGetsIgnoreMisfire', () => {
  assert.equal(toCreateTriggerRequest(base, NOW).schedule.misfireInstruction, -1);
  assert.equal(toCreateTriggerRequest({...base, when: 'weekly', days: ['THU']}).schedule.misfireInstruction, -1);
  const other = toCreateTriggerRequest({...base, job: {name: 'ChatSend', group: 'DEFAULT'}}, NOW);
  assert.equal(other.schedule.misfireInstruction, undefined);
});

test('emptyDataKeysDropped', () => {
  const req = toCreateTriggerRequest({...base, data: [{key: '', value: 'x'}, {key: ' a ', value: '1'}]}, NOW);
  assert.deepEqual(req.jobDataMap, {a: '1'});
});

test('describeScheduleCoversTypes', () => {
  assert.equal(describeSchedule({scheduleType: 'CRON', cronExpression: '0 0 17 ? * THU', timeZone: 'America/Los_Angeles'}),
    'cron 0 0 17 ? * THU (America/Los_Angeles)');
  assert.match(describeSchedule({scheduleType: 'SIMPLE', repeatCount: 0, startTime: Date.UTC(2026, 11, 11, 1)}), /^once /);
  assert.equal(describeSchedule({scheduleType: 'SIMPLE', repeatCount: -1, repeatInterval: 30000}), 'every 30s');
  assert.equal(describeSchedule({scheduleType: 'CALENDAR', repeatIntervalValue: 2, repeatIntervalUnit: 'WEEK'}), 'every 2 week');
});

test('nearbyFindsWithin60s', () => {
  const t0 = Date.UTC(2026, 11, 11, 1, 0);
  const triggers = [
    {key: {name: 'a', group: 'DEFAULT'}, nextFireTime: t0 + 59000},
    {key: {name: 'b', group: 'DEFAULT'}, nextFireTime: t0 + 61000},
    {key: {name: 'self', group: 'DEFAULT'}, nextFireTime: t0},
    {key: {name: 'none', group: 'DEFAULT'}, nextFireTime: null},
  ];
  const found = nearbyTriggers(t0, triggers, {name: 'self', group: 'DEFAULT'});
  assert.deepEqual(found.map(t => t.key.name), ['a']);
});

test('sameMinuteWarningOnlyInvolvingSetVariables', async () => {
  const {sameMinuteWarning} = await import('../../main/javascript/dashboard/scheduling/schedule.js');
  const t0 = Date.UTC(2026, 11, 11, 1, 0);
  const triggers = [
    {key: {name: 'post-lineup', group: 'DEFAULT'}, job: {name: 'ScriptJobX', group: 'DEFAULT'}, nextFireTime: t0 + 30000},
    {key: {name: 'set-lineup', group: 'DEFAULT'}, job: {name: 'SetVariables', group: 'DEFAULT'}, nextFireTime: t0 + 120000},
  ];
  assert.match(sameMinuteWarning(t0, 'SetVariables', triggers, {name: 'new', group: 'DEFAULT'}), /post-lineup/);
  assert.equal(sameMinuteWarning(t0, 'ChatSend', triggers, {name: 'new', group: 'DEFAULT'}), '');
  assert.match(sameMinuteWarning(t0 + 100000, 'ChatSend', triggers, {name: 'new', group: 'DEFAULT'}), /set-lineup/);
  assert.equal(sameMinuteWarning(null, 'SetVariables', triggers, {name: 'new', group: 'DEFAULT'}), '');
});

test('todayInUsesTheZonesDate', () => {
  // 07:30 UTC on Dec 9 is still Dec 8 in Los Angeles and already Dec 9 in Tokyo.
  const now = Date.UTC(2026, 11, 9, 7, 30);
  assert.equal(todayIn('America/Los_Angeles', now), '2026-12-08');
  assert.equal(todayIn('Asia/Tokyo', now), '2026-12-09');
});

test('keyIdIsUnambiguousForDottedKeys', () => {
  assert.notEqual(keyId({group: 'A.B', name: 'C'}), keyId({group: 'A', name: 'B.C'}));
  assert.equal(keyId({name: 'x'}), keyId({group: 'DEFAULT', name: 'x'}));
});

test('formatDurationScalesUnits', () => {
  assert.equal(formatDuration(null), '');
  assert.equal(formatDuration(undefined), '');
  assert.equal(formatDuration(0), '0 ms');
  assert.equal(formatDuration(42), '42 ms');
  assert.equal(formatDuration(1500), '1.5 s');
  assert.equal(formatDuration(59_940), '59.9 s');
  assert.equal(formatDuration(125_000), '2m 05s');
  assert.equal(formatDuration(3_725_000), '62m 05s');
});

test('formatDurationIsBlankForTheEmptyCellValue', () => {
  // bootstrap-vue hands a cell slot '' when the row has no value.
  assert.equal(formatDuration(''), '');
  assert.equal(formatDuration('abc'), '');
});

test('formatLocalIsBlankWithoutATime', () => {
  // bootstrap-vue hands a cell slot '' when the row has no value.
  assert.equal(formatLocal(''), '');
  assert.equal(formatLocal(null), '');
  assert.equal(formatLocal(undefined), '');
  assert.notEqual(formatLocal(Date.UTC(2026, 11, 8)), '');
});

const once = {key: {name: 'once', group: 'g'}, job: {name: 'ChatEnable', group: 'DEFAULT'},
  state: 'COMPLETE', nextFireTime: null};
const cron = {key: {name: 'nightly', group: 'g'}, job: {name: 'StreamPlay', group: 'DEFAULT'},
  state: 'NORMAL', nextFireTime: 1_900_000_000_000};
const jobs = [{key: {name: 'ChatEnable', group: 'DEFAULT'}, interruptible: true},
  {key: {name: 'StreamPlay', group: 'DEFAULT'}, interruptible: true}];
const runningOf = (...triggers) => triggers.map(t => ({trigger: {key: t.key}}));

test('triggerRowsShowARunningOneShotTriggerAsRunningWithoutDelete', () => {
  const [row] = triggerRows([once], runningOf(once), jobs);
  assert.equal(row.state, 'RUNNING');
  assert.equal(row.running, true);
  assert.equal(row.canDelete, false);
  assert.equal(row.canInterrupt, true);
});

test('triggerRowsKeepARunningRepeatingTriggersStateAndDelete', () => {
  const [row] = triggerRows([cron], runningOf(cron), jobs);
  assert.equal(row.state, 'NORMAL');
  assert.equal(row.running, true);
  assert.equal(row.canDelete, true);
  assert.equal(row.canInterrupt, true);
});

test('triggerRowsLeaveIdleTriggersAlone', () => {
  const [row] = triggerRows([once], [], jobs);
  assert.equal(row.state, 'COMPLETE');
  assert.equal(row.running, false);
  assert.equal(row.canDelete, true);
  assert.equal(row.canInterrupt, false);
});

test('triggerRowsOfferNoInterruptForAJobThatCannotBeInterrupted', () => {
  const [row] = triggerRows([once], runningOf(once), [{key: {name: 'ChatEnable', group: 'DEFAULT'}, interruptible: false}]);
  assert.equal(row.canInterrupt, false);
});

test('keepExpandedCarriesOpenDetailsAcrossARefresh', () => {
  const before = [{id: 'a', _showDetails: true}, {id: 'b', _showDetails: false}, {id: 'gone', _showDetails: true}];
  const after = keepExpanded(before, [{id: 'a'}, {id: 'b'}, {id: 'new'}]);
  assert.deepEqual(after.map(r => [r.id, !!r._showDetails]), [['a', true], ['b', false], ['new', false]]);
});

test('jobDataValuesKeepLinefeeds', () => {
  const request = toCreateTriggerRequest({...base, data: [{key: 'message', value: 'line one\nline two\n'}]}, NOW);
  assert.equal(request.jobDataMap.message, 'line one\nline two\n');
});

test('jobDataValueBoxesGrowWithTheirLines', async () => {
  const {valueRows} = await import('../../main/javascript/dashboard/jobDataHint.js');
  assert.equal(valueRows(''), 1);
  assert.equal(valueRows(null), 1);
  assert.equal(valueRows('one line'), 1);
  assert.equal(valueRows('line one\nline two'), 2);
  assert.equal(valueRows('1\n2\n3\n4\n5\n6\n7\n8\n9\n10'), 8);
});

test('jobRowsSortByIdAndMarkRunningJobs', () => {
  const jobs = [{key: {name: 'StreamPlay', group: 'DEFAULT'}, description: 'Plays'},
    {key: {name: 'ChatSend', group: 'DEFAULT'}, jobDataMap: {message: 'hi'}}];
  const current = [{jobDetail: {key: {name: 'StreamPlay', group: 'DEFAULT'}}}];
  const rows = jobRows(jobs, current);
  assert.deepEqual(rows.map(r => [r.id, r.running]), [['DEFAULT.ChatSend', false], ['DEFAULT.StreamPlay', true]]);
  assert.deepEqual(rows[0].jobDataMap, {message: 'hi'});
  assert.equal(rows[1].description, 'Plays');
});

test('jobRowsKeepOpenDetailsAcrossARefresh', () => {
  const before = jobRows([{key: {name: 'ChatSend', group: 'DEFAULT'}}], []).map(r => ({...r, _showDetails: true}));
  const after = keepExpanded(before, jobRows([{key: {name: 'ChatSend', group: 'DEFAULT'}}], []));
  assert.equal(after[0]._showDetails, true);
});

test('jobLabelMarksAJobThatCannotBeLoaded', () => {
  assert.equal(jobLabel({key: {name: 'ChatSend'}}), 'DEFAULT.ChatSend');
  assert.equal(jobLabel({key: {name: 'New', group: 'g'}, error: 'class not found'}), 'g.New (unavailable)');
});

/** What /quartz/triggers reports for a trigger made from a create request. */
function asTrigger(request) {
  const cron = request.schedule.type === 'CRON';
  return {
    key: request.triggerKey, job: request.jobKey, jobDataMap: request.jobDataMap,
    description: request.description == null ? null : request.description,
    scheduleType: request.schedule.type,
    cronExpression: cron ? request.schedule.cronExpression : null,
    timeZone: cron ? request.schedule.timeZone : null,
    startTime: request.startAt, repeatCount: cron ? null : 0,
  };
}

/** A form, saved, read back into the form, and saved again, gives the same request. */
function roundTrip(form) {
  const request = toCreateTriggerRequest(form, NOW);
  const {form: readBack} = toTriggerForm(asTrigger(request));
  assert.deepEqual(toCreateTriggerRequest(readBack, NOW), request);
  return readBack;
}

test('editReadsAOnceTriggerBackAsOnceAtItsLocalDateAndTime', () => {
  const form = roundTrip(base);
  assert.equal(form.when, 'once');
  assert.equal(form.date, '2026-12-10');
  assert.equal(form.time, '17:00');
  assert.equal(form.timeZone, 'America/Los_Angeles');
});

test('editReadsDailyAndWeeklyCronBackAsTheirChoices', () => {
  const daily = roundTrip({...base, when: 'daily', time: '09:05', timeZone: 'Europe/London'});
  assert.deepEqual([daily.when, daily.time, daily.timeZone], ['daily', '09:05', 'Europe/London']);
  const weekly = roundTrip({...base, when: 'weekly', days: ['THU', 'MON'], time: '17:30'});
  assert.deepEqual([weekly.when, weekly.days, weekly.time], ['weekly', ['MON', 'THU'], '17:30']);
});

test('editReadsAnyOtherCronBackAsCron', () => {
  const form = roundTrip({...base, when: 'cron', cron: '0 0/15 9-17 ? * MON-FRI'});
  assert.deepEqual([form.when, form.cron], ['cron', '0 0/15 9-17 ? * MON-FRI']);
  assert.equal(roundTrip({...base, when: 'cron', cron: '0 0 12 ? * SUN,FUNDAY'}).when, 'cron');
});

test('editKeepsTheNameGroupJobDescriptionAndMultiLineData', () => {
  const data = [{key: 'message', value: '${localStorage:a} line one\n   line two'}, {key: 'nickname', value: '\u{1F449}'}];
  const form = roundTrip({...base, group: 'SBAM', description: 'Lineup', job: {name: 'ChatSend', group: 'DEFAULT'},
    data});
  assert.deepEqual([form.name, form.group, form.description], ['lineup', 'SBAM', 'Lineup']);
  assert.deepEqual(form.job, {name: 'ChatSend', group: 'DEFAULT'});
  assert.deepEqual(form.data, data);
});

test('editOffersOneEmptyDataRowWhenThereIsNoData', () => {
  assert.deepEqual(roundTrip({...base, data: []}).data, [{key: '', value: ''}]);
});

test('editKeepsAScheduleTheFormCannotExpress', () => {
  const repeating = {key: {name: 'poll', group: 'DEFAULT'}, job: {name: 'Script', group: 'DEFAULT'},
    jobDataMap: {a: '1'}, description: null, scheduleType: 'SIMPLE', repeatCount: -1, repeatInterval: 30000,
    startTime: NOW};
  const {form, scheduleEditable} = toTriggerForm(repeating);
  assert.equal(scheduleEditable, false);
  assert.equal(form.when, 'keep');
  const request = toCreateTriggerRequest(form, NOW);
  assert.equal(request.schedule, undefined);
  assert.equal(request.startAt, undefined);
  assert.deepEqual(request.jobDataMap, {a: '1'});
  assert.equal(toTriggerForm({...repeating, scheduleType: 'CALENDAR'}).scheduleEditable, false);
});

test('editReadsAScheduleTheFormCanExpressAsEditable', () => {
  assert.equal(toTriggerForm(asTrigger(toCreateTriggerRequest(base, NOW))).scheduleEditable, true);
});

const scriptJob = {
  key: {name: 'lineup', group: 'SBAM'}, clazz: 'net.akaritakai.stream.scheduling.jobs.ScriptJob',
  description: 'Posts the lineup', durable: true, recoverable: true,
  jobDataMap: {message: 'line one\n  line two', nickname: '\u{1F449}'},
};

test('editingAJobChangesOnlyItsDescriptionDurabilityAndData', () => {
  const form = toJobForm(scriptJob);
  assert.deepEqual(form, {name: 'lineup', group: 'SBAM', jobClass: scriptJob.clazz, description: 'Posts the lineup',
    durable: true, data: [{key: 'message', value: 'line one\n  line two'}, {key: 'nickname', value: '\u{1F449}'}]});
  form.name = 'renamed';
  form.jobClass = 'other';
  form.description = '';
  form.durable = false;
  form.data.push({key: ' extra ', value: '1'}, {key: '', value: 'dropped'});
  assert.deepEqual(toUpdateJobRequest(scriptJob, form), {
    jobKey: {name: 'lineup', group: 'SBAM'}, jobClass: scriptJob.clazz, description: undefined,
    durability: false, shouldRecover: true,
    jobDataMap: {message: 'line one\n  line two', nickname: '\u{1F449}', extra: '1'},
    shouldReplace: true, storeNonDurableWhileAwaitingScheduling: true,
  });
});

test('editingAJobWithoutDataOrGroupStartsEmpty', () => {
  const job = {key: {name: 'x'}, clazz: 'C', durable: false, recoverable: false};
  assert.deepEqual(toJobForm(job), {name: 'x', group: 'DEFAULT', jobClass: 'C', description: '', durable: false,
    data: []});
  const request = toUpdateJobRequest(job, toJobForm(job));
  assert.deepEqual(request.jobKey, {name: 'x', group: 'DEFAULT'});
  assert.deepEqual(request.jobDataMap, {});
  assert.equal(request.shouldRecover, false);
});

test('anEventTriggerIsNamedAfterItsEventAndNeverFiresByTime', () => {
  const request = toCreateTriggerRequest(
    {...base, name: 'ignored', group: 'ignored', when: 'event', event: 'Stream-OFFLINE'}, NOW);
  assert.deepEqual(request.triggerKey, {name: 'Stream-OFFLINE', group: 'AUTO'});
  assert.equal(new Date(request.startAt).toISOString(), '9999-12-31T00:00:00.000Z');
  assert.equal(request.schedule.type, 'SIMPLE');
  assert.throws(() => toCreateTriggerRequest({...base, when: 'event', event: ''}, NOW), /Pick an event/);
});

test('anEventTriggerSaysSoAndKeepsItsScheduleWhenEdited', () => {
  const trigger = {key: {name: 'Chat-Message', group: 'AUTO'}, job: {name: 'Script', group: 'DEFAULT'}, jobDataMap: {},
    scheduleType: 'SIMPLE', repeatCount: 0, startTime: NEVER, nextFireTime: NEVER};
  assert.equal(describeSchedule(trigger), 'on event');
  assert.equal(formatNextFire(trigger), '');
  const {form, scheduleEditable} = toTriggerForm(trigger);
  assert.equal(form.when, 'keep');
  assert.equal(scheduleEditable, false);
  assert.equal(toCreateTriggerRequest(form, NOW).schedule, undefined);
  // Two of them don't fire within a minute of each other
  assert.deepEqual(nearbyTriggers(NEVER, [trigger], {name: 'Chat-Enable', group: 'AUTO'}), []);
});
