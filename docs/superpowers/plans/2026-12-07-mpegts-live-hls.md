# Server-side Live HLS Playout Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Move the server to Java 25, bring in `org.xiphis:mpegts-streamer` 2.1.0, and add an optional server-side live
HLS playout. It covers a file or memory store, intro and outro clips, pause through a looped clip, and on-screen text
through WebVTT.

**Architecture:** A new package, `net.akaritakai.stream.live`, holds everything that touches the library:
- settings;
- the in-memory store and the Vert.x handler that serves it;
- media and clip resolution, and start/end timing;
- `LivePlayout`, which owns the library `Streamer` and `HLSSink`.

The existing `streamer/Streamer.java` state machine calls `LivePlayout` when `liveHls` is configured, and otherwise
behaves exactly as today. The frontend changes only to show subtitles.

**Tech Stack:** Java 25, Maven 3.9, Vert.x 5.0.x, Lombok, Jackson, Quartz, JUnit 4 (`@Category(UnitTests.class)`),
mpegts-streamer 2.1.0, Vue 2 + hls.js.

**Spec:** `docs/superpowers/specs/2026-12-07-mpegts-live-hls-design.md` (issue #240)

## Global Constraints

- Branch `feature/240-mpegts-live-hls`, worktree `.claude/worktrees/mpegts-live-hls`. Never switch branches in the main checkout, which belongs to the Quartz UI session.
- Java 25 (`maven.compiler.release` 25) for the build, the CI workflows and the README. Build locally with `JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64`.
- The dependency is `org.xiphis:mpegts-streamer:2.1.0` from repository id `github`, URL `https://maven.pkg.github.com/atcurtis/*`, releases only.
- `m3u8-parser` goes to 0.30. Never exclude or downgrade netty modules; keep the `netty-bom` pin at or above 4.2.21.Final.
- Frontend: Vue 2 caps Vite at 7, and `eslint-plugin-vue` 10 needs an explicit parser. Use the pinned npm (`./npm`).
- With no `liveHls` config, the server behaves exactly as today. The new classes live in `net.akaritakai.stream.live`. Existing scheduler and admin files are only touched where a task says so.
- No blocking I/O on a Vert.x event loop. Blocking work goes through `executeBlocking` or virtual threads.
- New JUnit tests are annotated `@Category(UnitTests.class)`, or surefire's `<groups>` skips them.
- Green CI doesn't show the server works. Every stage that changes dependencies or wiring ends with the manual smoke test (S1 below).
- Config defaults:
  - `dir` `/dev/shm/live_hls`, `route` `/live/`;
  - `segmentDuration` 2, `playlistSize` 6, `retainedSegments` 6;
  - `textLanguage` `en`, `textName` `Messages`, `textDuration` 5;
  - cue margin 0.5 s, text at most 500 characters and 3 lines.

**Smoke test S1 (baseline):** `mvn -q package -DskipTests`, then run the server with the development config. Check that:
- `GET /` returns the page and `GET /stream/status` returns JSON;
- the log shows no exceptions at startup;
- the server stops cleanly on Ctrl-C.

**Smoke test S2 (live):** S1 with `liveHls` configured and `mediaRootDir` pointing at a copy of
`/home/atcurtis/GitHub/mpegts-streamer/media/hls`. Then:
- `POST /stream/start` for one media;
- fetch the playlist URL twice, 6 s apart, and check the media sequence number has advanced;
- play it in the browser.

## Review Focus

1. **Stop or restart while starting.** A stop that arrives while the source is still being built or pre-buffering must leave no playout running and no thread leaked. (Task 9, `stopDuringStartLeavesNothingRunning`)
2. **Resume straight after pause.** A resume before the pause clip has started must not cancel the media. (Task 11, `immediateResumeDoesNotCancelMedia`)
3. **A media playlist that can't be read** (bad path, S3 error, an HLS file that won't parse). The start must fail with a clear error and the state must stay OFFLINE, not ONLINE with a dead playlist. (Task 9, `unreadableMediaKeepsStateOffline`)
4. **Hostile file names in memory mode.** `/live/../x`, `/live/%2e%2e/x` and `/live/` must give 404, never another file. (Task 6, `traversalIs404`)
5. **Text with WebVTT syntax** (`-->`, blank lines, `<b>`). It must not corrupt the `.vtt` segment for everyone. (Task 12, `cleanRejectsArrowAndEscapesTags`)

