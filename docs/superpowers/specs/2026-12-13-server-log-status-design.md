# Server Log: no connection noise, and a connection status line

## Intent

Every time the dashboard's Server Log tab connects (on opening, and on every reconnect), two lines of noise land in the log: "Start", which the server writes as the stream's first bytes, and "log listener from …", which the handler logs at info. The operator doesn't need either. What they do want to know is whether the log is connected, so it's shown as a status line instead.

## Goals

- **No "Start":** the stream carries only log output.
- **No "log listener from" lines** in the dashboard log.
- **A status line** beside the Clear Log button:
  - `● Connected` once the server accepts the connection;
  - `● Reconnecting…` while it's down or retrying;
  - `● Refused: check the API key` when the key is rejected.

## Non-goals

- No change to which events reach the dashboard log, beyond the listener line.
- No change to the log viewer itself.

## Anti-goals

- A refused request must not put the server's reply text ("Unauthorized") into the log.
- No reconnect storm: every reconnect waits about 1 s, including after a clean end.

## Approaches

1. **Flush headers with `writeHead()`; the client treats an accepted response as connected (chosen).** The server stops writing "Start" and calls Vert.x 5's `HttpServerResponse.writeHead()` so the response headers reach the browser at once.
2. **Keep "Start" as a marker and strip it in the client.** Rejected: it's a protocol quirk that every client must know about, and it still costs a line of output per connection.
3. **Filter the listener line out of the dashboard appender only.** Rejected: the dashboard appender is root logging's only appender (the console appender is commented out in `Main`), so a filter achieves nothing a lower level doesn't, at more cost.

## Design

- **Server (`LogFetchHandler`):**
  - replace `response.write("Start\r\n")` with `response.writeHead()`;
  - log "log listener from {}" at debug instead of info. Root logging is at INFO, so it no longer appears.
- **Client:** a helper, `dashboard/serverLog.js`, modelled on `scheduling/events.js` and `serverStatus.js`.
  - `followServerLog(store, {onText, onState}, {fetchImpl, retryMs = 1000})` returns `stop()`.
  - It calls `onState('connected')` when the response is ok, `onState('reconnecting')` when the stream ends or fails, and `onState('refused')` on 401 or 403. Each of the last two is followed by a retry after `retryMs`.
  - It calls `onText(chunk)` with the decoded text of an accepted stream only. A refused response's body is never read into the log.
- **ServerLog.vue:**
  - it uses the helper, appending text to `log`;
  - it shows the status line beside Clear Log (green, amber or red dot; text as above);
  - it drops the "log read error" pop-up;
  - it stops following in `beforeDestroy`.
- **Version:** 0.8.6 → 0.8.7 (a patch).

## Left to the builder

- The exact dot colours (Bootstrap's success, warning and danger text classes are fine).
- The initial state before the first response arrives: show `Reconnecting…`, worded as `Connecting…` on the first attempt.
