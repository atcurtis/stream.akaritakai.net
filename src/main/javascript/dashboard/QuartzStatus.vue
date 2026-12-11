<template>
  <table class="table">
    <tbody>
    <tr>
      <th scope="row">Quartz Name</th>
      <td>{{ telemetry.schedName }}&nbsp;</td>
    </tr>
    <tr>
      <th scope="row">Quartz Instance</th>
      <td>{{ telemetry.schedInst }}&nbsp;</td>
    </tr>
    <tr>
      <th scope="row">Quartz Scheduler Class</th>
      <td>{{ telemetry.schedClass }}&nbsp;</td>
    </tr>
    <tr>
      <th scope="row">Is Remote</th>
      <td>{{ telemetry.isRemote }}&nbsp;</td>
    </tr>
    <tr>
      <th scope="row">Is Started</th>
      <td>{{ telemetry.started }}&nbsp;</td>
    </tr>
    <tr>
      <th scope="row">Is Standby</th>
      <td>{{ telemetry.isInStandbyMode }}&nbsp;</td>
    </tr>
    <tr>
      <th scope="row">Is Shutdown</th>
      <td>{{ telemetry.shutdown }}&nbsp;</td>
    </tr>
    <tr>
      <th scope="row">Start Time</th>
      <td>{{ telemetry.startTime }}&nbsp;</td>
    </tr>
    <tr>
      <th scope="row">Number of Jobs Executed</th>
      <td>{{ telemetry.numJobsExec }}&nbsp;</td>
    </tr>
    <tr>
      <th scope="row">Job Store Class</th>
      <td>{{ telemetry.jsClass }}&nbsp;</td>
    </tr>
    <tr>
      <th scope="row">Is Persistent</th>
      <td>{{ telemetry.jsPersistent }}&nbsp;</td>
    </tr>
    <tr>
      <th scope="row">Is Clustered</th>
      <td>{{ telemetry.jsClustered }}&nbsp;</td>
    </tr>
    <tr>
      <th scope="row">Thread Pool Class</th>
      <td>{{ telemetry.tpClass }}&nbsp;</td>
    </tr>
    <tr>
      <th scope="row">Thread Pool Size</th>
      <td>{{ telemetry.tpSize }}&nbsp;</td>
    </tr>
    </tbody>
  </table>
</template>

<script>
  import {mapGetters, mapState} from 'vuex';
  import axios from 'axios';

  export default {
    name: 'quartz-status',
    compatConfig: {MODE: 2}, // Vue 2 behaviour for our own code; the dashboard defaults to Vue 3 (#290)
    data () {
      return {
        telemetry: {}
      };
    },
    computed: {
      ...mapState('apiKey', ['apiKey']),
      needApiKey() {
        return this.apiKey == null || this.apiKey.length === 0;
      }
    },
    mounted() {
      var self = this;
      // establish telemetry listener
      function establishTelemetryListener() {
        const url = new URL('/quartz/status', window.location.href);
        axios.post(url.href, {
          key: self.apiKey
        }).then(response => {
          self.telemetry = response.data;
          setTimeout(establishTelemetryListener, 1000);
        }).catch(function (error) {
          console.log(error.toJSON());
        });
      }
      establishTelemetryListener();
    }
  }
</script>
