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

/**
 * Keeps estimating how far ahead the server's clock is, calling onOffset after each answer. There is never more than
 * one request in flight: the next is planned once the last is answered or fails.
 * @param ask takes an AbortSignal, and resolves to the server's time or rejects
 * @param readClocks reads this clock, as for clockStepped
 * @return call this often. If this clock has changed, it gives up on any request in flight and asks afresh.
 */
export function followServerClock({ask, readClocks, onOffset, setTimer = (fn, ms) => setTimeout(fn, ms)}) {
  let clocks = readClocks();
  let samples = [];
  let startAfresh = false;
  let current = null; // the latest request; timers and answers of earlier ones are ignored

  function request() {
    const mine = current = new AbortController();
    const sent = readClocks().wall;
    ask(mine.signal).then(serverTime => {
      if (mine === current) {
        samples = addSample(startAfresh ? [] : samples, clockSample(sent, serverTime, readClocks().wall));
        startAfresh = false;
        onOffset(bestOffset(samples));
      }
    }).catch(() => {}).then(() => {
      if (mine === current) {
        setTimer(() => {
          if (mine === current) {
            request();
          }
        }, sampleDelay(startAfresh ? 0 : samples.length));
      }
    });
  }

  request();
  return () => {
    const read = readClocks();
    if (clockStepped(clocks, read)) {
      clocks = read;
      startAfresh = true;
      current.abort();
      request();
    }
  };
}
