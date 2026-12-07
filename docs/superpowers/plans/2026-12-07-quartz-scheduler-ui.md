# Quartz Scheduler UI Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the dashboard's Scheduling area usable: edit variables, schedule future variable changes, manage jobs, triggers and saved scripts, and see recent firings.

**Architecture:** Server side adds small `AbstractBlockingHandler` routes over the existing MBeans (`StateStore`, `ScriptManager`, `ScheduleManager`), a new durable `SetVariables` Quartz job, and extra columns on the trigger-history table. Testable logic is pulled into static helpers (value codec, trigger building, trigger-entry mapping) so it can be unit-tested without HTTP. Client side adds one Vue 2 component per sub-tab plus plain ES modules for request-building and validation, unit-tested with `node --test`.

**Tech Stack:** Java 17, Vert.x 5, Quartz 2.5.0 on SQLite (`SqlLiteJobStoreTX`), Lombok/Jackson models, JUnit 4.13 (Surefire runs only `@Category(UnitTests.class)`); Vue 2 + bootstrap-vue + vuex 3, Vite 7, axios, Node 24 (`./node/node`).

**Spec:** `docs/superpowers/specs/2026-12-07-quartz-scheduler-ui-design.md` (issue atcurtis/stream.akaritakai.net#241)

## Global Constraints

- Branch: `feature/241-quartz-scheduler-ui`. Build with `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64` (default JAVA_HOME is Java 11).
- Frontend stays Vue 2 / bootstrap-vue / vuex 3 / Vite 7. No Vue 3 APIs, no new UI frameworks.
- Every API route is `POST` with a JSON body containing `key` (API key), subclasses `AbstractBlockingHandler`, validates with `Validate.*`, fails via `handleFailure`.
- Quartz job data values are strings only (`useProperties=true`).
- Default time zone in the UI: `America/Los_Angeles`.
- `SetVariables` job: name `SetVariables`, group `DEFAULT`, durable, created in `ScheduleManager.setup()`. Sentinel value `__delete__` removes a variable.
- Same-minute warning window: 60 seconds.
- History list default limit: 100, newest first.
- Don't exclude netty modules; CI doesn't run the server, so Task 11's manual check is required.
- Each new JUnit test class is annotated `@Category(UnitTests.class)` or Surefire won't run it.

## Deviation from the spec (decided while planning)

The spec suggested FIRE_NOW / FIRE_ONCE_NOW misfire instructions. Those rewrite a missed trigger's fire time to "now", so two missed changes become simultaneous and their order is lost. This plan uses `MISFIRE_INSTRUCTION_IGNORE_MISFIRE_POLICY` for every `SetVariables` trigger instead. Quartz then fires missed triggers as soon as it can, keeping their original fire times, so acquisition is in scheduled order. `@DisallowConcurrentExecution` on the job makes them run one at a time. The user's decision (apply late, one at a time, in scheduled order) is unchanged. For recurring triggers this replays every missed occurrence, which is harmless for a variable setter. Task 3's test proves the order.

## Review Focus

1. **Server restarted with several missed changes to one variable**: the latest-scheduled value must end up stored. Test: Task 3 `missedChangesApplyInScheduledOrder`.
2. **One-shot trigger fires and Quartz deletes it**: the delete must succeed despite `HISTORY_TRIGGERS`' foreign key, and the history row must remain. Test: Task 5 `historySurvivesOneShotTriggerDeletion`.
3. **Variable stored by a script as a non-editable type** (e.g. a Java `HashMap`): listing must not fail, and the row is read-only. Test: Task 2 `describeOtherTypeIsReadOnly`.
4. **Weekly trigger around a DST change**: the "every week on Thu at 17:00" form must produce a cron trigger in the chosen zone, not a fixed UTC offset. Test: Task 6 `weeklyBecomesCronInZone`.
5. **Invalid JSON or number typed into the Variables editor**: rejected client-side before the request, and server-side with an error message, never stored as a broken value. Tests: Task 2 `encodeRejectsBadJson`, `encodeRejectsBadNumber`; Task 6 `validateVariableRejectsBadJson`.

---

## File Structure

**Server** (`src/main/java/net/akaritakai/stream/`)
- `scheduling/StateStoreMBean.java`: add `KEY` scheduler attribute.
- `scheduling/VariableCodec.java` *(new)*: type mapping between stored objects and `{type, value, editable}`.
- `models/quartz/VariableEntry.java` *(new)*: `{name, type, value, editable}`.
- `models/quartz/request/{StateListRequest,StateSetRequest,StateDeleteRequest}.java` *(new)*.
- `models/quartz/response/StateListResponse.java` *(new)*.
- `handler/state/{StateListHandler,StateSetHandler,StateDeleteHandler}.java` *(new)*.
- `scheduling/jobs/SetVariablesJob.java` *(new)*.
- `scheduling/ScheduleManager.java`: `createFactory(String jdbcUrl, String schedulerName, boolean jmxExport)` overload; `setup()` adds `SetVariables`; `start()` sets `StateStoreMBean.KEY`; `register()` adds routes; static `triggerEntry(Trigger, TriggerState)`; new MBean methods.
- `scheduling/ScheduleManagerMBean.java`: `pauseTrigger`, `resumeTrigger`, `unscheduleJob`, `resumeJobs`, `getHistory`.
- `models/quartz/TriggerEntry.java`: new fields.
- `models/quartz/JobEntry.java`: `interruptible` field.
- `models/quartz/HistoryEntry.java` *(new)*, `models/quartz/request/HistoryRequest.java` *(new)*, `models/quartz/response/HistoryResponse.java` *(new)*.
- `models/quartz/request/{ResumeTriggerRequest,DeleteTriggerRequest,ResumeJobRequest}.java` *(new; `PauseTriggerRequest` exists)*.
- `handler/quartz/{PauseTriggerHandler,ResumeTriggerHandler,DeleteTriggerHandler,ResumeJobHandler,HistoryHandler}.java` *(new)*.
- `handler/quartz/CreateTriggerHandler.java`: extract static `buildTrigger(CreateTriggerRequest)`; one-shot SIMPLE.
- `scheduling/PersistentTriggerHistoryPlugin.java`: columns `JOB_NAME`, `JOB_GROUP`, `ERROR`; `JobListener`; FK removal.
- `script/ScriptManager.java`, `script/ScriptManagerMBean.java`: fix `getAllTaskNames`; add `deleteTask`.
- `models/quartz/request/{ScriptListRequest,ScriptLoadRequest,ScriptSaveRequest,ScriptDeleteRequest}.java`, `models/quartz/response/ScriptListResponse.java` *(new)*.
- `handler/script/{ScriptListHandler,ScriptLoadHandler,ScriptSaveHandler,ScriptDeleteHandler}.java` *(new)*.

**Server tests** (`src/test/java/net/akaritakai/stream/`)
- `scheduling/TestDatabase.java` *(new helper)*: one JVM-wide scheduler on a temp SQLite file.
- `scheduling/VariableCodecTest.java`, `scheduling/SetVariablesJobTest.java`, `scheduling/TriggerEntryMappingTest.java`, `scheduling/TriggerHistoryTest.java`, `script/ScriptStoreTest.java`, `handler/quartz/BuildTriggerTest.java` *(new)*.

**Client** (`src/main/javascript/dashboard/`)
- `scheduling/api.js` *(new)*: `post(path, body)` adds `key`.
- `scheduling/schedule.js` *(new)*: form → `CreateTriggerRequest`; describe schedule; same-minute check.
- `scheduling/variables.js` *(new)*: validate/parse variable input.
- `QuartzVariables.vue`, `QuartzTriggers.vue`, `QuartzTriggerForm.vue`, `QuartzHistory.vue`, `QuartzJobs.vue` *(new)*.
- `Scripting.vue`, `Dashboard.vue`: modified.

**Client tests**
- `src/test/javascript/schedule.spec.js`, `src/test/javascript/variables.spec.js` *(new)*.
- `package.json`: `"test"` becomes `node --test 'src/test/javascript/**/*.spec.js' && web-test-runner src/*/javascript/**/*.test.js --node-resolve`. The `.spec.js` suffix keeps the browser runner from loading `node:test` files.

---

### Task 1: Test database helper and saved-script store

**Files:**
- Modify: `scheduling/ScheduleManager.java` (`createFactory`)
- Create: `src/test/java/net/akaritakai/stream/scheduling/TestDatabase.java`
- Modify: `script/ScriptManager.java:254-266`, `script/ScriptManagerMBean.java`
- Create: script request/response models and `handler/script/*Handler.java`
- Modify: `scheduling/ScheduleManager.register` (or a new `ScriptManager.register` called beside it from `Main.java`; follow whichever matches `ScheduleManager.register`'s call site)
- Test: `src/test/java/net/akaritakai/stream/script/ScriptStoreTest.java`

**Interfaces:**
- Produces: `ScheduleManager.createFactory(String jdbcUrl, String schedulerName, boolean jmxExport)`. The no-arg `createFactory()` delegates with `(JDBC_URL, "QuartzScheduler", true)`; sets `org.quartz.scheduler.instanceName`.
- Produces: `TestDatabase.scheduler(): Scheduler`. Lazily creates one scheduler for the whole JVM on `jdbc:sqlite:<temp file>`, `jmxExport=false`, not started. Callers start it if they need firing. Tests must use unique job, trigger and variable names, because the database is shared.
- Produces: `ScriptManagerMBean.deleteTask(String name, String group): boolean`.
- Produces routes: `/script/list` → `{scripts:[{group,name}]}`; `/script/load {group,name}` → `{group,name,code}` (404-style failure if missing); `/script/save {group,name,code}` → `OK`; `/script/delete {group,name}` → `OK`.

- [ ] **Step 1: Write failing test `ScriptStoreTest`**

```java
@Category(UnitTests.class)
public class ScriptStoreTest {
    @BeforeClass public static void db() throws Exception { TestDatabase.scheduler(); }

    @Test public void namesAreScriptNamesNotGroup() throws Exception {
        ScriptManager sm = new ScriptManager((ScriptEngine) null); // store methods don't touch the engine
        sm.saveTask(TaskEntry.builder().group("g1").name("a").code("1").build());
        sm.saveTask(TaskEntry.builder().group("g1").name("b").code("2").build());
        assertEquals(Set.of("a", "b"), sm.getAllTaskNames("g1"));
    }

    @Test public void deleteRemovesScript() throws Exception {
        ScriptManager sm = new ScriptManager((ScriptEngine) null);
        sm.saveTask(TaskEntry.builder().group("g2").name("x").code("1").build());
        assertTrue(sm.deleteTask("x", "g2"));
        assertThrows(NoSuchElementException.class, () -> sm.loadTask("x", "g2"));
        assertFalse(sm.deleteTask("x", "g2"));
    }
}
```
(`loadTask` keeps throwing `NoSuchElementException` for a missing script; `/script/load` turns that into a failure response.)

- [ ] **Step 2: Run, expect failure** (`getAllTaskNames` returns `{"g1"}`; `deleteTask` missing)

Run: `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 mvn -q -Dtest=ScriptStoreTest -Dskip.npm -Dskip.installnodenpm test`. If those skip flags don't apply to this pom's frontend plugin, drop them.

- [ ] **Step 3: Implement** the `createFactory` overload, `TestDatabase`, the `SCRIPT_NAME` fix, `deleteTask` (`DELETE FROM SCRIPT_STORE WHERE SCRIPT_GROUP=? AND SCRIPT_NAME=?`), and the four script handlers and models, following `JobsHandler`/`CreateJobHandler`. `/script/list` iterates `getAllTaskGroups()` × `getAllTaskNames(group)`.

- [ ] **Step 4: Run test, expect PASS**

- [ ] **Step 5: Commit** `git commit -m "Add saved-script API and fix script name listing (#241)"`

---

### Task 2: Variables API

**Files:**
- Create: `scheduling/VariableCodec.java`, `models/quartz/VariableEntry.java`, state request/response models, `handler/state/*Handler.java`
- Modify: route registration (same place as Task 1)
- Test: `src/test/java/net/akaritakai/stream/scheduling/VariableCodecTest.java`

**Interfaces:**
- Produces: `VariableCodec.describe(String name, Object value): VariableEntry`.
  - `String`: type `json` if its trimmed text starts with `{` or `[` and parses as JSON, else `string`.
  - `Long`/`Integer`/`Double`/`Float`/`BigDecimal`: `number`.
  - `Boolean`: `boolean`.
  - Anything else: `other`, `String.valueOf(value)`, `editable=false`. `null` is `string` with value `""`.
- Produces: `VariableCodec.encode(String type, String text): Object` → `String` | `Long` (integral) | `Double` | `Boolean` | `String` (json, validated). Throws `IllegalArgumentException` on a bad number, a boolean other than `true`/`false`, bad JSON, or an unknown type (including `other`).
- Produces routes:
  - `/state/list` → `{variables:[VariableEntry...]}`, sorted by name.
  - `/state/set {name,type,value}` → `OK`.
  - `/state/delete {name}` → `OK`.
  - Handlers use `Utils.beanProxy(stateStoreName, StateStoreMBean.class)`.

- [ ] **Step 1: Write failing `VariableCodecTest`.** It covers these cases:
  - `encodeNumberIntegral` (`"42"` → `42L`).
  - `encodeNumberDecimal` (`"1.5"` → `1.5d`).
  - `encodeBoolean`.
  - `encodeJsonKeepsText` (`"{\"a\":1}"` → the same `String`).
  - `encodeRejectsBadJson` (`"{a:"`).
  - `encodeRejectsBadNumber` (`"4x"`).
  - `encodeRejectsOther`.
  - `describeString`, `describeJsonString`, `describeLong`, `describeBoolean`.
  - `describeOtherTypeIsReadOnly` (`new HashMap<>(Map.of("a",1))` → type `other`, `editable=false`, value non-null).
  - `roundTripEachType`: `describe(encode(t,v)).getType() == t` for `string`, `number`, `boolean` and `json`.
- [ ] **Step 2: Run, expect compile failure**
- [ ] **Step 3: Implement** `VariableCodec`, the models and the three handlers.
- [ ] **Step 4: Run, expect PASS**
- [ ] **Step 5: Commit** `"Add variables API with typed values (#241)"`

---

### Task 3: SetVariables job with ordered misfire recovery

**Files:**
- Create: `scheduling/jobs/SetVariablesJob.java`
- Modify: `scheduling/StateStoreMBean.java`, `scheduling/ScheduleManager.java` (`setup`, `start`)
- Test: `src/test/java/net/akaritakai/stream/scheduling/SetVariablesJobTest.java`

**Interfaces:**
- Produces: `StateStoreMBean.KEY = SchedulerAttribute.instanceOf(StateStoreMBean.class.getName(), ObjectName.class)`. `ScheduleManager.start` sets it to `stateStoreName`.
- Produces: `SetVariablesJob`, annotated `@DisallowConcurrentExecution`, extends `AbstractJob`.
  - Gets the state store with `Utils.beanProxy(Utils.get(context.getScheduler(), StateStoreMBean.KEY), StateStoreMBean.class)`.
  - Applies `SetVariablesJob.apply(Map<String,Object> state, Map<String,?> data)`: a value equal to `"__delete__"` removes the variable; anything else is a `put` of `String.valueOf(value)`.
- Produces: job `SetVariables` (group `DEFAULT`), durable, added in `setup()` when missing.
- Consumes: `TestDatabase.scheduler()` (Task 1).

- [ ] **Step 1: Write failing tests**

```java
@Category(UnitTests.class)
public class SetVariablesJobTest {
    @Test public void applyPutsAndDeletes() {
        Map<String,Object> state = new HashMap<>(Map.of("gone", "x"));
        SetVariablesJob.apply(state, Map.of("slot1.title", "Kuma EP 7", "gone", "__delete__"));
        assertEquals(Map.of("slot1.title", "Kuma EP 7"), state);
    }

    @Test public void missedChangesApplyInScheduledOrder() throws Exception {
        // Register an in-memory StateStoreMBean (StandardMBean over a ConcurrentHashMap-backed
        // AbstractMap implementing StateStoreMBean) under a test ObjectName; set StateStoreMBean.KEY to it.
        // Add durable job SetVariables-test (class SetVariablesJob) on TestDatabase.scheduler(), still in standby.
        // Schedule three one-shot SIMPLE triggers on it, all with IGNORE_MISFIRE_POLICY:
        //   t1 startAt now-5min data {order.v: "1"}, t2 now-4min {order.v: "2"}, t3 now-3min {order.v: "3"}
        // Also record every applied value: a test JobListener appends context.getMergedJobDataMap().get("order.v")
        // to a synchronized list in jobWasExecuted.
        // Start the scheduler; wait (poll, up to 10 s) until the list has 3 entries.
        assertEquals(List.of("1", "2", "3"), applied);
        assertEquals("3", testState.get("order.v"));
    }
}
```

- [ ] **Step 2: Run, expect compile failure**
- [ ] **Step 3: Implement** `SetVariablesJob`, `KEY`, and the `setup()`/`start()` changes.
- [ ] **Step 4: Run, expect PASS.** If the order assertion fails, don't loosen it. Report it, because the plan's misfire reasoning would be wrong.
- [ ] **Step 5: Commit** `"Add SetVariables job with ordered recovery of missed changes (#241)"`

---

### Task 4: Trigger and job management API

**Files:**
- Modify: `models/quartz/TriggerEntry.java`, `models/quartz/JobEntry.java`, `scheduling/ScheduleManager.java`, `scheduling/ScheduleManagerMBean.java`, `handler/quartz/CreateTriggerHandler.java`
- Create: `ResumeTriggerRequest`, `DeleteTriggerRequest`, `ResumeJobRequest`, and the `PauseTrigger`/`ResumeTrigger`/`DeleteTrigger`/`ResumeJob` handlers
- Test: `scheduling/TriggerEntryMappingTest.java`, `handler/quartz/BuildTriggerTest.java`

**Interfaces:**
- Produces `TriggerEntry` new fields:
  - `String state`: the `Trigger.TriggerState` name.
  - `String scheduleType`: `SIMPLE` | `CALENDAR` | `CRON` | `OTHER`.
  - `String cronExpression`, `String timeZone` (zone id).
  - `Long repeatInterval` (ms).
  - `Integer repeatCount`, `Integer timesTriggered`.
  - `Integer repeatIntervalValue`, `String repeatIntervalUnit` (calendar-interval triggers).
  - Fields that don't apply are null.
- Produces: `static TriggerEntry ScheduleManager.triggerEntry(Trigger t, Trigger.TriggerState s)`. `getTrigger` uses it with `_scheduler.getTriggerState(key)`.
- Produces: `JobEntry.interruptible` (`InterruptableJob.class.isAssignableFrom(jobClass)`).
- Produces MBean methods:
  - `pauseTrigger(KeyEntry)`, `resumeTrigger(KeyEntry)`.
  - `unscheduleJob(KeyEntry): boolean`.
  - `resumeJobs(Set<KeyEntry>)`.
- Produces routes:
  - `/quartz/trigger/pause {triggerKey}`, `/quartz/trigger/resume {triggerKey}`, `/quartz/trigger/delete {triggerKey}`.
  - `/quartz/job/resume {jobKeys}`, mirroring `PauseJobRequest`'s field names.
- Produces: `static Trigger CreateTriggerHandler.buildTrigger(CreateTriggerRequest)`. Behaviour is unchanged except: SIMPLE with null `interval` → `SimpleScheduleBuilder.simpleSchedule()` with repeat count 0 (fire once at `startAt`); a SIMPLE with an interval and null/0 `repeatCount` keeps today's "forever".

- [ ] **Step 1: Write failing tests**
  - `TriggerEntryMappingTest`:
    - `cronTriggerMapsExpressionAndZone`: cron `0 0 17 ? * THU` in `America/Los_Angeles`, state `PAUSED` → those fields, `scheduleType=CRON`.
    - `simpleTriggerMapsRepeat`.
    - `calendarIntervalMapsUnit`.
  - `BuildTriggerTest`:
    - `simpleWithoutIntervalFiresOnce`: `buildTrigger(...)` is a `SimpleTrigger` with `getRepeatCount()==0`, `getStartTime()` = `startAt`, `mayFireAgain()` false after one `triggered(null)`.
    - `simpleWithIntervalAndNoCountRepeatsForever`: `REPEAT_INDEFINITELY`.
    - `ignoreMisfirePolicyIsKept`: `misfireInstruction=-1` → `getMisfireInstruction()==-1`.
- [ ] **Step 2: Run, expect failure**
- [ ] **Step 3: Implement**
- [ ] **Step 4: Run, expect PASS**
- [ ] **Step 5: Commit** `"Add trigger pause/resume/delete, job resume, one-shot triggers (#241)"`

---

### Task 5: Trigger history with job and error

**Files:**
- Modify: `scheduling/PersistentTriggerHistoryPlugin.java`, `scheduling/ScheduleManager.java`, `scheduling/ScheduleManagerMBean.java`
- Create: `HistoryEntry`, `HistoryRequest`, `HistoryResponse`, `handler/quartz/HistoryHandler.java`
- Test: `scheduling/TriggerHistoryTest.java`

**Interfaces:**
- Produces: `HISTORY_TRIGGERS` gains nullable `JOB_NAME`, `JOB_GROUP` and `ERROR` columns. They're added in `initialize` with `ALTER TABLE … ADD COLUMN` when `PRAGMA table_info` lacks them.
  - If the table still has its `FOREIGN KEY` to `QRTZ_TRIGGERS`, recreate it without the key, copying the rows: create `HISTORY_TRIGGERS_NEW`, `INSERT … SELECT`, drop, rename, recreate `IDX_HISTORY_TRIGGER`. Check with `PRAGMA foreign_key_list(HISTORY_TRIGGERS)`.
- Produces: the plugin also implements `JobListener` (name e.g. `persistentTriggerHistory`), registered with `EverythingMatcher.allJobs()`.
  - `triggerFired`/`triggerComplete`/`triggerMisfired` write `JOB_NAME`/`JOB_GROUP` from `trigger.getJobKey()`.
  - `jobWasExecuted` with a non-null exception updates the row for that `INSTANCE_ID` and `REASON='FIRED'`, setting `ERROR` to the exception message (root cause message if the top one is null).
- Produces: `ScheduleManagerMBean.getHistory(int limit): List<HistoryEntry>`, where `HistoryEntry` has `{Instant time, KeyEntry trigger, KeyEntry job, String reason, String result, String error}`, newest first.
- Produces route: `/quartz/history {limit?}` → `{events:[...]}`. Default limit 100.

- [ ] **Step 1: Write failing tests**
  - `historySurvivesOneShotTriggerDeletion`:
    - Start `TestDatabase.scheduler()`. Add a durable job of a trivial test `Job` class, and schedule a one-shot SIMPLE trigger `hist-once` now+200 ms.
    - Wait (poll up to 10 s) until `scheduler.getTrigger(hist-once)` is `null`.
    - `getHistory(100)` contains a `FIRED` row and a completion row for `hist-once`, both with `job` = that job key.
  - `jobFailureIsRecorded`: a job that throws `new JobExecutionException("boom")` → the `FIRED` row for that trigger has `error` `"boom"`.
  - (Implement `getHistory` as a static `PersistentTriggerHistoryPlugin.readHistory(Connection, int)` so the test can call it on `DBConnectionManager.getInstance().getConnection("myDS")`.)
- [ ] **Step 2: Run, expect failure**
- [ ] **Step 3: Implement**
- [ ] **Step 4: Run, expect PASS**, plus the whole suite: `mvn -q test`
- [ ] **Step 5: Commit** `"Record job and error in trigger history and expose it (#241)"`

---

### Task 6: Client helpers and node tests

**Files:**
- Create: `src/main/javascript/dashboard/scheduling/{api.js,schedule.js,variables.js}`
- Create: `src/test/javascript/{schedule.spec.js,variables.spec.js}`
- Modify: `package.json` `"test"` script (see File Structure)

**Interfaces:**
- `api.js`: `export function post(store, path, body = {})` → `axios.post(path, {key: store.state.apiKey.apiKey, ...body})`, resolving to `response.data`.
- `schedule.js`:
  - `export function toCreateTriggerRequest(form)`. The `form` fields are:
    - `name`, `group` (default `'DEFAULT'`), `job` (`{name, group}`), `description`.
    - `when` (`'once'` | `'daily'` | `'weekly'` | `'cron'`), `date` (`'YYYY-MM-DD'`), `time` (`'HH:MM'`), `days` (array of `'MON'`…`'SUN'`), `cron`.
    - `timeZone` (default `'America/Los_Angeles'`).
    - `data` (array of `{key, value}`).

    It returns a `CreateTriggerRequest` body, without `key`, with these fields:
    - `triggerKey`, `jobKey`, `description`, `priority: 5`.
    - `jobDataMap`: an object built from non-empty keys.
    - `schedule`, by `when`:
      - `once` → `{type:'SIMPLE'}`, with top-level `startAt` = epoch ms of `date`+`time` interpreted **in `timeZone`**.
      - `daily` → `{type:'CRON', cronExpression:'0 MM HH * * ?', timeZone}`.
      - `weekly` → `{type:'CRON', cronExpression:'0 MM HH ? * MON,THU', timeZone}`.
      - `cron` → `{type:'CRON', cronExpression: form.cron, timeZone}`.
    - If `job.name === 'SetVariables'`: `schedule.misfireInstruction = -1`.
  - `export function zonedToEpochMs(date, time, timeZone)` (uses `Intl.DateTimeFormat` offset lookup; no new dependency).
  - `export function describeSchedule(triggerEntry)`:
    - once → `"once <local datetime>"`.
    - cron → `"cron <expr> (<zone>)"`.
    - simple-repeating → `"every <n>s"`.
    - calendar → `"every <n> <unit>"`.
  - `export function nearbyTriggers(nextFireMs, triggers, excludeKey, windowMs = 60000)`: returns the triggers whose `nextFireTime` is within `windowMs` of `nextFireMs`, excluding `excludeKey`.
- `variables.js`: `export function validateVariable(type, text)` → `{ok: true}` | `{ok: false, message}`. Rules match the server's `VariableCodec.encode`.

- [ ] **Step 1: Write failing tests**, using `node:test` + `node:assert/strict`.
  - `schedule.spec.js`:
    - `onceUsesZoneForStartAt`: `zonedToEpochMs('2026-12-10','17:00','America/Los_Angeles') === Date.UTC(2026,11,11,1,0)`.
    - `onceAcrossDst`: `zonedToEpochMs('2026-07-09','17:00','America/Los_Angeles') === Date.UTC(2026,6,10,0,0)`.
    - `dailyBecomesCron`: `'0 30 9 * * ?'`.
    - `weeklyBecomesCronInZone`: days `['THU']`, `17:00` → `'0 0 17 ? * THU'`, `timeZone` `'America/Los_Angeles'`.
    - `setVariablesGetsIgnoreMisfire`: `-1` for SetVariables, absent otherwise.
    - `emptyDataKeysDropped`.
    - `nearbyFindsWithin60s`: 59 s apart → found; 61 s apart → not found; excludeKey respected.
  - `variables.spec.js`:
    - `validateVariableRejectsBadJson`.
    - `validateVariableRejectsBadNumber`.
    - `validateVariableAcceptsEachType`.
- [ ] **Step 2: Run `./node/node --test 'src/test/javascript/**/*.spec.js'`, expect failure**
- [ ] **Step 3: Implement**
- [ ] **Step 4: Run, expect PASS.** Then `./node/npm test` passes.
- [ ] **Step 5: Commit** `"Add scheduling client helpers with tests (#241)"`

---

### Task 7: Variables tab

**Files:**
- Create: `src/main/javascript/dashboard/QuartzVariables.vue`
- Modify: `Dashboard.vue` (mount it in the Variables sub-tab)

**Interfaces:**
- Consumes: `/state/list`, `/state/set`, `/state/delete` (Task 2); `post`, `validateVariable` (Task 6).
- Emits: `showResult({message, success})`, as `StreamControl` does. Emits `scheduleChange(name)`, which `Dashboard.vue` handles by switching to Triggers and opening the form with job `SetVariables` and data `[{key:name, value:''}]` (pass it via a prop or the trigger form's `prefill`).

- [ ] **Step 1: Build the component.**
  - Filter box, Refresh, Add.
  - `b-table` columns: name, type, value, and actions (Edit, Delete, Schedule change…).
  - Edit/Add modal: name (read-only when editing), type select (`string`, `number`, `boolean`, `json`), and value (a textarea for `json`).
  - `validateVariable` runs before the request; the server message shows on failure.
  - `other` rows: value shown read-only, only Delete offered.
  - Refresh after every action.
- [ ] **Step 2: `./node/npm run lint` and `./node/npm run build` pass**
- [ ] **Step 3: Commit** `"Add Variables tab (#241)"`

---

### Task 8: Triggers tab, trigger form, recent firings

**Files:**
- Create: `QuartzTriggers.vue`, `QuartzTriggerForm.vue`, `QuartzHistory.vue`
- Modify: `Dashboard.vue`

**Interfaces:**
- Consumes:
  - `/quartz/triggers`, `/quartz/jobs`, `/quartz/trigger/create|pause|resume|delete|reset`, `/quartz/history` (Tasks 4–5).
  - `toCreateTriggerRequest`, `describeSchedule`, `nearbyTriggers` (Task 6).
- `QuartzTriggerForm` props: `jobs` (list), `triggers` (list), `prefill` (optional `{job, data}`). It emits `created`.

- [ ] **Step 1: `QuartzTriggers`.**
  - `b-table` columns: trigger (group.name), job, `describeSchedule`, next fire (local), state, and actions.
  - Actions by state: Pause if `NORMAL`, Resume if `PAUSED`, Reset if `ERROR`, and Delete.
  - Rows expand to show description, job data, start/end, previous fire, and the misfire instruction.
  - New trigger button. `QuartzHistory` sits below the table.
- [ ] **Step 2: `QuartzTriggerForm`.**
  - Fields from Task 6's `form`. Days are checkboxes. Time zone is a select of `Intl.supportedValuesOf('timeZone')`, default LA. Job data is add/remove rows.
  - Same-minute warning:
    - **Next fire time:** for `once`, use the computed `startAt`; for cron forms, show no warning unless the server's create response `firstFireTime` comes back. The simplest acceptable approach is to warn after creation using `firstFireTime`.
    - **Check:** if `nearbyTriggers` returns any trigger, show a non-blocking `b-alert`. It names those triggers and suggests scheduling variable changes well ahead.
    - **When:** this applies when the job is `SetVariables`, or when any nearby trigger's job is `SetVariables`.
- [ ] **Step 3: `QuartzHistory`.**
  - Columns: time (local), trigger, job, reason, result or error. An error renders in red.
  - Refresh button. Limit 100.
- [ ] **Step 4: lint + build pass**
- [ ] **Step 5: Commit** `"Add Triggers tab with trigger form and recent firings (#241)"`

---

### Task 9: Jobs tab

**Files:**
- Create: `QuartzJobs.vue`
- Modify: `Dashboard.vue`

**Interfaces:**
- Consumes: `/quartz/jobs` (with `interruptible`), `/quartz/current`, `/quartz/job/trigger|pause|resume|interrupt|delete|create`, `/script/list`.

- [ ] **Step 1: Build the table.**
  - `b-table` columns: job (group.name), class (short name), description, job data, and running. A job is running if its key appears in `/quartz/current`.
  - Actions: Run now (opens a modal with key/value job data), Pause, Resume, Delete, and Interrupt.
  - Interrupt is shown only when `interruptible`.
  - Deleting a built-in job (`ChatEnable`, `ChatDisable`, `ChatSend`, `StreamPlay`, `StreamStop`, `SetVariables`) asks for confirmation and notes that it's re-created on restart.
- [ ] **Step 2: Build the creation forms.**
  - **New script job:** pick from `/script/list`, then `/quartz/job/create` with `jobKey` = the script's `{name, group}`, `jobClass` `net.akaritakai.stream.scheduling.jobs.ScriptJob`, and `durability: true`.
  - **New job (advanced):**
    - **Class:** a select of the built-in job classes in `scheduling/jobs/`, excluding the abstract ones.
    - **Fields:** key, description, durable, and job data.
- [ ] **Step 3: lint + build pass**
- [ ] **Step 4: Commit** `"Add Jobs tab (#241)"`

---

### Task 10: Script tab save/load/delete

**Files:**
- Modify: `src/main/javascript/dashboard/Scripting.vue`

**Interfaces:**
- Consumes: `/script/list|load|save|delete` (Task 1).

- [ ] **Step 1: Add the fields and buttons.**
  - **Fields:** group (default `DEFAULT`) and name.
  - **Load:** a `b-form-select` of the saved scripts.
  - **Buttons:** Save, Delete (confirm), and New (clears the editor and name).
  - **Ctrl/Cmd-S:** wire the existing `save` command's `exec` to save.
  - **Execute:** keeps today's behaviour, and uses the entered name, if there is one, instead of `no-name-N`.
- [ ] **Step 2: lint + build pass**
- [ ] **Step 3: Commit** `"Save, load and delete scripts from the Script tab (#241)"`

---

### Task 11: Wire-up and manual verification

**Files:**
- Modify: `Dashboard.vue`.
  - **Sub-tabs:** Status, Variables, Jobs, Triggers. Remove Calendars.
  - **Lazy imports:** add them for the new components, with distinct `webpackChunkName` values (also fix `Scripting`'s copy-pasted `serverLog` chunk name).

- [ ] **Step 1: Full build.** Run `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 mvn -B package`, expecting BUILD SUCCESS, with JUnit and node tests passing.
- [ ] **Step 2: Run the server locally** (same way as the README / previous smoke tests), then open `/dashboard.html` with the API key.
- [ ] **Step 3: Verify.**
  - **(a) Variables:** add a `string` var `smoke.v` = `a`. Edit it to `json` `{"x":1}`. Try saving bad JSON and see it rejected.
  - **(b) Schedule a change:** from the `smoke.v` row, use "Schedule change…": once, 2 minutes ahead, value `b`. Wait. Variables then shows `b`, the trigger has gone from Triggers, and Recent firings shows FIRED and completion rows with job `SetVariables`.
  - **(c) Weekly trigger:** create a weekly Thu 17:00 LA trigger on `ChatSend`. Its next fire shows the coming Thursday 17:00 Pacific, in local time. Pause it, resume it, then delete it.
  - **(d) Same-minute warning:** create two triggers 30 s apart, one on `SetVariables`. The warning appears.
  - **(e) Scripts:** save a script `smoke`/`DEFAULT` that runs `state.put("smoke.s", "ok")`. Create a script job from it, run it now from Jobs, and check Variables shows `smoke.s`.
  - **(f) Clean up:** delete the `smoke.*` variables, the smoke script and its job.
- [ ] **Step 4: Commit** `"Wire scheduling sub-tabs into the dashboard (#241)"`
