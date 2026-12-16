<template>
  <div class="container-fluid">
    <div class="row">
      <div class="col text-center">
        <h1>Dashboard</h1>
      </div>
    </div>
    <div class="row">
      <div class="col text-center">
        <b-form v-if="needApiKey" @submit.stop.prevent="alwaysTrue">
          <div class="form-group">
            <label for="apiKey">API Key</label>
            <input v-model="form.apiKey" type="text" class="form-control" id="apiKey" placeholder="API Key" required>
          </div>
          <div class="form-group">
            <button type="submit" class="btn btn-primary" @click="setApiKey">Set API Key</button>
          </div>
        </b-form>
        <b-tabs v-if="!needApiKey">
          <b-tab title="Stream Status" active>
            <stream-status/>
          </b-tab>
          <b-tab title="Viewers">
            <stream-viewers/>
          </b-tab>
          <b-tab title="Actions">
            <stream-control v-on:showResult="showResult"/>
          </b-tab>
          <b-tab title="Chat Log">
            <chat-log/>
          </b-tab>
          <b-tab title="Emojis">
            <emoji-tool v-on:showResult="showResult"/>
          </b-tab>
          <b-tab title="Scheduling">
            <b-tabs v-model="schedulingTab">
              <b-tab title="Status">
                <quartz-status/>
              </b-tab>
              <b-tab title="Variables" lazy>
                <quartz-variables v-on:showResult="showResult"/>
              </b-tab>
              <b-tab title="Jobs" lazy>
                <quartz-jobs v-on:showResult="showResult"/>
              </b-tab>
              <b-tab title="Triggers" lazy>
                <quartz-triggers v-on:showResult="showResult"/>
              </b-tab>
              <b-tab title="Recent Firings" lazy>
                <quartz-history v-on:showResult="showResult"/>
              </b-tab>
            </b-tabs>
          </b-tab>
          <b-tab title="Script">
            <script-editor v-on:showResult="showResult"/>
          </b-tab>
          <b-tab title="Server Log">
            <server-log v-on:showResult="showResult"/>
          </b-tab>
        </b-tabs>
      </div>
    </div>
    <div class="row">
      <div class="col">
        <div class="alert alert-success" role="alert" v-if="result.show && result.success">
          {{ result.message }}
        </div>
        <div class="alert alert-danger" role="alert" v-if="result.show && !result.success">
          {{ result.message }}
        </div>
      </div>
    </div>
  </div>
</template>

