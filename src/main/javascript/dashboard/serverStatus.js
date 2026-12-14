/*
 * Follows the server's stats (POST /server/status, one line of JSON per sample, which needs the API key) for
 * the Stream Status tab, and formats them for its rows.
 */
import {splitLines} from './scheduling/events.js';

const UNITS = ['KB', 'MB', 'GB', 'TB'];

/** Bytes in binary units: one decimal below 10 ("1.0 GB"), a whole number from 10 up ("412 MB"). */
export function formatBytes(bytes) {
  if (bytes < 1024) {
    return `${bytes} B`;
  }
  let value = bytes;
  let unit = -1;
  while (value >= 1024 && unit < UNITS.length - 1) {
    value /= 1024;
    unit++;
  }
  return `${value < 10 ? value.toFixed(1) : Math.round(value)} ${UNITS[unit]}`;
}

/** Days, hours and minutes, leaving out leading zero units: "3d 4h 12m", "4h 12m", "12m", "0m". */
function formatUptime(ms) {
  const totalMinutes = Math.floor(ms / 60000);
  const days = Math.floor(totalMinutes / (24 * 60));
  const hours = Math.floor(totalMinutes / 60) % 24;
  const minutes = totalMinutes % 60;
  if (days > 0) {
    return `${days}d ${hours}h ${minutes}m`;
  }
  return hours > 0 ? `${hours}h ${minutes}m` : `${minutes}m`;
}

/** The text of each server row; every value is empty when there's no sample. */
export function describeStats(stats) {
  if (!stats) {
    return {heap: '', nonHeap: '', threads: '', gc: '', uptime: '', version: ''};
  }
  const heap = stats.heapMax > 0
    ? `${formatBytes(stats.heapUsed)} used of ${formatBytes(stats.heapMax)} (${Math.round(100 * stats.heapUsed / stats.heapMax)}%)`
    : `${formatBytes(stats.heapUsed)} used`;
  return {
    heap,
    nonHeap: formatBytes(stats.nonHeapUsed),
    threads: String(stats.threads),
    gc: `${stats.gcCount} collections, ${stats.gcTimeMs} ms total`,
    uptime: formatUptime(stats.uptimeMs),
    version: stats.version == null ? '' : String(stats.version),
  };
}

/**
 * Calls onSample with each sample as it arrives, and with null when the stream ends, fails or is refused, so
 * stale figures aren't shown; it then reconnects after retryMs. A connection that has sent nothing for staleMs
 * (three of the server's 5 s periods) is treated as dead, since a silently dropped one never ends on its own.
 * Returns a function that stops following.
 */
export function followServerStatus(store, onSample,
                                   {fetchImpl = (...args) => fetch(...args), retryMs = 2000, staleMs = 15000} = {}) {
  let stopped = false;
  let controller = null;
  let retryTimer = null;
  let staleTimer = null;

  function watch(current) {
    clearTimeout(staleTimer);
    staleTimer = setTimeout(() => current.abort(), staleMs);
  }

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
      for (const line of split.lines) {
        let sample;
        try {
          sample = JSON.parse(line);
        } catch {
          continue; // not a sample
        }
        if (!stopped) {
          watch(controller);
          onSample(sample);
        }
      }
    }
  }

  function connect() {
    if (stopped) {
      return;
    }
    controller = new AbortController();
    watch(controller);
    fetchImpl('/server/status', {
      method: 'POST',
      headers: {'Content-Type': 'application/json'},
      cache: 'no-store',
      body: JSON.stringify({key: store.state.apiKey.apiKey}),
      signal: controller.signal,
    })
      .then(response => {
        if (!response.ok) {
          throw new Error(`server status refused: ${response.status}`);
        }
        return read(response.body);
      })
      .catch(() => {})
      .finally(() => {
        clearTimeout(staleTimer);
        if (!stopped) {
          onSample(null);
          retryTimer = setTimeout(connect, retryMs);
        }
      });
  }

  connect();
  return () => {
    stopped = true;
    clearTimeout(retryTimer);
    clearTimeout(staleTimer);
    if (controller) {
      controller.abort();
    }
  };
}
