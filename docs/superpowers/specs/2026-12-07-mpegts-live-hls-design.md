# Server-side live HLS playout with mpegts-streamer — design

Date: 2026-12-07. Repo: stream.akaritakai.net (server), library: atcurtis/mpegts-streamer 2.1.0.
Issue: atcurtis/stream.akaritakai.net#240.

## Intent

Today the server produces no video. `streamer/Streamer.java` only keeps the schedule (on/off, paused, start
time, seek position). Each viewer loads the media's on-demand HLS playlist and seeks itself to where the clock
says it should be. The `mpegts-streamer` library can play that HLS out in real time and write a live HLS
stream (`HLSSink`). With it, the server plays the stream once and every viewer watches the same live
playlist. The library becomes a dependency of the server, and starting a stream runs through it.

## Decided by the user

- The dependency is the GitHub Packages artifact `org.xiphis:mpegts-streamer` (2.1.0), not a local build.
- Java is upgraded, and so are the other dependencies.
- Where the live HLS goes is configurable, with two choices:
  - **file**: the library's `HLSSinkFileStore` writes to a directory, default `/dev/shm/live_hls`. An external web
    server (nginx, Apache) serves it. The Vert.x server does not.
  - **memory**: a new in-memory `HLSSinkStore`, served by a Vert.x handler.

## Goals

- `org.xiphis:mpegts-streamer` is a dependency, resolved from GitHub Packages locally and in CI.
- The server builds and runs on Java 25. The published jar is Java 25 bytecode, so 21 is not enough.
- With live HLS turned on, starting a stream plays its media through the library into the configured store, and
  viewers are given the live playlist.
- Stopping the stream, or reaching its end time, stops the playout and ends the playlist.
- Live HLS turned off (no config) behaves exactly as today.

## Non-goals

- PR #18 (`ReDubSource`) and audio replacement. Nothing here needs it.
- Playlists of several media in one continuous playout. The scheduler still starts one media at a time.
- Seeking a live playout.
- Multiple variants: the first variant of the source is played out. The source media's own subtitles aren't carried over either.
- Frontend changes beyond what `live=true` already does, except turning on subtitle display (see On-screen text).
- The Quartz UI work, which is in the other session. Scheduler and admin files are touched only where they must be.

## Anti-goals

- The current behaviour with no `liveHls` config changes.
- netty modules excluded or downgraded (see the earlier Vert.x 5 incident).
- Blocking I/O on a Vert.x event loop. Building the source fetches playlists, and the Streamer pre-buffers.

## Constraints

- Local Maven needs a GitHub token with `read:packages` in `~/.m2/settings.xml`, server id `github`.
  The user sets it up. CI uses `GITHUB_TOKEN` with `packages: read`, and the package must grant the
  stream.akaritakai.net repo read access in its settings.
- Lombok must be a release that supports JDK 25.
- The server pins `m3u8-parser` 0.28, and the library needs 0.30. Bump it.
- Guava: the server's `-jre` wins over the library's `-android`. That's fine.
- CI does not exercise the server. A manual smoke test is required: the server starts, a stream starts, and the live
  playlist plays and advances.

## Approaches considered (hosting)

1. **File store + external web server**: no serving code in the server, and nginx is better at static files. Needs
   nginx set up and a public URL configured. Stale files are left after a crash; the sink continues or replaces
   them at the next start.
2. **In-memory store + Vert.x handler**: no external process and no files. About 200 lines of new code with tests.
   Memory is bounded by the retained segments (for example, 10 × 2 s segments at 5 Mb/s ≈ 12 MB).
3. File store served by Vert.x `StaticHandler`. Dropped: the user wants the files served by an external process.

The user chose **1 and 2, selected by config**.

## Design

### Configuration (`ConfigData`, new nested `liveHls` object; absent = off)

| key | meaning | default |
|---|---|---|
| `store` | `"file"` or `"memory"` | — (required when the object is present) |
| `dir` | file store directory | `/dev/shm/live_hls` |
| `route` | memory mode: path the handler is mounted at | `/live/` |
| `playlistUrl` | the URL given to viewers as the stream's playlist | memory: `route + "master.m3u8"`; file: required |
| `segmentDuration` | seconds | 2 |
| `playlistSize` | segments listed | 6 |
| `retainedSegments` | segments kept after leaving the list | 6 |
| `introClip` | file path or playlist URL played before the media, e.g. a countdown | — (no intro) |
| `outroClip` | file path or playlist URL played after the media | — (no outro) |
| `textLanguage` / `textName` | the subtitle track used for on-screen text | `en` / `Messages` |
| `textDuration` | how long a text shows when the request gives no duration, in seconds | 5 |
| `pauseClip` | file path or playlist URL looped while paused | — (pause refused without it) |

### New code (package `net.akaritakai.stream.live`, separate from scheduler and admin files)