---

## Stage order

| Stage | Tasks | Depends on | Can run alongside |
|---|---|---|---|
| A. Toolchain | 1 Java 25 | — | 13 (frontend) |
| B. Dependencies | 2 upgrades, 3 add mpegts-streamer | 1 → 2 → 3 | 13 |
| C. Building blocks | 4 settings, 5 memory store, 6 handler, 7 resolution and timing, 12a text cleaning | 3 (4 first; then 5, 6, 7, 12a in any order) | each other |
| D. Playout | 8 LivePlayout core | 4, 5, 7 | 6 |
| E. Wiring | 9 Streamer + Main (start, stop, end, both stores) | 6, 8 | — |
| F. Features | 10 intro/outro, 11 pause, 12 text | 9 | each other (they touch different methods; commit one at a time) |
| G. Frontend | 13 hls.js + subtitles | — (verified with 12) | everything |
| H. Finish | 14 docs, full smoke in both modes, PR | all | — |

Why this order:
- Java 25 comes first, because the library jar can't even be loaded on 17.
- The upgrades go in before the library, so a breakage can be traced to one change.
- The building blocks are pure and unit-testable, so they land before anything touches the live server.
- Wiring (Task 9) is the first point where the server behaviour changes, and it ships start, stop and end only.
- Each feature then adds to a path that already works.

---

### Task 1: Java 25 toolchain

**Files:**
- Modify: `pom.xml` (properties `maven.compiler.source/target` → `maven.compiler.release` 25; `lombok.version`; `maven-compiler-plugin` version)
- Modify: `.github/workflows/maven.yml`, `.github/workflows/buildrelease.yml` (`java-version: '25'`)
- Modify: `README.md` (Build Instructions and Runtime: Java 25 path)

**Interfaces:** Produces a build that runs on JDK 25. Nothing else.

- [ ] **Step 1:** Set `<maven.compiler.release>25</maven.compiler.release>` and drop source/target. Set `lombok.version` to the newest release that supports JDK 25 (1.18.40 or later), and `maven-compiler-plugin` to its current 3.x.
- [ ] **Step 2:** Run `JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 mvn -q clean verify`. Expected: BUILD SUCCESS, with the javascript tests passing too.
- [ ] **Step 3:** Fix what breaks on 25: removed APIs, Rhino or Nashorn scripting, and `--add-opens` for Quartz, c3p0 or Lombok. Fix at the source, and add runtime flags only in the appassembler config if they can't be avoided.
- [ ] **Step 4:** Update the two workflows and the README to Java 25 (path `/usr/lib/jvm/java-25-openjdk-amd64`).
- [ ] **Step 5:** Run smoke test S1 on JDK 25. Then add a memory note that local builds now use JDK 25: update `local-jdk-setup.md`.
- [ ] **Step 6:** Commit: `Build and run on Java 25 (#240)`.

### Task 2: Upgrade direct dependencies and plugins

**Files:** Modify `pom.xml` only.

**Interfaces:** Consumes Task 1.

- [ ] **Step 1:** Run `mvn versions:display-dependency-updates versions:display-plugin-updates` and look at the Dependabot alerts (`gh api repos/atcurtis/stream.akaritakai.net/dependabot/alerts --jq '.[] | select(.state=="open") | .security_vulnerability.package.name + " " + .security_vulnerability.first_patched_version.identifier'`).
- [ ] **Step 2:** Upgrade in groups, one commit each, running `mvn -q verify` and smoke test S1 after each group:
  1. logging (logback, slf4j);
  2. Vert.x patch and netty-bom (Vert.x stays on 5.0.x; netty stays at or above the pin);
  3. Jackson, Guava, commons-*;
  4. Quartz, c3p0, sqlite-jdbc;
  5. AWS SDK and Bouncy Castle;
  6. Maven plugins.
  A group that fails S1 is reverted, and the failure is written in the PR description. Don't force it.
