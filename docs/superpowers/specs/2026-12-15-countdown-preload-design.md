# Preload recorded media during the countdown

## Intent

Reduce the delay viewers see when a countdown reaches zero. Today the player
is only created at that moment, so every viewer then loads the player code, the
playlists and the first segments before anything plays.

## Goals

- With a normal connection, playback starts at zero from data already buffered.
- Streams that start partway in buffer the part that will be shown, not the
  beginning. This includes a paused stream resumed with a delay.
- Viewers don't all start downloading at the same instant.

## Non-goals

- Keeping viewers in tighter sync than today.
- Live streams: there may be nothing to load before the start.
- Getting around browser autoplay rules. The muted fallback stays as it is.
- Server changes. `/stream/status` already sends `playlist`, `startTime`,
  `seekTime` and `live` as soon as the stream is scheduled.

It must never play sound or show picture before zero, and a failed preload must
never leave a viewer worse off than today.

## Approaches

1. **Create the real player early, behind the countdown (chosen).** The same
   player and buffer carry through zero, so nothing is loaded twice.
2. **Fetch the first segments into the HTTP cache.** Leaves the player alone,
   but depends on cache headers, has to guess which quality hls.js will pick,
   and still pays for creating the player at zero.
3. **Only set `preload: 'auto'`.** Not enough: the player doesn't exist until
   zero, and hls.js ignores `preload`.

## Design

**When to preload.** A new module, `src/main/javascript/playback.js`, holds the
decisions as plain functions so they can be tested without a browser. Preload
when the status is `ONLINE`, the stream is not live, and the start is in the
future but no further away than the lead time. The lead time is 30 s plus a
random 0-15 s, chosen once per page load. A countdown shorter than that preloads
immediately.

**`Stream.vue`.** Mounts `StreamVideo` when the stream is preloading or running,
and keeps that same instance through zero. Until zero, `StreamLoader` covers it
with an opaque layer. The player is covered rather than `display: none`, in case
a browser declines to load hidden video. The covered player can't be reached by
mouse or keyboard.

**`StreamVideo.vue`.** Creation and starting become separate steps:

- *On creation:* set `preload: 'auto'` and `autoplay: false`, then set the source.
  Give hls.js the expected position as `startPosition`. With Apple's native
  player, seek once the metadata has loaded.
- *At zero:* call the existing `playStream()`. A viewer who arrives after the
  start does both steps at once, as today.
- *After `play()` succeeds:* seek only if the position is more than 0.5 s off.
  Today it always seeks, which could discard the benefit of the buffer.

**Before zero, nothing else may start playback.** The `error` and
`fullscreenchange` handlers call `playStream()` today. Before zero, an error
only attempts recovery, and a fullscreen change does nothing. If the preload is
still broken at zero, the source is loaded afresh, which is today's behaviour.
Broken means nothing is buffered, and either an error was reported or loading
began more than 10 s ago (hls.js can wait 8 s between silent retries).

**Telemetry.** Quality, position and mute state are not reported until zero, so
the dashboard doesn't count waiting viewers as watching.

**Schedule changes before zero.**

| Change | Result |
|---|---|
| Stopped or paused | Player is discarded |
| Different playlist | Player is replaced |
| Different seek time | Source is reloaded at the new position |
| Start moved, still within the lead time | Player is kept |
| Start moved beyond the lead time | Player is discarded and preloads again later |

## Limits

- iOS treats `preload` as a hint, so iPhones and iPads may gain little.
- hls.js buffers up to 40 MB or 30 s, whichever is longer. A viewer who leaves
  during the last 45 s has downloaded that for nothing.
- To help these early requests, an operator's `/stream/prefetch` should finish at
  least 45 s before the start.

## Testing

- Node tests for `playback.js`: lead time bounds, live streams, paused and
  offline, short countdowns, the exact start, late arrivals, and the expected
  position with a seek time.
- In a browser against a local server, with a scheduled recorded clip: segments
  are requested before zero, from the seek position; nothing plays before zero;
  no player is recreated at zero. Compare the time from zero to the first
  playing frame before and after the change, on a throttled connection.
- Stop the stream, and change its seek time, during the preload.
- iOS needs a check on a real device; it can't be covered here.

## Release

This reworks how existing playback starts, so the PR bumps the patch version
(0.8.21 to 0.8.22 as of writing).
