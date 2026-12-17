import axios from 'axios';
import {followServerClock} from '../clock.js';

const TIMEOUT_MS = 5000; // an answer that takes longer says little about the server's clock

const state = {
  current: new Date().getTime(),
  offset: 0
};

const getters = {
  now(state) {
    return state.current + state.offset;
  },
  offset(state) {
    return state.offset;
  }
}

const mutations = {
  updateTime(state) {
    state.current = new Date().getTime();
  },
  updateOffset(state, offset) {
    state.offset = offset;
  }
};

const actions = {
  start ({ commit }) {
    const checkClock = followServerClock({
      ask: signal => axios.get('/time', {timeout: TIMEOUT_MS, signal}).then(response => response.data),
      readClocks: () => ({wall: new Date().getTime(), steady: performance.now()}),
      onOffset: offset => commit('updateOffset', offset)
    });
    setInterval(() => {
      checkClock();
      commit('updateTime');
    }, 10);
  }
};

export const time = {
  namespaced: true,
  state,
  getters,
  mutations,
  actions
};
