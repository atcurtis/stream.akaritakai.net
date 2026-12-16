// What belongs to one tab rather than to the whole browser: its id and its nick.
//
// Both are in sessionStorage, which lasts through reloads. But a duplicated tab starts with a copy
// of it, and two open tabs must never have the same id.

const ID_KEY = 'tabId';
const NICK_KEY = 'nick';

/**
 * This tab's id: the one it had before a reload, or else a new one. While the page is open the id is
 * only in memory, where a duplicated tab can't copy it. It is put in storage as the page goes away.
 */
export function keepTabId(session, page, newId) {
  const id = session.getItem(ID_KEY) || newId();
  session.removeItem(ID_KEY);
  page.addEventListener('pagehide', () => session.setItem(ID_KEY, id));
  page.addEventListener('pageshow', event => {
    if (event.persisted) { // the same page again, from the back/forward cache
      session.removeItem(ID_KEY);
    }
  });
  return id;
}

/**
 * The nick to start with: this tab's own ('' if it was given up or refused), or else the last one chosen
 * in any tab. Null if there is none: nobody needs a nick to watch.
 */
export function startingNick(session, local, formerNick) {
  if (formerNick && !local.getItem(NICK_KEY)) {
    local.setItem(NICK_KEY, formerNick); // earlier versions kept it elsewhere
  }
  if (session.getItem(NICK_KEY) === null && local.getItem(NICK_KEY)) {
    session.setItem(NICK_KEY, local.getItem(NICK_KEY)); // ours from now on, whatever the other tabs choose
  }
  return session.getItem(NICK_KEY);
}

/** Saves the viewer's choice. Giving the nick up ('') is one too, so new tabs then start without a nick. */
export function saveNick(session, local, nick) {
  session.setItem(NICK_KEY, nick || '');
  if (nick) {
    local.setItem(NICK_KEY, nick);
  } else {
    local.removeItem(NICK_KEY);
  }
}

/** The server refused this tab the nick. The viewer didn't give it up, so it stays remembered. */
export function nickRefused(session) {
  session.setItem(NICK_KEY, '');
}
