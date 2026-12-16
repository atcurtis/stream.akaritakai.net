# Stream Status: steady rows and server stats Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Stream Status keeps a fixed set of rows, and adds six rows of JVM stats sent over a new stream that needs the API key.

**Architecture:**
- **Server:** `POST /server/status` checks the key, then writes one JSON line of stats straight away and every 5 s, from a Vert.x periodic timer that's cancelled when the client goes away. It mirrors `POST /quartz/events` (`SchedulerEventsHandler`).
- **Client:** a `followServerStatus` helper, modelled on `scheduling/events.js`, feeds the latest sample into StreamStatus.vue.

**Tech Stack:** Java 25, Vert.x 5, Jackson, Lombok, JUnit 4 (`@Category(UnitTests.class)`); Vue 2, `node:test`.

**Spec:** `docs/superpowers/specs/2026-12-13-stream-status-server-stats-design.md`

## Global Constraints

- **Version:** pom.xml's top-level version is 0.8.6, a patch at the user's direction. It's already bumped in the working tree.
- **Sources:** stats come only from the standard management beans (`ManagementFactory`). Don't touch the Micrometer/JMX setup in Main.
- **Admin only:** nothing goes on the public stream websocket, and the stats need the API key.
- **No `v-if` in StreamStatus.vue's table.** A row with no data shows an empty value.
- **Work location:** the worktree `/tmp/claude-1000/s/127346421513/scratchpad/nick-wt`, on branch `fix/stream-status-rows`. Never git add anything under `server/`.
- **Build commands:**
  - `JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 mvn -o ...`;
  - frontend tests: `PATH=$PWD/node:$PATH npm test`.
- **Commits** end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

1. **A client that disconnects** must stop the timer. Sampling forever after a dashboard tab closes is a leak. Task 2's `stopsSamplingWhenTheClientGoesAway` covers it.
2. **A wrong key** gets 401 and starts no timer (Task 2, `refusesAWrongKey`).
3. **No heap limit:** when `heapMax` is -1, Heap Memory shows no percentage, rather than "NaN%" or a negative number (Task 3, `heapWithoutALimitHasNoPercentage`).
4. **A dev build** has no implementation version (null), so Server Version shows empty, not "null" (Task 3, `describeStatsLeavesMissingValuesEmpty`).
5. **A dropped stream** empties the rows until it reconnects, rather than freezing stale numbers (Task 3, `emptiesOnDropAndRefillsAfterReconnecting`). A JSON line split across chunks still parses (Task 3, `aLineSplitAcrossChunksStillParses`).

---

### Task 1: Commit the steady-rows fix

The working tree already holds this change, checked in the browser: StreamStatus.vue loses its three `v-if`s and gains `mediaNameDescription`, and pom.xml goes to 0.8.6.

**Files:**
- Modify: `src/main/javascript/dashboard/StreamStatus.vue` (already done)
- Modify: `pom.xml` (already done)

- [ ] **Step 1: Check the diff is only that**

Run: `git diff --stat`
Expected: `pom.xml | 2 +-` and `src/main/javascript/dashboard/StreamStatus.vue | 13 +++++++++----`. `grep -c v-if src/main/javascript/dashboard/StreamStatus.vue` prints `0`.

- [ ] **Step 2: Commit**

```bash
git commit -m "Keep every Stream Status row in place, empty when there's no data" -- pom.xml src/main/javascript/dashboard/StreamStatus.vue
```

### Task 2: Server stats and the `/server/status` stream

**Files:**
- Create: `src/main/java/net/akaritakai/stream/models/info/ServerStats.java`
- Create: `src/main/java/net/akaritakai/stream/models/info/ServerStatusRequest.java`
- Create: `src/main/java/net/akaritakai/stream/handler/info/ServerStatusHandler.java`
- Modify: `src/main/java/net/akaritakai/stream/Main.java`, beside `/log/fetch`
- Test: `src/test/java/net/akaritakai/stream/models/info/ServerStatsTest.java`
- Test: `src/test/java/net/akaritakai/stream/handler/info/ServerStatusHandlerTest.java`

**Interfaces:**
- Produces, `ServerStats`:
  - `public record ServerStats(long heapUsed, long heapMax, long nonHeapUsed, int threads, long gcCount, long gcTimeMs, long uptimeMs, String version)`;
  - `public static ServerStats sample(String version)`;
  - `static long sumNonNegative(LongStream values)`.
