# Quartz scheduler UI: design

Date: 2026-12-07
Status: reviewed, awaiting approval

## Intent

Today the weekly show is driven by an external Python script (`media/script_long.py`, not in git) that calls
`admin.py` on a clock: enable chat, post fortunes and the day's lineup, queue two episodes, warn, disable chat.
The lineup (title, media file, thumbnail per slot, per date) is hard-coded, so every change means editing Python
and restarting the script.

The goal is to retire that script. The server already contains the pieces (Quartz with a SQLite job store, a
script engine with access to `chat`, `streamer`, `state`, `fortune`, and an SQLite-backed variable store), but the
dashboard's Scheduling tab is mostly empty placeholders. This work makes the dashboard a usable control
surface, centred on one capability: **schedule a change to variables at a future time**, so scripts that run
later read the new values (e.g. "on Thursday 17:00 PT, set `slot1.title` = …").

## Goals

1. **Variables tab**: list, add, edit, delete entries in the variable store (`StateStore`, table `STATE_STORE`).
2. **Scheduled variable changes**: a built-in job, `SetVariables`, that copies its job data into the variable store
   when it fires. Scheduling a change = creating a trigger on that job with key/value job data.
3. **Triggers tab**: list all triggers with job, schedule, state, next/previous fire time; pause, resume, delete,
   reset-from-error; create a new trigger.
4. **Jobs tab**: list all jobs with class, description, job data, and whether currently executing; run now (with
   optional job data), pause, resume, delete, interrupt; create a script job.
5. **Script tab**: save and load named scripts (existing `SCRIPT_STORE` table), in addition to today's
   run-it-now. A saved script can be scheduled by creating a `ScriptJob` with the same name/group.
6. **Recent firings**: a list of recently fired triggers (time, trigger, job, outcome), so the user can confirm a
   scheduled change actually ran after its one-shot trigger has disappeared.

## Non-goals

- Calendar / timeline view of upcoming triggers (possible later; it would read the same trigger list).
- Quartz calendars (holiday/exclusion calendars). The Calendars sub-tab is removed for now.
- A purpose-built "weekly lineup" editor. The lineup is expressed as variables and scheduled variable changes.
- Porting `script_long.py` itself. That is follow-up work done *with* this UI, not part of it.
- Changes to authentication; all new endpoints use the existing API-key check.

## Anti-goals

- Setting a variable must not require writing code.
- Must not introduce a second scheduling mechanism alongside Quartz (no separate "pending changes" table/poller).
- Must not break existing event-hook jobs (`Chat.Message`, `Chat.enableChat`, `Stream.<state>`, `DEFAULT.start`,
  and the durable built-ins created in `ScheduleManager.setup()`).

## Constraints

- Frontend is Vue 2 + bootstrap-vue + vuex 3, built with Vite 7 (issue #239). No Vue 3 APIs.
- All API calls are `POST` with JSON body containing `key` (the API key), following the existing
  `AbstractBlockingHandler` pattern and `ScheduleManager.register(...)` route registration.
- Quartz runs with `org.quartz.jobStore.useProperties=true`: **job data values are strings only**.
- `StateStore` stores Java-serialized arbitrary objects. Scripts may store non-string values.
- CI doesn't exercise the server; verification requires running it locally (JDK 17 at
  `/usr/lib/jvm/java-17-openjdk-amd64`) and using the dashboard.

## Approaches considered

- **A. Scheduled variable changes on Quartz (chosen).** A `SetVariables` job plus usable Variables, Jobs, Triggers,
  and Script tabs. Uses Quartz for all timing; later calendar view reads the same triggers.
- **B. Separate pending-changes table.** Rows of "at T set X=V" applied by a poller. Simpler to display but
  duplicates Quartz and leaves Jobs/Triggers unusable for anything else. Rejected.
- **C. Generic Quartz editor only.** Every variable change needs a script. Rejected: that is the friction we're
  removing.

The user picked A.

## Design

### Backend

**Variables API** (new handlers under `handler/quartz/` or a new `handler/state/`, registered in
`ScheduleManager.register` or alongside it):

| Route | Request | Response |
|---|---|---|
| `/state/list` | `{key}` | `{variables: [{name, type, value, editable}]}` |
| `/state/set` | `{key, name, type, value}` | `OK` |
| `/state/delete` | `{key, name}` | `OK` |

- `type` is one of `string`, `number`, `boolean`, `json`, or `other`.
- Stored forms: `string` → `String`; `number` → `Long` if integral, else `Double`; `boolean` → `Boolean`;
  `json` → the JSON text stored as a `String`, flagged as JSON only by the UI's type choice at edit time.
  *(Builder's call how to remember the json flag; simplest acceptable answer: treat any String whose text parses
  as a JSON object/array as `json` when listing.)*
