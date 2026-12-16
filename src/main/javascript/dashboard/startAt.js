import {DateTime} from 'luxon';

const FORMATS = ['H:mm', 'h:mm a', 'h:mma'];

/**
 * Reads the Start At box: a time of day in the browser's time zone, such as 15:45 or 3:45 pm. Returns when it next comes
 * round, in milliseconds since the epoch, or null if the box is empty. Throws an Error to show the user if it can't be read.
 */
export function parseStartAt(text, now = DateTime.now()) {
  const value = (text ?? '').trim();
  if (value === '') {
    return null;
  }
  for (const format of FORMATS) {
    // en-US, as am and pm are written differently in some languages
    const time = DateTime.fromFormat(value, format, {locale: 'en-US'});
    if (time.isValid) {
      const next = now.set({hour: time.hour, minute: time.minute, second: 0, millisecond: 0});
      return (next > now ? next : next.plus({days: 1})).toMillis();
    }
  }
  throw new Error(`Start At can't be "${value}". Type a time such as 15:45 or 3:45 pm.`);
}
