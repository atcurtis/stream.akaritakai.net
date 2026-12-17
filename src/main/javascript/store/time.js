import axios from 'axios';
import {addSample, bestOffset, clockSample, clockStepped, sampleDelay} from '../clock.js';

const TIMEOUT_MS = 5000;

function readClocks() {
  return {wall: new Date().getTime(), steady: performance.now()};
}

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
  addSample(state, {sample, startAfresh}) {
    state.samples = addSample(startAfresh ? [] : state.samples, sample);
  }
};

const actions = {
  start ({ commit, state }) {
    let clocks = readClocks();
    let startAfresh = false; // the samples are from before this clock changed; keep them until there is a new one
    let timer = null;

    function askServer() {
      clearTimeout(timer);
      const asked = clocks;
      const sent = new Date().getTime();
      // An answer that takes longer says little about the server's clock
      axios.get('/time', {timeout: TIMEOUT_MS}).then(response => {
        if (asked === clocks) {
          commit('addSample', {sample: clockSample(sent, response.data, new Date().getTime()), startAfresh});
          startAfresh = false;
        }
      }).catch(() => {}).finally(() => { // after a failure, try again next time
        if (asked === clocks) {
          timer = setTimeout(askServer, sampleDelay(startAfresh ? 0 : state.samples.length));
        }
      });
    }

    setInterval(() => {
      const read = readClocks();
      if (clockStepped(clocks, read)) {
        clocks = read;
        startAfresh = true;
        askServer();
      }
      commit('updateTime');
    }, 10);
    askServer();
  }
};

export const time = {
  namespaced: true,
  state,
  getters,
  mutations,
  actions
};
