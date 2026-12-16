<template>
  <table class="table">
    <tbody>
    <tr>
      <th>IP Address</th>
      <th>Nick</th>
      <th style="width: 15em">Stream Size</th>
      <th style="width: 15em">Chat Opened</th>
      <th style="width: 15em">Window Visible</th>
      <th style="width: 15em">Full Screen</th>
      <th style="width: 15em">Stream Muted</th>
      <th style="width: 25em">Quality</th>
      <th style="width: 25em">Bandwidth</th>
      <th style="width: 25em" title="How unevenly the viewer's reports arrive: on average, and at worst">Jitter</th>
      <th style="width: 25em">Position</th>
      <th style="width: 25em" title="How far ahead (+) or behind (-) of where the stream should be">Offset</th>
    </tr>
    <template v-for="t in telemetry">
      <tr>
        <td>{{ t.ipAddress }}</td>
        <td>{{ t.request.chatNick }}</td>
        <td>{{ t.request.streamWidth }}x{{ t.request.streamHeight }}</td>
        <td>{{ t.request.chatOpened }}</td>
        <td>{{ t.request.visible }}</td>
        <td>{{ t.request.videoFullScreen || t.request.pageFullScreen }}</td>
        <td>{{ t.request.muted }}</td>
        <td>{{ t.request.videoQuality ? t.request.videoQuality : "" }}</td>
        <td>{{ t.request.clientBandwidth ? (t.request.clientBandwidth > 10000000
          ? Math.round(t.request.clientBandwidth / 1000000) + " Mbps"
          : Math.round(t.request.clientBandwidth / 1000) + " Kbps")
          : "" }}</td>
        <td style="white-space: nowrap">{{ formatJitter(t) }}</td>
        <td>{{ t.request.videoPosition ? formatTime(t.request.videoPosition) : "" }}</td>
        <td style="white-space: nowrap">{{ formatOffset(t.request) }}</td>
      </tr>
    </template>
    </tbody>
  </table>
</template>

<script>
  import {mapGetters, mapState} from 'vuex';
  import axios from 'axios';
  import {Duration} from 'luxon';
  import {playbackOffset} from '../playback';

  export default {
    name: 'stream-viewers',
    data () {
      return {
        telemetry: []
      };
    },
    computed: {
      ...mapState('apiKey', ['apiKey']),
      ...mapState(['stream']),
      needApiKey() {
        return this.apiKey == null || this.apiKey.length === 0;
      },
    },
    methods: {
      formatTime(seconds) {
        const duration = Duration.fromMillis(1000 * seconds);
        return duration.toFormat('hh:mm:ss.SSS');
      },
      formatJitter({avgJitter, maxJitter}) {
        if (avgJitter == null || maxJitter == null) {
          return ""; // not known, which isn't the same as none
        }
        return Math.round(avgJitter * 1000) + " ms (max " + Math.round(maxJitter * 1000) + ")";
      },
      formatOffset({videoPosition, timestamp}) {
        const offset = playbackOffset(this.stream, videoPosition, timestamp);
        return offset === null ? "" : (offset < 0 ? "-" : "+") + Math.abs(offset).toFixed(2) + " s";
      }
    },
    mounted() {
      var self = this;
      // establish telemetry listener
      function establishTelemetryListener() {
        const url = new URL('/telemetry/fetch', window.location.href);
        axios.post(url.href, {
          key: self.apiKey
        }).then(response => {
          self.telemetry = response.data;
          setTimeout(establishTelemetryListener, 1000);
        });
      }
      establishTelemetryListener();
    }
  }
</script>