- Produces, `ServerStatusRequest`: a Lombok `@Value @Builder @JsonDeserialize(builder=…)` class with a single `String key`, shaped like `SchedulerEventsRequest`.
- Produces, the handler: `public ServerStatusHandler(Vertx vertx, CheckAuth auth, Supplier<ServerStats> sampler, long periodMs)`, extending `AbstractHandler<ServerStatusRequest>`.
- Produces, the wire format: `application/x-ndjson`, one line per sample, `{"heapUsed":…,"heapMax":…,"nonHeapUsed":…,"threads":…,"gcCount":…,"gcTimeMs":…,"uptimeMs":…,"version":…}\n`. Task 3 consumes these exact field names.

- [ ] **Step 1: Write ServerStatsTest (failing)**

```java
@Category(UnitTests.class)
public class ServerStatsTest {
    @Test public void sampleReadsTheRunningJvm() {
        ServerStats s = ServerStats.sample("1.2.3");
        assertTrue(s.heapUsed() > 0);
        assertTrue(s.heapMax() == -1 || s.heapMax() >= s.heapUsed());
        assertTrue(s.nonHeapUsed() > 0);
        assertTrue(s.threads() > 0);
        assertTrue(s.gcCount() >= 0 && s.gcTimeMs() >= 0);
        assertTrue(s.uptimeMs() > 0);
        assertEquals("1.2.3", s.version());
    }
    @Test public void sumNonNegativeSkipsUnavailableValues() {
        assertEquals(7, ServerStats.sumNonNegative(LongStream.of(3, -1, 4)));
        assertEquals(0, ServerStats.sumNonNegative(LongStream.of(-1)));
    }
    @Test public void serializesToTheWireFieldNames() throws Exception {
        JsonNode json = new ObjectMapper().readTree(new ObjectMapper()
                .writeValueAsString(new ServerStats(1, -1, 2, 3, 4, 5, 6, null)));
        assertEquals(Set.of("heapUsed", "heapMax", "nonHeapUsed", "threads", "gcCount", "gcTimeMs",
                "uptimeMs", "version"), Sets.newHashSet(json.fieldNames()));
        assertEquals(-1, json.get("heapMax").asLong());
        assertTrue(json.get("version").isNull());
    }
}
```

(Use `java.util.HashSet` plus an iterator loop if Guava's `Sets` isn't on the test classpath.)

- [ ] **Step 2: Run it and see it fail**

Run: `mvn -o -q test -Dtest=ServerStatsTest`
Expected: compilation failure, "cannot find symbol ServerStats".

- [ ] **Step 3: Implement ServerStats**

Read from:
- `ManagementFactory.getMemoryMXBean()`: heap used and max, and non-heap used;
- `getThreadMXBean().getThreadCount()`;
- `getGarbageCollectorMXBeans()`: count and time, each through `sumNonNegative`;
- `getRuntimeMXBean().getUptime()`.

- [ ] **Step 4: Run it and see it pass**

Run: `mvn -o -q test -Dtest=ServerStatsTest`
Expected: 3 tests pass.

- [ ] **Step 5: Write ServerStatusHandlerTest (failing)**

Copy `SchedulerEventsHandlerTest`'s setup:
- a router at `/server/status` with `BodyHandler.create()`, then `new ServerStatusHandler(vertx, request -> "secret".equals(((ServerStatusRequest) request).getKey()), sampler, 50)`;
- `sampler` is a counting supplier: an `AtomicInteger samples`, returning `new ServerStats(1, -1, 2, 3, 4, 5, 6, "t")`;
- the same `post(key, body)` and `waitUntil` helpers.

Tests:
- `refusesAWrongKey`: status 401. After 300 ms, `samples.get() == 0`.
- `streamsASampleStraightAwayAndThenPeriodically`:
  - status 200;
  - `content-type` is `application/x-ndjson`;
  - `cache-control` is `no-store`;
  - wait until the body holds at least 3 `\n`-terminated lines;
  - each line parses with Jackson and has `threads == 3`.
