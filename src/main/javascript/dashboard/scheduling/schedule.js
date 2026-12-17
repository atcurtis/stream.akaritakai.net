// Turns the dashboard's trigger form into a /quartz/trigger/create request, and helps describe triggers.

export const SET_VARIABLES = 'SetVariables';
export const DEFAULT_TIME_ZONE = 'America/Los_Angeles';
export const DAYS = ['MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN'];
const IGNORE_MISFIRE_POLICY = -1;

/** Triggers in this group are fired by the server when the event they are named after happens. */
export const EVENT_GROUP = 'AUTO';
/** The start time of an event's trigger, 9999-12-31: it is kept, but never fires by itself. */
export const NEVER = Date.UTC(9999, 11, 31);
export const EVENTS = [
  {value: 'Stream-ONLINE', text: 'A film is started or resumed'},
  {value: 'Stream-PAUSE', text: 'The film is paused'},
  {value: 'Stream-OFFLINE', text: 'The film ends or is stopped'},
  {value: 'Chat-Enable', text: 'Chat is turned on'},
  {value: 'Chat-Disable', text: 'Chat is turned off'},
  {value: 'Chat-Clear', text: 'Chat is cleared'},
  {value: 'Chat-Message', text: 'A chat message is posted'},
  {value: 'Server-Start', text: 'The server has started'},
  {value: 'Server-Shutdown', text: 'The server is shutting down'},
];

function isEventTrigger(trigger) {
  return trigger.scheduleType === 'SIMPLE' && trigger.startTime === NEVER;
}

function parseTime(time) {
  const match = /^(\d{1,2}):(\d{2})$/.exec(time || '');
  if (!match || Number(match[1]) > 23 || Number(match[2]) > 59) {
    throw new Error('Enter a time as HH:MM');
  }
  return {hour: Number(match[1]), minute: Number(match[2])};
}

function zoneOffsetMs(epochMs, timeZone) {
  const parts = new Intl.DateTimeFormat('en-US', {
    timeZone, hourCycle: 'h23', year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit',
  }).formatToParts(new Date(epochMs));
  const get = type => Number(parts.find(p => p.type === type).value);
  const asUtc = Date.UTC(get('year'), get('month') - 1, get('day'), get('hour'), get('minute'), get('second'));
  return asUtc - Math.floor(epochMs / 1000) * 1000;
}

/** Epoch milliseconds of a wall-clock date ('YYYY-MM-DD') and time ('HH:MM') in the given time zone. */
export function zonedToEpochMs(date, time, timeZone) {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(date || '');
  if (!match) {
    throw new Error('Enter a date as YYYY-MM-DD');
  }
  const {hour, minute} = parseTime(time);
  const wall = Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3]), hour, minute);
  let guess = wall - zoneOffsetMs(wall, timeZone);
  guess = wall - zoneOffsetMs(guess, timeZone);
  return guess;
}

function cronAt(time, dayPart) {
  const {hour, minute} = parseTime(time);
  return `0 ${minute} ${hour} ${dayPart}`;
}

