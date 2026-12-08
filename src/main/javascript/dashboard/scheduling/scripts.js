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