- `stopsSamplingWhenTheClientGoesAway`:
  - wait for 2 samples, then `response.request().connection().close()`;
  - wait 200 ms and read `samples`, then wait 300 ms more and assert it hasn't changed.

- [ ] **Step 6: Run it and see it fail**

Run: `mvn -o -q test -Dtest=ServerStatusHandlerTest`
Expected: compilation failure, "cannot find symbol ServerStatusHandler".

- [ ] **Step 7: Implement ServerStatusHandler and register it**

- **Setup:** `validateRequest` matches `SchedulerEventsHandler`'s. `handleAuthorized` sets status 200, chunked, `Content-Type: application/x-ndjson` and `Cache-Control: no-store`.
- **Sampling:** write one sample at once, then use `vertx.setPeriodic(periodMs, …)`. Each write is `OBJECT_MAPPER.writeValueAsString(sampler.get()) + "\n"`, and a failed write closes the stream.
- **Closing:** a `close` runnable, guarded by an `AtomicBoolean`, calls `vertx.cancelTimer(id)`. It runs from `closeHandler`, `exceptionHandler` and a write failure.
- **Logging:** log open and close at info, as `SchedulerEventsHandler` does.
- **In Main:** register `registerPostApiHandler("/server/status", new ServerStatusHandler(vertx, auth, () -> ServerStats.sample(version), 5000));` beside `/log/fetch`. `version` is Main's existing field.

- [ ] **Step 8: Run it and see it pass**

Run: `mvn -o -q test -Dtest='ServerStatusHandlerTest,ServerStatsTest'`
Expected: 6 tests pass.

- [ ] **Step 9: Commit**

```bash
git add src/main/java/net/akaritakai/stream/models/info/ServerStats.java src/main/java/net/akaritakai/stream/models/info/ServerStatusRequest.java src/main/java/net/akaritakai/stream/handler/info/ServerStatusHandler.java src/test/java/net/akaritakai/stream/models/info/ServerStatsTest.java src/test/java/net/akaritakai/stream/handler/info/ServerStatusHandlerTest.java src/main/java/net/akaritakai/stream/Main.java
git commit -m "Stream JVM stats to the dashboard over POST /server/status"
```

### Task 3: Client stream, formatting and the six rows

**Files:**
- Create: `src/main/javascript/dashboard/serverStatus.js`
- Modify: `src/main/javascript/dashboard/StreamStatus.vue`
- Test: `src/test/javascript/serverStatus.spec.js`

**Interfaces:**
- Consumes: the wire format from Task 2. `splitLines(buffer) -> {lines, rest}` from `./scheduling/events.js`.
- Produces:
  - `followServerStatus(store, onSample, {fetchImpl, retryMs = 2000} = {}) -> stop()`. It POSTs `{key: store.state.apiKey.apiKey}` to `/server/status` and calls `onSample(parsedObject)` for each line. It calls `onSample(null)` when the stream ends, fails or is refused, then reconnects after `retryMs`. `stop()` aborts and cancels any retry.
  - `formatBytes(n) -> string`: under 1024 → `"N B"`; otherwise KB, MB, GB or TB in powers of 1024, with one decimal below 10 (`"1.0 GB"`) and a rounded integer from 10 up (`"412 MB"`).
  - `describeStats(stats) -> {heap, nonHeap, threads, gc, uptime, version}`, all strings. Every value is `''` when `stats` is null, and `version` is `''` when it's null.
    - `heap`: `"412 MB used of 1.0 GB (40%)"`, or `"412 MB used"` when `heapMax` is -1. The percentage is rounded.
    - `gc`: `"12 collections, 210 ms total"`.
    - `uptime`: `"3d 4h 12m"`, leaving out leading zero units: `"4h 12m"`, `"12m"`, and `"0m"` under a minute.

- [ ] **Step 1: Write serverStatus.spec.js (failing)**

Reuse `events.spec.js`'s `fakeFetch` pattern; copy the helper into this file. Tests:
- `formatBytesUsesBinaryUnits`: `formatBytes(512)==='512 B'`, `formatBytes(96*2**20)==='96 MB'`, `formatBytes(2**30)==='1.0 GB'`, `formatBytes(412*2**20)==='412 MB'`.
- `describeStatsFormatsEachRow`: for `{heapUsed: 412*2**20, heapMax: 2**30, nonHeapUsed: 96*2**20, threads: 48, gcCount: 12, gcTimeMs: 210, uptimeMs: ((3*24+4)*60+12)*60000, version: '0.8.6'}`, expect:
  - heap `'412 MB used of 1.0 GB (40%)'`;
  - nonHeap `'96 MB'`;
  - threads `'48'`;
  - gc `'12 collections, 210 ms total'`;
  - uptime `'3d 4h 12m'`;
  - version `'0.8.6'`.
