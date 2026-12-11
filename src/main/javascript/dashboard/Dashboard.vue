<template>
  <b-app>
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
            <b-tabs v-model:index="schedulingTab">
              <b-tab title="Status">
                <quartz-status/>
              </b-tab>
              <b-tab title="Variables" lazy unmount-lazy>
                <quartz-variables v-on:showResult="showResult"/>
              </b-tab>
              <b-tab title="Jobs" lazy unmount-lazy>
                <quartz-jobs v-on:showResult="showResult"/>
              </b-tab>
              <b-tab title="Triggers" lazy unmount-lazy>
                <quartz-triggers v-on:showResult="showResult"/>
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
  </b-app>
</template>

<script>
  import {mapState} from 'vuex';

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

  const ScriptEditor = () => import(
    /* webpackChunkName: "script-editor" */
    /* webpackPrefetch: true */
    './ScriptEditor.vue');

  const ServerLog = () => import(
    /* webpackChunkName: "serverLog" */
    /* webpackPrefetch: true */
    './ServerLog.vue');

  export default {
    name: 'stream-dashboard',
    compatConfig: {MODE: 2}, // Vue 2 behaviour for our own code; the dashboard defaults to Vue 3 (#290)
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

      // establish chat listener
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
        socket.onopen = function() {
          socket.send(JSON.stringify({requestType: "join"}));
        };
        socket.onclose = function() {
          setTimeout(establishChatListener, 100);
        };
      }
      establishChatListener();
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
  // Bootstrap 5 and bootstrap-vue-next CSS are imported in dashboard.js (#290).
  // Bootstrap 5 dropped .form-group, and BFormGroup has no margin: keep Bootstrap 4's 1rem for both.
  .b-form-group {
    margin-bottom: 1rem;
  }
  // Bootstrap 5's .form-text is no longer a block, so a description would sit beside the field.
  .b-form-group .form-text {
    display: block;
  }
  .form-group {
    margin-bottom: 1rem;
    text-align: left !important;
    white-space: nowrap;
  }
  .form-control {
    display: inline-block;
  }
  // Only our own inline labels: Bootstrap 5 (and BFormGroup) also use .form-label.
  .form-group > .form-label {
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
