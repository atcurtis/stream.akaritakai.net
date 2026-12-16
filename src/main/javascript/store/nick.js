const state = {
  nick: null,
  nickError: null // why the server refused our last nick, shown in the nick picker
};

const mutations = {
  setNick(state, newNick) {
    state.nick = newNick;
    state.nickError = null;
  },
  nickRejected(state, reason) {
    state.nick = '';
    state.nickError = reason;
  }
};

const actions = {
  setNick(context, newNick) {
    context.commit('setNick', newNick);
  },
  nickRejected(context, reason) {
    context.commit('nickRejected', reason);
  }
};

export const nick = {
  namespaced: true,
  state,
  mutations,
  actions
};
