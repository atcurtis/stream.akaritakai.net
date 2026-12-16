import {DateTime} from 'luxon';

/**
 * Reads the Start At box: a 24-hour time in the browser's time zone, such as 09:00 or 21:00. Returns when it next
 * comes round, in milliseconds since the epoch, or null if the box is empty. Throws an Error to show the user if it
 * can't be read.
 */
export function parseStartAt(text, now = DateTime.now()) {
  const value = (text ?? '').trim();
  if (value === '') {
    return null;
  }
  const time = DateTime.fromFormat(value, 'HH:mm');
  if (!time.isValid) {
    throw new Error(`Start At can't be "${value}". Type a 24-hour time such as 09:00 or 21:00.`);
  }
  const next = now.set({hour: time.hour, minute: time.minute, second: 0, millisecond: 0});
  return (next > now ? next : next.plus({days: 1})).toMillis();
}
