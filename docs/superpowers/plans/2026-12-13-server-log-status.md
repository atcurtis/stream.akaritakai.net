# Server Log: quiet connections and a status line Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** the Server Log tab stops showing "Start" and "log listener from" on every connection, and shows a status line for the connection instead.

**Architecture:**
- **Server:** `LogFetchHandler` sends its headers with `writeHead()` instead of writing "Start", and logs the listener line at debug.
- **Client:** a `followServerLog` helper, like `serverStatus.js`, reports text and connection state to ServerLog.vue, which shows a status line.

**Tech Stack:** Java 25, Vert.x 5.2.4, Logback, JUnit 4; Vue 2 with bootstrap-vue, `node:test`.

**Spec:** `docs/superpowers/specs/2026-12-13-server-log-status-design.md`

## Global Constraints

- **Version:** pom.xml's top-level version goes from 0.8.6 to 0.8.7 (a patch).
- **Status text, exactly:**
  - `Connecting…` on the first attempt;
  - `Connected`;
  - `Reconnecting…`;
  - `Refused: check the API key`.
- **Work location:** the worktree `/tmp/claude-1000/s/127346421513/scratchpad/nick-wt`, on branch `fix/server-log-status`. Never git add anything under `server/`.
- **Build commands:** `JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 mvn -o ...`; frontend tests with `PATH=$PWD/node:$PATH npm test`.
- **Commits** end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

1. **A refused key** must not leak "Unauthorized" into the log, and must keep retrying in case the key is fixed (Task 2, `refusedShowsRefusedAndKeepsTheReplyOutOfTheLog`).
2. **A clean end** waits `retryMs` before reconnecting, with no hot loop (Task 2, `reconnectsAfterRetryMsWhenTheStreamEnds`).
3. **Headers arrive without any log output**, so the state reads Connected on a quiet server (Task 1, `answersBeforeAnyLogOutput`).
4. **A multi-byte character split across chunks** decodes intact. The `TextDecoder` is used with `stream: true` (Task 2, `aCharacterSplitAcrossChunksDecodes`).
5. **Leaving the tab** stops the stream with no reconnect (Task 2, `stopAbortsAndDoesNotReconnect`).

---

### Task 1: Server: no "Start", listener line at debug

**Files:**
- Modify: `src/main/java/net/akaritakai/stream/handler/info/LogFetchHandler.java`
- Modify: `pom.xml` (version 0.8.7)
- Test: `src/test/java/net/akaritakai/stream/handler/info/LogFetchHandlerTest.java` (new)

**Interfaces:** Task 2 relies on this wire behaviour: the response is 200, `text/plain`, with headers sent at once and the body containing only log bytes.

- [ ] **Step 1: Write LogFetchHandlerTest (failing)**

Set it up like `ServerStatusHandlerTest`:
- a router at `/log/fetch` with `BodyHandler.create()`, then `handler = new LogFetchHandler(vertx, request -> "secret".equals(((LogFetchRequest) request).getKey()))`;
- the same `post` and `waitUntil` helpers;
- in `@BeforeClass`, get the `LoggerContext`, as `RouterFailureHandlerTest` does. In `@Before`, set the `LogFetchHandler.class` logger to `Level.INFO` and attach a `ListAppender`; detach it in `@After`.

Tests:
- `answersBeforeAnyLogOutput`: `post("secret", body)` completes with status 200 inside its 10 s timeout, and `body` is `""` after 200 ms.
- `streamsOnlyLogOutput`: after the response, run `vertx.runOnContext(v -> handler.acceptLog("hello\n".getBytes(UTF_8)))`, wait until the body is non-empty, and assert it equals `"hello\n"`.
- `doesNotLogTheListenerAtInfo`: after the response, no captured event at INFO or above has a formatted message containing `"log listener"`.

- [ ] **Step 2: Run it and see it fail**

