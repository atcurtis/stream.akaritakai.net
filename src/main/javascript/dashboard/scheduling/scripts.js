// Saved-script helpers for the Script tab.

function sameKey(a, b) {
  return (a.group || 'DEFAULT') === (b.group || 'DEFAULT') && a.name === b.name;
}

/** True when saving under key would replace a saved script other than the one loaded in the editor. */
export function overwritesOtherScript(key, loadedKey, saved) {
  if (loadedKey && sameKey(key, loadedKey)) {
    return false;
  }
  return saved.some(script => sameKey(script, key));
}

/** The Script tab's timeout box, in seconds, as milliseconds: undefined (no limit) when blank, null if invalid. */
export function toTimeoutMs(seconds) {
  const text = String(seconds == null ? '' : seconds).trim();
  if (!text) {
    return undefined;
  }
  const ms = Math.round(Number(text) * 1000);
  return Number.isSafeInteger(ms) && ms > 0 ? ms : null;
}

// What the server returns for a script whose last statement has no value, such as print(). The script
// engine has already turned undefined into this string, so a script returning 'undefined' looks the same.
const NO_VALUE = 'undefined';

function asLine(text) {
  return text.endsWith('\n') ? text : text + '\n';
}

/**
 * The text the Script tab adds to its output panel for one /quartz/execute result:
 * what the script printed, then whether it succeeded, then its value or error message.
 */
export function formatRunResult(result) {
  let text = result.stdout ? asLine(result.stdout) : '';
  text += 'success: ' + result.success + '\n';
  if (result.success) {
    if (result.output != null && result.output !== NO_VALUE) {
      text += asLine(String(result.output));
    }
  } else {
    text += 'error: ' + ((result.exception && result.exception.message) || '(no message)') + '\n';
  }
  return text;
}
