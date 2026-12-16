/*
 * Follows the server's log (POST /log/fetch, which needs the API key) for the Server Log tab, reporting the
 * log's text and the state of the connection.
 */

/**
 * Calls onText with each piece of log text, and onState with 'connecting' (before the first attempt only),
 * 'connected', 'reconnecting' (the stream ended or failed) or 'refused' (the key was rejected; the reply is
 * never shown as log text). After reconnecting or refused, it tries again after retryMs. There's no idle
 * timeout: a quiet log is normal. Returns a function that stops following.
 */
export function followServerLog(store, {onText, onState},
                                {fetchImpl = (...args) => fetch(...args), retryMs = 1000} = {}) {
  let stopped = false;
  let controller = null;
  let retryTimer = null;

  function report(state) {
    if (!stopped) {
      onState(state);
    }
  }

  async function read(body) {
    const reader = body.getReader();
    const decoder = new TextDecoder();
    for (;;) {
      const {value, done} = await reader.read();
      const text = done ? decoder.decode() : decoder.decode(value, {stream: true});
      if (text && !stopped) {
        onText(text);
      }
      if (done) {
        return;
      }
    }
  }

  function connect() {
    if (stopped) {
      return;
    }
    controller = new AbortController();
    let refused = false;
    fetchImpl('/log/fetch', {
      method: 'POST',
      headers: {'Content-Type': 'application/json'},
      cache: 'no-store',
      body: JSON.stringify({key: store.state.apiKey.apiKey}),
      signal: controller.signal,
    })
      .then(response => {
        if (response.status === 401 || response.status === 403) {
          refused = true;
          if (response.body) {
            response.body.cancel().catch(() => {});
          }
          return undefined;
        }
        if (!response.ok) {
          throw new Error(`server log refused: ${response.status}`);
        }
        report('connected');
        return read(response.body);
      })
      .catch(() => {})
      .finally(() => {
        report(refused ? 'refused' : 'reconnecting');
        if (!stopped) {
          retryTimer = setTimeout(connect, retryMs);
        }
      });
  }

  report('connecting');
  connect();
  return () => {
    stopped = true;
    clearTimeout(retryTimer);
    if (controller) {
      controller.abort();
    }
  };
}
