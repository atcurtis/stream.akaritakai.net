// When to load and play the stream, and where playback should be.
// `stream` is the Vuex stream state. Times are epoch milliseconds.

const PRELOAD_LEAD_MS = 30_000;
const PRELOAD_SPREAD_MS = 15_000;
const STALLED_LOAD_MS = 10_000;
const MAX_OFFSET_SECONDS = 2;
const CHECKS_IN_A_ROW = 3;
const MIN_RESYNC_WAIT_MS = 10_000;
const MAX_RESYNC_WAIT_MS = 160_000;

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

/**
 * Decides when a viewer that is playing in the wrong place should jump to the right one. It has to be too far out for
 * several checks in a row, so that a glitch doesn't interrupt it. Each jump that doesn't bring it back in sync, as on
 * a slow connection that has to buffer again after every jump, doubles the wait before the next.
 */
export class ResyncCheck {
  constructor() {
    this.tooFarOut = 0;
    this.inSync = 0;
    this.waitMs = MIN_RESYNC_WAIT_MS;
    this.nextJumpAt = -Infinity;
  }

  /**
   * Call regularly.
   * @param offset seconds ahead of (positive) or behind where it should be; null if there is nothing to compare
   * @param busy whether it is buffering or seeking, and so can't be judged
   * @param at the time now, in milliseconds, from a clock that only moves forwards
   */
  shouldJump({offset, busy, at}) {
    if (busy || offset == null) {
      this.tooFarOut = 0;
      this.inSync = 0;
      return false;
    }
    if (Math.abs(offset) <= MAX_OFFSET_SECONDS) {
      this.tooFarOut = 0;
      if (++this.inSync >= CHECKS_IN_A_ROW) {
        this.waitMs = MIN_RESYNC_WAIT_MS;
      }
      return false;
    }
    this.inSync = 0;
    if (++this.tooFarOut < CHECKS_IN_A_ROW || at < this.nextJumpAt) {
      return false;
    }
    this.tooFarOut = 0;
    this.nextJumpAt = at + this.waitMs;
    this.waitMs = Math.min(this.waitMs * 2, MAX_RESYNC_WAIT_MS);
    return true;
  }
}
