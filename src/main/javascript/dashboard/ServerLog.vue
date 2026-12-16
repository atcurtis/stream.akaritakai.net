<template>
  <b-form  v-if="!needApiKey" @submit.stop.prevent="alwaysTrue">
    <button type="submit" class="btn btn-primary" @click="doClearLog">Clear Log</button>
    <span class="ml-3" data-test="log-status"><span :class="statusClass">&#9679;</span> {{ statusText }}</span>
    <log-viewer :log="log"/>
  </b-form>
</template>

<script>
  import {mapState} from 'vuex';
  import LogViewer from '@femessage/log-viewer'
  import {followServerLog} from './serverLog.js';

  const STATUS = {
    connecting: {text: 'Connecting\u2026', cls: 'text-warning'},
    connected: {text: 'Connected', cls: 'text-success'},
    reconnecting: {text: 'Reconnecting\u2026', cls: 'text-warning'},
    refused: {text: 'Refused: check the API key', cls: 'text-danger'},
  };

  export default {
    name: 'server-log',
    components: {
      'log-viewer': LogViewer
    },
    data () {
      return {
        log: '',
        state: 'connecting',
        stopLog: null
      };
    },
    computed: {
      ...mapState('apiKey', ['apiKey']),
      needApiKey() {
        return this.apiKey == null || this.apiKey.length === 0;
      },
      statusText() {
        return STATUS[this.state].text;
      },
      statusClass() {
        return STATUS[this.state].cls;
      },
    },
    mounted() {
      this.stopLog = followServerLog(this.$store, {
        onText: text => { this.log += text; },
        onState: state => { this.state = state; },
      });
    },
    beforeDestroy() {
      if (this.stopLog) {
        this.stopLog();
      }
    },
    methods: {
      alwaysTrue() {
        return true;
      },
      doClearLog() {
        this.log = ''
      },
    }
  }
</script>

<style lang="scss">
  .server-log {
    min-width: 500px;
    max-width: 100%;
    min-height: 50px;
    height: 100%;
    width: 100%;
  }
</style>