export function toCreateTriggerRequest(form, now = Date.now()) {
  const timeZone = form.timeZone || DEFAULT_TIME_ZONE;
  const request = {
    triggerKey: {name: (form.name || '').trim(), group: (form.group || '').trim() || 'DEFAULT'},
    jobKey: {name: form.job.name, group: form.job.group || 'DEFAULT'},
    description: form.description || undefined,
    priority: 5,
    jobDataMap: {},
  };
  if (form.when === 'event') {
    if (!form.event) {
      throw new Error('Pick an event');
    }
    request.triggerKey = {name: form.event, group: EVENT_GROUP};
  }
  if (!request.triggerKey.name) {
    throw new Error('Enter a trigger name');
  }
  for (const {key, value} of form.data || []) {
    const name = (key || '').trim();
    if (name) {
      request.jobDataMap[name] = value == null ? '' : String(value);
    }
  }
  switch (form.when) {
    case 'once':
      request.schedule = {type: 'SIMPLE'};
      request.startAt = zonedToEpochMs(form.date, form.time, timeZone);
      if (request.startAt <= now) {
        // Quartz would fire a past one-shot immediately.
        throw new Error('That time is in the past: pick a later date or time');
      }
      break;
    case 'daily':
      request.schedule = {type: 'CRON', cronExpression: cronAt(form.time, '* * ?'), timeZone};
      break;
    case 'weekly': {
      const days = DAYS.filter(day => (form.days || []).includes(day));
      if (days.length === 0) {
        throw new Error('Pick at least one day');
      }
      request.schedule = {type: 'CRON', cronExpression: cronAt(form.time, `? * ${days.join(',')}`), timeZone};
      break;
    }
    case 'event':
      request.schedule = {type: 'SIMPLE'};
      request.startAt = NEVER;
      break;
    case 'keep':
      // Editing a trigger whose schedule the form can't express: /quartz/trigger/update keeps it.
      break;
    case 'cron':
      if (!(form.cron || '').trim()) {
        throw new Error('Enter a cron expression');
      }
      request.schedule = {type: 'CRON', cronExpression: form.cron.trim(), timeZone};
      break;
    default:
      throw new Error('Pick when the trigger fires');
  }
  if (form.job.name === SET_VARIABLES && request.schedule) {
    // Missed changes are applied late, one at a time, in scheduled order.
    request.schedule.misfireInstruction = IGNORE_MISFIRE_POLICY;
  }
  return request;
}

const DAILY_CRON = /^0 (\d{1,2}) (\d{1,2}) \* \* \?$/;
const WEEKLY_CRON = /^0 (\d{1,2}) (\d{1,2}) \? \* ([A-Z]{3}(?:,[A-Z]{3})*)$/;

function hhmm(hour, minute) {
  return `${String(hour).padStart(2, '0')}:${String(minute).padStart(2, '0')}`;
}

/** The wall-clock time ('HH:MM') of epochMs in the given time zone. */
function timeIn(timeZone, epochMs) {
  const parts = new Intl.DateTimeFormat('en-US', {timeZone, hourCycle: 'h23', hour: '2-digit', minute: '2-digit'})
    .formatToParts(new Date(epochMs));
  const get = type => Number(parts.find(p => p.type === type).value);
  return hhmm(get('hour'), get('minute'));
}

/**
 * The trigger form's fields for editing an existing trigger (as /quartz/triggers reports it), so that saving the
 * form unchanged makes the same trigger. scheduleEditable is false for a schedule the form can't express (a
 * repeating simple or calendar trigger, made by a script or the API): then when is 'keep', and saving leaves the
 * schedule as it is. The same goes for an event's trigger, as its name says which event.
 */
export function toTriggerForm(trigger, defaultTimeZone = DEFAULT_TIME_ZONE) {
  const timeZone = trigger.timeZone || defaultTimeZone;
  const data = Object.entries(trigger.jobDataMap || {}).map(([key, value]) => ({key, value: String(value)}));
  const form = {
    name: trigger.key.name, group: trigger.key.group || 'DEFAULT', job: {...trigger.job},
    description: trigger.description || '', when: 'keep', date: todayIn(timeZone), time: '17:00', days: [],
    cron: '', timeZone, data: data.length ? data : [{key: '', value: ''}],
  };
  let scheduleEditable = true;
  if (isEventTrigger(trigger)) {
    scheduleEditable = false;
  } else if (trigger.scheduleType === 'CRON') {
    const cron = trigger.cronExpression || '';
    const daily = DAILY_CRON.exec(cron);
    const weekly = WEEKLY_CRON.exec(cron);
    if (daily && Number(daily[1]) <= 59 && Number(daily[2]) <= 23) {
      Object.assign(form, {when: 'daily', time: hhmm(daily[2], daily[1])});
    } else if (weekly && Number(weekly[1]) <= 59 && Number(weekly[2]) <= 23
      && weekly[3].split(',').every(day => DAYS.includes(day))) {
      Object.assign(form, {when: 'weekly', time: hhmm(weekly[2], weekly[1]), days: weekly[3].split(',')});
    } else {
      Object.assign(form, {when: 'cron', cron});
    }
  } else if (trigger.scheduleType === 'SIMPLE' && trigger.repeatCount === 0 && trigger.startTime != null) {
    Object.assign(form, {when: 'once', date: todayIn(timeZone, trigger.startTime),
      time: timeIn(timeZone, trigger.startTime)});
  } else {
    scheduleEditable = false;
  }
  return {form, scheduleEditable};
}

