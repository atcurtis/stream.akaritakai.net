import Vue from 'vue';
import Vuex from 'vuex';
import createPersistedState from 'vuex-persistedstate';
import createMutationsSharer from 'vuex-shared-mutations';

import { stream } from './stream';
import { time } from './time';
import { nick } from './nick';
import { chat } from './chat';
import { telemetry } from './telemetry';
import { prefs } from './prefs';
import { keepTabId, nickRefused, saveNick, startingNick } from './tab';

Vue.use(Vuex);

const store = new Vuex.Store({
  modules: {
    stream,
    time,
    nick,
    chat,
    telemetry,
    prefs
  },
  plugins: [
    createPersistedState({
      paths: [
        'prefs.volumePref',
        'prefs.chatShownPref',
        'prefs.resyncPref'
      ]
    }),
    createMutationsSharer({
      predicate: [
        'prefs/setVolumePref',
        'prefs/setChatShownPref',
        'prefs/setResyncPref'
      ]
    })
  ]
});

// Start recording time changes
store.dispatch('time/start').then(_ => {});

function generateUUID() {
  return ([1e7]+-1e3+-4e3+-8e3+-1e11).replace(/[018]/g, c =>
    (c ^ crypto.getRandomValues(new Uint8Array(1))[0] & 15 >> c / 4).toString(16)
  );
}

// The id and nick are this tab's own, so they aren't persisted or shared with the plugins above
store.dispatch('telemetry/setId', keepTabId(sessionStorage, window, generateUUID)).then(_ => {});
store.dispatch('nick/setNick', startingNick(sessionStorage, localStorage, store.state.nick.nick)).then(_ => {});
store.subscribe((mutation, state) => {
  if (mutation.type === 'nick/setNick') {
    saveNick(sessionStorage, localStorage, state.nick.nick);
  } else if (mutation.type === 'nick/nickRejected') {
    nickRefused(sessionStorage);
  }
});

export default store;
