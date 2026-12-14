# Stream Status: steady rows and server stats

## Intent

The dashboard's Stream Status tab is where the operator looks to see what the server is doing. It has two gaps:

1. **Rows jump.** Media Name, Media Position and Stream Starts In appear and disappear as a stream starts, plays and stops, so the table changes shape under the reader.
2. **No server health.** Nothing shows how the server itself is doing, such as whether its memory is climbing during a stream. The server already has the numbers (JVM management beans), but nothing on the dashboard shows them.

The user treats both as plugging a gap, not as a new feature: a patch bump.

## Goals

- **Steady rows:** every row is always shown. A row with no data has an empty value.
- **Server rows:** Stream Status shows the server's state, refreshed while the tab is open:

  ```
  Heap Memory     412 MB used of 1.0 GB (40%)
  Non-heap        96 MB
  Threads         48
  GC              12 collections, 210 ms total
  Uptime          3d 4h 12m
  Server Version  0.8.6
  ```

- **Admin only:** the stats reach the dashboard over their own stream, which needs the API key.

## Non-goals

- No history or charts, only the current values.
- Nothing is added to the public stream websocket that viewers use.
- No new metrics collection. The existing Micrometer/JMX setup is unchanged.

## Anti-goals

- Server internals must never be readable without the API key.
- The new rows mustn't jump either: if the stats stream is down, they stay in place with empty values.

## Approaches

1. **Chunked JSON-lines stream over POST (chosen).** This is the same pattern as the Scheduling tab's `POST /quartz/events` (`SchedulerEventsHandler`, `scheduling/events.js`): the key is checked once, and the server writes one JSON line per update.
2. **Authenticated websocket.** The key would have to go in the URL (which leaks into logs) or in a first message (a new auth pattern for this server). No gain over (1).
3. **Polling, like the Viewers tab's `/telemetry/fetch`.** Not the stream the user asked for, and each poll repeats the request and the key check.

## Design

- **Server:** `POST /server/status` with `{key}`, checked like the other admin requests.
  - **Response:** 200, chunked, `application/x-ndjson`, `Cache-Control: no-store`. It writes one sample straight away, then one every 5 seconds from a Vert.x periodic timer.
  - **Stopping:** the timer is cancelled when the response closes, raises an exception, or a write fails.
- **Sample:** one JSON object, read from the standard management beans:
  - `heapUsed`, `heapMax` (bytes; `heapMax` is -1 when there's no limit) and `nonHeapUsed` (bytes), from `MemoryMXBean`;
  - `threads`, from `ThreadMXBean.getThreadCount()`;
  - `gcCount` and `gcTimeMs`, summed over the `GarbageCollectorMXBean`s, ignoring negative "unavailable" values;
  - `uptimeMs`, from `RuntimeMXBean`;
  - `version`, the build's version, as the `/version` chat command reports it.
- **Client:** a helper modelled on `scheduling/events.js`. It opens the stream with `fetch`, parses each line, calls back with the latest sample, reconnects after a pause if the stream ends or fails, and can be stopped. Stream Status starts it when mounted and stops it before it's destroyed.
- **Display:** the six rows go below Chat Status, formatted as in the sketch. Bytes are shown in binary units (MB, GB). The heap percentage is left out when `heapMax` is -1. Uptime is shown as days, hours and minutes.
- **Steady rows:** no row in the table has a `v-if`. Media Name is empty while the stream is stopped, because the store can keep the last name.
- **Version:** 0.8.5 → 0.8.6 (a patch, at the user's direction).

## Left to the builder

- Class and file names.
- How the version string is looked up, by reusing what `/version` uses.
- The exact reconnect delay, about 2 s like `events.js`.