- [ ] **Step 3:** Leave `m3u8-parser` for Task 3.
- [ ] **Step 4:** Check that every open Dependabot alert for a Maven package is either fixed or listed in the PR description with the reason.

### Task 3: Add mpegts-streamer from GitHub Packages

**Files:**
- Modify: `pom.xml` (`<repositories>` entry `github`, `<releases>` on and `<snapshots>` off; dependency `org.xiphis:mpegts-streamer:2.1.0`; `m3u8-parser` 0.30)
- Modify: `.github/workflows/maven.yml`, `.github/workflows/buildrelease.yml` (`permissions: packages: read`; `setup-java` with `server-id: github`, `server-username: ${{ github.actor }}`, `server-password: ${{ secrets.GITHUB_TOKEN }}`)

**Interfaces:** Produces `org.taktik.mpegts.*` on the classpath.

- [ ] **Step 1:** Check that `~/.m2/settings.xml` has server `github`. If it doesn't, stop and ask the user. Never write the token yourself.
- [ ] **Step 2:** Add the repository, the dependency and the m3u8-parser bump. Run `mvn -q dependency:tree -Dincludes=org.xiphis,io.lindstrom,com.google.guava`. Expected: mpegts-streamer 2.1.0, m3u8-parser 0.30 and guava `-jre`, with no `-android`.
- [ ] **Step 3:** Run `mvn -q verify` and smoke test S1. The dependency is unused so far; this proves it resolves and loads.
- [ ] **Step 4:** Commit: `Add org.xiphis:mpegts-streamer 2.1.0 from GitHub Packages (#240)`. Push, and check that CI resolves the package. If CI gets a 403, ask the user to grant the repo access under the package's "Manage Actions access".

### Task 4: Live HLS settings

**Files:**
- Create: `src/main/java/net/akaritakai/stream/live/LiveHlsConfig.java` (Jackson/Lombok value, all fields nullable)
- Create: `src/main/java/net/akaritakai/stream/live/LiveHlsSettings.java` (resolved, validated, defaults applied)
- Modify: `src/main/java/net/akaritakai/stream/config/ConfigData.java` (add `LiveHlsConfig liveHls;`)
- Test: `src/test/java/net/akaritakai/stream/live/LiveHlsSettingsTest.java`

**Interfaces:**
- Produces: `LiveHlsConfig` with fields:
  - `String store, dir, route, playlistUrl, introClip, outroClip, pauseClip, textLanguage, textName`;
  - `Integer segmentDuration, playlistSize, retainedSegments, textDuration`.
- Produces: `enum LiveHlsSettings.StoreType { FILE, MEMORY }`.
- Produces: `record LiveHlsSettings(StoreType store, Path dir, String route, String playlistUrl, Duration segmentDuration, int playlistSize, int retainedSegments, Optional<String> introClip, Optional<String> outroClip, Optional<String> pauseClip, String textLanguage, String textName, Duration textDuration)`.
- Produces: `static Optional<LiveHlsSettings> from(LiveHlsConfig cfg)`. It returns empty for a null config, and throws `IllegalArgumentException` for an invalid one.

- [ ] **Step 1: Failing tests.**
  - `absentConfigIsDisabled`: `from(null)` is empty.
  - `memoryDefaults`: with `store="memory"`, the route is `/live/`, the playlistUrl is `/live/master.m3u8`, segments are 2 s, the sizes are 6/6, and the text settings are `en`/`Messages`/5 s.
  - `fileNeedsPlaylistUrl`: with `store="file"` and no playlistUrl, it throws.
  - `fileDefaultsDir`: with `store="file"` and `playlistUrl="https://x/live_hls/master.m3u8"`, the dir is `/dev/shm/live_hls`.
  - `routeIsNormalized`: `route="live"` becomes `/live/`.
  - `badStoreRejected` (`"disk"`), and `playlistSizeBelow3Rejected`.
  - `configDataParsesLiveHls`: Jackson reads `{"liveHls":{"store":"memory"}}` into `ConfigData`.
- [ ] **Step 2:** Run `mvn -q test -Dtest=LiveHlsSettingsTest`. Expected: FAIL (compile).
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run the test again. Expected: PASS.
- [ ] **Step 5:** Commit: `Add liveHls settings (#240)`.

