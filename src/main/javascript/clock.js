// Estimates how far the server's clock is ahead of this one. Times are milliseconds.

const MAX_SAMPLES = 11;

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
