// When to load and play the stream, and where playback should be.
// `stream` is the Vuex stream state. Times are epoch milliseconds.

const PRELOAD_LEAD_MS = 30_000;
const PRELOAD_SPREAD_MS = 15_000;
const STALLED_LOAD_MS = 10_000;

/**
 * How long before the start this viewer should begin preloading. It differs between viewers so that they don't all
 * start downloading at the same moment.
 */
export function choosePreloadLead(random = Math.random) {
  return PRELOAD_LEAD_MS + random() * PRELOAD_SPREAD_MS;
}

export function isRunning(stream, now) {
  return stream.status === 'ONLINE' // stream is online
    && now - stream.startTime >= 0 // stream has started
    && (!stream.endTime || now - stream.endTime < 0); // stream hasn't ended yet
}

/** Whether a pre-recorded stream is about to start. A live stream may have nothing to load before it starts. */
export function shouldPreload(stream, now, leadMs) {
  const untilStart = stream.startTime - now;
  return stream.status === 'ONLINE' && !stream.live && untilStart > 0 && untilStart <= leadMs;
}

/**
 * Whether to abandon a preload when the stream starts, and load again. An error may be one that nothing will retry.
 * Otherwise a load that has had plenty of time is probably waiting between retries, which can take several seconds.
 * A load that began recently is left to finish, and anything already buffered is kept.
 */
export function shouldReload({buffered, failed, loadingMs}) {
  return !buffered && (failed || loadingMs > STALLED_LOAD_MS);
}

/** Where playback of a pre-recorded stream should be, in seconds. Before the start, that is where it will begin. */
export function expectedPosition(stream, now) {
  return (Math.max(now - stream.startTime, 0) + (stream.seekTime || 0)) / 1000;
}

/**
 * How far ahead of where it should be a viewer's playback is, in seconds; negative if it is behind. Null if there is
 * nothing to compare: the viewer has no position, or the stream is live or isn't running.
 */
export function playbackOffset(stream, position, at) {
  if (position == null || at == null || stream.live || !isRunning(stream, at)) {
    return null;
  }
  return position - expectedPosition(stream, at);
}