### Task 5: In-memory HLSSinkStore

**Files:**
- Create: `src/main/java/net/akaritakai/stream/live/InMemoryHLSSinkStore.java`
- Test: `src/test/java/net/akaritakai/stream/live/InMemoryHLSSinkStoreTest.java`

**Interfaces:**
- Produces: `public final class InMemoryHLSSinkStore implements org.taktik.mpegts.sinks.hls.HLSSinkStore`, with a no-arg constructor.
- It implements every interface method exactly as the library's Javadoc says.
- It adds `Optional<byte[]> readAll(String name)`, which returns a copy of the visible content. The handler uses it.

- [ ] **Step 1: Failing tests.** Each test is named for the contract rule it checks:
  - `atomicFileInvisibleUntilClosedOk`: stat, read, list and `readAll` see the old content, or nothing, until `close(true)`.
  - `atomicCloseFalseDiscards`.
  - `nonAtomicVisibleWhileWritten`: the size and CRC so far are visible while it is written.
  - `secondWriterOnOpenNameRefused` (`IllegalStateException`).
  - `renameReplacesTarget`, and `renameOfOpenFileRefused`.
  - `deleteIfExistsReportsExistence`.
  - `namesWithSeparatorOrDotDotRejected` (`IllegalArgumentException` for `a/b`, `..`, `a\\b`).
  - `readPastEndIsMinusOne`, and `readMissingIsNoSuchFile`.
  - `statFillsOnlyWanted`: the CRC matches `java.util.zip.CRC32` of the content.
  - `concurrentReadDuringWrite`: one writer thread appends 1 000 chunks while a reader thread loops `readAll`. There are no exceptions, and every snapshot is a prefix of the final content.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3:** Implement with `ConcurrentHashMap<String, Entry>`. A committed file is an immutable `byte[]` plus its modified time. An open writer holds a growing buffer, and in non-atomic mode it publishes a snapshot on each `append`.
- [ ] **Step 4:** Run the tests. Expected: PASS.
- [ ] **Step 5:** Commit: `Add InMemoryHLSSinkStore (#240)`.

### Task 6: Vert.x handler for the memory store

**Files:**
- Create: `src/main/java/net/akaritakai/stream/live/LiveHlsHandler.java`
- Test: `src/test/java/net/akaritakai/stream/live/LiveHlsHandlerTest.java` (a real Vert.x HTTP server on a random port, with `vertx-web-client` as the client)

**Interfaces:**
- Consumes: `InMemoryHLSSinkStore.readAll(String)`.
- Produces: `public LiveHlsHandler(InMemoryHLSSinkStore store, String route) implements Handler<RoutingContext>`. It is mounted with `router.registerGetHandler(route + "*", handler)`.

- [ ] **Step 1: Failing tests.**
  - `servesPlaylistNoCache`: `master.m3u8` is served with `Content-Type: application/vnd.apple.mpegurl` and `Cache-Control: no-cache`.
  - `servesSegment`: `out_0_1.ts` is served as `video/mp2t` with the exact bytes.
  - `servesVtt`: served as `text/vtt`.
  - `missingIs404`.
  - `traversalIs404`: `/live/../x`, `/live/%2e%2e/x`, `/live/` and `/live/a/b` all give 404.
  - `unknownExtensionIs404`.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3:** Implement. The handler serves from memory only, so it is safe on the event loop: it takes the last path segment after `route`, URL-decodes it, and allows only `.m3u8`, `.ts` and `.vtt`.
- [ ] **Step 4:** Run the tests. Expected: PASS.
- [ ] **Step 5:** Commit: `Serve the in-memory live HLS store over Vert.x (#240)`.

### Task 7: Media and clip resolution, and playout timing

