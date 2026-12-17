// Estimates how far the server's clock is ahead of this one. Times are milliseconds.

const MAX_SAMPLES = 11;
const FIRST_SAMPLES = 5;
const FIRST_DELAY_MS = 2000;
const DELAY_MS = 60_000;
const MAX_STEP_MS = 500;

/**
 * One answer from the server: sent and received are by this clock, serverTime by the server's. The server is taken to
 * have answered halfway through, so the estimate can be wrong by up to half of the round trip.
 */
export function clockSample(sent, serverTime, received) {
  return {offset: serverTime - (sent + received) / 2, roundTrip: received - sent};
}

/** The samples with another added, keeping only the latest. */
export function addSample(samples, sample) {
  return [...samples, sample].slice(-MAX_SAMPLES);
}

/** The offset of the quickest answer, which is the one that can be least wrong; 0 if there are none. */
export function bestOffset(samples) {
  return samples.reduce((best, sample) => best && best.roundTrip < sample.roundTrip ? best : sample, null)?.offset ?? 0;
}

/** How long to wait before asking again: often until there are a few samples to choose from, then rarely. */
export function sampleDelay(count) {
  return count < FIRST_SAMPLES ? FIRST_DELAY_MS : DELAY_MS;
}

/**
 * Whether this clock was changed between two readings, as when it is corrected or the computer sleeps, so that earlier
 * samples no longer hold. Each reading has the time of day and the time by a steady clock (performance.now()).
 */
export function clockStepped(before, after) {
  return Math.abs((after.wall - before.wall) - (after.steady - before.steady)) > MAX_STEP_MS;
}