- `LiveHlsConfig`: the nested config value.
- `InMemoryHLSSinkStore implements HLSSinkStore`:
  - Files are held in a `ConcurrentHashMap<String, Entry>`.
  - An atomic writer appends to a private buffer and publishes an immutable snapshot on `close(true)`. Until
    then readers see the old file, if any.
  - A non-atomic writer is visible as it grows.
  - `stat` fills in the size, last-modified time and CRC32, as asked.
  - It follows the interface's rules: names never contain a separator or `..`, a second writer on a name is
    refused, and so is renaming a file that is being written.
  - It is tested against the same contract as `HLSSinkFileStore`.
- `LiveHlsHandler`: a Vert.x GET handler at `route + "*"`. It serves from the store with:
  - `application/vnd.apple.mpegurl` and `Cache-Control: no-cache` for `.m3u8`;
  - `video/mp2t` for `.ts`, and `text/vtt` for `.vtt`;
  - a 404 when the file is missing, and nothing outside the store.
- `LivePlayout`: owns at most one running `org.taktik.mpegts.Streamer` + `HLSSink`.
  - `start(URI playlist)` runs on a worker or virtual thread. It stops any running playout and
    builds `HLSMTSSource` (variant 0) and puts it in the intro → media → outro `ProgMTSSource`, wrapped in `InterruptableMTSSource` (see below). It reads the variant's bandwidth and resolution from the source's master
    playlist with m3u8-parser; without a master playlist it uses program 1 with nominal values. Then it builds
    `HLSSink` on the configured store and calls `stream()`.
  - `stop()` stops the Streamer and closes the sink, which writes `#EXT-X-ENDLIST`.
  - A failure is logged and takes the stream OFFLINE.
- Resolving media to a URI: the `playlist` in a media's `metadata.json` is relative, for example
  `media/<name>/<name>.m3u8`. A `media/…` path resolves to a `file:` URI under `mediaRootDir`, an `http(s)` URL
  is used as is, and an S3-backed name uses the S3 client's URL.

### Changes to existing code (kept small)

- `Streamer.java`: when live HLS is on, `startStream` on a non-live media starts `LivePlayout` and publishes the state
  with `playlist = playlistUrl` and `live = true`. The end time and its timer are kept, so the stream still goes
  OFFLINE on time. `stopStream`, and reaching the end, call `LivePlayout.stop()`.
  - Pause and resume go through `LivePlayout.pause()/resume()` (see below); a non-zero seek is refused.
- `Main.java`: builds `LivePlayout` from config, and in memory mode registers `LiveHlsHandler` on the HTTP and
  SSL routers. It stops the playout at shutdown.
- `pom.xml`:
  - Java 25 (`maven.compiler.release`), Lombok supporting JDK 25, `m3u8-parser` 0.30, and the new dependency.
  - A `<repositories>` entry `github` → `https://maven.pkg.github.com/atcurtis/*` (releases only), sharing the `distributionManagement` id so one `settings.xml` server entry covers both.
  - Other direct dependencies and plugins brought to their current releases.
- `.github/workflows/maven.yml` and `buildrelease.yml`: Java 25, `server-id: github`, and
  `permissions: packages: read`.
- `README.md`: Java 25, the `settings.xml` token, and the `liveHls` config with an nginx example for file mode.

### Testing

- Unit tests:
  - the in-memory store's contract (atomic visibility, rename, delete, list, concurrent read while writing);
  - the handler (content types, cache headers, 404, path traversal refused);
  - media URI resolution.
- An integration test that plays a short sample `.ts`/HLS through `LivePlayout` into the memory store and sees
  `master.m3u8` and a growing `out_0.m3u8`.