**Files:**
- Create: `src/main/java/net/akaritakai/stream/live/MediaUris.java`
- Create: `src/main/java/net/akaritakai/stream/live/ClipDurations.java`
- Create: `src/main/java/net/akaritakai/stream/live/PlayoutTiming.java`
- Create: `src/test/resources/live/clip.ts`, a 3 s 320×240 test pattern with AAC, made with `ffmpeg -f lavfi -i testsrc=size=320x240:rate=25 -f lavfi -i sine -t 3 -c:v libx264 -g 25 -c:a aac -f mpegts clip.ts`
- Create: `src/test/resources/live/media/m1/m1.m3u8` plus segments. This is a 6 s HLS made with `ffmpeg ... -t 6 -f hls -hls_time 2 -hls_playlist_type vod`. Keep the fixtures under 1 MB in total.
- Test: `MediaUrisTest`, `ClipDurationsTest`, `PlayoutTimingTest` in `src/test/java/net/akaritakai/stream/live/`

**Interfaces:**
- Produces: `static URI MediaUris.resolve(String playlistOrPath, Path mediaRootDir)`. A `media/<rest>` value resolves to `mediaRootDir.resolve(<rest>).toUri()`. A `/abs/path` resolves to a file URI. An `http(s)://` value is used as is. Anything else throws `IllegalArgumentException`.
- Produces: `static Optional<Duration> ClipDurations.of(URI clip)`.
  - For `.m3u8` it is the sum of `EXTINF`, read with m3u8-parser.
  - For `.ts` it is the PCR span: the last PCR minus the first, read with the library's `MTSSources.from(File)` and `MTSPacket` PCR fields.
  - It is empty when the clip can't be read.
- Produces: `record PlayoutTiming(Instant playoutStart, Instant mediaStart, Instant endTime)`, from `static PlayoutTiming PlayoutTiming.plan(Instant requestedStart, Duration mediaDuration, Optional<Duration> intro, Optional<Duration> outro, Instant now)`.

- [ ] **Step 1: Failing tests.**
  - `MediaUrisTest`:
    - `relativeMediaPathResolvesUnderRoot`: `media/m1/m1.m3u8` with root `/srv/media` gives `file:///srv/media/m1/m1.m3u8`;
    - `httpPassesThrough`;
    - `garbageRejected`.
  - `ClipDurationsTest`:
    - `hlsSumsExtinf`: `m1.m3u8` gives 6 s ± 0.1 s;
    - `tsUsesPcrSpan`: `clip.ts` gives 3 s ± 0.1 s;
    - `unreadableIsEmpty`.
  - `PlayoutTimingTest`:
    - `introEndsAtRequestedStart`: requested start = now + 120 s and a 60 s intro give a playout start of now + 60 s, a media start of now + 120 s, and an end of media start + media duration + outro;
    - `introStartsNowWhenLate`: requested start = now + 10 s and a 60 s intro give a playout start of now, a media start of now + 60 s, and the end after that;
    - `noClips`: playout start = media start = requested start, and end = start + duration.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3:** Implement. Timing:
  - `playoutStart = max(now, requestedStart - intro)`;
  - `mediaStart = playoutStart + intro`;
  - `endTime = mediaStart + mediaDuration + outro`.
- [ ] **Step 4:** Run the tests. Expected: PASS.
- [ ] **Step 5:** Commit: `Resolve live media and clips, and plan playout timing (#240)`.

### Task 8: LivePlayout core (start, stop, sink)

**Files:**
- Create: `src/main/java/net/akaritakai/stream/live/LivePlayout.java`
- Create: `src/main/java/net/akaritakai/stream/live/LiveStores.java`. It has `static HLSSinkStore create(LiveHlsSettings s)`, which gives `new HLSSinkFileStore(s.dir())` for FILE and `new InMemoryHLSSinkStore()` for MEMORY. For FILE it first deletes the HLSSink-owned files left in `dir` (master, out_*, subs*).
- Test: `src/test/java/net/akaritakai/stream/live/LivePlayoutTest.java`

**Interfaces:**
- Consumes: `LiveHlsSettings`, `InMemoryHLSSinkStore`, `MediaUris`, the fixtures from Task 7.
- Produces: `public final class LivePlayout implements AutoCloseable`, with:
  - `LivePlayout(LiveHlsSettings settings, HLSSinkStore store, Path mediaRootDir)`;
  - `void start(URI media) throws IOException`, which is blocking. It stops any running playout and builds the source chain and the sink. It returns once the Streamer has pre-buffered and started.
  - `void stop()`, which is blocking and idempotent. It stops the Streamer and closes the sink, which writes ENDLIST.
  - `boolean isRunning()`, `HLSSinkStore store()` and `void close()` (= `stop()`).
