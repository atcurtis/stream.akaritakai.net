// Colours the server log by each event's level, with ANSI codes the dashboard's log viewer understands.

const COLOURS = {
  FATAL: '1;91', // bold bright red
  ERROR: '91', // bright red
  WARN: '93', // bright yellow
  DEBUG: '36', // cyan
  TRACE: '90', // grey
};

// The start of an event, from the dashboard log's pattern in Main, "%date{YYYY-MM-dd HH:mm:ss.SSS} %-5level - ...".
const EVENT_START = /^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}(?:[.,]\d+)? +(TRACE|DEBUG|INFO|WARN|ERROR|FATAL)\b/;

/**
 * A function that takes the log text as it arrives, in chunks, and returns it coloured. The viewer reads colours
 * one line at a time, so each line gets its own code. Lines that don't start an event, such as a stack trace, take
 * the colour of the event they belong to. A line split across chunks is returned once its end arrives.
 */
export function logColourer() {
  let pending = '';
  let colour = null;
  function colourLine(text) {
    const start = EVENT_START.exec(text);
    if (start) {
      colour = COLOURS[start[1]] || null;
    }
    const cr = text.endsWith('\r') ? '\r' : '';
    const body = cr ? text.slice(0, -1) : text;
    return (colour && body ? `\x1b[${colour}m${body}\x1b[0m` : body) + cr;
  }
  const colourChunk = chunk => {
    const lines = (pending + chunk).split('\n');
    pending = lines.pop();
    return lines.map(text => colourLine(text) + '\n').join('');
  };
  /** The line left without its end, coloured, for when the stream closes. */
  colourChunk.flush = () => {
    const rest = pending;
    pending = '';
    return rest ? colourLine(rest) : '';
  };
  return colourChunk;
}