- Any other stored class lists as `type: other`, `value: String.valueOf(obj)`, `editable: false`. The UI shows
  it read-only and allows delete.

**`SetVariablesJob`** (new, `scheduling/jobs/`), registered as a durable job `SetVariables` (group `DEFAULT`)
in `ScheduleManager.setup()`:

- On execute, for each entry in the merged job data map, `state.put(name, value)`.
- Values are strings (Quartz constraint). Optional typing via key suffix is **not** done; values are stored as
  strings. Scripts parse as needed. *(Builder may add `name:number` style typing only if trivial; not required.)*
- **Missed changes (decided by the user):** if the server is down when a change is due, it is applied late on
  restart, one at a time, in scheduled order. Implementation: `SetVariablesJob` is
  `@DisallowConcurrentExecution` (all changes share the one `SetVariables` job key, so they serialize), and
  triggers created for it use the SIMPLE `MISFIRE_INSTRUCTION_FIRE_NOW` (once) / CRON
  `MISFIRE_INSTRUCTION_FIRE_ONCE_NOW` (recurring) misfire instructions. Quartz acquires misfired triggers in
  next-fire-time order; the builder must verify the serialized execution order matches scheduled order with a
  test, and if Quartz does not guarantee it, sort explicitly.
- A job-data value equal to the sentinel `__delete__` removes the variable. *(My call, so scheduled removals
  are possible.)*

**Trigger API additions:**

- Extend `TriggerEntry` with: `state` (Quartz `TriggerState`: NORMAL, PAUSED, COMPLETE, ERROR, BLOCKED, NONE),
  `scheduleType` (`SIMPLE`, `CALENDAR`, `CRON`, other), `cronExpression`, `timeZone`, `repeatInterval`,
  `repeatCount`, `timesTriggered` where applicable.
- New routes: `/quartz/trigger/pause`, `/quartz/trigger/resume`, `/quartz/trigger/delete` (unschedule).
  `PauseTriggerRequest` already exists as a model.
- Existing `/quartz/trigger/create` supports SIMPLE, CALENDAR (with time zone), and CRON schedules,
  start/end time, priority, job data. **Fix needed for one-shot:** `CreateTriggerHandler` currently requires an
  interval for SIMPLE (NPE on null) and treats a null/0 repeat count as "repeat forever". A SIMPLE schedule with
  no interval must mean "fire once at `startAt`".

**Trigger history API (decided by the user: include it):**

- New route `/quartz/history` `{key, limit?}` → `{events: [{time, trigger, job, reason, result, error}]}`, newest
  first, default limit 100.
- Source: the existing `HISTORY_TRIGGERS` table written by `PersistentTriggerHistoryPlugin` (columns today:
  `EVENT_TIMESTAMP`, `SCHED_NAME`, `TRIGGER_NAME`, `TRIGGER_GROUP`, `INSTANCE_ID`, `REASON`, `RESULT`). It does not
  record the job key or a job failure. *(My call:)* add nullable `JOB_NAME`, `JOB_GROUP`, `ERROR` columns via
  `ALTER TABLE ... ADD COLUMN` when missing, fill job key on insert, and record a job's exception message by also
  registering the plugin as a `JobListener` (`jobWasExecuted` with a non-null `JobExecutionException`).
- The table declares a foreign key to `QRTZ_TRIGGERS`, and Quartz deletes one-shot triggers after they fire. The
  builder must check that this doesn't block deleting fired triggers or lose history rows (SQLite enforces foreign
  keys only when `PRAGMA foreign_keys=ON`); if it does, drop the constraint by recreating the table.
- Retention: keep everything for now (low volume). Not part of this work.

**Job API additions:**

- New route `/quartz/job/resume`.
- `/quartz/jobs` response: add `paused` per job if cheaply derivable (all its triggers paused) — optional; the
  Triggers tab is the authoritative place for paused state.

**Script store API:**

| Route | Request | Response |
|---|---|---|
| `/script/list` | `{key}` | `{scripts: [{group, name}]}` |
| `/script/load` | `{key, group, name}` | `{group, name, code}` |
| `/script/save` | `{key, group, name, code}` | `OK` |
| `/script/delete` | `{key, group, name}` | `OK` |

Backed by `ScriptManagerMBean` (`getAllTaskGroups`, `getAllTaskNames`, `loadTask`, `saveTask`; add `deleteTask`).
**Fix needed:** `ScriptManager.getAllTaskNames` selects `SCRIPT_GROUP` instead of `SCRIPT_NAME`.

### Frontend (Dashboard → Scheduling)

Sub-tabs become: **Status**, **Variables**, **Jobs**, **Triggers**. (Calendars removed.) Script stays a top-level
tab.

**Variables**