- In this task the source is `InterruptableMTSSource.builder().source(MTSSources.program().setFixContinuity(true).addSource("media", MTSSources.hls(media)).noLoop().build()).build()`. Tasks 10 and 11 extend it.
- `HLSSink` is built with:
  - `store(store)`, `segmentDuration`, `playlistSize`, `retainedSegments`;
  - `subtitles(textLanguage, textName)`;
  - `variant(programNumber, bandwidth, width, height)`. The values come from the source's master playlist when there is one, otherwise program 1 with 2 000 000 bps and 1280×720.

- [ ] **Step 1: Failing tests** (memory store, the `m1` fixture):
  - `startWritesMasterAndAdvancingPlaylist`: within 8 s, `master.m3u8` exists and lists `subs.m3u8`, and the media sequence of `out_0.m3u8` goes up between two reads 3 s apart.
  - `stopEndsPlaylist`: after `stop()`, `out_0.m3u8` contains `#EXT-X-ENDLIST` and `isRunning()` is false.
  - `startReplacesRunningPlayout`.
  - `unreadableMediaThrows`: `start(file:///nope.m3u8)` throws `IOException` and `isRunning()` is false.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3:** Implement. Guard with a `ReentrantLock` so `start` and `stop` are serialized.
- [ ] **Step 4:** Run the tests. Expected: PASS.
- [ ] **Step 5:** Commit: `Add LivePlayout: play HLS media through mpegts-streamer into HLSSink (#240)`.

### Task 9: Wire live playout into Streamer and Main

**Files:**
- Modify: `src/main/java/net/akaritakai/stream/streamer/Streamer.java`:
  - constructor `Streamer(Vertx vertx, ConfigData config, LivePlayout livePlayout /* null when off */)`;
  - the live branches of `startStream`, `stopStream` and the end timer in `setState`.
- Modify: `src/main/java/net/akaritakai/stream/Main.java` (around line 387):
  - build the settings, the store and `LivePlayout`;
  - in MEMORY mode, register `LiveHlsHandler` on both routers;
  - push a `ShutdownAction` that calls `livePlayout.close()`.
- Test: `src/test/java/net/akaritakai/stream/streamer/StreamerLiveTest.java`. It uses a real `Vertx`, `FakeAwsS3Client` over the `src/test/resources/live/media` fixture, and a memory store. A `ScheduleManager` stub is registered on the platform MBean server if `setState` needs it.

**Interfaces:**
- Consumes: `LivePlayout`, `PlayoutTiming`, `MediaUris`.
- Produces: the published `StreamState` in live mode, with `playlist = settings.playlistUrl()`, `live = true`, `startTime = timing.playoutStart()`, `endTime = timing.endTime()` and `mediaDuration` = the media's.
- Produces: the `Streamer` methods `startStream`, `stopStream` and `setState`.
  - `startStream` refuses a non-zero `seekTime` with `StreamStateConflictException("Seeking is not supported with live HLS")`.
  - If the playout start is in the future, a Vert.x timer calls `livePlayout.start` through `executeBlocking` at that moment. Otherwise `startStream` calls it right away, and blocks; it is already called from `executeBlocking` or JMX.
- Produces: live metadata (`metadata.isLive()`) keeps today's behaviour, with no playout.

- [ ] **Step 1: Failing tests.**
  - `liveOffBehavesAsBefore`: with a null LivePlayout, the state playlist is the media's and `live` is false.
  - `startPublishesLivePlaylist`: the playlist is `/live/master.m3u8`, `live` is true, and `isRunning()`.
  - `stopStopsPlayout`.
  - `endTimeStopsPlayout`: with the 6 s media, the state is OFFLINE and the playout stopped within 10 s.
  - `seekRefused`.
  - `unreadableMediaKeepsStateOffline`.
  - `stopDuringStartLeavesNothingRunning`: start with a 2 s-future start time, stop at once, wait 3 s; `isRunning()` is false.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run the tests, then all of `mvn -q verify`. Expected: PASS.
