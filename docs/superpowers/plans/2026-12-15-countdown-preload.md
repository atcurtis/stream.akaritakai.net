# Countdown Preload Implementation Plan

**Goal:** Recorded media is already buffered when its countdown reaches zero.

**Architecture:** `playback.js` decides when to preload and where playback should
be. `Stream.vue` mounts the player during the preload, under the countdown, and
tells it when the stream has started. `StreamVideo.vue` loads on mount and plays
only once started.

**Spec:** [countdown preload design](../specs/2026-12-15-countdown-preload-design.md)

## Task 1: Timing functions

Files: `src/main/javascript/playback.js`, `src/test/javascript/playback.spec.js`

- [x] Write failing tests, then implement:
  - `choosePreloadLead(random = Math.random) -> ms`: 30000 up to 45000
  - `isRunning(stream, now) -> boolean`: the existing rule from `Stream.vue`
  - `shouldPreload(stream, now, leadMs) -> boolean`: `ONLINE`, not live, and
    starting within `leadMs` from now
  - `expectedPosition(stream, now) -> seconds`: `seekTime` before the start, then
    advancing with the clock; a missing `seekTime` counts as 0

`stream` is the Vuex `stream` state. Times are epoch milliseconds.

## Task 2: `StreamVideo.vue`

- [x] New boolean prop `started`. `playStream()` does nothing until it is true.
- [x] `loadStream()` sets the source with `startPosition`, which the hls.js
  handler passes to hls.js. Call it on mount, and again if `seekTime` changes
  before the start.
- [x] hls.js network retries before playback keep the start position.
- [x] When `started` becomes true: reload the source if the preload failed, then
  play.
- [x] Seek after `play()` only when more than 0.5 s off.
- [x] Report quality and mute state only once started.

## Task 3: `Stream.vue`

- [x] Mount the player when preloading or running, keyed by playlist.
- [x] Show the loader as an opaque cover until running; make the player `inert`.

## Task 4: Verify and release

- [x] Browser runs against a server with added latency, old build and new build:
  time from zero to playing, requests before zero, no early `play()`.
- [x] Browser runs: stop, seek change, failed preload, live stream, late arrival.
- [x] Node tests, lint, Maven tests; bump `pom.xml` to the next patch version.
