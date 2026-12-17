const state = {
  volumePref: 1, // 100% volume
  chatShownPref: true,
  resyncPref: true // jump back when playback falls behind or gets ahead
};

const mutations = {
  setVolumePref(state, newVolumePref) {
    state.volumePref = newVolumePref;
  },
  setChatShownPref(state, newChatShownPref) {
    state.chatShownPref = newChatShownPref;
  },
  setResyncPref(state, newResyncPref) {
    state.resyncPref = newResyncPref;
  }
};

const actions = {
  setVolumePref(context, newVolumePref) {
    context.commit('setVolumePref', newVolumePref);
  },
  setChatShownPref(context, newChatShownPref) {
    context.commit('setChatShownPref', newChatShownPref);
  },
  setResyncPref(context, newResyncPref) {
    context.commit('setResyncPref', newResyncPref);
  }
};

export const prefs = {
  namespaced: true,
  state,
  mutations,
  actions
};