- [ ] **Step 5:** Run smoke test S2 in MEMORY mode. Then run it in FILE mode with `dir` set to `/dev/shm/live_hls_test`, serving the directory with `python3 -m http.server` as a stand-in for nginx, and `playlistUrl` pointing at it. The files must appear and rotate.
- [ ] **Step 6:** Commit: `Play streams through live HLS when liveHls is configured (#240)`.

### Task 10: Intro and outro clips

**Files:**
- Modify: `LivePlayout.java`. `start(URI media, Optional<URI> intro, Optional<URI> outro)` replaces `start(URI)` and updates Task 8's callers. The program becomes `intro → media.buffer(N) → thenRun(log) → outro`, with N = 4 096 packets.
- Modify: `Streamer.java`. It resolves the clips with `MediaUris` and passes their `ClipDurations` into `PlayoutTiming.plan`. A clip that can't be measured is skipped with a WARN log.
- Test: add to `LivePlayoutTest` and `StreamerLiveTest`.

**Interfaces:** Consumes `PlayoutTiming.plan` and `ClipDurations.of`. Produces the 3-argument `LivePlayout.start` above.

- [ ] **Step 1: Failing tests.**
  - `introThenMediaThenOutro`: with `clip.ts` as both intro and outro, the playlists together cover about 3 + 6 + 3 s of `EXTINF`, with `#EXT-X-DISCONTINUITY` at each of the 2 joins.
  - `stateTimesIncludeClips`: `startTime` = requested − 3 s when there's time, and `endTime` = media start + 6 s + 3 s.
  - `unmeasurableClipSkipped`.
- [ ] **Step 2:** Run the tests. Expected: FAIL. **Step 3:** Implement. **Step 4:** Run the tests. Expected: PASS.
- [ ] **Step 5:** Commit: `Play configured intro and outro clips around the media (#240)`.

### Task 11: Pause and resume through an interrupt

**Files:**
- Create: `src/main/java/net/akaritakai/stream/live/StartSignalSource.java`. It wraps an `MTSSource` and completes a `CompletableFuture<Void> started()` when its first packet is read.
- Modify: `LivePlayout.java`, adding `void pause()` and `void resume() throws InterruptedException, TimeoutException`.
- Modify: `Streamer.java`, the live branches of `pauseStream` and `resumeStream`. Without a `pauseClip`, both throw `StreamStateConflictException("Pause needs liveHls.pauseClip")`. `resumeStream` refuses a `seekTime` that differs from the one paused at.
- Test: `StartSignalSourceTest`, plus additions to `LivePlayoutTest` and `StreamerLiveTest`.

**Interfaces:**
- `pause()` calls `interruptable.enqueueInterrupt(signal = new StartSignalSource(MTSSources.loop(MTSSources.from(pauseClipFile))))`.
- `resume()` waits up to 10 s on `signal.started()`, then calls `interruptable.cancel()`.

- [ ] **Step 1: Failing tests.**
  - `signalCompletesOnFirstPacket`.
  - `pauseShowsClipThenResumeContinuesMedia`. Pause 2 s into `m1`, wait 4 s, resume. The output contains the clip's packets, and after resume the media carries on instead of restarting: the total media `EXTINF` is about 6 s, not more than 8 s.
  - `immediateResumeDoesNotCancelMedia`: pause, then resume at once, and the media still plays to its end.
  - `pauseWithoutClipRefused`.
  - `stopWhilePausedStops`.
- [ ] **Step 2:** Run the tests. Expected: FAIL. **Step 3:** Implement. **Step 4:** Run the tests. Expected: PASS.
- [ ] **Step 5:** Commit: `Pause live playout with a looped clip and resume where it left off (#240)`.

### Task 12: On-screen text through WebVTT

Task 12a (`VttText`) has no dependencies and can be done during Stage C. The rest follows Task 9.