/** Job data rows as a map: blank keys are dropped, keys are trimmed, and values are kept exactly. */
export function toJobDataMap(rows) {
  const map = {};
  for (const {key, value} of rows || []) {
    const name = (key || '').trim();
    if (name) {
      map[name] = value == null ? '' : String(value);
    }
  }
  return map;
}

/** The advanced job form's fields for editing an existing job (as /quartz/jobs reports it). */
export function toJobForm(job) {
  return {
    name: job.key.name, group: job.key.group || 'DEFAULT', jobClass: job.clazz, description: job.description || '',
    durable: !!job.durable,
    data: Object.entries(job.jobDataMap || {}).map(([key, value]) => ({key, value: String(value)})),
  };
}

/**
 * A /quartz/job/create request that replaces the job with the form's description, durability and job data. Its
 * name, group, class and recovery stay as they are, and Quartz keeps its triggers.
 */
export function toUpdateJobRequest(job, form) {
  return {
    jobKey: {name: job.key.name, group: job.key.group || 'DEFAULT'},
    jobClass: job.clazz,
    description: form.description || undefined,
    durability: !!form.durable,
    shouldRecover: !!job.recoverable,
    jobDataMap: toJobDataMap(form.data),
    shouldReplace: true,
    // Quartz otherwise refuses to store a job that isn't durable, even one that has triggers.
    storeNonDurableWhileAwaitingScheduling: true,
  };
}

/** A local date and time; blank when there is none (bootstrap-vue passes '' for an empty cell). */
export function formatLocal(epochMs) {
  return typeof epochMs === 'number' && Number.isFinite(epochMs) ? new Date(epochMs).toLocaleString() : '';
}

/** A job run time: "42 ms", "1.5 s", or "2m 05s" from a minute up; blank when there is none. */
export function formatDuration(ms) {
  if (typeof ms !== 'number' || !Number.isFinite(ms)) {
    return ''; // includes the '' bootstrap-vue passes for an empty cell
  }
  if (ms < 1000) {
    return `${ms} ms`;
  }
  if (ms < 60_000) {
    return `${(Math.floor(ms / 100) / 10).toFixed(1)} s`;
  }
  const seconds = Math.floor(ms / 1000);
  return `${Math.floor(seconds / 60)}m ${String(seconds % 60).padStart(2, '0')}s`;
}

/** When the trigger fires next; blank for an event's trigger. */
export function formatNextFire(trigger) {
  return isEventTrigger(trigger) ? '' : formatLocal(trigger.nextFireTime);
}

export function describeSchedule(trigger) {
  if (isEventTrigger(trigger)) {
    return 'on event';
  }
  switch (trigger.scheduleType) {
    case 'CRON':
      return `cron ${trigger.cronExpression}` + (trigger.timeZone ? ` (${trigger.timeZone})` : '');
    case 'SIMPLE':
      if (trigger.repeatCount === 0) {
        return `once ${formatLocal(trigger.startTime)}`;
      }
      return `every ${Math.round(trigger.repeatInterval / 1000)}s`
        + (trigger.repeatCount > 0 ? `, ${trigger.repeatCount + 1} times` : '');
    case 'CALENDAR':
      return `every ${trigger.repeatIntervalValue} ${String(trigger.repeatIntervalUnit).toLowerCase()}`;
    default:
      return trigger.scheduleType || '';
  }
}