- Manual smoke test in memory mode:
  - development config with `mediaRootDir` pointing at sample HLS media (the library repo's `media/hls` has 8);
  - start a stream through the API, and fetch `/live/master.m3u8` and segments over time;
  - check the playlist advances, and play it in the browser.
- The same smoke test in file mode, checking that the files appear and rotate in the directory.

## Left to the builder

- Exact upgrade versions, and the order of upgrade commits (one commit per risky upgrade, each smoke-tested).
- Buffer size and `maxSeamlessGap` defaults for the library Streamer.
- How `LivePlayout` reports its state over JMX, if at all.

## Seek (decided: out of scope)

`HLSMTSSource` always starts at the beginning. A later library version could make the HLS source seekable (for
example as a `SeekableByteChannelMTSSource`-style source); until then, with live HLS on, a start or resume with a
non-zero or changed seek time is refused with `StreamStateConflictException`. With live HLS off, seek works as
today.

## Pause and resume (with live HLS on)

The media source is wrapped in the library's `InterruptableMTSSource`. The playout keeps running while paused,
showing a looped "paused" clip, and resumes the media where it left off, at a key frame.

- Config `liveHls.pauseClip`: a `.ts` file or HLS playlist, played with `MTSSources.loop(...)` as the interrupt.
  Without it, pause and resume are refused with `StreamStateConflictException`.
- **Pause**: `enqueueInterrupt(loop(pauseClip))`. The interrupt starts at the media's next key frame. The
  state goes to PAUSE as today, with the seek time computed from the clock, so the end time comes out right
  on resume.
- **Resume**: `cancel()`, so the loop stops at its next key frame and the media carries on from the key frame
  it was held at. The state returns to ONLINE with a new end time, as today.
- **Race guard** (server side, no library change): `cancel()` with no interrupt playing cancels the *media*.
  The pause loop is therefore wrapped in a small `MTSSource` that completes a future when its first packet is
  read. Resume waits for that future (off the event loop) before calling `cancel()`. A stop during pause
  just stops the playout.
- Tests: pause then resume plays media → clip → media, with the media continuing (not restarting). An immediate
  pause-then-resume never cancels the media.

## Intro and outro clips (with live HLS on)

Optional clips, set in config, used for every stream. Per-media or per-start overrides are left for later.

- The playout source is a `ProgMTSSource` (`MTSSources.program()`), wrapped in `InterruptableMTSSource` so pause
  works anywhere, including during the intro or outro:
  ```java
  MTSSources.program().setFixContinuity(true)
      .addSource("intro", intro)                   // when configured
      .addSource("media", hls).buffer(N)           // read ahead during the intro
      .thenRun(() -> log.info("media finished"))   // logging only
      .addSource("outro", outro)                   // when configured
      .noLoop().build();
  ```
  Each source boundary is a source start, so the Streamer splices there, and `HLSSink` marks the discontinuity.
  - `thenRun` tasks run ahead of the output by the Streamer's buffer, so they are used for logging only, never for
    state changes.
- Clip durations are needed for timing:
  - for an HLS playlist, the sum of its `EXTINF`;
  - for a `.ts` file, the PCR span, measured once at startup.
  - A clip that can't be read or measured is logged and skipped, and the stream plays without it.
- **The intro is a countdown to the requested start.** The media begins at `startAt + delay`, as it does today.
  - Playout begins one intro duration earlier, so a countdown clip ends as the media starts.
  - If that moment has already passed (for example, a start with no `startAt`), playout begins now, and the
    media starts once the intro ends.
  - A Vert.x timer starts the playout at the right moment, and the playout stays OFFLINE-safe if the stream is
    stopped before then.
- **Published state:**
  - `startTime` is when playout (the intro) begins. The frontend already shows "The stream will start in …"
    until then and plays the live playlist from then.
  - `endTime` is the media's start + its duration + the outro's duration, so the existing OFFLINE timer fires
    after the outro.
  - `mediaDuration` is the media's own duration.
- Tests:
  - the source order is intro → media → outro;
  - the playout start is moved back by the intro duration, or starts now when that moment has passed;
  - the end time includes the outro;
  - a missing clip is skipped.

## On-screen text through WebVTT subtitles (with live HLS on)

Operators can put text on the viewers' screens. The text is sent as WebVTT cues on the live stream's subtitle track, so it
stays in step with the video: every viewer sees it at the same point in the stream, whatever their delay.

- **Sink:** `HLSSink` is built with `.subtitles(textLanguage, textName)`. The library writes `subs.m3u8` and
  `subs_N.vtt`, and lists the track in `master.m3u8` with `DEFAULT=YES,AUTOSELECT=YES`.
- **Cue timing:** cue times are on the library Streamer's output clock.
  - `LivePlayout.showText(text, duration)` adds `new VTTCue(t, t + duration, text)`, where
    `t = streamer.getOutputTime() + 0.5 s`. The 0.5 s margin lets the cue reach its interval before the sink writes
    that interval out (`subtitleDelay`, default 2 s).
  - The text shows on the video that is being output when it is sent, and viewers see it when their player gets there.
- **Cleaning the text** (WebVTT has rules):
  - `&`, `<` and `>` are escaped;
  - `-->` is refused;
  - CR/LF are normalized, blank lines are collapsed, and there are at most 3 lines;
  - the length is capped (500 characters);
  - empty text is refused.
- **Ways to send text:**
  - API: `POST /stream/text` `{ "text": "...", "duration": <seconds, optional> }`. It has the same auth as the
    other `/stream/*` commands. It is a new `TextCommandHandler`, plus `StreamTextRequest` in
    `models/stream/request`. It returns 409 when no live playout is running.
  - JMX: `StreamerMBean.showText(String text, long durationMillis)`, so scripts and Quartz jobs can use it.
  - Quartz: a new `StreamTextJob` (a new file in `scheduling/jobs`, job data `text` and `duration`). No existing
    scheduler file changes.
- **Frontend:** `StreamVideo.vue` imports `hls.light.js`, which leaves subtitle support out. Switch to the full
  `hls.js` build, and make sure the default subtitle track is shown (`subtitleDisplay`, and the video.js text-track
  display). Safari's native HLS shows `DEFAULT`/`AUTOSELECT` tracks by itself.
- **Not covered:** cue positioning and styling (the library's `VTTCue` has no cue settings), and text while live HLS is off.
- **Tests:**
  - text cleaning;
  - cue timing against a fake output clock;
  - the API handler (auth, 409 with no playout, validation);
  - an integration test checking a sent text appears in a `subs_N.vtt` with the right times.
  - Smoke test: send text and see it on screen in Chrome/Firefox (hls.js) and, if available, Safari.