<script>
  import Vue from 'vue';
  import {mapState} from 'vuex';
  import {BootstrapVue, AlertPlugin} from 'bootstrap-vue';

  const StreamControl = () => import(
    /* webpackChunkName: "streamControl" */
    /* webpackPrefetch: true */
    './StreamControl.vue');

  const StreamStatus = () => import(
    /* webpackChunkName: "streamStatus" */
    /* webpackPrefetch: true */
    './StreamStatus.vue');

  const StreamViewers = () => import(
    /* webpackChunkName: "streamViewers" */
    /* webpackPrefetch: true */
    './StreamViewers.vue');

  const ChatLog = () => import(
    /* webpackChunkName: "chatLog" */
    /* webpackPrefetch: true */
    './ChatLog.vue');

  const EmojiTool = () => import(
    /* webpackChunkName: "emojiTool" */
    /* webpackPrefetch: true */
    './EmojiTool.vue');

  const QuartzStatus = () => import(
    /* webpackChunkName: "quartzStatus" */
    /* webpackPrefetch: true */
    './QuartzStatus.vue');

  const QuartzVariables = () => import(
    /* webpackChunkName: "quartzVariables" */
    /* webpackPrefetch: true */
    './QuartzVariables.vue');

  const QuartzJobs = () => import(
    /* webpackChunkName: "quartzJobs" */
    /* webpackPrefetch: true */
    './QuartzJobs.vue');

  const QuartzTriggers = () => import(
    /* webpackChunkName: "quartzTriggers" */
    /* webpackPrefetch: true */
    './QuartzTriggers.vue');

  const QuartzHistory = () => import(
    /* webpackChunkName: "quartz-history" */
    /* webpackPrefetch: true */
    './QuartzHistory.vue');

  const ScriptEditor = () => import(
    /* webpackChunkName: "script-editor" */
    /* webpackPrefetch: true */
    './ScriptEditor.vue');

  const ServerLog = () => import(
    /* webpackChunkName: "serverLog" */
    /* webpackPrefetch: true */
    './ServerLog.vue');

  Vue.use(BootstrapVue);
  Vue.use(AlertPlugin);

  export default {
    name: 'stream-dashboard',
    components: {
      StreamControl,
      StreamStatus,
      StreamViewers,
      ChatLog,
      EmojiTool,
      QuartzStatus,
      QuartzVariables,
      QuartzJobs,
      QuartzTriggers,
      QuartzHistory,
      ScriptEditor,
      ServerLog
    },
    data() {
      return {
        form: {
          apiKey: ''
        },
        schedulingTab: 0,
        result: {
          show: false,
          success: false,
          message: ''
        }
      }
    },
    computed: {
      ...mapState('apiKey', ['apiKey']),
      needApiKey() {
        return this.apiKey == null || this.apiKey.length === 0;
      }
    },
    mounted() {
      // establish stream listener
      const dashboard = this;
      function establishStreamListener() {
        const url = new URL('/stream/status', window.location.href);
        url.protocol = url.protocol.replace('http', 'ws');
        const socket = new WebSocket(url.href);
        socket.onmessage = function(event) {
          dashboard.$store.dispatch('stream/updateState', JSON.parse(event.data));
        };
        socket.onclose = function() {
          setTimeout(establishStreamListener, 100);
        };
      }
      establishStreamListener();

      // establish chat listener. It has no nick; the key lets it see the addresses that messages came from.
      let chatSocket = null;
      function establishChatListener() {
        const url = new URL('/chat', window.location.href);
        url.protocol = url.protocol.replace('http', 'ws');
        const socket = new WebSocket(url.href);
        socket.onmessage = function(event) {
          const response = JSON.parse(event.data);
          if (response.responseType === "message") {
            dashboard.$store.dispatch('chat/onMessage', response);
          } else if (response.responseType === "status") {
            dashboard.$store.dispatch('chat/onStatus', response);
          }
        };
        chatSocket = socket;
        socket.onopen = function() {
          socket.send(JSON.stringify({requestType: "join", key: dashboard.apiKey || undefined}));
        };
        socket.onclose = function() {
          setTimeout(establishChatListener, 100);
        };
      }
      establishChatListener();
      this.$watch('apiKey', () => chatSocket.close()); // a connection can offer only one key, so start again
    },
    methods: {
      alwaysTrue() {
        return true;
      },
      setApiKey() {
        this.$store.dispatch('apiKey/set', this.form.apiKey);
      },
      resetApiKey() {
        this.form.apiKey = this.apiKey; // populate the old value into the field
        this.$store.dispatch('apiKey/set', ''); // clear the api key
      },
      showResult(result) {
        const alert = {
          message: result.message,
          success: result.success,
          show: true
        }
        this.result = alert;
        setTimeout(function() { alert.show = false }, 10000)
      }
    }
  };
</script>

<style lang="scss">
  @import 'bootstrap/scss/bootstrap';
  @import 'bootstrap-vue/src/index.scss';
  .form-group {
    text-align: left !important;
    white-space: nowrap;

    // Only a label and its field belong on one line: hints and errors can be long.
    .form-text,
    .invalid-feedback {
      white-space: pre-line;
    }
  }
  // Text from data: long lines wrap, and its linefeeds are line breaks.
  .keep-lines {
    white-space: pre-line;
  }
  .form-control {
    display: inline-block;
  }
  .form-label {
    display: inline-block;
    test-alight: right;
    width: 80pt;
  }
  .monospace {
    font-family: Consolas,Monaco,Lucida Console,Liberation Mono,DejaVu Sans Mono,Bitstream Vera Sans Mono,Courier New,monospace;
  }
  .scroll-x {
    overflow-x: scroll;
  }
  .max100w {
    max-width: calc(100vw - 50pt);
  }
  .max50w {
    max-width: calc(50vw - 100pt);
  }
  .max50wt {
    max-width: calc(50vw - 25pt);
  }
</style>
