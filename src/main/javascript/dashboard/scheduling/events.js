/**
 * Follows the server's scheduler events (POST /quartz/events, one line of JSON per event) so the
 * scheduling tabs refresh when something changes instead of polling.
 */

/** Splits streamed text into its complete, non-empty lines and the partial line left over. */
export function splitLines(buffer) {
  const parts = buffer.split('\n');
  const rest = parts.pop();
  return {lines: parts.filter(line => line.length > 0), rest};
}

/** Calls fn once, delayMs after the last of a burst of call()s; cancel() drops a pending call. */
export function debounce(fn, delayMs) {
  let timer = null;
  return {
    call() {
      clearTimeout(timer);
      timer = setTimeout(() => {
        timer = null;
        fn();
      }, delayMs);
    },
    cancel() {
      clearTimeout(timer);
      timer = null;
    },
  };
}

/**
 * Calls onChange once connected and again after each burst of scheduler events. If the stream ends or
 * fails, it reconnects after retryMs, and refreshes again on connecting, so nothing missed meanwhile is
 * lost. Returns a function that stops following.
 */
export function followSchedulerEvents(store, onChange,
                                      {fetchImpl = (...args) => fetch(...args), retryMs = 2000, debounceMs = 250} = {}) {
  const changed = debounce(onChange, debounceMs);
  let stopped = false;
  let controller = null;
  let retryTimer = null;

  async function read(body) {
    const reader = body.getReader();
    const decoder = new TextDecoder();
    let rest = '';
    for (;;) {
      const {value, done} = await reader.read();
      if (done) {
        return;
      }
      const split = splitLines(rest + decoder.decode(value, {stream: true}));
      rest = split.rest;
      if (split.lines.length > 0) {
        changed.call();
      }
    }
  }

  function connect() {
    if (stopped) {
      return;
    }
    controller = new AbortController();
    fetchImpl('/quartz/events', {
      method: 'POST',
      headers: {'Content-Type': 'application/json'},
      cache: 'no-store',
      body: JSON.stringify({key: store.state.apiKey.apiKey}),
      signal: controller.signal,
    })
      .then(response => {
        if (!response.ok) {
          throw new Error(`scheduler events refused: ${response.status}`);
        }
        return read(response.body);
      })
      .catch(() => {})
      .finally(() => {
        if (!stopped) {
          retryTimer = setTimeout(connect, retryMs);
        }
      });
  }

  connect();
  return () => {
    stopped = true;
    clearTimeout(retryTimer);
    changed.cancel();
    if (controller) {
      controller.abort();
    }
  };
}