Run: `mvn -o -q test -Dtest=LogFetchHandlerTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected:
- `answersBeforeAnyLogOutput` fails: the body is `"Start\r\n"`;
- `streamsOnlyLogOutput` fails: the body is `"Start\r\nhello\n"`;
- `doesNotLogTheListenerAtInfo` fails.

- [ ] **Step 3: Implement**

- In `handleAuthorized`, replace `response.write("Start\r\n")` with `response.writeHead()`.
- Change `LOG.info("log listener from {}", …)` to `LOG.debug`.
- Bump pom.xml's top-level version to 0.8.7.

- [ ] **Step 4: Run it and see it pass**

Run: the same command. Expected: 3 tests pass.

- [ ] **Step 5: Commit**

```bash
git add src/test/java/net/akaritakai/stream/handler/info/LogFetchHandlerTest.java
git commit -m "Send the log stream's headers without a Start line; log its listeners at debug" -- pom.xml src/main/java/net/akaritakai/stream/handler/info/LogFetchHandler.java src/test/java/net/akaritakai/stream/handler/info/LogFetchHandlerTest.java
```

### Task 2: Client: followServerLog and the status line

**Files:**
- Create: `src/main/javascript/dashboard/serverLog.js`
- Modify: `src/main/javascript/dashboard/ServerLog.vue`
- Test: `src/test/javascript/serverLog.spec.js` (new)

**Interfaces:**
- Consumes: Task 1's wire behaviour.
- Produces: `followServerLog(store, {onText, onState}, {fetchImpl, retryMs = 1000} = {}) -> stop()`.
  - It POSTs `{key: store.state.apiKey.apiKey}` to `/log/fetch`.
  - **State changes**, through `onState(state)`, where state is `'connecting' | 'connected' | 'reconnecting' | 'refused'`:
    - `'connecting'` synchronously, before the first fetch only;
    - `'connected'` when `response.ok`;
    - `'refused'` when the status is 401 or 403, without reading the body;
    - `'reconnecting'` when the stream ends, or the fetch fails or returns any other status.
  - After `'refused'` or `'reconnecting'`, it retries after `retryMs`.
  - **Text:** each decoded chunk goes to `onText(text)` (`TextDecoder` with `stream: true`; empty strings aren't passed).
  - **Stopping:** `stop()` aborts and cancels any retry, and no callbacks run after it.

- [ ] **Step 1: Write serverLog.spec.js (failing)**

Reuse the `fakeFetch` helper from `serverStatus.spec.js`, extended so that a chunk may be a `Uint8Array` and is enqueued as is. Tests:
- `reportsConnectingThenConnectedAndPassesText`: chunks `['a\n', 'b\n']` give states `['connecting', 'connected']` and text joined to `'a\nb\n'`. The first call's URL is `'/log/fetch'`, with body key `'secret'`.
- `refusedShowsRefusedAndKeepsTheReplyOutOfTheLog`: a `{status: 401, chunks: ['Unauthorized']}` response, with `retryMs: 10`, waited for 35 ms. States start `['connecting', 'refused', 'refused']`, no `onText` call is made, and `calls.length >= 2`.
- `reconnectsAfterRetryMsWhenTheStreamEnds`: the first response is `{chunks: ['x\n'], end: true}`, the second `{chunks: []}`, with `retryMs: 30`. At 10 ms, `calls.length === 1` and the states are `['connecting', 'connected', 'reconnecting']`. At 60 ms, `calls.length === 2` and the last state is `'connected'`.
- `aCharacterSplitAcrossChunksDecodes`: the UTF-8 bytes of `'é\n'` are split after the first byte into two `Uint8Array` chunks; the joined text is `'é\n'`.
- `stopAbortsAndDoesNotReconnect`: with `retryMs: 10`, call `stop()` after 5 ms and wait 50 ms. `calls.length === 1`, and no state is reported after the stop.

- [ ] **Step 2: Run it and see it fail**

Run: `PATH=$PWD/node:$PATH node --test src/test/javascript/serverLog.spec.js`
Expected: fails with "Cannot find module … serverLog.js".

- [ ] **Step 3: Implement serverLog.js**

Use the structure of `followServerStatus`: connect, read, a `.finally` retry and stop. There's no watchdog, because the log can legitimately stay quiet for a long time.

- [ ] **Step 4: Run it and see it pass**

Run: the same command. Expected: 5 tests pass.

- [ ] **Step 5: Use it in ServerLog.vue**

- **Data:** `{log: '', state: 'connecting', stopLog: null}`.
- **Mounting:** `mounted()` sets `this.stopLog = followServerLog(this.$store, {onText: text => { this.log += text; }, onState: state => { this.state = state; }})`. `beforeDestroy()` calls `stopLog()` if it's set.
- **Removed:** the inline `establishLogListener`, and the "log read error" `showResult` call. Keep `showResult` only if something else still uses it; otherwise remove it.
- **Status line:** beside the Clear Log button, a `<span class="ml-3">` with a `●` coloured by a `text-success`, `text-warning` or `text-danger` class (red for refused, amber for connecting and reconnecting), then the state's text from Global Constraints. Add `data-test="log-status"` to it.

- [ ] **Step 6: Run the full build, tests and lint**

Run:
- `JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 mvn -o clean package > ../log-full.log 2>&1; echo $?`;
- `PATH=$PWD/node:$PATH npm test`;
- `PATH=$PWD/node:$PATH npx --no-install eslint src/main/javascript/dashboard/serverLog.js src/main/javascript/dashboard/ServerLog.vue`.

Expected:
- exit 0, with `Tests run: 285, Failures: 0` (282 plus 3);
- npm reports `pass 73` (68 plus 5);
- eslint reports no problems.

- [ ] **Step 7: Check it in the browser**

- Run the server from `/tmp/claude-1000/s/127346421513/scratchpad/smoke-ss` (port 18090), and open `http://127.0.0.1:18090/dashboard.html?v=3` (a fresh URL, because the old `dashboard.html` is cached). Open the Server Log tab.
- Expected:
  - the status reads `● Connected`;
  - the log has no `Start` line and no `log listener from` line;
  - starting a stream (`/stream/start` with the config's key) adds log lines;
  - stopping the server changes the status to `● Reconnecting…`.
- Stop the server by its process id, checking its cwd is smoke-ss.

- [ ] **Step 8: Commit**

```bash
git add src/main/javascript/dashboard/serverLog.js src/test/javascript/serverLog.spec.js
git commit -m "Show the Server Log's connection status instead of noise in the log" -- src/main/javascript/dashboard/serverLog.js src/test/javascript/serverLog.spec.js src/main/javascript/dashboard/ServerLog.vue
```