**Files:**
- Create: `src/main/java/net/akaritakai/stream/live/VttText.java`, with `static String clean(String raw)`.
- Modify: `LivePlayout.java`, adding `void showText(String text, Duration duration)`. It throws `IllegalStateException` when it isn't running.
- Modify: `StreamerMBean.java` and `Streamer.java`, adding `void showText(String text, long durationMillis)`. When `durationMillis <= 0`, it uses `textDuration`. When there's no playout, it throws `StreamStateConflictException`.
- Create: `src/main/java/net/akaritakai/stream/models/stream/request/StreamTextRequest.java` (`String key; String text; Long duration` in seconds).
- Create: `src/main/java/net/akaritakai/stream/handler/stream/TextCommandHandler.java`, following `PauseCommandHandler`. Register it in `Streamer.register` as `/stream/text`.
- Create: `src/main/java/net/akaritakai/stream/scheduling/jobs/StreamTextJob.java`, which `extends AbstractStreamJob`, with job data `text` and `duration`.
- Modify: `admin/admin.py`, adding a `text` subcommand.
- Test: `VttTextTest`, plus additions to `LivePlayoutTest` and `StreamerLiveTest`.

**Interfaces:**
- `showText` builds `new VTTCue(t, t + duration, VttText.clean(text))` with `t = streamer.getOutputTime() + 500 ms`, and calls `sink.addCue`.

- [ ] **Step 1: Failing tests.**
  - `VttTextTest`:
    - `cleanRejectsArrowAndEscapesTags`: `"a --> b"` throws `IllegalArgumentException`, and `"<b>x & y</b>"` gives `"&lt;b&gt;x &amp; y&lt;/b&gt;"`;
    - `blankLinesCollapsed`: `"a\r\n\r\nb"` gives `"a\nb"`;
    - `atMostThreeLines`;
    - `over500CharsRejected`;
    - `emptyRejected`.
  - `textAppearsInVtt`: while `m1` plays, `showText("hello", 3 s)` puts a `subs_N.vtt` holding `hello` within 6 s. The cue start is within ±1 s of the output time at the call.
  - `textWithoutPlayoutIs409`: `POST /stream/text` gives 409 when OFFLINE, and 401 without a key.
- [ ] **Step 2:** Run the tests. Expected: FAIL. **Step 3:** Implement. **Step 4:** Run the tests. Expected: PASS.
- [ ] **Step 5:** Commit: `Send on-screen text as WebVTT cues on the live stream (#240)`.

### Task 13: Frontend shows the subtitle track

**Files:**
- Modify: `src/main/javascript/StreamVideo.vue` (line 21: import `hls.js/dist/hls.js` instead of `hls.light.js`; the `new Hls({...})` options)

**Interfaces:** Consumes the `master.m3u8` subtitle rendition (`DEFAULT=YES,AUTOSELECT=YES`) from Tasks 8 and 12.

- [ ] **Step 1:** Switch the import. Set `subtitleDisplay: true` and `renderTextTracksNatively: true`. After `MANIFEST_PARSED`, set `hls.subtitleTrack` to the default track if hls.js hasn't, and make sure the video.js text-track display isn't hiding native tracks: the track's `mode` is `showing`.
- [ ] **Step 2:** Run `./npm run lint` and `./npm test`. Expected: pass.
- [ ] **Step 3:** Smoke test after Task 12, in the browser pane against S2: send `POST /stream/text`, and the text appears over the video within the player's latency. On-demand streams (live HLS off) still play.
- [ ] **Step 4:** Commit: `Show the live stream's subtitle track for on-screen text (#240)`.

### Task 14: Docs, final smoke test, PR

**Files:**
- Modify: `README.md`: Java 25, the `settings.xml` `github` server with a classic PAT (`read:packages`), and the `liveHls` config reference. Include an nginx snippet for file mode that serves `/dev/shm/live_hls` with `Cache-Control: no-cache` on `.m3u8`.

- [ ] **Step 1:** Write the README section.
- [ ] **Step 2:** Run `mvn clean verify` on JDK 25. Expected: BUILD SUCCESS.
- [ ] **Step 3:** Run smoke test S2 in both modes, with intro, outro, pause and text. Record what was seen in the PR description.
- [ ] **Step 4:** Commit and push, then open a PR against `master` with `Closes #240`. It lists any upgrade groups that were reverted and any Dependabot alerts left open, with reasons.