```
[ filter ________ ]                                   [+ Add]
Name            Type     Value                         
slot1.title     string   Kuma Kuma Kuma Bear EP 7      [Edit] [Delete] [Schedule change…]
slot1.name      string   Kuma Kuma Kuma Bear - S01E07  [Edit] [Delete] [Schedule change…]
counter         number   42                            [Edit] [Delete] [Schedule change…]
blob            other    java.util.HashMap@…  (ro)            [Delete]
```

- Edit inline or in a modal: name, type, value (textarea for json, validated before save).
- **Schedule change…** opens the "New trigger" form preset to job `SetVariables` with this variable's name in the
  job data.
- Manual refresh button plus refresh after any action. No live polling needed.

**Triggers**

```
Trigger            Job             Schedule                    Next fire (local)     State    
thu-lineup-1219    SetVariables    once 2024-12-19 09:00 PT    Thu 19 Dec 09:00      NORMAL  [Pause][Delete]
thu-intro          ShowIntro       cron 0 0 17 ? * THU (PT)    Thu 12 Dec 17:00      PAUSED  [Resume][Delete]
```

- Row expands to show description, job data, start/end, previous fire, misfire instruction.
- ERROR state shows a [Reset] action.
- Note: Quartz deletes a one-shot trigger once it has fired, so it disappears from this list; `COMPLETE` needs
  no special handling.
- **New trigger** form:
  - Trigger name and group (group defaults to `DEFAULT`).
  - Job: dropdown of existing jobs.
  - When: one of
    - *Once at* date+time
    - *Every day at* time
    - *Every week on* day(s) *at* time
    - *Cron* expression (free text)
  - Time zone: dropdown, default `America/Los_Angeles`.
  - Job data: key/value rows (add/remove).
  - Description (optional).
  - Once/day/week are translated by the frontend into existing schedule types: once → SIMPLE with
    `startAt` and no repeat; daily/weekly → CRON in the chosen time zone. *(My call: CRON is the simplest exact
    representation of "weekly on Thu at 17:00 PT" including DST.)*
- Times are shown in the browser's local time with the trigger's time zone noted where it has one.
- **Same-minute warning (decided by the user):** firing order between a variable change and another trigger due at
  the same time is *not* guaranteed. Instead, when creating or editing a trigger on `SetVariables`, the form warns
  if its next fire time is within 60 seconds of the next fire time of any other trigger (and vice versa when
  creating a non-`SetVariables` trigger). Warning only; saving is still allowed. The UI hint suggests scheduling
  lineup changes well ahead (e.g. the morning of the show).
- **Recent firings** panel below the trigger list (or its own sub-tab, builder's choice): newest first, columns
  time, trigger, job, outcome (FIRED / MISFIRED / completion code), result or error. Manual refresh.

**Jobs**

```
Job              Class                Job data         Running
SetVariables     SetVariablesJob      –                 
ChatSend         ChatSendJob          –                  
Chat.Message     ScriptJob            –                yes   [Run now][Pause][Resume][Interrupt][Delete]
```

- Run now: optional key/value job data.
- Interrupt is shown only for jobs whose class implements `InterruptableJob` (today only `ProcessJob`).
  Making script execution interruptible is out of scope. *(My call.)*
- **New script job**: pick a saved script (group/name); creates a durable `ScriptJob` with that key.
- **New job** (advanced): class name, key, description, durable, job data. For built-in job classes offer a
  dropdown of the known classes in `scheduling/jobs/`.
- Deleting a built-in job created by `setup()` asks for confirmation (it is re-created at next start anyway).

**Script**

- Adds a group/name field, **Save**, **Load** (dropdown of saved scripts), **Delete**.
- Execute keeps today's behaviour.
- Ctrl/Cmd-S saves.

### Error handling

- All failures surface through the existing `showResult` alert bar in `Dashboard.vue`.
- Server handlers use existing `handleFailure` pattern; validation via `Validate.*`.

### Testing

- Unit tests (JUnit, existing setup) for: `SetVariablesJob` behaviour against a `StateStore` on a temp SQLite
  file; the variable type mapping (list/set round trip for each type); `TriggerEntry` extension mapping for each
  trigger type.
- Unit test that two `SetVariables` changes to the same variable, both missed while the scheduler was stopped,
  are applied one at a time in scheduled order on start (later value wins).
- Manual verification on a locally running server: create a variable, schedule a change one minute out, watch it
  change; create a weekly cron trigger and confirm its next fire time is correct in PT; save/load/schedule a
  script.

## Left to the builder

- Exact component split and file names under `src/main/javascript/dashboard/`.
- Whether the new handlers live under `handler/quartz/` or new packages (`handler/state/`, `handler/script/`).
- Vuex store vs. component-local state for the lists.
- Table/visual details within bootstrap-vue.
