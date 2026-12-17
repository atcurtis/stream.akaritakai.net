import axios from 'axios';
import {addSample, bestOffset, clockSample} from '../clock.js';

const SAMPLE_INTERVAL_MS = 5000;

const state = {
  current: new Date().getTime(),
  samples: []
};

const getters = {
  now(state, getters) {
    return state.current + getters.offset;
  },
  offset(state) {
    return bestOffset(state.samples);
  }
}

const mutations = {
  updateTime(state) {
    state.current = new Date().getTime();
  },
  addSample(state, sample) {
    state.samples = addSample(state.samples, sample);
  }
};

const actions = {
  start ({ commit }) {
    setInterval(() => {
      commit('updateTime');
    }, 10);
    setInterval(() => {
      const sent = new Date().getTime();
      // An answer held up for longer would say little about the server's clock, and they would pile up
      axios.get('/time', {timeout: SAMPLE_INTERVAL_MS}).then(response => {
        commit('addSample', clockSample(sent, response.data, new Date().getTime()));
      }).catch(() => {}); // try again next time
    }, SAMPLE_INTERVAL_MS);
  }
};

export const time = {
  namespaced: true,
  state,
  getters,
  mutations,
  actions
};
