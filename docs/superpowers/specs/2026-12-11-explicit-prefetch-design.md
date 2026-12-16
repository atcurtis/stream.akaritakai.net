# Explicit stream prefetch (#296)

## Why

The prefetch seeds the Squid proxy cache with a stream's opening segments. For a timed start, that has to happen 10–30 seconds before the start time. Today it runs inside `startStream`, which can't be called while the previous item is still playing, so the cache is seeded too late or not at all. It also ignores `seekTime`, so it seeds the wrong segments.

## Approaches

- **Explicit prefetch call (chosen).** The caller asks for a prefetch when it wants one, usually about 30 seconds before the start. This works while anything is playing, and the start request no longer waits for it.
- **Automatic lead from the scheduler** (prefetch a set time before each play trigger). Not chosen. The user preferred the explicit call, and a scheduler trigger can still use the new `StreamPrefetch` job.
- **Keeping the prefetch in `startStream` as well.** Rejected by the user. With an explicit call it's redundant, and it delays the start.

## Design

- **`PrefetchMedia.prefetch(playlist, seekTime)`**
  - Loads the master and variant playlists, then returns. It throws if a playlist can't be loaded: any status other than 200, a parse error, or a 5-second timeout.
  - In the background it fetches `proxyReadAhead` segments for each variant, starting at the segment that contains `seekTime`. That segment is found by adding up `#EXTINF` durations.
  - A seek time past the end fetches nothing. A null seek time means from the start.
- **`StreamerMBean.prefetchStream(StreamPrefetchRequest{name, seekTime})`**
  - Looks up the media's metadata and prefetches its playlist.
  - Allowed in any stream state.
  - Ignores the seek time for live media.
- **`startStream`** no longer prefetches.
- **Ways to call it:**
  - `POST /stream/prefetch` with `{key, name, seekTime?}`, which needs the API key.
  - The admin CLI command `stream prefetch [--seekTime D] <name>`.
  - `streamer.prefetchStream(...)` from scripts.
  - A `StreamPrefetch` scheduler job, with job data `streamName` and `seekTime`.
- **Fix:** the admin CLI's `stream start` and `stream resume` send `opt.delay` as the seek time.
- **Version:** 0.6.1 → 0.6.2, a patch bump: this improves the existing prefetch rather than adding a feature.

## Left to the builder

Log wording, HTTP response text, and test fixtures.