- `heapWithoutALimitHasNoPercentage`: with `heapMax: -1`, heap is `'412 MB used'`.
- `uptimeLeavesOutLeadingZeroUnits`: 252 min → `'4h 12m'`; 12 min → `'12m'`; 30 s → `'0m'`.
- `describeStatsLeavesMissingValuesEmpty`:
  - `describeStats(null)` gives all six `''`;
  - with `version: null`, version is `''`.
- `postsTheKeyAndPassesEachSample`:
  - the first call's URL is `'/server/status'`, and its body JSON's key is `'secret'`;
  - two lines in one chunk call `onSample` twice, with `threads` 1 then 2.
- `aLineSplitAcrossChunksStillParses`: chunks `'{"threads":'` and `'5}\n'` → one `onSample` with `threads === 5`.
- `emptiesOnDropAndRefillsAfterReconnecting`:
  - the first response sends one line and ends; the second sends one line;
  - with `retryMs: 10`, the `onSample` arguments are sample, `null`, sample, in that order.
- `stopAbortsAndDoesNotReconnect`: after `stop()`, wait 50 ms with `retryMs: 10`; `calls.length` is still 1.

- [ ] **Step 2: Run it and see it fail**

Run: `PATH=$PWD/node:$PATH node --test src/test/javascript/serverStatus.spec.js`
Expected: fails with "Cannot find module … serverStatus.js".

- [ ] **Step 3: Implement serverStatus.js**

Follow `followSchedulerEvents`'s structure (connect, read, retry, stop), parsing each line with `JSON.parse`. A line that doesn't parse is skipped. `onSample(null)` goes in the `.finally`, before scheduling the retry, and only when not stopped.

- [ ] **Step 4: Run it and see it pass**

Run: `PATH=$PWD/node:$PATH node --test src/test/javascript/serverStatus.spec.js`
Expected: 9 tests pass.

- [ ] **Step 5: Add the rows to StreamStatus.vue**

- **The rows:** six rows after Chat Status, with no `v-if`, in this order and with these labels: `Heap Memory`, `Non-heap`, `Threads`, `GC`, `Uptime`, `Server Version`. Each `<td>` shows `serverStats.heap`, `serverStats.nonHeap` and so on.
- **The data:** `data()` returns `{stats: null, stopStats: null}`. The computed `serverStats()` returns `describeStats(this.stats)`.
- **The stream:** `mounted()` sets `this.stopStats = followServerStatus(this.$store, sample => { this.stats = sample; })`. `beforeDestroy()` calls `this.stopStats()` when it's set.

- [ ] **Step 6: Run the full build and tests**

Run: `JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 mvn -o clean package > ../ss-full.log 2>&1; echo $?`, then `PATH=$PWD/node:$PATH npm test`
Expected:
- exit 0, with `Tests run: 281, Failures: 0, Errors: 0` (275 plus 6);
- npm reports `pass 67`, `fail 0` (58 plus 9).

- [ ] **Step 7: Check it in the browser**

- Run the built server from `/tmp/claude-1000/s/127346421513/scratchpad/smoke-ss` (`../nick-wt/target/appassembler/bin/xtreme -f config.json run`, port 18090), and open `http://127.0.0.1:18090/dashboard.html` with that config's key.
- Expected: Stream Status shows all eleven rows. The six new ones are filled in, and Uptime moves on after 5 s or more.
- A POST to `/server/status` with `{"key":"wrong"}` returns 401.
- Stop the server by its process id, checking that the process's cwd is smoke-ss.

- [ ] **Step 8: Commit**

```bash
git add src/main/javascript/dashboard/serverStatus.js src/test/javascript/serverStatus.spec.js src/main/javascript/dashboard/StreamStatus.vue
git commit -m "Show heap, threads, GC, uptime and version on Stream Status"
```
