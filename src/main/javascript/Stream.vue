<template>
  <div id="stream" ref="stream">
    <stream-video v-if="streamRunning || streamPreloading" :key="playlist"
                  :started="streamRunning" :inert="!streamRunning"/>
    <stream-loader v-if="!streamRunning" key="loader" class="stream-cover"/>
  </div>
</template>

<script>
  import {mapGetters, mapState} from "vuex";
  import {choosePreloadLead, isRunning, shouldPreload} from './playback.js';

  const StreamLoader = () => import(
    /* webpackPrefetch: true */
    /* webpackChunkName: "streamLoader" */
    './StreamLoader.vue');
  const StreamVideo = () => import(
    /* webpackPrefetch: true */
    /* webpackChunkName: "streamVideo" */
    './StreamVideo.vue');

  export default {
    name: 'stream',
    components: {
      StreamLoader,
      StreamVideo
    },
    data() {
      return {
        preloadLead: choosePreloadLead()
      }
    },
    computed: {
      ...mapState('stream', ['playlist']),
      ...mapGetters('time', ['now']),
      streamRunning() {
        return isRunning(this.$store.state.stream, this.now);
      },
      streamPreloading() {
        return shouldPreload(this.$store.state.stream, this.now, this.preloadLead);
      }
    },
    mounted() {
      this.establishListener();
    },
    methods: {
      establishListener() {
        const url = new URL('/stream/status', window.location.href);
        url.protocol = url.protocol.replace('http', 'ws');
        const socket = new WebSocket(url.href);
        const stream = this;
        socket.onmessage = function(event) {
          stream.$store.dispatch('stream/updateState', JSON.parse(event.data));
        };
        socket.onerror = function() {
          socket.close();
        }
        socket.onclose = function() {
          setTimeout(stream.establishListener, 100);
        };
      }
    }
  }
</script>

<style lang="scss">
  #stream {
    // Fill the container
    flex-grow: 1;
    flex-shrink: 0;

    // Flex container
    display: inline-flex;

    // Contains the cover
    position: relative;
  }

  // Covers the player while it loads. It isn't hidden instead because a browser may not load a hidden video.
  .stream-cover {
    background-color: black;
    bottom: 0;
    left: 0;
    position: absolute;
    right: 0;
    top: 0;
    z-index: 1;
  }
</style>