function sameKey(a, b) {
  return !!a && !!b && a.name === b.name && (a.group || 'DEFAULT') === (b.group || 'DEFAULT');
}

/** Triggers whose next fire time is within windowMs of nextFireMs, other than excludeKey. */
export function nearbyTriggers(nextFireMs, triggers, excludeKey, windowMs = 60000) {
  if (nextFireMs == null || nextFireMs === NEVER) {
    return [];
  }
  return (triggers || []).filter(t => t.nextFireTime != null
    && !sameKey(t.key, excludeKey)
    && Math.abs(t.nextFireTime - nextFireMs) <= windowMs);
}

/** Warning text when a variable change and another trigger fire within a minute of each other. */
export function sameMinuteWarning(nextFireMs, jobName, triggers, triggerKey) {
  const nearby = nearbyTriggers(nextFireMs, triggers, triggerKey)
    .filter(t => jobName === SET_VARIABLES || (t.job && t.job.name === SET_VARIABLES));
  if (nearby.length === 0) {
    return '';
  }
  return `Fires within a minute of ${nearby.map(t => t.key.name).join(', ')}. Their order isn't guaranteed: `
    + 'schedule variable changes well ahead of the triggers that read them.';
}

/** Today's date (YYYY-MM-DD) in the given time zone. */
export function todayIn(timeZone, now = Date.now()) {
  // en-CA formats dates as YYYY-MM-DD.
  return new Intl.DateTimeFormat('en-CA', {timeZone, year: 'numeric', month: '2-digit', day: '2-digit'})
    .format(new Date(now));
}

/** A select-option value for a job or trigger key; unambiguous even when names contain dots. */
export function keyId(key) {
  return JSON.stringify([key.group || 'DEFAULT', key.name]);
}

/**
 * Trigger table rows, marked with whether their job is running now (from /quartz/current).
 * A running trigger with no future fires shows RUNNING rather than Quartz's COMPLETE, and offers
 * Interrupt (when its job allows it) instead of Delete, as there is nothing left to delete.
 */
export function triggerRows(triggers, executions, jobs) {
  const running = new Set((executions || []).filter(e => e.trigger && e.trigger.key).map(e => keyId(e.trigger.key)));
  const interruptible = new Set((jobs || []).filter(j => j.interruptible).map(j => keyId(j.key)));
  return triggers.map(trigger => {
    const isRunning = running.has(keyId(trigger.key));
    const finished = trigger.nextFireTime == null;
    return {
      ...trigger,
      state: isRunning && finished ? 'RUNNING' : trigger.state,
      running: isRunning,
      canDelete: !(isRunning && finished),
      canInterrupt: isRunning && trigger.job != null && interruptible.has(keyId(trigger.job)),
    };
  });
}

/** Refreshed table rows, with the details still open on the rows (matched by id) that had them open. */
export function keepExpanded(oldRows, newRows) {
  const open = new Set(oldRows.filter(row => row._showDetails).map(row => row.id));
  return newRows.map(row => (open.has(row.id) ? {...row, _showDetails: true} : row));
}

/** "group.name" for a job key; the Jobs table's row id and label. */
function jobKeyText(key) {
  return key ? `${key.group || 'DEFAULT'}.${key.name}` : '';
}

/** A job's name in a list, marked if the server can't load it. */
export function jobLabel(job) {
  return jobKeyText(job.key) + (job.error ? ' (unavailable)' : '');
}

/**
 * Rows for the Jobs table: each job from /quartz/jobs, with its id ("group.name") and whether it is running now
 * (from /quartz/current's jobs), sorted by id.
 */
export function jobRows(jobs, current) {
  const running = new Set((current || []).map(execution => jobKeyText(execution.jobDetail && execution.jobDetail.key)));
  return (jobs || [])
    .map(job => ({...job, id: jobKeyText(job.key), running: running.has(jobKeyText(job.key))}))
    .sort((a, b) => a.id.localeCompare(b.id));
}
